package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SheetPilotDarkScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = ObsidianBg,
    primaryContainer = NeonCyanContainer,
    onPrimaryContainer = NeonCyan,
    secondary = ElectricViolet,
    onSecondary = TextPrimary,
    secondaryContainer = ElectricVioletContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = EmeraldOk,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurfaceHigh,
    surfaceContainerHigh = SlateSurfaceHighest,
    surfaceContainerHighest = SlateSurfaceHighest,
    outline = SlateBorder,
    outlineVariant = SlateBorder,
    error = RoseError,
    onError = ObsidianBg,
    errorContainer = RoseContainer,
    onErrorContainer = RoseError
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun SheetPilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SheetPilotDarkScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
