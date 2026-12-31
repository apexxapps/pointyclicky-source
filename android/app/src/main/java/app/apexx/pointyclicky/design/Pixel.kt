// Twin: Pixel.swift
package app.apexx.pointyclicky.design

import android.content.res.AssetManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.apexx.pointyclicky.services.Feed
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// MARK: - The pixel grid
//
// Every length in the UI is a multiple of one "pixel" (`px`), and that pixel is the VGA game's:
// the whole-device-pixel zoom a 320×200 game gets when it fills the screen in landscape. On
// Android `px` is counted in device pixels (the iOS app counts points, and multiplies by the
// display scale): the Pixel 10a's 1080 short side gives 5, as the iPhone 17 does. It is the same
// number on the shelf and in play, so Guybrush and the button beside him are drawn at one pixel.
// A 640×480 game draws its own picture at its own (smaller) zoom; the chrome over it stays at the
// VGA pixel, because that is the app's resolution. Every length goes through `ui()` (Grid.kt),
// the one place a UI pixel becomes a Dp.

/** The UI pixel, in device pixels, for everything beneath (set by `PixelGrid`, Grid.kt). */
val LocalPx = staticCompositionLocalOf { 5f }

object PixelScale {
    data class Size2(val width: Float, val height: Float)
    val vga = Size2(320f, 200f)

    /** The UI pixel for a screen of this size (in points, at `displayScale` device pixels a
     *  point), whichever way it is held: the zoom a 320×200 game gets on it. Android passes
     *  device pixels with a scale of 1. */
    fun forScreen(size: Size2, displayScale: Float): Float = zoom(vga, size, displayScale)

    /** The zoom a picture of `native` size gets to fill `size` in landscape: the game picture
     *  scaled to fit exactly, as big as the screen allows (the full height in landscape),
     *  whatever its resolution (11 Nov 2026: no small box for 640x480 games; 12 Dec 2026:
     *  scale to fit), drawn sharp (`sharp`). The UI's own pixel stays whole (`zoom`). */
    fun fill(native: Size2, size: Size2): Float {
        val long = max(size.width, size.height); val short = min(size.width, size.height)
        return min(long / native.width, short / native.height)
    }

    /** "Sharp" scaling for a play picture's zoom that isn't whole screen pixels (a phone's `fill`;
     *  a whole one comes back as it is): the biggest whole number of screen pixels a game pixel
     *  at or under it (the engine draws there, every pixel a crisp block), the rest a smooth step
     *  (the system's scaling of the surface, linear), so the edges stay crisp and no column is
     *  wider than its neighbours. Android passes device pixels with a scale of 1. */
    fun sharp(zoom: Float, displayScale: Float): Float =
        max(floor(zoom * displayScale + 0.001f), 1f) / displayScale

    /** The zoom a picture of `native` size gets to fill `size` in landscape: whole device
     *  pixels, so every game pixel is a crisp block, unless the whole number would waste more
     *  than a fifth of the screen (a 640×480 title on a small phone), when it fits exactly. */
    fun zoom(native: Size2, size: Size2, displayScale: Float): Float {
        val long = max(size.width, size.height); val short = min(size.width, size.height)
        val fit = min(long / native.width, short / native.height)
        val whole = floor(fit * displayScale) / displayScale
        return if (whole >= 1 / displayScale && whole / fit >= 0.78f) whole else fit
    }
}

// MARK: - Spacing
//
// The few distances the UI is built from, in pixels. If a gap isn't one of these, it's wrong.

object Space {
    const val screen = 8f    // the margin round a pane, and between its sections
    const val header = 4f    // a section header to what it heads
    const val panel = 5f     // inside a card or panel
    const val row = 3f       // inside a list row, and between rows
    const val gap = 3f       // between things on a line: icon to word, button to button
    const val tight = 2f     // between the lines of one thing: a title and its caption
    const val barGap = screen - gap // a title bar's section gap, in its row of `gap` spacing: after the box's icon, before the ✕
    const val half = 0.5f    // half a pixel, One optical centre's only fraction (STYLE.md): a small word in a bar raised
    const val dialog = 180f  // a dialog's width, or the room the Overlay leaves if narrower
    const val dialogMargin = 16f // beyond the safe area above and below every overlaid box, and the least from any side of the screen (Overlay)
    const val wideDialog = 340f // every dialog in play on a phone, one width (hints, the pause menu, Settings, Rewind, the Type box): most of a landscape phone, for the big type
    const val line = 1f      // one pixel: a rule, the inset of a highlight
    const val hud = 14f      // the in-play corner buttons' distance from the top and bottom
    const val step = 19f     // a step's cell (PixelSteps): with its gap a 22-pixel pitch, 44 points on an iPhone
    const val settingLabel = 36f // the settings' rows' names (SettingRows), small type: Behind the game on two lines
    const val settingLabelLarge = 48f // the same in the reading type (Setup's card)
    const val sheet = 400f   // a scrolling sheet's widest (OverlayKind.Sheet)
}

// MARK: - Wide (iOS's name: the measures the iPad's design brought, the phone's share of them)
//
// Pixel.swift's `Wide`. Android is phones only (DECISIONS Q1), so only what a phone layout uses
// is here; the big-screen widths stay on iOS until big screens come to Android.

object Wide {
    /// A play button's key (its 14-pixel icon and 5 each side), and its label's line under it.
    const val playKey = 24f
    const val playLabel = 9f
    /// The gap between the dashboard's columns, and between covers on the shelf.
    const val gutter = 10f
    /// Above Your collection.
    const val shelfGap = 18f
    /// An Also in play card: its least height, and the gap round and inside it.
    const val card = 56f
    const val cardGap = 6f
    /// Also in play shows at most this many on a phone (one column); the rest are in the Library.
    const val uprightCards = 4
    /// The hero's scene is never taller than this share of its width.
    const val sceneHeight = 0.41f
    /// How far the box hangs below the scene's foot.
    const val boxOverhang = 20f
    /// A game's page, and the first launch's column, never wider than this (a phone's always is narrower).
    const val page = 317f
    /// Inside the details panel; and between a game's details' sections.
    const val panelPad = 7f
    const val section = 12f
    /// The chosen box's (or moment's) amber outline, and the dark gap between it and the box.
    const val chosenLine = 2f
    /// A details scene's height for its width (the site's header scenes, 320×144).
    const val detailsScene = 0.45f
    /// How much of the box stands on the page's scene's foot.
    const val pageBoxOver = 26f
    /// Rewind: the chosen moment's picture, its height for its width.
    const val rewindScene = 0.57f
    /// A phone's Rewind sheet in play (frame 22): the picture's column, the card taking the rest.
    const val rewindPicturePhone = 150f
    /// Its height for its width: a shallower banner, so the sheet fits a phone's height whole.
    const val rewindScenePhone = 0.4f
    /// The first launch on a phone (frame 20): a shallow scene, the box a little over it.
    const val welcomeScenePhone = 44f
    const val welcomeBoxBelowPhone = 40f

    // The deck (iOS's Wide.deck*): a phone casting to a TV is the deck alone (Deck.kt, docs/tv/POC.md).
    /** The one step of the deck: the housing a step from the screen's edge, the keys a step in, the
     *  surface a step from them. Nothing in the deck chooses its own margins. */
    const val deckRhythm = Space.screen
    /** How far the dots swell round a finger, in pixels; a tap's ring of bigger dots spreads from
     *  inside it to past it in `deckRippleSteps` steps of `deckRippleStep` seconds, then is gone. */
    const val deckDimple = 28f
    const val deckRippleSteps = 5
    const val deckRippleStep = 0.07
    /** The ring's thickness, in pixels. */
    const val deckRingBand = 4f
    /** A button held: the glow under the finger, this strong (the dimple is 1) and this many dimples wide. */
    const val deckGlow = 0.7
    const val deckGlowWide = 1.6f
    /** The housing's round corners, in pixels (a laptop's: 9 Dec 2026), and the surface's
     *  inside it, a rhythm's step in, so the two curves run together. */
    const val deckHousingCorner = 14f
    const val deckCorner = deckHousingCorner - deckRhythm
    /** The dot field: a dot every this many pixels. */
    const val deckDots = 7f
}

// MARK: - Palette
//
// A 16-colour palette: midnight blues for chrome, cream for ink, amber for action, cyan for
// information, plus a few semantic colours.

object Palette {
    val ink = hex(0x16161B)        // app background: the icon's own dark
    val panel = hex(0x1B1836)      // cards, bars
    val raised = hex(0x2A2650)     // buttons, raised panels
    val edgeLight = hex(0x4A4486)  // bevel highlight
    val edgeDark = hex(0x07061A)   // bevel shadow
    val cream = hex(0xF3E9D2)      // primary text
    val parchment = hex(0xD9CDB0)  // secondary text on amber
    val muted = hex(0x9A94BD)      // secondary text
    val dim = hex(0x5C5886)        // tertiary text, disabled
    const val amberHex = 0xFFC43D
    val amber = hex(amberHex)      // primary action
    val amberDark = hex(0xB8731A)
    val cyan = hex(0x52D6E8)       // info, links, progress
    val cyanDark = hex(0x1B7C8C)
    val green = hex(0xBFE052)      // a game from us (free downloads, the FREE tag, the private collection)
    val red = hex(0xEF5F5F)        // destructive
    val magenta = hex(0xE46BC2)    // shop
    // Bevels for the coloured buttons (the primary one takes its highlight from the theme's accent).
    val greenLight = hex(0xDDF57A)
    val greenDark = hex(0x66800A)
    val redLight = hex(0xFFA3A3)
    val redDark = hex(0x7A1F1F)
    /** The muted red of a door to something that can't be undone (PixelButtonStyle.Destructive):
     *  a wine fill, its highlight, the light red its words are in. */
    val redMuted = hex(0x3A1A26)
    val redMutedLight = hex(0x5A2632)
    val white = hex(0xFFFFFF)
    val black = hex(0x000000)
    /** THE END's film (TrophyCabinet, Simon 15 Dec 2026): the slide's almost-black mount and its
     *  light edge, the film's base, and its sprocket holes, kept dark so the ending leads. */
    val filmMount = hex(0x100E14)
    val filmEdge = hex(0x2E2A3A)
    val filmBase = hex(0x050407)
    val filmHole = hex(0x2A2638)
    /** The update card's cyan panel (docs/NOTICES.md: never taken for the studio's amber), its light
     *  edge, and the sunken well its lines sit in; Setup's Update row wears the panel too. */
    val updatePanel = hex(0x183844)
    val updateLight = hex(0x3A8EA0)
    val updateWell = hex(0x0F2630)
}

fun hex(rgb: Int, alpha: Float = 1f): Color =
    Color(((rgb shr 16) and 0xFF) / 255f, ((rgb shr 8) and 0xFF) / 255f, (rgb and 0xFF) / 255f, alpha)

/** "#RRGGBB" or "RRGGBB" (magenta when it won't read, as iOS). */
fun hex(string: String): Color = hex(string.trim('#', ' ').toIntOrNull(16) ?: 0xFF00FF)

/** Part of the way to white: a bevel's highlight from its fill. */
fun Color.lifted(amount: Float): Color {
    fun up(v: Float) = v + (1 - v) * amount
    return Color(up(red), up(green), up(blue), alpha)
}

/** A key's side from its fill (its bottom and right bevel): the same hue, a little deeper and
 *  darker, as the accent's dark is from the accent. Distinct from the fill and from a bevel's
 *  near-black, so the side reads as part of the key (STYLE.md, "Buttons"). */
val Color.side: Color get() {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], minOf(1f, hsv[1] * 1.25f), hsv[2] * 0.72f))).copy(alpha = alpha)
}

// MARK: - Type
//
// Two faces on one 8-pixel grid, every font pixel exactly one UI pixel. `display` is the chunky
// arcade caps for titles; `ui` is the lowercase face for everything you read. `small` is the same
// face as `ui`, kept as a name for captions so a view says what a line is for.

enum class PixelFace {
    Display, Ui, Small;

    val family: FontFamily get() = if (this == Display) PixelFonts.display else PixelFonts.ui
    /** Native pixel grid of the face (em height in font pixels). */
    val grid: Float get() = PixelFonts.GRID
    /** The face's own line, in ems (hhea ascent + descent): what iOS lays a line out by. */
    val line: Float get() = if (this == Display) 1f else 1.125f
}

object PixelFonts {
    // Both true integer-grid faces (see docs/research-fonts-and-touch.md). From the iOS app's
    // Resources/Fonts, read as assets (shared, never copied).
    const val GRID = 8f
    lateinit var display: FontFamily; private set   // PressStart2P-Regular: arcade caps
    lateinit var ui: FontFamily; private set        // Tiny5-Regular: lowercase, captions and reading alike
    fun load(assets: AssetManager) {
        display = FontFamily(Font("Fonts/PressStart2P-Regular.ttf", assets))
        ui = FontFamily(Font("Fonts/Tiny5-Variable.ttf", assets))
    }
}

/** A pixel font's style, sized so every font pixel covers a whole number of device pixels.
 *  The system font scale never applies: PixelGrid gives everything beneath a density with a
 *  font scale of 1 (as `fixedSize` keeps Dynamic Type off the grid on iOS). Wrapped lines sit
 *  two font pixels apart (iOS's `lineSpacing(ppp * 2)`); a single line is the face's own. */
fun pixelStyle(face: PixelFace, devicePerPixel: Float, density: Density, color: Color, align: TextAlign = TextAlign.Start): TextStyle {
    val dev = max(1f, devicePerPixel.roundToInt().toFloat())
    val em = face.grid * dev
    with(density) {
        return TextStyle(
            fontFamily = face.family, color = color, textAlign = align,
            fontSize = (em / this.density).sp,
            lineHeight = ((em * face.line + 2 * dev) / this.density).sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
        )
    }
}

/** Text on the pixel grid. Every font pixel is exactly `scale` UI pixels (default 1, and nothing
 *  in the app passes anything else), so type sits on the same grid as the art and the covers. */
@Composable
fun PixelText(
    text: String, modifier: Modifier = Modifier, face: PixelFace = PixelFace.Ui, scale: Float = 1f,
    color: Color? = null, maxLines: Int = Int.MAX_VALUE, minLines: Int = 1, align: TextAlign = TextAlign.Start,
    softWrap: Boolean = true,
) {
    val px = LocalPx.current
    val theme = LocalTheme.current
    // SwiftUI sizes wrapped text to its widest line; Compose to the whole width offered. In a
    // centred stack that's the difference between a paragraph sitting in the middle and one
    // pinned to the left (the game page's store note, Twin 27 Nov 2026): hug the widest line.
    val laid = androidx.compose.runtime.remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
    BasicText(
        text,
        modifier.layout { m, c ->
            val p = m.measure(c)
            val r = laid[0]
            if (r == null || r.lineCount < 2) return@layout layout(p.width, p.height) { p.place(0, 0) }
            val left = (0 until r.lineCount).minOf { r.getLineLeft(it) }
            val right = (0 until r.lineCount).maxOf { r.getLineRight(it) }
            val w = kotlin.math.ceil(right - left).toInt().coerceIn(c.minWidth, p.width)
            layout(w, p.height) { p.place(-kotlin.math.floor(left).toInt(), 0) }
        },
        style = pixelStyle(face, px * scale, LocalDensity.current, color ?: theme.cream, align),
        maxLines = maxLines, minLines = minLines, softWrap = softWrap,
        // A text held to a number of lines ends a cut line with "…", as SwiftUI's `.lineLimit` does (Twin's mapping).
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        onTextLayout = { laid[0] = it },
    )
}

// MARK: - Shapes

/** A rectangle with the classic one-pixel notched corners. */
class NotchedRect(private val notch: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(path(size, notch))

    companion object {
        fun path(s: Size, n: Float, at: Offset = Offset.Zero): Path = Path().apply {
            val x0 = at.x; val y0 = at.y; val x1 = at.x + s.width; val y1 = at.y + s.height
            moveTo(x0 + n, y0); lineTo(x1 - n, y0); lineTo(x1 - n, y0 + n); lineTo(x1, y0 + n)
            lineTo(x1, y1 - n); lineTo(x1 - n, y1 - n); lineTo(x1 - n, y1); lineTo(x0 + n, y1)
            lineTo(x0 + n, y1 - n); lineTo(x0, y1 - n); lineTo(x0, y0 + n); lineTo(x0 + n, y0 + n); close()
        }
    }
}

/** A rectangle with round corners drawn in whole pixels, a step at a time (iOS's PixelRoundRect:
 *  the Actions bubble, PlayRules.actionsCorner). `radius` is in pixels. */
object PixelRoundRect {
    fun path(s: Size, radius: Int, px: Float, at: Offset = Offset.Zero): Path {
        val x0 = at.x; val y0 = at.y; val x1 = at.x + s.width; val y1 = at.y + s.height
        // How far each pixel row near a corner is pulled in, from the circle's edge.
        val rr = radius.toDouble()
        val insets = (0 until radius).map { row ->
            val dy = rr - row - 0.5
            Math.round(rr - Math.sqrt(rr * rr - dy * dy)).toFloat() * px
        }
        val pts = ArrayList<Offset>()
        // Down the left side: the top corner's steps, the straight, the bottom corner's steps.
        for ((i, inset) in insets.withIndex()) { val y = y0 + i * px; pts += Offset(x0 + inset, y); pts += Offset(x0 + inset, y + px) }
        for (i in insets.indices.reversed()) { val y = y1 - (i + 1) * px; pts += Offset(x0 + insets[i], y); pts += Offset(x0 + insets[i], y + px) }
        // Up the right side, mirrored.
        for ((i, inset) in insets.withIndex()) { val y = y1 - i * px; pts += Offset(x1 - inset, y); pts += Offset(x1 - inset, y - px) }
        for (i in insets.indices.reversed()) { val y = y0 + (i + 1) * px; pts += Offset(x1 - insets[i], y); pts += Offset(x1 - insets[i], y - px) }
        return Path().apply {
            if (pts.isEmpty()) { addRect(androidx.compose.ui.geometry.Rect(x0, y0, x1, y1)); return@apply }
            moveTo(pts[0].x, pts[0].y); for (p in pts.drop(1)) lineTo(p.x, p.y); close()
        }
    }
}

/** Pixel art draws hard pixels: a shape's fill, without anti-aliasing (Compose's default would
 *  soften any edge off the device grid). Every pixel shape is drawn by this or `pixelOutline`
 *  (tools/uxlint.sh: no `drawPath` outside design/). */
fun DrawScope.pixelFill(path: Path, color: Color) = drawIntoCanvas { it.drawPath(path, hardPaint(color)) }

/** A shape's outline, as SwiftUI's `shape.stroke(lineWidth: px)`: `px` wide and centred on the
 *  very path the fill used (half outside it, half in), so no fill can show beyond the line. Never a
 *  path recomputed smaller to keep the line inside (Twin's mapping: the tab bar's corner showed its
 *  lit fill outside a stroke drawn on a recomputed staircase, the studio's Pixel, 27 Nov 2026). Hard
 *  pixels: with an odd `px` the line's edges fall on half pixels, which anti-aliasing would blur. */
fun DrawScope.pixelOutline(path: Path, color: Color, px: Float) = drawIntoCanvas {
    it.drawPath(path, hardPaint(color).apply { style = PaintingStyle.Stroke; strokeWidth = px })
}

private fun hardPaint(color: Color) = Paint().apply { this.color = color; isAntiAlias = false }

// MARK: - Modifiers

/** Raised panel with a one-pixel bevel and notched corners: light on top/left, dark on
 *  bottom/right (reversed when pressed). Compose draws a modifier's background beneath what
 *  follows it in the chain, so a panel comes before the padding it holds. */
@Composable
fun Modifier.pixelPanel(fill: Color? = null, light: Color? = null, dark: Color? = null, pressed: Boolean = false): Modifier {
    val px = LocalPx.current; val theme = LocalTheme.current
    val f = fill ?: theme.panel; val l = light ?: theme.edgeLight; val d = dark ?: theme.edgeDark
    val top = if (pressed) d else l; val bottom = if (pressed) l else d
    return drawBehind {
        pixelFill(NotchedRect.path(size, px), f)
        val w = size.width; val h = size.height
        drawRect(top, Offset(px, 0f), Size(w - 2 * px, px))
        drawRect(top, Offset(0f, px), Size(px, h - 2 * px))
        drawRect(bottom, Offset(px, h - px), Size(w - 2 * px, px))
        drawRect(bottom, Offset(w - px, px), Size(px, h - 2 * px))
    }
}

/** A hard, offset pixel shadow in the theme's shadow colour (no blur: this is a 1980s screen).
 *  It goes before the panel it lies under (`Modifier.pixelShadow().pixelPanel()`). */
@Composable
fun Modifier.pixelShadow(color: Color? = null, depth: Float = 1f): Modifier {
    val px = LocalPx.current; val c = color ?: LocalTheme.current.edgeDark
    return drawBehind { translate(px * depth, px * depth) { pixelFill(NotchedRect.path(size, px), c) } }
}

/** A card on a screen: padded (`pad`, the grid's panel unless a card says more), full width, on a
 *  panel; `raised` adds the drop shadow Home's cards have. Every screen's cards are drawn by this. */
@Composable
fun Modifier.pixelCard(pad: Float = Space.panel, raised: Boolean = false): Modifier =
    fillMaxWidth().let { if (raised) it.pixelShadow(depth = 2f) else it }.pixelPanel().pad(pad)

/** Crisp pixel-art image: scales by whole pixels only (FilterQuality.None). */
@Composable
fun PixelImage(name: String, modifier: Modifier = Modifier, scale: Float = 1f, grey: Boolean = false) {
    val img = Feed.image(name) ?: return
    val w = ui(img.width * scale); val h = ui(img.height * scale)
    Image(
        img, null, modifier.size(w, h).clearAndSetSemantics {}, filterQuality = FilterQuality.None,
        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
        colorFilter = if (grey) ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) }) else null,
    )
}

/** Small 12×12 glyph from the icon sheet (Art/icon-<name>.png), tinted. No scale (13 Dec *  2026, the one pixel): an icon is always drawn one image pixel to one UI pixel. A bigger button
 *  gets more room round its icon, never fatter pixels. */
@Composable
fun PixelIcon(name: String, modifier: Modifier = Modifier, color: Color? = null) {
    val img = Feed.image("icon-$name") ?: return
    val tint = color ?: LocalTheme.current.cream
    Image(
        img, null, modifier.size(ui(img.width.toFloat()), ui(img.height.toFloat())).clearAndSetSemantics {},
        filterQuality = FilterQuality.None, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
        colorFilter = ColorFilter.tint(tint, BlendMode.SrcIn),
    )
}

/** n UI pixels as a Dp: the one place the pixel becomes a length (Grid.kt's words use it). */
/** `n` app pixels as device pixels, for a touch's own rules (Direct Touch's reach between a tap and
 *  its pair), which count in the pointer's device pixels. */
@Composable
fun appToDevice(n: Float): Float = n * LocalPx.current

/** `n` of iOS's points as device pixels, a dp each (Android's own touch unit), for a touch's rules
 *  that iOS counts in points: the tap's slop, the two-finger spread, Direct Touch's edge band (TouchFeel). */
@Composable
fun pointsToDevice(n: Float): Float = n * LocalDensity.current.density

@Composable
@ReadOnlyComposable
fun ui(n: Float): Dp = with(LocalDensity.current) { (n * LocalPx.current).toDp() }

@Composable
@ReadOnlyComposable
fun ui(n: Int): Dp = ui(n.toFloat())

