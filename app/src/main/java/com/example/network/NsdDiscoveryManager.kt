package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.model.DiscoveredDevice
import com.example.model.IncomingFastPairInvite
import com.example.model.PairingPayload
import com.example.model.PhonePresenceBeacon
import com.example.protocol.FastPairGrantFrame
import com.example.protocol.FastPairRequestFrame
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class FastBeaconPayload(
    val magic: String = "FST1_BEACON",
    val id: String,
    val name: String,
    val host: String,
    val controlPort: Int,
    val udpPort: Int,
    val os: String,
    val isGroupHost: Boolean = false,
    val peerCount: Int = 0,
    val oneClickPair: Boolean = false
)

/**
 * Dual-mode LAN discovery & Fast-Pair Invite manager:
 * 1) Instant UDP Fast-Beacon listener (port 52413) for sub-second Wi-Fi discovery across laptops & phones
 * 2) Bidirectional Fast-Pair channel (port 52414): broadcasts phone presence so Windows/Laptops see this phone
 *    live and can send 1-tap encrypted pairing invites directly to the phone
 * 3) Android NsdManager DNS-SD (_famsound._tcp.) discovery & Group Host service registration
 * 4) USB ADB reverse bridge probe (127.0.0.1:52410)
 */
class NsdDiscoveryManager(private val context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _incomingInvite = MutableStateFlow<IncomingFastPairInvite?>(null)
    val incomingInvite: StateFlow<IncomingFastPairInvite?> = _incomingInvite.asStateFlow()

    private val _usbBridgeAvailable = MutableStateFlow(false)
    val usbBridgeAvailable: StateFlow<Boolean> = _usbBridgeAvailable.asStateFlow()

    private val discoveredMap = ConcurrentHashMap<String, DiscoveredDevice>()
    private val lastSeenEpochMap = ConcurrentHashMap<String, Long>()
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var beaconListenerJob: Job? = null
    private var beaconSocket: DatagramSocket? = null
    private var beaconBroadcasterJob: Job? = null
    private var phonePresenceJob: Job? = null
    private var inviteListenerJob: Job? = null
    private var inviteSocket: DatagramSocket? = null
    @Volatile
    private var localHostedBeaconId: String? = null
    @Volatile
    private var isLocalGroupHosting: Boolean = false

    fun restartDiscovery() {
        stopDiscovery()
        startDiscovery()
    }

    fun startDiscovery() {
        if (_isDiscovering.value) return
        runCatching {
            multicastLock = wifiManager?.createMulticastLock("FamSoundNsdLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        startUdpBeaconListener()
        startPhoneFastPairListener()
        startPhonePresenceBroadcaster()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isDiscovering.value = true
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("_famsound")) {
                    resolveService(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                discoveredMap.remove(service.serviceName)
                publishDevices()
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isDiscovering.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
                runCatching { nsdManager.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
            }
        }

        discoveryListener = listener
        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isDiscovering.value = beaconListenerJob?.isActive == true
        }
    }

    fun stopDiscovery() {
        discoveryListener?.let { listener ->
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        beaconListenerJob?.cancel()
        beaconListenerJob = null
        runCatching { beaconSocket?.close() }
        beaconSocket = null
        phonePresenceJob?.cancel()
        phonePresenceJob = null
        inviteListenerJob?.cancel()
        inviteListenerJob = null
        runCatching { inviteSocket?.close() }
        inviteSocket = null
        _isDiscovering.value = false
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }

    fun dismissIncomingInvite() {
        _incomingInvite.value = null
    }

    fun startGroupHostAdvertisement(
        serviceName: String,
        hostIp: String,
        controlPort: Int,
        udpPort: Int,
        peerCountProvider: () -> Int
    ) {
        stopGroupHostAdvertisement()
        localHostedBeaconId = "android-$hostIp-$controlPort"
        isLocalGroupHosting = true

        // 1) NSD mDNS registration
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = SERVICE_TYPE
            this.port = controlPort
            setAttribute("name", serviceName)
            setAttribute("os", "Android Speaker Group")
            setAttribute("ver", "1")
            setAttribute("udpPort", udpPort.toString())
            setAttribute("groupHost", "1")
        }
        val regListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = regListener
        runCatching {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener)
        }

        // 2) Fast UDP LAN Beacon every 500 ms across all active Wi-Fi subnet broadcasts
        beaconBroadcasterJob = scope.launch {
            runCatching {
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    while (isActive) {
                        val payload = FastBeaconPayload(
                            id = "android-$hostIp-$controlPort",
                            name = serviceName,
                            host = hostIp,
                            controlPort = controlPort,
                            udpPort = udpPort,
                            os = "Android Speaker Group",
                            isGroupHost = true,
                            peerCount = peerCountProvider()
                        )
                        val bytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
                        getAllBroadcastAddresses().forEach { addr ->
                            runCatching {
                                sock.send(DatagramPacket(bytes, bytes.size, addr, FAST_BEACON_PORT))
                            }
                        }
                        delay(500)
                    }
                }
            }
        }
    }

    fun stopGroupHostAdvertisement() {
        localHostedBeaconId = null
        isLocalGroupHosting = false
        beaconBroadcasterJob?.cancel()
        beaconBroadcasterJob = null
        registrationListener?.let { listener ->
            runCatching { nsdManager.unregisterService(listener) }
        }
        registrationListener = null
    }

    private fun startPhonePresenceBroadcaster() {
        phonePresenceJob?.cancel()
        phonePresenceJob = scope.launch {
            runCatching {
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    val deviceName = listOfNotNull(
                        Build.MANUFACTURER?.takeIf { it.isNotBlank() },
                        Build.MODEL?.takeIf { it.isNotBlank() }
                    ).joinToString(" ").ifBlank { "Android Phone" }

                    while (isActive) {
                        val localIp = resolveLocalWifiIpv4()
                        if (localIp != null) {
                            val presence = PhonePresenceBeacon(
                                id = "phone-$localIp",
                                name = deviceName,
                                ip = localIp,
                                invitePort = FAST_PAIR_PORT,
                                isGroupHost = isLocalGroupHosting
                            )
                            val bytes = json.encodeToString(presence).toByteArray(Charsets.UTF_8)
                            getAllBroadcastAddresses().forEach { addr ->
                                runCatching {
                                    sock.send(DatagramPacket(bytes, bytes.size, addr, FAST_PAIR_PORT))
                                }
                            }
                        }
                        delay(700)
                    }
                }
            }
        }
    }

    private fun startPhoneFastPairListener() {
        inviteListenerJob?.cancel()
        inviteListenerJob = scope.launch {
            runCatching {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(FAST_PAIR_PORT))
                    soTimeout = 1500
                }
                inviteSocket = sock
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)

                while (isActive && !sock.isClosed) {
                    pkt.length = buf.size
                    runCatching {
                        sock.receive(pkt)
                        val raw = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        if (raw.contains("FST1_INVITE")) {
                            val invite = json.decodeFromString<IncomingFastPairInvite>(raw)
                            if (invite.magic == "FST1_INVITE" && invite.pairingCode.length == 6) {
                                val effectiveHost = pkt.address?.hostAddress?.takeIf { it.isNotBlank() } ?: invite.hostIp
                                _incomingInvite.value = invite.copy(
                                    hostIp = effectiveHost,
                                    receivedAtMs = System.currentTimeMillis()
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startUdpBeaconListener() {
        beaconListenerJob?.cancel()
        beaconListenerJob = scope.launch {
            runCatching {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(FAST_BEACON_PORT))
                    soTimeout = 1500
                }
                beaconSocket = sock
                _isDiscovering.value = true
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)
                var lastPruneMs = System.currentTimeMillis()

                while (isActive && !sock.isClosed) {
                    pkt.length = buf.size
                    runCatching {
                        sock.receive(pkt)
                        val raw = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val beacon = json.decodeFromString<FastBeaconPayload>(raw)
                        if (beacon.magic == "FST1_BEACON" && beacon.id != localHostedBeaconId) {
                            val effectiveHost = pkt.address?.hostAddress ?: beacon.host
                            val dev = DiscoveredDevice(
                                id = beacon.id,
                                name = beacon.name,
                                host = effectiveHost,
                                controlPort = beacon.controlPort,
                                udpPort = beacon.udpPort,
                                os = beacon.os,
                                isUsb = false,
                                isGroupHost = beacon.isGroupHost,
                                peerCount = beacon.peerCount,
                                oneClickPair = beacon.oneClickPair
                            )
                            val existing = discoveredMap.put(dev.id, dev)
                            lastSeenEpochMap[dev.id] = System.currentTimeMillis()
                            if (existing != dev) {
                                publishDevices()
                            }
                        }
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastPruneMs > 2500L) {
                        lastPruneMs = now
                        val staleIds = lastSeenEpochMap.entries
                            .filter { now - it.value > 5000L }
                            .map { it.key }
                        if (staleIds.isNotEmpty()) {
                            staleIds.forEach {
                                lastSeenEpochMap.remove(it)
                                discoveredMap.remove(it)
                            }
                            publishDevices()
                        }
                    }
                }
            }
        }
    }

    fun updateUsbBridgeAvailability(reachable: Boolean, port: Int = 52410) {
        _usbBridgeAvailable.value = reachable
        if (reachable) {
            val usbDevice = DiscoveredDevice(
                id = "usb-adb-bridge",
                name = "USB Connected Laptop",
                host = "127.0.0.1",
                controlPort = port,
                udpPort = port + 1,
                os = "USB ADB Bridge",
                isUsb = true,
                oneClickPair = true
            )
            if (discoveredMap.put(usbDevice.id, usbDevice) != usbDevice) {
                publishDevices()
            }
        } else {
            if (discoveredMap.remove("usb-adb-bridge") != null) {
                publishDevices()
            }
        }
    }

    suspend fun probeUsbBridge(port: Int = 52410): Boolean = withContext(Dispatchers.IO) {
        val reachable = runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 600)
                true
            }
        }.getOrDefault(false)

        updateUsbBridgeAvailability(reachable, port)
        reachable
    }

    suspend fun requestFastPairOverTcp(
        host: String,
        controlPort: Int = 52410,
        transport: String = "WIFI"
    ): PairingPayload? = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.soTimeout = 2500
                socket.connect(InetSocketAddress(host, controlPort), 2500)
                val out = java.io.DataOutputStream(socket.getOutputStream())
                val input = java.io.DataInputStream(socket.getInputStream())
                val devName = listOfNotNull(
                    Build.MANUFACTURER?.takeIf { it.isNotBlank() },
                    Build.MODEL?.takeIf { it.isNotBlank() }
                ).joinToString(" ").ifBlank { "Android Phone" }
                val reqBytes = PacketCodec.json.encodeToString(
                    FastPairRequestFrame(deviceName = devName, transport = transport)
                ).toByteArray(Charsets.UTF_8)
                out.writeInt(reqBytes.size)
                out.write(reqBytes)
                out.flush()

                val respLen = input.readInt()
                if (respLen <= 0 || respLen > 65536) return@runCatching null
                val respBuf = ByteArray(respLen)
                input.readFully(respBuf)
                val grant = PacketCodec.json.decodeFromString<FastPairGrantFrame>(respBuf.toString(Charsets.UTF_8))
                if (grant.ok && grant.pairingCode.length == 6) {
                    PairingPayload(
                        host = host,
                        controlPort = grant.controlPort,
                        udpPort = grant.udpPort,
                        pairingCode = grant.pairingCode,
                        deviceName = grant.hostName.ifBlank { "Windows PC" }
                    )
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun resolveService(serviceInfo: NsdServiceInfo) {
        runCatching {
            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit

            override fun onServiceResolved(resolved: NsdServiceInfo) {
                val hostAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    resolved.hostAddresses.firstOrNull()?.hostAddress ?: resolved.host?.hostAddress
                } else {
                    resolved.host?.hostAddress
                } ?: return

                val attrs = resolved.attributes
                val os = attrs["os"]?.toString(Charsets.UTF_8) ?: "Desktop"
                val friendlyName = attrs["name"]?.toString(Charsets.UTF_8) ?: resolved.serviceName
                val udpPort = attrs["udpPort"]?.toString(Charsets.UTF_8)?.toIntOrNull()
                    ?: (resolved.port + 1)
                val isGroupHost = attrs["groupHost"]?.toString(Charsets.UTF_8) == "1"
                val oneClick = attrs["oneClick"]?.toString(Charsets.UTF_8) == "1"

                val item = DiscoveredDevice(
                    id = resolved.serviceName,
                    name = friendlyName,
                    host = hostAddress,
                    controlPort = resolved.port,
                    udpPort = udpPort,
                    os = os,
                    isUsb = false,
                    isGroupHost = isGroupHost,
                    oneClickPair = oneClick
                )
                val existing = discoveredMap.put(item.id, item)
                if (existing != item) {
                    publishDevices()
                }
            }
        })
        }
    }

    private fun resolveLocalWifiIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList()
            ?.filter { it.isUp && !it.isLoopback }
            ?.flatMap { it.inetAddresses.toList() }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()

    private fun getAllBroadcastAddresses(): List<InetAddress> {
        val list = mutableSetOf<InetAddress>()
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { it.isUp && !it.isLoopback }
                ?.forEach { ni ->
                    ni.interfaceAddresses.forEach { ia ->
                        if (ia.address is Inet4Address) {
                            ia.broadcast?.let { list.add(it) }
                        }
                    }
                }
        }
        runCatching { list.add(InetAddress.getByName("255.255.255.255")) }
        return list.toList()
    }

    private fun publishDevices() {
        _devices.value = discoveredMap.values
            .distinctBy { "${it.host}:${it.controlPort}" }
            .sortedWith(compareByDescending<DiscoveredDevice> { it.isUsb }.thenByDescending { it.isGroupHost }.thenBy { it.name })
    }

    companion object {
        const val SERVICE_TYPE = "_famsound._tcp."
        const val FAST_BEACON_PORT = 52413
        const val FAST_PAIR_PORT = 52414
    }
}
