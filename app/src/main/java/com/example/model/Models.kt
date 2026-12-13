package com.example.model

import kotlinx.serialization.Serializable

enum class TransportMode {
    WIFI,
    USB_ADB
}

enum class ConnectionState {
    DISCONNECTED,
    DISCOVERING,
    PAIRING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

enum class DesktopOs(val label: String) {
    WINDOWS("Windows (WASAPI)"),
    ANDROID_HOST("Android Speaker Group"),
    UNKNOWN("Desktop Companion")
}

@Serializable
data class DiscoveredDevice(
    val id: String,
    val name: String,
    val host: String,
    val controlPort: Int = 52410,
    val udpPort: Int = 52411,
    val os: String = "Desktop",
    val signalDbm: Int? = null,
    val isUsb: Boolean = false,
    val isGroupHost: Boolean = false,
    val peerCount: Int = 0,
    val oneClickPair: Boolean = false
)

@Serializable
data class ConnectedPeerInfo(
    val id: String,
    val name: String,
    val host: String,
    val transport: String = "Wi-Fi UDP",
    val connectedAtMs: Long = System.currentTimeMillis()
)

data class GroupHostState(
    val isHosting: Boolean = false,
    val hostName: String = "Android Host",
    val hostIp: String = "",
    val controlPort: Int = 52410,
    val udpPort: Int = 52411,
    val pairingCode: String = "",
    val pairingUri: String = "",
    val connectedPeers: List<ConnectedPeerInfo> = emptyList(),
    val packetsBroadcast: Long = 0L
)

@Serializable
data class IncomingFastPairInvite(
    val magic: String = "FST1_INVITE",
    val hostName: String,
    val hostIp: String,
    val controlPort: Int = 52410,
    val udpPort: Int = 52411,
    val pairingCode: String,
    val os: String = "Windows (WASAPI)",
    val receivedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class PhonePresenceBeacon(
    val magic: String = "FST1_PHONE",
    val id: String,
    val name: String,
    val ip: String,
    val invitePort: Int = 52414,
    val isGroupHost: Boolean = false
)

@Serializable
data class PairedDeviceRecord(
    val name: String,
    val host: String,
    val controlPort: Int,
    val udpPort: Int,
    val os: String,
    val lastTransport: String,
    val lastPairedEpochMs: Long
)

data class PairingPayload(
    val host: String,
    val controlPort: Int,
    val udpPort: Int,
    val pairingCode: String,
    val deviceName: String = "Desktop"
)

data class VolumeState(
    val laptopVolume: Float = 0.85f,
    val androidVolume: Float = 0.85f,
    val laptopMuted: Boolean = false,
    val androidMuted: Boolean = false,
    val linkVolumes: Boolean = false
)

data class AudioSourceState(
    val laptopSystemAudio: Boolean = true,
    val laptopMicEnabled: Boolean = false,
    val androidMicEnabled: Boolean = false,
    val laptopMicGain: Float = 0.75f,
    val androidMicGain: Float = 0.75f
)

data class SyncSettings(
    val targetBufferMs: Int = 35,
    val latencyCalibrationMs: Int = 0,
    val adaptiveBuffering: Boolean = true,
    val driftCorrection: Boolean = true,
    val lowLatencyMode: Boolean = true,
    val useTcpAudioFallback: Boolean = false
)

data class StreamTelemetry(
    val isStreaming: Boolean = false,
    val sampleRateHz: Int = 48000,
    val channels: Int = 2,
    val bitsPerSample: Int = 16,
    val bitrateKbps: Int = 1536,
    val rttMs: Float = 0f,
    val jitterMs: Float = 0f,
    val clockOffsetMs: Float = 0f,
    val driftPpm: Float = 0f,
    val bufferFillMs: Float = 0f,
    val packetsReceived: Long = 0L,
    val packetsLost: Long = 0L,
    val packetsRecovered: Long = 0L,
    val wifiRssiDbm: Int? = null,
    val wifiLinkSpeedMbps: Int? = null,
    val signalQualityPercent: Int = 0,
    val encryptionActive: Boolean = false,
    val rmsLevelLeft: Float = 0f,
    val rmsLevelRight: Float = 0f,
    val spectrumBands: List<Float> = List(24) { 0f }
)

data class DevicePreferencesState(
    val preferredTransport: TransportMode = TransportMode.WIFI,
    val autoReconnect: Boolean = true,
    val autoPairWifi: Boolean = true,
    val autoPairUsb: Boolean = true,
    val autoRunOnInternet: Boolean = true,
    val keepScreenAwakeWhileStreaming: Boolean = false,
    val batterySaverAudioMode: Boolean = false,
    val hasCompletedWelcome: Boolean = false,
    val lastPairedDevice: PairedDeviceRecord? = null
)

data class UsbDebugStatus(
    val isUsbDebuggingEnabled: Boolean = false,
    val isUsbCableConnected: Boolean = false,
    val isBridgeReachable: Boolean = false
)

data class InternetStatus(
    val isConnected: Boolean = false,
    val isWifi: Boolean = false,
    val transportLabel: String = "Offline"
)


