// Twin: GameEngine.swift
package app.apexx.pointyclicky.play

import android.graphics.Bitmap
import android.graphics.PointF
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.engine.TouchState
import app.apexx.pointyclicky.hints.GameState
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Paths
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** What the touch layer sends to whatever is running the game.
 *  Points are in the game's own pixel space (320×200 for the classics). */
enum class PointerButton { Left, Right }

/** A save the engine itself wrote. The library mirrors these so the shelf can say where you left
 *  off without the engine running. */
data class EngineSave(val slot: Int, val name: String, val date: Instant?, val playTime: Double, val thumbnail: Bitmap?) {
    /** The same save under another name (one the library already knew). */
    fun named(name: String) = copy(name = name)
}

/** A read of the engine with a limit (the boot card's state read, PlayView): its answer, or null if
 *  it hasn't come within `limitMs`. A read is a job the engine runs at its next poll; one not yet
 *  answered is the one waited on next time, never a second beside it (recce 18 Dec 2026, C4); once it
 *  answers, late or not, the next asks afresh. The read runs on the app's scope (iOS's unstructured
 *  Task: a wait that gives up never cancels it). Main thread only. A read that fails is no answer. */
class BoundedRead<T> {
    /** An answer, so a read whose value is null is told from none in time. */
    class Answer<T>(val value: T)
    private var pending: CompletableDeferred<Answer<T>?>? = null

    suspend fun answer(limitMs: Long, work: suspend () -> T): Answer<T>? {
        val job = pending ?: CompletableDeferred<Answer<T>?>().also { d ->
            pending = d
            AppWork.launch("a bounded read") {
                try { d.complete(Answer(work())) } finally { d.complete(null); pending = null }
            }
        }
        return withTimeoutOrNull(limitMs) { job.await() }
    }
}


/** A save the app had the engine write. `picture`: the game screen at its own resolution, taken on
 *  the engine thread as the save was asked for (the moment the save holds); null if it couldn't be read. */
class SaveWritten(val picture: Bitmap?)
/** The game in play, behind one interface (iOS's protocol): the play screen never knows which
 *  engine runs a game. Every call from the main thread; the suspend ones resume there. */
interface GameEngine {
    val nativeWidth: Int
    val nativeHeight: Int

    /** The game's own Save (true) or Restore (false) button, where the engine would open a save
     *  screen of its own that the app never shows (Sierra's games, Drascula, DreamWeb, The 7th
     *  Guest): the game writes and reads nothing, and the play screen does its Quicksave or
     *  Quickload. null: the engine does what it did before (PTScummVM.gameAskedHandler). */
    var onGameAsked: ((save: Boolean) -> Unit)?

    fun hover(at: PointF)
    fun click(button: PointerButton, at: PointF)
    /** Press or release a button without the other half (a held button). */
    fun press(button: PointerButton, down: Boolean, at: PointF)
    /** One half of a key press (ScummVM's Common::KeyCode, the character it types or 0, and the
     *  modifier keys held: Common::KeyState's flags, GameShortcut.CTRL/ALT/SHIFT, for a game's own
     *  shortcut, GameShortcut). The type box sends none (Typing.kt paces the halves). */
    fun key(code: Int, ascii: Int, down: Boolean, modifiers: Int = 0)
    /** Lets go of every key held down (the dev rig's keys, a key the type box has down): the game
     *  paused or the app left the front. */
    fun releaseKeys()
    /** One look as a finger lifts (TouchLayer; TouchState's bits): Grim's coat open (a tap goes by
     *  where the finger lands), something in Manny's hand (a quick flick up puts it away), a line
     *  being said that the player can't act through (a tap skips it). */
    suspend fun touchState(): Int
    /** Grim Fandango: the only game whose coat can be open as a finger lands, so the only one asked
     *  for a look then (TouchLayer); every game is asked as the finger lifts. */
    val hasCoat: Boolean
    /** The game's own skip-line input (by engine: pt::engine::lineSkip, docs/SKIPLINE.md); nothing
     *  if no line is up by then. */
    fun skipLine()
    /** Grim Fandango: puts away what Manny holds (the 1998 game's P). */
    fun grimPutAway()
    val canSkip: Boolean
    fun skip()
    fun pause(paused: Boolean)
    /** The game's cursor kept off the screen (PlayMouse), or as the game itself has it. */
    fun setCursorHidden(hidden: Boolean)
    /** Subtitles on or off from the game's next line (Subtitles, Setup and the in-game Settings). */
    fun setSubtitles(on: Boolean)
    /** The player's mixer (SoundSetting) to the running game at once, and Subtitles with it (on
     *  while Speech is at Off: SubtitlesSetting.shown). */
    fun applySound()

    /** The current frame (palette applied), for the ambient backdrop and the paused picture (a save brings its own: SaveWritten). */
    suspend fun screenshot(): Bitmap?

    /** Where the player is and what they carry, for hints. null when the engine can't say. */
    val supportsState: Boolean
    suspend fun captureState(): GameState?
    /** Just the verb line ("Use monkey with pump"), cheaply (iOS's -vmsentence dev check; kept with GameEngine.swift, no caller here since the hover tick went). */
    suspend fun currentSentence(): String?
    /** The room the game is in, for every engine (-1: can't say yet). */
    suspend fun currentRoom(): Int

    /** Saving through the engine's own slots, drawn with our UI. */
    val supportsSaves: Boolean
    /** The engine's highest save slot (SaveFiles lays its slots out under it; 0: none). */
    val maxSaveSlot: Int
    /** What the engine can do (supportsSaves, maxSaveSlot, supportsState) is known: false until it is in play. */
    val featuresKnown: Boolean
    suspend fun listSaves(): List<EngineSave>
    suspend fun canSaveNow(): Boolean
    /** Would the game take a load now? Some scenes refuse every load while you're in them (Monkey
     *  Island 2's coffin): Rewind asks before it keeps anything. */
    suspend fun canLoadNow(): Boolean
    /** Writes a save; null if it wasn't written. Its picture comes with it (SaveWritten). */
    suspend fun save(slot: Int, name: String): SaveWritten?
    /** `force`: past a start screen that switches loading off (Continue at boot, MI2's "Check one"). */
    suspend fun load(slot: Int, force: Boolean = false): Boolean
    /** The save the engine booted straight into (a game whose `continue` is at-boot), so
     *  Continue doesn't load it twice; null otherwise. */
    val bootSlot: Int?

    /** Starts the engine once its view is on screen (EngineSurface's first layout). */
    fun start()
    /** Set when the engine stops by itself (0: the game's own Quit); null while it runs. */
    val exitCode: Int?
    /** The play screen is done with it: the session ends (iOS: the engine's deinit). */
    fun end()
}

/** A one-finger tap, given the look taken as it lifted: while a line is being said and the player
 *  can't act, the game's own skip-line; otherwise the left button, as always (TouchLayer, and the dev
 *  rig's `tap` step). Twin of GameEngine.swift's `tap(at:_:)`. */
fun GameEngine.tap(at: PointF, state: Int) {
    if (state and TouchState.TALKING != 0) skipLine() else click(PointerButton.Left, at)
}

/** Every game runs in ScummVM. One factory so the play screen never needs to know which engine
 *  a game id maps to. */
object EngineFactory {
    fun make(game: Game, continuing: Int? = null, copy: DetectedCopy? = null, language: String? = null): GameEngine = ScummVMEngine(game, continuing, copy, language)

    /** Whether the files are actually there to run. */
    fun canPlay(game: Game): Boolean = Paths.game(game).exists()
}
