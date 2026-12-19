package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NexusDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = TextOnAccent,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = SoftViolet,
    onSecondary = TextPrimary,
    secondaryContainer = SoftVioletContainer,
    onSecondaryContainer = SoftViolet,
    tertiary = VerifiedGreen,
    onTertiary = TextOnAccent,
    background = MidnightBg,
    onBackground = TextPrimary,
    surface = MidnightSurface,
    onSurface = TextPrimary,
    surfaceVariant = MidnightSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = MidnightBg,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightSurfaceElevated,
    surfaceContainerHigh = MidnightSurfaceHigh,
    outline = MidnightBorder,
    outlineVariant = MidnightBorderBright,
    error = ErrorCoral,
    onError = TextPrimary,
    errorContainer = ErrorCoralBg,
    onErrorContainer = ErrorCoral
)

val WebNexusShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun WebNexusTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NexusDarkColorScheme,
        typography = WebNexusTypography,
        shapes = WebNexusShapes,
        content = content
    )
}
