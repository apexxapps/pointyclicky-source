// Twin: CRTOverlay.swift
package app.apexx.pointyclicky.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.apexx.pointyclicky.models.ScanlinesSetting

/** The scanline law (docs/STYLE.md, "Scanlines"): every surface gets lines at its own pixel, never
 *  two sets in one place. The game's picture in play has its rows' (CRTOverlay); everything else, the
 *  app's UI, has the UI pixel's (UIScanlines, drawn once over each window by PixelGrid). The player's
 *  Scanlines (ScanlinesSetting: Off | Game | Everywhere) says which are drawn, at once, mid-game. */
object Scanlines {
    /** One line's shade: 18% black. */
    val shade = Palette.black.copy(alpha = 0.18f)

    /** A line every `pitch` device pixels down `size`, the first at `phase`, each `line` tall (one
     *  point on iOS: one dp here) on whole device pixels. */
    fun DrawScope.rows(pitch: Float, phase: Float = 0f, line: Float = density) {
        if (pitch <= 0f) return
        var y = phase % pitch
        if (y > 0f) y -= pitch
        while (y < size.height) {
            drawRect(shade, Offset(0f, Math.round(y).toFloat()), Size(size.width, line))
            y += pitch
        }
    }
}

/** Subtle phosphor over the game's picture: a faint line on every game row plus a gentle vignette.
 *  Drawn, not shaded. `lineHeight` is device pixels per game row. Touches pass through (a Canvas
 *  takes none). Nothing while Scanlines is Off. */
@Composable
fun CRTOverlay(lineHeight: Float, modifier: Modifier = Modifier) {
    if (ScanlinesSetting.where == ScanlinesSetting.OFF) return
    val reach = with(LocalDensity.current) { VIGNETTE_POINTS * density }
    Canvas(modifier.fillMaxSize()) {
        with(Scanlines) { rows(lineHeight) }
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Palette.black.copy(alpha = 0.28f)), center, reach))
    }
}

/** The vignette's reach, in points as on iOS (endRadius 420). */
private const val VIGNETTE_POINTS = 420f

/** Where the UI's lines go round the game (iOS's ScanlineMarks): the game's picture (`own`: it has
 *  its own lines, so none of the UI's) and the UI drawn over it (`over`: a dialog, a toast, which do
 *  get them), each by the window's coordinates, keyed by the view that marks it. */
class ScanlineMarks {
    val own = mutableStateMapOf<Any, Rect>()
    val over = mutableStateMapOf<Any, Rect>()
}

/** The window's marks, set by PixelGrid. */
val LocalScanlineMarks = staticCompositionLocalOf<ScanlineMarks?> { null }

/** This is the game's picture, with its own lines (CRTOverlay): the UI's stay off it. `on` false
 *  while it isn't the picture on screen (the start card over it). */
@Composable
fun Modifier.ownScanlines(on: Boolean = true): Modifier = mark(on) { it.own }

/** This box is the UI, drawn over whatever is under it (the game too): it gets the UI's lines. `on`
 *  false while it isn't showing (the Actions row shut). */
@Composable
fun Modifier.uiScanlines(on: Boolean = true): Modifier = mark(on) { it.over }

@Composable
private fun Modifier.mark(on: Boolean, set: (ScanlineMarks) -> MutableMap<Any, Rect>): Modifier {
    val marks = LocalScanlineMarks.current ?: return this
    val key = remember { Any() }
    // Marked only while the UI's lines are drawn (Everywhere) and this view says so; gone with it.
    val live = on && ScanlinesSetting.where == ScanlinesSetting.EVERYWHERE
    DisposableEffect(live) { onDispose { set(marks).remove(key) } }
    if (!live) return this
    return onGloballyPositioned { c ->
        val r = c.boundsInRoot()
        val map = set(marks)
        if (map[key] != r) map[key] = r
    }
}

/** The UI's lines: a one-dp line at 18% on every UI pixel row (pitch `px`), on the UI's grid (from
 *  the safe area's top, `top`, where the screens are laid out), over the whole window but the game's
 *  picture, and over any UI drawn on that picture, when Scanlines is Everywhere. No vignette. Takes
 *  no touches and says nothing to TalkBack. */
@Composable
fun UIScanlines(marks: ScanlineMarks, px: Float, top: Float) {
    if (ScanlinesSetting.where != ScanlinesSetting.EVERYWHERE) return
    val own = marks.own.values.toList()
    // Boxes matter only over a picture: on the shelf they never redraw the lines.
    val over = if (own.isEmpty()) emptyList() else marks.over.values.toList()
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        if (own.isEmpty()) { with(Scanlines) { rows(px, top) }; return@Canvas }
        val outside = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            own.forEach { addRect(it) }
        }
        clipPath(outside) { with(Scanlines) { rows(px, top) } }
        for (p in own) for (b in over) {
            val r = p.intersect(b)
            if (r.width > 0f && r.height > 0f) clipRect(r.left, r.top, r.right, r.bottom, ClipOp.Intersect) { with(Scanlines) { rows(px, top) } }
        }
    }
}
