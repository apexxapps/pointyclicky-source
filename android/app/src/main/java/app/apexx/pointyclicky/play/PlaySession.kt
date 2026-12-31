// Twin: PlaySession.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.services.CrashCatch
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.hints.GameState
import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.hints.HintMatcher
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.hints.NudgeAI
import app.apexx.pointyclicky.hints.Recorder
import app.apexx.pointyclicky.models.ContinueMode
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.Stopwatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Owns one play screen's engine, journal and hints, and the two things every part of the screen
 *  must agree on: whether the game is paused, and how a save or load is done. Process-wide while
 *  the game runs (PlayHost), never the Activity's (Twin's mapping R2). */
class PlaySession(
    val game: Game, val slot: Int?, val copy: DetectedCopy? = null,
    /** The language the game is played in here (Library.language): what NudgeAI answers in. */
    val language: GameLanguage = GameLanguage.english,
    /** And the start's word for it, for a copy that holds several (Library.startLanguage). */
    val startLanguage: String? = null,
) {
    val engine: GameEngine by lazy { EngineFactory.make(game, slot, copy, startLanguage) }
    // Continue picks the journal up where it was; a fresh start wipes it.
    val recorder: Recorder by lazy { Recorder.live(game.id, fresh = slot == null) }
    val hints: HintMatcher? by lazy { HintBook.load(game.id)?.let { HintMatcher(it, recorder, otherLanguage = language != GameLanguage.english) } }
    val nudgeAI by lazy { NudgeAI(language) }
    /** Rewind's very beginning, confirmed in play (Start again): once the screen has gone, the shelf
     *  starts the game from the top (iOS's PlayView `startAgain`, RootView's Flag). */
    var startAgain = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // MARK: Play time

    /** Time played not yet banked in the library. Only playing counts: the clock stops while
     *  paused and starts again on resume (15 Nov 2026). */
    private val clock = Stopwatch()
    /** Opened at: a save written after this, with no journal of its own yet, was made in this
     *  session from the game's own menu. */
    private val opened = System.currentTimeMillis()
    /** An app save is being written (its journal follows in `write`). */
    private var writing = false

    /** Adds this session's time to the library (quit, leaving the app, an engine stop), and to
     *  this playthrough's clock. */
    fun bankTime(library: Library) {
        library.recordSession(game, clock.elapsed)
        clock.reset()
        recorder.bankRun()
    }

    // MARK: Calm (every save waits for it)

    /** One rule for every save (9 Nov 2026): is the game calm right now (the engine says
     *  it can save)? Then save at once. If not, wait until it is, then save. */
    private var calm = false
    fun noteCanSave(can: Boolean) { calm = can }
    val isCalm: Boolean get() = calm

    /** Calm now? True at once. Otherwise asks again twice a second, up to `maxWait` seconds. */
    suspend fun waitForCalm(maxWait: Double): Boolean {
        val start = System.nanoTime()
        while (true) {
            noteCanSave(engine.canSaveNow())
            if (isCalm) return true
            if ((System.nanoTime() - start) / 1e9 >= maxWait) return false
            delay(500)
        }
    }

    /** Would the game take a load? At once, else asked again twice a second, up to `maxWait`
     *  seconds (a passing cutscene switches loading off for a moment; a scene that holds, for good). */
    suspend fun waitForLoad(maxWait: Double): Boolean {
        val start = System.nanoTime()
        while (true) {
            if (engine.canLoadNow()) return true
            if ((System.nanoTime() - start) / 1e9 >= maxWait) return false
            delay(500)
        }
    }

    // MARK: Pause

    /** The player's pause: a menu, a sheet or the hint screen is up, or the app has left the
     *  front. The engine itself is paused only here. */
    var paused by mutableStateOf(false); private set
    /** Work that needs the engine running under a pause. */
    private var holds = 0

    /** The engine is held still: paused, and nothing needs it running. */
    private var held = false
    /** When it was last let go (nanoTime). */
    private var letGo = System.nanoTime()

    private fun apply() {
        val hold = paused && holds == 0
        if (held && !hold) { letGo = System.nanoTime(); hints?.letGo() }
        held = hold
        engine.pause(hold)
    }

    /** Seconds since `start` (nanoTime) as a game coming up counts them (the boot card's limits, a
     *  Continue's readings): only while the game runs, from nothing again once it's let go. The app
     *  left as a game came up held the game and not the clocks, and the player came back to
     *  "Couldn't open that save" (21 Dec 2026). */
    fun ran(start: Long): Double = if (held) 0.0 else (System.nanoTime() - maxOf(start, letGo)) / 1e9

    /** Waits until the game is let go; false if the work was cancelled first (the screen went), as
     *  iOS's: the load then ends there, never as a save that didn't open. */
    private suspend fun letGoes(): Boolean {
        while (held) try { delay(100) } catch (_: CancellationException) { return false }
        return true
    }

    /** Held keys go first: Manny never walks on under a menu or while the app is away. */
    fun pause() { engine.releaseKeys(); paused = true; clock.stop(); recorder.clock(false); apply() }
    fun resume() { paused = false; clock.start(); recorder.clock(true); apply() }

    /** Runs `work` with the engine awake, whatever the pause says, then puts it back. */
    suspend fun <T> running(work: suspend () -> T): T {
        holds += 1; apply()
        try { return work() } finally { holds -= 1; apply() }
    }

    /** Pauses for the player at once, but lets the engine finish `work` first. */
    fun pause(after: suspend () -> Unit) {
        holds += 1
        pause()
        scope.launch { try { after() } finally { holds -= 1; apply() } }
    }

    sealed class SaveResult {
        data class Saved(val slot: Int) : SaveResult()
        /** Never calm within the wait: nothing written. */
        data object NotCalm : SaveResult()
        /** A kept moment with nowhere to go: the player's own kept moments fill every kept slot
         *  (seams make room for themselves: Library.makeKeptRoom). */
        data object NoRoom : SaveResult()
        /** Calm, but the engine refused (or the app saves only from the game's own menu). */
        data object Failed : SaveResult()
    }

    /** Every save goes this way: quicksave, a kept moment, the autosaves. The calm rule; then the
     *  slot (the next of the kind's five, or a kept slot: Library.makeKeptRoom; a seam first lets
     *  the oldest of five go), the name, the save, and the tidy of older saves of its kind. */
    suspend fun save(kind: SaveFiles.Kind, wait: Double, library: Library, name: String? = null, seam: Boolean = false,
                     settling: () -> Unit = {}): SaveResult {
        // A game that saves from its own menu is never saved by the app, not even an autosave.
        if (library.savesInOwnMenu(game)) return SaveResult.Failed
        val calmNow = engine.canSaveNow()
        noteCanSave(calmNow)
        if (!calmNow) {
            if (wait <= 0) return SaveResult.NotCalm
            settling()
            if (!waitForCalm(wait)) return SaveResult.NotCalm
        }
        if (seam) library.makeSeamRoom(game)
        val slot = (if (kind == SaveFiles.Kind.Kept) library.makeKeptRoom(game) else library.nextSlot(kind, game))
            ?: return if (kind == SaveFiles.Kind.Kept) SaveResult.NoRoom else SaveResult.Failed
        val named = name ?: when (kind) {
            // Plain ASCII, as the bridge keeps every name (pt_host's plainName): "Quicksave - Phone - 9:41 pm".
            SaveFiles.Kind.Quick -> "${SaveFiles.QUICK_NAME} - $DEVICE - ${LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                .replace('\u202F', ' ').replace('\u00A0', ' ')}"
            SaveFiles.Kind.Kept -> SaveFiles.KEPT_NAME
            SaveFiles.Kind.Auto -> SaveFiles.AUTO_NAME
        }
        if (!write(slot, named, library, seam)) return SaveResult.Failed
        library.tidy(kind, game)
        return SaveResult.Saved(slot)
    }

    /** Before a rewind in play: where you are, saved as a kept moment marked as the seam ("Before
     *  you went back"), so the rewind can be taken back. Anything but `Saved` (a cutscene that won't
     *  settle, the player's own kept moments in every slot) means: don't rewind. */
    suspend fun keepPlace(library: Library): SaveResult =
        save(SaveFiles.Kind.Kept, wait = 10.0, library = library, name = SaveFiles.SEAM_NAME, seam = true)

    sealed class RewindResult {
        /** Back at the moment; where you were is the seam's slot. */
        data class Rewound(val seam: Int) : RewindResult()
        /** Where you are couldn't be saved (a cutscene, the engine refused): nothing loaded. */
        data object NotCalm : RewindResult()
        /** No kept slot for where you are (the player's own moments fill them): nothing loaded. */
        data object NoRoom : RewindResult()
        /** The scene refuses every load while you're in it (Monkey Island 2's coffin): nothing
         *  kept, nothing loaded; once you've moved on it works again. */
        data object SceneHolds : RewindResult()
        /** Kept, but the moment wouldn't open. */
        data object Failed : RewindResult()
    }

    /** Every rewind in play goes this way (RewindSheet, the rewind proof): first, would the game
     *  take a load here at all (a scene that refuses every load keeps nothing: a seam made there
     *  couldn't be gone back to from it either); then where you are kept (keepPlace); only then the
     *  moment loaded. */
    suspend fun rewind(slot: Int, library: Library): RewindResult = running {
        if (!waitForLoad(10.0)) return@running RewindResult.SceneHolds
        when (val kept = keepPlace(library)) {
            is SaveResult.Saved -> if (load(slot, how = CrashCatch.How.Rewind, library = library)) RewindResult.Rewound(kept.slot) else RewindResult.Failed
            SaveResult.NoRoom -> RewindResult.NoRoom
            SaveResult.NotCalm, SaveResult.Failed -> RewindResult.NotCalm
        }
    }

    /** The write itself. The bridge answers once the file is on disk, so the rest follows at
     *  once: the picture, the journal copied beside the save, then the library's list. */
    private suspend fun write(slot: Int, name: String, library: Library, seam: Boolean = false): Boolean {
        writing = true
        try {
            val written = engine.save(slot, name) ?: return false
            library.noteName(name, slot, game)
            // The save's picture: the game screen at its own resolution, taken as the save was made
            // (sharper than an engine's half-size thumbnail, and there for engines that keep none).
            // None read: the slot's old picture goes (it showed the save before) and the engine's
            // thumbnail stands in (syncSaves).
            val to = SaveFiles.picture(slot, game)
            withContext(Dispatchers.IO) {
                val image = written.picture
                if (image != null) {
                    Paths.saves(game).mkdirs()
                    val temp = File(to.parentFile, ".copy-" + to.name)
                    runCatching { temp.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; temp.renameTo(to) }
                } else to.delete()
            }
            library.journalSaved(game, slot, recorder.runNow(), seam)
            if (engine.supportsSaves) library.syncSaves(game, engine.listSaves())
            return true
        } finally { writing = false }
    }

    /** A save the game wrote from its own menu (no app save, so no journal copied): seen on the
     *  play screen's two-second watch, it gets the live journal now. */
    fun noteOwnSaves(library: Library) {
        if (writing) return
        val root = Paths.root(game)
        for ((s, file) in SaveFiles.files(game)) {
            val written = file.lastModified()
            if (written <= opened) continue
            val journal = File(root, SaveFiles.journal(s))
            if (journal.exists() && journal.lastModified() >= written - 2000) continue
            AppLog.note("saves", "${game.id} slot $s was saved from the game's own menu; its journal follows")
            library.journalSaved(game, s, recorder.runNow())
        }
    }

    /** Every load goes this way (Continue, quickload, Rewind): the save's journal becomes the
     *  live one; a save without one starts the journal again. `verify` (Continue) also waits for
     *  the scene to change, since a load can be accepted and still not take. Watched by the crash
     *  catch (CrashCatch): its marker before, gone once the game has run `CrashCatch.SETTLE_MS` after
     *  a load that took (or the player holds it first), at once after one refused. `how` is the
     *  report's word for it (a Continue when verified, else a load). A save cut short (SaveFiles.cutShort)
     *  is refused before any of it: the engine never sees it. */
    suspend fun load(slot: Int, force: Boolean = false, verify: Boolean = false, how: CrashCatch.How? = null, library: Library): Boolean {
        // A save cut short is never handed to the engine (SaveFiles.cutShort): refused, as a load the game turned down.
        if (withContext(Dispatchers.IO) { SaveFiles.cutShort(slot, game) }) {
            AppLog.note("saves", "${game.id} slot $slot is cut short (its file doesn't read to its end); not loaded")
            return false
        }
        val booted = engine.bootSlot == slot && force
        // A game that booted into its save wrote its marker as it started (ScummVMEngine.start).
        val watch = if (booted) CrashCatch.current(game, slot) else CrashCatch.loading(game, slot, how ?: if (verify) CrashCatch.How.Continue else CrashCatch.How.Load)
        val ok = try { loadNow(slot, force, verify, library) } catch (e: CancellationException) { watch?.let(CrashCatch::clear); throw e }
        if (watch != null) { if (ok) settle(watch) else CrashCatch.clear(watch) }
        return ok
    }

    /** The honest "loaded and running": the game's own running time (`ran`: never while held under a
     *  pause or the app away) past `CrashCatch.SETTLE_MS` since the load took, or the player holding the
     *  game first (a pause, THE STORY SO FAR, leaving the app: the engine ran the load fine, and a marker
     *  kept past that would ask falsely after Android ends the app in the background). The screen gone
     *  first: done too (iOS's weak self; here, the session no longer the one in play). Judged from the
     *  moment the load took (`CrashCatch.Settling`): THE STORY SO FAR, up straight after a Continue, holds a
     *  game that never ran free, and that hold counts (27 Dec 2026: Steel Sky asked falsely). */
    private fun settle(watch: CrashCatch.Marker) {
        val from = System.nanoTime(); val heldAsItTook = held
        AppWork.launch("crash catch settle") {
            val settling = CrashCatch.Settling(heldAsItTook)
            while (PlayHost.session === this@PlaySession && !settling.done(held, (ran(from) * 1000).toLong())) delay(250)
            CrashCatch.clear(watch)
        }
    }

    private suspend fun loadNow(slot: Int, force: Boolean, verify: Boolean, library: Library): Boolean {
        // An engine that booted straight into this save (Steel Sky) has loaded it already.
        if (engine.bootSlot == slot && force) {
            if (library.journalLoaded(game, slot)) recorder.reload() else recorder.reset(fromStart = false)
            return true
        }
        // A Continue under a pause (the app left as the game came up) waits for the player.
        if (verify && game.continueMode == ContinueMode.AfterSkip) {
            repeat(2) { if (!letGoes()) return false; engine.skip(); delay(1500) }
        }
        if (verify && !letGoes()) return false
        // Every reading bounded (BoundedRead), so a Continue is truly never past the boot card's limit.
        val read = BoundedRead<GameState?>()
        suspend fun room(): Int? = read.answer(READ_LIMIT) { engine.captureState() }?.value?.room
        val before = if (verify) room() ?: -1 else -1
        var ok = engine.load(slot, force)
        // Simon the Sorcerer refuses a load during its intro and cutscenes: Skip and ask again.
        var tries = 0
        while (!ok && verify && game.continueMode == ContinueMode.WhenAllowed && tries < 10) {
            if (!letGoes()) return false
            tries += 1
            engine.skip()
            delay(2500)
            ok = engine.load(slot)
        }
        if (!ok) return false
        if (verify && engine.supportsState) {
            val saved = Journal.load(game.id, slot)?.lastRoom ?: -1
            val asked = System.nanoTime()
            // Judged by SCENE_READINGS answers, not by the clock: six seconds on a phone that answers
            // at once, longer on one so busy that a load which took hasn't shown yet (never past the
            // boot card's limit). Only the running game's count, from the first again once it's let go (`ran`).
            // A read that doesn't answer within READ_LIMIT counts as a reading.
            var moved = false
            var readings = 0
            while (!moved && readings < SCENE_READINGS && ran(asked) * 1000 < BOOT_LIMIT) {
                if (held) { if (!letGoes()) return false; readings = 0 }
                readings += 1
                delay(250)
                val room = room()
                if (room != null && room > 0 && (room != before || (room == saved && ran(asked) > 1))) moved = true
            }
            if (!moved) return false
        }
        if (library.journalLoaded(game, slot)) recorder.reload() else recorder.reset(fromStart = false)
        return true
    }

    /** Waits, with the game running, until its picture has settled (PictureSettle): before a hold that
     *  would freeze it, as THE STORY SO FAR's after a Continue. A reading every tenth of a second. */
    suspend fun pictureSettles() {
        val from = System.nanoTime()
        val settle = PictureSettle()
        val seen = ArrayList<String>()
        while (ran(from) * 1000 < PictureSettle.LIMIT_MS) {
            if (!letGoes()) break                       // held (a sheet, the app away): no readings till it runs
            val b = engine.screenshot()?.let(::brightness)
            seen += b?.let { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: "none"
            if (settle.settled(b)) break
            delay(100)
        }
        AppLog.note("play", "the picture settled after ${seen.size} readings (${seen.joinToString(" ")})")
    }

    /** A frame's mean brightness (0...1), read from a small copy of it. */
    private fun brightness(image: Bitmap): Double? = runCatching {
        val w = 32; val h = 20
        val small = Bitmap.createScaledBitmap(image, w, h, true)
        val rgb = IntArray(w * h)
        small.getPixels(rgb, 0, w, 0, 0, w, h)
        var sum = 0L
        for (c in rgb) sum += 299L * ((c shr 16) and 0xff) + 587L * ((c shr 8) and 0xff) + 114L * (c and 0xff)
        sum.toDouble() / (w * h * 255 * 1000).toDouble()
    }.getOrNull()

    companion object {
        /** iOS names a quicksave with UIDevice's model ("iPhone"); the Android twin says "Phone". */
        const val DEVICE = "Phone"
        /** How many readings, a quarter of a second apart, a Continue's scene has to change in. */
        private const val SCENE_READINGS = 24
        /** The longest a game coming up is waited on, in running time (`ran`), ms: the boot card, a
         *  Continue's readings. A first start after an update unpacks the engine's data, and a game with
         *  MT-32 music loads its ROMs first. */
        const val BOOT_LIMIT = 40_000L
        /** The longest one state read is waited on (BoundedRead), ms: the boot card's (its fallback timer
         *  then counts on), a Continue's (a miss is a reading), the hint panel's (it shows what it has). */
        const val READ_LIMIT = 2_000L
    }
}

/** A picture coming in after a load. Many engines fade a room in from black by its palette once the
 *  room is set (Queen's palFadeIn, about a third of a second), so `load` sees the scene change while
 *  the screen is still black, and a hold at that moment froze the fade there: THE STORY SO FAR over a
 *  black Flight of the Amazon Queen (29 Dec 2026). Settled once the picture is lit and has stopped
 *  brightening; judged from the frame itself (palette applied), so it holds for every engine. Pure:
 *  JUnit PictureSettleTest runs iOS's -sync-test cases. */
class PictureSettle {
    private var last: Double? = null

    /** One reading (null: the engine gave no picture, so nothing to wait for); true once settled. */
    fun settled(brightness: Double?): Boolean {
        val b = brightness ?: return true
        val before = last
        last = b
        if (b < LIT || before == null) return false
        return b <= before * (1 + RISING) + 0.002
    }

    companion object {
        /** Mean brightness (0...1) under which the picture is still black. */
        const val LIT = 0.02
        /** Brighter than the reading before by more than this: still coming in (a share of it, and a
         *  little over for a nearly black room), not a sprite moving. */
        const val RISING = 0.02
        /** The longest it's waited on, in the game's running time, ms: a scene truly black (a cutscene's) is held anyway. */
        const val LIMIT_MS = 3_000L
    }
}
