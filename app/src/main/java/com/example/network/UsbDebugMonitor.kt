package com.example.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.model.UsbDebugStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Always-on monitor for Android USB Debugging (Settings.Global.ADB_ENABLED),
 * USB cable attachment (ACTION_USB_STATE / ACTION_POWER_CONNECTED / BATTERY_PLUGGED_USB),
 * and the laptop ADB reverse TCP bridge (127.0.0.1:52410).
 *
 * Requires zero dangerous permissions and triggers immediate auto-connect
 * whenever USB Debugging is turned on and the laptop companion bridge is reachable.
 */
class UsbDebugMonitor(
    private val context: Context,
    private val onBridgeAvailabilityChanged: (reachable: Boolean, port: Int) -> Unit = { _, _ -> }
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(
        UsbDebugStatus(
            isUsbDebuggingEnabled = readAdbEnabled(),
            isUsbCableConnected = readUsbPluggedIn(),
            isBridgeReachable = false
        )
    )
    val status: StateFlow<UsbDebugStatus> = _status.asStateFlow()

    private val _usbReadyEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val usbReadyEvents: SharedFlow<Unit> = _usbReadyEvents.asSharedFlow()

    @Volatile
    private var monitorPort: Int = DEFAULT_CONTROL_PORT
    @Volatile
    private var started: Boolean = false

    private var probeJob: Job? = null
    private var adbObserver: ContentObserver? = null
    private var usbReceiver: BroadcastReceiver? = null

    fun start(controlPort: Int = DEFAULT_CONTROL_PORT) {
        monitorPort = controlPort
        if (started) {
            refreshNow(controlPort)
            return
        }
        started = true
        registerAdbSettingObserver()
        registerUsbBroadcastReceiver()
        startBridgeProbeLoop()
    }

    fun setControlPort(port: Int) {
        if (port in 1..65535) {
            monitorPort = port
        }
    }

    fun refreshNow(controlPort: Int = monitorPort) {
        monitorPort = controlPort
        val prev = _status.value
        val adbOn = readAdbEnabled()
        val cableOn = readUsbPluggedIn() || prev.isBridgeReachable
        val becameReady = (!prev.isUsbDebuggingEnabled && adbOn) || (!prev.isUsbCableConnected && cableOn)
        _status.value = prev.copy(
            isUsbDebuggingEnabled = adbOn,
            isUsbCableConnected = cableOn
        )
        if (becameReady && adbOn) {
            _usbReadyEvents.tryEmit(Unit)
        }
        scope.launch {
            probeBridge(controlPort)
        }
    }

    suspend fun probeBridge(port: Int = monitorPort): Boolean = withContext(Dispatchers.IO) {
        val adbOn = readAdbEnabled()
        val cableOn = readUsbPluggedIn()
        val reachable = if (adbOn) {
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 550)
                    true
                }
            }.getOrDefault(false)
        } else {
            false
        }

        val prev = _status.value
        val next = UsbDebugStatus(
            isUsbDebuggingEnabled = adbOn,
            isUsbCableConnected = cableOn || reachable,
            isBridgeReachable = reachable
        )
        if (prev != next) {
            _status.value = next
        }
        if (prev.isBridgeReachable != reachable) {
            onBridgeAvailabilityChanged(reachable, port)
        }
        if (!prev.isBridgeReachable && reachable && adbOn) {
            _usbReadyEvents.tryEmit(Unit)
        }
        reachable
    }

    fun stop() {
        started = false
        probeJob?.cancel()
        probeJob = null
        adbObserver?.let { obs ->
            runCatching { appContext.contentResolver.unregisterContentObserver(obs) }
        }
        adbObserver = null
        usbReceiver?.let { rec ->
            runCatching { appContext.unregisterReceiver(rec) }
        }
        usbReceiver = null
    }

    private fun registerAdbSettingObserver() {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refreshNow(monitorPort)
            }
        }
        adbObserver = observer
        runCatching {
            appContext.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ADB_ENABLED),
                false,
                observer
            )
        }
    }

    private fun registerUsbBroadcastReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val usbConnectedExtra = when (action) {
                    ACTION_USB_STATE -> intent.getBooleanExtra("connected", false)
                    Intent.ACTION_POWER_CONNECTED -> readUsbPluggedIn()
                    Intent.ACTION_POWER_DISCONNECTED -> false
                    else -> readUsbPluggedIn()
                }
                val adbOn = readAdbEnabled()
                val prev = _status.value
                _status.value = prev.copy(
                    isUsbDebuggingEnabled = adbOn,
                    isUsbCableConnected = usbConnectedExtra
                )
                if (usbConnectedExtra && adbOn) {
                    _usbReadyEvents.tryEmit(Unit)
                }
                scope.launch {
                    // Small delay on USB attach to give desktop companion time to establish adb reverse
                    if (usbConnectedExtra) delay(400)
                    probeBridge(monitorPort)
                }
            }
        }
        usbReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_STATE)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        }
    }

    private fun startBridgeProbeLoop() {
        probeJob?.cancel()
        probeJob = scope.launch {
            while (isActive) {
                val reachable = probeBridge(monitorPort)
                val current = _status.value
                val intervalMs = when {
                    current.isUsbDebuggingEnabled && current.isUsbCableConnected && !reachable -> 1200L
                    current.isUsbDebuggingEnabled -> 2200L
                    else -> 3500L
                }
                delay(intervalMs)
            }
        }
    }

    private fun readAdbEnabled(): Boolean = runCatching {
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
    }.getOrDefault(false)

    private fun readUsbPluggedIn(): Boolean = runCatching {
        val batteryIntent = appContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0
    }.getOrDefault(false)

    companion object {
        const val DEFAULT_CONTROL_PORT = 52410
        private const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
    }
}
