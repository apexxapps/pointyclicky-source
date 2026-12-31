// Twin: ReceiverApp.swift
package app.apexx.pointyclicky.tv.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.apexx.pointyclicky.cast.CastPairings
import app.apexx.pointyclicky.cast.CastProtocol
import app.apexx.pointyclicky.tv.BuildConfig
import app.apexx.pointyclicky.tv.cast.CastReceiver
import app.apexx.pointyclicky.tv.design.Face
import app.apexx.pointyclicky.tv.design.GameView
import app.apexx.pointyclicky.tv.design.Glyphs
import app.apexx.pointyclicky.tv.design.PixelGlyph
import app.apexx.pointyclicky.tv.design.PixelLine2
import app.apexx.pointyclicky.tv.design.TVRow
import app.apexx.pointyclicky.tv.design.TVScreen
import app.apexx.pointyclicky.tv.design.TVStyle
import app.apexx.pointyclicky.tv.design.gridPadding
import app.apexx.pointyclicky.tv.design.gridPaddingBottom
import app.apexx.pointyclicky.tv.design.gridPaddingTop
import app.apexx.pointyclicky.tv.design.shown
import app.apexx.pointyclicky.tv.design.tvPanel
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/* PointyClicky TV, the receiver (docs/tv/POC.md): a screen for the phone's game. Attract mode until a
 * phone casts, then the game's own pixels scaled to fit, nearest-neighbour (GameView), the game's own
 * cursor at the phone's pointer, its sound; the picture held back to be in step with the sound, up to
 * a limit (CastReceiver); on a TV whose sound comes out late, once ever, a tip to try its game setting. */

class ReceiverActivity : ComponentActivity() {
    private lateinit var model: ReceiverModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DevArgs.read(intent)
        model = ReceiverModel.shared(applicationContext)
        // The volume buttons set the TV's media level, the loop's music and the game's sound.
        volumeControlStream = AudioManager.STREAM_MUSIC
        // A screen, not an idle app: the TV's screensaver never comes on while the receiver is open.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { TVScreen { ReceiverScreen(model, this) } }
        model.start()
    }

    // Away from the screen (Home, the TV asleep) the loop stops; back, it starts on the next clip.
    // Else a clip's timeline runs on in the dark and plays the rest at once on return (30 Dec).
    override fun onStart() { super.onStart(); model.away = false; if (!model.playing) model.attract.run() }
    override fun onStop() { super.onStop(); model.away = true; model.attract.halt("while away") }

    /** The remote, every button through AttractModel.remote (the Siri Remote's mapping: the centre button
     *  is the clickpad's press, Play/Pause the same, left and right its swipes). Back is ReceiverScreen's
     *  BackHandler, taken only on the steps screen; on the loop it's left to Android (Home), as tvOS leaves
     *  Menu. Nothing in the receiver takes focus, so every key reaches here. While a phone casts, the remote
     *  does nothing. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (model.playing) return super.onKeyDown(keyCode, event)
        val b = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_SELECT -> AttractModel.Button.SELECT
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> AttractModel.Button.PLAY_PAUSE
            KeyEvent.KEYCODE_DPAD_LEFT -> AttractModel.Button.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> AttractModel.Button.RIGHT
            else -> null
        } ?: return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) model.attract.remote(b)
        return true
    }
}

@Composable
private fun ReceiverScreen(model: ReceiverModel, activity: Activity) {
    // The remote's Back (the Siri Remote's Menu): from the steps back to the loop; anywhere else Android's own.
    BackHandler(enabled = !model.playing && model.attract.screen == AttractScreen.Steps) { model.attract.remote(AttractModel.Button.MENU) }
    Box(Modifier.fillMaxSize()) {
        // Nobody casting: attract mode (Attract.kt). A cast cuts straight to the game.
        if (!model.playing) AttractView(model.attract, model.code)
        AndroidView(factory = { c -> GameView(c).also { model.view = it } }, modifier = Modifier.fillMaxSize().shown(model.playing))
        // "Playing from <phone>", three seconds, then nothing but the game.
        AnimatedVisibility(model.note != null, Modifier.align(Alignment.TopCenter).gridPaddingTop(TVStyle.END), enter = fadeIn(), exit = fadeOut()) {
            val phone = model.shownNote
            TVRow(4f, Modifier.tvPanel().gridPadding(8f, 4f)) {
                PixelGlyph(Glyphs.play)
                PixelLine2(TVText.PLAYING_FROM.uppercase(), TVStyle.cream, phone.uppercase(), TVStyle.amber, Face.DISPLAY)
            }
        }
        // The game setting's tip, once ever on a TV whose sound comes out late (ReceiverModel.tipIfLate).
        AnimatedVisibility(model.tip, Modifier.align(Alignment.BottomCenter).gridPaddingBottom(TVStyle.END), enter = fadeIn(), exit = fadeOut()) {
            TVRow(4f, Modifier.tvPanel().gridPadding(8f, 4f)) {
                PixelLine2(TVText.LATE_SOUND.uppercase(), TVStyle.cream, TVText.LATE_SOUND_TRY.uppercase(), TVStyle.amber, Face.DISPLAY)
            }
        }
    }
    // iOS re-claims the remote's focus every half second (SwiftUI dropped it on Simon's TV). Keys here
    // come to the Activity whatever has focus, so there's none to lose; what can still happen is
    // another window over the receiver (a system dialog): said in the TV log, so a sofa session shows it.
    LaunchedEffect(Unit) {
        var said = false
        while (true) {
            delay(500)
            val lost = !model.playing && !model.away && !activity.hasWindowFocus()
            if (lost && !said) model.log("attract: focus lost to another window")
            said = lost
        }
    }
}

/** The receiver's state, one for the app's life (the Activity is made again, the cast goes on). */
// Only ever the application's context (shared() takes it from whatever it's given): no Activity leaks.
@SuppressLint("StaticFieldLeak")
class ReceiverModel private constructor(private val context: Context) {
    var playing by mutableStateOf(false)
        private set
    var code by mutableStateOf("")
        private set
    /** Attract mode, while nobody casts. */
    val attract = AttractModel(context)
    /** "Playing from <phone>", for three seconds after a cast starts; `shownNote` keeps it while it fades. */
    var note by mutableStateOf<String?>(null)
        private set
    var shownNote by mutableStateOf("")
        private set
    /** The game setting's tip on the screen (tipIfLate). */
    var tip by mutableStateOf(false)
        private set
    /** The phones this TV takes (their names). */
    var paired: List<String> = emptyList()
        private set
    /** The Activity isn't on the screen (Home, the TV asleep). */
    var away = false
    /** The TV's own name: its owner's ("Living Room TV"), else its model. */
    val name: String = DevArgs.value("-name")
        ?: Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
        ?: Build.MODEL
    val receiver = CastReceiver(tvID(context), CastPairings(CastPairings.KeystoreBlob(context)))
    private val main = Handler(Looper.getMainLooper())
    private var grace: Runnable? = null
    private var started = false
    var view: GameView? = null

    /** What happened, kept in cache/tv-log.txt (read from the Mac by `adb shell run-as … cat cache/tv-log.txt`). */
    fun log(line: String) {
        val text = "${Instant.now().truncatedTo(ChronoUnit.SECONDS)} $line\n"
        Log.i("PointyClickyTV", line)
        runCatching { File(context.cacheDir, "tv-log.txt").appendText(text) }
    }

    /** The log kept to its last `LOG_KEEP` bytes, once as the app opens (it's never read on the TV itself). */
    private fun trimLog() {
        val f = File(context.cacheDir, "tv-log.txt")
        val d = runCatching { f.readBytes() }.getOrNull() ?: return
        if (d.size > LOG_KEEP) f.writeBytes(d.copyOfRange(d.size - LOG_KEEP, d.size))
    }

    fun start() {
        if (started) return
        started = true
        trimLog()
        paired = receiver.paired.map { it.name }
        log("open: $name, paired with ${paired.size} phone(s): ${paired.joinToString(", ")}")
        DevArgs.value("-code")?.let { receiver.pinnedCode = it }
        if (DevArgs.has("-tip-reset")) context.getSharedPreferences("tv", Context.MODE_PRIVATE).edit().remove(TIP_KEY).apply()
        receiver.onState = { s ->
            main.post {
                log(s)
                if (s.startsWith("paired")) paired = receiver.paired.map { it.name }
                if (s.startsWith("connected") || s.startsWith("paired") || s.startsWith("refused") || s.startsWith("advertised") || s.startsWith("not advertised")) {
                    // nothing changes on the screen
                } else if (s.startsWith("Waiting for PointyClicky… (")) {
                    // Casting stopped: back to the loop after a short grace, the last frame held meanwhile,
                    // so a phone back within it (a blip in the Wi-Fi) carries on as it was.
                    grace?.let(main::removeCallbacks)
                    val back = Runnable {
                        if (playing) {
                            log("attract: back after the cast")
                            playing = false; note = null
                            if (!away) attract.run()
                        }
                    }
                    grace = back
                    // A deliberate end (Leave game, the TV button) needs no grace.
                    main.postDelayed(back, if (s.contains(CastReceiver.GOODBYE)) 0L else (GRACE * 1000).toLong())
                }
            }
        }
        receiver.onCode = { c ->
            code = c
            if (BuildConfig.DEBUG) log("code $c")                      // dev: a Simulator phone pairs with it (-tv-pair)
        }
        receiver.onLive = { phone ->
            main.post {
                log("casting from $phone")
                grace?.let(main::removeCallbacks); grace = null
                attract.halt()
                attract.playChime()
                shownNote = phone; note = phone
                main.postDelayed({ if (note == phone) note = null }, 3000)
                main.postDelayed(::tipIfLate, (TIP_AFTER * 1000).toLong())
            }
        }
        attract.log = { line -> log(line) }
        receiver.onPicture = { p ->
            main.post {
                playing = true
                view?.show(p)
                receiver.shown(p)
            }
        }
        receiver.onCursor = { c -> main.post { view?.cursor(c) } }
        receiver.onCursorShown = { shown -> main.post { view?.cursorShown(shown) } }
        receiver.onLook = { on -> main.post { log("look: scanlines ${if (on) "on" else "off"}"); view?.look(on) } }
        receiver.name = name
        receiver.onPointer = { x, y, t -> main.post { view?.pointer(x, y); receiver.pointerShown(t) } }
        receiver.start(context)
        if (BuildConfig.DEBUG) {
            // The numbers, every ten seconds while casting, to the TV log (tv-log.txt) and logcat: since the
            // last report, so each is ten seconds' worth.
            val report = object : Runnable {
                override fun run() {
                    if (playing) {
                        val r = receiver.stats.report()
                        Log.i("PointyClickyTV", "stats:\n$r")
                        for (line in r.lines()) if (line.startsWith("input") || line.startsWith("ping") || line.startsWith("clock") || line.startsWith("video") || line.startsWith("audio")) log("stats: $line")
                        receiver.stats.reset()
                    }
                    main.postDelayed(this, 10_000)
                }
            }
            main.postDelayed(report, 10_000)
        }
    }

    /** Once ever on this TV, a while into a cast, if its sound comes out late (CastStats.soundLate): the
     *  TV's own game setting often cuts the delay of its speakers (31 Dec 2026). `-tip-reset` forgets it. */
    private fun tipIfLate() {
        val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
        if (!playing || prefs.getBoolean(TIP_KEY, false) || !receiver.stats.soundLate()) return
        prefs.edit().putBoolean(TIP_KEY, true).apply()
        log("tip: sound late, the game setting shown")
        tip = true
        main.postDelayed({ tip = false }, (TIP_SECONDS * 1000).toLong())
    }

    companion object {
        const val TIP_KEY = "tip.lateSound"
        /** Seconds into a cast before the tip is weighed (the clocks matched, the lead settled), and on screen. */
        const val TIP_AFTER = 8.0
        const val TIP_SECONDS = 10.0
        /** A cast that ends holds its last frame this long before the loop comes back (a blip resumes). */
        const val GRACE = CastProtocol.GRACE
        const val LOG_KEEP = 256 * 1024
        @Volatile private var one: ReceiverModel? = null
        fun shared(context: Context): ReceiverModel = one ?: synchronized(this) { one ?: ReceiverModel(context.applicationContext).also { one = it } }

        /** This TV's own id, made once (the phones keep their pairings under it). */
        fun tvID(context: Context): String {
            val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
            prefs.getString("tv.id", null)?.let { return it }
            val id = UUID.randomUUID().toString().uppercase()
            prefs.edit().putString("tv.id", id).apply()
            return id
        }
    }
}
