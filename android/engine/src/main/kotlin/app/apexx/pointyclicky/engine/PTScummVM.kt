package app.apexx.pointyclicky.engine

import android.content.Context
import android.graphics.Bitmap
import android.util.Size
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * The whole of ScummVM behind one object. Twin: ScummVMKit/bridge/PTScummVM.h, whose
 * comments say what each call does; the logic both use is ScummVMKit/bridge/pt_host.
 * Call from the main thread; every suspend call resumes there. Pointer coordinates are
 * GAME pixels (0 until nativeSize).
 */
object PTScummVM {
    /** Once at launch, before first use (the app's Paths root in filesDir). */
    fun init(context: Context, filesRoot: String) {
        this.filesRoot = filesRoot
        EngineHost.init(context)
        Native.nativeInit(filesRoot)
    }

    var filesRoot: String? = null
        private set

    /** Where a SCUMM game keeps its flags (pt::flagsInVariables): true when as bits of the
     *  variables. The reader follows it; here for `-sync-test` to hold it. */
    fun flagsInVariables(gameId: String, version: Int, platform: String): Boolean =
        Native.flagsInVariables(gameId, version, platform)

    var nativeSize = Size(320, 200)

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    val isRunning: Boolean get() = Native.isRunning()
    /** True once a game stopped with a fatal error (ScummVM's error(); the session ends with -2): its
     *  thread is parked for good, holding the one engine this process has, so no game starts again
     *  until the app itself is opened afresh (every start is refused). Its sound is stopped. */
    val isBroken: Boolean get() = Native.isBroken()

    // For the next startGame only, cleared after use.
    var extraArgs: List<String>? = null
    var extraSettings: Map<String, String>? = null
    var mt32Path: String? = null
    var bootSaveFile: String? = null

    /** startGame's exit code when ScummVM recognised no `gameId` in `dataPath` (pt::Host::kNoGame):
     *  its launcher, which it would have opened, never shows (base_main_no_launcher.patch). */
    const val NO_GAME = -3

    fun startGame(gameId: String, dataPath: String, savePath: String, loadSlot: Int, completion: (Int) -> Unit) {
        Native.setNextStart(extraArgs.orEmpty().toTypedArray(),
            extraSettings.orEmpty().flatMap { listOf(it.key, it.value) }.toTypedArray(),
            mt32Path.orEmpty(), bootSaveFile.orEmpty())
        extraArgs = null; extraSettings = null; mt32Path = null; bootSaveFile = null
        Native.startGame(gameId, dataPath, savePath, loadSlot, Native.token<Int> { code ->
            _running.value = Native.isRunning()
            completion(code)
        })
        _running.value = Native.isRunning()
    }

    // MARK: Input

    /** Game pixel -> surface pixel (what the backend's mouse events carry), by the backend's own rule
     *  (pt::windowPoint, pt_cursor.h, shared with iOS's windowPoint), so the game gets the very pixel we
     *  name; null until it has a picture. Never worked out here from the surface's size: a pixel's centre
     *  came back as the next pixel at an even scale (x 0 as 1: a Sierra room's left exit never reached). */
    private fun window(x: Int, y: Int): Pair<Int, Int>? {
        val p = Native.windowPoint(x, y, nativeSize.width, nativeSize.height)
        return if (p < 0) null else Pair((p ushr 32).toInt(), p.toInt())
    }

    fun moveTo(x: Int, y: Int) {
        // Not while suspended (as iOS's): a mouse's stream of moves would wait and all play out on the resume.
        if (!isRunning || Native.isPaused()) return
        val (wx, wy) = window(x, y) ?: return
        EngineHost.pointer(wx, wy)
        if (casting) Native.castNoteInput(x, y)     // the cast (castStart): the pointer to the TV at once
    }

    fun button(button: Button, down: Boolean, x: Int, y: Int) {
        if (!isRunning) return
        val (wx, wy) = window(x, y) ?: return    // no picture yet: no press at a stale point
        moveTo(x, y)    // button events fire at the current cursor position
        EngineHost.button(button == Button.RIGHT, down, wx, wy)
        if (down && pointerLog) main.postDelayed({ Native.logGameMouse(x, y) }, 30)
    }

    /** `-pointer-log` (DEBUG, set by the app's DevLaunch): where the game has the pointer once a press
     *  is read, to the log ("pointer: game has x,y (sent x,y)", tag PointyClicky), as iOS's. */
    var pointerLog = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun keyEscape() = sendKey(Key.ESCAPE, 27)
    fun sendKey(keycode: Int, ascii: Int) = Native.sendKey(keycode, ascii)
    /** One half of a key press, with the modifier keys held (Common::KeyState's flags: KBD_CTRL 1, KBD_ALT 2,
     *  KBD_SHIFT 4): a game's own shortcut, as Leisure Suit Larry's Alt+X skips its age quiz (GameShortcut). */
    fun key(keycode: Int, ascii: Int, down: Boolean, modifiers: Int = 0) = Native.key(keycode, ascii, down, modifiers)
    fun releaseAllKeys() = Native.releaseAllKeys()
    /** One look as a finger lifts (GameEngine.touchState, for TouchLayer): Grim's coat and hand, and
     *  whether a line is being said that a tap should skip (pt::engine::touchState; TouchState's bits).
     *  0 when nothing runs. */
    suspend fun touchState(): Int = call { Native.touchState(it) }
    /** The running engine's own skip-line input (pt::engine::lineSkip: SCUMM '.', Queen Space, Blade
     *  Runner Return, TLJ Escape, AGOS the right button, Lure a click in the talk bubble, Grim the
     *  line's shut-up), asked again as it is sent: nothing when no line is up by then (docs/SKIPLINE.md). */
    fun skipLine() = Native.skipLine()

    /** Freezes the engine; false resumes. Never once the session is quitting (pt_host). */
    fun pause(paused: Boolean) = Native.pause(paused)
    /** Subtitles on or off in the running game, from its next line (pt::engine::setSubtitles). */
    fun setSubtitles(on: Boolean) = Native.setSubtitles(on)
    /** The mixer in the running game, ScummVM's 0-256 (pt::engine::setVolumes): music, speech, effects. */
    fun setVolumes(music: Int, speech: Int, effects: Int) = Native.setVolumes(music, speech, effects)
    /** The game's cursor kept off the screen (PlayMouse), or as the game itself has it (pt_cursor.h). */
    fun setCursorHidden(hidden: Boolean) = Native.setCursorHidden(hidden)
    fun quit() = Native.quit()

    // MARK: The cast (PointyClicky Television; iOS: PTCast.h, the logic shared in pt_cast.cpp)

    /** Casting: the game's pixels, palette, cursor, pointer and mixed sound go out as the cast's
     *  messages, which `castNext` hands one at a time to the caller's writer thread. The phone draws
     *  none of the game meanwhile (iOS's drawsPicture off, round 12), and with `mutePhone` its own
     *  sound is silent: the TV is the speaker. The first frame is the whole screen. Main thread. */
    fun castStart(mutePhone: Boolean) {
        castStop()
        Native.castStart(mutePhone)
        casting = true
        main.post(castTick)
    }

    /** The game's picture and sound are the phone's again; anything still queued is dropped. Main thread. */
    fun castStop() {
        if (!casting) return
        casting = false
        main.removeCallbacks(castTick)
        Native.castStop()
    }

    /** The writer thread: the next message, waiting up to `ms`; null if none came or casting stopped. */
    fun castNext(ms: Int): ByteArray? = Native.castNext(ms)

    /** What the cast has sent (iOS: PTCastCounters), and the phone's own frames drawn since the app
     *  opened (iOS: PTCastPhonePresents): none should be drawn while casting. */
    data class CastCounters(val frames: Long, val frameBytesRaw: Long, val frameBytesSent: Long, val audioChunks: Long,
                            val audioBytes: Long, val phoneDrew: Long)
    fun castCounters(): CastCounters = Native.castCounters().let { CastCounters(it[0], it[1], it[2], it[3], it[4], it[5]) }

    @Volatile var casting = false
        private set
    /** The capture's cadence, one 60 Hz frame (PTCast.mm's kCaptureMs). */
    private const val CAST_TICK_MS = 16L
    private val castTick = object : Runnable {
        override fun run() {
            if (!casting) return
            Native.castTick()
            main.postDelayed(this, CAST_TICK_MS)
        }
    }
    /** The session's state in one line, for the log (a start that waits, a boot that never came up),
     *  with where the engine thread is (Android's own: its stack, which iOS has no twin of). */
    val sessionDescription: String get() = Native.sessionDescription() + "; " + EngineHost.describe()
    suspend fun captureScreenshot(): Bitmap? = call { Native.captureScreenshot(it) }

    // MARK: Saves

    val supportsSaves: Boolean get() = Native.supportsSaves()
    val maximumSaveSlot: Int get() = Native.maximumSaveSlot()
    /** What this session's engine can do (supportsSaves, maximumSaveSlot, supportsState) is known: false
     *  from each start until its engine is in play (pt::Host's probe asks until then, all session). */
    val featuresKnown: Boolean get() = Native.featuresKnown()
    val lastEngineMessage: String? get() = Native.lastEngineMessage()?.let(Native::game)
    /** A game's own Save or Restore button, where it would open ScummVM's save chooser (never
     *  shown here): called on the main thread (true its Save, false its Restore), and the game
     *  goes on having written and read nothing, so the app does its own quick save or quick load
     *  (Sierra's games, Drascula, DreamWeb, The 7th Guest). null (the default): the engine does
     *  what it did before, a silent save to or load of slot 1. */
    var gameAskedHandler: ((save: Boolean) -> Unit)? = null
        set(v) { field = v; Native.setGameAsked(v != null) }

    /** Where the bridge's own lines go (the app's AppLog, which says them to logcat and keeps them
     *  for a problem report). Unset, they go to logcat alone. Called on any thread. iOS: logSink. */
    @Volatile var logSink: ((String) -> Unit)? = null
    /** The engine module's own lines, the same way as the bridge's. */
    fun log(line: String) { logSink?.invoke(line) ?: android.util.Log.i("PointyClicky", line) }
    suspend fun listSaves(): List<SaveInfo> = call<Array<Any>> { Native.listSaves(it) }.map { it as SaveInfo }
    suspend fun listSavesForGame(gameId: String, savePath: String): List<SaveInfo> =
        call<Array<Any>> { Native.listSavesForGame(gameId, savePath, it) }.map { it as SaveInfo }
    @Suppress("UNCHECKED_CAST")
    suspend fun detectGamesIn(folders: List<String>): List<List<Map<String, String>>> =
        call<Array<Any>> { Native.detectGamesIn(folders.toTypedArray(), it) }.map { it as List<Map<String, String>> }
    suspend fun canSaveNow(): Boolean = call { Native.canSaveNow(it) }
    /** Would the running game take a load now? Some scenes refuse every load while you're in them
     *  (Monkey Island 2's coffin), as a load asks it (pt::engine::loadAllowed). */
    suspend fun canLoadNow(): Boolean = call { Native.canLoadNow(it) }
    suspend fun saveToSlot(slot: Int, name: String): Boolean = call { Native.saveToSlot(slot, name, it) }
    /** A save with its picture: the game screen at its own resolution (palette applied, no cursor or
     *  overlay), taken on the engine thread as the save is asked for, so it shows the moment the save
     *  holds. null when the save wasn't written; `picture` null when the screen couldn't be read (the
     *  save goes ahead without it). iOS: saveToSlot:name:pictured:. */
    suspend fun saveToSlotPictured(slot: Int, name: String): Pictured? =
        when (val r = call<Any?> { Native.saveToSlotPictured(slot, name, it) }) { null -> null; is Bitmap -> Pictured(r); else -> Pictured(null) }
    class Pictured(val picture: Bitmap?)
    suspend fun loadSlot(slot: Int, force: Boolean = false): Boolean = call { Native.loadSlot(slot, force, it) }
    suspend fun quicksaveToSlot(slot: Int, name: String): Boolean = call { Native.quicksaveToSlot(slot, name, it) }

    // MARK: Audio

    val isSpeechPlaying: Boolean get() = Native.speechPlaying()
    val isMusicPlaying: Boolean get() = Native.musicPlaying()
    val mixerStatus: String get() = Native.mixerStatus()
    /** Debug builds only (the app sets it from DevArgs, empty in a release): set before startGame,
     *  the dev launches' silence (DevArgs.muted). The engine's mixer is muted the moment the engine
     *  is up (the features probe's news, pt::engine::muteAll), over the ini's `mute=true` for an
     *  engine that never reads it. */
    var muteWhenUp: Boolean = false
        set(v) { field = v; Native.setMuteWhenUp(v) }

    // MARK: Game state

    val supportsState: Boolean get() = Native.supportsState()
    var bookValues: Map<String, String>? = null
        set(v) { field = v; Native.setBookValues(v.orEmpty().flatMap { listOf(it.key, it.value) }.toTypedArray()) }
    suspend fun captureState(): EngineState? = call { Native.captureState(false, -1, it) }
    suspend fun captureFullState(stringNumber: Int): EngineState? = call { Native.captureState(true, stringNumber, it) }
    suspend fun captureSentence(): String? = call<ByteArray?> { Native.captureSentence(it) }?.let(Native::game)
    suspend fun currentRoom(): Int = call { Native.currentRoom(it) }
    suspend fun captureRawVars(): List<Int>? = call<IntArray?> { Native.captureRawVars(it) }?.toList()

    // MARK: Driving the game and the lab (SCUMM only)

    fun act(verb: Int, objectA: Int, objectB: Int) = Native.act(verb, objectA, objectB)
    fun pressVerb(verbId: Int) = Native.pressVerb(verbId)
    fun gotoRoom(room: Int) = Native.gotoRoom(room)
    suspend fun sentencesPending(): Int = call { Native.sentencesPending(it) }
    suspend fun captureString(number: Int): ByteArray? = call { Native.captureString(number, it) }
    suspend fun captureActors(): String? = call<ByteArray?> { Native.captureActors(it) }?.let { String(it, Charsets.UTF_8) }
    fun setVar(v: Int, value: Int) = Native.setVar(v, value)
    fun setBit(bit: Int, value: Int) = Native.setBit(bit, value)
    fun setObjectState(obj: Int, state: Int) = Native.setObjectState(obj, state)
    fun setObjectOwner(obj: Int, owner: Int) = Native.setObjectOwner(obj, owner)
    fun giveObject(obj: Int, fromRoom: Int) = Native.giveObject(obj, fromRoom)
    suspend fun dumpObjectTable(): String? = call<ByteArray?> { Native.dumpObjectTable(it) }?.let(Native::game)

    private suspend fun <T> call(start: (Long) -> Unit): T = suspendCoroutine { c ->
        start(Native.token<T> { c.resume(it) })
    }
}
