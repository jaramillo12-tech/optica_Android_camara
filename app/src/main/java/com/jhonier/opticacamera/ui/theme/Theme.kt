package com.jhonier.opticacamera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val OpticaDarkColorScheme = darkColorScheme(
    primary = TungstenGold,
    onPrimary = ObsidianVoid,
    primaryContainer = TungstenGoldContainer,
    onPrimaryContainer = TungstenGold,
    secondary = OpticalCyan,
    onSecondary = ObsidianVoid,
    secondaryContainer = OpticalCyanContainer,
    onSecondaryContainer = OpticalCyan,
    tertiary = SignalEmerald,
    onTertiary = ObsidianVoid,
    error = SignalCoral,
    onError = CrispWhite,
    background = ObsidianVoid,
    onBackground = CrispWhite,
    surface = CarbonSurface,
    onSurface = CrispWhite,
    surfaceVariant = GraphitePanel,
    onSurfaceVariant = SoftSilver,
    surfaceContainerHigh = SlateElevated,
    outline = HairlineBorder,
    outlineVariant = MutedSteel,
)

@Composable
fun OpticaTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = OpticaDarkColorScheme,
        typography = OpticaTypography,
        content = content
    )
}
