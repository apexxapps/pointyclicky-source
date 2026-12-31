// Twin: Attract.swift (TVStyle, Pixels, CodeBoxes, PixelGlyph, capTop, at)
package app.apexx.pointyclicky.tv.design

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.EaseInOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.Font as AssetFont
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit

/** The wireframe's colours and type: the app's own (PointyClicky/Design), as the TV has them.
 *
 *  The grid (round 9): the words, code boxes and footer on one UI pixel, `U` points (a 480x270 grid
 *  on tvOS's 1920x1080-point screen), every gap and border whole multiples of it. Here a point is the
 *  TV screen's width over 1920 (one device pixel on a 1080p TV, two on a 4K one), so every screen of
 *  the loop lands on the same grid as the Apple TV's. The pictures keep their own scale, drawn sharp. */
object TVStyle {
    /** The UI pixel, in points (see the header). */
    const val U = 4f
    /** The screen on that grid, and the margin kept clear round it (tvOS's safe area, 80 by 60 points). */
    const val SCREEN_W = 480f
    const val SCREEN_H = 270f
    const val SIDE = 20f
    const val END = 15f
    /** tvOS's screen, in points: the TV's width is this many points. */
    const val POINTS_ACROSS = 1920f

    val ink = Color(0xFF16161B)
    val panel = Color(0xFF1B1836)
    val raised = Color(0xFF2A2650)
    val hi = Color(0xFF4A4486)
    val lo = Color(0xFF07061A)
    val cream = Color(0xFFF3E9D2)
    val muted = Color(0xFF9A94BD)
    val amber = Color(0xFFFFC43D)
    val cyan = Color(0xFF52D6E8)
    val black = Color(0xFF000000)
    /** The clip's name tag behind its words. */
    val tag = lo.copy(alpha = 0.8f)

    /** From the baseline up to the capitals' top, in font pixels (measured on the TV's screenshots), and
     *  the display face's capitals' height. */
    const val DISPLAY_CAPS = 8f
    const val READING_CAPS = 5f
    const val DISPLAY_HIGH = 7f
}

/** The two faces: the arcade capitals and the reading face. */
enum class Face { DISPLAY, READING }

/** One point of tvOS's screen, on this TV: in Dp and device pixels. */
class TVGrid(val point: Dp, val pointPx: Float, val display: FontFamily, val reading: FontFamily)

val LocalTVGrid = staticCompositionLocalOf<TVGrid> { error("TVScreen sets the grid") }

/** The TV's whole screen, its grid set from its width: every view of the receiver inside it. */
@Composable
fun TVScreen(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val faces = remember {
        FontFamily(AssetFont("Fonts/PressStart2P-Regular.ttf", context.assets)) to FontFamily(AssetFont("Fonts/Tiny5-Variable.ttf", context.assets))
    }
    BoxWithConstraints(Modifier.background(TVStyle.black)) {
        val density = LocalDensity.current
        val point = maxWidth / TVStyle.POINTS_ACROSS
        val grid = remember(point) { TVGrid(point, with(density) { point.toPx() }, faces.first, faces.second) }
        CompositionLocalProvider(LocalTVGrid provides grid) { content() }
    }
}

/** `n` UI pixels. */
@Composable fun u(n: Float): Dp = LocalTVGrid.current.point * (n * TVStyle.U)
/** `n` points. */
@Composable fun pt(n: Float): Dp = LocalTVGrid.current.point * n

/** Placed with its top left at (x, y) UI pixels in the box it's in. */
@Composable fun Modifier.at(x: Float, y: Float): Modifier = this.offset(u(x), u(y))

/** `w` by `h` UI pixels. */
@Composable fun Modifier.grid(w: Float, h: Float): Modifier = this.size(u(w), u(h))
@Composable fun Modifier.gridWidth(w: Float): Modifier = this.width(u(w))
@Composable fun Modifier.gridHeight(h: Float): Modifier = this.height(u(h))
@Composable fun Modifier.gridPadding(horizontal: Float = 0f, vertical: Float = 0f): Modifier = this.padding(horizontal = u(horizontal), vertical = u(vertical))
@Composable fun Modifier.gridPaddingTop(top: Float): Modifier = this.padding(top = u(top))
@Composable fun Modifier.gridPaddingBottom(bottom: Float): Modifier = this.padding(bottom = u(bottom))

/** Its top at its capitals' top, not the line's (`caps` font pixels at `k`), so a line of words lines
 *  up with the art beside it on the grid. */
@Composable
fun Modifier.capTop(caps: Float, k: Float = 1f): Modifier {
    val capsPx = caps * k * TVStyle.U * LocalTVGrid.current.pointPx
    return this.layout { m, c ->
        val p = m.measure(c)
        val shift = (p[FirstBaseline] - capsPx).toInt()
        layout(p.width, p.height) { p.place(0, -shift) }
    }
}

/** Shown or not, keeping its place (SwiftUI's `.opacity`). */
fun Modifier.shown(on: Boolean): Modifier = this.alpha(if (on) 1f else 0f)

/** PRESS TO START's slow pulse: full, then 0.35, and back, 1.1 s each way, for ever. */
@Composable
fun Modifier.pulsing(): Modifier {
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(1f, 0.35f, InfiniteRepeatableSpec(tween(1100, easing = EaseInOut), RepeatMode.Reverse), label = "pulse")
    return this.alpha(a)
}

/** A panel: its fill, the lit line along its top, the dark border (iOS draws the border last, over the line). */
@Composable
fun Modifier.tvPanel(fill: Color = TVStyle.panel): Modifier {
    val line = LocalTVGrid.current.pointPx * TVStyle.U
    return this
        .background(fill)
        .drawBehind { drawRect(TVStyle.hi, Offset.Zero, Size(size.width, line)) }
        .border(u(1f), TVStyle.lo)
}

/** The screen's ink, behind the loop; the steps' number squares in amber. */
fun Modifier.inkFill(): Modifier = this.background(TVStyle.ink)
fun Modifier.amberFill(): Modifier = this.background(TVStyle.amber)

/** The clip's name tag: the dark at 0.8, the dark border. */
@Composable
fun Modifier.tvTag(): Modifier = this.background(TVStyle.tag).border(u(1f), TVStyle.lo)

/** A line of words in one of the two faces, each font pixel `k` UI pixels (the face's em is 8 font
 *  pixels), fixed in size whatever the TV's text size. */
@Composable
fun PixelLine(text: String, face: Face, colour: Color, modifier: Modifier = Modifier, k: Float = 1f, centred: Boolean = false, end: Boolean = false, wraps: Boolean = false) {
    val g = LocalTVGrid.current
    val density = LocalDensity.current
    val size: TextUnit = with(density) { (8 * k * TVStyle.U * g.pointPx).toSp() }
    BasicText(
        text, modifier,
        style = TextStyle(color = colour, fontFamily = if (face == Face.DISPLAY) g.display else g.reading, fontSize = size,
            // The face's own line height, as iOS's Text; wrapped lines balanced, as iOS breaks them (no word left alone).
            lineBreak = if (wraps) LineBreak(LineBreak.Strategy.Balanced, LineBreak.Strictness.Normal, LineBreak.WordBreak.Default) else LineBreak.Simple,
            textAlign = when { centred -> TextAlign.Center; end -> TextAlign.End; else -> TextAlign.Start }),
        softWrap = wraps, maxLines = if (wraps) Int.MAX_VALUE else 1,
    )
}

/** Two pieces of words on one line, in their own colours ("PLAYING FROM " + the phone). */
@Composable
fun PixelLine2(first: String, firstColour: Color, second: String, secondColour: Color, face: Face, modifier: Modifier = Modifier) {
    TVRow(0f, modifier) {
        PixelLine(first, face, firstColour)
        PixelLine(second, face, secondColour)
    }
}

/** A row and a column with their gaps in UI pixels. */
@Composable
fun TVRow(gap: Float, modifier: Modifier = Modifier, alignment: Alignment.Vertical = Alignment.CenterVertically, content: @Composable RowScope.() -> Unit) =
    Row(modifier, Arrangement.spacedBy(u(gap)), alignment, content)

@Composable
fun TVColumn(gap: Float, modifier: Modifier = Modifier, alignment: Alignment.Horizontal = Alignment.CenterHorizontally, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier, Arrangement.spacedBy(u(gap)), alignment, content)

/** An image from the TV's art (PointyClickyTV/Resources/Attract), each of its pixels `scale` points
 *  (the UI pixel unless said), drawn sharp; `shadow`: a black copy 2 UI pixels down and right (the covers'). */
@Composable
fun Pixels(name: String, scale: Float = TVStyle.U, shadow: Boolean = false, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap = remember(name) { Art.bitmap(context, name) } ?: return
    val w = pt(bitmap.width * scale); val h = pt(bitmap.height * scale)
    val off = LocalTVGrid.current.pointPx * 2 * TVStyle.U
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    Image(image, null, modifier.size(w, h).then(if (shadow) Modifier.drawShadow(off) else Modifier),
        contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
}

private fun Modifier.drawShadow(off: Float): Modifier = this.drawBehind { drawRect(TVStyle.black, Offset(off, off), size) }

/** The TV's art, read once. */
object Art {
    private val cache = HashMap<String, Bitmap?>()
    fun bitmap(context: android.content.Context, name: String): Bitmap? = synchronized(cache) {
        cache.getOrPut(name) { runCatching { context.assets.open("Attract/$name.png").use(BitmapFactory::decodeStream) }.getOrNull() }
    }
}

/** The code, a letter in each box (the phone's entry has the same four): the letters at two font
 *  pixels to the UI pixel, each box `BOX` UI pixels, `GAP` apart. */
object CodeBoxes {
    const val BOX_W = 28f
    const val BOX_H = 41f
    const val GAP = 3f
    const val WIDTH = 4 * BOX_W + 3 * GAP

    @Composable
    operator fun invoke(code: String, modifier: Modifier = Modifier) {
        TVRow(GAP, modifier) {
            for (letter in code) {
                Box(Modifier.grid(BOX_W, BOX_H).tvPanel(TVStyle.raised), contentAlignment = Alignment.Center) {
                    PixelLine(letter.toString(), Face.DISPLAY, TVStyle.amber, k = 2f)
                }
            }
        }
    }
}

/** A little picture drawn on the grid from rows of characters: `#` cream, `o` amber, `.` nothing. */
@Composable
fun PixelGlyph(rows: List<String>, modifier: Modifier = Modifier, k: Float = 1f) {
    val px = LocalTVGrid.current.pointPx * TVStyle.U * k
    Canvas(modifier.size(u(k * (rows.firstOrNull()?.length ?: 0)), u(k * rows.size))) {
        for ((y, row) in rows.withIndex()) {
            for ((x, ch) in row.withIndex()) {
                if (ch == '.') continue
                drawRect(if (ch == 'o') TVStyle.amber else TVStyle.cream, Offset(x * px, y * px), Size(px, px))
            }
        }
    }
}

object Glyphs {
    /** The remote's centre button: the Siri Remote's clickpad as tvOS draws it, a stand-in for Simon to
     *  redraw (docs/tv/REEL.md, "The glyph"): the remote's top, 9x13, its outline in cream, the round
     *  pad, its centre lit amber (press here). */
    val clickpad = listOf(
        ".#######.",
        "#.......#",
        "#..###..#",
        "#.#...#.#",
        "#.#.o.#.#",
        "#.#...#.#",
        "#..###..#",
        "#.......#",
        "#.##.##.#",
        "#.......#",
        "#.##.##.#",
        "#.......#",
        ".#######.",
    )
    /** Play, as tall as the display face's capitals. */
    val play = listOf("#...", "##..", "###.", "####", "###.", "##..", "#...")
}

/** The footer's fade, to the screen's edges, from clear above its top line to the dark at its foot. */
@Composable
fun FooterFade(height: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(u(height)).background(
        Brush.verticalGradient(0f to TVStyle.lo.copy(alpha = 0f), 0.45f to TVStyle.lo.copy(alpha = 0.92f))))
}

/** Words that TalkBack says in place of what's drawn. */
fun Modifier.spoken(words: String): Modifier = this.clearAndSetSemantics { contentDescription = words }
