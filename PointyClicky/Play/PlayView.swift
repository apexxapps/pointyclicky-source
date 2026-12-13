// Android: play/PlayView.kt, play/PlayActivity.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import CoreImage

/// Full-screen play. The game surface fills the screen's height in the
/// middle (PixelScale.fill, any phone, any game resolution); around it the screen glows with the colours of the scene itself,
/// so each game feels like it owns the phone rather than sitting in a window.
///
/// Corners: pause (top-left), the actions tray (top-right: quicksave,
/// quickload, skip, the type box), the controls guide (bottom-left, unless hidden from the
/// guide itself), hints (bottom-right, on games with a walkthrough).
/// On a big screen on its side the game is framed instead, the same buttons in the border and
/// NudgeAI beside the running game (PlayStage, FramedPlayChrome; docs/ipad/PLAN.md, step 8);
/// upright, the game has the upper half and the Adventure Deck the lower (a clear band between),
/// the deck the trackpad, NudgeAI, the Type keyboard or the actions (DeckChrome).
/// Where the game shows smaller than it could (PixelScale.canImmerse: an iPad or the opened Duo on
/// its side, the closed Duo's cover, the iPhone SE) a pinch moves between Framed and Immersive, the
/// game alone scaled to fit the screen (PlayPinch; `pinched`).
/// Saving (decided 8 Nov 2026, see SaveFiles): Quicksave and Quickload in the
/// tray; Save this moment and Rewind in the pause menu; autosaves behind the
/// scenes on entering a new room, on quitting and on leaving the app.
struct PlayView: View {
    @Environment(\.displayScale) private var displayScale
    /// A big screen's window (PixelScale.isBig): the pause menu's Resume is the big button there.
    @Environment(\.bigScreen) private var bigScreen
    @Environment(Library.self) var library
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
    /// The type box is open (the tray's Type): our keyboard and field over the
    /// game, which runs on underneath and hears only what Send and Clear send.
    /// Not private: the DEBUG type steps (PlayView+TypeSteps.swift) open it.
    @State var typist: Typist?
    @State private var rewinding = false
    /// Rewind closed with Close: back to the pause menu, not the game.
    @State private var rewindToMenu = false
    /// The controls guide (the bottom-left button or the pause menu).
    @State private var showControls = false
    /// Opened from the corner button (not the pause menu): closing it resumes the game.
    @State private var guideResumes = false
    @AppStorage(ControlsGuide.buttonKey) private var controlsButton = true
    @AppStorage(BackdropSetting.key) private var glow = BackdropSetting.steps
    /// Where the pinch exists: the player's last layout, Framed or Immersive (PlayPinch), and the pinch's
    /// way between them: nil at rest, 0 (Framed) to 1 (Immersive) while a pinch or its snap runs.
    @AppStorage(PlayPinch.immersiveKey) private var immersive = false
    @AppStorage(PlayPinch.learntKey) private var pinchLearnt = false
    @State private var morph: CGFloat?
    @State private var pinchFrom: CGFloat = 0
    /// Each pinch's number: a snap still landing from the last one never lands over this one.
    @State private var pinchRun = 0
    /// Reduce Motion: the dip to black between the layouts.
    @State private var dip = false
    /// The buttons coming back to Framed after the game has settled (PlayPinch.Buttons), 0 to 1;
    /// nil while they go with the picture (out to Immersive, and at rest).
    @State private var followOn: CGFloat?
    /// The pinch's hint is showing in the band under the game (`teachPinch`).
    @State private var pinchHint = false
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
    /// A big screen's play, framed on its side or over the deck upright (PlayStage.bigScreen):
    /// there NudgeAI opens beside the running game, a companion, instead of over a paused one
    /// (8 Dec 2026).
    @State private var companion = false
    /// The fingers on the Adventure Deck, for it to draw (an iPad upright).
    @State private var deckFeel = DeckFeel()
    /// The hint paused the game as it opened (the phone's way), so closing it resumes.
    @State private var hintPaused = false
    /// Whether autosaves may be written. Off while a Continue hasn't been
    /// confirmed to load, so a failed load never rotates over the real resume point.
    @State var resumeOK = true
    /// A Continue whose save didn't open: the slot, so the player can choose.
    @State var failedSlot: Int?
    /// The engine stopped by itself: true if before the game ever drew (its
    /// files are missing or damaged), false if mid-game. nil while it runs.
    @State private var stoppedEarly: Bool?
    /// It stopped because ScummVM found no such game in the game's folder (PTScummVMNoGame):
    /// where its own launcher would have opened, the player is told what to do instead.
    @State private var noGame = false
    /// The engine never answered while the card was up (the studio's Pixel, 1 Dec 2026: a
    /// start that waited for ever on a session that never ended). The card never waits
    /// for ever: after `bootLimit` it says so plainly, with a way back.
    @State private var stuckAtBoot = false
    /// The longest a boot card waits for the engine to answer: a first start after an update
    /// unpacks the engine's data and a game with MT-32 music loads its ROMs first.
    static let bootLimit: Duration = .seconds(40)
    /// The longest leaving waits for its last save before the screen goes regardless.
    static let leaveLimit: Duration = .seconds(15)
    /// The play screen has been dismissed (once only: leaving's deadline may race its save).
    @State private var left = false
    @State private var quitting = false
    /// Leaving: the bar on the shutdown card, emptying from full (15 Nov 2026).
    @State private var unloading = 1.0
    init(game: Game, slot: Int? = nil, copy: DetectedCopy? = nil, language: GameLanguage = .english, startLanguage: String? = nil) {
        self.game = game
        // SwiftUI constructs this view on every re-render of its parent and keeps
        // only the first @State. The session box is cheap; the engine inside it
        // is made once, on first use, so no throwaway engine ever exists.
        _session = State(initialValue: PlaySession(game: game, slot: slot, copy: copy, language: language, startLanguage: startLanguage))
    }

    var body: some View {
        // Where the game goes: filling the height (a phone), or framed (a big screen on its side, PlayStage).
        PlayStageReader(native: engine.nativeSize, assisted: showHints && hints != nil, immersive: immersive, bigScreen: { companion = $0 }) { stage in
            let scale = stage.scale
            // Framed to Immersive (PlayPinch): the picture drawn at the layout at rest, scaled live
            // with the pinch round the screen's centre, and exactly 1 again once it lands. A picture
            // scaled to fit (a phone's, Immersive) is drawn sharp: the engine at the whole-pixel
            // zoom under it, this scaling the rest of the way smoothly (PixelScale.sharp); a
            // whole-pixel one (Framed, the deck) is drawn as it is.
            let drawn = PixelScale.sharp(scale, displayScale: displayScale)
            let m = stage.zooms == nil ? 0 : morph ?? (immersive ? 1 : 0)
            let shown = stage.zooms.map { PlayPinch.scale($0, morph: m) } ?? scale
            // Everything drawn over the game is at the app's pixel (set by the
            // play host's .pixelGrid()), which is the VGA game's own; a 640×480
            // title's picture is finer than its chrome.
            ZStack {
                AmbientBackdrop(image: ambient, tint: theme.amber)
                if stage.zooms != nil { PlayVeil(amount: PlayPinch.veil(m)) }
                ZStack(alignment: .topLeading) {
                    surface(scale: drawn)
                    CRTOverlay(lineHeight: drawn)
                }
                .frame(width: engine.nativeSize.width * drawn, height: engine.nativeSize.height * drawn)
                .pixelGlow()
                .scaleEffect(shown / drawn)
                .position(x: stage.picture.midX, y: stage.picture.midY)
                .allowsHitTesting(false)
                // The trackpad is the whole screen, glow and all, not only the picture
                // (14 Nov 2026): it moves the pointer by how far a finger slides,
                // never by where it lands. Every game, Grim too. The HUD sits above it.
                // Upright over the Adventure Deck it is the deck's surface alone (                // 11 Dec 2026): the game's half takes no touch, so a line is skipped by the pad's tap.
                let pad = stage.deck ? stage.deckArea : CGRect(origin: .zero, size: stage.window)
                TouchLayer(engine: engine, scale: TouchLayer.speed(picture: scale, native: engine.nativeSize, bigScreen: stage.bigScreen),
                           onTouch: touched, contact: stage.deck ? { deckFeel.take($0) } : { _ in }, twoClicks: stage.deck,
                           pinch: stage.zooms.map { z in { pinched($0, z) } })
                    .frame(width: pad.width, height: pad.height)
                    .position(x: pad.midX, y: pad.midY)
                    // No pointer, no click while the type box is open, nor, upright, while a dialog is up over the game.
                    .allowsHitTesting(typist == nil && !(stage.deck && dialogUp))
                if stage.deck { deckChrome(stage) } else if stage.framed { framedChrome(stage, buttons: buttons(m)) } else { hud(stage, buttons: buttons(m)) }
                if pinchHint, stage.zooms != nil, m == 0, morph == nil, dialog == nil, typist == nil {
                    PinchHint(stage: stage).transition(.opacity)
                }
                if let notice, m < 1 {
                    PixelVStack {
                        PixelToast(message: notice.text, icon: notice.icon, color: notice.good ? theme.amber : theme.red)
                            .pad(.top, Space.panel)
                        Spacer()
                    }
                    .transition(.move(edge: .top).combined(with: .opacity))
                    .allowsHitTesting(false)
                }
                if let typist, !stage.deck {
                    Overlay { TypeBox(title: "Type into the game", field: typist.field, busy: typist.sending, press: typist.press) }
                }
                if dip { PlayVeil(amount: 1).transition(.opacity) }
                if !booted { BootScreen(game: game) { cardDone = true; booted = cardDone && engineUp && !continuing } }
                // On a big screen NudgeAI sits beside the running game: Menu still pauses with it open.
                // One dialog at a time (`dialog`): what's up decides, never two stacked.
                switch dialog {
                case .paused: upstairs(stage) { pauseMenu(upstairs: stage.deck) }
                case .controls: upstairs(stage) { ControlsSheet(game: game) { closeGuide() } }
                case .failedLoad: if booted { upstairs(stage) { failedLoadDialog } }
                case .stopped(let early): upstairs(stage) { stoppedDialog(early: early) }
                case .stuck:
                    upstairs(stage) {
                        endDialog(title: "The game got stuck",
                                  text: "It never finished starting. Close PointyClicky completely and open it again. Your saves are kept.")
                    }
                case .rewind:
                    upstairs(stage) { RewindSheet(game: game, session: session,
                                onLoaded: { loadedSave(); Task { await resetAmbient() } },
                                big: stage.bigScreen, now: ambient,
                                saveMoment: library.savesInOwnMenu(game) || !engine.supportsSaves ? nil : { await keepMoment() },
                                back: { rewindToMenu = true; rewinding = false }, upstairs: stage.deck) { rewinding = false; session.resume() } }
                case nil: EmptyView()
                }
                if showHints, let hints, !stage.bigScreen {
                    HintSheet(matcher: hints, nudgeAI: session.nudgeAI, game: game) { closeHints() }
                }
                // Leaving: the start card again, its bar emptying while the game saves and shuts down.
                if quitting {
                    ZStack { theme.ink.ignoresSafeArea(); TitleCard(game: game, progress: unloading) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .animation(stage.framed ? .easeOut(duration: 0.25) : nil, value: stage.assisted)
            .onChange(of: booted && stage.zooms != nil, initial: true) { _, framed in teachPinch(framed) }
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
        .sensoryFeedback(.impact(weight: .light), trigger: immersive)
        // Rewind's Close goes back to the pause menu, the game still paused (rewindToMenu).
        .onChange(of: rewinding) { _, r in
            if r { session.pause() } else if rewindToMenu { rewindToMenu = false } else { session.resume() }
        }
        // A paused game takes no keys: the type box shuts with it (the app left the front),
        // and what it was still sending stops there.
        .onChange(of: session.paused) { _, paused in if paused { shutTypeBox(); Task { await menuFrame() } } }
        // Black lets the frame go; a step up from it behind the pause menu takes a fresh one.
        .onChange(of: glow) { _, level in
            if BackdropSetting.isBlack(level) { ambient = nil } else if ambient == nil { Task { await menuFrame() } }
        }
        // The own-menu rule changes on a game's first run, once its engine has said whether it
        // saves during play (library.remember): the game's own buttons follow it from then.
        .onChange(of: library.savesInOwnMenu(game)) { _, _ in answerGameAsked() }
        // The pinch's hint goes at once when a dialog or the type box opens over the game.
        .onChange(of: dialogUp || typist != nil) { _, up in if up { pinchHint = false } }
        .onChange(of: showHints) { _, h in
            guard h else { return }
            // The phone's hint sheet covers the game, so the game waits; on a big screen it runs on beside it.
            if !companion, !session.paused { session.pause(); hintPaused = true }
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
            // The game's own Save and Restore buttons (Sierra's, and any engine that
            // would open a save screen the app never shows) are the tray's Quicksave
            // and Quickload: the same slots, notice and journal, nothing written by
            // the game itself (29 Nov 2026). Not where the game saves only from
            // its own menu: there its button is the only save there is.
            answerGameAsked()
            #if DEBUG
            // Dev shortcuts for screenshots: `-rewind`, `-tray`.
            if DevArgs.has("-rewind") { rewinding = true }
            if DevArgs.has("-tray") { showActions = true }
            // `-quicksave-after N`: press Quicksave after N seconds, to see the notice.
            if let secs = (DevArgs.value("-quicksave-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); await quicksave() }
            }
            if DevArgs.has("-hints") { showHints = true }
            // `-typebox`: the type box open once the game is up; `-type-steps "…"`: its keys pressed (PlayView+TypeSteps).
            if DevArgs.has("-typebox") { Task { try? await Task.sleep(for: .seconds(6)); openTypeBox() } }
            if let steps = DevArgs.value("-type-steps") { Task { await runTypeSteps(steps) } }
            // `-steps-live` (LiveSteps): the type box's steps as they are written to
            // Documents/live-type.txt; a line of just `quicksave`, `quickload`, `moment`, `skip`, `rewind`, `pause`, `resume`, `tray`, `hints`, `type`, `guide` or `quit` presses that button,
            // `deck:dimple`, `deck:ripple` or `deck:rest` holds the Adventure Deck's look (DeckFeel.hold),
            // `glow:N` sets Behind the game's step as the pause menu's steps do.
            if DevArgs.has("-steps-live") {
                Task {
                    await LiveSteps.follow("live-type.txt") { line in
                        switch line {
                        case "quicksave": await quicksave()
                        case "quickload": await quickload()
                        case "moment": await keepMoment()
                        case "quit": quit()
                        case "skip": engine.skip()
                        case "rewind": rewinding = true
                        case "pause": session.pause()
                        case "resume": session.resume()
                        case "tray": showActions.toggle()
                        case "hints": showHints = true
                        case "type": openTypeBox()
                        case "guide": openGuide()
                        case _ where line.hasPrefix("deck:"): deckFeel.hold(String(line.dropFirst(5)))
                        case _ where line.hasPrefix("glow:"): glow = Int(line.dropFirst(5)) ?? glow
                        default: await runTypeSteps(line)
                        }
                    }
                }
            }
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
            // `-rewind-proof`: save before rewind on a real save (PlayView+Signoff).
            if DevArgs.has("-rewind-proof") { Task { await rewindProof() } }
            // `-rewind-fill`: every kept slot filled, rewinds still work (seams rotate; PlayView+Signoff).
            if DevArgs.has("-rewind-fill") { Task { await rewindFill() } }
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
            // What the engine can do (supportsSaves, maxSaveSlot) arrives a moment
            // after the engine itself; an engine that names its room at once (the
            // Coktel games) is "up" before it has: wait for it, so Continue isn't
            // passed over and the note below isn't lost (five seconds at most).
            for _ in 0..<50 where engine.maxSaveSlot == 0 { try? await Task.sleep(for: .milliseconds(100)) }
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
        // The card never waits for ever: an engine that hasn't answered by the limit is stuck.
        .task {
            try? await Task.sleep(for: Self.bootLimit)
            guard !engineUp, !quitting, stoppedEarly == nil else { return }
            NSLog("play: the engine never came up in %@ (%@)", "\(Self.bootLimit)", PTScummVM.shared.sessionDescription)
            stuckAtBoot = true
            booted = true
        }
    }

    /// The hint goes: the game picks up again if the hint paused it.
    private func closeHints() {
        showHints = false
        if hintPaused { hintPaused = false; session.resume() }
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
    /// The player's Black stops the sampling and lets the last frame go, so a step up never
    /// shows a scene from before it; the pause menu takes one frame as it opens (`menuFrame`).
    private func sampleAmbient() async {
        guard !session.paused, !BackdropSetting.isBlack(glow), let frame = await engine.screenshot() else { return }
        ambient = frame
    }

    /// Behind the pause menu, this scene's frame when the backdrop has none or is Black (its
    /// last frame may be from long ago), so its steps change behind the menu as you tap: the
    /// engine woken for it, as for the menu's listing.
    private func menuFrame() async {
        guard session.paused, ambient == nil || BackdropSetting.isBlack(glow), UIApplication.shared.applicationState == .active,
              let frame = await session.running({ await engine.screenshot() }) else { return }
        if session.paused { ambient = frame }
    }

    private func refreshAmbient() async {
        while !Task.isCancelled {
            await sampleAmbient()
            try? await Task.sleep(for: .seconds(10))
        }
    }

    /// After a load: clear to the game's theme background (its own darkest
    /// colour, never plain black: the studio's rule; plain black only as the player's
    /// Black, BackdropSetting), then a fresh sample once the scene has settled.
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
                    switch hints?.update(state) {
                    case .reached: library.markEnding(game)                    // THE END, reached live (Completion)
                    case .newPlaythrough: library.newPlaythrough(game)        // the game's own restart after it
                    case nil: break
                    }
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
    /// game, not hugging the screen edges. `gutter` is that space's width; `top`, the
    /// picture's distance from the top (a picture stepped down beside its buttons: they
    /// stand level with it).
    /// Where the pinch exists (the closed Duo's cover, the iPhone SE) the corners slide out and in with it as the
    /// border's buttons do (PlayPinch), in the same order: Menu, Actions, Controls, Hint.
    /// Always there (off their edges in Immersive), so coming back they slide in, never appear.
    private func hud(_ stage: PlayStage, buttons: PlayPinch.Buttons) -> some View {
        corners(stage, buttons: buttons).allowsHitTesting(buttons.shown >= 1)
    }

    private func corners(_ stage: PlayStage, buttons: PlayPinch.Buttons) -> some View {
        let tint = theme.amber, b = playButtons(), gutter = stage.gutter, top = stage.chromePicture.minY
        return PixelVStack {
            PixelHStack(alignment: .top) {
                HUDButton(b.menu, tint: tint)
                    .gutterInset(.leading, gutter)
                    .pinchSlide(buttons, order: 0, edge: -1, window: stage.window, fades: reduceMotion)
                Spacer()
                actionsTray(b, tint: tint)
                    .gutterInset(.trailing, gutter)
                    .pinchSlide(buttons, order: 1, edge: 1, window: stage.window, fades: reduceMotion)
            }
            Spacer()
            PixelHStack {
                // How to play this game, bottom left (15 Nov 2026), unless hidden in the guide.
                if let controls = b.controls {
                    HUDButton(controls, tint: tint)
                        .gutterInset(.leading, gutter)
                        .pinchSlide(buttons, order: 2, edge: -1, window: stage.window, fades: reduceMotion)
                }
                Spacer()
                // Hints get their own corner: it's where PointyClicky+ is offered (7 Nov 2026).
                if let hint = b.hint {
                    // Lit, blinking slowly like a cursor, when the player seems stuck
                    // (steady with Reduce Motion); a tap resets it.
                    PhaseAnimator(hint.blink && !reduceMotion ? [true, false] : [hint.blink]) { lit in
                        HUDButton(hint, tint: tint, active: lit)
                    } animation: { _ in .linear(duration: 0.8) }
                        .gutterInset(.trailing, gutter)
                        .pinchSlide(buttons, order: 3, edge: 1, window: stage.window, fades: reduceMotion)
                }
            }
        }
        .pad(.vertical, Space.hud)
        .levelWithPicture(top)
        .animation(.easeOut(duration: 0.18), value: showActions)
        .animation(.easeOut(duration: 0.3), value: stuck)
    }

    /// Framed (a big screen on its side, docs/ipad/PLAN.md step 8): the same buttons as the
    /// corners', doing the same things, in the border round the game (FramedPlayChrome); with
    /// NudgeAI open, its panel beside the game, which runs on.
    private func framedChrome(_ stage: PlayStage, buttons: PlayPinch.Buttons) -> some View {
        let b = playButtons()
        return FramedPlayChrome(
            stage: stage, menu: b.menu, controls: b.controls, type: b.type, actions: b.actions, hint: b.hint,
            tray: b.tray, trayOpen: showActions, buttons: buttons, fades: reduceMotion
        ) {
            if let hints {
                HintSheet(matcher: hints, nudgeAI: session.nudgeAI, game: game, beside: true) { closeHints() }
            }
        }
    }

    /// Upright on a big screen (docs/ipad/PLAN.md step 8, the Adventure Deck): the same buttons
    /// in the housing's strip, and under them the surface, the trackpad or the job a button put
    /// in its place (Type, Actions, Hint). One job at a time; its button lit, and tapped again the
    /// surface is the trackpad again, the game untouched (it keeps running with NudgeAI open).
    /// Menu and Controls open dialogs upstairs (`upstairs`), the mode left as it is.
    private func deckChrome(_ stage: PlayStage) -> some View {
        let job: DeckJob = typist != nil ? .type : showHints && hints != nil ? .hint : showActions ? .actions : .pad
        let b = playButtons(job: job), tray = b.tray
        // Menu and Controls open dialogs; Type, Actions (only when there are any) and Hint are modes.
        let push = [b.menu] + [b.controls].compactMap { $0 }
        let modes = [b.type] + (tray.isEmpty ? [] : [b.actions]) + [b.hint].compactMap { $0 }
        return DeckChrome(stage: stage, push: push, modes: modes, job: job, held: dialogUp, toolbarHeld: toolbarHeld, feel: deckFeel) {
            switch job {
            case .hint: if let hints { HintSheet(matcher: hints, nudgeAI: session.nudgeAI, game: game, beside: true, chromeless: true) { closeHints() } }
            case .type: if let typist { DeckKeyboard(field: typist.field, busy: typist.sending, press: typist.press) }
            case .actions: DeckActions(actions: tray)
            case .pad: EmptyView()
            }
        }
    }

    /// Play's buttons, once for every screen: which there are, their icons, words and spoken
    /// names, and what each does. The phone wears them as its corner buttons and tray
    /// (HUDButton), a big screen on its side in the border (FramedPlayChrome), upright on the
    /// deck's toolbar (DeckChrome). `job` is the deck's mode: there Type, Actions and Hint toggle
    /// it, lit while on, and Menu and Controls open their dialogs upstairs, leaving it as it is;
    /// elsewhere each opens its own.
    private func playButtons(job: DeckJob? = nil) -> PlayButtons {
        let open = job.map { $0 == .actions } ?? showActions
        var tray: [PlayButton] = []
        // Not where the game saves only from its own menu (a Sierra game the list
        // marks so has an engine that could, and the buttons could only say "failed").
        if engine.supportsSaves, !library.savesInOwnMenu(game) {
            tray.append(PlayButton(icon: "disk", label: "Quicksave") { Task { await quicksave() } })
            tray.append(PlayButton(icon: "folder", label: "Quickload") { Task { await quickload() } })
        }
        if engine.canSkip { tray.append(PlayButton(icon: "skip", label: "Skip") { engine.skip() }) }
        return PlayButtons(
            // On the deck, Menu and Controls open dialogs upstairs over the game; the deck's mode stays as it is.
            menu: PlayButton(icon: "pause", label: "Menu", spoken: "Pause") { session.pause() },
            controls: !controlsButton ? nil : PlayButton(icon: "g-tap", label: "Controls") {
                if job != nil, showControls { closeGuide() } else { openGuide() }
            },
            type: PlayButton(icon: "keys", label: "Type", active: job == .type) {
                guard let job else { openTypeBox(); return }
                if job == .type { shutTypeBox() } else { closeHints(); openTypeBox() }
            },
            actions: PlayButton(icon: job == nil && open ? "close" : "bolt", label: "Actions", active: open,
                                spoken: open ? "Close quick actions" : "Quick actions") {
                if let job, job != .actions { shutTypeBox(); closeHints() }
                showActions.toggle()
            },
            hint: hints == nil ? nil : PlayButton(icon: "bulb", label: "Hint", active: job == .hint, blink: stuck && job != .hint,
                                                  spoken: stuck ? "Hint. You might be stuck" : "Hint") {
                showActions = false; stuckFor = 0
                if job.map({ $0 == .hint }) ?? showHints { closeHints() } else { if job != nil { shutTypeBox() }; showHints = true }
            },
            tray: tray)
    }

    /// Everything the keyboard used to be for, as a few buttons that fold out,
    /// and for the odd thing a game wants typed, our own keyboard (Type).
    /// Quicksave and Quickload, the way emulators do them: one tap each, five
    /// rotating quicksaves, Quickload the newest. Kept moments and Rewind live
    /// in the pause menu.
    private func actionsTray(_ b: PlayButtons, tint: Color) -> some View {
        PixelVStack(alignment: .trailing, spacing: Space.row) {
            HUDButton(b.actions, tint: tint)
            if showActions {
                // Type last, in every game: one that asks for a name, a code or a save's title is never a dead end.
                PixelVStack(alignment: .trailing, spacing: Space.row) {
                    ForEach(b.tray + [b.type]) { trayRow($0, tint: tint) }
                }
                .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
    }

    /// Whether the game's own Save and Restore buttons are ours to answer, as the rule stands
    /// now. No answer (nil) is the engine's cue to carry on by itself, so the rule is set
    /// here each time it changes, never asked inside the handler.
    private func answerGameAsked() {
        guard !quitting else { return }
        engine.onGameAsked = library.savesInOwnMenu(game) ? nil : { save in
            Task { if save { await quicksave() } else { await quickload() } }
        }
    }

    /// The type box, over the running game (docs/DESIGN.md, "Typing into a game").
    func openTypeBox() {
        showActions = false
        typist = Typist(engine: engine) { shutTypeBox() }
    }

    /// The one way the type box goes: its queue stopped, then dropped.
    func shutTypeBox() {
        typist?.stop()
        typist = nil
    }

    /// One tray action: the label sits to the left of its button, in the game's colour.
    private func trayRow(_ b: PlayButton, tint: Color) -> some View {
        PixelHStack(spacing: Space.gap) {
            GlassLabel(b.label)
            HUDButton(b, tint: tint)
        }
    }

    /// The next of the five rotating quicksave slots, named with the device and
    /// the time (kept in the save; the lists show the kind and the date).
    private func quicksave() async {
        // At once if the game is calm; otherwise a beat later, once it settles.
        switch await session.save(.quick, wait: 10, library: library, settling: { say("Saving when the scene settles…", good: true) }) {
        case .saved: say("Quicksaved", good: true)
        case .notCalm: say(RewindWords.cantSave, good: false)
        case .failed, .noRoom: say("Quicksave failed", good: false)
        }
    }

    /// "Save this moment": a kept save, never rotated over, in the next free slot.
    private func keepMoment() async {
        switch await session.running({ await session.save(.kept, wait: 10, library: library) }) {
        case .saved: say("Moment kept", good: true)
        case .noRoom: say("No room for another kept moment", good: false)
        case .notCalm, .failed: say(RewindWords.cantSave, good: false)
        }
    }

    private func quickload() async {
        guard let newest = library.newestQuicksave(for: game) else { say("No quicksave yet", good: false); return }
        let ok = await session.load(slot: newest.slot, library: library)
        say(ok ? "Quicksave loaded" : "Couldn't load the quicksave", good: ok)
        if ok { loadedSave(); await resetAmbient() }
    }

    // MARK: Overlays

    /// The dialog up over the game, the one the body shows and the deck is held for: the game's
    /// end first (stopped, stuck), then a save that won't open, Rewind, Controls, the pause menu
    /// (on a phone not while the hint sheet paused the game: that sheet is its own).
    private enum PlayDialog: Equatable { case stopped(early: Bool), stuck, failedLoad, rewind, controls, paused }
    private var dialog: PlayDialog? {
        if let early = stoppedEarly { return .stopped(early: early) }
        if stuckAtBoot, !engineUp { return .stuck }
        if failedSlot != nil { return .failedLoad }
        if rewinding { return .rewind }
        if showControls { return .controls }
        if session.paused, !showHints || companion { return .paused }
        return nil
    }

    /// A dialog is up: upright, the deck keeps its mode but takes no game input meanwhile.
    private var dialogUp: Bool { dialog != nil }
    /// The deck's toolbar is held too, under every dialog but the two its own buttons open (the
    /// pause menu and Controls: there its buttons still act, wireframe 28).
    private var toolbarHeld: Bool { dialog.map { $0 != .paused && $0 != .controls } ?? false }

    /// Upright over the Adventure Deck, a dialog (the pause menu, Controls, Rewind, a confirmation) opens upstairs: centred over the
    /// game in the upper half, sized to it, the deck below as it was. At the app's own size, not
    /// the reading size (an iPhone Duo's half is too short for it): a half is the game's smaller
    /// stage. Elsewhere, over the whole screen.
    @ViewBuilder private func upstairs<V: View>(_ stage: PlayStage, @ViewBuilder _ dialog: () -> V) -> some View {
        if stage.deck {
            dialog()
                .environment(\.bigScreen, false)
                .environment(\.upstairs, true)
                .frame(width: stage.upper.width, height: stage.upper.height)
                .position(x: stage.upper.midX, y: stage.upper.midY)
        } else {
            dialog()
        }
    }

    private func pauseMenu(upstairs: Bool) -> some View {
        // A big screen: a size up, roomier (the modal sizing rule); upstairs over the Adventure
        // Deck's game the app's own size (`upstairs`).
        Overlay { pauseCard(upstairs: upstairs).readingSize() }
    }

    private func pauseCard(upstairs: Bool) -> some View {
        // As wide as the other in-play dialogs, so "Save this moment" fits whole (10 Nov 2026).
        PixelDialog(title: "Paused", width: Space.wideDialog, footer: AnyView(pauseButtons(upstairs: upstairs))) {
            // A title and its caption, tight (STYLE.md: the grid), so the big Resume fits a phone whole.
            PixelVStack(spacing: Space.tight) {
                PixelText(game.title.uppercased(), face: .display, color: theme.cream)
                    .multilineTextAlignment(.center)
                PixelText(currentLocation, face: .small, color: theme.muted)
                if library.percent(for: game) > 0 { ProgressLine(game: game, style: .bar) }
            }
            .frame(maxWidth: .infinity)
        }
    }

    /// The pause menu's buttons, fixed below the game's name and where you are. `upstairs`: over
    /// the Adventure Deck's game, in its half, which is short (an iPhone Duo's): the rows as close
    /// as a phone's, and no Controls (the deck's strip has it, in view below), so Leave game shares
    /// Subtitles' line.
    private func pauseButtons(upstairs: Bool) -> some View {
        // Resume the big button, on every screen (the review, 9 Dec 2026; the iPhone's take-back);
        // on a big screen the rest further apart.
        PixelVStack(spacing: bigScreen && !upstairs ? Space.panel : Space.row) {
            PixelButton("Resume", icon: "play", style: .primary, fullWidth: true, big: true) { session.resume() }
            if library.savesInOwnMenu(game) {
                PixelText("This game saves from its own menu. When it asks for a name or a code, tap Type.", face: .small, color: theme.muted)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            } else if engine.supportsSaves {
                PixelHStack(spacing: Space.row) {
                    PixelButton(RewindWords.saveMoment, icon: "star", fullWidth: true) { Task { await keepMoment() } }
                        .accessibilityLabel(RewindWords.saveMomentSpoken)
                    PixelButton("Rewind", icon: "clock", fullWidth: true) { rewinding = true }
                        .accessibilityLabel("Rewind, load a saved game")
                        .disabled(library.moments(for: game).isEmpty)
                }
            }
            // Here as well as Setup: the surround changes behind the menu as you tap.
            // Subtitles on the same line, set well apart so it reads as its own control
            // (6 Dec 2026); only where this copy has speech and its engine
            // takes the change at once (SubtitlesSetting.inPauseMenu).
            // Where they don't fit side by side (a big screen's bigger type), Subtitles goes under.
            if upstairs {
                BackdropSteps().fixedSize().frame(maxWidth: .infinity)
                PixelHStack(spacing: Space.row) {
                    subtitlesBox.frame(maxWidth: .infinity)
                    leaveButton
                }
            } else {
                ViewThatFits(in: .horizontal) {
                    PixelHStack(spacing: Space.screen * 2) { BackdropSteps().fixedSize(); subtitlesBox }
                    PixelVStack(spacing: Space.row) { BackdropSteps().fixedSize(); subtitlesBox }
                }
                .frame(maxWidth: .infinity)
                // Controls and Leave game on one line, so the card is no taller than before
                // Behind the game came (6 Dec 2026).
                PixelHStack(spacing: Space.row) {
                    PixelButton("Controls", icon: "pointer", style: .ghost, fullWidth: true) {
                        showControls = true
                    }
                    leaveButton
                }
            }
        }
    }

    /// The pause menu's Subtitles, where this copy has speech (beside Behind the game's steps).
    @ViewBuilder private var subtitlesBox: some View {
        if SubtitlesSetting.inPauseMenu(game, voice: game.hasVoice || library.features(of: game).contains(.voice)) {
            SubtitlesBox { engine.setSubtitles($0) }.fixedSize()
        }
    }

    /// The guide from the corner button: the game waits while it's open.
    private func openGuide() {
        if !session.paused { session.pause(); guideResumes = true }
        showControls = true
    }

    /// The guide's Done (or, on the deck, its button again): the game picks up if the guide paused it.
    private func closeGuide() {
        showControls = false
        if guideResumes { guideResumes = false; session.resume() }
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

    /// A pinch where there are two layouts (TouchLayer.pinch; PlayPinch): the picture follows the fingers, the
    /// buttons and the glow with it, and as they lift it springs to the nearer layout (or the one
    /// it was flicked to) and lands crisp. Reduce Motion: nothing moves with the fingers; a pinch
    /// out or in dips to black and comes up in the other layout.
    private func pinched(_ pinch: TouchLayer.Pinch, _ zooms: PlayPinch.Zooms) {
        switch pinch {
        case .began:
            pinchRun += 1
            showActions = false
            pinchHint = false
            pinchFrom = morph ?? (immersive ? 1 : 0)
            // From Immersive the buttons stay out until the game is back and settled; from Framed
            // (or a follow-on still running) they go with the picture.
            followOn = immersive && morph == nil ? 0 : nil
        case .changed(let ratio):
            guard !reduceMotion else { return }
            morph = PlayPinch.morph(from: pinchFrom, ratio: ratio, zooms)
            #if DEBUG
            NSLog("pinch: ratio %.3f progress %.3f", ratio, morph ?? 0)
            #endif
        case .ended(let ratio, let velocity):
            let run = pinchRun
            if reduceMotion {
                followOn = nil                                  // the dip is the whole change
                let to = ratio > 1
                guard to != immersive else { return }
                Task {
                    withAnimation(.easeIn(duration: Wide.pinchDip)) { dip = true }
                    try? await Task.sleep(for: .seconds(Wide.pinchDip))
                    immersive = to; morph = nil; pinchLearnt = true
                    withAnimation(.easeOut(duration: Wide.pinchDip)) { dip = false }
                }
                return
            }
            let to = PlayPinch.lands(from: pinchFrom >= 0.5, morph: morph ?? pinchFrom, velocity: velocity)
            #if DEBUG
            NSLog("pinch: released ratio %.3f progress %.3f velocity %.2f/s -> %@", ratio, morph ?? pinchFrom, velocity, to ? "Immersive" : "Framed")
            #endif
            withAnimation(.spring(duration: Wide.pinchSnap, bounce: Wide.pinchBounce), completionCriteria: .removed) {
                morph = to ? 1 : 0
            } completion: {
                guard run == pinchRun else { return }
                if to != immersive { pinchLearnt = true }      // a pinch that worked: the hint is done
                immersive = to; morph = nil
                if to { followOn = nil }
            }
            // Back to Framed: the buttons set off while the game is still landing, so they arrive
            // as it does (11 Dec 2026: the wait for a full settle felt slow).
            guard !to, followOn != nil else { return }
            Task {
                try? await Task.sleep(for: .seconds(Wide.pinchSnap * Wide.pinchFollowAt))
                guard run == pinchRun, followOn != nil else { return }
                withAnimation(.linear(duration: Wide.pinchFollow)) { followOn = 1 } completion: {
                    if run == pinchRun { followOn = nil }
                }
            }
        }
    }

    /// The buttons at `morph`: with the picture, or following on once it has settled (`followOn`).
    private func buttons(_ morph: CGFloat) -> PlayPinch.Buttons {
        if let followOn { return PlayPinch.Buttons(shown: followOn, staggered: true) }
        return PlayPinch.Buttons(shown: PlayPinch.presence(morph))
    }

    /// Each time a game starts Framed where play can pinch (PixelScale.canImmerse), until the
    /// player's first pinch that works: the hint in the band under the game (PinchHint), a beat
    /// after the game is on screen, for `Wide.pinchHintStays`.
    private func teachPinch(_ framed: Bool) {
        guard framed, !pinchLearnt, !immersive else { return }
        Task {
            try? await Task.sleep(for: .seconds(Wide.pinchHintAfter))
            guard !pinchLearnt, !immersive else { return }
            withAnimation(reduceMotion ? nil : .easeOut(duration: Wide.pinchHintFade)) { pinchHint = true }
            try? await Task.sleep(for: .seconds(Wide.pinchHintStays))
            withAnimation(reduceMotion ? nil : .easeIn(duration: Wide.pinchHintFade)) { pinchHint = false }
        }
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
        case .failed, .noRoom: return false
        }
    }

    /// The engine ended without being asked (ScummVM couldn't open a file,
    /// or hit an error mid-game): say so plainly instead of a black screen.
    private func engineEnded(_ code: Int32?) {
        guard let code else { return }
        guard !quitting, stoppedEarly == nil else { return }
        if code == 0, engineUp { quit(); return }        // the game's own Quit
        if code == PTScummVMNoGame {
            if engineUp { quit(); return }               // a game's own "return to launcher", after it ran
            noGame = true
        }
        stoppedEarly = !engineUp
        booted = true; session.resume(); rewinding = false; showHints = false
    }

    private func stoppedDialog(early: Bool) -> some View {
        endDialog(title: early ? "This game won't start" : "The game stopped",
                  text: noGame ? "PointyClicky couldn't find this game's files. Add the game again. If it came on more than one disc, pick the files from every disc in one go. Your saves are kept."
                      : early ? "Some of its files are missing or damaged. Add it again from your download. Your saves are kept."
                              : "It hit a problem it couldn't get past. Your saves are kept; Continue picks up from the last one.")
    }

    /// The game can't go on: what happened, and the one way back.
    private func endDialog(title: String, text: String) -> some View {
        Overlay {
            PixelDialog(title: title, footer: AnyView(
                PixelButton("Back to menu", icon: "close", style: .primary, fullWidth: true) {
                    session.bankTime(library)
                    leave()
                })) {
                PixelText(text, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// The play screen goes, once.
    private func leave() {
        guard !left else { return }
        left = true
        Orientation.dismissPlay()
    }

    func quit() {
        quitting = true
        shutTypeBox()
        engine.onGameAsked = nil
        // The bar runs down as the game shuts; the last notch waits for the save to be done.
        let bar = Task { await TitleCard.run(from: TitleCard.notches - 1, to: 1) { unloading = $0 } }
        // Leaving never waits for ever: an engine that doesn't answer the last save is left behind.
        Task {
            try? await Task.sleep(for: Self.leaveLimit)
            guard !left else { return }
            NSLog("play: leaving waited %@ for the engine; going anyway (%@)", "\(Self.leaveLimit)", PTScummVM.shared.sessionDescription)
            leave()
        }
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
            leave()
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
