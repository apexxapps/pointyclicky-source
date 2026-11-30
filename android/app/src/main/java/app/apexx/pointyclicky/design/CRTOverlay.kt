// Twin: CRTOverlay.swift
package app.apexx.pointyclicky.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity

/** Subtle phosphor: a faint line on every game row plus a gentle vignette. Drawn, not shaded.
 *  `lineHeight` is device pixels per game row. Touches pass through (a Canvas takes none). */
@Composable
fun CRTOverlay(lineHeight: Float, modifier: Modifier = Modifier) {
    val reach = with(LocalDensity.current) { VIGNETTE_POINTS * density }
    Canvas(modifier.fillMaxSize()) {
        val line = Palette.black.copy(alpha = 0.18f)
        var y = 0f
        // One point tall on iOS (a hairline across each row): one dp here.
        val hair = density
        while (y < size.height) { drawRect(line, Offset(0f, y), Size(size.width, hair)); y += lineHeight }
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Palette.black.copy(alpha = 0.28f)), center, reach))
    }
}

/** The vignette's reach, in points as on iOS (endRadius 420). */
private const val VIGNETTE_POINTS = 420f
