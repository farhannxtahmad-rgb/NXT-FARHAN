package com.example.network

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.model.InternetStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tracks active internet connectivity (Wi-Fi / Cellular / Ethernet) using Android's
 * Play-compliant ConnectivityManager.NetworkCallback and manages the companion
 * JobScheduler trigger so Fam Sound Tracker wakes and prepares discovery automatically
 * whenever the phone connects to the internet.
 */
class InternetConnectivityMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val jobScheduler =
        appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler

    private val _status = MutableStateFlow(readCurrentStatus())
    val status: StateFlow<InternetStatus> = _status.asStateFlow()

    private val _internetConnectedEvents = MutableSharedFlow<InternetStatus>(extraBufferCapacity = 4)
    val internetConnectedEvents: SharedFlow<InternetStatus> = _internetConnectedEvents.asSharedFlow()

    private val started = AtomicBoolean(false)
    @Volatile
    private var autoRunEnabled: Boolean = true
    @Volatile
    private var lastNetworkHandle: Long? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = _status.value
            val current = readCurrentStatus(network)
            val handle = runCatching { network.networkHandle }.getOrNull()
            _status.value = current
            if (current.isConnected && (!previous.isConnected || handle != lastNetworkHandle)) {
                lastNetworkHandle = handle
                _internetConnectedEvents.tryEmit(current)
            }
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            val previous = _status.value
            val current = buildStatus(networkCapabilities)
            _status.value = current
            if (current.isConnected && (!previous.isConnected || (current.isWifi && !previous.isWifi))) {
                lastNetworkHandle = runCatching { network.networkHandle }.getOrNull()
                _internetConnectedEvents.tryEmit(current)
            }
        }

        override fun onLost(network: Network) {
            val current = readCurrentStatus()
            _status.value = current
            if (!current.isConnected) {
                lastNetworkHandle = null
                if (autoRunEnabled) {
                    scheduleAutoRunJob()
                }
            }
        }
    }

    fun start() {
        if (started.getAndSet(true)) return
        refreshNow()
        runCatching {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        }
    }

    fun refreshNow(): InternetStatus {
        val previous = _status.value
        val current = readCurrentStatus()
        _status.value = current
        if (current.isConnected && !previous.isConnected) {
            _internetConnectedEvents.tryEmit(current)
        }
        return current
    }

    fun setAutoRunJobEnabled(enabled: Boolean) {
        autoRunEnabled = enabled
        if (enabled) {
            if (!_status.value.isConnected) {
                scheduleAutoRunJob()
            }
        } else {
            cancelAutoRunJob()
        }
    }

    fun scheduleAutoRunJob() {
        val scheduler = jobScheduler ?: return
        runCatching {
            val component = ComponentName(appContext, NetworkAutoRunJobService::class.java)
            val info = JobInfo.Builder(JOB_ID_INTERNET_AUTORUN, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(false)
                .build()
            scheduler.schedule(info)
        }
    }

    fun cancelAutoRunJob() {
        runCatching {
            jobScheduler?.cancel(JOB_ID_INTERNET_AUTORUN)
        }
    }

    private fun readCurrentStatus(preferredNetwork: Network? = null): InternetStatus {
        val cm = connectivityManager ?: return InternetStatus()
        val network = preferredNetwork ?: cm.activeNetwork ?: return InternetStatus()
        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
            ?: return InternetStatus()
        return buildStatus(caps)
    }

    private fun buildStatus(caps: NetworkCapabilities): InternetStatus {
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) return InternetStatus()
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val label = when {
            isWifi -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Internet"
        }
        return InternetStatus(
            isConnected = true,
            isWifi = isWifi,
            transportLabel = label
        )
    }

    companion object {
        const val JOB_ID_INTERNET_AUTORUN = 52419
    }
}
