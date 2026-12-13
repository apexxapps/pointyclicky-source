// Twin: PlayView.swift, PlayView+Shot.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.app.AppWork
import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.Shot
import app.apexx.pointyclicky.components.BackdropSteps
import app.apexx.pointyclicky.components.SubtitlesBox
import app.apexx.pointyclicky.models.BackdropSetting
import app.apexx.pointyclicky.models.SubtitlesSetting
import app.apexx.pointyclicky.components.HUDButton
import app.apexx.pointyclicky.components.PlayButton
import app.apexx.pointyclicky.components.PlayButtons
import app.apexx.pointyclicky.components.GlassLabel
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.TypeBox
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.PixelToast
import app.apexx.pointyclicky.components.ProgressLine
import app.apexx.pointyclicky.components.ProgressStyle
import app.apexx.pointyclicky.components.devicePixels
import app.apexx.pointyclicky.components.reduceMotion
import app.apexx.pointyclicky.design.CRTOverlay
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelScale
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Theme
import app.apexx.pointyclicky.design.gutterInset
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.components.RewindWords
import app.apexx.pointyclicky.design.pixelGlow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.engine.EngineSurface
import app.apexx.pointyclicky.engine.PTScummVM
import app.apexx.pointyclicky.hints.GameState
import app.apexx.pointyclicky.hints.HintMatcher
import app.apexx.pointyclicky.hints.HintSheet
import app.apexx.pointyclicky.hints.Progress
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.SaveFiles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Full-screen play. The game surface fills the screen's height in the middle, scaled to fit and drawn sharp (PixelScale.fill, .sharp;
 *  any phone, any game resolution); around it the screen glows with the colours of the scene
 *  itself, so each game feels like it owns the phone rather than sitting in a window.
 *
 *  Corners: pause (top-left), the actions tray (top-right: quicksave, quickload, skip, the type
 *  box), the controls guide (bottom-left, unless hidden from the guide itself), hints (bottom-right, on games
 *  with a walkthrough). Saving (SaveFiles): Quicksave and Quickload in the tray; Save this moment
 *  and Rewind in the pause menu; autosaves behind the scenes on entering a new room, on quitting
 *  and on leaving the app. Android's Back opens the pause menu and Back again resumes; it never
 *  leaves the game (android/DECISIONS.md Q10), and the screen's sides stay the trackpad's. */
@Composable
fun PlayView(session: PlaySession, portraitHeld: Boolean, dismiss: () -> Unit) {
    val library = LocalLibrary.current
    val game = session.game
    val engine = session.engine
    val hints = session.hints
    val theme = remember(game.id) { Theme.forGame(game) }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val still = reduceMotion()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var booted by remember { mutableStateOf(false) }            // card done and the engine drawing the game
    var continuing by remember { mutableStateOf(false) }        // Continue is still opening the save: the card stays up
    var cardDone by remember { mutableStateOf(false) }
    var engineUp by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var showActions by remember { mutableStateOf(false) }
    // The type box is open (the tray's Type): our keyboard and field over the game, which runs on
    // underneath and hears only what Send and Clear send.
    var typist by remember { mutableStateOf<Typist?>(null) }
    var rewinding by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(false) }
    var guideResumes by remember { mutableStateOf(false) }
    var controlsButton by remember { mutableStateOf(ControlsGuide.showButton) }
    var stuckFor by remember { mutableIntStateOf(0) }
    var progressMark by remember { mutableStateOf("") }
    var ambient by remember { mutableStateOf<Bitmap?>(null) }
    var showHints by remember { mutableStateOf(false) }
    var resumeOK by remember { mutableStateOf(true) }
    var failedSlot by remember { mutableStateOf<Int?>(null) }
    var stoppedEarly by remember { mutableStateOf<Boolean?>(null) }
    // It stopped because ScummVM found no such game in the game's folder (PTScummVM.NO_GAME): where
    // its own launcher would have opened, the player is told what to do instead.
    var noGame by remember { mutableStateOf(false) }
    // The engine never answered while the card was up (the studio's Pixel, 1 Dec 2026: a start that
    // waited for ever on a session that never ended). The card never waits for ever: after
    // BOOT_LIMIT it says so plainly, with a way back.
    var stuckAtBoot by remember { mutableStateOf(false) }
    // The play screen has been dismissed (once only: leaving's deadline may race its save).
    var left by remember { mutableStateOf(false) }
    var quitting by remember { mutableStateOf(false) }
    var unloading by remember { mutableStateOf(1.0) }
    var lastAutosave by remember { mutableStateOf(0L) }
    var roomSeen by remember { mutableStateOf<Int?>(null) }
    var roomCheckpointDue by remember { mutableStateOf(false) }
    val stuckAfter = remember { DevArgs.value("-stuck-after")?.toIntOrNull() ?: 300 }
    val stuck = hints != null && stuckFor >= stuckAfter

    fun say(text: String, good: Boolean) {
        Log.i("notice", text)
        notice = Notice(text, if (good) "check" else "close", good)
        view.performHapticFeedback(if (good) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
    }

    /** A save came in: autosaves may run again, and the room it lands in is where you are. */
    fun loadedSave() { resumeOK = true; roomSeen = null; roomCheckpointDue = false; session.noteCanSave(false) }

    /** The next of the five rotating autosaves: never twice within `minGap` seconds. */
    suspend fun autosave(minGap: Long = 15, wait: Double = 0.0): Boolean {
        if (!engine.supportsSaves || System.currentTimeMillis() - lastAutosave <= minGap * 1000) return false
        val before = lastAutosave
        lastAutosave = System.currentTimeMillis()
        return when (val r = session.save(SaveFiles.Kind.Auto, wait, library)) {
            is PlaySession.SaveResult.Saved -> { Log.i("autosave", "slot ${r.slot}"); true }
            PlaySession.SaveResult.NotCalm -> { lastAutosave = before; Log.i("autosave", "skipped, not calm"); false }
            PlaySession.SaveResult.Failed, PlaySession.SaveResult.NoRoom -> false
        }
    }

    /** Keeps the backdrop in step with the scene: a sample every 10 seconds (AmbientBackdrop
     *  crossfades it over 5). The player's Black stops the sampling and lets the last frame go, so
     *  a step up never shows a scene from before it; the pause menu takes one frame as it opens
     *  (`menuFrame`). */
    suspend fun sampleAmbient() { if (!session.paused && !BackdropSetting.isBlack(BackdropSetting.glow)) engine.screenshot()?.let { ambient = it } }
    /** Behind the pause menu, this scene's frame when the backdrop has none or is Black (its last
     *  frame may be from long ago), so its steps change behind the menu as you tap: the engine
     *  woken for it, as for the menu's listing. */
    suspend fun menuFrame() {
        if (!session.paused || !(ambient == null || BackdropSetting.isBlack(BackdropSetting.glow)) ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val frame = session.running { engine.screenshot() } ?: return
        if (session.paused) ambient = frame
    }
    /** After a load: clear to the game's theme background (its own darkest colour, never plain
     *  black: the studio's rule; plain black only as the player's Black, BackdropSetting), then a fresh
     *  sample once the scene has settled. */
    suspend fun resetAmbient() { ambient = null; delay(1000); sampleAmbient() }

    suspend fun quicksave() {
        when (session.save(SaveFiles.Kind.Quick, 10.0, library, settling = { say("Saving when the scene settles…", true) })) {
            is PlaySession.SaveResult.Saved -> say("Quicksaved", true)
            PlaySession.SaveResult.NotCalm -> say(RewindWords.CANT_SAVE, false)
            PlaySession.SaveResult.Failed, PlaySession.SaveResult.NoRoom -> say("Quicksave failed", false)
        }
    }
    /** "Save this moment": a kept save, never rotated over, in a kept slot (Library.makeKeptRoom). */
    suspend fun keepMoment() {
        when (session.running { session.save(SaveFiles.Kind.Kept, 10.0, library) }) {
            is PlaySession.SaveResult.Saved -> say("Moment kept", true)
            PlaySession.SaveResult.NoRoom -> say("No room for another kept moment", false)
            PlaySession.SaveResult.NotCalm, PlaySession.SaveResult.Failed -> say(RewindWords.CANT_SAVE, false)
        }
    }
    suspend fun quickload() {
        val newest = library.newestQuicksave(game) ?: run { say("No quicksave yet", false); return }
        val ok = session.load(newest.slot, library = library)
        say(if (ok) "Quicksave loaded" else "Couldn't load the quicksave", ok)
        if (ok) { loadedSave(); resetAmbient() }
    }
    /** Loads a save at boot (or an older one after a failure) and confirms it took. */
    suspend fun continueFrom(slot: Int) = session.load(slot, force = !booted, verify = true, library = library)

    /** The one way the type box goes: its queue stopped, then dropped. */
    fun shutTypeBox() {
        typist?.stop()
        typist = null
    }

    /** The type box, over the running game (docs/DESIGN.md, "Typing into a game"). */
    fun openTypeBox() {
        showActions = false
        typist = Typist(engine) { shutTypeBox() }
    }

    fun openGuide() { if (!session.paused) { session.pause(); guideResumes = true }; showControls = true }

    /** The play screen goes, once. */
    fun leave() {
        if (left) return
        left = true
        dismiss()
    }

    fun quit() {
        if (quitting) return
        quitting = true
        shutTypeBox()
        engine.onGameAsked = null
        // The bar runs down as the game shuts; the last notch waits for the save to be done.
        val bar = scope.launch { TitleCard.run(TitleCard.NOTCHES - 1, 1) { unloading = it } }   // view-only: the card's own bar running down
        // Leaving never waits for ever: an engine that doesn't answer the last save is left behind.
        AppWork.launch("leave the game: its deadline") {
            delay(LEAVE_LIMIT)
            if (left) return@launch
            Log.i("play", "leaving waited ${LEAVE_LIMIT / 1000} s for the engine; going anyway (${PTScummVM.sessionDescription})")
            leave()
        }
        AppWork.launch("leave the game") {
            // The engine is paused under the menu; wake it for the last save and the listing.
            session.running {
                if (resumeOK) autosave(wait = 4.0)
                if (engine.supportsSaves) library.syncSaves(game, engine.listSaves())
            }
            Progress.of(game.id, session.recorder.journal)?.let { if (it > 0) library.setHintProgress(game, it) }
            session.bankTime(library)
            bar.join()
            unloading = 0.0
            delay(250)     // the empty bar on screen, then gone
            leave()
        }
    }

    /** Leaving the app (a call, the home screen, another app): an autosave, then pause. The save
     *  runs on the session's own scope, which outlives the Activity (Twin's mapping R5). */
    fun leaveApp() {
        if (session.paused || quitting) return
        Log.i("play", "leaving the front; saving and pausing")
        session.pause(after = { if (booted && resumeOK) autosave(wait = 3.0) })
        // no twin: iOS's 5 s deadline Task that ends its background task (beginBackgroundTask); Android doesn't freeze the app at once (R5)
    }

    /** The engine ended without being asked: say so plainly instead of a black screen. */
    LaunchedEffect(engine.exitCode) {
        val code = engine.exitCode ?: return@LaunchedEffect
        if (quitting || stoppedEarly != null) return@LaunchedEffect
        if (code == 0 && engineUp) { quit(); return@LaunchedEffect }       // the game's own Quit
        if (code == PTScummVM.NO_GAME) {
            if (engineUp) { quit(); return@LaunchedEffect }               // a game's own "return to launcher", after it ran
            noGame = true
        }
        stoppedEarly = !engineUp
        booted = true; session.resume(); rewinding = false; showHints = false
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { leaveApp() }
    // Bank the time played so far: a game swiped away from Recents never reaches quit().
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { session.bankTime(library) }
    // A call or another app's sound: paused as leaving is (GameAudio, Twin's mapping R11).
    LaunchedEffect(Unit) { GameAudio.onFocus = { lost -> if (lost) leaveApp() } }

    // Back: whatever is over the game closes; the pause menu opens, or resumes the game.
    BackHandler(enabled = true) {
        when {
            quitting || !booted -> {}
            typist != null -> shutTypeBox()      // Back shuts the type box, as its Close (android/DECISIONS.md)
            showHints -> { showHints = false; session.resume() }
            rewinding -> rewinding = false
            showControls -> { showControls = false; if (guideResumes) { guideResumes = false; session.resume() } }
            failedSlot != null || stoppedEarly != null -> {}
            session.paused -> session.resume()
            else -> session.pause()
        }
    }

    // Sheets and hints pause without saving (opening Load must not replace the save you came to load).
    LaunchedEffect(session.paused) { if (booted) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) }
    LaunchedEffect(rewinding) { if (rewinding) session.pause() }
    // A paused game takes no keys: the type box shuts with it (the app left the front),
    // and what it was still sending stops there.
    LaunchedEffect(session.paused) { if (session.paused) { shutTypeBox(); menuFrame() } }   // view-only: the menu's frame, for this screen's backdrop
    // Black lets the frame go; a step up from it behind the pause menu takes a fresh one.
    val glow = BackdropSetting.glow
    LaunchedEffect(glow) { if (BackdropSetting.isBlack(glow)) ambient = null else if (ambient == null) menuFrame() }   // view-only: this screen's backdrop
    LaunchedEffect(showHints) {
        if (!showHints || hints == null) return@LaunchedEffect
        session.pause()
        // A fresh reading as the sheet opens, so "Right here" is where you are now.
        if (engine.supportsState) AppWork.launch("a reading for the hint sheet") { engine.captureState()?.let { session.recorder.observe(it); hints.update(it) } }
    }
    LaunchedEffect(notice) { if (notice != null) { delay(2200); notice = null } }

    // The game's own Save and Restore buttons (Sierra's, and any engine that would open a save
    // screen the app never shows) are the tray's Quicksave and Quickload: the same slots,
    // notice and journal, nothing written by the game itself (29 Nov 2026). Not where
    // the game saves only from its own menu: there its button is the only save there is.
    // Whether they are ours to answer, as the rule stands now: no answer (null) is the engine's
    // cue to carry on by itself, so the rule is set here as the screen appears and each time it
    // changes (on a game's first run, once its engine has said whether it saves during play:
    // library.remember), never asked inside the handler.
    val ownMenu = library.savesInOwnMenu(game)
    LaunchedEffect(ownMenu) {
        if (quitting) return@LaunchedEffect
        engine.onGameAsked = if (ownMenu) null else { save ->
            AppWork.launch("the game's own save button") { if (save) quicksave() else quickload() }
        }
    }
    // Dev shortcuts (PlayView.swift's onAppear): DEBUG launch extras only (DevArgs is empty in release).
    LaunchedEffect(Unit) {
        if (DevArgs.has("-rewind")) rewinding = true
        if (DevArgs.has("-tray")) showActions = true
        if (DevArgs.has("-hints")) showHints = true
        // `-typebox`: the type box open once the game is up; `-type-steps "…"`: its keys pressed (Typing.kt).
        if (DevArgs.has("-typebox")) scope.launch { delay(6000); openTypeBox() }   // view-only: opens this screen's own box
        DevArgs.value("-type-steps")?.let { steps -> AppWork.launch("dev -type-steps") { runTypeSteps(steps, { typist }, ::openTypeBox) } }
        // `-steps-live` (LiveSteps): the type box's steps as they are written to the dev mailbox's
        // live-type.txt; a line of just `quicksave`, `quickload`, `moment`, `skip`, `rewind`, `pause`, `resume`, `tray`, `hints`, `type` or `quit` presses that button,
        // `glow:N` sets Behind the game's step as the pause menu's steps do.
        if (DevArgs.has("-steps-live")) AppWork.launch("dev -steps-live") {
            LiveSteps.follow("live-type.txt") { line ->
                when (line) {
                    "quicksave" -> quicksave()
                    "quickload" -> quickload()
                    "moment" -> keepMoment()
                    "quit" -> quit()
                    "skip" -> engine.skip()
                    "rewind" -> rewinding = true
                    "type" -> openTypeBox()
                    "pause" -> session.pause()
                    "resume" -> session.resume()
                    "tray" -> showActions = !showActions
                    "hints" -> showHints = true
                    else -> if (line.startsWith("glow:")) BackdropSetting.glow = line.drop(5).toIntOrNull() ?: BackdropSetting.glow
                            else runTypeSteps(line, { typist }, ::openTypeBox)
                }
            }
        }
        // Each `-x-after N` waits N seconds, then does it: one task each, as PlayView.swift's onAppear.
        fun secs(flag: String) = DevArgs.value(flag)?.toDoubleOrNull()?.let { (it * 1000).toLong() }
        secs("-quicksave-after")?.let { ms -> AppWork.launch("dev -quicksave-after") { delay(ms); quicksave() } }
        if (DevArgs.has("-guide")) scope.launch { delay(3000); openGuide() }   // view-only: opens this screen's own guide
        secs("-quickload-after")?.let { ms -> AppWork.launch("dev -quickload-after") { delay(ms); quickload() } }
        secs("-moment-after")?.let { ms -> AppWork.launch("dev -moment-after") { delay(ms); keepMoment() } }
        secs("-skip-after")?.let { ms -> AppWork.launch("dev -skip-after") { delay(ms); engine.skip() } }
        secs("-quit-after")?.let { ms -> AppWork.launch("dev -quit-after") { delay(ms); quit() } }
        // `-clicks-after N -clicks "x,y;x,y"`: left clicks at game pixels, three seconds apart.
        secs("-clicks-after")?.let { ms -> AppWork.launch("dev -clicks-after") {
            delay(ms)
            for (p in DevArgs.points("-clicks")) {
                engine.hover(p); delay(400); engine.click(PointerButton.Left, p); delay(3000)
            }
        } }
        secs("-hints-after")?.let { ms -> scope.launch { delay(ms); showHints = true } }   // view-only: this screen's own sheet
        // no twin: `-signoff` (PlayView+Signoff.swift: tools/signoff's iOS rig; the engine's sign-off on Android is android/engine's test screen)
        // no twin: `-signoff-continue`, the same rig's Continue half
        // no twin: `-rewind-fill`, every kept slot filled and the seams rotating (PlayView+Signoff.swift), runs on the simulator only.
        // no twin: the pinch's reduce-motion dip (PlayView.swift's pinch .ended), big screen only (iPad, the opened Duo): phones have no pinch
        // no twin: the pinch's buttons following on back to Framed, big screen only
        // no twin: the pinch hint's timer (teachPinch), big screen only
        // `-rewind-proof`: save before rewind on a real save (PlayView+Signoff.swift's rewindProof).
        if (DevArgs.has("-rewind-proof")) AppWork.launch("dev -rewind-proof") {
            RewindProof.run(game, session, library, engine, booted = { booted }, resumeOK = { resumeOK }) { quit() }
        }
        DevArgs.value("-load")?.toIntOrNull()?.let { slot -> AppWork.launch("dev -load") { delay(6000); engine.load(slot) } }
        // `-shot bridge` / `-shot nudge` (Shot): the store's play scenes, once the save is in.
        if (Shot.inGame) AppWork.launch("shot scene") {
            while (!booted) delay(200)
            if (Shot.name == "bridge") {
                delay(18_000)
                while (true) {
                    val s = engine.captureState()
                    if (s != null && s.room == SHOT_BRIDGE_ROOM && !s.inCutscene && (s.vars["userPut"] ?: 0) > 0) break
                    if (s?.inCutscene == true) engine.skip()
                    delay(1000)
                }
                delay(SHOT_SETTLE); engine.hover(SHOT_SKY); delay(1000)
                Shot.reach(Shot.Mark.Cursor)
                return@launch
            }
            delay(SHOT_SETTLE)
            fun kept(): Boolean {
                val h = hints ?: return false
                if (h.state.room < 0 || h.watching) return false
                val step = h.next ?: return false
                val said = h.rungs(step)
                return said.nudge != null && said.hint != null
            }
            while (true) {
                while (!kept()) delay(500)
                showHints = true; delay(1000)
                if (kept()) break
                showHints = false; session.resume(); delay(1000)
            }
            Shot.reach(Shot.Mark.Hints)
        }
    }

    // Hold the boot card until the game itself is on screen, not ScummVM's own splash.
    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        while (!engineUp) {
            // Null until the engine exists; null for ever for engines without state (the timer).
            if (engine.captureState() != null) { engineUp = true; break }
            if (System.currentTimeMillis() - start > if (engine.supportsState) 8000 else 3500) { engineUp = true; break }
            delay(200)
        }
        // What the engine can do (supportsSaves, maxSaveSlot) arrives a moment after the engine
        // itself; an engine that names its room at once (the Coktel games) is "up" before it has:
        // wait for it, so Continue isn't passed over and the note below isn't lost (five seconds at most).
        for (i in 0 until 50) { if (engine.maxSaveSlot != 0) break; delay(100) }
        // Continue: load the save now, while the card still covers the game's own opening, and
        // hold the card until the scene has changed.
        val slot = session.slot
        if (slot != null && engine.supportsSaves) {
            resumeOK = false; continuing = true
            if (continueFrom(slot)) loadedSave() else failedSlot = slot
            continuing = false
        }
        booted = cardDone && engineUp
        // Where this engine's save slots end, and whether it saves the game during play.
        library.remember(engine.maxSaveSlot, engine.supportsSaves, game.id)
    }
    // The card never waits for ever: an engine that hasn't answered by the limit is stuck.
    LaunchedEffect(Unit) {
        delay(BOOT_LIMIT)
        if (engineUp || quitting || stoppedEarly != null) return@LaunchedEffect
        Log.i("play", "the engine never came up in ${BOOT_LIMIT / 1000} s (${PTScummVM.sessionDescription})")
        stuckAtBoot = true
        booted = true
    }

    // The backdrop in step with the scene: a sample every 10 seconds (it crossfades over 5).
    LaunchedEffect(booted) { while (booted) { sampleAmbient(); delay(10_000) } }

    // The journal (every game) and the hints (walkthrough games) in step with the game: a state
    // reading every two seconds.
    LaunchedEffect(booted) {
        while (booted) {
            if (!session.paused) {
                if (engine.supportsState) {
                    engine.captureState()?.let {
                        session.recorder.observe(it)
                        when (hints?.update(it)) {
                            HintMatcher.EndEvent.Reached -> library.markEnding(game)             // THE END, reached live (Completion)
                            HintMatcher.EndEvent.NewPlaythrough -> library.newPlaythrough(game)  // the game's own restart after it
                            null -> {}
                        }
                    }
                } else {
                    val room = engine.currentRoom()
                    // Engines without the full reader: just the room, which is all a room map needs.
                    if (room >= 0) session.recorder.observe(GameState(room = room))
                }
                // A new room is a checkpoint: an autosave once the game allows one, at most every 30 seconds.
                val j = session.recorder.journal
                if (j.lastRoom >= 0 && j.lastRoom != roomSeen) {
                    if (roomSeen != null) roomCheckpointDue = true
                    roomSeen = j.lastRoom
                }
                if (engine.supportsSaves) session.noteCanSave(engine.canSaveNow())
                if (engine.supportsSaves) session.noteOwnSaves(library)
                if (roomCheckpointDue && booted && resumeOK && session.isCalm && autosave(minGap = 30)) roomCheckpointDue = false
                // Progress is a new room or a finished step; play without either counts towards stuck.
                val mark = "${j.visitedRooms.size}/${j.done.size}"
                if (mark != progressMark) { progressMark = mark; stuckFor = 0 } else if (hints?.watching != true) stuckFor += 2
            }
            delay(2000)
        }
    }

    CompositionLocalProvider(app.apexx.pointyclicky.design.LocalTheme provides theme) {
        BoxWithConstraints(Modifier.fillMaxSize().background(theme.ink)) {
            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
            val scale = PixelScale.fill(PixelScale.Size2(engine.nativeWidth.toFloat(), engine.nativeHeight.toFloat()), PixelScale.Size2(w, h))
            val pw = engine.nativeWidth * scale; val ph = engine.nativeHeight * scale
            val gutter = (w - pw) / 2

            AmbientBackdrop(ambient)
            Box(Modifier.align(Alignment.Center).devicePixels(pw, ph).pixelGlow()) {
                // Scaled to fit, drawn sharp (PixelScale.sharp; iOS's PlayView `drawn`): the engine at the
                // whole-pixel zoom under the fit, the system scaling the rest of the way smoothly.
                val drawn = PixelScale.sharp(scale, 1f)
                EngineSurface(Modifier.fillMaxSize(), buffer = IntSize(Math.round(engine.nativeWidth * drawn), Math.round(engine.nativeHeight * drawn))) { engine.start() }
                CRTOverlay(scale, Modifier.fillMaxSize())
            }
            // The trackpad is the whole screen, glow and all, not only the picture (14 Nov            // 2026). The HUD sits above it. The sides are kept from Android's back gesture. (No
            // pointer, no click while the type box is open: its Overlay's dim takes every touch.)
            TouchLayer(engine, scale) { if (showActions) showActions = false }
            Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().pixels(width = EDGE_STRIP).systemGestureExclusion())
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().pixels(width = EDGE_STRIP).systemGestureExclusion())

            // The HUD: corner buttons centred in the dead space either side of the game.
            val tint = theme.amber
            // Play's buttons, once (iOS's PlayView.playButtons, a phone's form: each opens its own):
            // which there are, their icons, words and spoken names, and what each does.
            val tray = buildList {
                // Not where the game saves only from its own menu (a Sierra game the list
                // marks so has an engine that could, and the buttons could only say "failed").
                if (engine.supportsSaves && !library.savesInOwnMenu(game)) {
                    add(PlayButton("disk", "Quicksave") { AppWork.launch("quicksave") { quicksave() } })
                    add(PlayButton("folder", "Quickload") { AppWork.launch("quickload") { quickload() } })
                }
                if (engine.canSkip) add(PlayButton("skip", "Skip") { engine.skip() })
            }
            val b = PlayButtons(
                menu = PlayButton("pause", "Menu", spoken = "Pause") { session.pause() },
                controls = if (!controlsButton) null else PlayButton("g-tap", "Controls") { openGuide() },
                type = PlayButton("keys", "Type") { openTypeBox() },
                actions = PlayButton(if (showActions) "close" else "bolt", "Actions", active = showActions,
                    spoken = if (showActions) "Close quick actions" else "Quick actions") { showActions = !showActions },
                hint = if (hints == null) null else PlayButton("bulb", "Hint", blink = stuck,
                    spoken = if (stuck) "Hint. You might be stuck" else "Hint") { showActions = false; showHints = true; stuckFor = 0 },
                tray = tray,
            )
            PixelVStack(Modifier.fillMaxSize().pad(Edges.Vertical, Space.hud), spacing = 0f) {
                PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = 0f) {
                    HUDButton(b.menu, tint, Modifier.gutterInset(Edges.Leading, gutter))
                    PixelSpacer()
                    // Everything the keyboard used to be for, as a few buttons that fold out, and for
                    // the odd thing a game wants typed, our own keyboard (Type).
                    PixelVStack(Modifier.gutterInset(Edges.Trailing, gutter), alignment = Alignment.End, spacing = Space.row) {
                        HUDButton(b.actions, tint)
                        AnimatedVisibility(showActions, enter = slideInVertically() + fadeIn(), exit = slideOutVertically() + fadeOut()) {
                            PixelVStack(alignment = Alignment.End, spacing = Space.row) {
                                // Type last, in every game: one that asks for a name, a code or a save's title is never a dead end.
                                for (t in b.tray + b.type) PixelHStack(spacing = Space.gap) { GlassLabel(t.label); HUDButton(t, tint) }
                            }
                        }
                    }
                }
                PixelSpacer()
                PixelHStack(Modifier.fillMaxWidth(), spacing = 0f) {
                    // How to play this game, bottom left, unless hidden in the guide.
                    b.controls?.let { HUDButton(it, tint, Modifier.gutterInset(Edges.Leading, gutter)) }
                    PixelSpacer()
                    // Hints get their own corner: it's where PointyClicky+ is offered. Lit,
                    // blinking slowly like a cursor, when the player seems stuck (steady with motion off).
                    b.hint?.let { hint ->
                        var lit by remember { mutableStateOf(false) }
                        LaunchedEffect(hint.blink, still) {
                            lit = hint.blink
                            while (hint.blink && !still) { delay(800); lit = !lit }
                        }
                        HUDButton(hint, tint, Modifier.gutterInset(Edges.Trailing, gutter), active = lit)
                    }
                }
            }

            AnimatedVisibility(notice != null, Modifier.align(Alignment.TopCenter).pad(Edges.Top, Space.panel),
                enter = slideInVertically() + fadeIn(), exit = slideOutVertically() + fadeOut()) {
                val n = notice ?: return@AnimatedVisibility
                PixelToast(n.text, icon = n.icon, color = if (n.good) theme.amber else theme.red)
            }
            typist?.let { t -> Overlay { TypeBox("Type into the game", t.field, busy = t.sending, press = t::press) } }
            if (!booted) BootScreen(game, portraitHeld) { cardDone = true; booted = cardDone && engineUp && !continuing }
            LaunchedEffect(cardDone, engineUp, continuing) { if (cardDone && engineUp && !continuing && !booted) booted = true }

            if (session.paused && !rewinding && !showHints && !showControls && failedSlot == null && stoppedEarly == null && !quitting) {
                // As wide as the other in-play dialogs, so "Save this moment" fits whole (10 Nov 2026).
                Overlay {
                    PixelDialog("Paused", width = Space.wideDialog, footer = {
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                            // Resume the big button (the review, 9 Dec 2026; the iPhone's take-back).
                            PixelButton("Resume", icon = "play", style = PixelButtonStyle.Primary, fullWidth = true, big = true) { session.resume() }
                            if (library.savesInOwnMenu(game)) {
                                PixelText("This game saves from its own menu. When it asks for a name or a code, tap Type.", face = PixelFace.Small, color = theme.muted, align = TextAlign.Center)
                            } else if (engine.supportsSaves) {
                                PixelHStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                                    PixelButton(RewindWords.SAVE_MOMENT, Modifier.weight(1f), icon = "star", fullWidth = true, label = RewindWords.SAVE_MOMENT_SPOKEN) {
                                        AppWork.launch("keep a moment") { keepMoment() }
                                    }
                                    PixelButton("Rewind", Modifier.weight(1f), icon = "clock", fullWidth = true, enabled = library.moments(game).isNotEmpty(),
                                        label = "Rewind, load a saved game") { rewinding = true }
                                }
                            }
                            // Here as well as Setup: the surround changes behind the menu as you tap.
                            // Subtitles on the same line, set well apart so it reads as its own control
                            // (6 Dec 2026); only where this copy has speech and its engine
                            // takes the change at once (SubtitlesSetting.inPauseMenu).
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                PixelHStack(spacing = Space.screen * 2) {
                                    BackdropSteps()
                                    if (SubtitlesSetting.inPauseMenu(game, voice = game.hasVoice || Installer.Feature.Voice in library.features(game))) {
                                        SubtitlesBox { engine.setSubtitles(it) }
                                    }
                                }
                            }
                            // Controls and Leave game on one line, so the card is no taller than before
                            // Behind the game came (6 Dec 2026).
                            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                                PixelButton("Controls", Modifier.weight(1f), icon = "pointer", style = PixelButtonStyle.Ghost, fullWidth = true) { showControls = true }
                                PixelButton("Leave game", Modifier.weight(1f), icon = "close", style = PixelButtonStyle.Ghost, fullWidth = true) { quit() }
                            }
                        }
                    }) {
                        // A title and its caption, tight (STYLE.md: the grid), so the big Resume fits a phone whole.
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
                            PixelText(game.title.uppercase(), face = PixelFace.Display, color = theme.cream, align = TextAlign.Center)
                            // The pause card's line: what the latest save is and when.
                            val s = if (library.savesInOwnMenu(game)) null else library.latestSave(game)
                            PixelText(s?.let { "${SaveFiles.label(it.kind)} · ${Format.date(it.date)}" } ?: "In progress", face = PixelFace.Small, color = theme.muted)
                            if (library.percent(game) > 0) ProgressLine(game, ProgressStyle.Bar)
                        }
                    }
                }
            }
            if (showControls) ControlsSheet(game) {
                showControls = false
                controlsButton = ControlsGuide.showButton
                if (guideResumes) { guideResumes = false; session.resume() }
            }
            if (booted && failedSlot != null) {
                // Saves older than the one that failed, newest first.
                val failed = failedSlot
                val all = library.saves(game)
                val at = all.indexOfFirst { it.slot == failed }
                val older = if (at < 0) all.map { it.slot } else all.drop(at + 1).map { it.slot }
                Overlay {
                    PixelDialog("Couldn't open that save", footer = {
                        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) {
                            older.firstOrNull()?.let { o ->
                                PixelButton("Try the save before", icon = "folder", style = PixelButtonStyle.Primary, fullWidth = true) {
                                    AppWork.launch("try the save before") { if (continueFrom(o)) { loadedSave(); failedSlot = null; resetAmbient() } else failedSlot = o }
                                }
                            }
                            PixelButton("Start from the beginning", icon = "play", style = if (older.isEmpty()) PixelButtonStyle.Primary else PixelButtonStyle.Secondary, fullWidth = true) {
                                // The autosave is about to write over the save that wouldn't open: keep a copy first.
                                if (failed != null && library.keepCopy(failed, game) != null) say("Your old save is kept", true)
                                session.recorder.reset(fromStart = true)
                                resumeOK = true; failedSlot = null
                            }
                            PixelButton("Leave game", icon = "close", style = PixelButtonStyle.Ghost, fullWidth = true) { quit() }
                        }
                    }) { PixelText("Your saves are untouched. Pick what to do.", face = PixelFace.Small, color = theme.muted) }
                }
            }
            /** The game can't go on: what happened, and the one way back. */
            @Composable fun endDialog(title: String, text: String) = Overlay {
                PixelDialog(title, footer = {
                    PixelButton("Back to menu", icon = "close", style = PixelButtonStyle.Primary, fullWidth = true) { session.bankTime(library); leave() }
                }) { PixelText(text, face = PixelFace.Small, color = theme.muted) }
            }
            stoppedEarly?.let { early ->
                endDialog(if (early) "This game won't start" else "The game stopped",
                    if (noGame) "PointyClicky couldn't find this game's files. Add the game again. If it came on more than one disc, pick the files from every disc in one go. Your saves are kept."
                    else if (early) "Some of its files are missing or damaged. Add it again from your download. Your saves are kept."
                    else "It hit a problem it couldn't get past. Your saves are kept; Continue picks up from the last one.")
            }
            if (stuckAtBoot && !engineUp && stoppedEarly == null) {
                endDialog("The game got stuck",
                    "It never finished starting. Close PointyClicky completely and open it again. Your saves are kept.")
            }
            // Close goes back to the pause menu, the game still paused; a rewind closes it and plays on.
            if (rewinding) RewindSheet(game, session, library, onLoaded = { loadedSave(); AppWork.launch("backdrop after a rewind") { resetAmbient() } },
                now = ambient,
                saveMoment = if (library.savesInOwnMenu(game) || !engine.supportsSaves) null else suspend { keepMoment() },
                back = { rewinding = false }) { rewinding = false; session.resume() }
            if (showHints && hints != null) HintSheet(hints, session.nudgeAI, game) { showHints = false; session.resume() }
            // Leaving: the start card again, its bar emptying while the game saves and shuts down.
            if (quitting) Box(Modifier.fillMaxSize().background(theme.ink).clearAndSetSemantics {}, contentAlignment = Alignment.Center) { TitleCard(game, unloading) }
        }
    }
}

private data class Notice(val text: String, val icon: String, val good: Boolean, val id: Long = System.nanoTime())

/** The sides kept from Android's back gesture, in pixels (Twin's mapping: a full-screen game). */
private const val EDGE_STRIP = 16f
/** The longest a boot card waits for the engine to answer (iOS: PlayView.bootLimit): a first start
 *  after an update unpacks the engine's data, and a game with MT-32 music loads its ROMs first. */
private const val BOOT_LIMIT = 40_000L
/** The longest leaving waits for its last save before the screen goes regardless (iOS: leaveLimit). */
private const val LEAVE_LIMIT = 15_000L
/** The store's bridge shot (Shot.swift): Monkey Island 2's first room you play in, the cursor in the night sky. */
private const val SHOT_BRIDGE_ROOM = 7
private val SHOT_SKY = PointF(112f, 30f)
private const val SHOT_SETTLE = 8000L
