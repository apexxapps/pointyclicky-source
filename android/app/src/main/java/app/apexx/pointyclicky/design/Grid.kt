// Twin: Grid.swift
package app.apexx.pointyclicky.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density

// MARK: - The grid, as the only way to lay things out
//
// Screens never see the pixel. They pad, space and size through the few words below, every one
// of which lands on a whole UI pixel, and the UX lint (android/tools/uxlint.sh, run before every
// build) fails the build if a screen reaches past them: no `px`, no dp, no system fonts or shapes.
// Only design/ and components/ may touch the pixel; if a screen needs a new distance or a new
// shape, it is added here first, with a name.

/** Padding in named spaces: `.pad(Space.panel)`. */
@Composable
fun Modifier.pad(space: Float): Modifier = padding(ui(space))

enum class Edges { Horizontal, Vertical, Top, Bottom, Leading, Trailing }

/** Padding on some edges: `.pad(Edges.Horizontal, Space.screen)`. */
@Composable
fun Modifier.pad(edges: Edges, space: Float): Modifier {
    val d = ui(space)
    return when (edges) {
        Edges.Horizontal -> padding(horizontal = d)
        Edges.Vertical -> padding(vertical = d)
        Edges.Top -> padding(top = d)
        Edges.Bottom -> padding(bottom = d)
        Edges.Leading -> padding(start = d)
        Edges.Trailing -> padding(end = d)
    }
}

/** Size in whole UI pixels, for art-sized things: a 56-wide cover, a 180-wide dialog. */
@Composable
fun Modifier.pixels(width: Float? = null, height: Float? = null, maxWidth: Float? = null, maxHeight: Float? = null): Modifier {
    var m = this
    if (width != null) m = m.width(ui(width))
    if (height != null) m = m.height(ui(height))
    if (maxWidth != null) m = m.widthIn(max = ui(maxWidth))
    if (maxHeight != null) m = m.heightIn(max = ui(maxHeight))
    return m
}

/** A column with its spacing in named spaces (iOS's VStack centres by default; so does this). */
@Composable
fun PixelVStack(
    modifier: Modifier = Modifier, alignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    spacing: Float = Space.gap, content: @Composable ColumnScope.() -> Unit,
) = Column(modifier, Arrangement.spacedBy(ui(spacing)), alignment, content)

/** A row with its spacing in named spaces. */
@Composable
fun PixelHStack(
    modifier: Modifier = Modifier, alignment: Alignment.Vertical = Alignment.CenterVertically,
    spacing: Float = Space.gap, content: @Composable RowScope.() -> Unit,
) = Row(modifier, Arrangement.spacedBy(ui(spacing)), alignment, content)

/** A row that wraps: each item keeps its own width (a badge never breaks mid-word, as Grim's
 *  EXPERIMENTAL did beside its play time and Voice, 23 Dec 2026), and what doesn't fit moves to
 *  the next line, never past the edge. Twin: Grid.swift's PixelFlowRow (items at each line's top). */
@Composable
fun PixelFlowRow(modifier: Modifier = Modifier, spacing: Float = Space.gap, content: @Composable () -> Unit) {
    val gap = LocalPx.current * spacing
    Layout(content, modifier) { measurables, constraints ->
        val gapPx = gap.roundToInt()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val placeables = measurables.map { it.measure(Constraints()) }
        val points = ArrayList<IntOffset>(placeables.size)
        var x = 0; var y = 0; var line = 0; var widest = 0
        for (p in placeables) {
            if (x > 0 && x + p.width > width) { x = 0; y += line + gapPx; line = 0 }
            points += IntOffset(x, y)
            x += p.width + gapPx; line = maxOf(line, p.height); widest = maxOf(widest, x - gapPx)
        }
        layout(widest.coerceIn(constraints.minWidth, maxOf(constraints.minWidth, constraints.maxWidth)), (y + line).coerceAtLeast(constraints.minHeight)) {
            placeables.forEachIndexed { i, p -> p.place(points[i]) }
        }
    }
}

/** A spacer that takes what's left of a row, never less than a named space. */
@Composable
fun RowScope.PixelSpacer(min: Float = Space.gap) = Spacer(Modifier.weight(1f).widthIn(min = ui(min)))

/** A spacer that takes what's left of a column, never less than a named space. */
@Composable
fun ColumnScope.PixelSpacer(min: Float = Space.gap) = Spacer(Modifier.weight(1f).heightIn(min = ui(min)))

/** A fixed gap of a named space (where iOS stacks one view's padding on the next). */
@Composable
fun PixelGap(space: Float) = Spacer(Modifier.size(ui(space)))

/** A one-pixel line, full width, in a theme colour. */
@Composable
fun PixelRule(color: Color? = null, modifier: Modifier = Modifier) {
    val c = color ?: LocalTheme.current.edgeLight
    Box(modifier.fillMaxWidth().height(ui(1f)).background(c))
}

/** A grid of cards: a fixed count across, or as many as fit a minimum width (iOS's LazyVGrid,
 *  whose columns share the width and stand `spacing` apart, each item at its column's top left). */
@Composable
fun PixelColumns(
    count: Int? = null, minimum: Float? = null, spacing: Float = Space.header, rowSpacing: Float = Space.panel,
    modifier: Modifier = Modifier, items: List<@Composable () -> Unit>,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val px = LocalPx.current
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val gap = spacing * px
        val n = count ?: maxOf(1, ((widthPx + gap) / ((minimum ?: 1f) * px + gap)).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(ui(rowSpacing))) {
            items.chunked(n).forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ui(spacing)), Alignment.Top) {
                    for (i in 0 until n) Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { row.getOrNull(i)?.invoke() }   // GridItem alignment .top: top centre
                }
            }
        }
    }
}

/** The glow under the game's picture in play: the lit screen in a dark room. The one soft thing
 *  in the app, and the only place a shadow blurs (the platform's own, as iOS's). Never on anything
 *  drawn over the picture, so never darkening it: Compose's shadow is an elevation shadow, drawn
 *  behind its box and outside its shape, so the lines and vignette inside the box cast none (iOS
 *  puts it on the game's surface alone for the same end, 1.7.3). Worn by an empty box of its own,
 *  the picture's size, behind it: never by a box round the game's SurfaceView, which would put the
 *  surface inside the shadow's layer (Android 17's render-thread crashes, Dec 2026; EngineSurface). */
@Composable
fun Modifier.pixelGlow(): Modifier =
    shadow(ui(6f), ambientColor = Palette.black.copy(alpha = 0.7f), spotColor = Palette.black.copy(alpha = 0.7f))

/** In play, a corner button sits centred in the dead space beside the picture, never hugging
 *  the screen's edge. `gutter` is that space's width, in device pixels. */
@Composable
fun Modifier.gutterInset(edges: Edges, gutter: Float): Modifier {
    val px = LocalPx.current
    val inset = maxOf(px * Space.tight, (gutter - px * Wide.playKey) / 2)
    val d = with(LocalDensity.current) { inset.toDp() }
    return when (edges) {
        Edges.Leading -> padding(start = d)
        Edges.Trailing -> padding(end = d)
        Edges.Top -> padding(top = d)
        Edges.Bottom -> padding(bottom = d)
        Edges.Horizontal -> padding(horizontal = d)
        Edges.Vertical -> padding(vertical = d)
    }
}

/** Sets the UI pixel for everything beneath: the VGA game's zoom on this screen, measured from
 *  the whole window (system bars included), in device pixels. The shelf and the play screen both
 *  start here, so it is the same number on both, and the UI's scanlines are drawn here, once over
 *  each (UIScanlines). Also gives everything beneath a density whose font scale is 1: the pixel
 *  faces never follow the system's text size. */
@Composable
fun PixelGrid(content: @Composable () -> Unit) {
    val window = LocalWindowInfo.current.containerSize
    val px = PixelScale.forScreen(PixelScale.Size2(window.width.toFloat(), window.height.toFloat()), 1f)
    val d = LocalDensity.current
    val marks = remember { ScanlineMarks() }
    val top = WindowInsets.safeDrawing.getTop(d).toFloat()
    CompositionLocalProvider(LocalPx provides px, LocalDensity provides Density(d.density, 1f), LocalScanlineMarks provides marks) {
        Box(Modifier.fillMaxSize()) {
            content()
            UIScanlines(marks, px, top)
        }
    }
}

/** A transparent view that still takes touches: Compose's boxes always do. */
fun Modifier.touchable(): Modifier = this

/** The least height of a row you tap: Android's minimum touch, 48 dp (iOS's `TapArea.least`, 44
 *  points; android/DECISIONS.md). */
val TAP_ROW_LEAST = 48.dp

/** A row that's a button (Setup's About rows, a link line with a chevron): the whole row is the
 *  touch, the room its spacer leaves too, and it stands at least `TAP_ROW_LEAST` tall, its contents
 *  centred in that height. Every tappable row wears it, inside its `clickable` (so the touch is the
 *  grown row) and outside its own padding (STYLE.md, "Rows you tap"; iOS's `.tapRow()`). */
fun Modifier.tapRow(): Modifier = fillMaxWidth().heightIn(min = TAP_ROW_LEAST).wrapContentHeight(Alignment.CenterVertically)
