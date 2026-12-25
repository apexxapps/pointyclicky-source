// Twin: PixelTabBar.swift
package app.apexx.pointyclicky.components

import app.apexx.pointyclicky.services.AppLog
import android.graphics.PathMeasure
import android.graphics.RectF
import android.os.Build
import android.view.RoundedCorner
import app.apexx.pointyclicky.BuildConfig
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import app.apexx.pointyclicky.design.FillingFromBottom
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.design.pixelOutline
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.services.Sfx
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

enum class AppTab(val raw: String, val title: String, val icon: String) {
    Home("home", "Home", "home"), Library("library", "Library", "shelf"), Add("add", "Add", "plus");
    companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

/** The tray: three bevelled boxes in the SCUMM verb-grid style, the chosen one lit amber, sitting
 *  right on the bottom of the screen. The outer two run to the screen's edges and their outside
 *  bottom corners follow the glass, concentric at the tray's margin, drawn as a pixel staircase so
 *  it still looks drawn rather than rounded. Both platforms trace their own real glass: iOS its
 *  continuous corner (`GlassCorner.traced` in PixelTabBar.swift), Android the display's real
 *  outline (`Display.getShape()`, GlassCorner). `bottomInset`: the
 *  gesture bar's height, in device pixels; the labels sit above it, the boxes fill it. */
@Composable
fun PixelTabBar(selection: AppTab, onSelect: (AppTab) -> Unit, bottomInset: Float = 0f) {
    val px = LocalPx.current; val theme = LocalTheme.current
    // The display's own outline (API 34+), else its reported radius as a circle (API 31); the
    // display's, not the window's insets: those are null until the view is attached, and remembered
    // from a first frame they'd draw square boxes for good. The Pixel 10a emulator's outline is a
    // plain rectangle (its AVD's screen is square), so there the boxes are square; a real Pixel's
    // follow its glass. The store's screenshot rig hands over a real phone's outline (Shot.glass).
    val context = LocalContext.current
    val view = LocalView.current
    val inset = px * Space.header
    val glass = remember(context, view, inset) {
        val display = context.display
        val outline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (app.apexx.pointyclicky.app.Shot.glass() ?: display.shape.path).let(::outlinePoints) else null
        if (outline != null && outline.second.width > 0f) {
            val (points, screen) = outline
            listOf(false, true).map { GlassCorner.of(points, screen, it, inset) }
        } else {
            val radius = display.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat()
                ?: view.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat() ?: 0f
            GlassCorner.circle(maxOf(px * Space.header, radius - inset)).let { listOf(it, it) }
        }
    }
    SelectionFeel(selection)
    Row(
        Modifier.fillMaxWidth()
            .drawBehind { drawRect(theme.panel); drawRect(theme.edgeLight, Offset.Zero, Size(size.width, px)) }
            .padding(start = ui(Space.header), end = ui(Space.header), top = ui(Space.gap), bottom = ui(Space.header)),
        Arrangement.spacedBy(ui(Space.gap)),
    ) {
        for (tab in AppTab.entries) {
            val active = tab == selection
            val corner = when (tab) { AppTab.Home -> VerbCorner.BottomLeft; AppTab.Add -> VerbCorner.BottomRight; else -> VerbCorner.None }
            val extra = with(LocalDensity.current) { (maxOf(0f, bottomInset - inset) / 2).toDp() }
            val total = Installs.total
            Column(
                Modifier.weight(1f)
                    .drawBehind {
                        val shape = verbPath(size, corner, if (corner == VerbCorner.BottomRight) glass[1] else glass[0], px * Space.tight, px)
                        pixelFill(shape, if (active) theme.raised else theme.panel)
                        // The bevel: a light line along the top, the dark outline round the shape
                        // (the fill's own path, as iOS's `shape.stroke`).
                        drawRect(if (active) theme.edgeLight else theme.raised, Offset(px, 0f), Size(size.width - px * BOTH_ENDS, px))
                        pixelOutline(shape, theme.edgeDark, px)
                    }
                    .clickable(remember { MutableInteractionSource() }, null) { if (!active) { Sfx.play(Sfx.Tap); onSelect(tab) } }
                    .semantics { role = Role.Tab; selected = active }   // its words are its name, as on iOS ("HOME")
                    .padding(vertical = ui(Space.header) + extra),
                Arrangement.spacedBy(ui(Space.tight)), Alignment.CenterHorizontally,
            ) {
                // While games come in, the Library's shelf is a download arrow filling with all of
                // them together (Installs.total; 14 Nov 2026).
                if (tab == AppTab.Library && total != null) FillingIcon(total)
                else PixelIcon(tab.icon, color = if (active) theme.amber else theme.dim)
                PixelText(tab.title.uppercase(), face = PixelFace.Small, color = if (active) theme.amber else theme.muted)
            }
        }
    }
}

private var lastOutline: String? = null

/** The display's outline as points a device pixel apart, in order, and the screen it bounds (DEBUG
 *  builds log the bottom corners', to check against the phone's own `config_mainDisplayShape`). */
private fun outlinePoints(path: android.graphics.Path): Pair<List<Offset>, Size> {
    val bounds = RectF().also { path.computeBounds(it, true) }
    val measure = PathMeasure(path, true)
    val at = FloatArray(2)
    val points = (0 until measure.length.toInt()).map { measure.getPosTan(it.toFloat(), at, null); Offset(at[0], at[1]) }
    if (BuildConfig.DEBUG) {
        val line = "outline ${bounds.width()}x${bounds.height()}: " +
            points.filter { it.y > bounds.bottom - 200 && (it.x < 200 || it.x > bounds.right - 200) }.filterIndexed { i, _ -> i % 8 == 0 }
                .joinToString(" ") { "%.1f,%.1f".format(it.x, it.y) }
        // Said when it changes, as iOS's glass line is: every new tab bar asks again, and the kept log is a problem report's.
        if (line != lastOutline) { lastOutline = line; AppLog.note("glass", line) }
    }
    return points to Size(bounds.right.roundToInt().toFloat(), bounds.bottom.roundToInt().toFloat())   // a control point overshoots a hair
}

/** The Library tab while games come in: the download icon in white, filling amber from the bottom
 *  up with everything on its way, in whole rows of the icon (12x12, the bottom row empty). */
@Composable
fun FillingIcon(fill: Double) {
    val theme = LocalTheme.current
    val lit = app.apexx.pointyclicky.design.Fill.lit(11, fill)
    FillingFromBottom(lit + 1, base = { PixelIcon("download", color = theme.white) }, lit = { PixelIcon("download", color = theme.amber) })
}

enum class VerbCorner { None, BottomLeft, BottomRight }

/** A bottom corner of the glass, moved in by the tray's margin so it is concentric with the screen's
 *  own: its outline as line segments in the box's corner, (in from the box's side, up from its
 *  bottom). Android reads the real outline (`Display.getShape()`, API 34+): a Pixel 10a's corner is
 *  no circle but a long, easing curve, 195 device pixels along each edge and 42 in from the corner on
 *  the diagonal, where the radius it reports (115) would turn in 115 along and 34 in, so a circle sat
 *  off the glass along the whole curve (the studio's Pixel, 27 Nov 2026). Below 34, or with no shape, the
 *  reported radius as a circle. iOS does the same with its own glass (`GlassCorner.traced` in
 *  PixelTabBar.swift traces the continuous corner); the stair that follows is one walk on both. */
class GlassCorner(private val segments: List<Pair<Offset, Offset>>) {
    /** How far in from the box's side the glass's curve is at `up` above its bottom; 0 past the curve. */
    fun inAt(up: Float): Float {
        var most = 0f
        for ((a, b) in segments) {
            if (a.y == b.y || (a.y - up) * (b.y - up) > 0f) continue
            most = maxOf(most, a.x + (up - a.y) / (b.y - a.y) * (b.x - a.x))
        }
        return most
    }

    companion object {
        /** A quarter circle of `radius`, already concentric (the glass's radius less the margin). */
        fun circle(radius: Float): GlassCorner {
            val p = (0..90).map { val a = Math.toRadians(it.toDouble()); Offset(radius - radius * cos(a).toFloat(), radius - radius * sin(a).toFloat()) }
            return GlassCorner(p.zipWithNext())
        }

        /** The corner of a closed outline of the screen (`outline`: points along it in order, in
         *  screen pixels, the screen `screen` big): each point moved in by `margin` along the curve's
         *  inward normal, then put in the box's corner (the box sits `margin` in from both edges). */
        fun of(outline: List<Offset>, screen: Size, right: Boolean, margin: Float): GlassCorner {
            val n = outline.size
            val centre = Offset(screen.width / 2, screen.height / 2)
            val local = List(n) { i ->
                val p = outline[i]; val t = outline[(i + 1) % n] - outline[(i + n - 1) % n]
                val len = t.getDistance().takeIf { it > 0f } ?: 1f
                var normal = Offset(-t.y / len, t.x / len)
                if (normal.x * (centre.x - p.x) + normal.y * (centre.y - p.y) < 0f) normal = -normal
                val q = p + normal * margin
                Offset((if (right) screen.width - q.x else q.x) - margin, screen.height - q.y - margin)
            }
            // Only the bottom corner's own segments: neighbours along the outline, both near it.
            fun near(q: Offset) = q.x > -margin * 2 && q.x < screen.width / 2 && q.y > -margin * 2 && q.y < screen.height / 2
            return GlassCorner((0 until n).map { local[it] to local[(it + 1) % n] }.filter { near(it.first) && near(it.second) })
        }
    }
}

/** A verb box: notched corners like the verb grid, except one bottom corner may instead follow the
 *  glass, stepped onto the pixel grid. Start top-left, go clockwise (as iOS's path). */
fun verbPath(s: Size, corner: VerbCorner, glass: GlassCorner, step: Float, n: Float): Path = Path().apply {
    val p = verbPoints(s, corner, glass, step, n)
    moveTo(p[0].x, p[0].y)
    for (q in p.drop(1)) lineTo(q.x, q.y)
    close()
}

/** The verb box's corners in order, the path's points (pure, so its tests run on the JVM). */
fun verbPoints(s: Size, corner: VerbCorner, glass: GlassCorner, step: Float, n: Float): List<Offset> = buildList {
    val minX = 0f; val minY = 0f; val maxX = s.width; val maxY = s.height
    fun to(x: Float, y: Float) = add(Offset(x, y))
    to(minX + n, minY); to(maxX - n, minY); to(maxX - n, minY + n); to(maxX, minY + n)
    if (corner == VerbCorner.BottomRight) {
        for (q in stair(glass, s, step, n).asReversed()) to(maxX - q.x, maxY - q.y)
    } else { to(maxX, maxY - n); to(maxX - n, maxY - n); to(maxX - n, maxY) }
    if (corner == VerbCorner.BottomLeft) {
        for (q in stair(glass, s, step, n)) to(minX + q.x, maxY - q.y)
    } else { to(minX + n, maxY); to(minX + n, maxY - n); to(minX, maxY - n) }
    to(minX, minY + n); to(minX + n, minY + n)
}

/** The glass's curve as axis-aligned steps of `step`, as (in from the side, up from the bottom), from
 *  where it leaves the bottom to where it meets the side: each row of the stair one step tall, its
 *  edge where the curve is at the row's middle, snapped to whole steps from the box's own corner, so
 *  the stair is whole steps and meets both straight sides squarely whatever the box's width (snapped
 *  from the screen's origin, a box whose width isn't a whole number of steps began its stair half a
 *  step out past its own side, as iOS's VerbShape). */
private fun stair(glass: GlassCorner, s: Size, step: Float, n: Float): List<Offset> {
    fun whole(v: Float) = floor(v + 0.5f)                     // Swift's rounded() (v is never negative)
    val widest = floor((s.width / 2) / step) * step
    val rows = floor((s.height - n - step) / step).toInt()     // the stair stops short of the top notch
    val edges = (0 until rows).map { minOf(widest, whole(glass.inAt((it + 0.5f) * step) / step) * step) }.takeWhile { it > 0f }
    if (edges.isEmpty()) return listOf(Offset(0f, 0f))
    val p = mutableListOf(Offset(edges[0], 0f))
    for ((k, x) in edges.withIndex()) {
        val up = (k + 1) * step
        p.add(Offset(x, up)); p.add(Offset(edges.getOrElse(k + 1) { 0f }, up))
    }
    // A row as wide as the one below is no step: drop the corners it would leave mid-line.
    val d = p.distinct()
    return d.filterIndexed { i, q ->
        val a = d.getOrNull(i - 1); val b = d.getOrNull(i + 1)
        a == null || b == null || !((a.x == q.x && q.x == b.x) || (a.y == q.y && q.y == b.y))
    }
}
