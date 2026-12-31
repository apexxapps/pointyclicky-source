// Twin: ScummVMEngine.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.services.AppLog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.SoundSetting
import app.apexx.pointyclicky.models.SubtitlesSetting
import app.apexx.pointyclicky.engine.Button
import app.apexx.pointyclicky.engine.EngineState
import app.apexx.pointyclicky.engine.Key
import app.apexx.pointyclicky.engine.PTScummVM
import app.apexx.pointyclicky.engine.SaveInfo
import app.apexx.pointyclicky.engine.TouchState
import app.apexx.pointyclicky.hints.GameState
import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveHistory
import app.apexx.pointyclicky.services.MT32
import app.apexx.pointyclicky.services.ScummVMDetection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant

/** The real thing: a classic running inside ScummVM (the `:engine` module), driven by our
 *  TouchLayer. Every gesture ends up as a mouse move, a click or a key. The engine is the
 *  process's, never the play Activity's (Twin's mapping R2): this object only steers it. */
class ScummVMEngine(
    val game: Game, continuing: Int? = null, val copy: DetectedCopy? = null,
    /** The language to start in (ScummVM's code), for a copy that holds several, played in one
     *  chosen or preferred (Library.startLanguage); null starts the copy as it comes, as ever. */
    val language: String? = null,
) : GameEngine {
    override val nativeWidth = game.nativeWidth
    override val nativeHeight = game.nativeHeight

    override var exitCode by mutableStateOf<Int?>(null); private set

    /** Whether this instance started the session: only that one may end it. */
    private var started = false
    /** Which start this instance made (every start counts, whichever instance): only the engine
     *  that made the latest may pause or end the session. A play screen on its way out (a late
     *  pause from its leave-the-app save, a screen left behind) must never steer the game the
     *  next screen started (1 Dec 2026). */
    private var startNumber = 0
    private val ownsSession: Boolean get() = started && startNumber == latestStart
    /** Started a session another start has since replaced: it saves, loads, lists and pictures nothing more. */
    private val retired: Boolean get() = started && !ownsSession

    /** The save this start restores (at boot or once the game is up), null for a new game. */
    private val continuing: Int? = continuing

    /** The save this engine booted into, when the game's `continue` is at-boot and the save isn't cut
     *  short; null otherwise. Never booted into a save cut short (SaveFiles.cutShort): the game starts as
     *  it comes, and the Continue that follows is refused (PlaySession.load), which offers the save before. */
    override val bootSlot: Int? = if (game.continueMode == app.apexx.pointyclicky.models.ContinueMode.AtBoot &&
        continuing?.let { SaveFiles.cutShort(it, game) } != true) continuing else null

    private val vm = PTScummVM
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The bridge has this game's book values (captureState). */
    private var valuesNamed = false

    init { vm.nativeSize = Size(nativeWidth, nativeHeight) }

    /** Boots the game. Called once the surface has a size; safe to call again (the bridge
     *  refuses while a session is already running). */
    override fun start() {
        exitCode = null
        started = true
        latestStart += 1
        startNumber = latestStart
        GameAudio.playing(true)
        vm.nativeSize = Size(nativeWidth, nativeHeight)
        // ScummVM's own per-game language setting, as its launcher's would be (docs/LANGUAGES.md).
        // `-engine-log` (debug): the engine's debug(1) lines (Grim Mouse's moments) to scummvm.log.
        val log = if (BuildConfig.DEBUG && DevArgs.has("-engine-log")) listOf("-d1") else emptyList()
        vm.extraArgs = (listOfNotNull(game.renderer?.let { "--renderer=$it" }) + listOfNotNull(language?.let { "--language=$it" }) + log).ifEmpty { null }
        // Grim Mouse: Grim played by the trackpad is point-and-click, the pointer and buttons as
        // a mouse. Chosen at boot: a save carries the mode it was made in. No hover labels, ever.
        if (game.engineID == "grim") {
            val s = mutableMapOf("grim_mouse" to "true")
            if (DevArgs.has("-grimmousedebug")) s["grim_mouse_debug"] = "true"
            vm.extraSettings = s
        }
        // Subtitles off: speech alone, where the game has it (SubtitlesSetting; on while Speech is at Off).
        if (!SubtitlesSetting.shown) vm.extraSettings = (vm.extraSettings ?: emptyMap()) + ("subtitles" to "false")
        // The player's mixer, from the first sound (SoundSetting).
        vm.extraSettings = (vm.extraSettings ?: emptyMap()) + SoundSetting.ini
        // Silent dev launches (DevArgs.muted; never in a release, whose DevArgs are empty): ScummVM's own
        // master mute, from the first sound, and its mixer muted the moment the engine is up (an engine
        // may never read `mute`; PTScummVM.muteWhenUp).
        if (DevArgs.muted) vm.extraSettings = (vm.extraSettings ?: emptyMap()) + ("mute" to "true")
        vm.muteWhenUp = DevArgs.muted
        // `-vm-set key=value[,key=value]` (DEBUG: DevArgs is empty in a release): ScummVM settings of
        // this start alone. The type box's proof on a Sierra game is `originalsaveload=true`: Sierra's
        // own save screen, which ScummVM otherwise swaps for its own dialog (and the host shows none).
        for (pair in (DevArgs.value("-vm-set") ?: "").split(",")) {
            val kv = pair.split("=", limit = 2)
            if (kv.size == 2) vm.extraSettings = (vm.extraSettings ?: emptyMap()) + (kv[0] to kv[1])
        }
        // MT-32 sound from Setup, for a game whose music was arranged for it (MT32.status).
        vm.mt32Path = if (MT32.playsFromSetup(game, copy)) MT32.folder.path else null
        vm.bootSaveFile = bootSlot?.let { SaveFiles.files(game)[it]?.path }
        // A game that boots into its save loads it as it starts: the crash catch's marker first (CrashCatch).
        bootSlot?.let { app.apexx.pointyclicky.services.CrashCatch.loading(game, it, app.apexx.pointyclicky.services.CrashCatch.How.Continue) }
        vm.startGame(game.id, Paths.game(game).path, Paths.saves(game).path, bootSlot ?: -1) { code -> exitCode = code }
        app.apexx.pointyclicky.services.LastSession.began(game.id, continuing)   // cleared as the play screen goes; still there next launch, the run ended in play
        DevArgs.value("-mouse-steps")?.let { steps -> scope.launch { runMouseSteps(steps) } }
        if (DevArgs.has("-steps-live")) scope.launch { LiveSteps.follow("live-mouse.txt") { runMouseSteps(it) } }
        // Look for the connected TV while a game is up (the pause menu's TV button); with none
        // connected it touches no network (TVCast.start; docs/tv/POC.md).
        TVCast.start()
    }

    /** `-mouse-steps "wait:30 key:27 press:286 move:320/300 click:320/300 tap:320/300 skiptest:20 dbl:320/300 right:320/300 save:20 load:20 subs:0"`:
     *  the iOS rig's pointer script, for proving a pointer game without a finger. Keys are ScummVM's
     *  codes; `press` goes through ScummVM's key mapper, `key` past it. */
    private suspend fun runMouseSteps(steps: String) {
        fun point(a: String) = a.split("/").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 2 }?.let { PointF(it[0], it[1]) }
        /** The character a key code types: its own, ScummVM's for F1...F12 (282...293; Common::ASCII_F1 = 315), else none. */
        fun typed(code: Int) = if (code < 256) code else if (code in Key.F1..Key.F1 + 11) code + (Key.ASCII_F1 - Key.F1) else 0
        for (step in steps.split(" ")) {
            val parts = step.split(":", limit = 2); val arg = parts.getOrElse(1) { "" }
            when (parts[0]) {
                "wait" -> delay(((arg.toDoubleOrNull() ?: 1.0) * 1000).toLong())
                "move" -> point(arg)?.let(::hover)
                "click" -> point(arg)?.let { hover(it); delay(100); click(PointerButton.Left, it) }
                // tap:x/y, a one-finger tap as TouchLayer sends it (a line being said is skipped)
                "tap" -> point(arg)?.let {
                    hover(it); delay(100)
                    val state = touchState()
                    AppLog.note("mouse-steps", "tap $arg ${if (state and TouchState.TALKING != 0) "skips a line" else "clicks"}")
                    tap(it, state)
                }
                // skiptest:<secs>[/0]: when a line is up, tap once (/0: don't); log how long until the look says it's gone
                "skiptest" -> {
                    val parts = arg.split("/"); val tapIt = parts.size < 2 || parts[1] != "0"
                    val until = System.currentTimeMillis() + (((parts.firstOrNull()?.toDoubleOrNull()) ?: 20.0) * 1000).toLong()
                    fun talking(s: Int) = s and TouchState.TALKING != 0
                    while (System.currentTimeMillis() < until && !talking(touchState())) delay(50)
                    if (!talking(touchState())) AppLog.note("mouse-steps", "skiptest no line came")
                    else {
                        val seen = System.currentTimeMillis()
                        delay(300)
                        if (tapIt) tap(PointF(1f, 1f), touchState())
                        while (talking(touchState()) && System.currentTimeMillis() - seen < 20_000) delay(50)
                        AppLog.note("mouse-steps", "skiptest ${if (tapIt) "tapped" else "untouched"}: the line up for ${System.currentTimeMillis() - seen} ms")
                    }
                }
                "right" -> point(arg)?.let { hover(it); delay(100); click(PointerButton.Right, it) }
                "dbl" -> point(arg)?.let { hover(it); delay(100); click(PointerButton.Left, it); delay(180); click(PointerButton.Left, it) }
                // press:<code>, through the backend as Skip's Escape goes: ScummVM's key mapper sees it (Steel
                // Sky's and Discworld's F5 are mapped actions, which `key`, an event of the event manager's own, never reaches)
                "press" -> arg.toIntOrNull()?.let { c -> vm.sendKey(c, typed(c)) }
                "key" -> arg.toIntOrNull()?.let { c -> vm.key(c, typed(c), true); delay(80); vm.key(c, typed(c), false) }
                "save" -> AppLog.note("mouse-steps", "save $arg ${if (vm.saveToSlot(arg.toIntOrNull() ?: 20, "mouse-steps")) "ok" else "refused"}")
                "load" -> AppLog.note("mouse-steps", "load $arg ${if (vm.loadSlot(arg.toIntOrNull() ?: 20, true)) "ok" else "refused"}")
                // subs:1 / subs:0, as the Settings' Subtitles tickbox does
                "subs" -> { SubtitlesSetting.on = arg == "1"; setSubtitles(arg == "1"); AppLog.note("mouse-steps", "subtitles $arg") }
                else -> AppLog.note("mouse-steps", "unknown step $step")
            }
        }
        AppLog.note("mouse-steps", "done")
    }

    // MARK: GameEngine

    override fun hover(at: PointF) = vm.moveTo(at.x.toInt(), at.y.toInt())

    override fun click(button: PointerButton, at: PointF) {
        val b = if (button == PointerButton.Left) Button.LEFT else Button.RIGHT
        vm.button(b, true, at.x.toInt(), at.y.toInt())
        // Engines poll; a same-frame press and release can be missed. ScummVM's own tap handler
        // leaves 50 ms between the two; we leave a little more (`tapHold`).
        val hold = tapHold(game.id)
        scope.launch { delay(hold); vm.button(b, false, at.x.toInt(), at.y.toInt()) }
    }

    override fun press(button: PointerButton, down: Boolean, at: PointF) =
        vm.button(if (button == PointerButton.Left) Button.LEFT else Button.RIGHT, down, at.x.toInt(), at.y.toInt())

    override fun key(code: Int, ascii: Int, down: Boolean, modifiers: Int) = vm.key(code, ascii, down, modifiers)

    override fun releaseKeys() = vm.releaseAllKeys()

    override suspend fun touchState(): Int = vm.touchState()

    override fun skipLine() = vm.skipLine()

    override val hasCoat: Boolean get() = game.engineID == "grim"

    override fun grimPutAway() { if (game.engineID == "grim") vm.sendKey(112, 112) }   // P

    override val canSkip: Boolean get() = game.skipAllowed
    override fun skip() { if (canSkip) vm.keyEscape() }
    override fun pause(paused: Boolean) { if (ownsSession) vm.pause(paused) }
    /** The game's pointer hidden (fight mode) or shown again. */
    override fun setCursorHidden(hidden: Boolean) = vm.setCursorHidden(hidden)

    override fun setSubtitles(on: Boolean) { if (ownsSession) vm.setSubtitles(on) }

    override fun applySound() {
        if (!ownsSession) return
        vm.setVolumes(SoundSetting.volume(SoundSetting.Channel.Music), SoundSetting.volume(SoundSetting.Channel.Speech), SoundSetting.volume(SoundSetting.Channel.Effects))
        vm.setSubtitles(SubtitlesSetting.shown)
    }

    /** The current frame (palette applied), e.g. for a save thumbnail. Nothing once retired: the
     *  session may be another game's by now (as `listSaves`). */
    override suspend fun screenshot(): Bitmap? = if (retired) null else vm.captureScreenshot()

    // MARK: Game state for hints

    override val supportsState: Boolean get() = vm.supportsState
    override suspend fun currentRoom(): Int = vm.currentRoom()

    /** One trip to the engine thread: the state and every variable, bit, object state and owner
     *  the book's finish conditions name, from one frame. */
    override suspend fun captureState(): GameState? {
        if (!valuesNamed) { vm.bookValues = HintBook.load(game.id)?.probe ?: emptyMap(); valuesNamed = true }
        val st = vm.captureFullState(game.awardString ?: -1) ?: return null
        return gameState(st)
    }

    override suspend fun currentSentence(): String? = vm.captureSentence()

    // MARK: Saves: the engine's own slots, laid out by SaveFiles, our UI.

    override val supportsSaves: Boolean get() = !retired && vm.supportsSaves
    override var onGameAsked: ((save: Boolean) -> Unit)?
        get() = vm.gameAskedHandler
        set(v) { vm.gameAskedHandler = v }
    override val maxSaveSlot: Int get() = vm.maximumSaveSlot
    override val featuresKnown: Boolean get() = vm.featuresKnown

    /** The running game's saves; none once retired (a different game's engine would answer). */
    override suspend fun listSaves(): List<EngineSave> = if (retired) emptyList() else vm.listSaves().map(::engineSave)
    override suspend fun canSaveNow(): Boolean = !retired && vm.canSaveNow()
    override suspend fun canLoadNow(): Boolean = !retired && vm.canLoadNow()

    override suspend fun save(slot: Int, name: String): SaveWritten? {
        if (retired) return null
        SaveHistory.keep(slot, game)       // whatever was in the slot is never just gone
        return vm.saveToSlotPictured(slot, name)?.let { SaveWritten(it.picture) }
    }

    override suspend fun load(slot: Int, force: Boolean): Boolean = !retired && vm.loadSlot(slot, force)

    /** The play screen is gone: end the session so the next one can start. Only the instance
     *  that started it may do so. */
    override fun end() {
        if (!ownsSession) return
        started = false
        vm.quit()
        GameAudio.playing(false)
        TVCast.gameEnded()          // a cast ends with the game (docs/tv/POC.md)
    }

    companion object {
        /** How long a tap holds the button down, in ms: 60 for every game but one. Full Throttle's road
         *  fights (INSANE) read the button as it is right then (scumm/input.cpp, GID_FT with INSANE
         *  active: the event manager's button state), once a frame at 12 frames a second (83 ms;
         *  insane.cpp processMouse), so a 60 ms tap could fall between two frames and the punch be lost.
         *  100 ms always spans a frame; a click still never opens the coin, which waits for the button
         *  held through `delay(Var[306])`, 8 jiffies (133 ms; FT's g22 and g31). */
        fun tapHold(gameID: String): Long = if (gameID == "ft") 100L else 60L

        private var latestStart = 0

        /** Once at launch: the engine's whole filesystem is the app's own storage (Paths'
         *  root, iOS's PTScummVM.filesRoot), and the two services that ask ScummVM between
         *  games (detection, a game's saves with nothing running) are told where it is. */
        fun install(context: Context) {
            PTScummVM.init(context, Paths.appSupport.path)
            ScummVMDetection.detector = { PTScummVM.detectGamesIn(it) }
            ScummVMDetection.busy = { PTScummVM.isRunning }
            Library.listSaves = ::listSaves
        }

        /** A game's saves as its engine lists them, with no game running: names and pictures
         *  for saves that arrived from elsewhere. Empty while any game plays. */
        suspend fun listSaves(game: Game): List<EngineSave> =
            PTScummVM.listSavesForGame(game.id, Paths.saves(game).path).map(::engineSave)

        private fun engineSave(info: SaveInfo) =
            EngineSave(info.slot, info.name, info.date?.let(Instant::ofEpochMilli), info.playTime, info.thumbnail)

        /** Object rects come in room coordinates; the camera says which 320 of them are on screen. */
        fun gameState(st: EngineState): GameState {
            val cameraX = (st.vars["cameraX"] ?: 160).toFloat()
            val left = cameraX - 160
            return GameState(
                room = st.room, roomName = st.roomName,
                objects = st.objects.map { o ->
                    GameState.Object(o.id, o.name, o.rect?.let { RectF(it).apply { offset(-left, 0f) } }, o.state)
                },
                inventory = st.inventory, inventoryIds = st.inventoryIds, recentText = st.recentText, sentence = st.sentence,
                inCutscene = st.inCutscene,
                vars = st.vars,
                raw = st.rawVars ?: emptyList(), bits = st.bits ?: ByteArray(0), objectStates = st.objectStates ?: ByteArray(0),
                owners = st.owners ?: ByteArray(0), awards = st.stringBytes ?: ByteArray(0),
            )
        }
    }
}

/** `-steps-live` (DEBUG: DevArgs is empty in a release; iOS's `LiveSteps`, ScummVMEngine+DevTests.swift):
 *  a game steered while it runs, a step at a time, for a screen whose next move depends on what it
 *  shows (a quiz, a hero's sheet). Each line written to the dev mailbox's live-mouse.txt
 *  (Paths.documents) is run as `-mouse-steps` (above), each line of live-type.txt as `-type-steps`
 *  (Typing.kt; there `quicksave`, `quickload`, `pause` and `tray` press those buttons, PlayView).
 *  A file is taken when it is read, and "done <file>" is logged (tag `live`) when its lines have run. */
object LiveSteps {
    suspend fun follow(name: String, run: suspend (String) -> Unit) {
        val file = File(Paths.documents, name)
        while (currentCoroutineContext().isActive) {
            runCatching { file.readText() }.getOrNull()?.let { text ->
                file.delete()
                for (line in text.split("\n")) if (line.isNotBlank()) run(line.trim())
                AppLog.note("live", "done $name")
            }
            delay(300)
        }
    }
}
