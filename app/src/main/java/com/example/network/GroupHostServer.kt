package com.example.network

import android.os.Build
import android.util.Base64
import com.example.crypto.PacketCryptoSession
import com.example.model.ConnectedPeerInfo
import com.example.model.GroupHostState
import com.example.model.PairingPayload
import com.example.protocol.ControlEnvelope
import com.example.protocol.HandshakeAuthProof
import com.example.protocol.HandshakeAuthResult
import com.example.protocol.HandshakeChallenge
import com.example.protocol.HandshakeHello
import com.example.protocol.PacketCodec
import com.example.protocol.PairingQrParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Multi-phone Wi-Fi Speaker Group Host running directly on an Android device.
 * Accepts 2+ simultaneous Android speaker phones over Wi-Fi, performs independent
 * P-256 ECDH + AES-256-GCM pairing per phone, responds to NTP clock sync requests,
 * and fans out 48 kHz Stereo PCM frames to every connected speaker simultaneously.
 */
class GroupHostServer(
    private val nsdDiscovery: NsdDiscoveryManager,
    private val onUplinkAudioFromPeer: (pcmBytes: ByteArray, timestampUs: Long) -> Unit = { _, _ -> }
) {
    private data class PeerSession(
        val id: String,
        val info: ConnectedPeerInfo,
        val crypto: PacketCryptoSession,
        val tcpSocket: Socket,
        val tcpOut: DataOutputStream,
        val remoteIp: InetAddress,
        val clientUdpPort: Int,
        val useTcpAudio: Boolean,
        val sendLock: Any = Any()
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(GroupHostState())
    val state: StateFlow<GroupHostState> = _state.asStateFlow()

    private val peers = ConcurrentHashMap<String, PeerSession>()
    private val audioSeq = AtomicLong(1L)
    private val syncSeq = AtomicLong(1L)
    private val controlSeq = AtomicLong(1L)

    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var acceptJob: Job? = null
    private var udpReadJob: Job? = null
    private val udpSendLock = Any()

    fun startHosting(controlPort: Int = 52410, udpPort: Int = 52411) {
        if (_state.value.isHosting) return

        val hostIp = resolveLocalWifiIpv4() ?: "127.0.0.1"
        val hostName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Speaker Host"
        val code = generateSixDigitCode()

        val srv = runCatching { ServerSocket(controlPort) }
            .recoverCatching { ServerSocket(0) }
            .getOrNull() ?: return
        val actualPort = srv.localPort
        val udp = runCatching { DatagramSocket(udpPort) }
            .recoverCatching { DatagramSocket(0) }
            .getOrNull() ?: run {
                runCatching { srv.close() }
                return
            }
        val actualUdpPort = udp.localPort

        serverSocket = srv
        udpSocket = udp

        val uri = PairingQrParser.buildUri(
            PairingPayload(
                host = hostIp,
                controlPort = actualPort,
                udpPort = actualUdpPort,
                pairingCode = code,
                deviceName = hostName
            )
        )

        _state.value = GroupHostState(
            isHosting = true,
            hostName = hostName,
            hostIp = hostIp,
            controlPort = actualPort,
            udpPort = actualUdpPort,
            pairingCode = code,
            pairingUri = uri,
            connectedPeers = emptyList(),
            packetsBroadcast = 0L
        )

        nsdDiscovery.startGroupHostAdvertisement(
            serviceName = hostName,
            hostIp = hostIp,
            controlPort = actualPort,
            udpPort = actualUdpPort,
            peerCountProvider = { peers.size }
        )

        udpReadJob = scope.launch {
            val buf = ByteArray(4096)
            val pkt = DatagramPacket(buf, buf.size)
            while (isActive && !udp.isClosed) {
                pkt.length = buf.size
                runCatching {
                    udp.receive(pkt)
                    handleIncomingUdp(pkt.data, pkt.length, pkt.address, pkt.port, udp)
                }
            }
        }

        acceptJob = scope.launch {
            while (isActive && !srv.isClosed) {
                val client = runCatching { srv.accept() }.getOrNull() ?: break
                launch { handleClient(client, actualUdpPort, hostName) }
            }
        }
    }

    fun rotatePairingCode() {
        val cur = _state.value
        if (!cur.isHosting) return
        val newCode = generateSixDigitCode()
        val uri = PairingQrParser.buildUri(
            PairingPayload(
                host = cur.hostIp,
                controlPort = cur.controlPort,
                udpPort = cur.udpPort,
                pairingCode = newCode,
                deviceName = cur.hostName
            )
        )
        _state.value = cur.copy(pairingCode = newCode, pairingUri = uri)
    }

    fun stopHosting() {
        nsdDiscovery.stopGroupHostAdvertisement()
        acceptJob?.cancel()
        udpReadJob?.cancel()
        peers.values.forEach { runCatching { it.tcpSocket.close() } }
        peers.clear()
        runCatching { serverSocket?.close() }
        runCatching { udpSocket?.close() }
        serverSocket = null
        udpSocket = null
        _state.value = GroupHostState(isHosting = false)
    }

    fun disconnectPeer(peerId: String) {
        peers.remove(peerId)?.let { peer ->
            runCatching { peer.tcpSocket.close() }
            publishPeers()
        }
    }

    fun broadcastAudioFrame(pcmBytes: ByteArray, timestampUs: Long) {
        if (!_state.value.isHosting || peers.isEmpty()) return
        val seq = audioSeq.getAndIncrement()
        val headerPlaceholder = PacketCodec.encodeHeader(
            packetType = PacketCodec.TYPE_AUDIO_DOWNLINK,
            flags = PacketCodec.FLAG_STEREO or PacketCodec.FLAG_ENCRYPTED,
            sequence = seq,
            timestampUs = timestampUs,
            payloadLength = pcmBytes.size + 16
        )

        val udp = udpSocket
        for (peer in peers.values) {
            runCatching {
                val cipher = peer.crypto.encrypt(
                    direction = PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
                    packetType = PacketCodec.TYPE_AUDIO_DOWNLINK,
                    sequence = seq,
                    epoch = 1,
                    aadHeader = headerPlaceholder,
                    plaintext = pcmBytes
                )
                val hdr = PacketCodec.encodeHeader(
                    packetType = PacketCodec.TYPE_AUDIO_DOWNLINK,
                    flags = PacketCodec.FLAG_STEREO or PacketCodec.FLAG_ENCRYPTED,
                    sequence = seq,
                    timestampUs = timestampUs,
                    payloadLength = cipher.size
                )
                if (peer.useTcpAudio || udp == null || peer.clientUdpPort <= 0) {
                    synchronized(peer.sendLock) {
                        peer.tcpOut.write(hdr)
                        peer.tcpOut.write(cipher)
                    }
                } else {
                    val pktBytes = ByteArray(PacketCodec.HEADER_SIZE + cipher.size)
                    System.arraycopy(hdr, 0, pktBytes, 0, PacketCodec.HEADER_SIZE)
                    System.arraycopy(cipher, 0, pktBytes, PacketCodec.HEADER_SIZE, cipher.size)
                    synchronized(udpSendLock) {
                        udp.send(DatagramPacket(pktBytes, pktBytes.size, peer.remoteIp, peer.clientUdpPort))
                    }
                }
            }
        }
        if (seq % 10L == 0L) {
            _state.value = _state.value.copy(packetsBroadcast = seq)
        }
    }

    fun broadcastControl(envelope: ControlEnvelope) {
        if (!_state.value.isHosting || peers.isEmpty()) return
        val seq = controlSeq.getAndIncrement()
        val tsUs = System.nanoTime() / 1000L
        val plain = envelope.toJsonBytes()
        val hdrPlaceholder = PacketCodec.encodeHeader(
            packetType = PacketCodec.TYPE_CONTROL_JSON,
            flags = PacketCodec.FLAG_ENCRYPTED,
            sequence = seq,
            timestampUs = tsUs,
            payloadLength = plain.size + 16
        )
        scope.launch {
            for (peer in peers.values) {
                runCatching {
                    val cipher = peer.crypto.encrypt(
                        direction = PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
                        packetType = PacketCodec.TYPE_CONTROL_JSON,
                        sequence = seq,
                        epoch = 1,
                        aadHeader = hdrPlaceholder,
                        plaintext = plain
                    )
                    val hdr = PacketCodec.encodeHeader(
                        packetType = PacketCodec.TYPE_CONTROL_JSON,
                        flags = PacketCodec.FLAG_ENCRYPTED,
                        sequence = seq,
                        timestampUs = tsUs,
                        payloadLength = cipher.size
                    )
                    synchronized(peer.sendLock) {
                        peer.tcpOut.write(hdr)
                        peer.tcpOut.write(cipher)
                        peer.tcpOut.flush()
                    }
                }
            }
        }
    }

    private fun handleClient(socket: Socket, serverUdpPort: Int, hostName: String) {
        var peerId: String? = null
        runCatching {
            socket.tcpNoDelay = true
            socket.soTimeout = 6000
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())

            val helloLen = input.readInt()
            if (helloLen <= 0 || helloLen > 65536) throw IllegalStateException("Bad HELLO")
            val helloBytes = ByteArray(helloLen)
            input.readFully(helloBytes)
            val hello = PacketCodec.json.decodeFromString<HandshakeHello>(helloBytes.toString(Charsets.UTF_8))

            val localKp = PacketCryptoSession.generateEphemeralKeyPair()
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val sessionId = UUID.randomUUID().toString()

            val challenge = HandshakeChallenge(
                sessionId = sessionId,
                serverName = hostName,
                serverOs = "Android Speaker Group",
                publicKeyB64 = Base64.encodeToString(localKp.public.encoded, Base64.NO_WRAP),
                saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                udpPort = serverUdpPort
            )
            val challengeBytes = PacketCodec.json.encodeToString(challenge).toByteArray(Charsets.UTF_8)
            output.writeInt(challengeBytes.size)
            output.write(challengeBytes)
            output.flush()

            val peerPubBytes = Base64.decode(hello.publicKeyB64, Base64.DEFAULT)
            val session = PacketCryptoSession.deriveSession(
                localKeyPair = localKp,
                peerPublicKeyBytes = peerPubBytes,
                pairingCode = _state.value.pairingCode,
                salt = salt
            )

            val proofLen = input.readInt()
            if (proofLen <= 0 || proofLen > 65536) throw IllegalStateException("Bad AUTH_PROOF")
            val proofBytes = ByteArray(proofLen)
            input.readFully(proofBytes)
            val proof = PacketCodec.json.decodeFromString<HandshakeAuthProof>(proofBytes.toString(Charsets.UTF_8))
            val remoteTag = Base64.decode(proof.proofB64, Base64.DEFAULT)

            if (!session.verifyAuthTag("client-auth:$sessionId", remoteTag)) {
                val failBytes = PacketCodec.json.encodeToString(
                    HandshakeAuthResult(ok = false, message = "Invalid 6-digit pairing code")
                ).toByteArray(Charsets.UTF_8)
                output.writeInt(failBytes.size)
                output.write(failBytes)
                output.flush()
                socket.close()
                return
            }

            val serverProof = Base64.encodeToString(
                session.computeAuthTag("server-auth:$sessionId"),
                Base64.NO_WRAP
            )
            val okBytes = PacketCodec.json.encodeToString(
                HandshakeAuthResult(ok = true, serverProofB64 = serverProof, message = "Joined speaker group")
            ).toByteArray(Charsets.UTF_8)
            output.writeInt(okBytes.size)
            output.write(okBytes)
            output.flush()
            socket.soTimeout = 0

            val id = sessionId
            peerId = id
            val remoteIp = socket.inetAddress
            val useTcp = hello.useTcpAudio || hello.udpListenPort <= 0
            val peerSession = PeerSession(
                id = id,
                info = ConnectedPeerInfo(
                    id = id,
                    name = hello.deviceName,
                    host = remoteIp.hostAddress ?: "unknown",
                    transport = if (useTcp) "TCP" else "Wi-Fi UDP"
                ),
                crypto = session,
                tcpSocket = socket,
                tcpOut = output,
                remoteIp = remoteIp,
                clientUdpPort = hello.udpListenPort,
                useTcpAudio = useTcp
            )
            peers[id] = peerSession
            publishPeers()

            val hdrBuf = ByteArray(PacketCodec.HEADER_SIZE)
            while (!socket.isClosed) {
                input.readFully(hdrBuf)
                val hdr = PacketCodec.decodeHeader(hdrBuf) ?: break
                if (hdr.payloadLength < 0 || hdr.payloadLength > 65536) break
                val payload = ByteArray(hdr.payloadLength)
                if (hdr.payloadLength > 0) input.readFully(payload)
                val plain = runCatching {
                    session.decrypt(
                        direction = PacketCryptoSession.DIR_ANDROID_TO_DESKTOP,
                        packetType = hdr.packetType,
                        sequence = hdr.sequence,
                        epoch = 1,
                        aadHeader = hdrBuf,
                        ciphertextWithTag = payload
                    )
                }.getOrNull() ?: continue
                handleDecodedPeerPacket(peerSession, hdr.packetType, hdr.timestampUs, plain, null)
            }
        }
        peerId?.let {
            peers.remove(it)
            publishPeers()
        }
        runCatching { socket.close() }
    }

    private fun handleIncomingUdp(
        raw: ByteArray,
        length: Int,
        remoteAddr: InetAddress,
        remotePort: Int,
        udp: DatagramSocket
    ) {
        if (length < PacketCodec.HEADER_SIZE) return
        val hdrBytes = raw.copyOfRange(0, PacketCodec.HEADER_SIZE)
        val hdr = PacketCodec.decodeHeader(hdrBytes) ?: return
        if (length < PacketCodec.HEADER_SIZE + hdr.payloadLength) return
        val payload = raw.copyOfRange(PacketCodec.HEADER_SIZE, PacketCodec.HEADER_SIZE + hdr.payloadLength)

        val candidatePeers = peers.values.filter {
            it.remoteIp == remoteAddr || it.remoteIp.hostAddress == remoteAddr.hostAddress
        }
        for (peer in candidatePeers) {
            val plain = runCatching {
                peer.crypto.decrypt(
                    direction = PacketCryptoSession.DIR_ANDROID_TO_DESKTOP,
                    packetType = hdr.packetType,
                    sequence = hdr.sequence,
                    epoch = 1,
                    aadHeader = hdrBytes,
                    ciphertextWithTag = payload
                )
            }.getOrNull()
            if (plain != null) {
                handleDecodedPeerPacket(peer, hdr.packetType, hdr.timestampUs, plain, udp to (remoteAddr to remotePort))
                return
            }
        }
    }

    private fun handleDecodedPeerPacket(
        peer: PeerSession,
        packetType: Byte,
        timestampUs: Long,
        plain: ByteArray,
        udpReply: Pair<DatagramSocket, Pair<InetAddress, Int>>?
    ) {
        when (packetType) {
            PacketCodec.TYPE_CLOCK_SYNC_REQ -> {
                if (plain.size < 8) return
                val t2Us = System.nanoTime() / 1000L
                val t1Us = ByteBuffer.wrap(plain).order(ByteOrder.BIG_ENDIAN).long
                val t3Us = System.nanoTime() / 1000L
                val respPlain = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN)
                    .putLong(t1Us)
                    .putLong(t2Us)
                    .putLong(t3Us)
                    .array()
                val seq = syncSeq.getAndIncrement()
                val placeholder = PacketCodec.encodeHeader(
                    packetType = PacketCodec.TYPE_CLOCK_SYNC_RESP,
                    flags = PacketCodec.FLAG_ENCRYPTED,
                    sequence = seq,
                    timestampUs = t3Us,
                    payloadLength = respPlain.size + 16
                )
                val cipher = peer.crypto.encrypt(
                    direction = PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
                    packetType = PacketCodec.TYPE_CLOCK_SYNC_RESP,
                    sequence = seq,
                    epoch = 1,
                    aadHeader = placeholder,
                    plaintext = respPlain
                )
                val hdr = PacketCodec.encodeHeader(
                    packetType = PacketCodec.TYPE_CLOCK_SYNC_RESP,
                    flags = PacketCodec.FLAG_ENCRYPTED,
                    sequence = seq,
                    timestampUs = t3Us,
                    payloadLength = cipher.size
                )
                if (udpReply != null) {
                    val (sock, target) = udpReply
                    val pktBytes = ByteArray(PacketCodec.HEADER_SIZE + cipher.size)
                    System.arraycopy(hdr, 0, pktBytes, 0, PacketCodec.HEADER_SIZE)
                    System.arraycopy(cipher, 0, pktBytes, PacketCodec.HEADER_SIZE, cipher.size)
                    synchronized(udpSendLock) {
                        runCatching { sock.send(DatagramPacket(pktBytes, pktBytes.size, target.first, target.second)) }
                    }
                } else {
                    synchronized(peer.sendLock) {
                        runCatching {
                            peer.tcpOut.write(hdr)
                            peer.tcpOut.write(cipher)
                            peer.tcpOut.flush()
                        }
                    }
                }
            }
            PacketCodec.TYPE_AUDIO_UPLINK -> {
                onUplinkAudioFromPeer(plain, timestampUs)
            }
        }
    }

    private fun publishPeers() {
        _state.value = _state.value.copy(
            connectedPeers = peers.values.map { it.info }.sortedBy { it.connectedAtMs }
        )
    }

    private fun generateSixDigitCode(): String =
        (100000 + SecureRandom().nextInt(900000)).toString()

    private fun resolveLocalWifiIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList()
            ?.filter { it.isUp && !it.isLoopback }
            ?.flatMap { it.inetAddresses.toList() }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()
}
