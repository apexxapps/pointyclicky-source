// Twin: Attract.swift
package app.apexx.pointyclicky.tv.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import app.apexx.pointyclicky.cast.CastClip
import app.apexx.pointyclicky.cast.CastPairings
import app.apexx.pointyclicky.tv.cast.CastReceiver
import app.apexx.pointyclicky.tv.cast.ClipPlayer
import app.apexx.pointyclicky.tv.design.CodeBoxes
import app.apexx.pointyclicky.tv.design.Face
import app.apexx.pointyclicky.tv.design.FooterFade
import app.apexx.pointyclicky.tv.design.GameView
import app.apexx.pointyclicky.tv.design.Glyphs
import app.apexx.pointyclicky.tv.design.PixelGlyph
import app.apexx.pointyclicky.tv.design.PixelLine
import app.apexx.pointyclicky.tv.design.Pixels
import app.apexx.pointyclicky.tv.design.TVColumn
import app.apexx.pointyclicky.tv.design.TVRow
import app.apexx.pointyclicky.tv.design.TVStyle
import app.apexx.pointyclicky.tv.design.at
import app.apexx.pointyclicky.tv.design.capTop
import app.apexx.pointyclicky.tv.design.grid
import app.apexx.pointyclicky.tv.design.gridHeight
import app.apexx.pointyclicky.tv.design.gridPadding
import app.apexx.pointyclicky.tv.design.gridWidth
import app.apexx.pointyclicky.tv.design.amberFill
import app.apexx.pointyclicky.tv.design.inkFill
import app.apexx.pointyclicky.tv.design.pulsing
import app.apexx.pointyclicky.tv.design.spoken
import app.apexx.pointyclicky.tv.design.tvPanel
import app.apexx.pointyclicky.tv.design.tvTag
import kotlin.math.ceil
import kotlin.math.floor

/* PointyClicky TV's attract mode (docs/tv/POC.md, round 5; docs/tv/wireframes, signed off by Simon
 * 29 Dec 2026): what the TV shows while no phone is casting.
 *
 * One footer, never moving, on every screen of the loop: the logo and the tagline left, PRESS TO START
 * in the middle (the only thing in it that moves, a slow pulse), the code right, big enough to read
 * from three metres. Above it the loop: A, a clip of one of the three free classics in motion (its own
 * pixels and music, low; a small tag), then B, our covers sliding past in two rows, opposite ways, with
 * the three lines; then the next clip. Left or right on the remote moves on; the centre button opens C,
 * the three steps (Back, or 20 seconds untouched, returns). Pairing and casting work on any of them, no
 * remote needed; a cast cuts straight to the game (ReceiverScreen).
 *
 * The grid (round 9): the words, code boxes and footer on one UI pixel (TVStyle.U), every gap and border
 * whole multiples of it. The pictures keep their own scale, drawn sharp: a clip covers the screen
 * (GameView's `fills`: 320x200 at x6, ten game rows cut top and foot); the covers at 3 points (two rows);
 * the footer's wordmark at 3. */

/** The loop's place, and C. */
sealed class AttractScreen {
    data class Clip(val i: Int) : AttractScreen()
    data class Shelf(val i: Int) : AttractScreen()
    object Steps : AttractScreen() { override fun toString() = "steps" }
}

/** The loop: which screen, the clips' player, the chime. The main thread. */
class AttractModel(private val context: Context) {
    var screen: AttractScreen by mutableStateOf(AttractScreen.Clip(0))
        private set
    var shelfStart by mutableLongStateOf(System.nanoTime())
        private set
    /** The TV log (ReceiverModel's), for what the loop does. */
    var log: ((String) -> Unit)? = null
    var view: GameView? = null
    private val receiver = CastReceiver("attract", CastPairings(object : CastPairings.Store {
        override fun read(): String? = null
        override fun write(text: String) = false
    }))
    private val player = ClipPlayer(receiver)
    private val loaded = HashMap<Int, CastClip>()
    private val main = Handler(Looper.getMainLooper())
    private var timer: Runnable? = null
    private var running = false
    private var devDone = false
    private val chime: SoundPool = SoundPool.Builder().setMaxStreams(1)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val chimeSound: Int = runCatching { context.assets.openFd("Attract/sfx-chime.wav").use { chime.load(it, 1) } }.getOrDefault(0)

    init {
        receiver.syncPicture = false
        receiver.volume = MUSIC_VOLUME
        receiver.onPicture = { p -> main.post { view?.show(p) } }
        receiver.onCut = { main.post { view?.crossfade() } }
        // No cursor in a clip: nobody is playing it (the recording's sits wherever it was left).
    }

    /** The loop from where it was (a cast ended): the next clip. */
    fun run() {
        if (running) return
        running = true
        // Dev, the first time only: `-attract clip1|shelf|steps` opens there (screenshots).
        val first = !devDone
        devDone = true
        val v = DevArgs.value("-attract")
        if (first && v != null) {
            when {
                v == "shelf" -> { show(AttractScreen.Shelf(0)); return }
                v == "steps" -> { show(AttractScreen.Steps); return }
                v.startsWith("clip") -> v.drop(4).toIntOrNull()?.let { show(AttractScreen.Clip(it % CLIPS.size)); return }
            }
        }
        show(AttractScreen.Clip(nextClip))
        // Dev: `-attract-steps swipe,press,back,…` presses the remote's buttons, one every 3 s, as the
        // key bindings in ReceiverActivity call them (no remote in a test).
        val steps = DevArgs.value("-attract-steps")
        if (first && steps != null) {
            for ((n, step) in steps.split(',').withIndex()) {
                main.postDelayed({
                    when (step) { "swipe" -> remote(Button.RIGHT); "press" -> remote(Button.SELECT); "back" -> remote(Button.MENU) }
                }, 3000L * (n + 1))
            }
        }
    }

    /** A cast took the screen: the loop stops where it is. */
    fun halt(why: String = "for a cast") {
        log?.invoke("attract: halted $why")
        running = false
        timer?.let(main::removeCallbacks)
        player.stop()
    }

    fun playChime() { if (chimeSound != 0) chime.play(chimeSound, CHIME_VOLUME, CHIME_VOLUME, 1, 0, 1f) }

    /** The remote, every button through here (ReceiverActivity's keys; `-attract-steps` the same): left
     *  or right moves on; the centre button or Play/Pause opens C, or on C goes back to the loop; Back on
     *  C goes back, and says false on the loop, where Android takes it (Home). */
    enum class Button(val word: String) { SELECT("select"), PLAY_PAUSE("playPause"), MENU("menu"), LEFT("left"), RIGHT("right") }

    fun remote(b: Button): Boolean {
        log?.invoke("attract: remote ${b.word} on ${describe(screen)}")
        return when (b) {
            Button.LEFT, Button.RIGHT -> { if (screen != AttractScreen.Steps) advance(); true }
            Button.SELECT, Button.PLAY_PAUSE -> { if (screen != AttractScreen.Steps) show(AttractScreen.Steps) else show(AttractScreen.Clip(nextClip)); true }
            Button.MENU -> if (screen != AttractScreen.Steps) false else { show(AttractScreen.Clip(nextClip)); true }
        }
    }

    private var lastClip = -1
    private val nextClip: Int get() = (lastClip + 1) % CLIPS.size

    private fun advance() {
        when (val s = screen) {
            is AttractScreen.Clip -> show(AttractScreen.Shelf(s.i))
            else -> show(AttractScreen.Clip(nextClip))
        }
    }

    private fun after(seconds: Double, then: () -> Unit) {
        timer?.let(main::removeCallbacks)
        val r = Runnable(then)
        timer = r
        main.postDelayed(r, (seconds * 1000).toLong())
    }

    private fun show(s: AttractScreen) {
        timer?.let(main::removeCallbacks)
        player.stop()
        screen = s
        log?.invoke("attract: ${describe(s)}")
        when (s) {
            is AttractScreen.Clip -> {
                lastClip = s.i
                val clip = clip(s.i) ?: run { advance(); return }
                player.play(clip) { if (screen == AttractScreen.Clip(s.i)) advance() }
            }
            is AttractScreen.Shelf -> { shelfStart = System.nanoTime(); after(shelfSeconds) { advance() } }
            AttractScreen.Steps -> after(STEPS_SECONDS) { show(AttractScreen.Clip(nextClip)) }
        }
    }

    private fun clip(i: Int): CastClip? = loaded[i] ?: runCatching {
        context.assets.open("Clips/${CLIPS[i].first}.pcclip").use { CastClip.parse(it.readBytes()) }
    }.getOrNull()?.also { loaded[i] = it }

    /** As iOS writes the screen in its log (`clip(1)`, `shelf(0)`, `steps`). */
    private fun describe(s: AttractScreen) = when (s) { is AttractScreen.Clip -> "clip(${s.i})"; is AttractScreen.Shelf -> "shelf(${s.i})"; else -> "steps" }

    companion object {
        val CLIPS = listOf("clip-sky" to "Beneath a Steel Sky", "clip-lure" to "Lure of the Temptress", "clip-queen" to "Flight of the Amazon Queen")
        /** How long C waits untouched, and the shelves show (dev: `-shelf-seconds <n>`, to watch a whole cycle). */
        const val STEPS_SECONDS = 20.0
        val shelfSeconds: Double get() = DevArgs.value("-shelf-seconds")?.toDoubleOrNull() ?: 14.0
        /** How loud the loop is, for a living room at the level a streaming app's own sound sits (         *  30 Dec 2026). The clips' music is made to one loudness (RMS ~985, docs/tv/REEL.md), played at
         *  MUSIC_VOLUME; the chime at CHIME_VOLUME, a touch above the music, heard as the cast arriving. */
        const val MUSIC_VOLUME = 0.2f
        const val CHIME_VOLUME = 0.08f
    }
}

/** A clip's picture: the game's pixels covering the whole screen (no black bars), cut centred, sharp. */
@Composable
private fun ClipLayer(attract: AttractModel) {
    AndroidView(factory = { c -> GameView(c).apply { fills = true; cursorShown(false); attract.view = this } }, modifier = Modifier.fillMaxSize())
}

/** The attract mode's footer: the same on every screen of the loop, never moving but for the pulse.
 *  Three blocks on one top line (the wordmark's top, PRESS's capitals, "Connect from"'s capitals) and
 *  one foot (the tagline's baseline, TO START's, the code boxes' foot), on the grid. Under it a fade,
 *  from clear above its top line to the dark at its foot, so a clip runs on into it. */
@Composable
private fun AttractFooter(code: String) {
    val h = FOOTER_HEIGHT; val right = TVStyle.SCREEN_W - TVStyle.SIDE
    val tagline = h - TVStyle.READING_CAPS                                   // its baseline on the foot
    val startLeft = TVStyle.SIDE + 220 * LOGO_SCALE / TVStyle.U; val startRight = right - CodeBoxes.WIDTH
    val mid = startRight - startLeft; val glyph = 26f
    Box(Modifier.grid(TVStyle.SCREEN_W, h)) {
        // The fade under it, to the screen's edges, from well above its top line.
        FooterFade(h + TVStyle.END + 30, Modifier.at(0f, h - (h + TVStyle.END + 30) + TVStyle.END))
        Pixels("brand-logo-wide", LOGO_SCALE, modifier = Modifier.at(TVStyle.SIDE, 0f))
        PixelLine(TVText.TAGLINE, Face.READING, TVStyle.muted, Modifier.at(TVStyle.SIDE, tagline).capTop(TVStyle.READING_CAPS))
        // PRESS on the top line, TO START standing on the foot, the remote (at two) centred between,
        // all centred across the room between the wordmark and the code.
        Box(Modifier.at(startLeft, 0f).grid(mid, h).pulsing().spoken(TVText.START_SPOKEN)) {
            PixelLine(TVText.START_BEFORE.uppercase(), Face.DISPLAY, TVStyle.cream, Modifier.gridWidth(mid).capTop(TVStyle.DISPLAY_CAPS), centred = true)
            Box(Modifier.gridWidth(mid).at(0f, (h - glyph) / 2), contentAlignment = Alignment.TopCenter) { PixelGlyph(Glyphs.clickpad, k = 2f) }
            PixelLine(TVText.START_AFTER.uppercase(), Face.DISPLAY, TVStyle.cream, Modifier.at(0f, h - TVStyle.DISPLAY_HIGH).gridWidth(mid).capTop(TVStyle.DISPLAY_CAPS), centred = true)
        }
        // "Connect from your phone", its capitals on the top line, flush right over the code.
        PixelLine(TVText.CONNECT, Face.READING, TVStyle.cream, Modifier.at(startRight, 0f).gridWidth(CodeBoxes.WIDTH).capTop(TVStyle.READING_CAPS), end = true)
        CodeBoxes(code, Modifier.at(startRight, h - CodeBoxes.BOX_H))
    }
}

/** B: our covers in two rows sliding past, opposite ways, without a seam, each cover pixel `SCALE`
 *  points; the three lines under them, centred in the room above the footer. */
@Composable
private fun AttractShelf(start: Long) {
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(start) { while (true) withFrameNanos { now = it } }
    val s = (now - start).coerceAtLeast(0) / 1e9 * SHELF_SPEED
    Box(Modifier.fillMaxWidth().gridHeight(FOOTER_TOP - TVStyle.END), contentAlignment = Alignment.Center) {
        TVColumn(10f) {
            TVColumn(8f) {
                ShelfRow(COVERS.take(8), s, rightward = false)
                ShelfRow(COVERS.takeLast(8), s, rightward = true)
            }
            TVColumn(3f) {
                PixelLine(TVText.SHELF[0].uppercase(), Face.DISPLAY, TVStyle.amber)
                PixelLine(TVText.SHELF[1].uppercase(), Face.DISPLAY, TVStyle.cream)
                PixelLine(TVText.SHELF[2].uppercase(), Face.DISPLAY, TVStyle.cyan)
            }
        }
    }
}

/** One row, always full edge to edge: the covers laid from where the scroll is, as many as cover the
 *  screen and one more, each at its place in the endless strip (the set repeating every `pitch x count`,
 *  the gap included), so no frame ever shows the background at either side. Each step a whole cover
 *  pixel, so the art stays sharp as it moves. In points. */
@Composable
private fun ShelfRow(names: List<String>, offset: Double, rightward: Boolean) {
    val k = COVER_SCALE; val pitch = COVER_W * k + COVER_GAP * TVStyle.U
    val width = TVStyle.POINTS_ACROSS; val set = pitch * names.size
    val moved = floor((offset % set) / k) * k
    val at = if (rightward) (set - moved) % set else moved                   // the strip's x at the screen's left
    val first = (at / pitch).toInt(); val x0 = first * pitch - at
    val count = ceil((width - x0) / pitch).toInt() + 1
    Box(Modifier.gridWidth(TVStyle.SCREEN_W).gridHeight((COVER_H * k / TVStyle.U + 2).toFloat()).clipToBounds()) {
        for (j in 0 until count) {
            Pixels("cover-${names[(first + j) % names.size]}", k.toFloat(), shadow = true,
                modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offsetPoints((x0 + j * pitch).toFloat()))
        }
    }
}

@Composable
private fun Modifier.offsetPoints(x: Float): Modifier = this.then(Modifier.at(x / TVStyle.U, 0f))

/** C: how to play, the code at the footer's size. */
@Composable
private fun AttractSteps(code: String) {
    TVColumn(8f) {
        Pixels("brand-logo-wide")
        TVColumn(12f, Modifier.gridWidth(336f).tvPanel().gridPadding(14f, 12f), alignment = Alignment.Start) {
            for ((i, step) in TVText.STEPS.withIndex()) {
                TVRow(12f, Modifier.fillMaxWidth()) {
                    Box(Modifier.grid(16f, 16f).amberFill(), contentAlignment = Alignment.Center) {
                        PixelLine("${i + 1}", Face.DISPLAY, TVStyle.ink)
                    }
                    TVColumn(3f, Modifier.weight(1f), alignment = Alignment.Start) {
                        PixelLine(step.first.uppercase(), Face.DISPLAY, TVStyle.cream)
                        PixelLine(step.second, Face.READING, TVStyle.muted, wraps = true)
                    }
                    if (i == TVText.CODE_STEP) CodeBoxes(code)
                }
            }
        }
        PixelLine(TVText.BACK, Face.READING, TVStyle.muted)
    }
}

/** Attract mode on the screen: the loop above, the footer under it; C instead of both. */
@Composable
fun AttractView(attract: AttractModel, code: String) {
    Box(Modifier.grid(TVStyle.SCREEN_W, TVStyle.SCREEN_H).inkFill()) {
        when (val s = attract.screen) {
            is AttractScreen.Clip -> {
                // The game covering the screen; its tag in the safe area's corner.
                ClipLayer(attract)
                TVRow(0f, Modifier.at(TVStyle.SIDE, TVStyle.END).tvTag().gridPadding(5f, 3f)) {
                    PixelLine(AttractModel.CLIPS[s.i].second.uppercase() + " ", Face.DISPLAY, TVStyle.cream)
                    PixelLine(TVText.FREE.uppercase(), Face.DISPLAY, TVStyle.amber)
                }
            }
            // tvOS pads the screen-high frame by the top margin and centres the lot: the shelf lands half
            // the margin down, as here.
            is AttractScreen.Shelf -> Box(Modifier.at(0f, TVStyle.END / 2)) { AttractShelf(attract.shelfStart) }
            AttractScreen.Steps -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AttractSteps(code) }
        }
        if (attract.screen != AttractScreen.Steps) {
            Box(Modifier.at(0f, FOOTER_TOP)) { AttractFooter(code) }
        }
    }
}

/** Its height in UI pixels, from the blocks' top line to their foot. */
private const val FOOTER_HEIGHT = 50f
/** The wordmark's points a pixel (its own scale: between round 6's 2 and round 8's 4). */
private const val LOGO_SCALE = 3f
/** Where the footer's top line is on the screen. */
private const val FOOTER_TOP = TVStyle.SCREEN_H - TVStyle.END - FOOTER_HEIGHT
private val COVERS = listOf("monkey2", "sword1", "dw", "ft", "atlantis", "dig", "loom", "sword2", "kq6", "gk1", "comi", "bladerunner", "tlj", "sky", "queen", "lure")
private const val COVER_W = 56.0
private const val COVER_H = 78.0
private const val COVER_GAP = 6.0
private const val COVER_SCALE = 3.0
/** The shelves' slide, points a second. */
private const val SHELF_SPEED = 40.0
