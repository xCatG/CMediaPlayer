package com.cattailsw.mediaplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val palette = darkColorScheme(
    primary = Mint, onPrimary = Ink, background = Ink, onBackground = Paper,
    surface = Panel, onSurface = Paper, onSurfaceVariant = Mist, secondary = Mist,
    secondaryContainer = Panel, onSecondaryContainer = Paper,
    primaryContainer = SelectedRow, onPrimaryContainer = Mint,
    surfaceContainer = Panel, surfaceContainerLow = Ink, surfaceContainerHigh = Panel,
    surfaceContainerHighest = SelectedRow, surfaceVariant = Panel, surfaceTint = Panel,
    outline = Outline, outlineVariant = Outline.copy(alpha = .42f),
    error = ErrorRed, onError = Ink
)

@Composable
fun CMediaPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = palette, typography = Typography, shapes = Shapes, content = content)
}
