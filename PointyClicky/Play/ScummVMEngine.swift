// Android: play/ScummVMEngine.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The real thing: a classic running inside ScummVM, driven by our TouchLayer.
/// Every gesture ends up as a mouse move, a click or a key.
@MainActor @Observable
final class ScummVMEngine: GameEngine {
    let nativeSize: CGSize

    /// Set when the engine thread returns (0 = clean quit).
    private(set) var exitCode: Int32?

    let game: Game
    let vm = PTScummVM.shared   // the dev tests (ScummVMEngine+DevTests) drive it too
    /// Whether this instance started the session. PlayView makes its engine
    /// once (lazily, in PlaySession), but any other instance (a dev test's
    /// throwaway) must never quit the session the live one owns.
    @ObservationIgnored nonisolated(unsafe) private var started = false
    /// Which start this instance made (every start counts, whichever instance): only the
    /// engine that made the latest may pause or end the session. A play screen on its way
    /// out (a late pause from its leave-the-app save, its engine's deinit) must never
    /// steer the game the next screen started (1 Dec 2026).
    @ObservationIgnored nonisolated(unsafe) private var startNumber = 0
    nonisolated(unsafe) private static var latestStart = 0
    nonisolated private var ownsSession: Bool { started && startNumber == Self.latestStart }
    /// Started a session another start has since replaced: it saves, loads, lists and pictures nothing more.
    private var retired: Bool { started && !ownsSession }

    /// The save this engine booted into, when the game's `continue` is at-boot
    /// (see ContinueMode) and the save isn't cut short; nil otherwise.
    let bootSlot: Int?
    /// The save this start restores (at boot or once the game is up), nil for a new game.
    let continuing: Int?

    /// The copy as ScummVM identified it (an edition without MT-32 music never gets it).
    let copy: DetectedCopy?

    /// The language to start in (ScummVM's code), for a copy that holds several, played in one
    /// chosen or preferred (Library.startLanguage); nil starts the copy as it comes, as ever.
    let language: String?

    init(game: Game, continuing slot: Int? = nil, copy: DetectedCopy? = nil, language: String? = nil) {
        self.game = game
        self.copy = copy
        self.language = language
        continuing = slot
        // Never booted into a save cut short (SaveFiles.cutShort): the game starts as it comes, and the
        // Continue that follows is refused (PlaySession.load), which offers the save before.
        bootSlot = game.continueMode == .atBoot && !(slot.map { SaveFiles.cutShort(slot: $0, of: game) } ?? false) ? slot : nil
        nativeSize = game.nativeSize
        vm.nativeSize = nativeSize
    }

    /// Boots the game. Called once the surface view exists; safe to call again
    /// (the bridge refuses while a session is already running).
    func start() {
        exitCode = nil
        started = true
        Self.latestStart += 1
        startNumber = Self.latestStart
        Sfx.gameAudio(true)
        // ScummVM's own per-game language setting, as its launcher's would be (docs/LANGUAGES.md).
        var args = (game.renderer.map { ["--renderer=\($0)"] } ?? []) + (language.map { ["--language=\($0)"] } ?? [])
        #if DEBUG
        if DevArgs.has("-engine-log") { args.append("-d1") }   // the engine's debug(1) lines (Grim Mouse's moments) to scummvm.log
        #endif
        vm.extraArgs = args.isEmpty ? nil : args
        // Grim Mouse: Grim played by the trackpad is point-and-click, the pointer and
        // buttons as a mouse. Chosen at boot: a save carries the mode it was made in.
        if game.engineID == "grim" {
            // No hover labels, ever: Manny's head does the finding (14 Nov 2026).
            vm.extraSettings = ["grim_mouse": "true"]
            #if DEBUG
            if DevArgs.has("-grimmousedebug") { vm.extraSettings?["grim_mouse_debug"] = "true" }
            #endif
        }
        // Subtitles off: speech alone, where the game has it (SubtitlesSetting; on while Speech is at Off).
        if !SubtitlesSetting.shown { vm.extraSettings = (vm.extraSettings ?? [:]).merging(["subtitles": "false"]) { $1 } }
        // The player's mixer, from the first sound (SoundSetting).
        vm.extraSettings = (vm.extraSettings ?? [:]).merging(SoundSetting.ini) { $1 }
        #if DEBUG
        // Silent dev launches (DevArgs.muted): ScummVM's own master mute, from the first sound, and its
        // mixer muted the moment the engine is up (an engine may never read `mute`; PTScummVM.muteWhenUp).
        if DevArgs.muted { vm.extraSettings = (vm.extraSettings ?? [:]).merging(["mute": "true"]) { $1 } }
        vm.muteWhenUp = DevArgs.muted
        // `-vm-set key=value[,key=value]`: ScummVM settings of this start alone. The type box's
        // proof on a Sierra game is `originalsaveload=true`: Sierra's own save screen, which
        // ScummVM otherwise swaps for its own dialog (and the host shows none).
        for pair in (DevArgs.value("-vm-set") ?? "").split(separator: ",") {
            let kv = pair.split(separator: "=", maxSplits: 1).map(String.init)
            if kv.count == 2 { vm.extraSettings = (vm.extraSettings ?? [:]).merging([kv[0]: kv[1]]) { $1 } }
        }
        #endif
        // MT-32 sound from Setup, for a game whose music was arranged for it (MT32.status).
        vm.mt32Path = MT32.playsFromSetup(game, copy: copy) ? MT32.folder.path : nil
        vm.bootSaveFile = bootSlot.flatMap { SaveFiles.files(for: game)[$0]?.path }
        // A game that boots into its save loads it as it starts: the crash catch's marker first (CrashCatch).
        if let bootSlot { CrashCatch.loading(game, slot: bootSlot, how: .continue) }
        vm.startGame(game.id, dataPath: Paths.game(for: game).path, savePath: Paths.saves(for: game).path,
                     loadSlot: bootSlot ?? -1) { [weak self] code in
            // The bridge calls back on the main thread.
            MainActor.assumeIsolated { self?.exitCode = code }
        }
        LastSession.began(game: game.id, slot: continuing)     // cleared as the play screen goes; still there next launch, the run ended in play
        #if DEBUG
        if DevArgs.has("-wtlab") { let lab = WalkLab(engine: self); self.lab = lab; lab.run() }
        else if DevArgs.has("-vmtest") { runSelfTest() }
        else if DevArgs.has("-vmsentence") { runSentenceCheck() }
        if let steps = DevArgs.value("-mouse-steps") { Task { await runMouseSteps(steps) } }
        if DevArgs.has("-steps-live") { Task { await LiveSteps.follow("live-mouse.txt") { await self.runMouseSteps($0) } } }
        #endif
        // Look for the connected Apple TV while a game is up (the pause menu's TV button); with none
        // connected it touches no network (TVCast.start; docs/tv/POC.md).
        TVCast.shared.start()
    }

    #if DEBUG
    /// `-mouse-steps "wait:30 key:27 press:286 move:320/300 shot:hover click:320/300 dbl:320/300 right:320/300"`:
    /// pointer moves, left / double / right clicks (game pixels) and keys (ScummVM
    /// codes; `press` goes through ScummVM's key mapper, `key` past it), with the game's frame saved as Documents/mouse-NN-<label>.png. For
    /// proving Grim Mouse (or any pointer game) without a finger.
    private func runMouseSteps(_ steps: String) async {
        var n = 0
        func point(_ a: String) -> CGPoint? {
            let v = a.split(separator: "/").compactMap { Double($0) }
            return v.count == 2 ? CGPoint(x: v[0], y: v[1]) : nil
        }
        /// The character a key code types: its own, ScummVM's for F1...F12 (282...293; Common::ASCII_F1 = 315), else none.
        func typed(_ code: Int32) -> Int32 {
            code < 256 ? code : (282...293).contains(code) ? code + Int32(PTScummVMKey.asciiF1.rawValue - PTScummVMKey.keyF1.rawValue) : 0
        }
        for step in steps.split(separator: " ") {
            let parts = step.split(separator: ":", maxSplits: 1).map(String.init)
            let arg = parts.count > 1 ? parts[1] : ""
            switch parts[0] {
            case "wait": try? await Task.sleep(for: .seconds(Double(arg) ?? 1))
            case "move":
                if let p = point(arg) { hover(at: p) }
            case "glide":   // move there in small steps over half a second, as a finger does
                if let p = point(arg) {
                    for i in 1...10 { hover(at: CGPoint(x: p.x * Double(i) / 10 + 320 * (1 - Double(i) / 10), y: p.y)); try? await Task.sleep(for: .milliseconds(50)) }
                }
            case "click": if let p = point(arg) { hover(at: p); try? await Task.sleep(for: .milliseconds(100)); click(.left, at: p) }
            case "tap":     // tap:x/y, a one-finger tap as TouchLayer sends it (a line being said is skipped)
                if let p = point(arg) {
                    hover(at: p); try? await Task.sleep(for: .milliseconds(100))
                    let state = await touchState()
                    AppLog.note("mouse-steps: tap %@ %@", arg, state.contains(.talking) ? "skips a line" : "clicks")
                    tap(at: p, state)
                }
            case "skiptest":    // skiptest:<secs>[/0]: when a line is up, tap once (/0: don't); log how long until the look says it's gone
                let parts = arg.split(separator: "/"), tapIt = parts.count < 2 || parts[1] != "0"
                let until = Date.now.addingTimeInterval(Double(parts.first ?? "") ?? 20)
                while Date.now < until, !(await touchState()).contains(.talking) { try? await Task.sleep(for: .milliseconds(50)) }
                guard (await touchState()).contains(.talking) else { AppLog.note("mouse-steps: skiptest no line came"); break }
                let seen = Date.now
                try? await Task.sleep(for: .milliseconds(300))
                if tapIt { tap(at: CGPoint(x: 1, y: 1), await touchState()) }
                while (await touchState()).contains(.talking), Date.now.timeIntervalSince(seen) < 20 { try? await Task.sleep(for: .milliseconds(50)) }
                AppLog.note("mouse-steps: skiptest %@: the line up for %d ms", tapIt ? "tapped" : "untouched", Int(Date.now.timeIntervalSince(seen) * 1000))
            case "right": if let p = point(arg) { hover(at: p); try? await Task.sleep(for: .milliseconds(100)); click(.right, at: p) }
            case "dbl":
                if let p = point(arg) {
                    hover(at: p); try? await Task.sleep(for: .milliseconds(100))
                    click(.left, at: p); try? await Task.sleep(for: .milliseconds(180)); click(.left, at: p)
                }
            case "press":   // press:<code>, through the backend as Skip's Escape goes: ScummVM's key mapper sees it (Steel Sky's and Discworld's F5 are mapped actions, which `key`, an event of the event manager's own, never reaches)
                if let code = Int32(arg) { vm.sendKey(code, ascii: typed(code)) }
            case "key": if let code = Int32(arg) { vm.key(code, ascii: typed(code), down: true); try? await Task.sleep(for: .milliseconds(80)); vm.key(code, ascii: typed(code), down: false) }
            case "save":    // save:<slot>, as the app's quicksave does
                let ok = await withCheckedContinuation { c in vm.save(toSlot: Int32(arg) ?? 20, name: "mouse-steps") { c.resume(returning: $0) } }
                AppLog.note("mouse-steps: save %@ %@", arg, ok ? "ok" : "refused")
            case "load":
                let ok = await withCheckedContinuation { c in vm.loadSlot(Int32(arg) ?? 20, force: true) { c.resume(returning: $0) } }
                AppLog.note("mouse-steps: load %@ %@", arg, ok ? "ok" : "refused")
            case "subs":    // subs:1 / subs:0, as the Settings' Subtitles Off | On does
                UserDefaults.standard.set(arg == "1", forKey: SubtitlesSetting.key)
                setSubtitles(arg == "1")
                AppLog.note("mouse-steps: subtitles %@", arg)
            case "mixer":   // which kinds of sound are playing now (a spoken line: speech=1)
                AppLog.note("mouse-steps: mixer %@ %@", arg, vm.mixerStatus)
            case "shot":
                if let img = await screenshot(), let png = img.pngData() {
                    try? png.write(to: Paths.documents.appendingPathComponent(String(format: "mouse-%02d-%@.png", n, arg)))
                }
                AppLog.note("mouse-steps: shot %d %@", n, arg)
                n += 1
            default: AppLog.note("mouse-steps: unknown step %@", String(step))
            }
        }
        AppLog.note("mouse-steps: done")
    }
    #endif

    #if DEBUG
    /// The walkthrough lab, kept alive for the session (`-wtlab`, see WalkLab.swift).
    @ObservationIgnored private var lab: WalkLab?
    #endif

    var gameView: UIView { vm.gameView }

    // MARK: GameEngine

    /// `-pointer-log`: what the game is sent, whoever sent it (a finger or a mouse).
    private func pointerLog(_ what: @autoclosure () -> String) {
        #if DEBUG
        if DevArgs.has("-pointer-log") { AppLog.note("pointer: game %@", what()) }
        #endif
    }

    func hover(at p: CGPoint) {
        pointerLog("at \(Int(p.x)),\(Int(p.y))")
        vm.moveTo(x: Int32(p.x), y: Int32(p.y))
    }

    func click(_ button: PointerButton, at p: CGPoint) {
        pointerLog("CLICK \(button) \(Int(p.x)),\(Int(p.y))")
        let b: PTScummVMButton = button == .left ? .left : .right
        vm.button(b, down: true, x: Int32(p.x), y: Int32(p.y))
        // Engines poll; a same-frame press/release can be missed. ScummVM's own
        // tap handler leaves 50 ms between the two; we leave a little more (`tapHold`).
        let hold = Self.tapHold(game.id)
        Task {
            try? await Task.sleep(for: .milliseconds(hold))
            vm.button(b, down: false, x: Int32(p.x), y: Int32(p.y))
        }
    }

    /// How long a tap holds the button down, in ms: 60 for every game but one. Full Throttle's
    /// road fights (INSANE) read the button as it is right then (scumm/input.cpp, GID_FT with
    /// INSANE active: the event manager's button state), once a frame at 12 frames a second
    /// (83 ms; insane.cpp processMouse), so a 60 ms tap could fall between two frames and the
    /// punch be lost. 100 ms always spans a frame; a click still never opens the coin, which
    /// waits for the button held through `delay(Var[306])`, 8 jiffies (133 ms; FT's g22 and g31).
    nonisolated static func tapHold(_ gameID: String) -> Int { gameID == "ft" ? 100 : 60 }

    func press(_ button: PointerButton, down: Bool, at p: CGPoint) {
        pointerLog("\(button) \(down ? "DOWN" : "UP") \(Int(p.x)),\(Int(p.y))")
        vm.button(button == .left ? .left : .right, down: down, x: Int32(p.x), y: Int32(p.y))
    }

    func key(_ code: Int, ascii: Int, down: Bool, modifiers: Int) { vm.key(Int32(code), ascii: Int32(ascii), down: down, modifiers: Int32(modifiers)) }

    func releaseKeys() { vm.releaseAllKeys() }

    func touchState() async -> PTTouchState {
        await withCheckedContinuation { c in vm.touchState { c.resume(returning: $0) } }
    }

    func skipLine() { vm.skipLine() }
    func setCursorHidden(_ hidden: Bool) {
        pointerLog(hidden ? "cursor HIDDEN" : "cursor the game's own")
        vm.setCursorHidden(hidden)
    }

    var hasCoat: Bool { game.engineID == "grim" }

    func grimPutAway() { if game.engineID == "grim" { vm.sendKey(112, ascii: 112) } }   // P

    var canSkip: Bool { game.skipAllowed }

    func skip() { if canSkip { vm.keyEscape() } }

    func pause(_ paused: Bool) { if ownsSession { vm.pause(paused) } }

    func setSubtitles(_ on: Bool) { if ownsSession { vm.setSubtitles(on) } }

    func applySound() {
        guard ownsSession else { return }
        vm.setVolumesMusic(Int32(SoundSetting.volume(.music)), speech: Int32(SoundSetting.volume(.speech)), effects: Int32(SoundSetting.volume(.effects)))
        vm.setSubtitles(SubtitlesSetting.shown)
    }

    /// Asks the engine for the current frame (palette applied), e.g. for a save thumbnail.
    /// Nothing once retired: the session may be another game's by now (as `listSaves`).
    func screenshot() async -> UIImage? {
        if retired { return nil }
        return await withCheckedContinuation { c in vm.captureScreenshot { c.resume(returning: $0) } }
    }

    // MARK: Game state for hints

    var supportsState: Bool { vm.supportsState }

    /// The bridge has this game's book values (captureState).
    private var valuesNamed = false

    func currentRoom() async -> Int {
        await withCheckedContinuation { c in vm.currentRoom { c.resume(returning: $0) } }
    }

    /// One trip to the engine thread: the state and every variable, bit,
    /// object state and owner the Book's finish conditions name, from one frame.
    func captureState() async -> GameState? {
        let string = game.awardString ?? -1
        // The book's values kept by name (The Longest Journey), for this game, once a session.
        if !valuesNamed { vm.bookValues = HintBook.load(for: game.id)?.probe ?? [:]; valuesNamed = true }
        return await withCheckedContinuation { c in
            vm.captureFullState(Int32(string)) { st in
                guard let st else { c.resume(returning: nil); return }
                var state = GameState(st)
                state.raw = st.rawVars?.map(\.intValue) ?? []
                state.bits = st.bits.map { [UInt8]($0) } ?? []
                state.objectStates = st.objectStates.map { [UInt8]($0) } ?? []
                state.owners = st.owners.map { [UInt8]($0) } ?? []
                state.awards = st.stringBytes.map { [UInt8]($0) } ?? []
                c.resume(returning: state)
            }
        }
    }

    /// The verb line alone (the -vmsentence dev check).
    func currentSentence() async -> String? {
        await withCheckedContinuation { c in vm.captureSentence { c.resume(returning: $0) } }
    }

    // MARK: Saves — the engine's own slots, laid out by SaveFiles, our UI.

    var supportsSaves: Bool { !retired && vm.supportsSaves }
    var onGameAsked: ((_ save: Bool) -> Void)? {
        get { vm.gameAskedHandler.map { handler in { handler($0) } } }
        set { vm.gameAskedHandler = newValue.map { answer in { answer($0) } } }
    }

    var maxSaveSlot: Int { vm.maximumSaveSlot }
    var featuresKnown: Bool { vm.featuresKnown }

    /// A game's saves as its engine lists them, with no game running: names and
    /// pictures for saves that arrived from elsewhere. Empty while any game plays.
    static func listSaves(of game: Game) async -> [EngineSave] {
        await withCheckedContinuation { c in
            PTScummVM.shared.listSaves(forGame: game.id, savePath: Paths.saves(for: game).path) { c.resume(returning: $0.map(EngineSave.init)) }
        }
    }

    /// The running game's saves; none once retired (a different game's engine would answer).
    func listSaves() async -> [EngineSave] {
        if retired { return [] }
        return await withCheckedContinuation { c in
            vm.listSaves { c.resume(returning: $0.map(EngineSave.init)) }
        }
    }

    func canSaveNow() async -> Bool {
        if retired { return false }
        return await withCheckedContinuation { c in vm.canSaveNow { c.resume(returning: $0) } }
    }

    func canLoadNow() async -> Bool {
        if retired { return false }
        return await withCheckedContinuation { c in vm.canLoadNow { c.resume(returning: $0) } }
    }

    func save(slot: Int, name: String) async -> SaveWritten? {
        if retired { return nil }
        SaveHistory.keep(slot: slot, of: game)       // whatever was in the slot is never just gone
        return await withCheckedContinuation { c in
            vm.save(toSlot: Int32(slot), name: name) { ok, picture in c.resume(returning: ok ? SaveWritten(picture: picture) : nil) }
        }
    }

    func load(slot: Int, force: Bool) async -> Bool {
        if retired { return false }
        return await withCheckedContinuation { c in vm.loadSlot(Int32(slot), force: force) { c.resume(returning: $0) } }
    }

    deinit {
        // The play screen is gone: end the session so the next one can start.
        // Only the instance that started it may do so (see `startNumber`).
        if ownsSession {
            PTScummVM.shared.quit(); Sfx.gameAudio(false)
            Task { @MainActor in TVCast.shared.gameEnded() }       // a cast ends with the game (docs/tv/POC.md)
        }
    }
}

extension GameState {
    /// Object rects come in room coordinates; the camera says which 320 of them are on screen.
    init(_ st: PTGameState) {
        var vars: [String: Int] = [:]
        for (k, v) in st.vars { vars[k] = v.intValue }
        let cameraX = CGFloat(vars["cameraX"] ?? 160)
        let left = cameraX - 160
        self.init(
            room: Int(st.room), roomName: st.roomName,
            objects: st.objects.map { o in
                Object(id: Int(o.id), name: o.name,
                       rect: o.rect.isNull ? .null : o.rect.offsetBy(dx: -left, dy: 0), state: Int(o.state))
            },
            inventory: st.inventory, recentText: st.recentText, sentence: st.sentence,
            inCutscene: st.inCutscene,
            vars: vars)
        inventoryIds = st.inventoryIds.map(\.intValue)
    }
}

extension EngineSave {
    init(_ info: PTSaveInfo) {
        self.init(slot: Int(info.slot), name: info.name, date: info.date, playTime: info.playTime,
                  thumbnail: info.thumbnail)
    }
}
