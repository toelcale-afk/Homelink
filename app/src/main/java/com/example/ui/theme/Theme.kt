package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val HomeLinkDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnCyanDark,
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = SignalEmerald,
    onSecondary = OnCyanDark,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = SignalEmerald,
    tertiary = TelemetryAmber,
    onTertiary = OnCyanDark,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = TelemetryAmber,
    background = ObsidianVoid,
    onBackground = InkPrimary,
    surface = CarbonSurface,
    onSurface = InkPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = CarbonSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = ElevatedSlate,
    outline = HairlineBorder,
    outlineVariant = ElevatedSlate,
    error = FaultCoral,
    onError = OnCyanDark,
    errorContainer = FaultContainer,
    onErrorContainer = FaultCoral
)

private val HomeLinkLightColorScheme = lightColorScheme(
    primary = DeepTealPrimary,
    onPrimary = MistSurface,
    primaryContainer = DeepTealContainer,
    onPrimaryContainer = OnCyanDark,
    secondary = SignalEmerald,
    onSecondary = OnCyanDark,
    background = MistBackground,
    onBackground = LightInkPrimary,
    surface = MistSurface,
    onSurface = LightInkPrimary,
    surfaceVariant = MistSurfaceVariant,
    onSurfaceVariant = LightInkSecondary,
    outline = LightInkSecondary,
    error = FaultCoral
)

val HomeLinkShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun HomeLinkTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) HomeLinkDarkColorScheme else HomeLinkLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = HomeLinkShapes,
        content = content
    )
}
