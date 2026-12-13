package com.example.protocol

import com.example.model.PairingPayload
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

object PacketCodec {
    const val MAGIC_0: Byte = 0x46 // 'F'
    const val MAGIC_1: Byte = 0x53 // 'S'
    const val PROTOCOL_VERSION: Byte = 1
    const val HEADER_SIZE = 24

    const val TYPE_AUDIO_DOWNLINK: Byte = 0x01
    const val TYPE_AUDIO_UPLINK: Byte = 0x02
    const val TYPE_CLOCK_SYNC_REQ: Byte = 0x03
    const val TYPE_CLOCK_SYNC_RESP: Byte = 0x04
    const val TYPE_CONTROL_JSON: Byte = 0x05

    const val FLAG_STEREO: Int = 1 shl 0
    const val FLAG_ENCRYPTED: Int = 1 shl 1

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    data class PacketHeader(
        val packetType: Byte,
        val flags: Int,
        val sequence: Long,
        val timestampUs: Long,
        val payloadLength: Int
    )

    fun encodeHeader(
        packetType: Byte,
        flags: Int,
        sequence: Long,
        timestampUs: Long,
        payloadLength: Int
    ): ByteArray {
        val buf = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        buf.put(MAGIC_0)
        buf.put(MAGIC_1)
        buf.put(PROTOCOL_VERSION)
        buf.put(packetType)
        buf.putShort((flags and 0xFFFF).toShort())
        buf.putLong(sequence)
        buf.putLong(timestampUs)
        buf.putShort((payloadLength and 0xFFFF).toShort())
        return buf.array()
    }

    fun decodeHeader(bytes: ByteArray, offset: Int = 0): PacketHeader? {
        if (bytes.size - offset < HEADER_SIZE) return null
        val buf = ByteBuffer.wrap(bytes, offset, HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        val m0 = buf.get()
        val m1 = buf.get()
        if (m0 != MAGIC_0 || m1 != MAGIC_1) return null
        val ver = buf.get()
        if (ver != PROTOCOL_VERSION) return null
        val type = buf.get()
        val flags = buf.short.toInt() and 0xFFFF
        val seq = buf.long
        val ts = buf.long
        val payloadLen = buf.short.toInt() and 0xFFFF
        return PacketHeader(
            packetType = type,
            flags = flags,
            sequence = seq,
            timestampUs = ts,
            payloadLength = payloadLen
        )
    }
}

@Serializable
data class HandshakeHello(
    val type: String = "HELLO",
    val deviceName: String,
    val publicKeyB64: String,
    val udpListenPort: Int,
    val useTcpAudio: Boolean = false
)

@Serializable
data class HandshakeChallenge(
    val type: String = "CHALLENGE",
    val sessionId: String,
    val serverName: String,
    val serverOs: String,
    val publicKeyB64: String,
    val saltB64: String,
    val udpPort: Int
)

@Serializable
data class HandshakeAuthProof(
    val type: String = "AUTH_PROOF",
    val proofB64: String
)

@Serializable
data class HandshakeAuthResult(
    val type: String = "AUTH_RESULT",
    val ok: Boolean,
    val serverProofB64: String = "",
    val message: String = ""
)

@Serializable
data class FastPairRequestFrame(
    val type: String = "FAST_PAIR_REQ",
    val deviceName: String,
    val transport: String = "WIFI"
)

@Serializable
data class FastPairGrantFrame(
    val type: String = "FAST_PAIR_GRANT",
    val ok: Boolean,
    val hostName: String = "",
    val serverOs: String = "",
    val controlPort: Int = 52410,
    val udpPort: Int = 52411,
    val pairingCode: String = "",
    val message: String = ""
)

@Serializable
data class ControlEnvelope(
    val command: String,
    val laptopVolume: Float? = null,
    val laptopMuted: Boolean? = null,
    val laptopSystemAudio: Boolean? = null,
    val laptopMicEnabled: Boolean? = null,
    val laptopMicGain: Float? = null,
    val androidMicEnabled: Boolean? = null,
    val targetBufferMs: Int? = null,
    val pingId: Long? = null,
    val message: String? = null
) {
    fun toJsonBytes(): ByteArray = PacketCodec.json.encodeToString(this).toByteArray(Charsets.UTF_8)

    companion object {
        fun fromJsonBytes(bytes: ByteArray): ControlEnvelope? =
            runCatching {
                PacketCodec.json.decodeFromString<ControlEnvelope>(bytes.toString(Charsets.UTF_8))
            }.getOrNull()
    }
}

object PairingQrParser {
    fun parse(raw: String): PairingPayload? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("famsound://pair", ignoreCase = true)) {
            return null
        }
        return runCatching {
            val uri = URI(trimmed)
            val params = (uri.rawQuery ?: "").split("&").mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                    val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                    k to v
                }
            }.toMap()
            val host = params["host"]?.takeIf { it.isNotBlank() } ?: return null
            val port = params["port"]?.toIntOrNull() ?: 52410
            val udp = params["udp"]?.toIntOrNull() ?: 52411
            val code = params["code"]?.filter { it.isDigit() }
                ?.takeIf { it.length == 6 } ?: return null
            val name = params["name"]?.takeIf { it.isNotBlank() } ?: "Desktop"
            PairingPayload(
                host = host,
                controlPort = port,
                udpPort = udp,
                pairingCode = code,
                deviceName = name
            )
        }.getOrNull()
    }

    fun buildUri(payload: PairingPayload): String {
        val host = URLEncoder.encode(payload.host, "UTF-8")
        val name = URLEncoder.encode(payload.deviceName, "UTF-8")
        return "famsound://pair?host=$host&port=${payload.controlPort}&udp=${payload.udpPort}&code=${payload.pairingCode}&name=$name"
    }
}
