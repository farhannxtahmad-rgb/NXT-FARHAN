package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ConnectionState
import com.example.ui.components.ConnectionStatusBadge
import com.example.ui.components.GlowingAudioWaveLogo
import com.example.ui.components.LiveAudioWaveMonitor
import com.example.ui.components.StudioCard
import com.example.ui.components.TelemetryStatTile
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    uiState: MainUiState,
    onOpenConnect: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onToggleStream: () -> Unit,
    onDisconnect: () -> Unit,
    onAndroidVolumeChange: (Float) -> Unit,
    onLaptopVolumeChange: (Float) -> Unit,
    onToggleAndroidMute: () -> Unit,
    onToggleLaptopMute: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenAiCoach: () -> Unit
) {
    val isConnected = uiState.connectionState == ConnectionState.CONNECTED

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
            // Top Brand Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlowingAudioWaveLogo(size = 44.dp, animated = isConnected)
                    Column {
                        Text(
                            text = "Fam Sound Tracker",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = when {
                                uiState.groupHostState.isHosting -> "Hosting Group • ${uiState.groupHostState.connectedPeers.size} Phone(s)"
                                uiState.connectedPeerName != null -> uiState.connectedPeerName
                                else -> "No host paired"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ConnectionStatusBadge(
                    state = uiState.connectionState,
                    transport = uiState.devicePrefs.preferredTransport,
                    signalPercent = uiState.telemetry.signalQualityPercent,
                    encrypted = uiState.telemetry.encryptionActive
                )
            }

            // Live Audio Waveform & Stream Action Card
            StudioCard(highlightBorder = isConnected && uiState.isStreamActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (isConnected && uiState.isStreamActive) "Live Stereo Stream" else "Audio Monitor",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = uiState.statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "48 kHz • PCM16",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricViolet
                    )
                }

                Spacer(Modifier.height(12.dp))

                LiveAudioWaveMonitor(
                    bands = uiState.telemetry.spectrumBands,
                    isStreaming = isConnected && uiState.isStreamActive
                )

                Spacer(Modifier.height(14.dp))

                if (isConnected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onToggleStream,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dashboard_toggle_stream_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonPurple,
                                contentColor = Color(0xFF140524)
                            )
                        ) {
                            Icon(
                                imageVector = if (uiState.isStreamActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(if (uiState.isStreamActive) "Pause Audio" else "Resume Audio")
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("dashboard_disconnect_button"),
                            border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = "Disconnect",
                                tint = AlertCrimson
                            )
                        }
                    }
                } else {
                    if (uiState.devicePrefs.autoRunOnInternet) {
                        val net = uiState.internetStatus
                        val netAccent = if (net.isConnected) SignalEmerald else SyncCyan
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dashboard_internet_autorun_banner"),
                            shape = RoundedCornerShape(12.dp),
                            color = netAccent.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, netAccent.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = netAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (net.isConnected) {
                                        "Online (${net.transportLabel}) • Auto-Run & discovery active"
                                    } else {
                                        "Offline • App will auto-activate when internet connects"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = netAccent
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (uiState.usbDebugStatus.isUsbDebuggingEnabled && uiState.devicePrefs.autoPairUsb) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dashboard_usb_debug_banner"),
                            shape = RoundedCornerShape(12.dp),
                            color = SyncCyan.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Usb,
                                    contentDescription = null,
                                    tint = if (uiState.usbDebugStatus.isBridgeReachable) SignalEmerald else SyncCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = when {
                                        uiState.usbDebugStatus.isBridgeReachable ->
                                            "USB Debugging ON • Auto-connecting to laptop..."
                                        uiState.usbDebugStatus.isUsbCableConnected ->
                                            "USB Debugging ON • Waiting for laptop companion"
                                        else ->
                                            "USB Debugging ON • Plug USB cable to auto-connect"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (uiState.usbDebugStatus.isBridgeReachable) SignalEmerald else SyncCyan
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onOpenQrScanner,
                            modifier = Modifier
                                .weight(1.25f)
                                .height(50.dp)
                                .testTag("dashboard_scan_qr_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonPurple,
                                contentColor = Color(0xFF140524)
                            )
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = "Scan QR",
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenConnect,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("dashboard_connect_button"),
                            border = BorderStroke(1.dp, DeepPurpleBorder)
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, tint = SyncCyan)
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = "Connect",
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Telemetry Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryStatTile(
                    label = "RTT LATENCY",
                    value = if (isConnected) "${"%.1f".format(uiState.telemetry.rttMs)} ms" else "--",
                    accent = SyncCyan,
                    modifier = Modifier.weight(1f)
                )
                TelemetryStatTile(
                    label = "JITTER",
                    value = if (isConnected) "${"%.1f".format(uiState.telemetry.jitterMs)} ms" else "--",
                    accent = NeonPurple,
                    modifier = Modifier.weight(1f)
                )
                TelemetryStatTile(
                    label = "BUFFER",
                    value = if (isConnected) "${uiState.telemetry.bufferFillMs.roundToInt()} ms" else "${uiState.syncSettings.targetBufferMs} ms",
                    accent = SignalEmerald,
                    modifier = Modifier.weight(1f)
                )
            }

            // Gemini AI Sound Coach Launch Card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAiCoach)
                    .testTag("dashboard_ai_coach_card"),
                shape = RoundedCornerShape(18.dp),
                color = ObsidianElevated,
                border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Sound Coach",
                            tint = SyncCyan,
                            modifier = Modifier.size(26.dp)
                        )
                        Column {
                            Text(
                                text = "AI Sound Coach (Gemini)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Auto-tune jitter buffer, lip-sync offset & troubleshoot audio",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelLarge,
                        color = SyncCyan
                    )
                }
            }

            // Quick Independent Volume Card
            StudioCard {
                Text(
                    text = "Quick Volume Mix",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))
                CompactVolumeRow(
                    icon = Icons.Rounded.LaptopMac,
                    label = "Laptop Speaker",
                    value = uiState.volumeState.laptopVolume,
                    muted = uiState.volumeState.laptopMuted,
                    onValueChange = onLaptopVolumeChange,
                    onToggleMute = onToggleLaptopMute,
                    sliderTag = "dashboard_laptop_volume_slider"
                )
                Spacer(Modifier.height(8.dp))
                CompactVolumeRow(
                    icon = Icons.Rounded.PhoneAndroid,
                    label = "Android Speaker",
                    value = uiState.volumeState.androidVolume,
                    muted = uiState.volumeState.androidMuted,
                    onValueChange = onAndroidVolumeChange,
                    onToggleMute = onToggleAndroidMute,
                    sliderTag = "dashboard_android_volume_slider"
                )
            }

            // Secondary Screens Navigation Tiles (Audio Sources, Device Settings, About App)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickTileButton(
                    icon = Icons.Rounded.Mic,
                    title = "Sources",
                    subtitle = if (uiState.sourceState.androidMicEnabled) "2-Way Mic" else "System Audio",
                    onClick = onOpenSources,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_sources_tile")
                )
                QuickTileButton(
                    icon = Icons.Rounded.Settings,
                    title = "Settings",
                    subtitle = uiState.devicePrefs.preferredTransport.name,
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_settings_tile")
                )
                QuickTileButton(
                    icon = Icons.Rounded.Info,
                    title = "About",
                    subtitle = "Desktop Apps",
                    onClick = onOpenAbout,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_about_tile")
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun CompactVolumeRow(
    icon: ImageVector,
    label: String,
    value: Float,
    muted: Boolean,
    onValueChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    sliderTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggleMute) {
            Icon(
                imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (muted) "Unmute $label" else "Mute $label",
                tint = if (muted) AlertCrimson else NeonPurple
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text(
                    text = if (muted) "MUTED" else "${(value * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (muted) AlertCrimson else ElectricViolet
                )
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.testTag(sliderTag),
                colors = SliderDefaults.colors(
                    thumbColor = NeonPurple,
                    activeTrackColor = NeonPurple,
                    inactiveTrackColor = DeepPurpleBorder
                )
            )
        }
    }
}

@Composable
private fun QuickTileButton(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, DeepPurpleBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = NeonPurple,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
