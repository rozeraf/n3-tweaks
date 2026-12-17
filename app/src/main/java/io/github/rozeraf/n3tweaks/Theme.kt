package io.github.rozeraf.n3tweaks

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/** Colours and light/dark come from the system; the dark theme is black for the AMOLED screen. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    MaterialTheme(if (isSystemInDarkTheme()) dynamicDarkColorScheme(ctx).amoled() else dynamicLightColorScheme(ctx), content = content)
}

private fun ColorScheme.amoled() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    // one step darker each, so that cards stay close to the background
    surfaceContainer = surfaceContainerLow,
    surfaceContainerHigh = surfaceContainer,
    surfaceContainerHighest = surfaceContainerHigh,
)

/** Nothing's dot font, for titles and the one big number. Taken from the firmware: it may not be shipped with the app. */
val DotFont: FontFamily = File("/system/fonts/NDot57Caps.otf").let { f ->
    if (f.canRead()) FontFamily(Font(f)) else FontFamily.Default
}
