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
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ConnectionState
import com.example.ui.components.LiveAudioWaveMonitor
import com.example.ui.components.StudioCard
import com.example.ui.components.TelemetryStatTile
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.JitterAmber
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@Composable
fun AudioStreamingScreen(
    uiState: MainUiState,
    onToggleStream: () -> Unit,
    onStopDisconnect: () -> Unit,
    onOpenConnect: () -> Unit
) {
    val isConnected = uiState.connectionState == ConnectionState.CONNECTED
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
                text = "Audio Streaming",
                style = MaterialTheme.typography.headlineMedium
            )

            StudioCard(highlightBorder = isConnected && uiState.isStreamActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "${t.sampleRateHz / 1000} kHz • ${if (t.channels == 2) "Stereo" else "Mono"} • ${t.bitsPerSample}-bit PCM",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${t.bitrateKbps} kbps uncompressed • AudioTrack Low Latency",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (t.encryptionActive) "AES-256-GCM" else "IDLE",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (t.encryptionActive) SyncCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(14.dp))

                LiveAudioWaveMonitor(
                    bands = t.spectrumBands,
                    isStreaming = isConnected && uiState.isStreamActive
                )

                Spacer(Modifier.height(14.dp))

                // Stereo RMS output meters
                ChannelMeterRow(label = "L", level = t.rmsLevelLeft)
                Spacer(Modifier.height(6.dp))
                ChannelMeterRow(label = "R", level = t.rmsLevelRight)

                Spacer(Modifier.height(16.dp))

                if (isConnected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onToggleStream,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("stream_play_pause_button"),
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
                            Text(if (uiState.isStreamActive) "Pause Playback" else "Start Playback")
                        }
                        OutlinedButton(
                            onClick = onStopDisconnect,
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("stream_stop_button"),
                            border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.7f))
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = AlertCrimson)
                        }
                    }
                } else {
                    Button(
                        onClick = onOpenConnect,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("stream_connect_prompt_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonPurple,
                            contentColor = Color(0xFF140524)
                        )
                    ) {
                        Text("Pair a Laptop to Begin Streaming")
                    }
                }
            }

            // Packet & Jitter Buffer Health
            StudioCard {
                Text(
                    text = "Buffer & Packet-Loss Recovery (PLC)",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(10.dp))

                val bufferNorm = (t.bufferFillMs / (uiState.syncSettings.targetBufferMs.coerceAtLeast(10) * 1.5f)).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Jitter Buffer Fill",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${t.bufferFillMs.roundToInt()} ms / ${uiState.syncSettings.targetBufferMs} ms target",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricViolet
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { bufferNorm },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                    color = NeonPurple,
                    trackColor = DeepPurpleBorder
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryStatTile(
                        label = "RECEIVED",
                        value = t.packetsReceived.toString(),
                        accent = SignalEmerald,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "LOST",
                        value = t.packetsLost.toString(),
                        accent = JitterAmber,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "CONCEALED",
                        value = t.packetsRecovered.toString(),
                        accent = SyncCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelMeterRow(label: String, level: Float) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LinearProgressIndicator(
            progress = { level.coerceIn(0f, 1f) },
            modifier = Modifier
                .weight(1f)
                .height(6.dp),
            color = if (level > 0.88f) AlertCrimson else NeonPurple,
            trackColor = DeepPurpleBorder
        )
    }
}
