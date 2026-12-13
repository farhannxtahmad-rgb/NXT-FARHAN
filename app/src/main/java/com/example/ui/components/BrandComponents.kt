package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SignalWifi4Bar
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ConnectionState
import com.example.model.TransportMode
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.DeepRoyalPurple
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.JitterAmber
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import kotlin.math.PI
import kotlin.math.sin

/**
 * Fam Sound Tracker brand logo badge displaying the official app logo with a subtle animated border glow.
 */
@Composable
fun GlowingAudioWaveLogo(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    animated: Boolean = true
) {
    val infiniteTransition = rememberInfiniteTransition(label = "logo_glow")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.65f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_pulse"
    )
    val effectivePulse = if (animated) pulse else 0.85f

    Surface(
        modifier = modifier.size(size),
        shape = CircleShape,
        color = Color(0xFF010001),
        border = BorderStroke(
            width = 1.5.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    NeonPurple.copy(alpha = 0.9f * effectivePulse),
                    ElectricViolet.copy(alpha = 0.65f * effectivePulse),
                    SyncCyan.copy(alpha = 0.7f * effectivePulse)
                )
            )
        )
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_launcher_art),
            contentDescription = "Fam Sound Tracker Logo",
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    highlightBorder: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = ObsidianCard
        ),
        border = BorderStroke(
            width = 1.dp,
            brush = if (highlightBorder) {
                Brush.linearGradient(listOf(NeonPurple.copy(alpha = 0.7f), SyncCyan.copy(alpha = 0.4f)))
            } else {
                Brush.linearGradient(listOf(DeepPurpleBorder, DeepPurpleBorder.copy(alpha = 0.4f)))
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun ConnectionStatusBadge(
    state: ConnectionState,
    transport: TransportMode,
    signalPercent: Int,
    encrypted: Boolean,
    modifier: Modifier = Modifier
) {
    val badgeColor by animateColorAsState(
        targetValue = when (state) {
            ConnectionState.CONNECTED -> SignalEmerald
            ConnectionState.CONNECTING, ConnectionState.PAIRING, ConnectionState.RECONNECTING -> JitterAmber
            ConnectionState.ERROR -> AlertCrimson
            else -> NeonPurple.copy(alpha = 0.6f)
        },
        label = "status_color"
    )

    val label = when (state) {
        ConnectionState.CONNECTED -> "Connected • ${signalPercent}%"
        ConnectionState.PAIRING -> "Authenticating"
        ConnectionState.CONNECTING -> "Connecting"
        ConnectionState.RECONNECTING -> "Reconnecting"
        ConnectionState.DISCOVERING -> "Scanning"
        ConnectionState.ERROR -> "Link Error"
        ConnectionState.DISCONNECTED -> "Offline"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = badgeColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = when {
                    transport == TransportMode.USB_ADB -> Icons.Rounded.Usb
                    state == ConnectionState.CONNECTED -> Icons.Rounded.SignalWifi4Bar
                    else -> Icons.Rounded.SignalWifiOff
                },
                contentDescription = label,
                tint = badgeColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = badgeColor
            )
            if (encrypted && state == ConnectionState.CONNECTED) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "AES-256-GCM Encrypted",
                    tint = SyncCyan,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

/**
 * Live PCM spectrum + harmonic audio-wave monitor.
 * Reflects actual PCM spectrum bands when streaming, and renders a calm baseline idle wave when disconnected.
 */
@Composable
fun LiveAudioWaveMonitor(
    bands: List<Float>,
    isStreaming: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wave_idle")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.verticalGradient(
                    listOf(ObsidianElevated.copy(alpha = 0.7f), ObsidianBlack)
                )
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val cy = h / 2f
            val count = bands.size.coerceAtLeast(24)
            val gap = 6.dp.toPx()
            val barW = ((w - gap * (count - 1)) / count).coerceAtLeast(3.dp.toPx())

            // Center baseline
            drawLine(
                color = DeepPurpleBorder.copy(alpha = 0.55f),
                start = Offset(0f, cy),
                end = Offset(w, cy),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round
            )

            for (i in 0 until count) {
                val rawLevel = if (isStreaming) {
                    bands.getOrElse(i) { 0.05f }.coerceIn(0.05f, 1f)
                } else {
                    (0.08f + 0.04f * sin(phase + i * 0.45f)).coerceIn(0.04f, 0.2f)
                }
                val barH = h * 0.86f * rawLevel
                val x = i * (barW + gap)
                val y = cy - barH / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = if (isStreaming) {
                            listOf(SyncCyan, NeonPurple, ElectricViolet)
                        } else {
                            listOf(DeepRoyalPurple, NeonPurple.copy(alpha = 0.35f))
                        }
                    ),
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
    }
}

@Composable
fun TelemetryStatTile(
    label: String,
    value: String,
    accent: Color = NeonPurple,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = ObsidianElevated.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, DeepPurpleBorder.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
