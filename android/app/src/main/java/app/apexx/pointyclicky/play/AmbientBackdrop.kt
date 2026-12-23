// Twin: AmbientBackdrop.swift
package app.apexx.pointyclicky.play

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.apexx.pointyclicky.components.reduceMotion
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.models.BackdropSetting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** The scene, spilled out past its edges: the game's own frame scaled to fill the screen and
 *  blurred heavily. Nothing else; the blur is the look. Done on the bitmap in Kotlin (Twin's
 *  mapping: a Core Image filter on a small picture). Behind the game (Setup and the in-game
 *  Settings) lays a black shroud over it in steps, from Black to the full glow (two players asked
 *  for black; 6 Dec 2026): the full glow stays the default. The glow always runs underneath
 *  and the setting moves only the shroud (13 Dec 2026), so a step, Black included, shows as
 *  you tap: nothing is dropped at Black or rebuilt on the way back. */
@Composable
fun AmbientBackdrop(image: Bitmap?, modifier: Modifier = Modifier) {
    val theme = LocalTheme.current
    val still = reduceMotion()
    // How much of the glow shows (BackdropSetting): 0 is just black, `STEPS` the full glow.
    val glow = BackdropSetting.glow
    val shroud by animateFloatAsState((1 - glow.toDouble() / BackdropSetting.STEPS).toFloat(), tween(250), label = "shroud")
    BoxWithConstraints(modifier.fillMaxSize().background(theme.ink).clearAndSetSemantics {}) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        var shown by remember { mutableStateOf<Bitmap?>(null) }
        // no twin: iOS's detached render job and its cancel; this withContext is cancelled with the effect, and a phone makes one shape (iOS makes both only where play turns).
        LaunchedEffect(image, w, h) {
            shown = if (image == null || h <= 0) null else withContext(Dispatchers.Default) { Backdrop.render(image, w, h) }
        }
        Crossfade(shown, animationSpec = tween(if (still) 0 else 5000), label = "backdrop") { b ->
            // Stretched back to full screen, nearest neighbour: sharp cells.
            if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.None)
            else Box(Modifier.fillMaxSize())
        }
        // The shroud, the setting's only effect: the middle steps dim the glow, and at Black it is
        // solid, plain black over all of it.
        Box(Modifier.fillMaxSize().background(theme.shroud(shroud.toDouble())))
    }
}

/** The backdrop's picture, as iOS draws it: the frame scaled to FILL a canvas 200 high with the
 *  screen's shape, blurred heavily (40 points on screen), then every pixel snapped to the room's
 *  palette (the colours on screen, at most 256). */
object Backdrop {
    fun render(frame: Bitmap, screenW: Int, screenH: Int): Bitmap? {
        val h = 200; val w = (h.toFloat() * screenW / screenH).roundToInt().coerceAtLeast(1)
        // Fill: crop the frame to the canvas's shape, then scale it (smoothly, as iOS's .high).
        val fw = frame.width; val fh = frame.height
        val fill = max(w.toFloat() / fw, h.toFloat() / fh)
        val cw = (w / fill).roundToInt().coerceIn(1, fw); val ch = (h / fill).roundToInt().coerceIn(1, fh)
        val crop = Bitmap.createBitmap(frame, (fw - cw) / 2, (fh - ch) / 2, cw, ch)
        val small = Bitmap.createScaledBitmap(crop, w, h, true)
        val pix = IntArray(w * h)
        small.getPixels(pix, 0, w, 0, 0, w, h)
        // 40 points on screen, in canvas pixels: the landscape screen is 402 points tall on the
        // iPhone, and the canvas is 200 of it, whatever the phone (the same share on both).
        blur(pix, w, h, 40.0 * h / IPHONE_SHORT_POINTS)
        val palette = palette(frame)
        if (palette.isNotEmpty()) quantise(pix, palette)
        return Bitmap.createBitmap(pix, w, h, Bitmap.Config.ARGB_8888)
    }

    /** The iPhone 17's short side in points: the blur is the same share of the screen on both. */
    private const val IPHONE_SHORT_POINTS = 402.0

    /** A Gaussian of `sigma` as three box blurs (clamped at the edges, as iOS's clampedToExtent). */
    fun blur(pix: IntArray, w: Int, h: Int, sigma: Double) {
        val boxes = boxesFor(sigma, 3)
        val tmp = IntArray(pix.size)
        for (r in boxes) { boxH(pix, tmp, w, h, (r - 1) / 2); boxV(tmp, pix, w, h, (r - 1) / 2) }
    }

    private fun boxesFor(sigma: Double, n: Int): List<Int> {
        val ideal = Math.sqrt(12 * sigma * sigma / n + 1)
        var wl = Math.floor(ideal).toInt(); if (wl % 2 == 0) wl--
        val wu = wl + 2
        val m = ((12 * sigma * sigma - n * wl * wl - 4 * n * wl - 3 * n) / (-4 * wl - 4)).roundToInt()
        return (0 until n).map { if (it < m) wl else wu }
    }

    private fun boxH(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        for (y in 0 until h) {
            var rs = 0; var gs = 0; var bs = 0
            for (k in -r..r) { val c = src[y * w + k.coerceIn(0, w - 1)]; rs += c shr 16 and 255; gs += c shr 8 and 255; bs += c and 255 }
            for (x in 0 until w) {
                dst[y * w + x] = (0xFF shl 24) or ((rs / n) shl 16) or ((gs / n) shl 8) or (bs / n)
                val a = src[y * w + (x - r).coerceIn(0, w - 1)]; val b = src[y * w + (x + r + 1).coerceIn(0, w - 1)]
                rs += (b shr 16 and 255) - (a shr 16 and 255); gs += (b shr 8 and 255) - (a shr 8 and 255); bs += (b and 255) - (a and 255)
            }
        }
    }

    private fun boxV(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1
        for (x in 0 until w) {
            var rs = 0; var gs = 0; var bs = 0
            for (k in -r..r) { val c = src[k.coerceIn(0, h - 1) * w + x]; rs += c shr 16 and 255; gs += c shr 8 and 255; bs += c and 255 }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or ((rs / n) shl 16) or ((gs / n) shl 8) or (bs / n)
                val a = src[(y - r).coerceIn(0, h - 1) * w + x]; val b = src[(y + r + 1).coerceIn(0, h - 1) * w + x]
                rs += (b shr 16 and 255) - (a shr 16 and 255); gs += (b shr 8 and 255) - (a shr 8 and 255); bs += (b and 255) - (a and 255)
            }
        }
    }

    /** Every distinct colour in the frame, most used first, at most 256: a SCUMM room never has
     *  more, so this is the artist's palette for the room. */
    fun palette(frame: Bitmap): IntArray {
        val pix = IntArray(frame.width * frame.height)
        frame.getPixels(pix, 0, frame.width, 0, 0, frame.width, frame.height)
        val counts = HashMap<Int, Int>()
        for (c in pix) { val k = c and 0xFFFFFF; counts[k] = (counts[k] ?: 0) + 1 }
        return counts.entries.sortedByDescending { it.value }.take(256).map { it.key }.toIntArray()
    }

    fun quantise(pix: IntArray, palette: IntArray) {
        val cache = HashMap<Int, Int>()
        for (i in pix.indices) {
            val c = pix[i] and 0xFFFFFF
            pix[i] = (0xFF shl 24) or cache.getOrPut(c) {
                val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
                var best = palette[0]; var bd = Double.MAX_VALUE
                for (q in palette) {
                    val dr = (q shr 16 and 255) - r; val dg = (q shr 8 and 255) - g; val db = (q and 255) - b
                    val d = dr * dr * 0.3 + dg * dg * 0.59 + db * db * 0.11
                    if (d < bd) { bd = d; best = q }
                }
                best
            }
        }
    }
}
