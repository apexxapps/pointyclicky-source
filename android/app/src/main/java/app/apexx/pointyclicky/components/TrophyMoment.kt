// Twin: TrophyMoment.swift
package app.apexx.pointyclicky.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.Palette
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/** A new trophy, its own moment (18 Dec 2026; docs/wireframes/the-end/carousel1.html, "Play the
 *  moment"): when a finish crosses a milestone (Trophy.won), after the frame's reveal (TheEndCard). On the
 *  dark, the trophy held until now (before the first, the wood one's grey shape) shakes, flashes white and
 *  comes back as the new metal with rays turning behind it, then its name and its line, then the way on.
 *  With motion off the old trophy simply fades into the new, the words with it. System Back is the way on
 *  once it's there, as the reveal's. */
@Composable
fun TrophyMoment(tier: Trophy.Tier, done: () -> Unit) {
    val theme = LocalTheme.current; val px = LocalPx.current
    val still = reduceMotion()
    var step by remember { mutableStateOf(TrophyMoment.Step.Waiting) }
    // The shake's place (-1…1), the flash (0…1), the new trophy's size, and the fades of what comes in.
    val sway = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    val size = remember { Animatable(1f) }
    val won = remember { Animatable(0f) }
    val named = remember { Animatable(0f) }
    val lined = remember { Animatable(0f) }
    val ready = remember { Animatable(0f) }
    // The trophy before this one: the last metal, or before the first the wood one's grey shape.
    val i = Trophy.tiers.indexOf(tier).coerceAtLeast(0)
    val before = if (i > 0) Trophy.tiers[i - 1] else tier
    val beforeGrey = i == 0
    // Said once the trophy is won (iOS's announcement): a polite live region, whose words appearing
    // TalkBack reads (View.announceForAccessibility is deprecated from Android 16).
    var said by remember { mutableStateOf<String?>(null) }
    fun announce() { said = EndWords.newTrophy(tier) }
    LaunchedEffect(Unit) {
        // In development builds `-trophy-still <step>` holds it at that step (1 shaking … 6 ready), for
        // screenshots of the moment mid-way.
        val hold = DevArgs.value("-trophy-still")?.toIntOrNull()?.let { n -> TrophyMoment.Step.entries.getOrNull(n) }
        fun reached(s: TrophyMoment.Step): Boolean { step = s; return hold == s }
        if (still) {
            delay(400)
            step = TrophyMoment.Step.Lined
            launch { won.animateTo(1f, tween(600, easing = EaseInOut)) }        // view-only: the moment's own clock
            launch { named.animateTo(1f, tween(600, easing = EaseInOut)) }      // view-only: the moment's own clock
            launch { lined.animateTo(1f, tween(600, easing = EaseInOut)) }      // view-only: the moment's own clock
            announce()
            delay(600)
            step = TrophyMoment.Step.Ready
            ready.animateTo(1f, tween(300, easing = EaseOut))
            return@LaunchedEffect
        }
        delay(400)
        if (reached(TrophyMoment.Step.Shaking)) { sway.snapTo(1f); return@LaunchedEffect }
        // Two shakes, each there and back twice, slowing.
        for (reach in listOf(1f, -1f, 0.7f, -0.7f, 1f, -1f, 0.7f, -0.7f, 0f)) sway.animateTo(reach, tween(120, easing = EaseInOut))
        if (reached(TrophyMoment.Step.Flashing)) { flash.snapTo(0.6f); return@LaunchedEffect }
        flash.animateTo(1f, tween(350, easing = EaseIn))
        // The new metal, from white, a little too big and settling.
        size.snapTo(0.6f)
        step = TrophyMoment.Step.Won
        launch { won.animateTo(1f, tween(150, easing = EaseOut)) }      // view-only: the moment's own clock
        Sfx.play(Sfx.Chime)
        launch { size.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }     // view-only: the moment's own clock
        launch { flash.animateTo(0f, tween(700, easing = EaseOut)) }    // view-only: the moment's own clock
        if (hold == TrophyMoment.Step.Won) return@LaunchedEffect
        delay(650)
        step = TrophyMoment.Step.Named
        launch { named.animateTo(1f, tween(500, easing = EaseOut)) }    // view-only: the moment's own clock
        if (hold == TrophyMoment.Step.Named) return@LaunchedEffect
        delay(500)
        step = TrophyMoment.Step.Lined
        launch { lined.animateTo(1f, tween(500, easing = EaseOut)) }    // view-only: the moment's own clock
        announce()
        if (hold == TrophyMoment.Step.Lined) return@LaunchedEffect
        delay(600)
        step = TrophyMoment.Step.Ready
        ready.animateTo(1f, tween(300, easing = EaseOut))
    }
    val on = step >= TrophyMoment.Step.Ready
    BackHandler { if (on) done() }
    Box(Modifier.fillMaxSize().background(Palette.edgeDark).clickable(remember { MutableInteractionSource() }, null) {}
        .semantics { isTraversalGroup = true }, contentAlignment = Alignment.Center) {
        said?.let { words -> Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = words }) }
        PixelVStack(Modifier.safeDrawingPadding().pad(Space.dialogMargin), spacing = Space.screen) {
            Box(contentAlignment = Alignment.Center) {
                // Behind the trophy and past it, taking no room (iOS's `.background`).
                if (step >= TrophyMoment.Step.Won && !still) {
                    Box(Modifier.matchParentSize().wrapContentSize(unbounded = true)) {
                        PixelRays(Modifier.pixels(TrophyMoment.RAYS, TrophyMoment.RAYS).alpha(won.value))
                    }
                }
                val whiten = if (flash.value > 0f) Modifier.brightened(flash.value) else Modifier
                if (step < TrophyMoment.Step.Won || won.value < 1f) {
                    TrophyCup(before, Modifier.alpha(1f - won.value).graphicsLayer {
                        translationX = px * TrophyMoment.SHAKE * sway.value
                        rotationZ = TrophyMoment.TILT * sway.value
                    }.then(whiten), grey = beforeGrey, scale = TrophyMoment.SCALE)
                }
                if (step >= TrophyMoment.Step.Won) {
                    TrophyCup(tier, Modifier.alpha(won.value).graphicsLayer { scaleX = size.value; scaleY = size.value }.then(whiten),
                        scale = TrophyMoment.SCALE)
                }
            }
            PixelVStack(spacing = Space.tight) {
                PixelText(EndWords.trophyName(tier), Modifier.alpha(named.value), face = PixelFace.Display, color = theme.gold)
                PixelText(EndWords.won(tier), Modifier.alpha(lined.value), color = theme.cream, align = TextAlign.Center)
            }
            PixelButton(EndWords.SEE_COLLECTION, Modifier.alpha(ready.value).then(if (on) Modifier else Modifier.clearAndSetSemantics {}),
                trailing = "chevron-right", style = PixelButtonStyle.Primary, caps = true, enabled = on, action = done)
        }
    }
}

object TrophyMoment {
    /** The trophy's size here, in UI pixels to an image pixel. */
    const val SCALE = 2f
    /** The shake's reach, in UI pixels, and its tilt in degrees. */
    const val SHAKE = 6f
    const val TILT = 3f
    /** The rays' square behind it, in UI pixels. */
    const val RAYS = 260f

    enum class Step { Waiting, Shaking, Flashing, Won, Named, Lined, Ready }
}

/** SwiftUI's `.brightness(b)` (b 0…1, toward white) as a colour matrix on the layer. */
private fun Modifier.brightened(b: Float): Modifier {
    val shift = b * 255f
    val m = android.graphics.ColorMatrix(floatArrayOf(
        1f, 0f, 0f, 0f, shift,
        0f, 1f, 0f, 0f, shift,
        0f, 0f, 1f, 0f, shift,
        0f, 0f, 0f, 1f, 0f))
    val effect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(m)).asComposeRenderEffect()
    return graphicsLayer { renderEffect = effect }
}

/** The rays behind a new trophy: gold wedges from the middle, faint, turning slowly, drawn at the UI pixel
 *  (no smoothing: stepped edges, as everything on the screen), as far as the edge of the square they're
 *  given, and redrawn a few times a second as they turn. */
@Composable
fun PixelRays(modifier: Modifier = Modifier) {
    val px = LocalPx.current
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    var box by remember { mutableStateOf(0 to 0) }
    LaunchedEffect(box) {
        val (w, h) = box
        if (w <= 0 || h <= 0) return@LaunchedEffect
        val start = System.nanoTime()
        while (true) {      // view-only: the rays' own clock, gone with them
            val angle = (System.nanoTime() - start) / 1e9 * PixelRays.TURN * PI / 180
            picture = withContext(Dispatchers.Default) { PixelRays.picture(w, h, angle).asImageBitmap() }
            delay((1000 / PixelRays.FPS).toLong())
        }
    }
    Box(modifier.clearAndSetSemantics {}.onSizeChanged { box = maxOf(1, (it.width / px).toInt()) to maxOf(1, (it.height / px).toInt()) }) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None) }
    }
}

object PixelRays {
    /** How many rays, how much of each ray's arc is lit, how fast they turn (degrees a second), how
     *  often they're redrawn, how faint they are. */
    const val RAYS = 18
    const val LIT = 0.4
    const val TURN = 15.0
    const val FPS = 12.0
    const val GLOW = 0.16f

    /** The rays at one UI pixel to a picture pixel, without smoothing: a pixel is lit when it lies in a
     *  ray's wedge (from the middle to the chord at the square's half-width, as iOS's filled triangles). */
    fun picture(width: Int, height: Int, angle: Double): Bitmap {
        val colour = Palette.amber.copy(alpha = GLOW).toArgb()
        val pixels = IntArray(width * height)
        val mx = width / 2.0; val my = height / 2.0
        val reach = min(width, height) / 2.0
        val arc = 2 * PI / RAYS
        val half = arc * LIT / 2
        // The chord's distance from the middle along the wedge's bisector.
        val chord = reach * cos(half)
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x + 0.5 - mx; val dy = y + 0.5 - my
            var t = (atan2(dy, dx) - angle) % (2 * PI); if (t < 0) t += 2 * PI
            val k = floor(t / arc)
            val into = t - k * arc
            if (into > arc * LIT) continue
            val bisector = angle + k * arc + half
            if (dx * cos(bisector) + dy * sin(bisector) <= chord) pixels[y * width + x] = colour
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
