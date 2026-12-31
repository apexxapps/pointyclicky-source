// Android: play/PlayView.kt, play/PlayActivity.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import CoreImage

/// Full-screen play. The game surface fills the screen's height in the
/// middle (PixelScale.fill, any phone, any game resolution); around it the screen glows with the colours of the scene itself,
/// so each game feels like it owns the phone rather than sitting in a window.
///
/// Corners: pause (top-left), the actions tray (top-right: quicksave,
/// quickload, skip, the type box), the Settings cog (bottom-left: the mixer, the screen and
/// the controls guide, over the running game; InGameSettings), hints (bottom-right, on games with a walkthrough).
/// On a big screen on its side the game is framed instead, the same four buttons in its corners and
/// NudgeAI or Settings in one side panel beside the running game, every place from the rules
/// (PlayRules G1–G10; PlayStage, FramedPlayChrome; docs/ipad/PLAN.md, step 8);
/// upright, the game has the upper half and the Adventure Deck the lower (a clear band between),
/// the deck the trackpad, Settings, NudgeAI, the Type keyboard or the actions (DeckChrome).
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
    @State private var fingerDown = false               // a finger is playing the game (TouchLayer.playing)
    @State private var continuing = false               // a Continue is still to come or opening the save: the card stays up
    /// The recap over a game just continued (RecapCard): up, its words once they've come.
    @State private var recap: RecapUp?
    /// The Left hold card is to be asked (HoldAsk.due, as play opens), over the paused game once it's up.
    @State private var holdAsk = false
    @State private var cardDone = false
    @State private var engineUp = false
    @State private var outcome = Outcome()               // success / failure haptic for saves and loads
    @State private var notice: Notice?                   // "Quicksaved" and friends, shown over the game
    @State private var tvWaiting = false                 // the TV button pressed with its TV not in reach: casting the moment it is (DEBUG)
    private struct Notice: Equatable { let text: String; let icon: String; let good: Bool; let id = UUID() }
    @State private var showActions = false
    /// Fight mode (Fight): the keypad's nine keys over the game, or on the deck.
    @State private var fighting = false
    @AppStorage(Fight.levelKey) private var fightLevel = Fight.levelStandard
    /// The type box is open (the tray's Type): our keyboard and field over the
    /// game, which runs on underneath and hears only what Send and Clear send.
    /// Not private: the DEBUG type steps (PlayView+TypeSteps.swift) open it.
    @State var typist: Typist?
    @State private var rewinding = false
    /// Rewind closed with its ✕: back to the pause menu, not the game.
    @State private var rewindToMenu = false
    /// Rewind's very beginning chosen, where you are saved: Start again's confirm is up.
    @State private var startingAgain = false
    /// Start again confirmed in play: the screen goes and the game starts from the top (RootView).
    let startAgain: () -> Void
    /// The one side panel, if open (SidePanel: NudgeAI or the in-game Settings): beside the game on a
    /// big screen on its side (SidePanelBox), the deck's mode upright, over the game on a phone (the
    /// Settings with its input held, the hint sheet pausing it). Opened, shut and switched only by `show`.
    @State var panel: SidePanel?
    /// The Settings' tab: Options each time they open (13 Dec 2026).
    @State private var settingsTab = InGameSettings.Tab.options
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
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var ambient: UIImage?
    var hints: HintMatcher? { session.hints }
    /// Play framed on its side or on a deck (an iPad upright, a phone casting; PlayStage.companion):
    /// there NudgeAI opens beside the running game, a companion, instead of over a paused one
    /// (8 Dec 2026), and the Settings likewise.
    @State private var companion = false
    /// The fingers on the Adventure Deck, for it to draw (an iPad upright).
    @State private var deckFeel = DeckFeel()
    /// The panel paused the game as it opened (SidePanel.pausesOnPhone), so shutting it resumes.
    @State private var panelPaused = false
    /// The hint panel's fresh reading as it opens (`show`): the panel moving on cancels it.
    @State private var hintReading: Task<Void, Never>?
    /// Whether autosaves may be written. Off while a Continue hasn't been
    /// confirmed to load, so a failed load never rotates over the real resume point.
    @State var resumeOK = true
    /// Leaving to start the game again (`again`): no autosave on the way out (it would be the old
    /// run's, newest for Continue). Its own flag: `resumeOK` is about the save we resumed into.
    @State private var leavingForNewGame = false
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
    /// for ever: after PlaySession.bootLimit it says so plainly, with a way back.
    @State private var stuckAtBoot = false

    /// The longest leaving waits for its last save before the screen goes regardless.
    static let leaveLimit: Duration = .seconds(15)
    /// The play screen has been dismissed (once only: leaving's deadline may race its save).
    @State private var left = false
    @State private var quitting = false
    /// Leaving: the bar on the shutdown card, emptying from full (15 Nov 2026).
    @State private var unloading = 1.0
    init(game: Game, slot: Int? = nil, copy: DetectedCopy? = nil, language: GameLanguage = .english, startLanguage: String? = nil,
         startAgain: @escaping () -> Void = {}) {
        self.game = game
        self.startAgain = startAgain
        // SwiftUI constructs this view on every re-render of its parent and keeps
        // only the first @State. The session box is cheap; the engine inside it
        // is made once, on first use, so no throwaway engine ever exists.
        _session = State(initialValue: PlaySession(game: game, slot: slot, copy: copy, language: language, startLanguage: startLanguage))
    }

    var body: some View {
        // Where the game goes: filling the height (a phone), or framed (a big screen on its side, PlayStage).
        PlayStageReader(native: engine.nativeSize, panelOpen: panel != nil, immersive: immersive, companion: { companion = $0 },
                        casting: castTV != nil) { stage in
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
                    // The glow on the picture alone, under its lines (PixelGlow).
                    surface(scale: drawn).pixelGlow()
                    CRTOverlay(lineHeight: drawn)
                }
                .frame(width: engine.nativeSize.width * drawn, height: engine.nativeSize.height * drawn)
                // Its own lines, never the UI's (the scanline law; not while the start or leaving card hides it).
                .ownScanlines(booted && !quitting)
                .scaleEffect(shown / drawn)
                .position(x: stage.picture.midX, y: stage.picture.midY)
                .hiddenWhileCasting(stage)
                .allowsHitTesting(false)
                // The trackpad is the whole screen, glow and all, not only the picture
                // (14 Nov 2026): it moves the pointer by how far a finger slides,
                // never by where it lands. Every game, Grim too. The HUD sits above it.
                // Upright over the Adventure Deck it is the deck's surface alone (                // 11 Dec 2026): the game's half takes no touch, so a line is skipped by the pad's tap.
                // Casting to a TV, it is the deck's surface again: the phone is the deck alone, on its side
                // (PlayStage.cast), a swipe across the surface crossing the game as on the iPad's.
                let pad = stage.deck ? stage.deckArea : CGRect(origin: .zero, size: stage.window)
                TouchLayer(engine: engine, mouse: session.mouse, scale: TouchLayer.speed(picture: scale, native: engine.nativeSize, bigScreen: stage.companion, pad: stage.deck ? pad.height : nil),
                           onTouch: touched, contact: stage.deck ? { deckFeel.take($0) } : { _ in }, playing: { fingerDown = $0 },
                           pinch: stage.zooms.map { z in { pinched($0, z) } },
                           direct: stage.deck ? nil : (session.direct, stage.picture), flipped: { HoldAction.leftButton(game.id) })
                    .frame(width: pad.width, height: pad.height)
                    .position(x: pad.midX, y: pad.midY)
                    // Where the pinch exists, VoiceOver's way between the layouts (no pinch needed).
                    .modifier(PinchActions(available: stage.zooms != nil, immersive: immersive, label: game.title) { toImmersive($0) })
                    // No pointer, no click while the type box is open, nor, upright, while a dialog is up over the game.
                    // Nor in fight mode: every touch is the keypad's then (FightPad), never the pointer.
                    .allowsHitTesting(typist == nil && !fighting && !(stage.deck && dialogUp))
                // A mouse or trackpad (an iPad's): over the picture, taking the pointer only, never a finger.
                // Casting, over the deck's surface (the game is on the TV; nothing is drawn where its picture was).
                let pointed = stage.cast ? stage.deckArea : stage.picture
                PointerSurface(mouse: session.mouse, native: engine.nativeSize)
                    .frame(width: pointed.width, height: pointed.height)
                    .position(x: pointed.midX, y: pointed.midY)
                    .allowsHitTesting(mousePlays)
                    .onChange(of: mousePlays) { _, plays in if !plays { session.mouse.leave() } }   // nothing stays held under a menu
                // Fight mode over the game: the keypad's nine keys on the picture alone (FightPad).
                if fighting, !stage.deck {
                    FightPad(solid: false, faint: Fight.levels[min(max(fightLevel, 0), Fight.levels.count - 1)], press: fightKey)
                        .frame(width: stage.picture.width, height: stage.picture.height)
                        .position(x: stage.picture.midX, y: stage.picture.midY)
                    // Their level, standing in the right-hand column between Actions and Hint; not while a
                    // side panel is open, which narrows that column (and has the Settings in it).
                    if !stage.panelOpen {
                        let p = stage.chromePicture
                        FightKeysLevel().position(x: p.maxX + p.minX / 2, y: p.midY)
                    }
                }
                // While a finger plays the game, the buttons take no other: a second finger is the mouse's (TouchLayer.playing).
                if stage.deck { deckChrome(stage) } else if stage.framed { framedChrome(stage, buttons: buttons(m)).allowsHitTesting(!fingerDown) } else { hud(stage, buttons: buttons(m)).allowsHitTesting(!fingerDown) }
                if pinchHint, stage.zooms != nil, m == 0, morph == nil, dialog == nil, typist == nil {
                    PinchHint(stage: stage).transition(.opacity)
                }
                if let notice, m < 1 {
                    OverlayRoom(edge: .top) {
                        PixelToast(message: notice.text, icon: notice.icon, color: notice.good ? theme.amber : theme.red)
                    }
                    .transition(.move(edge: .top).combined(with: .opacity))
                    .allowsHitTesting(false)
                }
                if let typist, !stage.deck {
                    // Framed, a centred card over whatever is open (PlayRules G9); a phone's at the foot.
                    Overlay { TypeBox(title: "Type into the game", field: typist.field, busy: typist.sending, centred: stage.framed,
                                            close: typist.close, press: typist.press) }
                }
                if dip { PlayVeil(amount: 1).transition(.opacity) }
                if !booted { BootScreen(game: game) { cardDone = true; booted = cardDone && engineUp && !continuing } }
                // On a big screen NudgeAI sits beside the running game: Menu still pauses with it open.
                // One dialog at a time (`dialog`): what's up decides, never two stacked.
                switch dialog {
                case .recap: upstairs(stage) {
                    RecapCard(game: game, text: recap?.text, source: recap?.source, width: stage.framed ? PlayRules.pauseCard : Space.wideDialog,
                              ask: recap?.offer.map { asking in { writeRecap(asking) } },
                              hint: hints == nil ? nil : { endRecap(); show(.hint) }) { endRecap() }
                }
                case .holdAsk: upstairs(stage) {
                    HoldAskCard(game: game, width: stage.framed ? PlayRules.pauseCard : Space.wideDialog) { holdAsk = false; session.resume() }
                }
                case .paused: upstairs(stage) { pauseMenu(stage) }
                case .settings: settingsDialog
                case .failedLoad: if booted { upstairs(stage) { failedLoadDialog } }
                case .stopped(let early): upstairs(stage) { stoppedDialog(early: early) }
                case .stuck:
                    upstairs(stage) {
                        endDialog(title: "The game got stuck",
                                  text: "It never finished starting. Close PointyClicky completely and open it again. Your saves are kept.")
                    }
                case .startAgain:
                    upstairs(stage) { StartAgainDialog(game: game, close: { startingAgain = false }, play: { _, _ in again() }) }
                case .rewind:
                    upstairs(stage) { RewindSheet(game: game, session: session,
                                onLoaded: { loadedSave(); Task { await resetAmbient() } },
                                big: stage.bigScreen, now: ambient,
                                saveMoment: library.savesInOwnMenu(game) || !engine.supportsSaves ? nil : { await keepMoment() },
                                back: { rewindToMenu = true; rewinding = false }, upstairs: stage.deck,
                                startAgain: library.latestSave(for: game) == nil ? nil : { startingAgain = true }) { rewinding = false; session.resume() } }
                case nil: EmptyView()
                }
                if panel == .hint, let hints, !stage.companion {
                    HintSheet(matcher: hints, nudgeAI: session.nudgeAI, game: game) { show(nil) }
                }
                // Leaving: the start card again, its bar emptying while the game saves and shuts down.
                if quitting {
                    ZStack { theme.ink.ignoresSafeArea(); TitleCard(game: game, progress: unloading) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .onChange(of: booted && stage.zooms != nil, initial: true) { _, framed in teachPinch(framed) }
        }
        .background(theme.ink)
        .environment(\.theme, theme)
        .ignoresSafeArea()
        .statusBarHidden()
        .persistentSystemOverlays(.hidden)
        .defersSystemGestures(on: .all)     // an edge swipe needs a second one to leave the game (RootView)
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
        // Rewind's ✕ goes back to the pause menu, the game still paused (rewindToMenu).
        // Settings always open on Options.
        .onChange(of: rewinding) { _, r in
            if r { session.pause() } else if rewindToMenu { rewindToMenu = false } else { session.resume() }
        }
        // A paused game takes no keys: the type box shuts with it (the app left the front),
        // and what it was still sending stops there.
        .onChange(of: session.paused) { _, paused in if paused { shutTypeBox(); Task { await menuFrame() } } }
        // The own-menu rule changes on a game's first run, once its engine has said whether it
        // saves during play (library.remember): the game's own buttons follow it from then.
        .onChange(of: library.savesInOwnMenu(game)) { _, _ in answerGameAsked() }
        // The Left hold card holds the game while it asks (its answer plays on).
        .onChange(of: dialog == .holdAsk) { _, up in if up { session.pause() } }
        // The pinch's hint goes at once when a dialog or the type box opens over the game.
        .onChange(of: dialogUp || typist != nil) { _, up in if up { pinchHint = false } }
        // Leaving the app. The play screen is presented in its own controller
        // (Orientation), where SwiftUI's scenePhase never changes, so it
        // listens to the app itself.
        // Only in the background (the home screen, another app, the switcher): an autosave, then the
        // pause, the pause menu waiting when the player is back. Not in front but still on screen
        // (Control Center, a banner, an iPad's menu bar pulled down by its pointer) is no leaving:
        // play goes on, not a beat lost (19 Dec 2026).
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in
            AppLog.note("play: in the background; saving and pausing")
            LastSession.away(true)
            leaveApp()
            session.bankTime(library)      // an app closed from the switcher never reaches quit()
        }
        // Left as the game came up, it goes on coming up: no pause menu over the card, nothing yet to pause.
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willEnterForegroundNotification)) { _ in
            LastSession.away(false)
            if !booted, session.paused, recap == nil { session.resume() }
        }
        .onAppear {
            // The game's own Save and Restore buttons (Sierra's, and any engine that
            // would open a save screen the app never shows) are the tray's Quicksave
            // and Quickload: the same slots, notice and journal, nothing written by
            // the game itself (29 Nov 2026). Not where the game saves only from
            // its own menu: there its button is the only save there is.
            answerGameAsked()
            holdAsk = HoldAsk.due(game.id)
            #if DEBUG
            // Dev shortcuts for screenshots: `-rewind`, `-tray`.
            if DevArgs.has("-rewind") { rewinding = true }
            if DevArgs.has("-tray") { setActions(true) }
            // `-quicksave-after N`: press Quicksave after N seconds, to see the notice.
            if let secs = (DevArgs.value("-quicksave-after").flatMap { Double($0) }) {
                Task { try? await Task.sleep(for: .seconds(secs)); await quicksave() }
            }
            if DevArgs.has("-hints") { show(.hint) }
            // `-typebox`: the type box open once the game is up; `-type-steps "…"`: its keys pressed (PlayView+TypeSteps).
            if DevArgs.has("-typebox") { Task { try? await Task.sleep(for: .seconds(6)); openTypeBox() } }
            if let steps = DevArgs.value("-type-steps") { Task { await runTypeSteps(steps) } }
            // `-steps-live` (LiveSteps): the type box's steps as they are written to
            // Documents/live-type.txt; a line of just `quicksave`, `quickload`, `moment`, `skip`, `rewind`, `pause`, `resume`, `tray`, `fight`, `hints`, `type`, `shortcut` (the game's own key in Actions: GameShortcut), `settings`, `menu`, `manual` (the pause menu's The manual; `manual:close` its ✕) or `quit` presses that button,
            // `settings:controls` opens Settings on its Controls tab, `settings:close` shuts them, `hints:close` shuts NudgeAI,
            // `mouse:<in|out>:<x>/<y>[:left|:right]` is one event of a real mouse, in game pixels (PlayMouse.step),
            // `sound:<music|speech|effects>:<step>` sets a mixer step as its steps do,
            // `deck:dimple`, `deck:ripple`, `deck:double`, `deck:right`, `deck:held` or `deck:rest` holds the Adventure Deck's look (DeckFeel.hold),
            // `tv` presses the pause menu's TV button, `key:actions` the Actions key as the screen wears it,
            // `glow:N` sets Behind the game's step as the Settings' steps do,
            // `scanlines:off`, `scanlines:game` or `scanlines:everywhere` sets Scanlines as its Off | Game | Everywhere does,
            // `controls:direct` or `controls:trackpad` sets Controls as its Direct Touch | Trackpad does,
            // `touch:down:<id>:<x>/<y>`, `touch:move:…`, `touch:up:<id>`, `touch:wait:<ms>` is a finger as Direct Touch hears it (DirectPad.step).
            if DevArgs.has("-steps-live") {
                Task {
                    await LiveSteps.follow("live-type.txt") { line in
                        if castStep(line) { return }
                        switch line {
                        case "quicksave": await quicksave()
                        case "quickload": await quickload()
                        case "moment": await keepMoment()
                        case "quit": quit()
                        case "skip": engine.skip()
                        case "rewind": rewinding = true
                        case "pause": session.pause()
                        case "recap": showRecap()                 // as the pause menu's The story so far
                        case "recap:close": endRecap()            // as its Resume
                        case "manual": if let m = Manual.of(game) { ManualReader.open(m, overPlay: true) }   // as the pause menu's The manual
                        case "manual:close": ManualReader.closeOverPlay()                                   // as its ✕
                        case "resume": session.resume()
                        case "tray": setActions(!showActions)
                        case "fight": if Fight.games.contains(game.id) { toggleFight() }
                        case "hints": if panel != .hint { playButtons().hint?.action() }   // as the bulb opens them
                        case "hints:close": if panel == .hint { show(nil) }
                        case "type": openTypeBox()
                        case "shortcut": if let s = GameShortcut.of(game.id).first { engine.press(s) }   // the game's own key, as its Actions key presses it
                        case "settings": if panel != .settings { playButtons().settings.action() }   // as the cog opens them
                        case "menu": playButtons().menu.action()       // the Menu button itself (it toggles)
                        case "settings:controls": show(.settings); Task { try? await Task.sleep(for: .milliseconds(300)); settingsTab = .controls }
                        case "settings:close": if panel == .settings { show(nil) }
                        case _ where line.hasPrefix("sound:"):
                            // sound:<music|speech|effects>:<step>, as the mixer's steps do
                            let parts = line.split(separator: ":").map { String($0) }
                            if parts.count == 3, let c = SoundSetting.Channel(rawValue: parts[1]), let n = Int(parts[2]) {
                                UserDefaults.standard.set(n, forKey: c.key); engine.applySound()
                            }
                        case _ where line.hasPrefix("mouse:"): session.mouse.step(line)
                        case _ where line.hasPrefix("deck:"): deckFeel.hold(String(line.dropFirst(5)))
                        case _ where line.hasPrefix("glow:"): glow = Int(line.dropFirst(5)) ?? glow
                        case "scanlines:off": UserDefaults.standard.set(ScanlinesSetting.off, forKey: ScanlinesSetting.key)
                        case "scanlines:game": UserDefaults.standard.set(ScanlinesSetting.game, forKey: ScanlinesSetting.key)
                        case "scanlines:everywhere": UserDefaults.standard.set(ScanlinesSetting.everywhere, forKey: ScanlinesSetting.key)
                        case "controls:trackpad": ControlsSetting.set(ControlsSetting.trackpad)
                        case "controls:direct": ControlsSetting.set(ControlsSetting.direct)
                        case "hold:left": HoldAction.setting.set(true, for: game.id)       // as Hold action's switch
                        case "hold:right": HoldAction.setting.set(false, for: game.id)
                        case _ where line.hasPrefix("touch:"): session.direct.flipped = HoldAction.leftButton(game.id); await session.direct.step(line)
                        // The trackpad's finger (TouchLayer.step); `pad:wait:<ms>` pauses between its steps.
                        case _ where line.hasPrefix("pad:wait:"): try? await Task.sleep(for: .milliseconds(Int(line.dropFirst(9)) ?? 100))
                        case _ where line.hasPrefix("pad:"): NotificationCenter.default.post(name: TouchLayer.stepNote, object: line)
                        default: await runTypeSteps(line)
                        }
                    }
                }
            }
            // `-play <game> -settings`: the in-game Settings open, as the cog opens them.
            if DevArgs.has("-settings") { Task { try? await Task.sleep(for: .seconds(3)); show(.settings) } }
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
                Task { try? await Task.sleep(for: .seconds(secs)); show(.hint) }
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
        // A keyboard of the player's own: its keys to the game while play is in front (HardKeys).
        .task(id: booted) {
            guard booted else { return }
            EngineMouse.quiet()          // a mouse plays through PointerSurface alone
            session.mouse.boot()
            let keys = HardKeys(engine: engine) { [self] in nothingOver }
            while (try? await Task.sleep(for: .seconds(3600))) != nil {}      // until play ends (the task is cancelled)
            keys.stop()
        }
        // Hold the boot card until the game itself is on screen, not ScummVM's
        // own start-up splash (longer now that the MT-32 ROMs load first).
        .task {
            // A Continue is on its way from the start, not from the moment it asks: in between, the card
            // finishing (or, on Android, the game coming up behind a finished card) called the game booted,
            // the load lost its `force` and MI2's "Check one" refused it (the app left as the game came up,
            // 21 Dec 2026: "Couldn't open that save").
            continuing = session.slot != nil
            var start = ContinuousClock.now
            let read = BoundedRead<GameState?>()
            while !engineUp {
                // Nil until the engine exists; nil forever for engines without state support (fallback timer).
                // A read is a job the engine runs at its next poll: one that never answers (Kyrandia's
                // Continue that sat on the card, 9 Dec 2026: "never came up in 40 seconds", which only a
                // read that never returned can do, as the fallback below comes at 8 s) no longer holds the
                // card: after two seconds it's let go and the fallback timer counts on, the same read
                // waited on next time round (one at a time: BoundedRead).
                switch await read.answer(within: PlaySession.readLimit, { await engine.captureState() }) {
                case .some(.some): engineUp = true
                case .some(.none): break
                case .none: AppLog.note("play: a state read didn't answer in %@ (%@)", "\(PlaySession.readLimit)", PTScummVM.shared.sessionDescription)
                }
                if engineUp { break }
                // The screen went first, or the game stopped (engineEnded says so): nothing left to wait for.
                if Task.isCancelled || engine.exitCode != nil { return }
                // The fallback counts from the engine being in play, which is when what it can do is known
                // (a slow start used to run out the clock first, and Continue asked an engine not yet there).
                if !engine.featuresKnown { start = .now }
                if session.ran(since: start) > .seconds(engine.supportsState ? 8 : 3.5) { engineUp = true; break }
                try? await Task.sleep(for: .milliseconds(200))
            }
            // What the engine can do (supportsSaves, maxSaveSlot) arrives a moment
            // after the engine itself; an engine that names its room at once (the
            // Coktel games) is "up" before it has: wait for it, so Continue isn't
            // passed over and the note below isn't lost (five seconds at most).
            let up = ContinuousClock.now
            while !engine.featuresKnown, session.ran(since: up) < .seconds(5), !Task.isCancelled { try? await Task.sleep(for: .milliseconds(100)) }
            // Continue: load the save now, while the card still covers the
            // game's own opening, and hold the card until the scene has changed
            // (and, for THE STORY SO FAR, until its picture has come in).
            if let slot = session.slot, engine.supportsSaves {
                resumeOK = false
                // Away a while (Recap.away), the story so far, from that save's own journal: up by itself
                // when its words are here already, else offered (not with no way to reach NudgeAI).
                var away = library.saves(for: game).first { $0.slot == slot }.map { Date.now.timeIntervalSince($0.date) >= Recap.away } ?? false
                #if DEBUG
                if DevArgs.has("-recap-away") { away = true }
                if DevArgs.has("-tv-cast") { away = false }     // the TV proof of concept measures play, not the recap
                #endif
                let found = away ? Journal.load(game: game.id, slot: slot).flatMap { Recap.find(game, journal: $0, nudgeAI: session.nudgeAI) } : nil
                if await continueFrom(slot) {
                    loadedSave()
                    sayIfPassedOver(slot)
                    if let found { await greetWithRecap(found) }
                } else {
                    failedSlot = slot
                }
            }
            continuing = false
            booted = cardDone && engineUp
            // Where this engine's save slots end (SaveFiles lays them out under it),
            // and whether it saves the game during play (library.savesInOwnMenu).
            library.remember(maxSlot: engine.maxSaveSlot, engineSaves: engine.supportsSaves, for: game.id)
        }
        // The card never waits for ever: an engine that hasn't answered by the limit is stuck.
        .task {
            let start = ContinuousClock.now
            while session.ran(since: start) < PlaySession.bootLimit, !engineUp, !Task.isCancelled { try? await Task.sleep(for: .seconds(1)) }
            guard !engineUp, !quitting, stoppedEarly == nil, !Task.isCancelled else { return }
            AppLog.note("play: the engine never came up in %@ (%@)", "\(PlaySession.bootLimit)", PTScummVM.shared.sessionDescription)
            stuckAtBoot = true
            booted = true
        }
    }

    /// The one way the side panel opens, shuts and switches (every button, close and dev step comes
    /// here; `nil` shuts it). Opening one folds the Actions row and shuts the type box; switching
    /// swaps what's in the panel, nothing moving (PlayRules G5). A panel that pauses a phone's game
    /// (SidePanel.pausesOnPhone) pauses it, and the game picks up again when it goes.
    func show(_ next: SidePanel?) {
        guard next != panel, next != .hint || hints != nil else { return }
        if next != nil { shutTypeBox(); setActions(false) }
        // The one transaction for the whole move (G5): the box, the game and every key in it
        // together, none left to an implicit animation of its own.
        withAnimation(SidePanel.motion) { panel = next }
        hintReading?.cancel(); hintReading = nil
        if panelPaused, next?.pausesOnPhone != true || companion { panelPaused = false; session.resume() }
        switch next {
        case .settings: settingsTab = .options   // the Settings always open on Options (13 Dec 2026)
        case .hint:
            // A fresh reading as NudgeAI opens, so "Right here" is where you are now. The game
            // waits only once it's in: not in control, it's read again, the game running on, until control
            // is back or the matcher believes it (HintMatcher.idleBeat; an idle beat needs the game to end it).
            // Each read bounded (BoundedRead): one that never answers lets the sheet show what it has.
            guard let hints, engine.supportsState else { pauseForPanel(); return }
            hints.looking = true
            hintReading = Task {
                let read = BoundedRead<GameState?>()
                while !Task.isCancelled {
                    if case let state?? = await read.answer(within: PlaySession.readLimit, { await engine.captureState() }) { take(state) }
                    guard hints.state.inCutscene, !hints.watching, panel == .hint else { break }
                    try? await Task.sleep(for: .milliseconds(100))
                }
                hints.looking = false
                if !Task.isCancelled { pauseForPanel() }
            }
        case nil: break
        }
    }

    /// The open panel pauses a phone's game, if it's one that does.
    private func pauseForPanel() {
        if panel?.pausesOnPhone == true, !companion, !session.paused { session.pause(); panelPaused = true }
    }

    /// The bulb and the cog: their own panel shuts, any other opens in its place.
    private func toggle(_ p: SidePanel) { show(panel == p ? nil : p) }

    /// Fight mode on or off: the Actions row folds, the panel and the type box go, the pointer
    /// hides. Settings › Controls explains the keys (content/controls.json, "fight").
    private func toggleFight() {
        setActions(false)
        if !fighting { shutTypeBox(); show(nil) }
        fighting.toggle()
        session.mouse.fighting = fighting  // no pointer in a fight: every touch is the keypad's
    }

    /// A keypad key down or up, straight to the game (FightPad).
    private func fightKey(_ k: Int, _ down: Bool) { engine.key(Fight.keycode(k), ascii: Fight.ascii(k), down: down) }

    /// The one way the Actions row (the phone's tray) opens and folds, in its own motion (G8).
    private func setActions(_ open: Bool) { withAnimation(PlayRules.actionsMotion) { showActions = open } }

    /// First contact with the game: the tray folds away.
    private func touched() { if showActions { setActions(false) } }

    /// Nothing is over the game: no type box, dialog, pause or panel. A keyboard of the player's own
    /// types into it then (HardKeys), and a real mouse plays (`mousePlays`).
    private var nothingOver: Bool { typist == nil && dialog == nil && !session.paused && panel == nil }
    /// A real mouse plays while nothing is over the game and no fight has every touch (PointerSurface).
    private var mousePlays: Bool { booted && !fighting && nothingOver }

    /// The TV proof of concept (docs/tv/POC.md): the TV the game is playing on, nil without one (always,
    /// in a store build). While there is one the controls are the Trackpad, whatever Controls says (never
    /// written to it), the Hold action as the game has it.
    private var castTV: String? {
        TVCast.shared.tv
    }

    /// The TV proof of concept (docs/tv/POC.md): the TV button beside RESUME, the whole of the cast
    /// control (30 Dec 2026), there only while a TV is connected (Setup › Apple TV; 30 Dec    /// 2026: no TV, no button, RESUME has the row). Its lamp and colour say the state; a tap casts, brings
    /// the game back, or, its TV not in reach, waits for it (`tvWaiting`). On every iPhone and iPad (TVCast.onThisDevice).
    private var castButton: AnyView? {
        let cast = TVCast.shared
        guard TVCast.onThisDevice, !cast.paired.isEmpty else { return nil }
        let lamp: TVButton.Lamp = cast.tv != nil ? .lit : cast.reachable != nil ? .ready : tvWaiting ? .waiting : .away
        return AnyView(TVButton(lamp: lamp) { pressTV() })
    }

    /// The TV button pressed: back to the phone, to the TV, or, its TV not in reach, a wait for it
    /// (the pause menu says to open PointyClicky on it); pressed again while waiting, the wait ends.
    /// A phone can't wake an Apple TV or open our app on it, so it never tries.
    private func pressTV() {
        let cast = TVCast.shared
        if cast.tv != nil { cast.bringBack(); session.resume() }
        else if cast.reachable != nil { tvWaiting = false; cast.throwToTV(); session.resume() }
        else { tvWaiting.toggle() }
    }

    /// The deck's trackpad where the picture was, its feel told where it lies (the deck's own
    /// DeckChrome tells it on a big screen upright).
    private func surface(scale: CGFloat) -> some View {
        EngineSurface(engine: engine)
            .frame(width: engine.nativeSize.width * scale, height: engine.nativeSize.height * scale)
    }

    /// Keeps the backdrop in step with the scene: a sample every 10 seconds
    /// (AmbientBackdrop crossfades it over 5). A load cuts it to black first, so
    /// the old scene's colours are never beside the new one; the next sample fills it in.
    /// It runs whatever Behind the game says (the setting is only the shroud, AmbientBackdrop), so a
    /// step from Black shows this scene at once; the pause menu takes one as it opens (`menuFrame`).
    private func sampleAmbient() async {
        guard !session.paused, let frame = await engine.screenshot() else { return }
        ambient = frame
    }

    /// Behind the pause menu, this scene's frame when the backdrop has none yet, so the glow round
    /// the paused game is this scene's: the engine woken for it, as for the menu's listing.
    private func menuFrame() async {
        guard session.paused, ambient == nil, UIApplication.shared.applicationState == .active,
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
    /// Black, BackdropSetting), then a fresh sample once the picture has come in (PlaySession.pictureSettles).
    private func resetAmbient() async {
        withAnimation(.none) { ambient = nil }
        await session.pictureSettles()
        await sampleAmbient()
    }

    /// One full reading: to the journal, then the hints, and THE END's doings if it brought them.
    private func take(_ state: GameState) {
        session.recorder.observe(state)
        switch hints?.update(state) {
        case .reached: library.markEnding(game)                    // THE END, reached live (Completion)
        case .newPlaythrough: library.newPlaythrough(game)        // the game's own restart after it
        case nil: break
        }
    }

    /// Keeps the journal (every game) and the hints (walkthrough games) in
    /// step with the game: a state reading every two seconds.
    private func watchState() async {
        while !Task.isCancelled {
            if !session.paused {
                if engine.supportsState, let state = await engine.captureState() {
                    take(state)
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
            }
            try? await Task.sleep(for: .seconds(2))
        }
    }

    /// The corner buttons sit centred in the dead space either side of the
    /// game, not hugging the screen edges. `gutter` is that space's width; `top`, the
    /// picture's distance from the top (a picture stepped down beside its buttons: they
    /// stand a step in from its top and bottom, BesidePicture).
    /// Where the pinch exists (the closed Duo's cover, the iPhone SE) the corners slide out and in with it as the
    /// border's buttons do (PlayPinch), in the same order: Menu, Actions, Settings, Hint.
    /// Always there (off their edges in Immersive), so coming back they slide in, never appear.
    private func hud(_ stage: PlayStage, buttons: PlayPinch.Buttons) -> some View {
        corners(stage, buttons: buttons).allowsHitTesting(buttons.shown >= 1)
    }

    private func corners(_ stage: PlayStage, buttons: PlayPinch.Buttons) -> some View {
        let b = playButtons(), gutter = stage.gutter, top = stage.chromePicture.minY
        return PixelVStack {
            PixelHStack(alignment: .top) {
                PlayKey(button: b.menu, named: false)
                    .gutterInset(.leading, gutter)
                    .pinchSlide(buttons, order: 0, edge: -1, window: stage.window, fades: reduceMotion)
                Spacer()
                // The Actions column: down from Actions on the iPad's flat bubble, keys alone, where it
                // clears the Hint key; else across the top as framed (PlayRules G8).
                PlayKey(button: b.actions, named: false)
                    .background(alignment: .topTrailing) {
                        ActionsRow(keys: b.row, under: b.actions, open: showActions ? 1 : 0,
                                   downBeside: stage.chromePicture.height)
                    }
                    .gutterInset(.trailing, gutter)
                    .pinchSlide(buttons, order: 1, edge: 1, window: stage.window, fades: reduceMotion)
            }
            Spacer()
            PixelHStack {
                // Settings, bottom left, always (13 Dec 2026: the cog took the Controls button's place).
                PlayKey(button: b.settings, named: false)
                    .gutterInset(.leading, gutter)
                    .pinchSlide(buttons, order: 2, edge: -1, window: stage.window, fades: reduceMotion)
                Spacer()
                // Hints get their own corner: it's where PointyClicky+ is offered (7 Nov 2026).
                if let hint = b.hint {
                    PlayKey(button: hint, named: false)
                        .gutterInset(.trailing, gutter)
                        .pinchSlide(buttons, order: 3, edge: 1, window: stage.window, fades: reduceMotion)
                }
            }
        }
        .pad(.vertical, Space.hud)
        .besidePicture(top)
    }

    /// Framed (a big screen on its side, docs/ipad/PLAN.md step 8; the rules, PlayRules): the
    /// corners' buttons, doing the same things, in the corners beside the game, the Actions row
    /// running left from Actions (FramedPlayChrome); with Settings or NudgeAI open, the one side
    /// panel beside the game, which runs on.
    private func framedChrome(_ stage: PlayStage, buttons: PlayPinch.Buttons) -> some View {
        let b = playButtons(framed: true)
        return FramedPlayChrome(
            stage: stage, menu: b.menu, settings: b.settings, actions: b.actions, hint: b.hint,
            row: b.row, rowOpen: showActions, buttons: buttons, fades: reduceMotion,
            panel: panel
        ) { which in
            switch which {
            case .settings:
                PixelDialog(title: InGameSettings.title, width: .infinity, close: { show(nil) }, tabs: AnyView(InGameSettings.tabs($settingsTab)), icon: InGameSettings.icon, fills: true) {
                    settingsPanel(.beside, stacked: stage.panelStacked)
                }
            case .hint:
                if let hints { HintSheet(matcher: hints, nudgeAI: session.nudgeAI, game: game, beside: true) { show(nil) } }
            }
        }
    }

    /// Upright on a big screen (docs/ipad/PLAN.md step 8, the Adventure Deck): the same buttons
    /// in the housing's strip, and under them the surface, the trackpad or the job a button put
    /// in its place (Settings, Type, Actions, Hint). One job at a time; its button lit, and tapped again the
    /// surface is the trackpad again, the game untouched (it keeps running with NudgeAI open).
    /// Menu opens its dialogs upstairs (`upstairs`), the mode left as it is.
    #if DEBUG
    /// Dev (`-steps-live`): `tv` presses the pause menu's TV button; `key:actions` the Actions key as
    /// the screen wears it (casting, the deck's corner: the fist while fighting). True if it was one.
    private func castStep(_ line: String) -> Bool {
        switch line {
        case "tv": pressTV()
        case "key:actions":
            let b: PlayButtons = castTV != nil ? playButtons(job: deckJob, tucked: !bigScreen) : playButtons()
            b.actions.action()
        default: return false
        }
        return true
    }
    #endif

    /// The deck's mode now: one at a time, whichever opened last wins by this order.
    private var deckJob: DeckJob {
        typist != nil ? .type : panel == .settings ? .settings : panel == .hint ? .hint : fighting ? .fight : showActions ? .actions : .pad
    }

    private func deckChrome(_ stage: PlayStage) -> some View {
        let job = deckJob
        // A phone casting, the deck's keys are the iPhone's four in the body's corners (30 Dec 2026),
        // Type and Fight tucked in Actions as on the iPhone (`tucked`); everything else is the one deck's.
        let tucked = stage.keys == .corners
        let b = playButtons(job: job, tucked: tucked)
        return DeckChrome(stage: stage, game: game.id, push: [b.menu], modes: b.deckModes(tucked: tucked), job: job, held: dialogUp,
                          toolbarHeld: toolbarHeld, feel: deckFeel) {
            switch job {
            case .settings: PixelDialog(title: InGameSettings.title, width: .infinity, chromeless: true) { settingsPanel(.deck) }
            case .hint: if let hints { HintSheet(matcher: hints, nudgeAI: session.nudgeAI, game: game, beside: true, chromeless: true) { show(nil) } }
            case .type: if let typist { DeckKeyboard(field: typist.field, busy: typist.sending, press: typist.press) }
            case .actions: DeckActions(actions: b.inActions(tucked: tucked))
            case .fight: FightPad(solid: true, press: fightKey)
            case .pad: EmptyView()
            }
        }
    }

    /// Play's buttons, once for every screen: which there are, their icons, words and spoken
    /// names, and what each does. The phone wears them as its corner keys and Actions column
    /// (PlayKey, ActionsRow down), a big screen on its side in the corners beside the game (FramedPlayChrome), upright on the
    /// deck's toolbar (DeckChrome). `job` is the deck's mode: there Settings, Type, Actions and Hint
    /// toggle it, lit while on, and Menu opens its dialog upstairs, leaving it as it is; elsewhere
    /// each opens its own (Settings, Hint and Type one at a time). `tucked`: the deck's Type and Fight
    /// are inside Actions (the casting deck's four corners), as they are on a phone and framed.
    private func playButtons(job: DeckJob? = nil, framed: Bool = false, tucked: Bool = false) -> PlayButtons {
        let open = job.map { $0 == .actions } ?? showActions
        var tray: [PlayButton] = []
        // Not where the game saves only from its own menu (a Sierra game the list
        // marks so has an engine that could, and the buttons could only say "failed").
        if engine.supportsSaves, !library.savesInOwnMenu(game) {
            tray.append(PlayButton(icon: "disk", label: "Quicksave") { Task { await quicksave() } })
            tray.append(PlayButton(icon: "folder", label: "Quickload") { Task { await quickload() } })
        }
        if engine.canSkip { tray.append(PlayButton(icon: "skip", label: "Skip") { engine.skip() }) }
        for s in GameShortcut.of(game.id) { tray.append(PlayButton(icon: s.icon, label: s.label) { engine.press(s) }) }
        return PlayButtons(
            // On the deck, Menu opens its dialog upstairs over the game; the deck's mode stays as it is.
            // Menu toggles as the deck's other buttons do (13 Dec 2026): lit while its menu is
            // up, tapped again it resumes. On a phone and framed the menu's dim covers it.
            menu: PlayButton(icon: "pause", label: "Menu", active: dialog == .paused, spoken: dialog == .paused ? "Resume" : "Pause") {
                if dialog == .paused { session.resume() } else { session.pause() }
            },
            settings: PlayButton(icon: InGameSettings.icon, label: InGameSettings.title, active: panel == .settings) { toggle(.settings) },
            type: PlayButton(icon: "keys", label: "Type", active: job == .type) {
                // Framed, Type opens over whatever is open, the panel left as it is (PlayRules G9).
                guard let job else { if !companion { show(nil) }; openTypeBox(); return }
                if job == .type { shutTypeBox() } else { show(nil); openTypeBox() }
            },
            // Actions keeps its bolt, lit while its row (its column on a phone) is out or, framed, its Type card open (PlayRules G8).
            // Where Fight and Type are tucked inside Actions (a phone, framed, the casting deck: never the
            // deck's own toolbar, where they're keys of their own), a mode of theirs that's on wears the
            // Actions key: its key, lit, and a tap turns it off (`wornByActions`), so no mode is ever a dead end.
            actions: wornByActions(job: job, tucked: tucked || job == nil)
                ?? PlayButton(icon: "bolt", label: "Actions", active: open || (framed && typist != nil),
                             spoken: open ? "Close quick actions" : "Quick actions") {
                    if let job, job != .actions { shutTypeBox(); show(nil) }
                    setActions(!showActions)
                },
            // Lit while its own thing is open: the deck's mode, or framed the side panel's NudgeAI.
            hint: hints == nil ? nil : PlayButton(icon: "bulb", label: "Hint", active: job == .hint || (framed && panel == .hint)) {
                toggle(.hint)
            },
            fight: fightKey,
            tray: tray)
    }

    /// The Fight key, in the games that fight on the keypad (Fight.games): lit while fighting, a tap toggles.
    private var fightKey: PlayButton? {
        Fight.games.contains(game.id) ? PlayButton(icon: "fist", label: Fight.word, active: fighting, spoken: Fight.word) { toggleFight() } : nil
    }

    /// The key the Actions key wears while a mode tucked inside it is on: Fight while fighting, and on
    /// the deck Type while typing (a phone's and framed Type is a card with its own close).
    private func wornByActions(job: DeckJob?, tucked: Bool) -> PlayButton? {
        guard tucked else { return nil }
        if fighting { return fightKey }
        if job == .type { return PlayButton(icon: "keys", label: "Type", active: true) { shutTypeBox() } }
        return nil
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
        setActions(false)
        typist = Typist(engine: engine) { shutTypeBox() }
    }

    /// The one way the type box goes: its queue stopped, then dropped.
    func shutTypeBox() {
        typist?.stop()
        typist = nil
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
    /// end first (stopped, stuck), then a save that won't open, Rewind's Start again confirm, Rewind, the pause menu (on a phone
    /// not while the hint sheet paused the game: that sheet is its own), the phone's Settings
    /// (a big screen's sit beside the game or on the deck: not a dialog there).
    private enum PlayDialog: Equatable { case stopped(early: Bool), stuck, failedLoad, startAgain, rewind, recap, holdAsk, paused, settings }
    private var dialog: PlayDialog? {
        if let early = stoppedEarly { return .stopped(early: early) }
        if stuckAtBoot, !engineUp { return .stuck }
        if failedSlot != nil { return .failedLoad }
        if rewinding, startingAgain { return .startAgain }
        if rewinding { return .rewind }
        // A Continue's is up once the game's card has gone; until then nothing is, though play is
        // paused for it already (the pause menu came up over the card, 19 Dec 2026).
        if recap != nil { return booted ? .recap : nil }
        // The Left hold card (HoldAsk), once the game is up and the story so far has gone.
        if holdAsk, booted { return .holdAsk }
        if session.paused, panel != .hint || companion { return .paused }
        if panel == .settings, !companion { return .settings }
        return nil
    }

    /// A dialog is up: upright, the deck keeps its mode but takes no game input meanwhile.
    private var dialogUp: Bool { dialog != nil }
    /// The deck's toolbar is held too, under every dialog but the one its own button opens (the
    /// pause menu: there its buttons still act, wireframe 28).
    private var toolbarHeld: Bool { dialog.map { $0 != .paused } ?? false }

    /// Upright over the Adventure Deck, a dialog (the pause menu, Rewind, a confirmation) opens upstairs: centred over the
    /// game in the upper half, sized to it, the deck below as it was. At the app's own size, not
    /// the reading size (an iPhone Duo's half is too short for it): a half is the game's smaller
    /// stage. Elsewhere, over the whole screen.
    @ViewBuilder private func upstairs<V: View>(_ stage: PlayStage, @ViewBuilder _ dialog: () -> V) -> some View {
        if stage.deck {
            dialog()
                .environment(\.bigScreen, false)
                .frame(width: stage.upper.width, height: stage.upper.height)
                .position(x: stage.upper.midX, y: stage.upper.midY)
        } else {
            dialog()
        }
    }

    private func pauseMenu(_ stage: PlayStage) -> some View {
        // Framed, today's big, bold card at the play screen's own pixel (PlayRules G9); upstairs over
        // the Adventure Deck's game the app's own size; on a phone as wide as the other in-play dialogs.
        Overlay { pauseCard(upstairs: stage.deck, width: stage.framed ? PlayRules.pauseCard : Space.wideDialog) }
    }

    private func pauseCard(upstairs: Bool, width: CGFloat) -> some View {
        // At least as wide as the other in-play dialogs, so "Save this moment" fits whole (10 Nov 2026).
        PixelDialog(title: "Paused", width: width, footer: AnyView(pauseButtons(upstairs: upstairs))) {
            // A title and its caption, tight (STYLE.md: the grid), so the big Resume fits a phone whole.
            PixelVStack(spacing: Space.tight) {
                PixelText(game.title.uppercased(), face: .display, color: theme.cream)
                    .multilineTextAlignment(.center)
                pauseCaption
                if library.percent(for: game) > 0 { ProgressLine(game: game, style: .bar) }
            }
            .frame(maxWidth: .infinity)
        }
    }

    /// Under the game's name, where you are; while the TV button waits for its TV, what to do instead
    /// (in the caption's place, so the card never grows): the TV coming into reach casts by itself,
    /// and the pause menu going ends the wait.
    @ViewBuilder private var pauseCaption: some View {
        if tvWaiting {
            PixelText(TVWords.openOnTV, face: .small, color: TVButton.waiting)
                .onChange(of: TVCast.shared.reachable != nil, initial: true) { _, near in if near { pressTV() } }
                .onDisappear { tvWaiting = false }
        } else {
            PixelText(currentLocation, face: .small, color: theme.muted)
        }
    }

    /// The pause menu's buttons, fixed below the game's name and where you are: Resume, Save this
    /// moment and Rewind, Leave game. It only pauses (13 Dec 2026): Behind the game,
    /// Subtitles and Controls moved to the cog's Settings. `upstairs`: over the Adventure Deck's
    /// game, in its half, which is short (an iPhone Duo's): the rows as close as a phone's.
    private func pauseButtons(upstairs: Bool) -> some View {
        // Resume the big button, on every screen (the review, 9 Dec 2026; the iPhone's take-back);
        // on a big screen the rest further apart.
        PixelVStack(spacing: bigScreen && !upstairs ? Space.panel : Space.row) {
            PixelHStack(spacing: Space.row) {
                PixelButton("Resume", icon: "play", style: .primary, fullWidth: true, big: true) { session.resume() }
                if let castButton { castButton }
            }
            .fixedSize(horizontal: false, vertical: true)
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
                        .disabled(library.moments(for: game).isEmpty && library.latestSave(for: game) == nil)
                }
            }
            // The story so far, any time (after Recap.away it opens by itself, or is offered).
            // Beside it, the game's own manual when it has one (Manual.url), opened over the paused game.
            PixelHStack(spacing: Space.row) {
                PixelButton(RecapWords.title, icon: "scroll", fullWidth: true) { showRecap() }
                if let manual = Manual.of(game) {
                    PixelButton(ManualWords.open, icon: "book", fullWidth: true) { ManualReader.open(manual, overPlay: true) }
                }
            }
            leaveButton
        }
    }

    // MARK: Settings

    /// This copy has speech (the game's own flag or its files, Installer.Feature.voice): without,
    /// the Settings dim Speech and Subtitles.
    private var voice: Bool { game.hasVoice || library.features(of: game).contains(.voice) }

    /// The in-game Settings' page, dressed for where it opens (InGameSettings.Style); every change
    /// reaches the running game at once.
    private func settingsPanel(_ style: InGameSettings.Style, stacked: Bool = false) -> some View {
        InGameSettings(tab: $settingsTab, game: game, voice: voice, subtitles: SubtitlesSetting.reach(game, language: session.language),
                       style: style, stacked: stacked,
                       applySound: { engine.applySound() },
                       applySubtitles: { engine.setSubtitles(SubtitlesSetting.shown) })
    }

    /// A phone's Settings: over the game like the pause menu (the Overlay law), as wide as every
    /// dialog in play (Space.wideDialog) and at play's own pixel, the side panel's two sections side
    /// by side inside (each stepped control under its name); the
    /// game running under the dim, which holds its input; its ✕ (or a tap on the dim) goes back to it.
    /// Every change applies as it's made, so there is nothing to confirm.
    private var settingsDialog: some View {
        Overlay {
            // The title (SETTINGS) is drawn only where the tabs don't fit in the bar (PixelDialog `header`).
            PixelDialog(title: InGameSettings.title, width: Space.wideDialog, kind: .sheet, close: { show(nil) },
                        tabs: AnyView(InGameSettings.tabs($settingsTab)), icon: InGameSettings.icon) {
                settingsPanel(.dialog, stacked: true)
            }
        }
    }


    /// VoiceOver's way between Framed and Immersive (PinchActions), as a pinch would land.
    private func toImmersive(_ to: Bool) {
        guard to != immersive else { return }
        setActions(false); pinchHint = false; pinchRun += 1
        withAnimation(reduceMotion ? nil : .spring(duration: Wide.pinchSnap, bounce: Wide.pinchBounce)) { immersive = to; morph = nil }
    }

    /// The way out of a game: the pause menu's, and a save that won't open's.
    private var leaveButton: some View {
        PixelButton("Leave game", icon: "door", style: .ghost, fullWidth: true) { quit() }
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
            setActions(false)
            pinchHint = false
            pinchFrom = morph ?? (immersive ? 1 : 0)
            // From Immersive the buttons stay out until the game is back and settled; from Framed
            // (or a follow-on still running) they go with the picture.
            followOn = immersive && morph == nil ? 0 : nil
        case .changed(let ratio):
            guard !reduceMotion else { return }
            morph = PlayPinch.morph(from: pinchFrom, ratio: ratio, zooms)
            #if DEBUG
            AppLog.note("pinch: ratio %.3f progress %.3f", ratio, morph ?? 0)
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
            AppLog.note("pinch: released ratio %.3f progress %.3f velocity %.2f/s -> %@", ratio, morph ?? pinchFrom, velocity, to ? "Immersive" : "Framed")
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
        AppLog.note("notice: %@", text)
        notice = Notice(text: text, icon: good ? "check" : "close", good: good)
        outcome.report(good)
    }

    /// Loads a save at boot (or an older one after a failure) and confirms it took.
    private func continueFrom(_ slot: Int) async -> Bool {
        await session.load(slot: slot, force: !booted, verify: true, library: library)
    }

    /// Leaving the app (the home screen, another app, a call): an autosave, then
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

    /// Saves older than the one that failed, newest first; none cut short (SaveFiles.cutShort).
    private var olderSaves: [Int] {
        guard let failed = failedSlot else { return [] }
        let all = library.saves(for: game)
        let older = all.firstIndex(where: { $0.slot == failed }).map { Array(all[($0 + 1)...]) } ?? all
        return older.filter { !library.isCutShort($0.slot, of: game) }.map(\.slot)
    }

    /// Continue opened `slot` though a newer save is there: one cut short (Library.continueSave passes
    /// it over). Said, so the player knows why play is a little further back: once the game is in
    /// sight (the boot card gone, and THE STORY SO FAR if it came up), never under either.
    private func sayIfPassedOver(_ slot: Int) {
        guard let newest = library.latestSave(for: game), newest.slot != slot, library.isCutShort(newest.slot, of: game) else { return }
        Task {
            while !cardDone || recap != nil {
                guard (try? await Task.sleep(for: .milliseconds(250))) != nil else { return }
            }
            say(Self.passedOver, good: true)
        }
    }
    /// Its words (through the copy editor, 28 Dec 2026).
    static let passedOver = "Your newest save was cut short. You're back at the one before."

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
                    session.resume()       // left while the last one failed: a load is asked of a running game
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

    /// The story so far after a Continue: its words when they're here, else the offer of them. The game
    /// is held under it only once its picture has come in (PlaySession.pictureSettles), never mid fade-in;
    /// the boot card covers the wait.
    private func greetWithRecap(_ found: Recap.Found) async {
        switch found {
        case .words(let text, let source): recap = RecapUp(text: text, source: source)
        case .unwritten(let asking):
            guard Downloader.shared.online else { return }
            recap = RecapUp(source: asking.source, offer: asking)
        }
        await session.pictureSettles()
        session.pause()
    }

    /// The story so far from the pause menu, told from where play is now: the asking is the tap itself.
    /// Nothing to tell yet (a game just begun): the card says so, never a button that does nothing.
    private func showRecap() {
        let fromMenu = session.paused
        switch Recap.find(game, journal: session.recorder.journal, nudgeAI: session.nudgeAI, matcher: hints) {
        case .words(let text, let source)?: recap = RecapUp(fromMenu: fromMenu, text: text, source: source)
        case .unwritten(let asking)?:
            recap = RecapUp(fromMenu: fromMenu, source: asking.source)
            writeRecap(asking)
        case nil: recap = RecapUp(fromMenu: fromMenu, text: RecapWords.notYet)
        }
        session.pause()
    }

    /// The player asked: Thinking until the words come; if none do, after a Continue the card goes and
    /// the game plays on, and from the pause menu it says they couldn't be fetched.
    private func writeRecap(_ asking: Recap.Asking) {
        recap?.offer = nil
        let nudgeAI = session.nudgeAI
        Task {
            let text = await Recap.write(asking, game, nudgeAI: nudgeAI)
            guard recap != nil else { return }               // already played on
            // None came: asked from the menu, the card says so (a tap always answers); after a Continue, play on.
            if let text { recap?.text = text }
            else if recap?.fromMenu == true { recap?.text = RecapWords.unreachable; recap?.source = nil }
            else { endRecap() }
        }
    }

    /// The recap goes: into play (its Resume, its hint), or back to the pause menu it was asked from.
    private func endRecap(play: Bool = true) {
        guard recap != nil else { return }
        recap = nil
        if play { session.resume() }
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
        case .saved(let slot): AppLog.note("autosave: slot %d", slot); return true
        case .notCalm: lastAutosave = before; AppLog.note("autosave: skipped, not calm"); return false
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
        booted = true; show(nil); session.resume(); rewinding = false
    }

    private func stoppedDialog(early: Bool) -> some View {
        // A game that hit a fatal error keeps ScummVM's one engine for as long as the app runs
        // (PTScummVM.broken): no game starts again until the app is opened afresh, so that is
        // what it says, then and on every later start, never "files missing" (a player's report, 1.6.9).
        let broken = PTScummVM.shared.isBroken
        return endDialog(title: early && !broken ? "This game won't start" : "The game stopped",
                  text: broken ? "It hit a problem it couldn't get past. Close PointyClicky completely, then open it again to play. Your saves are kept."
                      : noGame ? "PointyClicky couldn't find this game's files. Add the game again. If it came on more than one disc, pick the files from every disc in one go. Your saves are kept."
                      : early ? "Some of its files are missing or damaged. Add it again from your download. Your saves are kept."
                              : "It hit a problem it couldn't get past. Your saves are kept; Continue picks up from the last one.")
    }

    /// The game can't go on: what happened, and the one way back.
    private func endDialog(title: String, text: String) -> some View {
        Overlay {
            PixelDialog(title: title, footer: AnyView(
                PixelButton("Back to menu", icon: "door", style: .primary, fullWidth: true) {
                    session.bankTime(library)
                    leave()
                })) {
                PixelText(text, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// Start again, confirmed from Rewind's very beginning (Library.startNewGame has kept where you
    /// were): no autosave on the way out (it would be the old run's, newest for Continue), then the
    /// screen goes and RootView starts the game from the top.
    private func again() {
        leavingForNewGame = true
        startAgain()
        quit()
    }

    /// The play screen goes, once.
    private func leave() {
        guard !left else { return }
        left = true
        TVCast.shared.gameEnded()                   // a cast ends with the game, however it's left (docs/tv/POC.md)
        Orientation.dismissPlay()
    }

    func quit() {
        quitting = true
        TVCast.shared.gameEnded()                   // Leave game: the TV back to its loop at once
        shutTypeBox()
        engine.onGameAsked = nil
        // The bar runs down as the game shuts; the last notch waits for the save to be done.
        let bar = Task { await TitleCard.run(from: TitleCard.notches - 1, to: 1) { unloading = $0 } }
        // Leaving never waits for ever: an engine that doesn't answer the last save is left behind.
        Task {
            try? await Task.sleep(for: Self.leaveLimit)
            guard !left else { return }
            AppLog.note("play: leaving waited %@ for the engine; going anyway (%@)", "\(Self.leaveLimit)", PTScummVM.shared.sessionDescription)
            leave()
        }
        Task {
            // The engine is paused under the menu; wake it for the last save and the listing.
            await session.running {
                if resumeOK, !leavingForNewGame { await autosave(wait: 4) }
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

/// The recap up over the game (PlayView.recap): its words, nil while NudgeAI is writing them or they're only offered (`offer`).
struct RecapUp: Equatable { var fromMenu = false; var text: String?; var source: AnswerSource?; var offer: Recap.Asking? }
