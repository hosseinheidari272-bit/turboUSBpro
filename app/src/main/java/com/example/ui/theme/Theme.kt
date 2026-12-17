package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ObsidianColorScheme = darkColorScheme(
    primary = CalmEmerald,
    onPrimary = ObsidianCanvas,
    primaryContainer = CalmEmeraldContainer,
    onPrimaryContainer = TextPrimary,
    secondary = SkyBlue,
    onSecondary = ObsidianCanvas,
    secondaryContainer = SkyBlueContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = WarmAmber,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = WarmAmberContainer,
    onTertiaryContainer = TextPrimary,
    error = CrimsonReset,
    onError = TextPrimary,
    errorContainer = CrimsonResetContainer,
    onErrorContainer = TextPrimary,
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = TextSecondary,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorder,
)

private val TurboShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TurboUsbProTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        typography = TurboTypography,
        shapes = TurboShapes,
        content = content,
    )
}
