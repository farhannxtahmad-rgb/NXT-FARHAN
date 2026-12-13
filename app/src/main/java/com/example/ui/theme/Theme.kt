package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val FamDarkColorScheme = darkColorScheme(
    primary = NeonPurple,
    onPrimary = Color(0xFF140524),
    primaryContainer = DeepRoyalPurple,
    onPrimaryContainer = SoftLavender,
    secondary = ElectricViolet,
    onSecondary = Color(0xFF1C0833),
    secondaryContainer = ObsidianElevated,
    onSecondaryContainer = SoftLavender,
    tertiary = SyncCyan,
    onTertiary = Color(0xFF041D24),
    tertiaryContainer = Color(0xFF0B2F3B),
    onTertiaryContainer = Color(0xFFB8F5FF),
    background = ObsidianBlack,
    onBackground = SoftLavender,
    surface = ObsidianSurface,
    onSurface = SoftLavender,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = MutedVioletText,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianElevated,
    surfaceContainerHighest = Color(0xFF281E47),
    outline = DeepPurpleBorder,
    outlineVariant = Color(0xFF261A3F),
    error = AlertCrimson,
    onError = Color.White,
    errorContainer = Color(0xFF4B1022),
    onErrorContainer = Color(0xFFFFD9E0)
)

val FamShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun FamSoundTrackerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = FamDarkColorScheme,
        typography = FamTypography,
        shapes = FamShapes,
        content = content
    )
}
