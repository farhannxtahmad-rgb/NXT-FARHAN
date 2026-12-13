package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.SyncSettings
import com.example.ui.components.StudioCard
import com.example.ui.components.TelemetryStatTile
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@Composable
fun SyncSettingsScreen(
    uiState: MainUiState,
    onUpdateSync: (SyncSettings) -> Unit,
    onTriggerCalibrationPulse: () -> Unit
) {
    val s = uiState.syncSettings
    val t = uiState.telemetry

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
                text = "Synchronization Settings",
                style = MaterialTheme.typography.headlineMedium
            )

            // Live Clock Sync Readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryStatTile(
                    label = "CLOCK OFFSET",
                    value = "${"%.2f".format(t.clockOffsetMs)} ms",
                    accent = SyncCyan,
                    modifier = Modifier.weight(1f)
                )
                TelemetryStatTile(
                    label = "DRIFT",
                    value = "${"%.1f".format(t.driftPpm)} ppm",
                    accent = NeonPurple,
                    modifier = Modifier.weight(1f)
                )
                TelemetryStatTile(
                    label = "RTT",
                    value = "${"%.1f".format(t.rttMs)} ms",
                    accent = SignalEmerald,
                    modifier = Modifier.weight(1f)
                )
            }

            // Adaptive Buffer & Calibration Offset
            StudioCard(highlightBorder = true) {
                Text(
                    text = "Latency Calibration & Buffering",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Target Buffer Depth", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${s.targetBufferMs} ms",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricViolet
                    )
                }
                Slider(
                    value = s.targetBufferMs.toFloat(),
                    onValueChange = {
                        onUpdateSync(s.copy(targetBufferMs = it.roundToInt()))
                    },
                    valueRange = 10f..150f,
                    modifier = Modifier.testTag("sync_buffer_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = NeonPurple,
                        activeTrackColor = NeonPurple,
                        inactiveTrackColor = DeepPurpleBorder
                    )
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Speaker Phase Calibration", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${if (s.latencyCalibrationMs > 0) "+" else ""}${s.latencyCalibrationMs} ms",
                        style = MaterialTheme.typography.labelMedium,
                        color = SyncCyan
                    )
                }
                Slider(
                    value = s.latencyCalibrationMs.toFloat(),
                    onValueChange = {
                        onUpdateSync(s.copy(latencyCalibrationMs = it.roundToInt()))
                    },
                    valueRange = -80f..80f,
                    modifier = Modifier.testTag("sync_calibration_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = SyncCyan,
                        activeTrackColor = SyncCyan,
                        inactiveTrackColor = DeepPurpleBorder
                    )
                )

                Text(
                    text = "Use the calibration pulse to hear an 880 Hz click on both laptop and Android speakers, then nudge the phase slider until echoes merge.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onTriggerCalibrationPulse,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("sync_calibration_pulse_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonPurple,
                            contentColor = Color(0xFF140524)
                        )
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                        Spacer(Modifier.size(8.dp))
                        Text("Play Sync Pulse")
                    }
                    OutlinedButton(
                        onClick = { onUpdateSync(SyncSettings()) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("sync_reset_button"),
                        border = BorderStroke(1.dp, DeepPurpleBorder)
                    ) {
                        Text("Reset")
                    }
                }
            }

            // Engine Switches
            StudioCard {
                SyncToggleRow(
                    title = "Adaptive Jitter Buffering",
                    subtitle = "Automatically widens buffer during Wi-Fi spikes to prevent dropouts.",
                    checked = s.adaptiveBuffering,
                    onCheckedChange = { onUpdateSync(s.copy(adaptiveBuffering = it)) },
                    tag = "sync_adaptive_switch"
                )
                Spacer(Modifier.height(12.dp))
                SyncToggleRow(
                    title = "Clock Drift Correction",
                    subtitle = "Micro-adjusts AudioTrack playback speed (±0.4%) to keep speakers locked.",
                    checked = s.driftCorrection,
                    onCheckedChange = { onUpdateSync(s.copy(driftCorrection = it)) },
                    tag = "sync_drift_switch"
                )
                Spacer(Modifier.height(12.dp))
                SyncToggleRow(
                    title = "Low-Latency AudioTrack Mode",
                    subtitle = "Requests Android hardware fast-mixer path (recommended).",
                    checked = s.lowLatencyMode,
                    onCheckedChange = { onUpdateSync(s.copy(lowLatencyMode = it)) },
                    tag = "sync_low_latency_switch"
                )
                Spacer(Modifier.height(12.dp))
                SyncToggleRow(
                    title = "TCP Audio Transport",
                    subtitle = "Use reliable TCP stream instead of UDP (automatically enabled for USB ADB).",
                    checked = s.useTcpAudioFallback,
                    onCheckedChange = { onUpdateSync(s.copy(useTcpAudioFallback = it)) },
                    tag = "sync_tcp_fallback_switch"
                )
            }
        }
    }
}

@Composable
private fun SyncToggleRow(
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
