// Android: play/PlayView.kt, play/PlayActivity.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import CoreImage

/// Full-screen play. The game surface fills the screen's height in the
/// middle (PixelScale.fill, any phone, any game resolution); around it the screen glows with the colours of the scene itself,
/// so each game feels like it owns the phone rather than sitting in a window.
///
/// Corners: pause (top-left), the actions tray (top-right: quicksave,
/// quickload, skip), the controls guide (bottom-left, unless hidden from the
/// guide itself), hints (bottom-right, on games with a walkthrough).
/// Saving (decided 8 Nov 2026, see SaveFiles): Quicksave and Quickload in the
/// tray; Save this moment and Rewind in the pause menu; autosaves behind the
/// scenes on entering a new room, on quitting and on leaving the app.
struct PlayView: View {
    @Environment(\.displayScale) private var displayScale
    @Environment(Library.self) var library
    @Environment(Settings.self) private var settings
    /// The game's colours, for every bit of chrome drawn over it.
    private var theme: Theme { Theme.for(game) }

    let game: Game
    // library, session, engine, booted, resumeOK, failedSlot and quit() aren't
    // private: the DEBUG sign-off (PlayView+Signoff.swift) reads them.
    @State var session: PlaySession
    var engine: any GameEngine { session.engine }
    @State var booted = false                           // card done and the engine drawing the game
    @State private var continuing = false               // Continue is still opening the save: the card stays up
    @State private var cardDone = false
    @State private var engineUp = false
    @State private var outcome = Outcome()               // success / failure haptic for saves and loads
    @State private var notice: Notice?                   // "Quicksaved" and friends, shown over the game
    private struct Notice: Equatable { let text: String; let icon: String; let good: Bool; let id = UUID() }
    @State private var showActions = false
    @State private var rewinding = false
    /// The controls guide (the bottom-left button or the pause menu).
    @State private var showControls = false
    /// Opened from the corner button (not the pause menu): closing it resumes the game.
    @State private var guideResumes = false
    @AppStorage(ControlsGuide.buttonKey) private var controlsButton = true
    @State private var stuckFor = 0             // seconds of play with no new room or step
    @State private var progressMark = ""        // what "progress" looked like at the last reading
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Five minutes of play without a new room or a finished step: the bulb lights up.
    private var stuck: Bool { hints != nil && stuckFor >= Self.stuckAfter }
    /// Dev: `-stuck-after <seconds>` to see the glow without waiting.
    private static let stuckAfter: Int = {
        if let n = (DevArgs.value("-stuck-after").flatMap { Int($0) }) { return n }
        return 300
    }()
    @State private var ambient: UIImage?
    var hints: HintMatcher? { session.hints }
    @State var showHints = false
    /// Whether autosaves may be written. Off while a Continue hasn't been
    /// confirmed to load, so a failed load never rotates over the real resume point.
    @State var resumeOK = true
    /// A Continue whose save didn't open: the slot, so the player can choose.
    @State var failedSlot: Int?
    /// The engine stopped by itself: true if before the game ever drew (its
    /// files are missing or damaged), false if mid-game. nil while it runs.
    @State private var stoppedEarly: Bool?
    @State private var quitting = false
    /// Leaving: the bar on the shutdown card, emptying from full (15 Nov 2026).
    @State private var unloading = 1.0
    init(game: Game, slot: Int? = nil, copy: DetectedCopy? = nil) {
        self.game = game
        // SwiftUI constructs this view on every re-render of its parent and keeps
        // only the first @State. The session box is cheap; the engine inside it
        // is made once, on first use, so no throwaway engine ever exists.
        _session = State(initialValue: PlaySession(game: game, slot: slot, copy: copy))
    }

    var body: some View {
        GeometryReader { geo in
            let scale = PixelScale.fill(native: engine.nativeSize, in: geo.size)
            let size = CGSize(width: engine.nativeSize.width * scale, height: engine.nativeSize.height * scale)
            // Everything drawn over the game is at the app's pixel (set by the
            // play host's .pixelGrid()), which is the VGA game's own; a 640×480
            // title's picture is finer than its chrome.
            ZStack {
                AmbientBackdrop(image: ambient, tint: theme.amber)
                ZStack(alignment: .topLeading) {
                    surface(scale: scale)
                    CRTOverlay(lineHeight: scale)
                }
                .frame(width: size.width, height: size.height)
                .pixelGlow()
                // The trackpad is the whole screen, glow and all, not only the picture
                // (14 Nov 2026): it moves the pointer by how far a finger slides,
                // never by where it lands. Every game, Grim too. The HUD sits above it.
                TouchLayer(engine: engine, scale: scale, onTouch: touched)
                    .frame(width: geo.size.width, height: geo.size.height)
                hud(gutter: (geo.size.width - size.width) / 2)
                if let notice {
                    PixelVStack {
                        PixelToast(message: notice.text, icon: notice.icon, color: notice.good ? theme.amber : theme.red)
                            .pad(.top, Space.panel)
                        Spacer()
                    }
                    .transition(.move(edge: .top).combined(with: .opacity))
                    .allowsHitTesting(false)
                }
                if !booted { BootScreen(game: game) { cardDone = true; booted = cardDone && engineUp && !continuing } }
                if session.paused, !rewinding, !showHints, !showControls, failedSlot == nil { pauseMenu }
                if showControls {
                    ControlsSheet(game: game) {
                        showControls = false
                        if guideResumes { guideResumes = false; session.resume() }
                    }
                }
                if booted, failedSlot != nil { failedLoadDialog }
                if let early = stoppedEarly { stoppedDialog(early: early) }
                if rewinding {
                    RewindSheet(game: game, session: session,
                                onLoaded: { loadedSave(); Task { await resetAmbient() } }) { rewinding = false; session.resume() }
                }
                if showHints, let hints {
                    HintSheet(matcher: hints, nudgeAI: session.nudgeAI, game: game) { showHints = false; session.resume() }
                }
                // Leaving: the start card again, its bar emptying while the game saves and shuts down.
                if quitting {
                    ZStack { theme.ink.ignoresSafeArea(); TitleCard(game: game, progress: unloading) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .background(theme.ink)
        .environment(\.theme, theme)
        .ignoresSafeArea()
        .statusBarHidden()
        .persistentSystemOverlays(.hidden)
        .animation(.easeOut(duration: 0.2), value: notice)
        .task(id: notice?.id) {
            guard notice != nil else { return }
            try? await Task.sleep(for: .seconds(2.2))
            notice = nil
        }
        .onChange(of: engine.exitCode) { _, code in engineEnded(code) }
        // Sheets and hints pause without saving (opening Load must not
        // replace the save you came to load); leaving the app saves first.
        .sensoryFeedback(.impact(flexibility: .soft), trigger: session.paused)
        .sensoryFeedback(trigger: outcome) { _, o in o.ok ? .success : .error }
        .onChange(of: rewinding) { _, r in if r { session.pause() } else { session.resume() } }
        .onChange(of: showHints) { _, h in
            guard h else { return }
            session.pause()
            // A fresh reading as the sheet opens, so "Right here" is where you are now.
            Task { if let hints, engine.supportsState, let state = await engine.captureState() { session.recorder.observe(state); hints.update(state) } }
        }
        // Leaving the app. The play screen is presented in its own controller
        // (Orientation), where SwiftUI's scenePhase never changes, so it
        // listens to the app itself.
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willResignActiveNotification)) { _ in
            NSLog("play: leaving the front; saving and pausing")
            leaveApp()
        }
        // Bank the time played so far: an app closed from the switcher never reaches quit().
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in
            session.bankTime(library)
        }
        .onAppear {
            #if DEBUG
            // Dev shortcuts for screenshots: `-rewind`, `-tray`.
            if DevArgs.has("-rewind") { rewinding = true }
            if DevArgs.has("-tray") { showActions = true }
            // `-quicksave-after N`: press Quicksave after N seconds, to see the notice.
            if let secs = (DevArgs.value("-quicksave-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); await quicksave() }
            }
            if DevArgs.has("-hints") { showHints = true }
            // `-play <game> -guide`: the controls guide over the game, as the corner button opens it.
            if DevArgs.has("-guide") { Task { try? await Task.sleep(for: .seconds(3)); openGuide() } }
            // `-quickload-after N`: press Quickload after N seconds.
            if let secs = (DevArgs.value("-quickload-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); await quickload() }
            }
            // `-moment-after N`: press Save this moment after N seconds.
            if let secs = (DevArgs.value("-moment-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); await keepMoment() }
            }
            // `-skip-after N`: press Skip after N seconds (past a long intro, for save tests).
            if let secs = (DevArgs.value("-skip-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); engine.skip() }
            }
            // `-quit-after N`: quit to the menu after N seconds, to test the way out.
            if let secs = (DevArgs.value("-quit-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); quit() }
            }
            // `-clicks-after N -clicks "x,y;x,y"`: left clicks at game pixels, three seconds apart (a talk's line, a door).
            if let secs = (DevArgs.value("-clicks-after").flatMap { Double($0) }) {
                Task {
                    try? await Task.sleep(for: .seconds(secs))
                    for p in DevArgs.points("-clicks") {
                        engine.hover(at: p); try? await Task.sleep(for: .milliseconds(400))
                        engine.click(.left, at: p); try? await Task.sleep(for: .seconds(3))
                    }
                }
            }
            if let secs = (DevArgs.value("-hints-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); showHints = true }
            }
            // `-signoff` / `-signoff-continue`: the per-game sign-off (tools/signoff).
            if DevArgs.has("-signoff") { Task { await signoffSave() } }
            if DevArgs.has("-signoff-continue") { Task { await signoffContinue() } }
            // `-shot bridge` / `-shot nudge` (Shot): the store's play scenes, once the save is in.
            if Shot.inGame { Task { await shotScene() } }
            // `-load N`: load a save slot once the game is up, for testing from a known spot.
            if let slot = (DevArgs.value("-load").flatMap { Int($0) }) {
                Task { try? await Task.sleep(for: .seconds(6)); _ = await engine.load(slot: slot) }
            }
            #endif
        }
        .task(id: booted) { if booted { await refreshAmbient() } }
        .task(id: booted) { if booted { await watchState() } }
        // Hold the boot card until the game itself is on screen, not ScummVM's
        // own start-up splash (longer now that the MT-32 ROMs load first).
        .task {
            let start = Date.now
            while !engineUp {
                // Nil until the engine exists; nil forever for engines without state support (fallback timer).
                if await engine.captureState() != nil { engineUp = true; break }
                if Date.now.timeIntervalSince(start) > (engine.supportsState ? 8 : 3.5) { engineUp = true; break }
                try? await Task.sleep(for: .milliseconds(200))
            }
            // Continue: load the save now, while the card still covers the
            // game's own opening, and hold the card until the scene has changed.
            if let slot = session.slot, engine.supportsSaves {
                resumeOK = false
                continuing = true
                if await continueFrom(slot) { loadedSave() } else { failedSlot = slot }
                continuing = false
            }
            booted = cardDone && engineUp
            // Where this engine's save slots end (SaveFiles lays them out under it),
            // and whether it saves the game during play (library.savesInOwnMenu).
            library.remember(maxSlot: engine.maxSaveSlot, engineSaves: engine.supportsSaves, for: game.id)
        }
    }

    /// First contact with the game: the tray folds away.
    private func touched() { if showActions { showActions = false } }

    private func surface(scale: CGFloat) -> some View {
        EngineSurface(engine: engine)
            .frame(width: engine.nativeSize.width * scale, height: engine.nativeSize.height * scale)
    }

    /// Keeps the backdrop in step with the scene: a sample every 10 seconds
    /// (AmbientBackdrop crossfades it over 5). A load cuts it to black first, so
    /// the old scene's colours are never beside the new one; the next sample fills it in.
    private func sampleAmbient() async {
        guard !session.paused, let frame = await engine.screenshot() else { return }
        ambient = frame
    }

    private func refreshAmbient() async {
        while !Task.isCancelled {
            await sampleAmbient()
            try? await Task.sleep(for: .seconds(10))
        }
    }

    /// After a load: clear to the game's theme background (its own darkest
    /// colour, never plain black: the studio's rule), then a fresh sample once the
    /// scene has settled.
    private func resetAmbient() async {
        withAnimation(.none) { ambient = nil }
        try? await Task.sleep(for: .seconds(1))
        await sampleAmbient()
    }

    /// Keeps the journal (every game) and the hints (walkthrough games) in
    /// step with the game: a state reading every two seconds.
    private func watchState() async {
        while !Task.isCancelled {
            if !session.paused {
                if engine.supportsState, let state = await engine.captureState() {
                    session.recorder.observe(state)
                    hints?.update(state)
                } else if case let room = await engine.currentRoom(), room >= 0 {
                    // Engines without the full reader: just the room, which is all a room map needs.
                    var state = GameState(); state.room = room
                    session.recorder.observe(state)
                }
                // A new room is a checkpoint: an autosave once the game allows one
                // (not mid-cutscene), at most every 30 seconds so a dash through a
                // corridor doesn't write five.
                let j = session.recorder.journal
                if j.lastRoom >= 0, j.lastRoom != roomSeen {
                    if roomSeen != nil { roomCheckpointDue = true }
                    roomSeen = j.lastRoom
                }
                // Calm: whether the game would allow a save, noted every tick.
                if engine.supportsSaves { session.noteCanSave(await engine.canSaveNow()) }
                // A save from the game's own menu gets this moment's journal.
                if engine.supportsSaves { session.noteOwnSaves(library: library) }
                if roomCheckpointDue, booted, resumeOK, session.isCalm, await autosave(minGap: 30) { roomCheckpointDue = false }
                // Progress is a new room or a finished step; play without either counts towards
                // "stuck", but not while the player isn't in control (HintMatcher.watching).
                let mark = "\(j.visitedRooms.count)/\(j.done.count)"
                if mark != progressMark { progressMark = mark; stuckFor = 0 } else if hints?.watching != true { stuckFor += 2 }
            }
            try? await Task.sleep(for: .seconds(2))
        }
    }

    /// The corner buttons sit centred in the dead space either side of the
    /// game, not hugging the screen edges. `gutter` is that space's width.
    private func hud(gutter: CGFloat) -> some View {
        let tint = theme.amber
        return PixelVStack {
            PixelHStack(alignment: .top) {
                HUDButton(icon: "pause", tint: tint) { session.pause() }
                    .gutterInset(.leading, gutter)
                Spacer()
                actionsTray(tint: tint)
                    .gutterInset(.trailing, gutter)
            }
            Spacer()
            PixelHStack {
                // How to play this game, bottom left (15 Nov 2026), unless hidden in the guide.
                if controlsButton {
                    HUDButton(icon: "g-tap", tint: tint) { openGuide() }
                        .accessibilityLabel("Controls")
                        .gutterInset(.leading, gutter)
                }
                Spacer()
                // Hints get their own corner: it's where PointyClicky+ is offered (7 Nov 2026).
                if hints != nil {
                    // Lit, blinking slowly like a cursor, when the player seems stuck
                    // (steady with Reduce Motion); a tap resets it.
                    PhaseAnimator(stuck && !reduceMotion ? [true, false] : [stuck]) { lit in
                        HUDButton(icon: "bulb", tint: tint, active: lit) { showActions = false; showHints = true; stuckFor = 0 }
                    } animation: { _ in .linear(duration: 0.8) }
                        .accessibilityLabel(stuck ? "Hint. You might be stuck" : "Hint")
                        .gutterInset(.trailing, gutter)
                }
            }
        }
        .pad(.vertical, Space.hud)
        .animation(.easeOut(duration: 0.18), value: showActions)
        .animation(.easeOut(duration: 0.3), value: stuck)
    }

    /// Everything the keyboard used to be for, as a few buttons that fold out.
    /// Quicksave and Quickload, the way emulators do them: one tap each, five
    /// rotating quicksaves, Quickload the newest. Kept moments and Rewind live
    /// in the pause menu.
    private func actionsTray(tint: Color) -> some View {
        PixelVStack(alignment: .trailing, spacing: Space.row) {
            HUDButton(icon: showActions ? "close" : "bolt", tint: tint, active: showActions) { showActions.toggle() }
            if showActions {
                Group {
                    if engine.supportsSaves {
                        trayRow("Quicksave", icon: "disk", tint: tint) { Task { await quicksave() } }
                        trayRow("Quickload", icon: "folder", tint: tint) { Task { await quickload() } }
                    }
                    if engine.canSkip { trayRow("Skip", icon: "skip", tint: tint) { engine.skip() } }
                }
                .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
    }

    /// One tray action: the label sits to the left of its button, in the game's colour.
    private func trayRow(_ label: String, icon: String, tint: Color, action: @escaping () -> Void) -> some View {
        PixelHStack(spacing: Space.gap) {
            GlassLabel(label)
            HUDButton(icon: icon, tint: tint, action: action)
        }
    }

    /// The next of the five rotating quicksave slots, named with the device and
    /// the time (kept in the save; the lists show the kind and the date).
    private func quicksave() async {
        // At once if the game is calm; otherwise a beat later, once it settles.
        switch await session.save(.quick, wait: 10, library: library, settling: { say("Saving when the scene settles…", good: true) }) {
        case .saved: say("Quicksaved", good: true)
        case .notCalm: say("Can't save during this scene", good: false)
        case .failed: say("Quicksave failed", good: false)
        }
    }

    /// "Save this moment": a kept save, never rotated over, in the next free slot.
    private func keepMoment() async {
        let result = await session.running { await session.save(.kept, wait: 10, library: library) }
        if case .saved = result { say("Moment kept", good: true) } else { say("Can't save during this scene", good: false) }
    }

    private func quickload() async {
        guard let newest = library.newestQuicksave(for: game) else { say("No quicksave yet", good: false); return }
        let ok = await session.load(slot: newest.slot, library: library)
        say(ok ? "Quicksave loaded" : "Couldn't load the quicksave", good: ok)
        if ok { loadedSave(); await resetAmbient() }
    }

    // MARK: Overlays

    private var pauseMenu: some View {
        Overlay {
            // As wide as the other in-play dialogs, so "Save this moment" fits whole (10 Nov 2026).
            PixelDialog(title: "Paused", width: Space.wideDialog, footer: AnyView(pauseButtons)) {
                PixelVStack(spacing: Space.row) {
                    PixelText(game.title.uppercased(), face: .display, color: theme.cream)
                        .multilineTextAlignment(.center)
                    PixelText(currentLocation, face: .small, color: theme.muted)
                    if library.percent(for: game) > 0 { ProgressLine(game: game, style: .bar).pad(.vertical, Space.tight) }
                }
                .frame(maxWidth: .infinity)
            }
        }
    }

    /// The pause menu's buttons, fixed below the game's name and where you are.
    private var pauseButtons: some View {
        PixelVStack(spacing: Space.row) {
            PixelButton("Resume", icon: "play", style: .primary, fullWidth: true) { session.resume() }
            if library.savesInOwnMenu(game) {
                PixelText("This game saves from its own menu.", face: .small, color: theme.muted)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            } else if engine.supportsSaves {
                PixelHStack(spacing: Space.row) {
                    PixelButton("Save this moment", icon: "star", fullWidth: true) { Task { await keepMoment() } }
                        .accessibilityLabel("Save this moment, save game")
                    PixelButton("Rewind", icon: "clock", fullWidth: true) { rewinding = true }
                        .accessibilityLabel("Rewind, load a saved game")
                        .disabled(library.moments(for: game).isEmpty)
                }
            }
            PixelButton("Controls", icon: "pointer", style: .ghost, fullWidth: true) {
                showControls = true
            }
            leaveButton
        }
    }

    /// The guide from the corner button: the game waits while it's open.
    private func openGuide() {
        if !session.paused { session.pause(); guideResumes = true }
        showControls = true
    }


    /// The way out of a game: the pause menu's, and a save that won't open's.
    private var leaveButton: some View {
        PixelButton("Leave game", icon: "close", style: .ghost, fullWidth: true) { quit() }
    }

    /// The pause card's line: what the latest save is and when.
    private var currentLocation: String {
        guard !library.savesInOwnMenu(game), let s = library.latestSave(for: game) else { return "In progress" }
        return "\(SaveFiles.label(s.kind)) · \(Format.date(s.date))"
    }

    /// A word over the game, with the matching haptic: the player should never
    /// wonder whether a quicksave took.
    private func say(_ text: String, good: Bool) {
        NSLog("notice: %@", text)
        notice = Notice(text: text, icon: good ? "check" : "close", good: good)
        outcome.report(good)
    }

    /// Loads a save at boot (or an older one after a failure) and confirms it took.
    private func continueFrom(_ slot: Int) async -> Bool {
        await session.load(slot: slot, force: !booted, verify: true, library: library)
    }

    /// Leaving the app (a call, the home screen, another app): an autosave, then
    /// pause. iOS is asked for time to finish it; it takes a fraction of a
    /// second, and we let go after five seconds whatever happens.
    private func leaveApp() {
        guard !session.paused else { return }
        let task = UIApplication.shared.beginBackgroundTask(withName: "autosave") {}
        let end = { UIApplication.shared.endBackgroundTask(task) }
        // Five seconds at most; cancelled (and so never ending it twice) once the save is done.
        let deadline = Task { if (try? await Task.sleep(for: .seconds(5))) != nil { end() } }
        session.pause {
            if booted, resumeOK { _ = await autosave(wait: 3) }
            deadline.cancel()
            end()
        }
    }

    /// Saves older than the one that failed, newest first.
    private var olderSaves: [Int] {
        guard let failed = failedSlot else { return [] }
        let all = library.saves(for: game)
        guard let at = all.firstIndex(where: { $0.slot == failed }) else { return all.map(\.slot) }
        return all[(at + 1)...].map(\.slot)
    }

    private var failedLoadDialog: some View {
        Overlay {
            PixelDialog(title: "Couldn't open that save", footer: AnyView(failedLoadButtons)) {
                PixelText("Your saves are untouched. Pick what to do.", face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// What to do about a save that won't open, fixed below the line that says so.
    private var failedLoadButtons: some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            if let older = olderSaves.first {
                PixelButton("Try the save before", icon: "folder", style: .primary, fullWidth: true) {
                    Task {
                        if await continueFrom(older) { loadedSave(); failedSlot = nil; await resetAmbient() }
                        else { failedSlot = older }
                    }
                }
            }
            PixelButton("Start from the beginning", icon: "play", style: olderSaves.isEmpty ? .primary : .secondary, fullWidth: true) {
                // The autosave is about to write over the save that wouldn't open: keep a copy first.
                if let failed = failedSlot, library.keepCopy(of: failed, for: game) != nil {
                    say("Your old save is kept", good: true)
                }
                session.recorder.reset(fromStart: true)
                resumeOK = true; failedSlot = nil
            }
            leaveButton
        }
    }

    /// A save came in: autosaves may run again, and the room it lands in is
    /// where you are, not a room you entered (no checkpoint straight after a load).
    private func loadedSave() {
        resumeOK = true
        roomSeen = nil
        roomCheckpointDue = false
        session.noteCanSave(false)       // a fresh scene: calm is measured again from here
    }

    @State private var lastAutosave = Date.distantPast
    @State private var roomSeen: Int?
    @State private var roomCheckpointDue = false
    /// The next of the five rotating autosaves: behind the scenes, for Continue.
    /// Written on entering a new room, on quitting and on leaving the app;
    /// never twice within `minGap` seconds. True if one was written.
    /// `wait`: how long it may wait for calm (leaving the app, quitting);
    /// 0 means only if it's calm now.
    @discardableResult
    private func autosave(minGap: TimeInterval = 15, wait: TimeInterval = 0) async -> Bool {
        guard engine.supportsSaves, Date.now.timeIntervalSince(lastAutosave) > minGap else { return false }
        // Marked at once, so a second call while this one runs (quitting during a checkpoint) doesn't write another.
        let before = lastAutosave
        lastAutosave = .now
        switch await session.save(.auto, wait: wait, library: library) {
        case .saved(let slot): NSLog("autosave: slot %d", slot); return true
        case .notCalm: lastAutosave = before; NSLog("autosave: skipped, not calm"); return false
        case .failed: return false
        }
    }

    /// The engine ended without being asked (ScummVM couldn't open a file,
    /// or hit an error mid-game): say so plainly instead of a black screen.
    private func engineEnded(_ code: Int32?) {
        guard let code, !quitting, stoppedEarly == nil else { return }
        if code == 0, engineUp { quit(); return }        // the game's own Quit
        stoppedEarly = !engineUp
        booted = true; session.resume(); rewinding = false; showHints = false
    }

    private func stoppedDialog(early: Bool) -> some View {
        Overlay {
            PixelDialog(title: early ? "This game won't start" : "The game stopped", footer: AnyView(
                PixelButton("Back to menu", icon: "close", style: .primary, fullWidth: true) {
                    session.bankTime(library)
                    Orientation.dismissPlay()
                })) {
                PixelText(early ? "Some of its files are missing or damaged. Add it again from your download. Your saves are kept."
                                : "It hit a problem it couldn't get past. Your saves are kept; Continue picks up from the last one.",
                          face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    func quit() {
        quitting = true
        // The bar runs down as the game shuts; the last notch waits for the save to be done.
        let bar = Task { await TitleCard.run(from: TitleCard.notches - 1, to: 1) { unloading = $0 } }
        Task {
            // The engine is paused under the menu; wake it for the last save and the listing.
            await session.running {
                if resumeOK { await autosave(wait: 4) }
                if engine.supportsSaves { library.syncSaves(game, with: await engine.listSaves()) }
            }
            CloudSaves.shared.sync(library, only: game)
            if let p = Progress.of(game.id, journal: session.recorder.journal), p > 0 { library.setHintProgress(game, p) }
            session.bankTime(library)
            await bar.value
            unloading = 0
            try? await Task.sleep(for: .milliseconds(250))     // the empty bar on screen, then gone
            Orientation.dismissPlay()
        }
    }
}

/// A counter that carries whether the last thing worked, so one
/// `sensoryFeedback` can play success or error.
struct Outcome: Equatable {
    var n = 0
    var ok = true
    mutating func report(_ ok: Bool) { n += 1; self.ok = ok }
}
