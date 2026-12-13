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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.StudioCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.SyncCyan
import com.example.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@Composable
fun VolumeControlsScreen(
    uiState: MainUiState,
    onLaptopVolumeChange: (Float) -> Unit,
    onAndroidVolumeChange: (Float) -> Unit,
    onToggleLaptopMute: () -> Unit,
    onToggleAndroidMute: () -> Unit,
    onToggleLinkVolumes: (Boolean) -> Unit,
    onResetVolumes: () -> Unit
) {
    val v = uiState.volumeState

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
                text = "Volume Controls",
                style = MaterialTheme.typography.headlineMedium
            )

            // Laptop Speaker Fader Card
            SpeakerVolumeCard(
                icon = Icons.Rounded.LaptopMac,
                title = "Laptop Speaker",
                subtitle = uiState.connectedPeerName ?: "Remote desktop output",
                volume = v.laptopVolume,
                muted = v.laptopMuted,
                accent = ElectricViolet,
                outputMeter = null,
                onVolumeChange = onLaptopVolumeChange,
                onToggleMute = onToggleLaptopMute,
                sliderTag = "volume_laptop_slider",
                muteTag = "volume_laptop_mute_button"
            )

            // Android Speaker Fader Card
            SpeakerVolumeCard(
                icon = Icons.Rounded.PhoneAndroid,
                title = "Android Speaker",
                subtitle = "Local AudioTrack output",
                volume = v.androidVolume,
                muted = v.androidMuted,
                accent = NeonPurple,
                outputMeter = (uiState.telemetry.rmsLevelLeft + uiState.telemetry.rmsLevelRight) * 0.5f,
                onVolumeChange = onAndroidVolumeChange,
                onToggleMute = onToggleAndroidMute,
                sliderTag = "volume_android_slider",
                muteTag = "volume_android_mute_button"
            )

            // Link & Reset Card
            StudioCard {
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
                        Icon(Icons.Rounded.Link, contentDescription = null, tint = SyncCyan)
                        Column {
                            Text("Link Laptop & Phone Faders", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Move both speakers together while keeping independent mute buttons.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = v.linkVolumes,
                        onCheckedChange = onToggleLinkVolumes,
                        modifier = Modifier.testTag("volume_link_switch")
                    )
                }

                Spacer(Modifier.height(16.dp))

                OutlinedButton(
                    onClick = onResetVolumes,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("volume_reset_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DeepPurpleBorder)
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = NeonPurple)
                    Spacer(Modifier.size(8.dp))
                    Text("Reset Volumes to 85%")
                }
            }
        }
    }
}

@Composable
private fun SpeakerVolumeCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    volume: Float,
    muted: Boolean,
    accent: Color,
    outputMeter: Float?,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    sliderTag: String,
    muteTag: String
) {
    StudioCard(highlightBorder = !muted) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(26.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = if (muted) "MUTED" else "${(volume * 100).roundToInt()}%",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = if (muted) AlertCrimson else accent
            )
        }

        Spacer(Modifier.height(12.dp))

        Slider(
            value = volume,
            onValueChange = onVolumeChange,
            modifier = Modifier.testTag(sliderTag),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = DeepPurpleBorder
            )
        )

        if (outputMeter != null) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (muted) 0f else outputMeter.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp),
                color = accent,
                trackColor = DeepPurpleBorder
            )
        }

        Spacer(Modifier.height(12.dp))

        Button(
            onClick = onToggleMute,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag(muteTag),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (muted) AlertCrimson else DeepPurpleBorder,
                contentColor = Color.White
            )
        ) {
            Icon(
                imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = null
            )
            Spacer(Modifier.size(8.dp))
            Text(if (muted) "Unmute $title" else "Mute $title")
        }
    }
}
