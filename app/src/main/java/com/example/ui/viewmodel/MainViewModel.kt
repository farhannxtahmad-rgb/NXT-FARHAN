package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.StreamRuntimeManager
import com.example.data.PreferencesRepository
import com.example.firebase.CloudSyncRepository
import com.example.firebase.SavedPairedDevice
import com.example.firebase.UserAudioProfile
import com.example.model.AudioSourceState
import com.example.model.ConnectionState
import com.example.model.DevicePreferencesState
import com.example.model.DiscoveredDevice
import com.example.model.GroupHostState
import com.example.model.IncomingFastPairInvite
import com.example.model.InternetStatus
import com.example.model.PairedDeviceRecord
import com.example.model.PairingPayload
import com.example.model.StreamTelemetry
import com.example.model.SyncSettings
import com.example.model.TransportMode
import com.example.model.UsbDebugStatus
import com.example.model.VolumeState
import com.example.protocol.PairingQrParser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val statusMessage: String = "Ready to pair",
    val connectedPeerName: String? = null,
    val connectedPeerOs: String? = null,
    val discoveredDevices: List<DiscoveredDevice> = emptyList(),
    val isDiscovering: Boolean = false,
    val usbBridgeAvailable: Boolean = false,
    val usbDebugStatus: UsbDebugStatus = UsbDebugStatus(),
    val internetStatus: InternetStatus = InternetStatus(),
    val volumeState: VolumeState = VolumeState(),
    val sourceState: AudioSourceState = AudioSourceState(),
    val syncSettings: SyncSettings = SyncSettings(),
    val telemetry: StreamTelemetry = StreamTelemetry(),
    val devicePrefs: DevicePreferencesState = DevicePreferencesState(),
    val groupHostState: GroupHostState = GroupHostState(),
    val incomingFastPairInvite: IncomingFastPairInvite? = null,
    val isStreamActive: Boolean = false,
    val hostInput: String = "",
    val portInput: String = "52410",
    val udpPortInput: String = "52411",
    val pairingCodeInput: String = "",
    val qrParseError: String? = null,
    val userDisplayName: String = "",
    val userEmail: String? = null,
    val savedCloudDevices: List<SavedPairedDevice> = emptyList(),
    val cloudSyncStatus: String = "Syncing...",
    val cloudError: String? = null
)

class MainViewModel(
    appContext: Context,
    private val cloudRepo: CloudSyncRepository,
    private val currentUserId: String,
    val userDisplayName: String,
    val userEmail: String?
) : ViewModel() {

    private val prefsRepo = PreferencesRepository(appContext.applicationContext)
    private val runtime = StreamRuntimeManager.getInstance(appContext.applicationContext)

    private val _hostInput = MutableStateFlow("")
    private val _portInput = MutableStateFlow("52410")
    private val _udpPortInput = MutableStateFlow("52411")
    private val _pairingCodeInput = MutableStateFlow("")
    private val _qrParseError = MutableStateFlow<String?>(null)
    private val _suppressAutoPair = MutableStateFlow(false)
    private val _savedCloudDevices = MutableStateFlow<List<SavedPairedDevice>>(emptyList())
    private val _cloudSyncStatus = MutableStateFlow("Syncing...")
    private val _cloudError = MutableStateFlow<String?>(null)

    @Volatile
    private var autoPairInFlight = false
    @Volatile
    private var hasHydratedFromCloud = false
    private var volumeSyncJob: Job? = null

    private val syncSettingsFlow = prefsRepo.syncSettingsFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        SyncSettings()
    )
    private val devicePrefsFlow = prefsRepo.devicePreferencesFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        DevicePreferencesState()
    )

    val uiState: StateFlow<MainUiState> = combine(
        runtime.streamClient.connectionState,
        runtime.streamClient.statusMessage,
        runtime.streamClient.connectedPeerName,
        runtime.streamClient.connectedPeerOs,
        runtime.nsdDiscovery.devices,
        runtime.nsdDiscovery.isDiscovering,
        runtime.nsdDiscovery.usbBridgeAvailable,
        runtime.usbDebugMonitor.status,
        runtime.volumeState,
        runtime.sourceState,
        syncSettingsFlow,
        runtime.telemetry,
        devicePrefsFlow,
        runtime.groupHostState,
        runtime.nsdDiscovery.incomingInvite,
        runtime.isStreamActive,
        _hostInput,
        _portInput,
        _udpPortInput,
        _pairingCodeInput,
        _qrParseError,
        runtime.internetMonitor.status,
        _savedCloudDevices,
        _cloudSyncStatus,
        _cloudError
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val usbStatus = values[7] as UsbDebugStatus
        @Suppress("UNCHECKED_CAST")
        MainUiState(
            connectionState = values[0] as ConnectionState,
            statusMessage = values[1] as String,
            connectedPeerName = values[2] as String?,
            connectedPeerOs = values[3] as String?,
            discoveredDevices = values[4] as List<DiscoveredDevice>,
            isDiscovering = values[5] as Boolean,
            usbBridgeAvailable = (values[6] as Boolean) || usbStatus.isBridgeReachable,
            usbDebugStatus = usbStatus,
            internetStatus = values[21] as InternetStatus,
            volumeState = values[8] as VolumeState,
            sourceState = values[9] as AudioSourceState,
            syncSettings = values[10] as SyncSettings,
            telemetry = values[11] as StreamTelemetry,
            devicePrefs = values[12] as DevicePreferencesState,
            groupHostState = values[13] as GroupHostState,
            incomingFastPairInvite = values[14] as IncomingFastPairInvite?,
            isStreamActive = values[15] as Boolean,
            hostInput = values[16] as String,
            portInput = values[17] as String,
            udpPortInput = values[18] as String,
            pairingCodeInput = values[19] as String,
            qrParseError = values[20] as String?,
            userDisplayName = userDisplayName,
            userEmail = userEmail,
            savedCloudDevices = values[22] as List<SavedPairedDevice>,
            cloudSyncStatus = values[23] as String,
            cloudError = values[24] as String?
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        MainUiState(userDisplayName = userDisplayName, userEmail = userEmail)
    )

    init {
        viewModelScope.launch {
            val savedVol = prefsRepo.volumeDefaultsFlow.first()
            val savedPrefs = prefsRepo.devicePreferencesFlow.first()
            val savedSync = prefsRepo.syncSettingsFlow.first()
            runtime.setAndroidVolume(savedVol.androidVolume, muted = false)
            runtime.setLaptopVolume(savedVol.laptopVolume, muted = false)
            runtime.setLinkVolumes(savedVol.linkVolumes)
            runtime.applySyncSettings(savedSync)

            cloudRepo.ensureUserProfile(
                userId = currentUserId,
                displayName = userDisplayName,
                email = userEmail,
                prefs = savedPrefs,
                sync = savedSync,
                volume = savedVol
            ).onSuccess {
                _cloudSyncStatus.value = "Synced to Cloud"
                _cloudError.value = null
            }.onFailure { err ->
                _cloudSyncStatus.value = "Offline / Sync Error"
                _cloudError.value = err.localizedMessage ?: "Unable to initialize cloud profile."
            }
        }

        // Observe authenticated user's cloud audio profile
        viewModelScope.launch {
            cloudRepo.observeUserProfile(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _cloudSyncStatus.value = "Offline / Sync Error"
                    _cloudError.value = firestoreError?.localizedMessage
                        ?: error.localizedMessage
                        ?: "Unable to sync audio profile with Cloud Firestore."
                }
                .collect { profile ->
                    if (profile != null) {
                        _cloudSyncStatus.value = "Synced to Cloud"
                        _cloudError.value = null
                        if (!hasHydratedFromCloud) {
                            hasHydratedFromCloud = true
                            hydrateLocalStateFromCloud(profile)
                        }
                    }
                }
        }

        // Observe authenticated user's cloud-synced paired companion devices
        viewModelScope.launch {
            cloudRepo.observeSavedDevices(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _cloudSyncStatus.value = "Offline / Sync Error"
                    _cloudError.value = firestoreError?.localizedMessage
                        ?: error.localizedMessage
                        ?: "Unable to sync saved devices with Cloud Firestore."
                }
                .collect { devices ->
                    _savedCloudDevices.value = devices.sortedByDescending { it.favorite }
                    _cloudSyncStatus.value = "Synced to Cloud"
                }
        }

        viewModelScope.launch {
            prefsRepo.devicePreferencesFlow.collect { prefs ->
                runtime.internetMonitor.setAutoRunJobEnabled(prefs.autoRunOnInternet)
                if (prefs.autoRunOnInternet && runtime.internetMonitor.status.value.isConnected) {
                    runtime.nsdDiscovery.startDiscovery()
                }
                if (_hostInput.value.isBlank() && prefs.lastPairedDevice != null) {
                    _hostInput.value = prefs.lastPairedDevice.host
                    _portInput.value = prefs.lastPairedDevice.controlPort.toString()
                    _udpPortInput.value = prefs.lastPairedDevice.udpPort.toString()
                }
            }
        }

        // Automatically activate discovery & fast-reconnect whenever internet connects
        viewModelScope.launch {
            runtime.internetMonitor.internetConnectedEvents.collect { netStatus ->
                val prefs = devicePrefsFlow.value
                if (!prefs.autoRunOnInternet || !netStatus.isConnected) return@collect
                _suppressAutoPair.value = false
                runtime.nsdDiscovery.restartDiscovery()
                val conn = runtime.streamClient.connectionState.value
                val canReconnect = conn == ConnectionState.DISCONNECTED || conn == ConnectionState.ERROR
                val last = prefs.lastPairedDevice
                if (prefs.autoReconnect &&
                    canReconnect &&
                    !autoPairInFlight &&
                    last != null &&
                    last.host.isNotBlank() &&
                    last.host != "127.0.0.1" &&
                    !last.host.equals("localhost", ignoreCase = true)
                ) {
                    oneClickPairEndpoint(
                        host = last.host,
                        controlPort = last.controlPort,
                        isUsb = false
                    )
                }
            }
        }

        viewModelScope.launch {
            runtime.streamClient.connectionState.collect { conn ->
                if (conn == ConnectionState.CONNECTED) {
                    val peerName = runtime.streamClient.connectedPeerName.value ?: "Desktop"
                    val peerOs = runtime.streamClient.connectedPeerOs.value ?: "Desktop"
                    val host = _hostInput.value.ifBlank { "127.0.0.1" }
                    val port = _portInput.value.toIntOrNull() ?: 52410
                    val udp = _udpPortInput.value.toIntOrNull() ?: 52411
                    val record = PairedDeviceRecord(
                        name = peerName,
                        host = host,
                        controlPort = port,
                        udpPort = udp,
                        os = peerOs,
                        lastTransport = devicePrefsFlow.value.preferredTransport.name,
                        lastPairedEpochMs = System.currentTimeMillis()
                    )
                    prefsRepo.saveLastPairedDevice(record)
                    cloudRepo.upsertPairedDevice(currentUserId, record).onFailure { err ->
                        _cloudError.value = err.localizedMessage ?: "Failed to save device to cloud."
                    }
                }
            }
        }

        // Fresh USB Debugging toggle or USB cable attach re-enables USB auto-connect
        viewModelScope.launch {
            runtime.usbDebugMonitor.usbReadyEvents.collect {
                if (devicePrefsFlow.value.autoPairUsb) {
                    _suppressAutoPair.value = false
                }
            }
        }

        // Auto-Connect to laptop whenever USB Debugging is ON and the USB ADB reverse bridge is reachable
        viewModelScope.launch {
            combine(
                runtime.usbDebugMonitor.status,
                runtime.nsdDiscovery.usbBridgeAvailable,
                devicePrefsFlow,
                runtime.streamClient.connectionState,
                _suppressAutoPair
            ) { usbStatus, nsdUsbReady, prefs, conn, suppressed ->
                val canConnect = conn == ConnectionState.DISCONNECTED || conn == ConnectionState.ERROR
                val bridgeReady = usbStatus.isBridgeReachable || nsdUsbReady
                usbStatus.isUsbDebuggingEnabled && bridgeReady && prefs.autoPairUsb && canConnect && !suppressed
            }.collect { shouldAutoPairUsb ->
                if (shouldAutoPairUsb && !autoPairInFlight) {
                    oneClickPairUsb()
                }
            }
        }

        // Auto-Pair over Wi-Fi when Windows sends an invite or advertises 1-Click Fast Pair
        viewModelScope.launch {
            combine(
                runtime.nsdDiscovery.incomingInvite,
                runtime.nsdDiscovery.devices,
                devicePrefsFlow,
                runtime.streamClient.connectionState,
                _suppressAutoPair
            ) { invite, devices, prefs, conn, suppressed ->
                Triple(invite, devices, prefs.autoPairWifi && conn == ConnectionState.DISCONNECTED && !suppressed)
            }.collect { (invite, devices, canAutoWifi) ->
                if (!canAutoWifi || autoPairInFlight) return@collect
                if (invite != null) {
                    acceptFastPairInvite()
                } else {
                    val fastLaptop = devices.firstOrNull { !it.isUsb && it.oneClickPair }
                    if (fastLaptop != null) {
                        oneClickPairDevice(fastLaptop)
                    }
                }
            }
        }
    }

    private suspend fun hydrateLocalStateFromCloud(profile: UserAudioProfile) {
        val transport = TransportMode.entries
            .firstOrNull { it.name == profile.preferredTransport } ?: TransportMode.WIFI
        prefsRepo.savePreferredTransport(transport)
        prefsRepo.saveAutoReconnect(profile.autoReconnect)
        prefsRepo.saveAutoPairWifi(profile.autoPairWifi)
        prefsRepo.saveAutoPairUsb(profile.autoPairUsb)
        prefsRepo.saveAutoRunOnInternet(profile.autoRunOnInternet)
        prefsRepo.saveKeepAwake(profile.keepScreenAwake)
        prefsRepo.saveBatterySaverAudio(profile.batterySaverAudio)

        val restoredSync = SyncSettings(
            targetBufferMs = profile.targetBufferMs.toInt().coerceIn(10, 200),
            latencyCalibrationMs = profile.latencyCalibrationMs.toInt().coerceIn(-200, 200),
            adaptiveBuffering = profile.adaptiveBuffering,
            driftCorrection = profile.driftCorrection,
            lowLatencyMode = profile.lowLatencyMode,
            useTcpAudioFallback = profile.useTcpAudioFallback
        )
        prefsRepo.saveSyncSettings(restoredSync)
        runtime.applySyncSettings(restoredSync)

        val restoredVol = VolumeState(
            laptopVolume = profile.laptopVolume.toFloat().coerceIn(0f, 1f),
            androidVolume = profile.androidVolume.toFloat().coerceIn(0f, 1f),
            linkVolumes = profile.linkVolumes
        )
        prefsRepo.saveVolumes(restoredVol)
        runtime.setAndroidVolume(restoredVol.androidVolume, muted = false)
        runtime.setLaptopVolume(restoredVol.laptopVolume, muted = false)
        runtime.setLinkVolumes(restoredVol.linkVolumes)
    }

    private fun syncDevicePreferencesToCloud() {
        viewModelScope.launch {
            val latest = prefsRepo.devicePreferencesFlow.first()
            cloudRepo.updateDevicePreferences(currentUserId, latest).onFailure { err ->
                _cloudError.value = err.localizedMessage ?: "Failed to sync preferences."
            }
        }
    }

    private fun scheduleVolumeCloudSync() {
        volumeSyncJob?.cancel()
        volumeSyncJob = viewModelScope.launch {
            delay(400L)
            cloudRepo.updateVolumeDefaults(currentUserId, runtime.volumeState.value)
                .onFailure { err ->
                    _cloudError.value = err.localizedMessage ?: "Failed to sync volume defaults."
                }
        }
    }

    fun markWelcomeCompleted() {
        viewModelScope.launch { prefsRepo.setWelcomeCompleted() }
    }

    fun startDiscovery() {
        runtime.nsdDiscovery.startDiscovery()
        viewModelScope.launch {
            val port = _portInput.value.toIntOrNull() ?: 52410
            runtime.nsdDiscovery.probeUsbBridge(port)
        }
    }

    fun stopDiscovery() {
        val prefs = devicePrefsFlow.value
        val keepAliveForInternet = prefs.autoRunOnInternet && runtime.internetMonitor.status.value.isConnected
        if (!keepAliveForInternet && !prefs.autoPairWifi) {
            runtime.nsdDiscovery.stopDiscovery()
        }
    }

    fun refreshUsbBridge() {
        _suppressAutoPair.value = false
        val port = _portInput.value.toIntOrNull() ?: 52410
        runtime.usbDebugMonitor.refreshNow(port)
        viewModelScope.launch {
            runtime.nsdDiscovery.probeUsbBridge(port)
        }
    }

    fun setAppInForeground(inForeground: Boolean) {
        runtime.isAppInForeground = inForeground
        if (inForeground) {
            val port = _portInput.value.toIntOrNull() ?: 52410
            runtime.usbDebugMonitor.refreshNow(port)
            val net = runtime.internetMonitor.refreshNow()
            if (devicePrefsFlow.value.autoRunOnInternet && net.isConnected) {
                runtime.nsdDiscovery.startDiscovery()
            }
        }
    }

    fun toggleGroupHost(enable: Boolean) {
        if (enable) {
            runtime.startGroupHost()
        } else {
            runtime.stopGroupHost()
        }
    }

    fun rotateGroupHostCode() {
        runtime.rotateGroupHostCode()
    }

    fun disconnectGroupPeer(peerId: String) {
        runtime.disconnectGroupPeer(peerId)
    }

    fun acceptFastPairInvite() {
        val invite = runtime.nsdDiscovery.incomingInvite.value ?: return
        _suppressAutoPair.value = false
        _hostInput.value = invite.hostIp
        _portInput.value = invite.controlPort.toString()
        _udpPortInput.value = invite.udpPort.toString()
        _pairingCodeInput.value = invite.pairingCode
        _qrParseError.value = null
        setPreferredTransport(TransportMode.WIFI)
        runtime.nsdDiscovery.dismissIncomingInvite()
        connectManual(transportOverride = TransportMode.WIFI)
    }

    fun dismissFastPairInvite() {
        runtime.nsdDiscovery.dismissIncomingInvite()
    }

    fun oneClickPairUsb() {
        val port = _portInput.value.toIntOrNull() ?: 52410
        oneClickPairEndpoint(
            host = "127.0.0.1",
            controlPort = port,
            isUsb = true
        )
    }

    fun oneClickPairDevice(device: DiscoveredDevice) {
        oneClickPairEndpoint(
            host = device.host,
            controlPort = device.controlPort,
            isUsb = device.isUsb
        )
    }

    fun connectSavedCloudDevice(device: SavedPairedDevice) {
        val isUsb = device.lastTransport == TransportMode.USB_ADB.name ||
            device.host == "127.0.0.1" ||
            device.host.equals("localhost", ignoreCase = true)
        _hostInput.value = device.host
        _portInput.value = device.controlPort.toString()
        _udpPortInput.value = device.udpPort.toString()
        setPreferredTransport(if (isUsb) TransportMode.USB_ADB else TransportMode.WIFI)
        oneClickPairEndpoint(
            host = device.host,
            controlPort = device.controlPort.toInt().coerceIn(1, 65535),
            isUsb = isUsb
        )
    }

    fun toggleFavoriteCloudDevice(device: SavedPairedDevice) {
        viewModelScope.launch {
            cloudRepo.toggleFavoriteDevice(currentUserId, device.id, !device.favorite)
                .onFailure { err ->
                    _cloudError.value = err.localizedMessage ?: "Failed to update favorite device."
                }
        }
    }

    fun deleteSavedCloudDevice(deviceId: String) {
        viewModelScope.launch {
            cloudRepo.deleteSavedDevice(currentUserId, deviceId)
                .onFailure { err ->
                    _cloudError.value = err.localizedMessage ?: "Failed to remove saved device."
                }
        }
    }

    fun clearCloudError() {
        _cloudError.value = null
    }

    fun prepareForSignOut() {
        _suppressAutoPair.value = true
        volumeSyncJob?.cancel()
        runtime.disconnectAll()
        runtime.nsdDiscovery.stopDiscovery()
    }

    private fun oneClickPairEndpoint(host: String, controlPort: Int, isUsb: Boolean) {
        if (autoPairInFlight) return
        _suppressAutoPair.value = false
        autoPairInFlight = true
        viewModelScope.launch {
            try {
                val payload = runtime.nsdDiscovery.requestFastPairOverTcp(
                    host = host,
                    controlPort = controlPort,
                    transport = if (isUsb) "USB" else "WIFI"
                )
                if (payload != null) {
                    _hostInput.value = payload.host
                    _portInput.value = payload.controlPort.toString()
                    _udpPortInput.value = payload.udpPort.toString()
                    _pairingCodeInput.value = payload.pairingCode
                    _qrParseError.value = null
                    val chosenTransport = if (isUsb) TransportMode.USB_ADB else TransportMode.WIFI
                    setPreferredTransport(chosenTransport)
                    connectManual(transportOverride = chosenTransport)
                }
            } finally {
                autoPairInFlight = false
            }
        }
    }

    fun selectDiscoveredDevice(device: DiscoveredDevice) {
        _hostInput.value = device.host
        _portInput.value = device.controlPort.toString()
        _udpPortInput.value = device.udpPort.toString()
        if (device.isUsb) {
            setPreferredTransport(TransportMode.USB_ADB)
        } else {
            setPreferredTransport(TransportMode.WIFI)
        }
        when {
            device.oneClickPair || device.isUsb -> oneClickPairDevice(device)
            _pairingCodeInput.value.length == 6 -> connectManual()
        }
    }

    fun updateHostInput(value: String) {
        _hostInput.value = value
    }

    fun updatePortInput(value: String) {
        val filtered = value.filter { it.isDigit() }
        _portInput.value = filtered
        filtered.toIntOrNull()?.let { runtime.usbDebugMonitor.setControlPort(it) }
    }

    fun updateUdpPortInput(value: String) {
        _udpPortInput.value = value.filter { it.isDigit() }
    }

    fun updatePairingCodeInput(value: String) {
        _pairingCodeInput.value = value.filter { it.isDigit() }.take(6)
        _qrParseError.value = null
    }

    fun handleScannedQr(rawQr: String): Boolean {
        val payload: PairingPayload = PairingQrParser.parse(rawQr) ?: run {
            _qrParseError.value = "Unrecognized QR format. Expected Fam Sound Tracker pairing QR."
            return false
        }
        _suppressAutoPair.value = false
        _qrParseError.value = null
        _hostInput.value = payload.host
        _portInput.value = payload.controlPort.toString()
        _udpPortInput.value = payload.udpPort.toString()
        _pairingCodeInput.value = payload.pairingCode
        val transport = if (payload.host == "127.0.0.1" || payload.host.equals("localhost", ignoreCase = true)) {
            TransportMode.USB_ADB
        } else {
            TransportMode.WIFI
        }
        setPreferredTransport(transport)
        connectManual(transportOverride = transport)
        return true
    }

    fun clearQrError() {
        _qrParseError.value = null
    }

    fun connectManual(transportOverride: TransportMode? = null) {
        val transport = transportOverride ?: devicePrefsFlow.value.preferredTransport
        val host = if (transport == TransportMode.USB_ADB && _hostInput.value.isBlank()) {
            "127.0.0.1"
        } else {
            _hostInput.value.trim()
        }
        val controlPort = _portInput.value.toIntOrNull() ?: 52410
        val udpPort = _udpPortInput.value.toIntOrNull() ?: 52411
        val code = _pairingCodeInput.value.trim()
        if (host.isBlank() || code.length != 6) return

        runtime.connectAndStartStream(
            host = host,
            controlPort = controlPort,
            udpPort = udpPort,
            pairingCode = code,
            transportMode = transport,
            syncSettings = syncSettingsFlow.value,
            autoReconnect = devicePrefsFlow.value.autoReconnect
        )
    }

    fun disconnect() {
        _suppressAutoPair.value = true
        runtime.disconnectAll()
    }

    fun toggleStreamPlayback() {
        if (runtime.isStreamActive.value) {
            runtime.pausePlaybackStream()
        } else {
            runtime.startPlaybackStream()
        }
    }

    fun setAndroidVolume(value: Float) {
        runtime.setAndroidVolume(value)
        if (runtime.volumeState.value.linkVolumes) {
            runtime.setLaptopVolume(value)
        }
        viewModelScope.launch { prefsRepo.saveVolumes(runtime.volumeState.value) }
        scheduleVolumeCloudSync()
    }

    fun setLaptopVolume(value: Float) {
        runtime.setLaptopVolume(value)
        if (runtime.volumeState.value.linkVolumes) {
            runtime.setAndroidVolume(value)
        }
        viewModelScope.launch { prefsRepo.saveVolumes(runtime.volumeState.value) }
        scheduleVolumeCloudSync()
    }

    fun toggleAndroidMute() {
        runtime.toggleAndroidMute()
    }

    fun toggleLaptopMute() {
        runtime.toggleLaptopMute()
    }

    fun toggleLinkVolumes(linked: Boolean) {
        runtime.setLinkVolumes(linked)
        viewModelScope.launch { prefsRepo.saveVolumes(runtime.volumeState.value) }
        scheduleVolumeCloudSync()
    }

    fun resetVolumes() {
        runtime.resetVolumes()
        viewModelScope.launch { prefsRepo.saveVolumes(runtime.volumeState.value) }
        scheduleVolumeCloudSync()
    }

    fun updateSyncSettings(updated: SyncSettings) {
        runtime.applySyncSettings(updated)
        viewModelScope.launch {
            prefsRepo.saveSyncSettings(updated)
            cloudRepo.updateSyncSettings(currentUserId, updated).onFailure { err ->
                _cloudError.value = err.localizedMessage ?: "Failed to sync calibration settings."
            }
        }
    }

    fun triggerCalibrationPulse() {
        runtime.triggerCalibrationPulse()
    }

    fun updateAudioSources(updated: AudioSourceState) {
        runtime.updateAudioSources(updated)
    }

    fun setPreferredTransport(mode: TransportMode) {
        if (mode == TransportMode.USB_ADB) {
            _hostInput.value = "127.0.0.1"
        }
        viewModelScope.launch {
            prefsRepo.savePreferredTransport(mode)
            syncDevicePreferencesToCloud()
        }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.saveAutoReconnect(enabled)
            syncDevicePreferencesToCloud()
        }
    }

    fun setAutoPairWifi(enabled: Boolean) {
        if (enabled) _suppressAutoPair.value = false
        viewModelScope.launch {
            prefsRepo.saveAutoPairWifi(enabled)
            syncDevicePreferencesToCloud()
        }
    }

    fun setAutoPairUsb(enabled: Boolean) {
        if (enabled) _suppressAutoPair.value = false
        viewModelScope.launch {
            prefsRepo.saveAutoPairUsb(enabled)
            syncDevicePreferencesToCloud()
        }
    }

    fun setAutoRunOnInternet(enabled: Boolean) {
        runtime.internetMonitor.setAutoRunJobEnabled(enabled)
        if (enabled) {
            _suppressAutoPair.value = false
            val net = runtime.internetMonitor.refreshNow()
            if (net.isConnected) {
                runtime.nsdDiscovery.startDiscovery()
            }
        }
        viewModelScope.launch {
            prefsRepo.saveAutoRunOnInternet(enabled)
            syncDevicePreferencesToCloud()
        }
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.saveKeepAwake(enabled)
            syncDevicePreferencesToCloud()
        }
    }

    fun setBatterySaverAudio(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.saveBatterySaverAudio(enabled)
            val current = syncSettingsFlow.value
            val tuned = if (enabled) {
                current.copy(lowLatencyMode = false, targetBufferMs = maxOf(current.targetBufferMs, 60))
            } else {
                current.copy(lowLatencyMode = true, targetBufferMs = minOf(current.targetBufferMs, 35))
            }
            prefsRepo.saveSyncSettings(tuned)
            runtime.applySyncSettings(tuned)
            cloudRepo.updateSyncSettings(
                userId = currentUserId,
                sync = tuned,
                batterySaverAudio = enabled
            ).onFailure { err ->
                _cloudError.value = err.localizedMessage ?: "Failed to sync battery audio setting."
            }
        }
    }

    fun forgetLastPairedDevice() {
        viewModelScope.launch { prefsRepo.saveLastPairedDevice(null) }
    }

    override fun onCleared() {
        super.onCleared()
        volumeSyncJob?.cancel()
        if (!devicePrefsFlow.value.autoRunOnInternet) {
            runtime.nsdDiscovery.stopDiscovery()
        }
    }
}
