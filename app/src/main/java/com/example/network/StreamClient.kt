package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Base64
import com.example.crypto.PacketCryptoSession
import com.example.model.ConnectionState
import com.example.model.TransportMode
import com.example.protocol.ClockSynchronizer
import com.example.protocol.ControlEnvelope
import com.example.protocol.HandshakeAuthProof
import com.example.protocol.HandshakeAuthResult
import com.example.protocol.HandshakeChallenge
import com.example.protocol.HandshakeHello
import com.example.protocol.PacketCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

class StreamClient(
    private val context: Context,
    private val clockSynchronizer: ClockSynchronizer,
    private val onAudioDownlink: (seq: Long, timestampUs: Long, pcmBytes: ByteArray) -> Unit,
    private val onControlMessage: (ControlEnvelope) -> Unit
) {
    data class ConnectionTarget(
        val host: String,
        val controlPort: Int,
        val udpPort: Int,
        val pairingCode: String,
        val transportMode: TransportMode,
        val useTcpAudio: Boolean,
        val autoReconnect: Boolean
    )

    data class NetworkSignalSnapshot(
        val rssiDbm: Int?,
        val linkSpeedMbps: Int?,
        val qualityPercent: Int
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _connectedPeerName = MutableStateFlow<String?>(null)
    val connectedPeerName: StateFlow<String?> = _connectedPeerName.asStateFlow()

    private val _connectedPeerOs = MutableStateFlow<String?>(null)
    val connectedPeerOs: StateFlow<String?> = _connectedPeerOs.asStateFlow()

    private val _statusMessage = MutableStateFlow("Ready to pair")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _encryptionActive = MutableStateFlow(false)
    val encryptionActive: StateFlow<Boolean> = _encryptionActive.asStateFlow()

    private var connectionJob: Job? = null
    private var tcpSocket: Socket? = null
    private var tcpOut: DataOutputStream? = null
    private var udpSocket: DatagramSocket? = null
    private var cryptoSession: PacketCryptoSession? = null
    private var cachedRemoteAddr: InetAddress? = null
    private var currentTarget: ConnectionTarget? = null
    private var manualDisconnect = false
    @Volatile
    private var lastAuthFailed = false

    private val controlSeq = AtomicLong(1L)
    private val syncSeq = AtomicLong(1L)
    private val uplinkSeq = AtomicLong(1L)
    private val sendLock = Any()
    private val udpSendLock = Any()

    fun connect(target: ConnectionTarget) {
        manualDisconnect = false
        lastAuthFailed = false
        currentTarget = target
        connectionJob?.cancel()
        connectionJob = scope.launch {
            var attempt = 0
            while (isActive && !manualDisconnect) {
                val success = performSession(target, isReconnect = attempt > 0)
                if (manualDisconnect || !target.autoReconnect || lastAuthFailed) {
                    break
                }
                attempt++
                _connectionState.value = ConnectionState.RECONNECTING
                val backoffMs = (1000L shl minOf(attempt - 1, 3)).coerceAtMost(8000L)
                _statusMessage.value = "Connection interrupted. Reconnecting in ${backoffMs / 1000}s..."
                delay(backoffMs)
            }
        }
    }

    fun disconnect() {
        manualDisconnect = true
        currentTarget = null
        connectionJob?.cancel()
        closeSockets()
        _connectionState.value = ConnectionState.DISCONNECTED
        _connectedPeerName.value = null
        _connectedPeerOs.value = null
        _encryptionActive.value = false
        _statusMessage.value = "Disconnected"
    }

    fun sendControl(envelope: ControlEnvelope) {
        val session = cryptoSession ?: return
        val out = tcpOut ?: return
        scope.launch {
            runCatching {
                val seq = controlSeq.getAndIncrement()
                val tsUs = System.nanoTime() / 1000L
                val plain = envelope.toJsonBytes()
                val header = PacketCodec.encodeHeader(
                    packetType = PacketCodec.TYPE_CONTROL_JSON,
                    flags = PacketCodec.FLAG_ENCRYPTED,
                    sequence = seq,
                    timestampUs = tsUs,
                    payloadLength = plain.size + 16
                )
                val cipher = session.encrypt(
                    direction = PacketCryptoSession.DIR_ANDROID_TO_DESKTOP,
                    packetType = PacketCodec.TYPE_CONTROL_JSON,
                    sequence = seq,
                    epoch = 1,
                    aadHeader = header,
                    plaintext = plain
                )
                val finalHeader = PacketCodec.encodeHeader(
                    packetType = PacketCodec.TYPE_CONTROL_JSON,
                    flags = PacketCodec.FLAG_ENCRYPTED,
                    sequence = seq,
                    timestampUs = tsUs,
                    payloadLength = cipher.size
                )
                synchronized(sendLock) {
                    out.write(finalHeader)
                    out.write(cipher)
                    out.flush()
                }
            }
        }
    }

    fun sendUplinkMicFrame(pcmBytes: ByteArray, timestampUs: Long) {
        val session = cryptoSession ?: return
        val target = currentTarget ?: return
        val seq = uplinkSeq.getAndIncrement()

        runCatching {
            val headerPlaceholder = PacketCodec.encodeHeader(
                packetType = PacketCodec.TYPE_AUDIO_UPLINK,
                flags = PacketCodec.FLAG_ENCRYPTED,
                sequence = seq,
                timestampUs = timestampUs,
                payloadLength = pcmBytes.size + 16
            )
            val cipher = session.encrypt(
                direction = PacketCryptoSession.DIR_ANDROID_TO_DESKTOP,
                packetType = PacketCodec.TYPE_AUDIO_UPLINK,
                sequence = seq,
                epoch = 1,
                aadHeader = headerPlaceholder,
                plaintext = pcmBytes
            )
            val header = PacketCodec.encodeHeader(
                packetType = PacketCodec.TYPE_AUDIO_UPLINK,
                flags = PacketCodec.FLAG_ENCRYPTED,
                sequence = seq,
                timestampUs = timestampUs,
                payloadLength = cipher.size
            )

            if (target.useTcpAudio || target.transportMode == TransportMode.USB_ADB) {
                val out = tcpOut ?: return
                synchronized(sendLock) {
                    out.write(header)
                    out.write(cipher)
                }
            } else {
                val ds = udpSocket ?: return
                val addr = cachedRemoteAddr ?: return
                val packetBytes = ByteArray(PacketCodec.HEADER_SIZE + cipher.size)
                System.arraycopy(header, 0, packetBytes, 0, PacketCodec.HEADER_SIZE)
                System.arraycopy(cipher, 0, packetBytes, PacketCodec.HEADER_SIZE, cipher.size)
                synchronized(udpSendLock) {
                    ds.send(DatagramPacket(packetBytes, packetBytes.size, addr, target.udpPort))
                }
            }
        }
    }

    fun readNetworkSignal(): NetworkSignalSnapshot {
        val target = currentTarget
        if (target?.transportMode == TransportMode.USB_ADB) {
            return NetworkSignalSnapshot(rssiDbm = null, linkSpeedMbps = 480, qualityPercent = 100)
        }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val activeNetwork = cm?.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return NetworkSignalSnapshot(rssiDbm = null, linkSpeedMbps = null, qualityPercent = 0)
        }
        val wifiInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (caps.transportInfo as? WifiInfo) ?: run {
                @Suppress("DEPRECATION")
                wm?.connectionInfo
            }
        } else {
            @Suppress("DEPRECATION")
            wm?.connectionInfo
        }
        val rssi = wifiInfo?.rssi?.takeIf { it in -120..-1 }
        val linkSpeed = wifiInfo?.linkSpeed?.takeIf { it > 0 }
        val quality = when {
            rssi == null -> 70
            rssi >= -50 -> 100
            rssi >= -65 -> 85
            rssi >= -75 -> 65
            rssi >= -85 -> 40
            else -> 18
        }
        return NetworkSignalSnapshot(rssiDbm = rssi, linkSpeedMbps = linkSpeed, qualityPercent = quality)
    }

    private suspend fun performSession(target: ConnectionTarget, isReconnect: Boolean): Boolean {
        _connectionState.value = if (isReconnect) ConnectionState.RECONNECTING else ConnectionState.PAIRING
        _statusMessage.value = if (isReconnect) {
            "Re-establishing encrypted tunnel..."
        } else {
            "Connecting to ${target.host}:${target.controlPort}..."
        }

        return runCatching {
            val remoteIpAddr = InetAddress.getByName(target.host)
            cachedRemoteAddr = remoteIpAddr
            val socket = Socket()
            socket.tcpNoDelay = true
            socket.soTimeout = 6000
            socket.connect(InetSocketAddress(remoteIpAddr, target.controlPort), 5000)
            tcpSocket = socket

            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())
            tcpOut = output

            val useTcpAudio = target.useTcpAudio || target.transportMode == TransportMode.USB_ADB
            val ds = if (!useTcpAudio) DatagramSocket() else null
            udpSocket = ds
            val listenUdpPort = ds?.localPort ?: 0

            // 1. Send HELLO with ephemeral ECDH P-256 public key
            val localKeyPair = PacketCryptoSession.generateEphemeralKeyPair()
            val hello = HandshakeHello(
                deviceName = Build.MODEL ?: "Android",
                publicKeyB64 = Base64.encodeToString(localKeyPair.public.encoded, Base64.NO_WRAP),
                udpListenPort = listenUdpPort,
                useTcpAudio = useTcpAudio
            )
            writeLengthPrefixedJson(output, PacketCodec.json.encodeToString(hello))

            // 2. Receive CHALLENGE
            val challengeJson = readLengthPrefixedJson(input)
            val challenge = PacketCodec.json.decodeFromString<HandshakeChallenge>(challengeJson)
            val peerPubBytes = Base64.decode(challenge.publicKeyB64, Base64.DEFAULT)
            val saltBytes = Base64.decode(challenge.saltB64, Base64.DEFAULT)

            val session = PacketCryptoSession.deriveSession(
                localKeyPair = localKeyPair,
                peerPublicKeyBytes = peerPubBytes,
                pairingCode = target.pairingCode,
                salt = saltBytes
            )
            cryptoSession = session

            // 3. Send AUTH_PROOF proving knowledge of pairing code without transmitting it
            val clientProof = session.computeAuthTag("client-auth:${challenge.sessionId}")
            val authProof = HandshakeAuthProof(
                proofB64 = Base64.encodeToString(clientProof, Base64.NO_WRAP)
            )
            writeLengthPrefixedJson(output, PacketCodec.json.encodeToString(authProof))

            // 4. Verify AUTH_RESULT
            val resultJson = readLengthPrefixedJson(input)
            val authResult = PacketCodec.json.decodeFromString<HandshakeAuthResult>(resultJson)
            if (!authResult.ok) {
                throw SecurityException(authResult.message.ifBlank { "Pairing code rejected by desktop" })
            }
            val serverProof = Base64.decode(authResult.serverProofB64, Base64.DEFAULT)
            if (!session.verifyAuthTag("server-auth:${challenge.sessionId}", serverProof)) {
                throw SecurityException("Server authentication signature mismatch")
            }

            // Authenticated!
            socket.soTimeout = 0
            _connectedPeerName.value = challenge.serverName
            _connectedPeerOs.value = challenge.serverOs
            _encryptionActive.value = true
            _connectionState.value = ConnectionState.CONNECTED
            _statusMessage.value = "Encrypted AES-256-GCM link active"
            clockSynchronizer.reset()

            // Launch UDP reader if using UDP
            val udpReaderJob = ds?.let { datagramSocket ->
                scope.launch {
                    val buf = ByteArray(4096)
                    val pkt = DatagramPacket(buf, buf.size)
                    while (isActive && !datagramSocket.isClosed) {
                        pkt.length = buf.size
                        val received = runCatching {
                            datagramSocket.receive(pkt)
                            true
                        }.getOrDefault(false)
                        if (!received) break
                        handleIncomingPacket(
                            raw = pkt.data,
                            length = pkt.length,
                            session = session
                        )
                    }
                }
            }

            // Launch periodic clock sync + heartbeat
            val syncJob = scope.launch {
                while (isActive && !socket.isClosed) {
                    sendClockSyncReq(session, output, ds, target, useTcpAudio)
                    delay(500)
                }
            }

            // Read TCP stream until closed
            try {
                val hdrBuf = ByteArray(PacketCodec.HEADER_SIZE)
                while (!socket.isClosed) {
                    input.readFully(hdrBuf)
                    val hdr = PacketCodec.decodeHeader(hdrBuf)
                        ?: throw IllegalStateException("Corrupt packet header")
                    if (hdr.payloadLength < 0 || hdr.payloadLength > 65536) {
                        throw IllegalStateException("Invalid frame size: ${hdr.payloadLength}")
                    }
                    val payload = ByteArray(hdr.payloadLength)
                    if (hdr.payloadLength > 0) {
                        input.readFully(payload)
                    }
                    processDecodedFrame(hdrBuf, hdr, payload, session)
                }
            } finally {
                syncJob.cancel()
                udpReaderJob?.cancel()
            }
            true
        }.getOrElse { err ->
            closeSockets()
            _encryptionActive.value = false
            if (err is SecurityException) {
                lastAuthFailed = true
            }
            if (!manualDisconnect) {
                _connectionState.value = ConnectionState.ERROR
                _statusMessage.value = err.message ?: "Connection failed"
            }
            false
        }
    }

    private fun handleIncomingPacket(raw: ByteArray, length: Int, session: PacketCryptoSession) {
        if (length < PacketCodec.HEADER_SIZE) return
        val hdrBytes = raw.copyOfRange(0, PacketCodec.HEADER_SIZE)
        val hdr = PacketCodec.decodeHeader(hdrBytes) ?: return
        if (length < PacketCodec.HEADER_SIZE + hdr.payloadLength) return
        val payload = raw.copyOfRange(PacketCodec.HEADER_SIZE, PacketCodec.HEADER_SIZE + hdr.payloadLength)
        processDecodedFrame(hdrBytes, hdr, payload, session)
    }

    private fun processDecodedFrame(
        hdrBytes: ByteArray,
        hdr: PacketCodec.PacketHeader,
        payload: ByteArray,
        session: PacketCryptoSession
    ) {
        val plaintext = runCatching {
            session.decrypt(
                direction = PacketCryptoSession.DIR_DESKTOP_TO_ANDROID,
                packetType = hdr.packetType,
                sequence = hdr.sequence,
                epoch = 1,
                aadHeader = hdrBytes,
                ciphertextWithTag = payload
            )
        }.getOrNull() ?: return

        when (hdr.packetType) {
            PacketCodec.TYPE_AUDIO_DOWNLINK -> {
                onAudioDownlink(hdr.sequence, hdr.timestampUs, plaintext)
            }
            PacketCodec.TYPE_CLOCK_SYNC_RESP -> {
                if (plaintext.size >= 24) {
                    val t4Us = System.nanoTime() / 1000L
                    val buf = ByteBuffer.wrap(plaintext).order(ByteOrder.BIG_ENDIAN)
                    val t1Us = buf.long
                    val t2Us = buf.long
                    val t3Us = buf.long
                    clockSynchronizer.recordSample(t1Us, t2Us, t3Us, t4Us)
                }
            }
            PacketCodec.TYPE_CONTROL_JSON -> {
                ControlEnvelope.fromJsonBytes(plaintext)?.let(onControlMessage)
            }
        }
    }

    private fun sendClockSyncReq(
        session: PacketCryptoSession,
        tcpOut: DataOutputStream,
        udpSocket: DatagramSocket?,
        target: ConnectionTarget,
        useTcpAudio: Boolean
    ) {
        runCatching {
            val t1Us = System.nanoTime() / 1000L
            val seq = syncSeq.getAndIncrement()
            val plain = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(t1Us).array()
            val placeholder = PacketCodec.encodeHeader(
                packetType = PacketCodec.TYPE_CLOCK_SYNC_REQ,
                flags = PacketCodec.FLAG_ENCRYPTED,
                sequence = seq,
                timestampUs = t1Us,
                payloadLength = plain.size + 16
            )
            val cipher = session.encrypt(
                direction = PacketCryptoSession.DIR_ANDROID_TO_DESKTOP,
                packetType = PacketCodec.TYPE_CLOCK_SYNC_REQ,
                sequence = seq,
                epoch = 1,
                aadHeader = placeholder,
                plaintext = plain
            )
            val hdr = PacketCodec.encodeHeader(
                packetType = PacketCodec.TYPE_CLOCK_SYNC_REQ,
                flags = PacketCodec.FLAG_ENCRYPTED,
                sequence = seq,
                timestampUs = t1Us,
                payloadLength = cipher.size
            )
            if (useTcpAudio || udpSocket == null) {
                synchronized(sendLock) {
                    tcpOut.write(hdr)
                    tcpOut.write(cipher)
                    tcpOut.flush()
                }
            } else {
                val pktBytes = ByteArray(PacketCodec.HEADER_SIZE + cipher.size)
                System.arraycopy(hdr, 0, pktBytes, 0, PacketCodec.HEADER_SIZE)
                System.arraycopy(cipher, 0, pktBytes, PacketCodec.HEADER_SIZE, cipher.size)
                val addr = cachedRemoteAddr ?: InetAddress.getByName(target.host)
                synchronized(udpSendLock) {
                    udpSocket.send(DatagramPacket(pktBytes, pktBytes.size, addr, target.udpPort))
                }
            }
        }
    }

    private fun writeLengthPrefixedJson(out: DataOutputStream, jsonText: String) {
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    private fun readLengthPrefixedJson(input: DataInputStream): String {
        val len = input.readInt()
        if (len <= 0 || len > 65536) throw IllegalStateException("Invalid handshake frame length")
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return bytes.toString(Charsets.UTF_8)
    }

    private fun closeSockets() {
        runCatching { tcpOut?.close() }
        runCatching { tcpSocket?.close() }
        runCatching { udpSocket?.close() }
        tcpOut = null
        tcpSocket = null
        udpSocket = null
        cryptoSession = null
        cachedRemoteAddr = null
    }
}
