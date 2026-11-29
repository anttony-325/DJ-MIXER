package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DjDarkColorScheme = darkColorScheme(
    primary = DeckACyan,
    onPrimary = StudioChassis,
    primaryContainer = DeckACyanDim,
    onPrimaryContainer = TextPrimary,
    secondary = DeckBMagenta,
    onSecondary = StudioChassis,
    secondaryContainer = DeckBMagentaDim,
    onSecondaryContainer = TextPrimary,
    tertiary = VuGreen,
    onTertiary = StudioChassis,
    background = StudioChassis,
    onBackground = TextPrimary,
    surface = DeckSurface,
    onSurface = TextPrimary,
    surfaceVariant = MixerPanel,
    onSurfaceVariant = TextSecondary,
    surfaceContainerHigh = ElevatedControl,
    outline = HairlineBorder,
    error = VuRed,
    onError = TextPrimary
)

@Composable
fun DjMixerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DjDarkColorScheme,
        typography = DjTypography,
        content = content
    )
}
