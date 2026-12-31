// Twin: ReceiverApp.swift (GameView)
package app.apexx.pointyclicky.tv.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import app.apexx.pointyclicky.tv.cast.CastReceiver
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The picture: drawn straight from the receiver, scaled to fit the screen with the game's shape kept
 *  (the app's VGA zoom: not whole-number steps, black only where the shapes differ), nearest-neighbour,
 *  never smoothed. The game's own cursor over it at the same scale. The main thread only. */
class GameView(context: Context) : View(context) {
    private var picture: Bitmap? = null
    private var gameW = 0
    private var gameH = 0
    private var cursorImage: Bitmap? = null
    private var cursor: CastReceiver.Cursor? = null
    private var cursorShown = true
    private var atX = 0
    private var atY = 0
    private val sharp = Paint().apply { isFilterBitmap = false; isAntiAlias = false; isDither = false }
    private val frame = RectF()
    private val whole = Rect()

    /** The phone's scanlines (CastProtocol.Kind.LOOK), over the picture and its cursor as the phone draws
     *  them: a line on every GAME row and the vignette (Design/ScanlineLook.swift's look). */
    private var scanlines = true
    private val lineShade = Paint().apply { color = SCANLINE_SHADE }
    private val vignette = Paint()

    /** A reel's cut: the last picture laid over the next shot and faded away in four steps. */
    private var fading: Bitmap? = null
    private var fadeStart = 0L
    private val fadePaint = Paint().apply { isFilterBitmap = false }

    init { setBackgroundColor(android.graphics.Color.BLACK) }

    /** Attract mode's clips: the picture covers the whole screen, its shape kept, the overflow cut off
     *  (centred; `lift` moves the cut, -1 all from the top … 1 all from the foot). A cast game never
     *  fills: its verbs and inventory would be cut. */
    var fills = false
        set(v) { field = v; clipToOutline = v; invalidate() }
    var lift = 0f
        set(v) { field = v; invalidate() }

    fun look(scanlines: Boolean) { this.scanlines = scanlines; invalidate() }

    /** Device pixels per game pixel: the game's picture as big as the screen allows (or covering it). */
    private val zoom: Float
        get() {
            if (gameW == 0) return 1f
            val across = width.toFloat() / gameW; val down = height.toFloat() / gameH
            return if (fills) max(across, down) else min(across, down)
        }

    fun show(p: CastReceiver.Picture) {
        var b = picture
        if (b == null || b.width != p.width || b.height != p.height) {
            b = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
            picture = b
            gameW = p.width; gameH = p.height
        }
        b.copyPixelsFromBuffer(ByteBuffer.wrap(p.rgba))
        invalidate()
    }

    /** A reel's cut (CastProtocol.Kind.CUT): the picture as it is now laid over the next shot and faded
     *  away in four steps over 0.4 s (pixel art fades in steps, not smoothly). */
    fun crossfade() {
        val now = picture ?: return
        fading = now.copy(Bitmap.Config.ARGB_8888, false)
        fadeStart = SystemClock.uptimeMillis()
        invalidate()
    }

    fun pointer(x: Int, y: Int) { atX = x; atY = y; invalidate() }

    fun cursor(c: CastReceiver.Cursor) {
        cursor = c
        val b = Bitmap.createBitmap(c.width, c.height, Bitmap.Config.ARGB_8888)
        b.copyPixelsFromBuffer(ByteBuffer.wrap(c.rgba))
        cursorImage = b
        invalidate()
    }

    fun cursorShown(shown: Boolean) { cursorShown = shown; invalidate() }

    /** Centred (or the cut moved by `lift`), its edges on whole device pixels. */
    private fun layoutPicture() {
        val z = zoom; val w = gameW * z; val h = gameH * z
        val x = ((width - w) / 2).roundToInt().toFloat()
        val y = ((height - h) / 2 * (1 + lift)).roundToInt().toFloat()
        frame.set(x, y, x + w.roundToInt(), y + h.roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val b = picture ?: return
        layoutPicture()
        if (fills) canvas.clipRect(0, 0, width, height)
        whole.set(0, 0, b.width, b.height)
        canvas.drawBitmap(b, whole, frame, sharp)
        fading?.let { old ->
            // Four steps of 0.1 s: 1, 0.75, 0.5, 0.25, then gone.
            val step = ((SystemClock.uptimeMillis() - fadeStart) / FADE_STEP_MS).toInt()
            if (step >= FADE_STEPS) { fading = null } else {
                fadePaint.alpha = (255 * (1 - step.toFloat() / FADE_STEPS)).roundToInt()
                canvas.drawBitmap(old, Rect(0, 0, old.width, old.height), frame, fadePaint)
                postInvalidateDelayed(FADE_STEP_MS - (SystemClock.uptimeMillis() - fadeStart) % FADE_STEP_MS)
            }
        }
        val c = cursor; val ci = cursorImage
        if (c != null && ci != null && cursorShown && gameW > 0) {
            val z = zoom
            val left = frame.left + (atX - c.hotX * c.scaleX).toFloat() * z
            val top = frame.top + (atY - c.hotY * c.scaleY).toFloat() * z
            canvas.drawBitmap(ci, Rect(0, 0, ci.width, ci.height),
                RectF(left, top, left + (ci.width * c.scaleX * z).toFloat(), top + (ci.height * c.scaleY * z).toFloat()), sharp)
        }
        if (scanlines && gameH > 0) drawLook(canvas)
    }

    /** A line every game row, one point tall (the phone's are a point), on whole device pixels; and the
     *  vignette, the phone's radius at the phone's size in proportion to this picture's. */
    private fun drawLook(canvas: Canvas) {
        val pitch = frame.height() / gameH
        val line = max(1f, (width / TVStyle.POINTS_ACROSS).roundToInt().toFloat())
        var y = 0f
        while (y < frame.height()) {
            val top = frame.top + y.roundToInt()
            canvas.drawRect(frame.left, top, frame.right, top + line, lineShade)
            y += pitch
        }
        val r = VIGNETTE_RADIUS * frame.height() / VIGNETTE_SCREEN
        vignette.shader = RadialGradient(frame.centerX(), frame.centerY(), r, android.graphics.Color.TRANSPARENT, VIGNETTE, Shader.TileMode.CLAMP)
        canvas.drawRect(frame, vignette)
    }

    companion object {
        /** The phone's scanline look (Design/ScanlineLook.swift; the phone's twin, CRTOverlay.kt): one
         *  line's shade 18% black; the vignette 28% black at 420 points out on a phone 402 tall. */
        private const val SCANLINE_SHADE = 0x2E000000
        private const val VIGNETTE = 0x47000000
        private const val VIGNETTE_RADIUS = 420f
        private const val VIGNETTE_SCREEN = 402f
        private const val FADE_STEPS = 4
        private const val FADE_STEP_MS = 100L
    }
}
