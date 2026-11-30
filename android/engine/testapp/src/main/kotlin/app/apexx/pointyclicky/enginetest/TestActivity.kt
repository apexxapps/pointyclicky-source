package app.apexx.pointyclicky.enginetest

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.apexx.pointyclicky.engine.Button
import app.apexx.pointyclicky.engine.EngineSurface
import app.apexx.pointyclicky.engine.PTScummVM
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import java.io.File

/**
 * The engine's sign-off screen. Launch extras: `game` (a ScummVM id, default sky) and
 * `folder` (under files/PointyClicky/Games, default "Beneath a Steel Sky"), `slot` (a save
 * to Continue into, as the app's Continue does; default none: the game's start); then
 * `am start --es cmd "<command>"` for: tap X Y, rtap X Y, move X Y, key CODE ASCII,
 * esc, save SLOT, quicksave SLOT, load SLOT, list, state, room, shot, pause, resume,
 * quit, play (start again), detect.
 */
class TestActivity : ComponentActivity() {
    private val tag = "PointyClickyTest"
    private lateinit var root: File
    private var game = "sky"
    private var folder = "Beneath a Steel Sky"
    private var slot = -1
    private var idle = false     // `idle` extra: no game started (detection and listings with no session)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Immersive, as the app's play screen (R2): nothing of the system's over the picture.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).run {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        root = File(filesDir, "PointyClicky")
        PTScummVM.init(this, root.path)
        intent.getStringExtra("game")?.let { game = it }
        intent.getStringExtra("folder")?.let { folder = it }
        intent.getStringExtra("slot")?.toIntOrNull()?.let { slot = it }
        // A command that arrives as a fresh launch (the screen wasn't on top) runs; it never starts a game.
        idle = intent.getBooleanExtra("idle", false) || intent.hasExtra("cmd")
        if (intent.hasExtra("cmd")) onNewIntent(intent)
        // Framed at the game's aspect, as PlayView frames it (pointer pixels map onto the whole view).
        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                // Idle: no surface at all, as the app's shelf (Check a folder) asks with no play screen.
                if (!idle) EngineSurface(Modifier.fillMaxHeight().aspectRatio(320f / 200f)) { play() }
            }
        }
    }

    private fun play() {
        val data = File(root, "Games/$folder/Game").path
        val saves = File(root, "Games/$folder/Saves").path
        Log.i(tag, "start $game from $data, slot $slot")
        // As ScummVMEngine.start: the game list's renderer, and Grim Mouse for Grim.
        intent.getStringExtra("renderer")?.let { PTScummVM.extraArgs = listOf("--renderer=$it") }
        if (game == "grim") PTScummVM.extraSettings = mapOf("grim_mouse" to "true")
        // The boot save's file (`bootfile`, in Saves), as the app passes it for an at-boot Continue.
        intent.getStringExtra("bootfile")?.let { PTScummVM.bootSaveFile = File(saves, it).path }
        PTScummVM.startGame(game, data, saves, slot) { code -> Log.i(tag, "session ended: $code") }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent.getStringExtra("cmd") ?: return)
    }

    private fun handle(cmd: String) {
        val p = cmd.split(" ")
        fun n(i: Int) = p[i].toInt()
        lifecycleScope.launch {
            when (p[0]) {
                // `later SECONDS CMD…`: runs CMD after a while, so it can land with the screen put away.
                "later" -> { delay(n(1) * 1000L); handle(p.drop(2).joinToString(" ")) }
                "tap", "rtap" -> {
                    val b = if (p[0] == "tap") Button.LEFT else Button.RIGHT
                    PTScummVM.button(b, true, n(1), n(2)); delay(60); PTScummVM.button(b, false, n(1), n(2))
                }
                "move" -> PTScummVM.moveTo(n(1), n(2))
                // `press X Y MS`: hover, then the left button held MS milliseconds (the app's click is 60).
                "press" -> {
                    PTScummVM.moveTo(n(1), n(2)); delay(100)
                    PTScummVM.button(Button.LEFT, true, n(1), n(2)); delay(n(3).toLong()); PTScummVM.button(Button.LEFT, false, n(1), n(2))
                }
                "key" -> PTScummVM.sendKey(n(1), n(2))
                "esc" -> PTScummVM.keyEscape()
                "save" -> Log.i(tag, "save ${n(1)}: ${PTScummVM.saveToSlot(n(1), "Test ${n(1)}")} ${PTScummVM.lastEngineMessage ?: ""}")
                "quicksave" -> Log.i(tag, "quicksave ${n(1)}: ${PTScummVM.quicksaveToSlot(n(1), "Quick ${n(1)}")}")
                "load" -> Log.i(tag, "load ${n(1)}: ${PTScummVM.loadSlot(n(1))}")
                "list" -> Log.i(tag, "saves: " + PTScummVM.listSaves().joinToString { "${it.slot}=${it.name} (${it.thumbnail?.width}x${it.thumbnail?.height})" })
                "state" -> PTScummVM.captureState().let { Log.i(tag, "state: room=${it?.room} sentence=${it?.sentence} inventory=${it?.inventory} vars=${it?.vars?.size}") }
                "room" -> Log.i(tag, "room: ${PTScummVM.currentRoom()}")
                "shot" -> PTScummVM.captureScreenshot().let { Log.i(tag, "shot: ${it?.width}x${it?.height}") }
                "pause" -> PTScummVM.pause(true)
                "resume" -> PTScummVM.pause(false)
                "quit" -> PTScummVM.quit()
                "play" -> play()
                "detect" -> Log.i(tag, "detect: " + PTScummVM.detectGamesIn(listOf(File(root, "Games/$folder/Game").path)))
                // As the app's import asks: from a worker thread, the answer awaited off the main thread.
                "detect-bg" -> Thread {
                    val asked = CoroutineScope(Dispatchers.Default).async {
                        PTScummVM.detectGamesIn(listOf(File(root, "Games/$folder/Game").path)) }
                    val found = runBlocking { withTimeoutOrNull(60_000) { asked.await() } }
                    Log.i(tag, "detect-bg: " + (found ?: "no answer in 60 s"))
                }.start()
                "saves" -> Log.i(tag, "saves offline: " + PTScummVM.listSavesForGame(game, File(root, "Games/$folder/Saves").path).joinToString { "${it.slot}=${it.name}" })
                "status" -> Log.i(tag, "running=${PTScummVM.isRunning} saves=${PTScummVM.supportsSaves} max=${PTScummVM.maximumSaveSlot} state=${PTScummVM.supportsState} mixer=${PTScummVM.mixerStatus}")
                "size" -> PTScummVM.nativeSize = Size(n(1), n(2))
            }
        }
    }
}
