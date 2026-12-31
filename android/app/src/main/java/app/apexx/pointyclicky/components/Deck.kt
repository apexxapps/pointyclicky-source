// Twin: Deck.swift (the casting deck: FramedPlay.swift's castDeck, DeckChrome's corners, DeckSurface, DeckActions)
package app.apexx.pointyclicky.components

import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelRoundRect
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PlayRules
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.models.HoldAction
import app.apexx.pointyclicky.play.TouchContact
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What the deck is for at the moment: the trackpad, or what a key put in its place. On a phone casting,
 *  Settings, Hint and Type open as the phone's own (over the whole screen, as without a TV: android/DECISIONS.md,
 *  31 Dec 2026), so the surface's own jobs are the trackpad, the actions and the fight keys. */
enum class DeckJob { Pad, Actions, Fight }

/** The fingers on the deck, as the trackpad tells them (TouchLayer's `contact`), kept apart from
 *  PlayView so a moving finger redraws the deck alone. Places are in the pad's own space (the
 *  trackpad covers the pad alone). Besides the fingers it keeps the buttons the GAME got (docs/DESIGN.md,
 *  "Each button felt and seen"): each click's ring (either button; a double click two), and whether a
 *  button is held (a glow under the finger). */
class DeckFeel {
    /** The pad's size, device pixels (CastDeck sets it; it bounds the fingers). */
    var area by mutableStateOf(Size.Zero)
    var fingers by mutableStateOf<List<Offset>>(emptyList()); private set
    /** The dimple left as the finger lifted, fading. */
    var lifted by mutableStateOf<Moment?>(null); private set
    /** The clicks' rings still spreading, one per click. */
    var ripples by mutableStateOf<List<Moment>>(emptyList()); private set
    /** A button held down: a glow under the finger, moving with it. */
    var held by mutableStateOf(false); private set
    /** Touches that ended on the pad (the first-use line goes after a few). */
    var touches by mutableIntStateOf(0); private set
    private var onPad = false

    data class Moment(val at: Offset, val ns: Long)

    /** Where the mouse's effects are drawn: one finger's place, or two fingers' midpoint. */
    val point: Offset? get() {
        val a = fingers.firstOrNull() ?: return null
        val b = fingers.getOrNull(1) ?: return a
        return Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
    }

    /** Something is showing or on its way out (the clock runs only then: nothing loops). */
    val moving: Boolean get() = lifted != null || ripples.isNotEmpty() || held

    fun take(contact: TouchContact) {
        when (contact) {
            is TouchContact.Fingers -> { fingers = contact.all.filter(::onSurface); if (point != null) { onPad = true; lifted = null } }
            TouchContact.Lifted -> {
                if (fingers.size == 1) lifted = Moment(fingers[0], System.nanoTime())
                if (onPad) touches += 1
                fingers = emptyList(); onPad = false
            }
            is TouchContact.Click -> {
                // One ring per click, either button; two fingers' right click one ring, at their midpoint.
                val inside = contact.places.filter(::onSurface).ifEmpty { return }
                ripples = ripples + Moment(Offset(inside.map { it.x }.average().toFloat(), inside.map { it.y }.average().toFloat()), System.nanoTime())
            }
            TouchContact.Down -> held = true
            TouchContact.Up -> held = false
        }
    }

    /** The faded dimple and the spread rings go (the drawing's clock, `now`): iOS's clearLifted and
     *  clearRipples, each a timer of its own there, here the surface's one clock. */
    // view-only: the lifted dimple's fade, on the surface's own clock (iOS's clearLifted)
    // view-only: the rings' spread, on the same clock (iOS's clearRipples)
    fun prune(now: Long) {
        lifted?.let { if (now - it.ns >= DeckSurface.FADE_NS) lifted = null }
        if (ripples.any { now - it.ns >= DeckSurface.RIPPLE_NS }) ripples = ripples.filter { now - it.ns < DeckSurface.RIPPLE_NS }
    }

    /** A finger still on the pad (one that slid off it keeps steering, but isn't drawn). */
    private fun onSurface(p: Offset) = p.x >= 0 && p.y >= 0 && p.x <= area.width && p.y <= area.height
}

/** The deck as the trackpad: a sunken surface with a field of single-pixel dots. Under the finger the
 *  dots grow (a pixel, a cross, a square, a rounded blob), never brighter, and shrink back on lift. In
 *  the same field and colour, their shapes and sizes alone saying which (docs/DESIGN.md, "Each button
 *  felt and seen"): a finger's dimple, following it; a click's ring spreading out in `deckRippleSteps`
 *  steps (a double click two); the same ring for a right click; and while a button is held a glow under
 *  the finger. Nothing loops or blinks; with Reduce Motion the rings are skipped (the haptic stays). The
 *  first time, a line says how it works, until a few touches. */
object DeckSurface {
    /** The first-use line has gone for good (iOS's @AppStorage "deckLearnt"). */
    const val LEARNT_KEY = "deckLearnt"
    /** After this many touches on the pad the first-use line fades. */
    const val LEARN_AFTER = 3
    /** The steps a lifted dimple fades in. */
    const val FADE_STEPS = 3
    private const val STEP_NS = (Wide.deckRippleStep * 1e9).toLong()
    const val FADE_NS = FADE_STEPS * STEP_NS
    const val RIPPLE_NS = Wide.deckRippleSteps * STEP_NS
    val STEP_MS = (Wide.deckRippleStep * 1000).toLong()

    /** The dot shapes, smallest to biggest, in pixels round the dot's own pixel: one pixel, a cross, a
     *  square, a rounded blob. Odd sizes, so every dot stays centred on its place. */
    val shapes: List<List<Pair<Int, Int>>> = listOf(
        listOf(0 to 0),
        listOf(0 to -1, -1 to 0, 0 to 0, 1 to 0, 0 to 1),
        (-1..1).flatMap { i -> (-1..1).map { i to it } },
        (-2..2).flatMap { i -> (-2..2).mapNotNull { if (kotlin.math.abs(i) + kotlin.math.abs(it) <= 3) i to it else null } },
    )
    const val WORDS_START = "Slide to move · Tap to click · "
}

@Composable
fun DeckSurface(feel: DeckFeel, busy: Boolean, game: String, modifier: Modifier = Modifier) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val still = reduceMotion()
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    val moving = feel.moving
    LaunchedEffect(moving, busy) {
        while (moving && !busy) { now = System.nanoTime(); feel.prune(now); delay(DeckSurface.STEP_MS) }
        now = System.nanoTime(); feel.prune(now)
    }
    var learnt by remember { mutableStateOf(Prefs.bool(DeckSurface.LEARNT_KEY)) }
    LaunchedEffect(feel.touches) { if (feel.touches >= DeckSurface.LEARN_AFTER && !learnt) { learnt = true; Prefs.set(DeckSurface.LEARNT_KEY, true) } }
    val corner = Wide.deckCorner.toInt()
    Box(
        modifier
            .clearAndSetSemantics {}
            .drawBehind {
                roundPanel(size, corner, px, theme.ink, sunken = true, edgeLight = theme.edgeLight, edgeDark = theme.edgeDark)
                if (busy) return@drawBehind
                // Each touch's swell at a distance d (in pixels): 0 (a plain dot) to 1 (the biggest).
                val r = Wide.deckDimple
                val band = Wide.deckRingBand.toDouble()
                fun under(strength: Double, radius: Float): (Float) -> Double = { d -> strength * exp(-(d * d).toDouble() / (2 * (radius * radius).toDouble() / 3.5)) }
                fun ring(strength: Double, radius: Float): (Float) -> Double = { d -> val off = (d - radius).toDouble(); strength * exp(-off * off / (2 * band * band)) }
                val field = ArrayList<Pair<Offset, (Float) -> Double>>()
                val p = feel.point
                if (feel.held && p != null) field += p to under(Wide.deckGlow, r * Wide.deckGlowWide)
                else if (feel.fingers.size == 1) field += feel.fingers[0] to under(1.0, r)
                feel.lifted?.let { l -> if (feel.fingers.isEmpty()) field += l.at to under(max(0.0, 1.0 - ((now - l.ns) / (Wide.deckRippleStep * 1e9)).toInt().coerceAtLeast(0) / DeckSurface.FADE_STEPS.toDouble()), r) }
                if (!still) for (rip in feel.ripples) {
                    val step = ((now - rip.ns) / (Wide.deckRippleStep * 1e9)).toInt().coerceAtLeast(0)
                    if (step >= Wide.deckRippleSteps) continue
                    val last = max(Wide.deckRippleSteps - 1, 1).toFloat()
                    field += rip.at to ring(0.75 * (1 - step.toDouble() / Wide.deckRippleSteps), r * (0.4f + step / last))
                }
                // The field on the surface's own pixel grid: a dot every few pixels, each as big as the
                // strongest swell on it says, all in the field's one colour, never brighter.
                val swells = field.map { (at, f) -> Offset(at.x / px, at.y / px) to f }
                val path = Path()
                val step = Wide.deckDots.toInt(); val w = (size.width / px).toInt(); val h = (size.height / px).toInt()
                val top = (DeckSurface.shapes.size - 1).toDouble()
                var y = step / 2
                while (y < h) {
                    var x = step / 2
                    while (x < w) {
                        var t = 0.0
                        for ((at, swell) in swells) t = max(t, swell(hypot(x - at.x, y - at.y)))
                        for ((dx, dy) in DeckSurface.shapes[min(top.toInt(), (t * (top + 0.4)).roundToInt())])
                            path.addRect(Rect(Offset((x + dx) * px, (y + dy) * px), Size(px, px)))
                        x += step
                    }
                    y += step
                }
                pixelFill(path, theme.muted.copy(alpha = 0.55f))
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (!learnt && !busy) {
            PixelText(DeckSurface.WORDS_START + HoldActionWords.holdShort(HoldAction.leftButton(game)), Modifier.pad(Space.screen),
                face = PixelFace.Small, color = theme.muted, maxLines = 1, softWrap = false, align = TextAlign.Center)
        }
    }
}

/** RoundPanel (iOS): a pixel-rounded panel, its bevel sunken (the surface) or raised (the housing). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.roundPanel(
    s: Size, radius: Int, px: Float, fill: androidx.compose.ui.graphics.Color, sunken: Boolean,
    edgeLight: androidx.compose.ui.graphics.Color, edgeDark: androidx.compose.ui.graphics.Color,
) {
    pixelFill(PixelRoundRect.path(s, radius, px), if (sunken) edgeLight else edgeDark)
    pixelFill(PixelRoundRect.path(Size(s.width - px * Space.line, s.height - px * Space.line), radius, px), if (sunken) edgeDark else edgeLight)
    val rim = px * Space.line   // the bevel's pixel, each side
    pixelFill(PixelRoundRect.path(Size(s.width - rim - rim, s.height - rim - rim), max(radius - 1, 1), px, Offset(rim, rim)), fill)
}

/** Casting to a TV (docs/tv/POC.md): the phone's screen is the deck alone. Its housing the whole screen a
 *  step from what bounds it: top and foot, the cutout's inset (a touch surface may run into it by that
 *  step; the keys inside, a step in again, stay clear of it); each side, the screen's rounded corner, the
 *  housing's curve running with it; never nearer a screen edge than a step. Inside, a step in, the four
 *  keys in its corners (`keys`: Menu, Actions; Settings, Hint), a step further in at top and foot
 *  (PlayRules.cornerIn), and between them the surface, the whole height: the trackpad (`trackpad`, given
 *  the surface's modifier and its height in device pixels) or, its job, the actions or the fight keys
 *  (`content`). `toolbarHeld`: the keys take no touch (a dialog up over the deck, not the pause menu). */
@Composable
fun CastDeck(game: String, keys: List<PlayButton>, job: DeckJob, toolbarHeld: Boolean, feel: DeckFeel,
             trackpad: @Composable (Modifier, Float) -> Unit, content: @Composable () -> Unit) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val density = LocalDensity.current
    val cut = WindowInsets.displayCutout
    val corner = screenCornerRadius()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val step = px * Wide.deckRhythm
        fun edge(a: Float, b: Float) = max(max(a, b) - step, step).let { (it).toInt().toFloat() }
        val across = corner?.let { max(it - px * Wide.deckHousingCorner, step).toInt().toFloat() }
            ?: edge(cut.getLeft(density, LayoutDirection.Ltr).toFloat(), cut.getRight(density, LayoutDirection.Ltr).toFloat())
        val down = edge(cut.getTop(density).toFloat(), cut.getBottom(density).toFloat())
        val housing = Rect(across, down, w - across, h - down)
        val inside = housing.deflate(step)
        val keySide = px * Wide.playKey
        val surface = Rect(inside.left + keySide + step, inside.top, inside.right - keySide - step, inside.bottom)
        feel.area = surface.size
        @Composable fun Modifier.at(r: Rect) = offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.devicePixels(r.width, r.height)

        Box(Modifier.at(housing).drawBehind {
            roundPanel(size, Wide.deckHousingCorner.toInt(), px, theme.panel, sunken = false, edgeLight = theme.edgeLight, edgeDark = theme.edgeDark)
        })
        // The keys in the strip's four corners (top left, top right, bottom left, bottom right).
        LocalHudHeldProvider(toolbarHeld) {
            Box(Modifier.at(inside).pad(edgesVertical, PlayRules.cornerIn)) {
                keys.getOrNull(0)?.let { PlayKey(it, Modifier.align(Alignment.TopStart), named = false, marked = false) }
                keys.getOrNull(1)?.let { PlayKey(it, Modifier.align(Alignment.TopEnd), named = false, marked = false) }
                keys.getOrNull(2)?.let { PlayKey(it, Modifier.align(Alignment.BottomStart), named = false, marked = false) }
                keys.getOrNull(3)?.let { PlayKey(it, Modifier.align(Alignment.BottomEnd), named = false, marked = false) }
            }
        }
        DeckSurface(feel, busy = job != DeckJob.Pad, game = game, modifier = Modifier.at(surface))
        trackpad(Modifier.at(surface), surface.height)
        if (job != DeckJob.Pad) {
            // Every page inside the surface's rim, clipped to it, so nothing is drawn on the surround.
            val rim = surface.deflate(px * Space.line)
            Box(Modifier.at(rim).clipToBounds().pad(Space.panel), contentAlignment = Alignment.Center) { content() }
        }
    }
}

private val edgesVertical = app.apexx.pointyclicky.design.Edges.Vertical

/** The keys take no touch while `held` (PlayKey reads LocalHudHeld). */
@Composable
private fun LocalHudHeldProvider(held: Boolean, content: @Composable () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(LocalHudHeld provides held, content = content)

/** The screen's corner as a circle's radius, device pixels, or null where it's square: from the display's
 *  real outline where there is one (API 34+: how far the glass curves in on the diagonal, as a circle's
 *  radius would), the radius it reports below that (only a distance here: nothing is drawn along it). */
@Composable
private fun screenCornerRadius(): Float? {
    val context = LocalContext.current; val view = LocalView.current
    return remember(context, view) {
        val display = context.display
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            display.shape?.path?.let { path ->
                val bounds = android.graphics.RectF().also { path.computeBounds(it, true) }
                // The outline's nearest point to the top-left corner: a circle of radius r passes (√2 − 1) r from it.
                val measure = android.graphics.PathMeasure(path, true)
                val at = FloatArray(2)
                var nearest = Float.MAX_VALUE
                var d = 0f
                while (d < measure.length) { measure.getPosTan(d, at, null); nearest = min(nearest, hypot(at[0] - bounds.left, at[1] - bounds.top)); d += 1f }
                if (nearest > 1f && nearest < Float.MAX_VALUE) return@remember nearest / (sqrt(2f) - 1f)
            }
        }
        (display.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT) ?: view.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT))
            ?.radius?.toFloat()?.takeIf { it > 0f }
    }
}

/** The deck as the tray's actions, with Type and Fight tucked in (the casting deck's four keys): equal
 *  tiles sharing the page's width, the row's gap apart (PlayRules G8), each a key with the icon over its
 *  name in the small face, the row centred top to bottom. Made for the space, never stretched to fill it. */
@Composable
fun DeckActions(actions: List<PlayButton>) {
    val theme = LocalTheme.current
    PixelHStack(Modifier.fillMaxWidth(), spacing = PlayRules.actionsGap) {
        for (a in actions) {
            PixelKey(Modifier.weight(1f).clearAndSetSemantics { contentDescription = a.spoken ?: a.label },
                fill = theme.raised, shadow = theme.edgeDark, fullWidth = true, onClick = { Sfx.play(Sfx.Tap); a.action() }) {
                PixelVStack(Modifier.fillMaxWidth().pad(edgesVertical, Wide.deckRhythm), spacing = Space.row, alignment = Alignment.CenterHorizontally) {
                    PixelIcon(a.icon, color = theme.cream)
                    PixelText(a.label, face = PixelFace.Small, color = theme.cream, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
