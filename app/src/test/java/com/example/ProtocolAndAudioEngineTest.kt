package com.example

import com.example.crypto.PacketCryptoSession
import com.example.model.PairingPayload
import com.example.protocol.ClockSynchronizer
import com.example.protocol.JitterBuffer
import com.example.protocol.PacketCodec
import com.example.protocol.PairingQrParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

class ProtocolAndAudioEngineTest {

    @Test
    fun pairingQrParser_buildsAndParsesUri() {
        val payload = PairingPayload(
            host = "192.168.1.42",
            controlPort = 52410,
            udpPort = 52411,
            pairingCode = "482913",
            deviceName = "My Studio PC"
        )
        val uri = PairingQrParser.buildUri(payload)
        val parsed = PairingQrParser.parse(uri)
        assertNotNull(parsed)
        assertEquals(payload, parsed)
        assertNull(PairingQrParser.parse("https://invalid.example"))
    }

    @Test
    fun cryptoSession_ecdhHkdfAndAesGcmRoundTrip() {
        val kpDesktop = PacketCryptoSession.generateEphemeralKeyPair()
        val kpAndroid = PacketCryptoSession.generateEphemeralKeyPair()
        val salt = ByteArray(16) { (it + 3).toByte() }
        val code = "639204"

        val desktopSession = PacketCryptoSession.deriveSession(
            localKeyPair = kpDesktop,
            peerPublicKeyBytes = kpAndroid.public.encoded,
            pairingCode = code,
            salt = salt
        )
        val androidSession = PacketCryptoSession.deriveSession(
            localKeyPair = kpAndroid,
            peerPublicKeyBytes = kpDesktop.public.encoded,
            pairingCode = code,
            salt = salt
        )

        val clientTag = androidSession.computeAuthTag("client-auth:sess1")
        assertTrue(desktopSession.verifyAuthTag("client-auth:sess1", clientTag))

        val pcm = ByteArray(960) { (it % 127).toByte() }
        val header = PacketCodec.encodeHeader(
            packetType = PacketCodec.TYPE_AUDIO_DOWNLINK,
            flags = PacketCodec.FLAG_STEREO or PacketCodec.FLAG_ENCRYPTED,
            sequence = 77L,
            timestampUs = 987654321L,
            payloadLength = pcm.size + 16
        )
        val cipher = desktopSession.encrypt(
            direction = PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
            packetType = PacketCodec.TYPE_AUDIO_DOWNLINK,
            sequence = 77L,
            epoch = 1,
            aadHeader = header,
            plaintext = pcm
        )

        val decodedHeader = PacketCodec.decodeHeader(header)
        assertNotNull(decodedHeader)
        assertEquals(77L, decodedHeader!!.sequence)

        val plain = androidSession.decrypt(
            direction = PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
            packetType = decodedHeader.packetType,
            sequence = decodedHeader.sequence,
            epoch = 1,
            aadHeader = header,
            ciphertextWithTag = cipher
        )
        assertArrayEquals(pcm, plain)
    }

    @Test(expected = AEADBadTagException::class)
    fun cryptoSession_wrongPairingCodeRejectsDecrypt() {
        val kpA = PacketCryptoSession.generateEphemeralKeyPair()
        val kpB = PacketCryptoSession.generateEphemeralKeyPair()
        val salt = ByteArray(16) { 1 }

        val sessA = PacketCryptoSession.deriveSession(kpA, kpB.public.encoded, "111111", salt)
        val sessB = PacketCryptoSession.deriveSession(kpB, kpA.public.encoded, "222222", salt)
        assertFalse(sessB.verifyAuthTag("client-auth:x", sessA.computeAuthTag("client-auth:x")))

        val hdr = PacketCodec.encodeHeader(PacketCodec.TYPE_CONTROL_JSON, PacketCodec.FLAG_ENCRYPTED, 1L, 100L, 20)
        val cipher = sessA.encrypt(PacketCryptoSession.DIR_DESKTOP_TO_ANDROID, PacketCodec.TYPE_CONTROL_JSON, 1L, 1, hdr, byteArrayOf(1, 2, 3, 4))
        sessB.decrypt(PacketCryptoSession.DIR_DESKTOP_TO_ANDROID, PacketCodec.TYPE_CONTROL_JSON, 1L, 1, hdr, cipher)
    }

    @Test
    fun packetCodec_rejectsCorruptMagic() {
        val bad = ByteArray(24) { 0x00 }
        assertNull(PacketCodec.decodeHeader(bad))
    }

    @Test
    fun jitterBuffer_reordersAndConcealsMissingPacket() {
        val jb = JitterBuffer(frameDurationMs = 5, defaultFrameBytes = 8)
        val f1 = byteArrayOf(10, 0, 10, 0, 10, 0, 10, 0)
        val f3 = byteArrayOf(30, 0, 30, 0, 30, 0, 30, 0)
        val f4 = byteArrayOf(40, 0, 40, 0, 40, 0, 40, 0)

        // Push 1, 3, 4 (missing 2) and ensure priming at 15ms
        jb.push(1L, 1000L, f1, 1000L)
        jb.push(4L, 16000L, f4, 16000L)
        jb.push(3L, 11000L, f3, 11000L)

        val p1 = jb.popNext(targetBufferMs = 15, adaptive = false)
        assertNotNull(p1)
        assertFalse(p1!!.wasConcealed)
        assertArrayEquals(f1, p1.pcmBytes)

        // Seq 2 is missing -> PLC frame synthesized with attenuated amplitude
        val p2 = jb.popNext(targetBufferMs = 15, adaptive = false)
        assertNotNull(p2)
        assertTrue(p2!!.wasConcealed)
        assertEquals(1L, p2.packetsLost)
        assertEquals(1L, p2.packetsRecovered)

        // Seq 3 arrives cleanly in order despite arriving after 4
        val p3 = jb.popNext(targetBufferMs = 15, adaptive = false)
        assertNotNull(p3)
        assertFalse(p3!!.wasConcealed)
        assertArrayEquals(f3, p3.pcmBytes)
    }

    @Test
    fun clockSynchronizer_computesOffsetAndBoundedPlaybackRate() {
        val sync = ClockSynchronizer()
        // Desktop clock is +5000 us ahead of Android, RTT = 2000 us
        val snap = sync.recordSample(
            t1Us = 10_000L,
            t2Us = 16_000L,
            t3Us = 16_100L,
            t4Us = 12_100L
        )
        assertEquals(5000L, snap.offsetUs)
        assertTrue(snap.rttMs in 1.8f..2.2f)

        val fastRate = sync.computePlaybackRate(bufferFillMs = 60f, targetBufferMs = 35f, driftCorrectionEnabled = true)
        assertTrue(fastRate > 1.0f && fastRate <= 1.004f)
        val slowRate = sync.computePlaybackRate(bufferFillMs = 15f, targetBufferMs = 35f, driftCorrectionEnabled = true)
        assertTrue(slowRate < 1.0f && slowRate >= 0.996f)
    }

    @Test
    fun fastBeaconPayload_serializesAndDeserializesMultiPhoneHost() {
        val beacon = com.example.network.FastBeaconPayload(
            id = "android-192.168.1.50-52410",
            name = "Pixel Speaker Host",
            host = "192.168.1.50",
            controlPort = 52410,
            udpPort = 52411,
            os = "Android Speaker Group",
            isGroupHost = true,
            peerCount = 2
        )
        val raw = PacketCodec.json.encodeToString(com.example.network.FastBeaconPayload.serializer(), beacon)
        val decoded = PacketCodec.json.decodeFromString(com.example.network.FastBeaconPayload.serializer(), raw)
        assertEquals(beacon, decoded)
        assertTrue(decoded.isGroupHost)
        assertEquals(2, decoded.peerCount)
    }

    @Test
    fun multiPhoneBroadcast_isolatesPerPhoneSessions() {
        val kpHost1 = PacketCryptoSession.generateEphemeralKeyPair()
        val kpPhone1 = PacketCryptoSession.generateEphemeralKeyPair()
        val salt1 = ByteArray(16) { 5 }

        val kpHost2 = PacketCryptoSession.generateEphemeralKeyPair()
        val kpPhone2 = PacketCryptoSession.generateEphemeralKeyPair()
        val salt2 = ByteArray(16) { 9 }

        val hostToPhone1 = PacketCryptoSession.deriveSession(kpHost1, kpPhone1.public.encoded, "482910", salt1)
        val phone1Sess = PacketCryptoSession.deriveSession(kpPhone1, kpHost1.public.encoded, "482910", salt1)

        val hostToPhone2 = PacketCryptoSession.deriveSession(kpHost2, kpPhone2.public.encoded, "482910", salt2)
        val phone2Sess = PacketCryptoSession.deriveSession(kpPhone2, kpHost2.public.encoded, "482910", salt2)

        val pcm = ByteArray(960) { (it * 3 % 120).toByte() }
        val hdr = PacketCodec.encodeHeader(
            packetType = PacketCodec.TYPE_AUDIO_DOWNLINK,
            flags = PacketCodec.FLAG_STEREO or PacketCodec.FLAG_ENCRYPTED,
            sequence = 105L,
            timestampUs = 555000L,
            payloadLength = pcm.size + 16
        )

        val cipher1 = hostToPhone1.encrypt(
            PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
            PacketCodec.TYPE_AUDIO_DOWNLINK,
            105L,
            1,
            hdr,
            pcm
        )
        val cipher2 = hostToPhone2.encrypt(
            PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
            PacketCodec.TYPE_AUDIO_DOWNLINK,
            105L,
            1,
            hdr,
            pcm
        )

        val plain1 = phone1Sess.decrypt(PacketCryptoSession.DIR_DESKTOP_TO_ANDROID, PacketCodec.TYPE_AUDIO_DOWNLINK, 105L, 1, hdr, cipher1)
        val plain2 = phone2Sess.decrypt(PacketCryptoSession.DIR_DESKTOP_TO_ANDROID, PacketCodec.TYPE_AUDIO_DOWNLINK, 105L, 1, hdr, cipher2)
        assertArrayEquals(pcm, plain1)
        assertArrayEquals(pcm, plain2)
    }

    @Test
    fun phonePresenceAndFastPairInvite_roundTripJson() {
        val presence = com.example.model.PhonePresenceBeacon(
            id = "phone-192.168.1.23",
            name = "Google Pixel 8",
            ip = "192.168.1.23",
            invitePort = 52414,
            isGroupHost = false
        )
        val presenceJson = PacketCodec.json.encodeToString(com.example.model.PhonePresenceBeacon.serializer(), presence)
        val decodedPresence = PacketCodec.json.decodeFromString(com.example.model.PhonePresenceBeacon.serializer(), presenceJson)
        assertEquals(presence, decodedPresence)

        val invite = com.example.model.IncomingFastPairInvite(
            hostName = "WORKSTATION-WIN11",
            hostIp = "192.168.1.10",
            controlPort = 52410,
            udpPort = 52411,
            pairingCode = "749201",
            os = "Windows (WASAPI)",
            receivedAtMs = 123456789L
        )
        val inviteJson = PacketCodec.json.encodeToString(com.example.model.IncomingFastPairInvite.serializer(), invite)
        val decodedInvite = PacketCodec.json.decodeFromString(com.example.model.IncomingFastPairInvite.serializer(), inviteJson)
        assertEquals(invite, decodedInvite)
        assertEquals("FST1_INVITE", decodedInvite.magic)
        assertEquals(6, decodedInvite.pairingCode.length)
    }

    @Test
    fun appRoutes_hashCodesStayBelowResourcePackageRange() {
        val serializers = listOf(
            com.example.ui.navigation.AppRoute.Welcome.serializer(),
            com.example.ui.navigation.AppRoute.Dashboard.serializer(),
            com.example.ui.navigation.AppRoute.ConnectDevices.serializer(),
            com.example.ui.navigation.AppRoute.AudioStreaming.serializer(),
            com.example.ui.navigation.AppRoute.SyncSettings.serializer(),
            com.example.ui.navigation.AppRoute.VolumeControls.serializer(),
            com.example.ui.navigation.AppRoute.AudioSources.serializer(),
            com.example.ui.navigation.AppRoute.DeviceSettings.serializer(),
            com.example.ui.navigation.AppRoute.AboutApp.serializer()
        )
        serializers.forEach { s ->
            val id = s.descriptor.serialName.hashCode()
            assertTrue(
                "Route ${s.descriptor.serialName} hash $id exceeds 0x00FFFFFF and would trigger getResourceName()",
                id <= 0x00FFFFFF
            )
        }
    }

    @Test
    fun fastPairFrames_andOneClickBeacon_roundTripJson() {
        val req = com.example.protocol.FastPairRequestFrame(
            deviceName = "Pixel 9 Pro",
            transport = "USB"
        )
        val reqJson = PacketCodec.json.encodeToString(com.example.protocol.FastPairRequestFrame.serializer(), req)
        val decodedReq = PacketCodec.json.decodeFromString(com.example.protocol.FastPairRequestFrame.serializer(), reqJson)
        assertEquals(req, decodedReq)
        assertEquals("FAST_PAIR_REQ", decodedReq.type)

        val grant = com.example.protocol.FastPairGrantFrame(
            ok = true,
            hostName = "STUDIO-PC",
            serverOs = "Windows (WASAPI)",
            controlPort = 52410,
            udpPort = 52411,
            pairingCode = "654321",
            message = "Fast Pair granted"
        )
        val grantJson = PacketCodec.json.encodeToString(com.example.protocol.FastPairGrantFrame.serializer(), grant)
        val decodedGrant = PacketCodec.json.decodeFromString(com.example.protocol.FastPairGrantFrame.serializer(), grantJson)
        assertEquals(grant, decodedGrant)
        assertTrue(decodedGrant.ok)
        assertEquals("654321", decodedGrant.pairingCode)

        val oneClickBeacon = com.example.network.FastBeaconPayload(
            id = "win-192.168.1.10-52410",
            name = "STUDIO-PC",
            host = "192.168.1.10",
            controlPort = 52410,
            udpPort = 52411,
            os = "Windows (WASAPI)",
            isGroupHost = true,
            peerCount = 1,
            oneClickPair = true
        )
        val beaconJson = PacketCodec.json.encodeToString(com.example.network.FastBeaconPayload.serializer(), oneClickBeacon)
        val decodedBeacon = PacketCodec.json.decodeFromString(com.example.network.FastBeaconPayload.serializer(), beaconJson)
        assertEquals(oneClickBeacon, decodedBeacon)
        assertTrue(decodedBeacon.oneClickPair)
    }
}
