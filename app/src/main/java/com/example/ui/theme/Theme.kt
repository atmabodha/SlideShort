package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioCrimson,
    onPrimary = StudioOnCrimson,
    primaryContainer = StudioCrimsonContainer,
    onPrimaryContainer = StudioInkPrimary,
    secondary = StudioAmber,
    onSecondary = StudioOnAmber,
    secondaryContainer = StudioAmberContainer,
    onSecondaryContainer = StudioInkPrimary,
    tertiary = StudioCyan,
    onTertiary = StudioOnCyan,
    tertiaryContainer = StudioCyanContainer,
    onTertiaryContainer = StudioInkPrimary,
    background = StudioObsidian,
    onBackground = StudioInkPrimary,
    surface = StudioSurface,
    onSurface = StudioInkPrimary,
    surfaceVariant = StudioSurfaceHigh,
    onSurfaceVariant = StudioInkSecondary,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurface,
    surfaceContainerHigh = StudioSurfaceHigh,
    surfaceContainerHighest = StudioSurfaceHighest,
    outline = StudioBorder,
    outlineVariant = StudioSurfaceHighest,
    error = StudioCrimson,
    onError = StudioOnCrimson,
)

val SlideShortShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SlideShortTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        typography = SlideShortTypography,
        shapes = SlideShortShapes,
        content = content,
    )
}
