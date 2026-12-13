package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.AudioSourceState
import com.example.ui.components.StudioCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSourcesScreen(
    uiState: MainUiState,
    onUpdateSources: (AudioSourceState) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val src = uiState.sourceState
    val latestSrc by rememberUpdatedState(src)
    val latestOnUpdateSources by rememberUpdatedState(onUpdateSources)
    var micPermissionDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionDenied = false
            latestOnUpdateSources(latestSrc.copy(androidMicEnabled = true))
        } else {
            micPermissionDenied = true
            latestOnUpdateSources(latestSrc.copy(androidMicEnabled = false))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Audio Sources") },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("sources_back_button")) {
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
                // Laptop System Audio
                StudioCard(highlightBorder = src.laptopSystemAudio) {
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
                            Icon(Icons.Rounded.Computer, contentDescription = null, tint = NeonPurple)
                            Column {
                                Text("Laptop System Audio", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Windows WASAPI loopback system audio capture.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = src.laptopSystemAudio,
                            onCheckedChange = { onUpdateSources(src.copy(laptopSystemAudio = it)) },
                            modifier = Modifier.testTag("source_laptop_system_switch")
                        )
                    }
                }

                // Optional Laptop Microphone
                StudioCard(highlightBorder = src.laptopMicEnabled) {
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
                            Icon(Icons.Rounded.Mic, contentDescription = null, tint = ElectricViolet)
                            Column {
                                Text("Laptop Microphone Mix", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Mix laptop mic input into the stream sent to Android.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = src.laptopMicEnabled,
                            onCheckedChange = { onUpdateSources(src.copy(laptopMicEnabled = it)) },
                            modifier = Modifier.testTag("source_laptop_mic_switch")
                        )
                    }

                    if (src.laptopMicEnabled) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Laptop Mic Gain", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${(src.laptopMicGain * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricViolet
                            )
                        }
                        Slider(
                            value = src.laptopMicGain,
                            onValueChange = { onUpdateSources(src.copy(laptopMicGain = it)) },
                            valueRange = 0f..1.5f,
                            colors = SliderDefaults.colors(
                                thumbColor = ElectricViolet,
                                activeTrackColor = ElectricViolet,
                                inactiveTrackColor = DeepPurpleBorder
                            )
                        )
                    }
                }

                // Optional Android Microphone Uplink (with runtime RECORD_AUDIO permission)
                StudioCard(highlightBorder = src.androidMicEnabled) {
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
                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = SyncCyan)
                            Column {
                                Text("Android Microphone Uplink", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Stream your phone microphone to the laptop (requires RECORD_AUDIO permission).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = src.androidMicEnabled,
                            onCheckedChange = { enable ->
                                if (!enable) {
                                    onUpdateSources(src.copy(androidMicEnabled = false))
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        micPermissionDenied = false
                                        onUpdateSources(src.copy(androidMicEnabled = true))
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("source_android_mic_switch")
                        )
                    }

                    if (micPermissionDenied) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.permission_mic_rationale),
                            style = MaterialTheme.typography.bodyMedium,
                            color = AlertCrimson
                        )
                    }

                    if (src.androidMicEnabled) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Android Mic Gain", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${(src.androidMicGain * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = SyncCyan
                            )
                        }
                        Slider(
                            value = src.androidMicGain,
                            onValueChange = { onUpdateSources(src.copy(androidMicGain = it)) },
                            valueRange = 0f..1.5f,
                            colors = SliderDefaults.colors(
                                thumbColor = SyncCyan,
                                activeTrackColor = SyncCyan,
                                inactiveTrackColor = DeepPurpleBorder
                            )
                        )
                    }
                }

                // Privacy Assurance
                StudioCard {
                    Text("Audio Capture Privacy", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Fam Sound Tracker never captures protected DRM streams or phone calls without explicit OS permissions and user activation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
