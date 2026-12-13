package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.firebase.SavedPairedDevice
import com.example.model.ConnectionState
import com.example.model.DiscoveredDevice
import com.example.model.TransportMode
import com.example.ui.components.QrBitmapGenerator
import com.example.ui.components.StudioCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.MainUiState

@Composable
fun ConnectDevicesScreen(
    uiState: MainUiState,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onRefreshUsb: () -> Unit,
    onSelectTransport: (TransportMode) -> Unit,
    onSelectDevice: (DiscoveredDevice) -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onPairingCodeChange: (String) -> Unit,
    onOpenQrScanner: () -> Unit,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onToggleGroupHost: (Boolean) -> Unit,
    onRotateGroupHostCode: () -> Unit,
    onDisconnectGroupPeer: (String) -> Unit,
    onAcceptFastPairInvite: () -> Unit,
    onDismissFastPairInvite: () -> Unit,
    onAutoPairWifiChange: (Boolean) -> Unit,
    onAutoPairUsbChange: (Boolean) -> Unit,
    onAutoRunInternetChange: (Boolean) -> Unit,
    onOneClickPairUsb: () -> Unit,
    onConnectCloudDevice: (SavedPairedDevice) -> Unit,
    onToggleFavoriteCloudDevice: (SavedPairedDevice) -> Unit,
    onDeleteCloudDevice: (String) -> Unit
) {
    val context = LocalContext.current
    val usbStatus = uiState.usbDebugStatus
    val netStatus = uiState.internetStatus

    fun openDeveloperOptions() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            }
        }
    }

    DisposableEffect(Unit) {
        onStartDiscovery()
        onDispose { onStopDiscovery() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Connect Devices",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            // Visual Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .clip(RoundedCornerShape(22.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_devices_sync),
                    contentDescription = "Wireless and USB pairing sonar artwork",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            // Incoming 1-Tap Fast-Pair Invite from Windows / Laptop Wi-Fi Group
            uiState.incomingFastPairInvite?.let { invite ->
                StudioCard(highlightBorder = true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Computer, contentDescription = null, tint = SyncCyan)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Fast-Pair Request from Laptop",
                                style = MaterialTheme.typography.titleMedium,
                                color = SyncCyan
                            )
                            Text(
                                text = "${invite.hostName} (${invite.hostIp}) • Code ${invite.pairingCode}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismissFastPairInvite,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dismiss_fast_pair_button"),
                            border = BorderStroke(1.dp, DeepPurpleBorder)
                        ) {
                            Text("Dismiss")
                        }
                        Button(
                            onClick = onAcceptFastPairInvite,
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .testTag("accept_fast_pair_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonPurple,
                                contentColor = Color(0xFF140524)
                            )
                        ) {
                            Text("Accept & Stream", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Multi-Phone Wi-Fi Speaker Group Host Card (connect 2+ phones directly over Wi-Fi)
            val hostState = uiState.groupHostState
            StudioCard(highlightBorder = hostState.isHosting) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.SpeakerGroup, contentDescription = null, tint = SyncCyan)
                        Column {
                            Text("Host Multi-Phone Wi-Fi Group", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Connect 2+ phone speakers together over Wi-Fi or relay laptop audio.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = hostState.isHosting,
                        onCheckedChange = onToggleGroupHost,
                        modifier = Modifier.testTag("group_host_switch")
                    )
                }

                if (hostState.isHosting) {
                    Spacer(Modifier.height(12.dp))
                    val qrBmp = remember(hostState.pairingUri) {
                        QrBitmapGenerator.generate(hostState.pairingUri, 360)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (qrBmp != null) {
                            Image(
                                bitmap = qrBmp.asImageBitmap(),
                                contentDescription = "Group Speaker Host QR Code",
                                modifier = Modifier
                                    .size(124.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Group Code", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = hostState.pairingCode,
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = ElectricViolet
                            )
                            Text(
                                text = "${hostState.hostIp}:${hostState.controlPort}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SyncCyan
                            )
                            OutlinedButton(
                                onClick = onRotateGroupHostCode,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, DeepPurpleBorder)
                            ) {
                                Text("New Code", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Groups, contentDescription = null, tint = SignalEmerald, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Joined Phone Speakers (${hostState.connectedPeers.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = SignalEmerald
                            )
                        }
                        Text(
                            text = "${hostState.packetsBroadcast} pkts",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (hostState.connectedPeers.isEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Waiting for other phones to scan QR or tap '${hostState.hostName}' in Nearby Companions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            hostState.connectedPeers.forEach { peer ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = ObsidianElevated,
                                    border = BorderStroke(1.dp, DeepPurpleBorder)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = NeonPurple, modifier = Modifier.size(18.dp))
                                            Column {
                                                Text(peer.name, style = MaterialTheme.typography.labelLarge)
                                                Text(
                                                    "${peer.host} • ${peer.transport}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        IconButton(onClick = { onDisconnectGroupPeer(peer.id) }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Remove ${peer.name}", tint = AlertCrimson, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Auto-Pair Over Wi-Fi & USB Controls
            StudioCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = SyncCyan)
                    Text("Fast Pair & Auto-Pair", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = if (netStatus.isConnected) {
                                "Auto-Run on Internet (${netStatus.transportLabel})"
                            } else {
                                "Auto-Run on Internet (Offline)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (netStatus.isConnected) SignalEmerald else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Automatically activates LAN discovery & reconnects whenever your phone connects to the internet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.devicePrefs.autoRunOnInternet,
                        onCheckedChange = onAutoRunInternetChange,
                        modifier = Modifier.testTag("auto_run_internet_switch")
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Auto-Pair over Wi-Fi", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Automatically connects to Windows 1-Click hosts or accepts incoming Wi-Fi Fast-Pair invites.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.devicePrefs.autoPairWifi,
                        onCheckedChange = onAutoPairWifiChange,
                        modifier = Modifier.testTag("auto_pair_wifi_switch")
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Auto-Connect on USB Debugging", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Automatically connects to your laptop whenever USB Debugging is ON and plugged in via USB.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.devicePrefs.autoPairUsb,
                        onCheckedChange = onAutoPairUsbChange,
                        modifier = Modifier.testTag("auto_pair_usb_switch")
                    )
                }

                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = ObsidianElevated,
                    border = BorderStroke(
                        1.dp,
                        if (usbStatus.isUsbDebuggingEnabled) SignalEmerald.copy(alpha = 0.5f) else DeepPurpleBorder
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Usb,
                                    contentDescription = null,
                                    tint = if (usbStatus.isUsbDebuggingEnabled) SignalEmerald else SyncCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (usbStatus.isUsbDebuggingEnabled) {
                                        "USB Debugging: ON"
                                    } else {
                                        "USB Debugging: OFF"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (usbStatus.isUsbDebuggingEnabled) SignalEmerald else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = when {
                                    usbStatus.isBridgeReachable -> "Laptop Ready"
                                    usbStatus.isUsbCableConnected -> "USB Plugged"
                                    else -> "Unplugged"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (usbStatus.isBridgeReachable) SignalEmerald else SyncCyan
                            )
                        }
                        Text(
                            text = when {
                                usbStatus.isUsbDebuggingEnabled && usbStatus.isBridgeReachable ->
                                    "Laptop USB bridge active on 127.0.0.1:${uiState.portInput} — auto-connect ready."
                                usbStatus.isUsbDebuggingEnabled && usbStatus.isUsbCableConnected ->
                                    "USB cable & USB Debugging detected. Start Fam Sound Tracker on your laptop to auto-connect."
                                usbStatus.isUsbDebuggingEnabled ->
                                    "USB Debugging is ON. Plug your phone into your laptop via USB to auto-connect."
                                else ->
                                    "Turn on USB Debugging in Developer Options to auto-connect over USB cable."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!usbStatus.isUsbDebuggingEnabled) {
                            OutlinedButton(
                                onClick = ::openDeveloperOptions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_developer_options_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.6f))
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = null, tint = SyncCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Open Developer Options", color = MaterialTheme.colorScheme.onSurface)
                            }
                        } else if (usbStatus.isBridgeReachable && uiState.connectionState != ConnectionState.CONNECTED) {
                            Button(
                                onClick = onOneClickPairUsb,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("one_click_usb_auto_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SyncCyan,
                                    contentColor = Color(0xFF041D24)
                                )
                            ) {
                                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Connect Laptop via USB Now", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Transport Mode Switcher (Wi-Fi vs USB)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = uiState.devicePrefs.preferredTransport == TransportMode.WIFI,
                    onClick = { onSelectTransport(TransportMode.WIFI) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                    modifier = Modifier.testTag("transport_wifi_button")
                ) {
                    Text("Wi-Fi LAN")
                }
                SegmentedButton(
                    selected = uiState.devicePrefs.preferredTransport == TransportMode.USB_ADB,
                    onClick = { onSelectTransport(TransportMode.USB_ADB) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = { Icon(Icons.Rounded.Usb, contentDescription = null) },
                    modifier = Modifier.testTag("transport_usb_button")
                ) {
                    Text("USB Bridge")
                }
            }

            // Dedicated Full-Screen QR Code Scanner Launch Button
            Button(
                onClick = onOpenQrScanner,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("scan_qr_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonPurple,
                    contentColor = Color(0xFF140524)
                )
            ) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                Spacer(Modifier.size(10.dp))
                Text(
                    text = "Scan Laptop Pairing QR",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            uiState.qrParseError?.let { err ->
                Text(text = err, style = MaterialTheme.typography.bodyMedium, color = AlertCrimson)
            }

            // Discovered Devices (Instant UDP Fast-Beacon + mDNS / USB Bridge)
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Nearby Laptops & Phone Hosts",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (uiState.isDiscovering) {
                                "Fast Wi-Fi Beacon active • Phone visible to Windows"
                            } else {
                                "Tap refresh to scan"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (uiState.isDiscovering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = NeonPurple
                            )
                        }
                        IconButton(
                            onClick = {
                                onStartDiscovery()
                                onRefreshUsb()
                            },
                            modifier = Modifier.testTag("refresh_discovery_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh discovery")
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (uiState.devicePrefs.preferredTransport == TransportMode.USB_ADB) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, DeepPurpleBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (uiState.usbBridgeAvailable) {
                                    "Windows USB Bridge Ready on 127.0.0.1:${uiState.portInput}"
                                } else {
                                    "Waiting for USB Cable / ADB Reverse Bridge"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (uiState.usbBridgeAvailable) SignalEmerald else SyncCyan
                            )
                            Text(
                                text = "Plug in USB with USB Debugging enabled (Windows companion bridges adb reverse tcp:52410 automatically).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (uiState.usbBridgeAvailable && uiState.connectionState != ConnectionState.CONNECTED) {
                                Spacer(Modifier.height(6.dp))
                                Button(
                                    onClick = onOneClickPairUsb,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .testTag("one_click_usb_pair_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SyncCyan,
                                        contentColor = Color(0xFF041D24)
                                    )
                                ) {
                                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("1-Click USB Pair", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (uiState.discoveredDevices.isEmpty()) {
                    Text(
                        text = "No companions advertised yet. Start Fam Sound Tracker on Windows or toggle 'Host Multi-Phone Wi-Fi Group' on another Android phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.discoveredDevices.forEach { dev ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectDevice(dev) },
                                shape = MaterialTheme.shapes.medium,
                                color = ObsidianElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (uiState.hostInput == dev.host) NeonPurple else DeepPurpleBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                dev.isUsb -> Icons.Rounded.Usb
                                                dev.isGroupHost -> Icons.Rounded.SpeakerGroup
                                                else -> Icons.Rounded.Computer
                                            },
                                            contentDescription = null,
                                            tint = if (dev.isGroupHost) SyncCyan else NeonPurple
                                        )
                                        Column {
                                            Text(dev.name, style = MaterialTheme.typography.titleMedium)
                                            val peerSuffix = if (dev.peerCount > 0) " • ${dev.peerCount} speakers" else ""
                                            val groupTag = if (dev.isGroupHost) " • Wi-Fi Group" else ""
                                            Text(
                                                "${dev.host}:${dev.controlPort} • ${dev.os}$groupTag$peerSuffix",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = when {
                                            dev.oneClickPair || dev.isUsb -> "1-Click Pair"
                                            uiState.pairingCodeInput.length == 6 -> "Fast Join"
                                            else -> "Select"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (dev.oneClickPair || dev.isUsb) SyncCyan else ElectricViolet
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Cloud-Synced Paired Companion Devices (Firestore)
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = null,
                            tint = SignalEmerald
                        )
                        Column {
                            Text(
                                text = "Cloud-Synced Paired Devices",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = uiState.cloudSyncStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.cloudError == null) SignalEmerald else AlertCrimson
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (uiState.savedCloudDevices.isEmpty()) {
                    Text(
                        text = "Pair with any laptop or phone host and it will automatically back up to your Google account for quick reconnect.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.savedCloudDevices.forEach { saved ->
                            val isUsb = saved.lastTransport == TransportMode.USB_ADB.name ||
                                saved.host == "127.0.0.1"
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onConnectCloudDevice(saved) }
                                    .testTag("cloud_device_item_${saved.id}"),
                                shape = MaterialTheme.shapes.medium,
                                color = ObsidianElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (saved.favorite) SyncCyan.copy(alpha = 0.7f) else DeepPurpleBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = if (isUsb) Icons.Rounded.Usb else Icons.Rounded.Computer,
                                            contentDescription = null,
                                            tint = if (saved.favorite) SyncCyan else NeonPurple
                                        )
                                        Column {
                                            Text(
                                                text = saved.name.ifBlank { saved.host },
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Text(
                                                text = "${saved.host}:${saved.controlPort} • ${saved.os} • ${saved.lastTransport}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { onToggleFavoriteCloudDevice(saved) },
                                            modifier = Modifier.testTag("cloud_device_fav_${saved.id}")
                                        ) {
                                            Icon(
                                                imageVector = if (saved.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                                contentDescription = if (saved.favorite) "Unfavorite ${saved.name}" else "Favorite ${saved.name}",
                                                tint = if (saved.favorite) SyncCyan else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteCloudDevice(saved.id) },
                                            modifier = Modifier.testTag("cloud_device_delete_${saved.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Delete ${saved.name}",
                                                tint = AlertCrimson
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Manual Host & 6-Digit Secure Pairing Form
            StudioCard {
                Text(
                    text = "Secure Pairing Credentials",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = uiState.hostInput,
                        onValueChange = onHostChange,
                        label = { Text("Host IP") },
                        placeholder = { Text("192.168.1.42") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(2f)
                            .testTag("host_ip_input")
                    )
                    OutlinedTextField(
                        value = uiState.portInput,
                        onValueChange = onPortChange,
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("host_port_input")
                    )
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = uiState.pairingCodeInput,
                    onValueChange = onPairingCodeChange,
                    label = { Text("6-Digit Pairing Code") },
                    placeholder = { Text("Shown on Laptop or Group Host Phone") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pairing_code_input")
                )

                Spacer(Modifier.height(12.dp))

                Text(
                    text = uiState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (uiState.connectionState == ConnectionState.ERROR) AlertCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(12.dp))

                val canConnect = uiState.hostInput.isNotBlank() && uiState.pairingCodeInput.length == 6
                if (uiState.connectionState == ConnectionState.CONNECTED) {
                    OutlinedButton(
                        onClick = onDisconnectClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("disconnect_button"),
                        border = BorderStroke(1.dp, AlertCrimson)
                    ) {
                        Text("Disconnect Session", color = AlertCrimson)
                    }
                } else {
                    Button(
                        onClick = onConnectClick,
                        enabled = canConnect,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("pair_connect_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonPurple,
                            contentColor = Color(0xFF140524)
                        )
                    ) {
                        Text(
                            text = if (uiState.connectionState == ConnectionState.PAIRING) "Authenticating..." else "Pair & Start Encrypted Stream",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
