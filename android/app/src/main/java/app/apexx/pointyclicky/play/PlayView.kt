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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.Shot
import app.apexx.pointyclicky.components.HUDButton
import app.apexx.pointyclicky.components.GlassLabel
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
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
import app.apexx.pointyclicky.design.pixelGlow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.engine.EngineSurface
import app.apexx.pointyclicky.hints.GameState
import app.apexx.pointyclicky.hints.HintSheet
import app.apexx.pointyclicky.hints.Progress
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.SaveFiles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Full-screen play. The game surface fills the screen's height in the middle (PixelScale.fill,
 *  any phone, any game resolution); around it the screen glows with the colours of the scene
 *  itself, so each game feels like it owns the phone rather than sitting in a window.
 *
 *  Corners: pause (top-left), the actions tray (top-right: quicksave, quickload, skip), the
 *  controls guide (bottom-left, unless hidden from the guide itself), hints (bottom-right, on games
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

    var booted by remember { mutableStateOf(false) }            // card done and the engine drawing the game
    var continuing by remember { mutableStateOf(false) }        // Continue is still opening the save: the card stays up
    var cardDone by remember { mutableStateOf(false) }
    var engineUp by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var showActions by remember { mutableStateOf(false) }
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
            PlaySession.SaveResult.Failed -> false
        }
    }

    suspend fun sampleAmbient() { if (!session.paused) engine.screenshot()?.let { ambient = it } }
    /** After a load: clear to the game's theme background, then a fresh sample once settled. */
    suspend fun resetAmbient() { ambient = null; delay(1000); sampleAmbient() }

    suspend fun quicksave() {
        when (session.save(SaveFiles.Kind.Quick, 10.0, library, settling = { say("Saving when the scene settles…", true) })) {
            is PlaySession.SaveResult.Saved -> say("Quicksaved", true)
            PlaySession.SaveResult.NotCalm -> say("Can't save during this scene", false)
            PlaySession.SaveResult.Failed -> say("Quicksave failed", false)
        }
    }
    suspend fun keepMoment() {
        val r = session.running { session.save(SaveFiles.Kind.Kept, 10.0, library) }
        if (r is PlaySession.SaveResult.Saved) say("Moment kept", true) else say("Can't save during this scene", false)
    }
    suspend fun quickload() {
        val newest = library.newestQuicksave(game) ?: run { say("No quicksave yet", false); return }
        val ok = session.load(newest.slot, library = library)
        say(if (ok) "Quicksave loaded" else "Couldn't load the quicksave", ok)
        if (ok) { loadedSave(); resetAmbient() }
    }
    /** Loads a save at boot (or an older one after a failure) and confirms it took. */
    suspend fun continueFrom(slot: Int) = session.load(slot, force = !booted, verify = true, library = library)

    fun openGuide() { if (!session.paused) { session.pause(); guideResumes = true }; showControls = true }

    fun quit() {
        if (quitting) return
        quitting = true
        // The bar runs down as the game shuts; the last notch waits for the save to be done.
        val bar = scope.launch { TitleCard.run(TitleCard.NOTCHES - 1, 1) { unloading = it } }   // view-only: the card's own bar running down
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
            dismiss()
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
    LaunchedEffect(showHints) {
        if (!showHints || hints == null) return@LaunchedEffect
        session.pause()
        // A fresh reading as the sheet opens, so "Right here" is where you are now.
        if (engine.supportsState) AppWork.launch("a reading for the hint sheet") { engine.captureState()?.let { session.recorder.observe(it); hints.update(it) } }
    }
    LaunchedEffect(notice) { if (notice != null) { delay(2200); notice = null } }

    // Dev shortcuts (PlayView.swift's onAppear): DEBUG launch extras only (DevArgs is empty in release).
    LaunchedEffect(Unit) {
        if (DevArgs.has("-rewind")) rewinding = true
        if (DevArgs.has("-tray")) showActions = true
        if (DevArgs.has("-hints")) showHints = true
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

    // The backdrop in step with the scene: a sample every 10 seconds (it crossfades over 5).
    LaunchedEffect(booted) { while (booted) { sampleAmbient(); delay(10_000) } }

    // The journal (every game) and the hints (walkthrough games) in step with the game: a state
    // reading every two seconds.
    LaunchedEffect(booted) {
        while (booted) {
            if (!session.paused) {
                if (engine.supportsState) {
                    engine.captureState()?.let { session.recorder.observe(it); hints?.update(it) }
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
                EngineSurface(Modifier.fillMaxSize()) { engine.start() }
                CRTOverlay(scale, Modifier.fillMaxSize())
            }
            // The trackpad is the whole screen, glow and all, not only the picture (14 Nov            // 2026). The HUD sits above it. The sides are kept from Android's back gesture.
            TouchLayer(engine, scale) { if (showActions) showActions = false }
            Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().pixels(width = EDGE_STRIP).systemGestureExclusion())
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().pixels(width = EDGE_STRIP).systemGestureExclusion())

            // The HUD: corner buttons centred in the dead space either side of the game.
            val tint = theme.amber
            PixelVStack(Modifier.fillMaxSize().pad(Edges.Vertical, Space.hud), spacing = 0f) {
                PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = 0f) {
                    HUDButton("pause", tint, Modifier.gutterInset(Edges.Leading, gutter)) { session.pause() }
                    PixelSpacer()
                    // Everything the keyboard used to be for, as a few buttons that fold out.
                    PixelVStack(Modifier.gutterInset(Edges.Trailing, gutter), alignment = Alignment.End, spacing = Space.row) {
                        HUDButton(if (showActions) "close" else "bolt", tint, active = showActions) { showActions = !showActions }
                        AnimatedVisibility(showActions, enter = slideInVertically() + fadeIn(), exit = slideOutVertically() + fadeOut()) {
                            PixelVStack(alignment = Alignment.End, spacing = Space.row) {
                                @Composable fun tray(label: String, icon: String, action: () -> Unit) =
                                    PixelHStack(spacing = Space.gap) { GlassLabel(label); HUDButton(icon, tint, action = action) }
                                if (engine.supportsSaves) {
                                    tray("Quicksave", "disk") { AppWork.launch("quicksave") { quicksave() } }
                                    tray("Quickload", "folder") { AppWork.launch("quickload") { quickload() } }
                                }
                                if (engine.canSkip) tray("Skip", "skip") { engine.skip() }
                            }
                        }
                    }
                }
                PixelSpacer()
                PixelHStack(Modifier.fillMaxWidth(), spacing = 0f) {
                    // How to play this game, bottom left, unless hidden in the guide.
                    if (controlsButton) HUDButton("g-tap", tint, Modifier.gutterInset(Edges.Leading, gutter), spoken = "Controls") { openGuide() }
                    PixelSpacer()
                    // Hints get their own corner: it's where PointyClicky+ is offered. Lit,
                    // blinking slowly like a cursor, when the player seems stuck (steady with motion off).
                    if (hints != null) {
                        var lit by remember { mutableStateOf(false) }
                        LaunchedEffect(stuck, still) {
                            lit = stuck
                            while (stuck && !still) { delay(800); lit = !lit }
                        }
                        HUDButton("bulb", tint, Modifier.gutterInset(Edges.Trailing, gutter), active = lit,
                            spoken = if (stuck) "Hint. You might be stuck" else "Hint") { showActions = false; showHints = true; stuckFor = 0 }
                    }
                }
            }

            AnimatedVisibility(notice != null, Modifier.align(Alignment.TopCenter).pad(Edges.Top, Space.panel),
                enter = slideInVertically() + fadeIn(), exit = slideOutVertically() + fadeOut()) {
                val n = notice ?: return@AnimatedVisibility
                PixelToast(n.text, icon = n.icon, color = if (n.good) theme.amber else theme.red)
            }
            if (!booted) BootScreen(game, portraitHeld) { cardDone = true; booted = cardDone && engineUp && !continuing }
            LaunchedEffect(cardDone, engineUp, continuing) { if (cardDone && engineUp && !continuing && !booted) booted = true }

            if (session.paused && !rewinding && !showHints && !showControls && failedSlot == null && stoppedEarly == null && !quitting) {
                // As wide as the other in-play dialogs, so "Save this moment" fits whole (10 Nov 2026).
                Overlay {
                    PixelDialog("Paused", width = Space.wideDialog, footer = {
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                            PixelButton("Resume", icon = "play", style = PixelButtonStyle.Primary, fullWidth = true) { session.resume() }
                            if (library.savesInOwnMenu(game)) {
                                PixelText("This game saves from its own menu.", face = PixelFace.Small, color = theme.muted, align = TextAlign.Center)
                            } else if (engine.supportsSaves) {
                                PixelHStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                                    PixelButton("Save this moment", Modifier.weight(1f), icon = "star", fullWidth = true, label = "Save this moment, save game") {
                                        AppWork.launch("keep a moment") { keepMoment() }
                                    }
                                    PixelButton("Rewind", Modifier.weight(1f), icon = "clock", fullWidth = true, enabled = library.moments(game).isNotEmpty(),
                                        label = "Rewind, load a saved game") { rewinding = true }
                                }
                            }
                            PixelButton("Controls", icon = "pointer", style = PixelButtonStyle.Ghost, fullWidth = true) { showControls = true }
                            PixelButton("Leave game", icon = "close", style = PixelButtonStyle.Ghost, fullWidth = true) { quit() }
                        }
                    }) {
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                            PixelText(game.title.uppercase(), face = PixelFace.Display, color = theme.cream, align = TextAlign.Center)
                            // The pause card's line: what the latest save is and when.
                            val s = if (library.savesInOwnMenu(game)) null else library.latestSave(game)
                            PixelText(s?.let { "${SaveFiles.label(it.kind)} · ${Format.date(it.date)}" } ?: "In progress", face = PixelFace.Small, color = theme.muted)
                            if (library.percent(game) > 0) Box(Modifier.pad(Edges.Vertical, Space.tight)) { ProgressLine(game, ProgressStyle.Bar) }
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
            stoppedEarly?.let { early ->
                Overlay {
                    PixelDialog(if (early) "This game won't start" else "The game stopped", footer = {
                        PixelButton("Back to menu", icon = "close", style = PixelButtonStyle.Primary, fullWidth = true) { session.bankTime(library); dismiss() }
                    }) {
                        PixelText(if (early) "Some of its files are missing or damaged. Add it again from your download. Your saves are kept."
                                  else "It hit a problem it couldn't get past. Your saves are kept; Continue picks up from the last one.",
                            face = PixelFace.Small, color = theme.muted)
                    }
                }
            }
            if (rewinding) RewindSheet(game, session, library, onLoaded = { loadedSave(); AppWork.launch("backdrop after a rewind") { resetAmbient() } }) { rewinding = false; session.resume() }
            if (showHints && hints != null) HintSheet(hints, session.nudgeAI, game) { showHints = false; session.resume() }
            // Leaving: the start card again, its bar emptying while the game saves and shuts down.
            if (quitting) Box(Modifier.fillMaxSize().background(theme.ink).clearAndSetSemantics {}, contentAlignment = Alignment.Center) { TitleCard(game, unloading) }
        }
    }
}

private data class Notice(val text: String, val icon: String, val good: Boolean, val id: Long = System.nanoTime())

/** The sides kept from Android's back gesture, in pixels (Twin's mapping: a full-screen game). */
private const val EDGE_STRIP = 16f
/** The store's bridge shot (Shot.swift): Monkey Island 2's first room you play in, the cursor in the night sky. */
private const val SHOT_BRIDGE_ROOM = 7
private val SHOT_SKY = PointF(112f, 30f)
private const val SHOT_SETTLE = 8000L
