package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.GlowingAudioWaveLogo
import com.example.ui.components.StudioCard
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SyncCyan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutAppScreen(
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("About Fam Sound Tracker") },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("about_back_button")) {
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
                StudioCard(highlightBorder = true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        GlowingAudioWaveLogo(size = 58.dp)
                        Column {
                            Text("Fam Sound Tracker", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Version 1.0.0 • Protocol FST1 (48 kHz Stereo PCM)",
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricViolet
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Synchronized laptop-to-Android audio streaming ecosystem with independent volume control, NTP clock calibration, and end-to-end AES-256-GCM transport encryption.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                StudioCard {
                    Text("Desktop Companion Included", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    CompanionSpecRow(
                        platform = "Windows Companion (desktop/windows/)",
                        detail = "C# .NET 8 using WASAPI Loopback (NAudio), AudioEndpointVolume control, and built-in browser dashboard."
                    )
                }

                StudioCard {
                    Text("Hardware Verification Notes", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Real-world Wi-Fi/USB audio latency depends on router congestion, OS audio driver buffer sizes, and Bluetooth/speaker DSP delay. Acoustic alignment between laptop and phone speakers should be verified on physical devices using the Sync Pulse calibration tool.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CompanionSpecRow(platform: String, detail: String) {
    Column {
        Text(platform, style = MaterialTheme.typography.labelLarge, color = SyncCyan)
        Text(
            detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
