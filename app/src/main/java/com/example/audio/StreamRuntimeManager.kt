package com.example.audio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.model.AudioSourceState
import com.example.model.ConnectionState
import com.example.model.GroupHostState
import com.example.model.StreamTelemetry
import com.example.model.SyncSettings
import com.example.model.TransportMode
import com.example.model.VolumeState
import com.example.network.GroupHostServer
import com.example.network.InternetConnectivityMonitor
import com.example.network.NsdDiscoveryManager
import com.example.network.StreamClient
import com.example.network.UsbDebugMonitor
import com.example.protocol.ClockSynchronizer
import com.example.protocol.ControlEnvelope
import com.example.protocol.JitterBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Application-scoped runtime coordinator bridging Network StreamClient, GroupHostServer,
 * AudioPlaybackEngine, AudioMicUploader, NsdDiscoveryManager, and AudioStreamService.
 */
class StreamRuntimeManager private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val clockSynchronizer = ClockSynchronizer()
    val jitterBuffer = JitterBuffer(frameDurationMs = 5, defaultFrameBytes = 960)
    val nsdDiscovery = NsdDiscoveryManager(appContext)
    val internetMonitor = InternetConnectivityMonitor(appContext)
    val usbDebugMonitor = UsbDebugMonitor(appContext) { reachable, port ->
        nsdDiscovery.updateUsbBridgeAvailability(reachable, port)
    }
    @Volatile
    var isAppInForeground: Boolean = false
    val playbackEngine = AudioPlaybackEngine(jitterBuffer, clockSynchronizer)
    val groupHostServer = GroupHostServer(nsdDiscovery)
    val groupHostState: StateFlow<GroupHostState> = groupHostServer.state

    private val _volumeState = MutableStateFlow(VolumeState())
    val volumeState: StateFlow<VolumeState> = _volumeState.asStateFlow()

    private val _sourceState = MutableStateFlow(AudioSourceState())
    val sourceState: StateFlow<AudioSourceState> = _sourceState.asStateFlow()

    private val _telemetry = MutableStateFlow(StreamTelemetry())
    val telemetry: StateFlow<StreamTelemetry> = _telemetry.asStateFlow()

    private val _isStreamActive = MutableStateFlow(false)
    val isStreamActive: StateFlow<Boolean> = _isStreamActive.asStateFlow()

    val streamClient = StreamClient(
        context = appContext,
        clockSynchronizer = clockSynchronizer,
        onAudioDownlink = { seq, tsUs, pcm ->
            if (_isStreamActive.value) {
                jitterBuffer.push(seq, tsUs, pcm)
                if (groupHostServer.state.value.isHosting) {
                    groupHostServer.broadcastAudioFrame(pcm, tsUs)
                }
            }
        },
        onControlMessage = { envelope ->
            handleRemoteControl(envelope)
        }
    )

    val micUploader = AudioMicUploader { pcm, tsUs ->
        if (_sourceState.value.androidMicEnabled) {
            if (streamClient.connectionState.value == ConnectionState.CONNECTED) {
                streamClient.sendUplinkMicFrame(pcm, tsUs)
            }
            if (groupHostServer.state.value.isHosting) {
                groupHostServer.broadcastAudioFrame(pcm, tsUs)
            }
        }
    }

    init {
        usbDebugMonitor.start()
        internetMonitor.start()

        scope.launch {
            combine(
                playbackEngine.metrics,
                streamClient.connectionState,
                streamClient.encryptionActive
            ) { metrics, connState, encrypted ->
                val sync = clockSynchronizer.snapshot()
                val sig = streamClient.readNetworkSignal()
                StreamTelemetry(
                    isStreaming = _isStreamActive.value && connState == ConnectionState.CONNECTED,
                    sampleRateHz = 48000,
                    channels = 2,
                    bitsPerSample = 16,
                    bitrateKbps = 1536,
                    rttMs = sync.rttMs,
                    jitterMs = metrics.jitterMs,
                    clockOffsetMs = sync.offsetUs / 1000f,
                    driftPpm = sync.driftPpm,
                    bufferFillMs = metrics.bufferFillMs,
                    packetsReceived = metrics.packetsReceived,
                    packetsLost = metrics.packetsLost,
                    packetsRecovered = metrics.packetsRecovered,
                    wifiRssiDbm = sig.rssiDbm,
                    wifiLinkSpeedMbps = sig.linkSpeedMbps,
                    signalQualityPercent = if (connState == ConnectionState.CONNECTED) sig.qualityPercent else 0,
                    encryptionActive = encrypted,
                    rmsLevelLeft = metrics.rmsLeft,
                    rmsLevelRight = metrics.rmsRight,
                    spectrumBands = metrics.spectrumBands
                )
            }.collect { _telemetry.value = it }
        }

        // Periodic telemetry refresh even when buffer is idle
        scope.launch {
            while (isActive) {
                if (streamClient.connectionState.value == ConnectionState.CONNECTED) {
                    val sync = clockSynchronizer.snapshot()
                    val sig = streamClient.readNetworkSignal()
                    val cur = _telemetry.value
                    _telemetry.value = cur.copy(
                        rttMs = sync.rttMs,
                        clockOffsetMs = sync.offsetUs / 1000f,
                        driftPpm = sync.driftPpm,
                        wifiRssiDbm = sig.rssiDbm,
                        wifiLinkSpeedMbps = sig.linkSpeedMbps,
                        signalQualityPercent = sig.qualityPercent,
                        encryptionActive = streamClient.encryptionActive.value
                    )
                }
                delay(400)
            }
        }
    }

    fun startGroupHost() {
        groupHostServer.startHosting()
        startForegroundService(withMicrophone = _sourceState.value.androidMicEnabled)
    }

    fun stopGroupHost() {
        groupHostServer.stopHosting()
        if (!_isStreamActive.value) {
            stopForegroundService()
        }
    }

    fun rotateGroupHostCode() {
        groupHostServer.rotatePairingCode()
    }

    fun disconnectGroupPeer(peerId: String) {
        groupHostServer.disconnectPeer(peerId)
    }

    fun connectAndStartStream(
        host: String,
        controlPort: Int,
        udpPort: Int,
        pairingCode: String,
        transportMode: TransportMode,
        syncSettings: SyncSettings,
        autoReconnect: Boolean
    ) {
        applySyncSettings(syncSettings)
        _isStreamActive.value = true
        playbackEngine.start()
        startForegroundService(withMicrophone = _sourceState.value.androidMicEnabled)
        streamClient.connect(
            StreamClient.ConnectionTarget(
                host = host,
                controlPort = controlPort,
                udpPort = udpPort,
                pairingCode = pairingCode,
                transportMode = transportMode,
                useTcpAudio = syncSettings.useTcpAudioFallback,
                autoReconnect = autoReconnect
            )
        )
    }

    fun startPlaybackStream() {
        _isStreamActive.value = true
        playbackEngine.start()
        streamClient.sendControl(ControlEnvelope(command = "STREAM_RESUME"))
        groupHostServer.broadcastControl(ControlEnvelope(command = "STREAM_RESUME"))
        startForegroundService(withMicrophone = _sourceState.value.androidMicEnabled)
    }

    fun pausePlaybackStream() {
        _isStreamActive.value = false
        playbackEngine.stop()
        streamClient.sendControl(ControlEnvelope(command = "STREAM_PAUSE"))
        groupHostServer.broadcastControl(ControlEnvelope(command = "STREAM_PAUSE"))
    }

    fun disconnectAll() {
        _isStreamActive.value = false
        micUploader.stop()
        _sourceState.value = _sourceState.value.copy(androidMicEnabled = false)
        playbackEngine.stop()
        streamClient.disconnect()
        if (!groupHostServer.state.value.isHosting) {
            stopForegroundService()
        }
    }

    fun applySyncSettings(settings: SyncSettings) {
        playbackEngine.updateSyncConfig(
            targetBufferMs = settings.targetBufferMs,
            calibrationOffsetMs = settings.latencyCalibrationMs,
            adaptiveBuffering = settings.adaptiveBuffering,
            driftCorrection = settings.driftCorrection,
            lowLatencyMode = settings.lowLatencyMode
        )
        streamClient.sendControl(
            ControlEnvelope(
                command = "SYNC_CONFIG",
                targetBufferMs = settings.targetBufferMs
            )
        )
    }

    fun setAndroidVolume(volume: Float, muted: Boolean = _volumeState.value.androidMuted) {
        val clamped = volume.coerceIn(0f, 1f)
        _volumeState.value = _volumeState.value.copy(
            androidVolume = clamped,
            androidMuted = muted
        )
        playbackEngine.setVolume(clamped, muted)
        refreshNotification()
    }

    fun setLaptopVolume(volume: Float, muted: Boolean = _volumeState.value.laptopMuted) {
        val clamped = volume.coerceIn(0f, 1f)
        _volumeState.value = _volumeState.value.copy(
            laptopVolume = clamped,
            laptopMuted = muted
        )
        streamClient.sendControl(
            ControlEnvelope(
                command = "SET_VOLUME",
                laptopVolume = clamped,
                laptopMuted = muted
            )
        )
    }

    fun setLinkVolumes(linked: Boolean) {
        _volumeState.value = _volumeState.value.copy(linkVolumes = linked)
    }

    fun resetVolumes() {
        val defaults = VolumeState(
            laptopVolume = 0.85f,
            androidVolume = 0.85f,
            laptopMuted = false,
            androidMuted = false,
            linkVolumes = false
        )
        _volumeState.value = defaults
        playbackEngine.setVolume(defaults.androidVolume, defaults.androidMuted)
        streamClient.sendControl(
            ControlEnvelope(
                command = "SET_VOLUME",
                laptopVolume = defaults.laptopVolume,
                laptopMuted = defaults.laptopMuted
            )
        )
        refreshNotification()
    }

    fun toggleAndroidMute() {
        val next = !_volumeState.value.androidMuted
        setAndroidVolume(_volumeState.value.androidVolume, next)
    }

    fun toggleLaptopMute() {
        val next = !_volumeState.value.laptopMuted
        setLaptopVolume(_volumeState.value.laptopVolume, next)
    }

    fun updateAudioSources(updated: AudioSourceState) {
        val prevMic = _sourceState.value.androidMicEnabled
        _sourceState.value = updated
        micUploader.setGain(updated.androidMicGain)

        if (updated.androidMicEnabled && !prevMic) {
            micUploader.start()
            if (_isStreamActive.value || groupHostServer.state.value.isHosting) {
                startForegroundService(withMicrophone = true)
            }
        } else if (!updated.androidMicEnabled && prevMic) {
            micUploader.stop()
            if (_isStreamActive.value || groupHostServer.state.value.isHosting) {
                startForegroundService(withMicrophone = false)
            }
        }

        streamClient.sendControl(
            ControlEnvelope(
                command = "SET_SOURCES",
                laptopSystemAudio = updated.laptopSystemAudio,
                laptopMicEnabled = updated.laptopMicEnabled,
                laptopMicGain = updated.laptopMicGain,
                androidMicEnabled = updated.androidMicEnabled
            )
        )
    }

    fun triggerCalibrationPulse() {
        val pingId = System.currentTimeMillis()
        streamClient.sendControl(ControlEnvelope(command = "CALIBRATION_PING", pingId = pingId))
        groupHostServer.broadcastControl(ControlEnvelope(command = "CALIBRATION_PING", pingId = pingId))
        playbackEngine.playCalibrationTick()
    }

    private fun handleRemoteControl(envelope: ControlEnvelope) {
        when (envelope.command) {
            "LAPTOP_VOLUME_STATE" -> {
                _volumeState.value = _volumeState.value.copy(
                    laptopVolume = envelope.laptopVolume ?: _volumeState.value.laptopVolume,
                    laptopMuted = envelope.laptopMuted ?: _volumeState.value.laptopMuted
                )
            }
            "CALIBRATION_PING" -> {
                playbackEngine.playCalibrationTick()
            }
        }
    }

    private fun startForegroundService(withMicrophone: Boolean) {
        val intent = Intent(appContext, AudioStreamService::class.java).apply {
            action = AudioStreamService.ACTION_START
            putExtra(AudioStreamService.EXTRA_WITH_MIC, withMicrophone)
        }
        runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    private fun refreshNotification() {
        if (!_isStreamActive.value) return
        val intent = Intent(appContext, AudioStreamService::class.java).apply {
            action = AudioStreamService.ACTION_REFRESH
        }
        runCatching {
            appContext.startService(intent)
        }
    }

    private fun stopForegroundService() {
        val intent = Intent(appContext, AudioStreamService::class.java)
        runCatching {
            appContext.stopService(intent)
        }
    }

    companion object {
        @Volatile
        private var instance: StreamRuntimeManager? = null

        fun getInstance(context: Context): StreamRuntimeManager {
            return instance ?: synchronized(this) {
                instance ?: StreamRuntimeManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
