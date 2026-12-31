// Twin: PlayView.swift, PlayView+Shot.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.app.AppWork
import android.graphics.Bitmap
import android.graphics.PointF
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
import app.apexx.pointyclicky.models.HoldAsk
import app.apexx.pointyclicky.components.HoldAskCard
import app.apexx.pointyclicky.components.InGameSettings
import app.apexx.pointyclicky.components.InGameSettingsWords
import app.apexx.pointyclicky.components.SettingsTab
import app.apexx.pointyclicky.models.SoundSetting
import app.apexx.pointyclicky.models.SubtitlesSetting
import app.apexx.pointyclicky.models.BackdropSetting
import app.apexx.pointyclicky.components.PlayButton
import app.apexx.pointyclicky.components.PlayButtons
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.Manual
import app.apexx.pointyclicky.components.ManualReader
import app.apexx.pointyclicky.components.ManualWords
import app.apexx.pointyclicky.components.TypeBox
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.PixelToast
import app.apexx.pointyclicky.components.OverlayRoom
import app.apexx.pointyclicky.components.VerticalEdge
import app.apexx.pointyclicky.components.ProgressLine
import app.apexx.pointyclicky.components.ProgressStyle
import app.apexx.pointyclicky.components.devicePixels
import app.apexx.pointyclicky.components.reduceMotion
import app.apexx.pointyclicky.design.CRTOverlay
import app.apexx.pointyclicky.design.ownScanlines
import app.apexx.pointyclicky.models.ScanlinesSetting
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.DisposableEffect
import app.apexx.pointyclicky.models.ControlsSetting
import app.apexx.pointyclicky.models.HoldAction
import app.apexx.pointyclicky.design.appToDevice
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemGestures
import app.apexx.pointyclicky.components.LocalHudHeld
import app.apexx.pointyclicky.components.StartAgainDialog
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
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.hints.Recap
import app.apexx.pointyclicky.components.AnswerSource
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.hints.Progress
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.SaveFiles
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import app.apexx.pointyclicky.components.ActionsRow
import app.apexx.pointyclicky.components.Fight
import app.apexx.pointyclicky.components.FightKeysLevel
import app.apexx.pointyclicky.components.FightPad
import app.apexx.pointyclicky.components.CastDeck
import app.apexx.pointyclicky.components.DeckActions
import app.apexx.pointyclicky.components.DeckFeel
import app.apexx.pointyclicky.components.DeckJob
import app.apexx.pointyclicky.components.TVButton
import app.apexx.pointyclicky.components.TVButtonLook
import app.apexx.pointyclicky.components.TVLamp
import app.apexx.pointyclicky.components.TVWords
import app.apexx.pointyclicky.components.PlayKey
import app.apexx.pointyclicky.components.hangFromTopEnd
import app.apexx.pointyclicky.design.PlayRules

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
fun PlayView(session: PlaySession, mouse: PlayMouse, portraitHeld: Boolean, dismiss: () -> Unit) {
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
    var continuing by remember { mutableStateOf(false) }        // a Continue is still to come or opening the save: the card stays up
    /** The recap over a game just continued, or asked for from the pause menu (RecapCard): up, its words once they've come. */
    var recap by remember { mutableStateOf<RecapUp?>(null) }
    /** The Left hold card is to be asked (HoldAsk.due, as play opens), over the paused game once it's up. */
    var holdAsk by remember { mutableStateOf(false) }
    var cardDone by remember { mutableStateOf(false) }
    var engineUp by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var showActions by remember { mutableStateOf(false) }
    var fingerDown by remember { mutableStateOf(false) }               // a finger is playing the game (TouchLayer's `playing`)
    /** Direct Touch's hands (ControlsSetting), on the same mouse (iOS: PlaySession.direct; here beside
     *  the mouse, which is the play Activity's). */
    val direct = remember(mouse) { DirectPad(session.engine, mouse) }
    /** Fight mode (Fight): the keypad's nine keys over the game. */
    var fighting by remember { mutableStateOf(false) }
    /** The TV button pressed with its TV not in reach: casting the moment it is (docs/tv/POC.md). */
    var tvWaiting by remember { mutableStateOf(false) }
    /** The fingers on the casting deck's trackpad, as it draws them (DeckSurface). */
    val deckFeel = remember { DeckFeel() }
    // The type box is open (the tray's Type): our keyboard and field over the game, which runs on
    // underneath and hears only what Send and Clear send.
    var typist by remember { mutableStateOf<Typist?>(null) }
    var rewinding by remember { mutableStateOf(false) }
    /** Rewind's very beginning chosen, where you are saved: Start again's confirm is up. */
    var startingAgain by remember { mutableStateOf(false) }
    /** Leaving to start the game again (`again`): no autosave on the way out (it would be the old
     *  run's, newest for Continue). Its own flag: `resumeOK` is about the save we resumed into. */
    var leavingForNewGame by remember { mutableStateOf(false) }
    /** The one side panel, if open (SidePanel: NudgeAI or the in-game Settings): over the game on a
     *  phone (the Settings with its input held, the hint sheet pausing it). Opened, shut and
     *  switched only by `show`. */
    var panel by remember { mutableStateOf<SidePanel?>(null) }
    /** The panel paused the game as it opened (SidePanel.pausesOnPhone), so shutting it resumes. */
    var panelPaused by remember { mutableStateOf(false) }
    /** The hint panel's fresh reading as it opens (`show`): the panel moving on cancels it. */
    var hintReading by remember { mutableStateOf<Job?>(null) }
    /** The Settings' tab: Options each time they open (13 Dec 2026). */
    var settingsTab by remember { mutableStateOf(SettingsTab.Options) }
    var ambient by remember { mutableStateOf<Bitmap?>(null) }
    var resumeOK by remember { mutableStateOf(true) }
    var failedSlot by remember { mutableStateOf<Int?>(null) }
    var stoppedEarly by remember { mutableStateOf<Boolean?>(null) }
    // It stopped because ScummVM found no such game in the game's folder (PTScummVM.NO_GAME): where
    // its own launcher would have opened, the player is told what to do instead.
    var noGame by remember { mutableStateOf(false) }
    // The engine never answered while the card was up (the studio's Pixel, 1 Dec 2026: a start that
    // waited for ever on a session that never ended). The card never waits for ever: after
    // PlaySession.BOOT_LIMIT it says so plainly, with a way back.
    var stuckAtBoot by remember { mutableStateOf(false) }
    // The play screen has been dismissed (once only: leaving's deadline may race its save).
    var left by remember { mutableStateOf(false) }
    var quitting by remember { mutableStateOf(false) }
    var unloading by remember { mutableStateOf(1.0) }
    var lastAutosave by remember { mutableStateOf(0L) }
    var roomSeen by remember { mutableStateOf<Int?>(null) }
    var roomCheckpointDue by remember { mutableStateOf(false) }

    fun say(text: String, good: Boolean) {
        AppLog.note("notice", text)
        notice = Notice(text, if (good) "check" else "close", good)
        view.performHapticFeedback(if (good) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
    }

    /** A save came in: autosaves may run again, and the room it lands in is where you are. */
    fun loadedSave() { resumeOK = true; roomSeen = null; roomCheckpointDue = false; session.noteCanSave(false) }

    /** Continue opened `slot` though a newer save is there: one cut short (Library.continueSave passes
     *  it over). Said, so the player knows why play is a little further back: once the game is in
     *  sight (the boot card gone, and THE STORY SO FAR if it came up), never under either. */
    fun sayIfPassedOver(slot: Int) {
        val newest = library.latestSave(game) ?: return
        if (newest.slot == slot || !library.isCutShort(newest.slot, game)) return
        scope.launch {      // view-only: waits for this screen's card and recap, then says it here
            while (!cardDone || recap != null) delay(250)
            say(PlayWords.PASSED_OVER, good = true)
        }
    }

    /** The story so far after a Continue: its words when they're here, else the offer of them. The game
     *  is held under it only once its picture has come in (PlaySession.pictureSettles), never mid fade-in;
     *  the boot card covers the wait. */
    suspend fun greetWithRecap(found: Recap.Found) {
        when (found) {
            is Recap.Found.Words -> recap = RecapUp(text = found.text, source = found.source)
            is Recap.Found.Unwritten -> {
                if (!Installs.online) return
                recap = RecapUp(source = found.asking.source, offer = found.asking)
            }
        }
        session.pictureSettles()
        session.pause()
    }

    /** The recap goes: into play (its Resume, its hint), or back to the pause menu it was asked from. */
    fun endRecap(play: Boolean = true) {
        if (recap == null) return
        recap = null
        if (play) session.resume()
    }

    /** The player asked: Thinking until the words come; if none do, after a Continue the card goes and
     *  the game plays on, and from the pause menu it says they couldn't be fetched. */
    fun writeRecap(asking: Recap.Asking) {
        recap = recap?.copy(offer = null)
        val nudgeAI = session.nudgeAI
        AppWork.launch("the story so far") {
            val text = Recap.write(asking, game, nudgeAI)
            val up = recap ?: return@launch                  // already played on
            // None came: asked from the menu, the card says so (a tap always answers); after a Continue, play on.
            if (text != null) recap = up.copy(text = text)
            else if (up.fromMenu) recap = up.copy(text = RecapWords.UNREACHABLE, source = null)
            else endRecap()
        }
    }

    /** The story so far from the pause menu, told from where play is now: the asking is the tap itself.
     *  Nothing to tell yet (a game just begun): the card says so, never a button that does nothing. */
    fun showRecap() {
        val fromMenu = session.paused
        when (val found = Recap.find(game, session.recorder.journal, session.nudgeAI, hints)) {
            is Recap.Found.Words -> recap = RecapUp(fromMenu = fromMenu, text = found.text, source = found.source)
            is Recap.Found.Unwritten -> {
                recap = RecapUp(fromMenu = fromMenu, source = found.asking.source)
                writeRecap(found.asking)
            }
            null -> recap = RecapUp(fromMenu = fromMenu, text = RecapWords.NOT_YET)
        }
        session.pause()
    }

    /** The next of the five rotating autosaves: never twice within `minGap` seconds. */
    suspend fun autosave(minGap: Long = 15, wait: Double = 0.0): Boolean {
        if (!engine.supportsSaves || System.currentTimeMillis() - lastAutosave <= minGap * 1000) return false
        val before = lastAutosave
        lastAutosave = System.currentTimeMillis()
        return when (val r = session.save(SaveFiles.Kind.Auto, wait, library)) {
            is PlaySession.SaveResult.Saved -> { AppLog.note("autosave", "slot ${r.slot}"); true }
            PlaySession.SaveResult.NotCalm -> { lastAutosave = before; AppLog.note("autosave", "skipped, not calm"); false }
            PlaySession.SaveResult.Failed, PlaySession.SaveResult.NoRoom -> false
        }
    }

    /** Keeps the backdrop in step with the scene: a sample every 10 seconds (AmbientBackdrop
     *  crossfades it over 5). It runs whatever Behind the game says (the setting is only the shroud,
     *  AmbientBackdrop), so a step from Black shows this scene at once; the pause menu takes one as it
     *  opens (`menuFrame`). */
    suspend fun sampleAmbient() { if (!session.paused) engine.screenshot()?.let { ambient = it } }
    /** Behind the pause menu, this scene's frame when the backdrop has none yet, so the glow round
     *  the paused game is this scene's: the engine woken for it, as for the menu's listing. */
    suspend fun menuFrame() {
        if (!session.paused || ambient != null || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val frame = session.running { engine.screenshot() } ?: return
        if (session.paused) ambient = frame
    }
    /** After a load: clear to the game's theme background (its own darkest colour, never plain
     *  black: the studio's rule; plain black only as the player's Black, BackdropSetting), then a fresh
     *  sample once the picture has come in (PlaySession.pictureSettles). */
    suspend fun resetAmbient() { ambient = null; session.pictureSettles(); sampleAmbient() }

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

    /** The open panel pauses the game, if it's one that does. */
    fun pauseForPanel() {
        if (panel?.pausesOnPhone == true && !session.paused) { session.pause(); panelPaused = true }
    }

    /** One full reading: to the journal, then the hints, and THE END's doings if it brought them. */
    fun take(state: GameState) {
        session.recorder.observe(state)
        when (hints?.update(state)) {
            HintMatcher.EndEvent.Reached -> library.markEnding(game)             // THE END, reached live (Completion)
            HintMatcher.EndEvent.NewPlaythrough -> library.newPlaythrough(game)  // the game's own restart after it
            null -> {}
        }
    }

    /** The one way the side panel opens, shuts and switches (every button, close and dev step comes
     *  here; null shuts it). Opening one folds the Actions row and shuts the type box. A panel that
     *  pauses a phone's game (SidePanel.pausesOnPhone) pauses it, and the game picks up again when it
     *  goes. */
    fun show(next: SidePanel?) {
        if (next == panel || (next == SidePanel.Hint && hints == null)) return
        if (next != null) { shutTypeBox(); showActions = false }
        panel = next
        hintReading?.cancel(); hintReading = null
        if (panelPaused && next?.pausesOnPhone != true) { panelPaused = false; session.resume() }
        when (next) {
            SidePanel.Settings -> settingsTab = SettingsTab.Options   // the Settings always open on Options (13 Dec 2026)
            // A fresh reading as NudgeAI opens, so "Right here" is where you are now. The game
            // waits only once it's in: not in control, it's read again, the game running on, until control
            // is back or the matcher believes it (HintMatcher.IDLE_BEAT; an idle beat needs the game to end it).
            // Each read bounded (BoundedRead): one that never answers lets the sheet show what it has.
            SidePanel.Hint -> if (hints == null || !engine.supportsState) pauseForPanel() else {
                hints.looking = true
                hintReading = AppWork.launch("a reading for the hint sheet") {
                    val read = BoundedRead<GameState?>()
                    try {
                        while (true) {
                            read.answer(PlaySession.READ_LIMIT) { engine.captureState() }?.value?.let(::take)
                            if (!hints.state.inCutscene || hints.watching || panel != SidePanel.Hint) break
                            delay(100)
                        }
                    } finally { hints.looking = false }
                    pauseForPanel()
                }
            }
            null -> {}
        }
    }

    /** The bulb and the cog: their own panel shuts, any other opens in its place. */
    fun toggle(p: SidePanel) = show(if (panel == p) null else p)

    /** Fight mode on or off: the Actions row folds, the panel and the type box go, the pointer
     *  hides. Settings › Controls explains the keys (content/controls.json, "fight"). */
    fun toggleFight() {
        showActions = false
        if (!fighting) { shutTypeBox(); show(null) }
        fighting = !fighting
        mouse.fighting = fighting          // no pointer in a fight: every touch is the keypad's
    }

    /** The TV button pressed: back to the phone, to the TV, or, its TV not in reach, a wait for it (the
     *  pause menu says to open PointyClicky on it); pressed again while waiting, the wait ends. A phone
     *  can't wake a TV or open our app on it, so it never tries. */
    fun pressTV() {
        if (TVCast.tv != null) { TVCast.bringBack(); session.resume() }
        else if (TVCast.reachable != null) { tvWaiting = false; TVCast.throwToTV(); session.resume() }
        else tvWaiting = !tvWaiting
    }

    /** A keypad key down or up, straight to the game (FightPad). */
    fun fightKey(k: Int, down: Boolean) = engine.key(Fight.keycode(k), Fight.ascii(k), down)

    /** The play screen goes, once. */
    fun leave() {
        if (left) return
        left = true
        TVCast.gameEnded()                   // a cast ends with the game, however it's left (docs/tv/POC.md)
        dismiss()
    }

    fun quit() {
        if (quitting) return
        quitting = true
        TVCast.gameEnded()                   // Leave game: the TV back to its loop at once
        shutTypeBox()
        engine.onGameAsked = null
        // The bar runs down as the game shuts; the last notch waits for the save to be done.
        val bar = scope.launch { TitleCard.run(TitleCard.NOTCHES - 1, 1) { unloading = it } }   // view-only: the card's own bar running down
        // Leaving never waits for ever: an engine that doesn't answer the last save is left behind.
        AppWork.launch("leave the game: its deadline") {
            delay(LEAVE_LIMIT)
            if (left) return@launch
            AppLog.note("play", "leaving waited ${LEAVE_LIMIT / 1000} s for the engine; going anyway (${PTScummVM.sessionDescription})")
            leave()
        }
        AppWork.launch("leave the game") {
            // The engine is paused under the menu; wake it for the last save and the listing.
            session.running {
                if (resumeOK && !leavingForNewGame) autosave(wait = 4.0)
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

    /** Start again, confirmed from Rewind's very beginning (Library.startNewGame has kept where you
     *  were): no autosave on the way out (it would be the old run's, newest for Continue), then the
     *  screen goes and the shelf starts the game from the top (PlaySession.startAgain). */
    fun again() {
        leavingForNewGame = true
        session.startAgain = true
        quit()
    }

    /** Leaving the app (a call, the home screen, another app): an autosave, then pause. The save
     *  runs on the session's own scope, which outlives the Activity (Twin's mapping R5). */
    fun leaveApp() {
        if (session.paused || quitting) return
        AppLog.note("play", "leaving the front; saving and pausing")
        mouse.leave()                      // no button stays held while the app is away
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
        booted = true; show(null); session.resume(); rewinding = false
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { leaveApp() }
    // Left as the game came up, it goes on coming up: no pause menu over the card, nothing yet to pause.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (!booted && session.paused && recap == null) session.resume() }
    // Bank the time played so far: a game swiped away from Recents never reaches quit().
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { session.bankTime(library); app.apexx.pointyclicky.services.LastSession.away(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { app.apexx.pointyclicky.services.LastSession.away(false) }
    // A call or another app's sound: paused as leaving is (GameAudio, Twin's mapping R11).
    LaunchedEffect(Unit) { GameAudio.onFocus = { lost -> if (lost) leaveApp() } }

    // Back: whatever is over the game closes; the pause menu opens, or resumes the game.
    BackHandler(enabled = true) {
        when {
            quitting || !booted -> {}
            typist != null -> shutTypeBox()      // Back shuts the type box, as its ✕ (android/DECISIONS.md)
            panel == SidePanel.Hint -> show(null)
            rewinding && startingAgain -> startingAgain = false
            rewinding -> rewinding = false
            panel == SidePanel.Settings && !session.paused -> show(null)
            failedSlot != null || stoppedEarly != null -> {}
            recap != null -> endRecap()          // Back is the recap's Resume (android/DECISIONS.md, 20 Dec 2026)
            holdAsk -> {}                        // the Left hold card waits for its answer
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
    // The Left hold card, asked once as a game that plays best at Left hold opens at Right-click (HoldAsk).
    LaunchedEffect(Unit) { holdAsk = HoldAsk.due(game.id) }
    // Dev shortcuts (PlayView.swift's onAppear): DEBUG launch extras only (DevArgs is empty in release).
    LaunchedEffect(Unit) {
        if (DevArgs.has("-rewind")) rewinding = true
        if (DevArgs.has("-tray")) showActions = true
        if (DevArgs.has("-hints")) show(SidePanel.Hint)
        // `-typebox`: the type box open once the game is up; `-type-steps "…"`: its keys pressed (Typing.kt).
        if (DevArgs.has("-typebox")) scope.launch { delay(6000); openTypeBox() }   // view-only: opens this screen's own box
        DevArgs.value("-type-steps")?.let { steps -> AppWork.launch("dev -type-steps") { runTypeSteps(steps, { typist }, ::openTypeBox) } }
        // `-steps-live` (LiveSteps): the type box's steps as they are written to the dev mailbox's
        // live-type.txt; a line of just `quicksave`, `quickload`, `moment`, `skip`, `rewind`, `pause`, `recap`, `resume`, `tray`, `fight`, `hints`, `type`, `shortcut` (the game's own key in Actions: GameShortcut), `settings`, `menu` or `quit` presses that button,
        // `settings:controls` opens Settings on its Controls tab, `settings:close` shuts them, `hints:close` shuts NudgeAI,
        // `sound:<music|speech|effects>:<step>` sets a mixer step as its steps do,
        // `glow:N` sets Behind the game's step as the Settings' steps do,
        // `scanlines:off`, `scanlines:game` or `scanlines:everywhere` sets Scanlines as its Off | Game | Everywhere does,
        // `controls:direct` or `controls:trackpad` sets Controls as its Direct Touch | Trackpad does,
        // `touch:down:<id>:<x>/<y>`, `touch:move:…`, `touch:up:<id>`, `touch:wait:<ms>` is a finger as Direct Touch hears it (DirectPad.step),
        // `pad:down`, `pad:move:<dx>/<dy>`, `pad:up`, `pad:cancel` the trackpad's finger (TouchLayer's step; `pad:wait:<ms>` pauses between them),
        // `mouse:<in|out>:<x>/<y>[:left|:right]` is one event of a real mouse, in game pixels (PlayMouse.step).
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
                    "shortcut" -> GameShortcut.of(game.id).firstOrNull()?.let { engine.press(it) }   // the game's own key, as its Actions key presses it
                    "pause" -> session.pause()
                    "recap" -> showRecap()                 // as the pause menu's The story so far
                    "recap:close" -> endRecap()            // as its Resume
                    "manual" -> Manual.of(game)?.let { ManualReader.open(it, overPlay = true) }   // as the pause menu's The manual
                    "manual:close" -> ManualReader.closeOverPlay()                                          // as its ✕
                    "resume" -> session.resume()
                    "tray" -> showActions = !showActions
                    "fight" -> if (game.id in Fight.GAMES) toggleFight()
                    "tv" -> pressTV()                      // the pause menu's TV button
                    "hints" -> if (panel != SidePanel.Hint) show(SidePanel.Hint)   // as the bulb opens them
                    "hints:close" -> if (panel == SidePanel.Hint) show(null)
                    "settings" -> if (panel != SidePanel.Settings) show(SidePanel.Settings)   // as the cog opens them
                    "menu" -> if (session.paused && panel != SidePanel.Hint) session.resume() else session.pause()   // the Menu button itself (it toggles)
                    "settings:controls" -> { show(SidePanel.Settings); scope.launch { delay(300); settingsTab = SettingsTab.Controls } }   // view-only: this screen's own tab
                    "settings:close" -> if (panel == SidePanel.Settings) show(null)
                    "scanlines:off" -> ScanlinesSetting.where = ScanlinesSetting.OFF
                    "scanlines:game" -> ScanlinesSetting.where = ScanlinesSetting.GAME
                    "scanlines:everywhere" -> ScanlinesSetting.where = ScanlinesSetting.EVERYWHERE
                    "controls:trackpad" -> ControlsSetting.set(ControlsSetting.TRACKPAD)
                    "controls:direct" -> ControlsSetting.set(ControlsSetting.DIRECT)
                    "hold:left" -> HoldAction.setting.set(true, game.id)       // as Hold action's switch
                    "hold:right" -> HoldAction.setting.set(false, game.id)
                    else -> if (line.startsWith("sound:")) {
                                val parts = line.split(":")
                                val c = SoundSetting.Channel.entries.firstOrNull { it.raw == parts.getOrNull(1) }
                                val n = parts.getOrNull(2)?.toIntOrNull()
                                if (c != null && n != null) { SoundSetting.set(c, n); engine.applySound() }
                            }
                            else if (line.startsWith("glow:")) BackdropSetting.glow = line.drop(5).toIntOrNull() ?: BackdropSetting.glow
                            else if (line.startsWith("mouse:")) mouse.step(line)
                            else if (line.startsWith("touch:")) { direct.flipped = HoldAction.leftButton(game.id); direct.step(line) }
                            else if (line.startsWith("pad:wait:")) delay(line.drop(9).toLongOrNull() ?: 100)
                            else if (line.startsWith("pad:")) PadSteps.take?.invoke(line)
                            else runTypeSteps(line, { typist }, ::openTypeBox)
                }
            }
        }
        // Each `-x-after N` waits N seconds, then does it: one task each, as PlayView.swift's onAppear.
        fun secs(flag: String) = DevArgs.value(flag)?.toDoubleOrNull()?.let { (it * 1000).toLong() }
        secs("-quicksave-after")?.let { ms -> AppWork.launch("dev -quicksave-after") { delay(ms); quicksave() } }
        if (DevArgs.has("-settings")) scope.launch { delay(3000); show(SidePanel.Settings) }   // view-only: opens this screen's own Settings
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
        secs("-hints-after")?.let { ms -> scope.launch { delay(ms); show(SidePanel.Hint) } }   // view-only: this screen's own sheet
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
                val step = h.ready ?: return false
                val said = h.rungs(step)
                return said.nudge != null && said.hint != null
            }
            while (true) {
                while (!kept()) delay(500)
                show(SidePanel.Hint); delay(1000)
                if (kept()) break
                show(null); delay(1000)
            }
            Shot.reach(Shot.Mark.Hints)
        }
    }

    // Hold the boot card until the game itself is on screen, not ScummVM's own splash.
    LaunchedEffect(Unit) {
        // A Continue is on its way from the start, not from the moment it asks: in between, the game
        // coming up behind a finished card (or the card finishing) called the game booted, the load lost
        // its `force` and MI2's "Check one" refused it (the app left as the game came up, 21 Dec 2026:
        // "Couldn't open that save").
        continuing = session.slot != null
        var start = System.nanoTime()
        val read = BoundedRead<GameState?>()
        while (!engineUp) {
            // Null until the engine exists; null for ever for engines without state (the timer).
            // A read is a job the engine runs at its next poll: one that never answers (Kyrandia's
            // Continue that sat on the card, 9 Dec 2026: "never came up in 40 seconds", which only a
            // read that never returned can do, as the fallback below comes at 8 s) no longer holds the
            // card: after two seconds it's let go and the fallback timer counts on, the same read
            // waited on next time round (one at a time: BoundedRead).
            val answer = read.answer(PlaySession.READ_LIMIT) { engine.captureState() }
            if (answer == null) AppLog.note("play", "a state read didn't answer in ${PlaySession.READ_LIMIT / 1000} s (${PTScummVM.sessionDescription})")
            else if (answer.value != null) engineUp = true
            if (engineUp) break
            // The game stopped (its LaunchedEffect says so): nothing left to wait for.
            if (engine.exitCode != null) return@LaunchedEffect
            // The fallback counts from the engine being in play, which is when what it can do is known
            // (a slow start used to run out the clock first, and Continue asked an engine not yet there).
            if (!engine.featuresKnown) start = System.nanoTime()
            if (session.ran(start) > if (engine.supportsState) 8.0 else 3.5) { engineUp = true; break }
            delay(200)
        }
        // What the engine can do (supportsSaves, maxSaveSlot) arrives a moment after the engine
        // itself; an engine that names its room at once (the Coktel games) is "up" before it has:
        // wait for it, so Continue isn't passed over and the note below isn't lost (five seconds at most).
        val up = System.nanoTime()
        while (!engine.featuresKnown && session.ran(up) < 5) delay(100)
        // Continue: load the save now, while the card still covers the game's own opening, and
        // hold the card until the scene has changed.
        val slot = session.slot
        if (slot != null && engine.supportsSaves) {
            resumeOK = false
            // Away a while (Recap.AWAY_MS), the story so far, from that save's own journal: up by itself
            // when its words are here already, else offered (not with no way to reach NudgeAI).
            val saved = library.saves(game).firstOrNull { it.slot == slot }
            // dev: `-tv-cast`, the TV proof measures play, not the recap.
            val away = !DevArgs.has("-tv-cast") && (DevArgs.has("-recap-away") || (saved != null && System.currentTimeMillis() - saved.date.toEpochMilli() >= Recap.AWAY_MS))
            val found = if (away) Journal.load(game.id, slot)?.let { Recap.find(game, it, session.nudgeAI) } else null
            if (continueFrom(slot)) {
                loadedSave()
                sayIfPassedOver(slot)
                found?.let { greetWithRecap(it) }
            } else failedSlot = slot
        }
        continuing = false
        booted = cardDone && engineUp
        // Where this engine's save slots end, and whether it saves the game during play.
        library.remember(engine.maxSaveSlot, engine.supportsSaves, game.id)
    }
    // The card never waits for ever: an engine that hasn't answered by the limit is stuck.
    LaunchedEffect(Unit) {
        val start = System.nanoTime()
        while (!engineUp && session.ran(start) * 1000 < PlaySession.BOOT_LIMIT) delay(1000)
        if (engineUp || quitting || stoppedEarly != null) return@LaunchedEffect
        AppLog.note("play", "the engine never came up in ${PlaySession.BOOT_LIMIT / 1000} s (${PTScummVM.sessionDescription})")
        stuckAtBoot = true
        booted = true
    }

    // Scanlines are drawn by the TV while casting: a change here is told to it (TVCast.sendLook).
    LaunchedEffect(ScanlinesSetting.where) { TVCast.scanlinesChanged() }
    // Casting, nobody touches the phone for a while: the screen stays awake (iOS's isIdleTimerDisabled).
    val casting = TVCast.tv != null
    DisposableEffect(casting) { view.keepScreenOn = casting; onDispose { view.keepScreenOn = false } }

    // The game in play: whether its cursor is kept off the screen, said once (PlayMouse.boot).
    LaunchedEffect(booted) { if (booted) mouse.boot() }

    // The backdrop in step with the scene: a sample every 10 seconds (it crossfades over 5).
    LaunchedEffect(booted) { while (booted) { sampleAmbient(); delay(10_000) } }

    // The journal (every game) and the hints (walkthrough games) in step with the game: a state
    // reading every two seconds.
    LaunchedEffect(booted) {
        while (booted) {
            if (!session.paused) {
                if (engine.supportsState) {
                    engine.captureState()?.let(::take)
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
            /** The TV the game is playing on (docs/tv/POC.md): the phone is the deck alone, the controls
             *  the Trackpad whatever Controls says (never written to it), the Hold action as the game has it. */
            val castTV = TVCast.tv

            AmbientBackdrop(ambient)
            // The glow on a box of its own behind the picture, never round the game's surface (EngineSurface).
            Box(Modifier.align(Alignment.Center).devicePixels(pw, ph).pixelGlow())
            Box(Modifier.align(Alignment.Center).devicePixels(pw, ph)) {
                // Scaled to fit, drawn sharp (PixelScale.sharp; iOS's PlayView `drawn`): the engine at the
                // whole-pixel zoom under the fit, the system scaling the rest of the way smoothly.
                val drawn = PixelScale.sharp(scale, 1f)
                EngineSurface(Modifier.fillMaxSize(), buffer = IntSize(Math.round(engine.nativeWidth * drawn), Math.round(engine.nativeHeight * drawn))) { engine.start() }
                CRTOverlay(scale, Modifier.fillMaxSize())
            }
            // Its own lines, never the UI's (the scanline law; not while the start or leaving card hides it).
            Box(Modifier.align(Alignment.Center).devicePixels(pw, ph).ownScanlines(booted && !quitting))
            // The trackpad is the whole screen, glow and all, not only the picture (14 Nov            // 2026). The HUD sits above it. The sides are kept from Android's back gesture. (No
            // pointer, no click while the type box is open: its Overlay's dim takes every touch. Nor
            // in fight mode: every touch is the keypad's then, FightPad, never the pointer.)
            if (!fighting && castTV == null) TouchLayer(engine, scale, mouse, onTouch = { if (showActions) showActions = false }, playing = { fingerDown = it },
                direct = direct, picture = android.graphics.RectF(gutter, (h - ph) / 2, gutter + pw, (h + ph) / 2),
                flipped = { HoldAction.leftButton(game.id) }) {
                // A mouse or trackpad of the player's own: over the picture, while nothing is over the game
                // (iOS's `nothingOver`: no type box, dialog, pause or panel).
                val dialog = dialogUp(stoppedEarly != null, stuckAtBoot && !engineUp, failedSlot != null, rewinding, recap != null, booted, session.paused, panel, holdAsk)
                if (booted && typist == null && !dialog && !session.paused && panel == null && !quitting)
                    PointerSurface(mouse, Modifier.align(Alignment.Center).devicePixels(pw, ph))
            }
            // An edge swipe is a slide in the game, not a way out (iOS's defersSystemGestures in play; Kevin's
            // report, 24 Dec 2026): each side kept from the back gesture over the whole height and as wide as
            // the phone's own back-gesture edge (its sensitivity setting), at least EDGE_STRIP; the system's
            // 200 dp cap doesn't apply while the bars are stickily hidden, as they are here (PlayActivity).
            // The top and the foot ask for a second swipe by that same immersive mode.
            val density = androidx.compose.ui.platform.LocalDensity.current
            val gestures = WindowInsets.systemGestures
            val least = appToDevice(EDGE_STRIP)
            Box(Modifier.align(Alignment.CenterStart).devicePixels(maxOf(least, gestures.getLeft(density, LayoutDirection.Ltr).toFloat()), h).systemGestureExclusion())
            Box(Modifier.align(Alignment.CenterEnd).devicePixels(maxOf(least, gestures.getRight(density, LayoutDirection.Ltr).toFloat()), h).systemGestureExclusion())
            if (fighting && castTV == null) {
                // Fight mode over the game: the keypad's nine keys on the picture alone (FightPad).
                FightPad(Modifier.align(Alignment.Center).devicePixels(pw, ph), faint = Fight.faint, press = ::fightKey)
                // Their level, standing in the right-hand column between Actions and Hint (centred in
                // the gutter, level with the picture's middle). A phone's panel is a dialog over the
                // game, never beside it, so the column is never narrowed (iOS's `panelOpen`).
                FightKeysLevel(Modifier.align(Alignment.CenterEnd).gutterCentred(gutter))
            }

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
                for (shortcut in GameShortcut.of(game.id)) add(PlayButton(shortcut.icon, shortcut.label) { engine.press(shortcut) })
            }
            val menuUp = pauseMenuUp(session.paused, panel, rewinding, failedSlot != null, stoppedEarly != null, stuckAtBoot && !engineUp, recap != null, holdAsk && booted)
            val b = PlayButtons(
                // Menu toggles (13 Dec 2026): lit while its menu is up, tapped again it resumes;
                // on a phone the menu's dim covers it, and Back resumes.
                menu = PlayButton("pause", "Menu", active = menuUp, spoken = if (menuUp) "Resume" else "Pause") {
                    if (menuUp) session.resume() else session.pause()
                },
                settings = PlayButton(InGameSettingsWords.ICON, InGameSettingsWords.TITLE, active = panel == SidePanel.Settings) { toggle(SidePanel.Settings) },
                type = PlayButton("keys", "Type") { show(null); openTypeBox() },
                // Actions keeps its bolt, lit while its column is out. While fighting the Actions corner
                // becomes the Fight key: the fist, named Fight, lit, and a tap turns fight mode off.
                actions = if (fighting) PlayButton("fist", Fight.WORD, active = true, spoken = Fight.WORD) { toggleFight() }
                    else PlayButton("bolt", "Actions", active = showActions,
                        spoken = if (showActions) "Close quick actions" else "Quick actions") { showActions = !showActions },
                // Lit while NudgeAI is open (the stuck blink is gone: 13 Dec 2026).
                hint = if (hints == null) null else PlayButton("bulb", "Hint", active = panel == SidePanel.Hint) { toggle(SidePanel.Hint) },
                fight = if (game.id in Fight.GAMES) PlayButton("fist", Fight.WORD, active = fighting) { toggleFight() } else null,
                tray = tray,
            )
            // The Actions row's way out and back, in its one motion (PlayRules G8).
            val open by animateFloatAsState(if (showActions) 1f else 0f, tween(if (still) 0 else PlayRules.actionsMotion, easing = EaseOut), label = "actions")
            // The corner keys sit centred in the dead space either side of the game, not hugging the
            // screen's edges, a `Space.hud` from the top and the foot (the picture fills the height).
            // While a finger plays the game, the keys take no other: a second finger is the game's (TouchLayer's `playing`).
            if (castTV != null) {
                // Casting (docs/tv/POC.md): no game picture here (the engine draws none, PTScummVM.castStart);
                // its place kept, unseen, so bringing it back shows it at once. Over it, the deck alone: the
                // four keys in its corners (Actions wearing Fight while fighting) and its surface, the
                // trackpad, the actions or the fight keys. Settings, Hint and Type open as the phone's own.
                // Round the housing, the backdrop as it was, as on the iPhone: drawn again over the picture's
                // place, where the surface keeps the last frame it was given.
                AmbientBackdrop(ambient)
                val job = if (fighting) DeckJob.Fight else if (showActions) DeckJob.Actions else DeckJob.Pad
                CastDeck(game.id, listOfNotNull(b.menu, b.actions, b.settings, b.hint), job, toolbarHeld = fingerDown, feel = deckFeel,
                    trackpad = { m, _ ->
                        if (job == DeckJob.Pad) TouchLayer(engine, scale, mouse, m, playing = { fingerDown = it },
                            flipped = { HoldAction.leftButton(game.id) }, contact = deckFeel::take) {}
                    }) {
                    when (job) {
                        DeckJob.Actions -> DeckActions(b.row)
                        DeckJob.Fight -> FightPad(Modifier.fillMaxSize(), solid = true, press = ::fightKey)
                        DeckJob.Pad -> {}
                    }
                }
            } else CompositionLocalProvider(LocalHudHeld provides fingerDown) {
            PixelVStack(Modifier.fillMaxSize().pad(Edges.Vertical, Space.hud), spacing = 0f) {
                PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = 0f) {
                    PlayKey(b.menu, Modifier.gutterInset(Edges.Leading, gutter), named = false)
                    PixelSpacer()
                    // The Actions column: down from Actions, keys named at their left, where it clears
                    // the Hint key; else across the top (PlayRules G8). Type, then Fight: one that asks
                    // for a name, a code or a save's title is never a dead end.
                    Box(Modifier.gutterInset(Edges.Trailing, gutter), contentAlignment = Alignment.TopEnd) {
                        if (open > 0f) ActionsRow(b.row, b.actions, open, pictureHeight = ph,
                            Modifier.hangFromTopEnd(PlayRules.pad, -PlayRules.pad))
                        PlayKey(b.actions, named = false)
                    }
                }
                PixelSpacer()
                PixelHStack(Modifier.fillMaxWidth(), spacing = 0f) {
                    // Settings, bottom left, always (13 Dec 2026: the cog took the Controls button's place).
                    PlayKey(b.settings, Modifier.gutterInset(Edges.Leading, gutter), named = false)
                    PixelSpacer()
                    // Hints get their own corner: it's where PointyClicky+ is offered (7 Nov 2026).
                    b.hint?.let { PlayKey(it, Modifier.gutterInset(Edges.Trailing, gutter), named = false) }
                }
            }
            }

            AnimatedVisibility(notice != null, Modifier.fillMaxSize(),
                enter = slideInVertically() + fadeIn(), exit = slideOutVertically() + fadeOut()) {
                val n = notice ?: return@AnimatedVisibility
                OverlayRoom(VerticalEdge.Top) { PixelToast(n.text, icon = n.icon, color = if (n.good) theme.amber else theme.red) }
            }
            typist?.let { t -> Overlay { TypeBox("Type into the game", t.field, busy = t.sending, close = t::close, press = t::press) } }
            if (!booted) BootScreen(game, portraitHeld) { cardDone = true; booted = cardDone && engineUp && !continuing }
            LaunchedEffect(cardDone, engineUp, continuing) { if (cardDone && engineUp && !continuing && !booted) booted = true }

            if (menuUp && !quitting) {
                // As wide as the other in-play dialogs, so "Save this moment" fits whole (10 Nov 2026).
                Overlay {
                    PixelDialog("Paused", width = Space.wideDialog, footer = {
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                            // Resume the big button (the review, 9 Dec 2026; the iPhone's take-back); beside it, while a TV
                            // is connected (Setup › TV), the TV button, as tall as Resume (30 Dec 2026).
                            PixelHStack(Modifier.fillMaxWidth().height(IntrinsicSize.Min), spacing = Space.row) {
                                PixelButton("Resume", Modifier.weight(1f), icon = "play", style = PixelButtonStyle.Primary, fullWidth = true, big = true) { session.resume() }
                                if (TVCast.ON_THIS_DEVICE && TVCast.paired.isNotEmpty()) {
                                    TVButton(if (TVCast.tv != null) TVLamp.Lit else if (TVCast.reachable != null) TVLamp.Ready else if (tvWaiting) TVLamp.Waiting else TVLamp.Away) { pressTV() }
                                }
                            }
                            if (library.savesInOwnMenu(game)) {
                                PixelText("This game saves from its own menu. When it asks for a name or a code, tap Type.", face = PixelFace.Small, color = theme.muted, align = TextAlign.Center)
                            } else if (engine.supportsSaves) {
                                PixelHStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                                    PixelButton(RewindWords.SAVE_MOMENT, Modifier.weight(1f), icon = "star", fullWidth = true, label = RewindWords.SAVE_MOMENT_SPOKEN) {
                                        AppWork.launch("keep a moment") { keepMoment() }
                                    }
                                    PixelButton("Rewind", Modifier.weight(1f), icon = "clock", fullWidth = true,
                                        enabled = library.moments(game).isNotEmpty() || library.latestSave(game) != null,
                                        label = "Rewind, load a saved game") { rewinding = true }
                                }
                            }
                            // The story so far, any time (after Recap.AWAY_MS it opens by itself, or is offered).
                            // Beside it, the game's own manual when it has one (Manual.url), opened over the paused game.
                            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                                PixelButton(RecapWords.TITLE, Modifier.weight(1f), icon = "scroll", fullWidth = true) { showRecap() }
                                Manual.of(game)?.let { manual ->
                                    PixelButton(ManualWords.OPEN, Modifier.weight(1f), icon = "book", fullWidth = true) { ManualReader.open(manual, overPlay = true) }
                                }
                            }
                            // It only pauses (13 Dec 2026): Behind the game, Subtitles and Controls
                            // moved to the cog's Settings.
                            PixelButton("Leave game", icon = "door", style = PixelButtonStyle.Ghost, fullWidth = true) { quit() }
                        }
                    }) {
                        // A title and its caption, tight (STYLE.md: the grid), so the big Resume fits a phone whole.
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
                            PixelText(game.title.uppercase(), face = PixelFace.Display, color = theme.cream, align = TextAlign.Center)
                            // The pause card's line: what the latest save is and when.
                            val s = if (library.savesInOwnMenu(game)) null else library.latestSave(game)
                            // While the TV button waits for its TV, what to do instead (in the caption's place, so the card
                            // never grows): the TV coming into reach casts by itself, the pause menu going ends the wait.
                            if (tvWaiting) {
                                PixelText(TVWords.OPEN_ON_TV, face = PixelFace.Small, color = TVButtonLook.waiting)
                                val near = TVCast.reachable != null
                                LaunchedEffect(near) { if (near) pressTV() }
                                DisposableEffect(Unit) { onDispose { tvWaiting = false } }
                            } else PixelText(s?.let { "${SaveFiles.label(it.kind)} · ${Format.date(it.date)}" } ?: "In progress", face = PixelFace.Small, color = theme.muted)
                            if (library.percent(game) > 0) ProgressLine(game, ProgressStyle.Bar)
                        }
                    }
                }
            }
            // THE STORY SO FAR: a Continue's is up once the game's card has gone (until then nothing is,
            // though play is paused for it already: the pause menu came up over the card, 19 Dec            // 2026); one dialog at a time, after the game's end, a stuck start, a failed save and Rewind.
            val up = recap
            if (up != null && booted && !quitting && !rewinding && failedSlot == null && stoppedEarly == null && !(stuckAtBoot && !engineUp)) {
                RecapCard(game, up.text, up.source, ask = up.offer?.let { asking -> { writeRecap(asking) } },
                    hint = if (hints == null) null else ({ endRecap(); show(SidePanel.Hint) })) { endRecap() }
            }
            // The Left hold card (HoldAsk), once the game is up and the story so far has gone; play paused under it.
            val holdAskUp = holdAsk && booted && up == null && !quitting && !rewinding && failedSlot == null && stoppedEarly == null && !(stuckAtBoot && !engineUp)
            LaunchedEffect(holdAskUp) { if (holdAskUp) session.pause() }
            if (holdAskUp) HoldAskCard(game) { holdAsk = false; session.resume() }
            // A phone's Settings: over the game like the pause menu (the Overlay law), the game running
            // under the dim, which holds its input; its ✕ (or a tap on the dim) goes back to it.
            if (panel == SidePanel.Settings && !menuUp && !session.paused && !rewinding && failedSlot == null && stoppedEarly == null && !quitting) {
                InGameSettings(settingsTab, { settingsTab = it }, game, voice = game.hasVoice || Installer.Feature.Voice in library.features(game),
                    subtitles = SubtitlesSetting.reach(game, library.language(game)),
                    applySound = { engine.applySound() }, applySubtitles = { engine.setSubtitles(SubtitlesSetting.shown) }) { show(null) }
            }
            if (booted && failedSlot != null) {
                // Saves older than the one that failed, newest first; none cut short (SaveFiles.cutShort).
                val failed = failedSlot
                val all = library.saves(game)
                val at = all.indexOfFirst { it.slot == failed }
                val older = (if (at < 0) all else all.drop(at + 1)).filter { !library.isCutShort(it.slot, game) }.map { it.slot }
                Overlay {
                    PixelDialog("Couldn't open that save", footer = {
                        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) {
                            older.firstOrNull()?.let { o ->
                                PixelButton("Try the save before", icon = "folder", style = PixelButtonStyle.Primary, fullWidth = true) {
                                    session.resume()       // left while the last one failed: a load is asked of a running game
                                    AppWork.launch("try the save before") { if (continueFrom(o)) { loadedSave(); failedSlot = null; resetAmbient() } else failedSlot = o }
                                }
                            }
                            PixelButton("Start from the beginning", icon = "play", style = if (older.isEmpty()) PixelButtonStyle.Primary else PixelButtonStyle.Secondary, fullWidth = true) {
                                // The autosave is about to write over the save that wouldn't open: keep a copy first.
                                if (failed != null && library.keepCopy(failed, game) != null) say("Your old save is kept", true)
                                session.recorder.reset(fromStart = true)
                                resumeOK = true; failedSlot = null
                            }
                            PixelButton("Leave game", icon = "door", style = PixelButtonStyle.Ghost, fullWidth = true) { quit() }
                        }
                    }) { PixelText("Your saves are untouched. Pick what to do.", face = PixelFace.Small, color = theme.muted) }
                }
            }
            /** The game can't go on: what happened, and the one way back. */
            @Composable fun endDialog(title: String, text: String) = Overlay {
                PixelDialog(title, footer = {
                    PixelButton("Back to menu", icon = "door", style = PixelButtonStyle.Primary, fullWidth = true) { session.bankTime(library); leave() }
                }) { PixelText(text, face = PixelFace.Small, color = theme.muted) }
            }
            stoppedEarly?.let { early ->
                // A game that hit a fatal error keeps ScummVM's one engine for as long as the app runs
                // (PTScummVM.isBroken): no game starts again until the app is opened afresh, so that is
                // what it says, then and on every later start, never "files missing" (a player's report, 1.6.9).
                val broken = PTScummVM.isBroken
                endDialog(if (early && !broken) "This game won't start" else "The game stopped",
                    if (broken) "It hit a problem it couldn't get past. Close PointyClicky completely, then open it again to play. Your saves are kept."
                    else if (noGame) "PointyClicky couldn't find this game's files. Add the game again. If it came on more than one disc, pick the files from every disc in one go. Your saves are kept."
                    else if (early) "Some of its files are missing or damaged. Add it again from your download. Your saves are kept."
                    else "It hit a problem it couldn't get past. Your saves are kept; Continue picks up from the last one.")
            }
            if (stuckAtBoot && !engineUp && stoppedEarly == null) {
                endDialog("The game got stuck",
                    "It never finished starting. Close PointyClicky completely and open it again. Your saves are kept.")
            }
            // Its ✕ goes back to the pause menu, the game still paused; a rewind closes it and plays on.
            // The very beginning (where there's a save to come back from): where you are saved first,
            // then Start again's confirm in its place.
            if (rewinding && startingAgain) StartAgainDialog(game, close = { startingAgain = false }) { _, _ -> again() }
            else if (rewinding) RewindSheet(game, session, library, onLoaded = { loadedSave(); AppWork.launch("backdrop after a rewind") { resetAmbient() } },
                now = ambient,
                saveMoment = if (library.savesInOwnMenu(game) || !engine.supportsSaves) null else suspend { keepMoment() },
                back = { rewinding = false },
                startAgain = if (library.latestSave(game) == null) null else ({ startingAgain = true })) { rewinding = false; session.resume() }
            if (panel == SidePanel.Hint && hints != null) HintSheet(hints, session.nudgeAI, game) { show(null) }
            // Leaving: the start card again, its bar emptying while the game saves and shuts down.
            if (quitting) Box(Modifier.fillMaxSize().background(theme.ink).clearAndSetSemantics {}, contentAlignment = Alignment.Center) { TitleCard(game, unloading) }
        }
    }
}

/** What the one side panel holds (FramedPlay.swift's SidePanel): NudgeAI or the in-game Settings;
 *  on a phone each over the game. PlayView keeps one `panel` and opens, shuts and switches it in one
 *  place (`show`). */
enum class SidePanel {
    Hint, Settings;
    /** Over a phone's game it waits for the player: the hint sheet covers the game. The Settings
     *  never pause it. */
    val pausesOnPhone: Boolean get() = this == Hint
}

/** The pause menu is the dialog up over the game (iOS's PlayView `dialog` == .paused): the game
 *  paused, not by the hint sheet (that sheet is its own), and nothing that goes before it (the
 *  game's end, a stuck start, a save that won't open, Rewind, THE STORY SO FAR: before a Continue's
 *  card is up, nothing is; the Left hold card once the game is up). */
internal fun pauseMenuUp(paused: Boolean, panel: SidePanel?, rewinding: Boolean, failedLoad: Boolean, stopped: Boolean, stuck: Boolean,
                         recap: Boolean = false, holdAsk: Boolean = false): Boolean =
    paused && panel != SidePanel.Hint && !rewinding && !failedLoad && !stopped && !stuck && !recap && !holdAsk

/** A dialog is up over the game (iOS's PlayView `dialog` != nil, in its order): the game's end (stopped,
 *  stuck), a save that won't open, Rewind, THE STORY SO FAR (up once the card has gone; until then nothing
 *  is), the Left hold card (once the game is up), the pause menu (not while the hint sheet paused the
 *  game), the phone's Settings. */
internal fun dialogUp(stopped: Boolean, stuck: Boolean, failedLoad: Boolean, rewinding: Boolean, recap: Boolean, booted: Boolean,
                      paused: Boolean, panel: SidePanel?, holdAsk: Boolean = false): Boolean =
    stopped || stuck || failedLoad || rewinding || if (recap) booted else (holdAsk && booted) || (paused && panel != SidePanel.Hint) || panel == SidePanel.Settings

/** Centred in the gutter beside the picture (`gutter` in device pixels), as iOS's FightKeysLevel's
 *  `position(x: p.maxX + p.minX / 2)`: the content's own width taken from the gutter, half each side. */
private fun Modifier.gutterCentred(gutter: Float): Modifier = layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
    val g = gutter.roundToInt()
    layout(g, p.height) { p.place((g - p.width) / 2, 0) }
}

private data class Notice(val text: String, val icon: String, val good: Boolean, val id: Long = System.nanoTime())

/** The sides kept from Android's back gesture, in pixels (Twin's mapping: a full-screen game). */
private const val EDGE_STRIP = 16f
/** The longest leaving waits for its last save before the screen goes regardless (iOS: leaveLimit). */
private const val LEAVE_LIMIT = 15_000L
/** The store's bridge shot (Shot.swift): Monkey Island 2's first room you play in, the cursor in the night sky. */
private const val SHOT_BRIDGE_ROOM = 7
private val SHOT_SKY = PointF(112f, 30f)
private const val SHOT_SETTLE = 8000L

/** The recap up over the game (PlayView's `recap`): its words, null while NudgeAI is writing them or they're only offered (`offer`). */
private data class RecapUp(val fromMenu: Boolean = false, val text: String? = null, val source: AnswerSource? = null, val offer: Recap.Asking? = null)

/** The play screen's own words (iOS's PlayView statics). */
object PlayWords {
    /** Continue passed over a newer save cut short (through the copy editor, 28 Dec 2026). */
    const val PASSED_OVER = "Your newest save was cut short. You're back at the one before."
}
