package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.TransportMode
import com.example.ui.components.StudioCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.MainUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSettingsScreen(
    uiState: MainUiState,
    onSelectTransport: (TransportMode) -> Unit,
    onAutoReconnectChange: (Boolean) -> Unit,
    onAutoPairWifiChange: (Boolean) -> Unit,
    onAutoPairUsbChange: (Boolean) -> Unit,
    onAutoRunInternetChange: (Boolean) -> Unit,
    onKeepAwakeChange: (Boolean) -> Unit,
    onBatterySaverChange: (Boolean) -> Unit,
    onForgetPairedDevice: () -> Unit,
    onClearCloudError: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit
) {
    val prefs = uiState.devicePrefs

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Device Settings") },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBlack)
        )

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
                // Google Account & Cloud Firestore Sync Card
                StudioCard(highlightBorder = uiState.cloudError == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = NeonPurple,
                            modifier = Modifier.size(40.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = uiState.userDisplayName.ifBlank { "Studio User" },
                                style = MaterialTheme.typography.titleMedium
                            )
                            uiState.userEmail?.let { email ->
                                Text(
                                    text = email,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(
                            1.dp,
                            if (uiState.cloudError == null) SignalEmerald.copy(alpha = 0.45f)
                            else AlertCrimson.copy(alpha = 0.5f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = if (uiState.cloudError == null) SignalEmerald else AlertCrimson,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiState.cloudSyncStatus,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (uiState.cloudError == null) SignalEmerald else AlertCrimson
                                )
                                Text(
                                    text = "${uiState.savedCloudDevices.size} paired companion(s) backed up in Cloud Firestore",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    uiState.cloudError?.let { errorMsg ->
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AlertCrimson.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = errorMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AlertCrimson,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onClearCloudError,
                                    modifier = Modifier.testTag("settings_dismiss_cloud_error_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Dismiss cloud sync error",
                                        tint = AlertCrimson,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_sign_out_button"),
                        border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.65f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = null,
                            tint = AlertCrimson
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Sign Out", color = AlertCrimson)
                    }
                }

                StudioCard {
                    Text("Default Transport", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = prefs.preferredTransport == TransportMode.WIFI,
                            onClick = { onSelectTransport(TransportMode.WIFI) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text("Wi-Fi LAN")
                        }
                        SegmentedButton(
                            selected = prefs.preferredTransport == TransportMode.USB_ADB,
                            onClick = { onSelectTransport(TransportMode.USB_ADB) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text("USB Bridge")
                        }
                    }
                }

                StudioCard {
                    SettingSwitchRow(
                        title = "Auto-Run on Internet Connect",
                        subtitle = if (uiState.internetStatus.isConnected) {
                            "Online via ${uiState.internetStatus.transportLabel} — automatically runs discovery & reconnects when internet connects."
                        } else {
                            "Currently offline — will automatically activate and notify you as soon as internet connects."
                        },
                        checked = prefs.autoRunOnInternet,
                        onCheckedChange = onAutoRunInternetChange,
                        tag = "settings_autorun_internet_switch"
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingSwitchRow(
                        title = "Auto-Reconnect on Drop",
                        subtitle = "Automatically retries encrypted handshake with exponential backoff if Wi-Fi drops.",
                        checked = prefs.autoReconnect,
                        onCheckedChange = onAutoReconnectChange,
                        tag = "settings_autoreconnect_switch"
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingSwitchRow(
                        title = "Auto-Pair over Wi-Fi",
                        subtitle = "Automatically pairs with Windows 1-Click hosts or accepts incoming Fast-Pair Wi-Fi invites.",
                        checked = prefs.autoPairWifi,
                        onCheckedChange = onAutoPairWifiChange,
                        tag = "settings_autopair_wifi_switch"
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingSwitchRow(
                        title = "Auto-Connect on USB Debugging",
                        subtitle = if (uiState.usbDebugStatus.isUsbDebuggingEnabled) {
                            "USB Debugging is ON — automatically connects whenever your laptop USB bridge is ready."
                        } else {
                            "USB Debugging is currently OFF. Enable it in Developer Options for automatic USB laptop connection."
                        },
                        checked = prefs.autoPairUsb,
                        onCheckedChange = onAutoPairUsbChange,
                        tag = "settings_autopair_usb_switch"
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingSwitchRow(
                        title = "Battery-Efficient Audio Buffer",
                        subtitle = "Increases target buffer to 60 ms to reduce CPU wakeups on longer sessions.",
                        checked = prefs.batterySaverAudioMode,
                        onCheckedChange = onBatterySaverChange,
                        tag = "settings_battery_switch"
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingSwitchRow(
                        title = "Keep Screen Awake",
                        subtitle = "Prevents display sleep while monitoring live telemetry.",
                        checked = prefs.keepScreenAwakeWhileStreaming,
                        onCheckedChange = onKeepAwakeChange,
                        tag = "settings_keep_awake_switch"
                    )
                }

                // Security Status Card
                StudioCard(highlightBorder = uiState.telemetry.encryptionActive) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (uiState.telemetry.encryptionActive) SignalEmerald else SyncCyan
                        )
                        Text("Transport Security", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ephemeral P-256 ECDH + HKDF-SHA256 key confirmation bound to your 6-digit pairing code. All PCM audio and control packets use AES-256-GCM with sequence nonces.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Last Paired Device
                prefs.lastPairedDevice?.let { last ->
                    StudioCard {
                        Text("Last Paired Companion", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${last.name} (${last.os})",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            "${last.host}:${last.controlPort} • ${last.lastTransport}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onForgetPairedDevice,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_forget_device_button"),
                            border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.6f))
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = AlertCrimson)
                            Spacer(Modifier.size(6.dp))
                            Text("Forget Saved Device", color = AlertCrimson)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}
