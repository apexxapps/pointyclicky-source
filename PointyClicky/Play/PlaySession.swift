// Android: play/PlaySession.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Owns one play screen's engine, journal and hints, and the two things
/// every part of the screen must agree on: whether the game is paused, and
/// how a save or load is done. Built lazily so that constructing the view
/// costs nothing (see PlayView.init).
@MainActor @Observable
final class PlaySession {
    @ObservationIgnored let game: Game
    @ObservationIgnored let slot: Int?  // the save to load at boot (Continue), nil for a fresh start
    /// The copy on this device as ScummVM identified it (MT-32 sound asks).
    @ObservationIgnored let copy: DetectedCopy?
    /// The language the game is played in here (Library.language): what NudgeAI answers in.
    @ObservationIgnored let language: GameLanguage
    /// And the start's word for it, for a copy that holds several (Library.startLanguage).
    @ObservationIgnored let startLanguage: String?
    init(game: Game, slot: Int?, copy: DetectedCopy? = nil, language: GameLanguage = .english, startLanguage: String? = nil) {
        self.game = game; self.slot = slot; self.copy = copy; self.language = language; self.startLanguage = startLanguage
    }
    @ObservationIgnored lazy var engine: any GameEngine = EngineFactory.make(for: game, continuing: slot, copy: copy, language: startLanguage)
    /// The game's cursor, a finger's and a real mouse's alike (PointerSurface).
    @ObservationIgnored lazy var mouse = PlayMouse(engine: engine, minHold: ScummVMEngine.tapHold(game.id))
    /// Direct Touch's hands (ControlsSetting), on the same mouse.
    @ObservationIgnored lazy var direct = DirectPad(engine: engine, mouse: mouse)
    // Continue picks the journal up where it was; a fresh start wipes it.
    @ObservationIgnored lazy var recorder = Recorder(game: game.id, fresh: slot == nil)
    @ObservationIgnored lazy var hints: HintMatcher? = HintBook.load(for: game.id).map { HintMatcher(book: $0, recorder: recorder, otherLanguage: language != .english) }
    @ObservationIgnored lazy var nudgeAI = NudgeAI(language: language)

    // MARK: Play time

    /// Time played not yet banked in the library. Only playing counts: the clock
    /// stops while paused (the pause menu, a sheet, the app away) and
    /// starts again on resume (15 Nov 2026: paused and background time
    /// had been counted as played).
    @ObservationIgnored private var clock = Stopwatch()
    /// Opened at: a save written after this, with no journal of its own yet, was
    /// made in this session from the game's own menu.
    @ObservationIgnored private let opened = Date.now
    /// An app save is being written (its journal follows in `write`).
    @ObservationIgnored private var writing = false

    /// Adds this session's time to the library (quit, leaving the app, an
    /// engine stop), and to this playthrough's clock (Recorder.runNow).
    func bankTime(_ library: Library) {
        library.recordSession(game, duration: clock.elapsed)
        clock.reset()
        recorder.bankRun()
    }

    // MARK: Calm (every save waits for it)

    /// One rule for every save (9 Nov 2026): is the game calm right now
    /// (the engine says it can save)? Then save at once. If not, wait until it
    /// is, then save. Same for every game. The play screen notes the engine's
    /// answer on its two-second watch; a save asks the engine afresh.
    @ObservationIgnored private var calm = false
    func noteCanSave(_ can: Bool) { calm = can }

    /// Calm at the last look (no waiting).
    var isCalm: Bool { calm }

    /// Calm now? True at once. Otherwise asks again twice a second, up to `maxWait` seconds.
    func waitForCalm(maxWait: TimeInterval) async -> Bool {
        let start = Date.now
        while true {
            noteCanSave(await engine.canSaveNow())
            if isCalm { return true }
            if Date.now.timeIntervalSince(start) >= maxWait { return false }
            try? await Task.sleep(for: .milliseconds(500))
        }
    }

    /// Would the game take a load? At once, else asked again twice a second, up to `maxWait`
    /// seconds (a passing cutscene switches loading off for a moment; a scene that holds, for good).
    func waitForLoad(maxWait: TimeInterval) async -> Bool {
        let start = Date.now
        while true {
            if await engine.canLoadNow() { return true }
            if Date.now.timeIntervalSince(start) >= maxWait { return false }
            try? await Task.sleep(for: .milliseconds(500))
        }
    }

    // MARK: Pause

    /// The player's pause: a menu, a sheet or the hint screen is up, or the
    /// app has left the front. The engine itself is paused only here.
    private(set) var paused = false
    /// Work that needs the engine running under a pause (a kept moment saved
    /// under the menu, a Rewind load, the last save and listing on quit).
    @ObservationIgnored private var holds = 0

    /// The engine is held still: paused, and nothing needs it running.
    @ObservationIgnored private var held = false
    /// When it was last let go.
    @ObservationIgnored private var letGo = ContinuousClock.now

    private func apply() {
        let hold = paused && holds == 0
        if held, !hold { letGo = .now; hints?.letGo() }
        held = hold
        engine.pause(hold)
    }

    /// The longest a game coming up is waited on, in running time (`ran`): the boot card, a Continue's
    /// readings. A first start after an update unpacks the engine's data, and a game with MT-32 music
    /// loads its ROMs first.
    static let bootLimit: Duration = .seconds(40)
    /// The longest one state read is waited on (BoundedRead): the boot card's (its fallback timer then
    /// counts on), a Continue's (a miss is a reading), the hint panel's (it shows what it has).
    static let readLimit: Duration = .seconds(2)

    /// Time since `start` as a game coming up counts it (the boot card's limits, a Continue's readings):
    /// only while the game runs, from nothing again once it's let go. The app left as a game came up held
    /// the game and not the clocks, and the player came back to "Couldn't open that save" (21 Dec 2026).
    func ran(since start: ContinuousClock.Instant) -> Duration { held ? .zero : .now - max(start, letGo) }

    /// Waits until the game is let go; false if the screen went first.
    func letGoes() async -> Bool {
        while held, !Task.isCancelled { try? await Task.sleep(for: .milliseconds(100)) }
        return !held
    }

    /// Held keys (Grim's walking) go first: Manny never walks on under a menu,
    /// a sheet, or while the app is away (the engine may stay awake to save).
    func pause() { engine.releaseKeys(); paused = true; clock.stop(); recorder.clock(running: false); apply() }
    func resume() { paused = false; clock.start(); recorder.clock(running: true); apply() }

    /// Runs `work` with the engine awake, whatever the pause says, then puts it back.
    func running<T>(_ work: () async -> T) async -> T {
        holds += 1; apply()
        let result = await work()
        holds -= 1; apply()
        return result
    }

    /// Pauses for the player at once, but lets the engine finish `work`
    /// first (the resume point written as the menu opens).
    func pause(after work: @escaping () async -> Void) {
        holds += 1
        pause()
        Task { await work(); holds -= 1; apply() }
    }

    enum SaveResult: Equatable {
        case saved(slot: Int)
        /// Never calm within the wait: nothing written.
        case notCalm
        /// A kept moment with nowhere to go: the player's own kept moments fill every kept
        /// slot (seams make room for themselves: Library.makeKeptRoom).
        case noRoom
        /// Calm, but the engine refused (or the app saves only from the game's own menu).
        case failed
    }

    /// Every save goes this way: quicksave, a kept moment, the autosaves and
    /// the sign-off. The calm rule (see above): calm now, save; if not, wait
    /// up to `wait` seconds for calm (`settling` is told first, for a notice),
    /// then save; 0 means only if calm now. Then the slot: the next of the
    /// kind's five (autosave, quicksave), or a kept slot (Library.makeKeptRoom;
    /// a seam first lets the oldest of five go); the name (`name` overrides the
    /// kind's own); the save; and the tidy of older saves of its kind. Callers
    /// only say what happened.
    func save(_ kind: SaveFiles.Kind, wait: TimeInterval, library: Library, name: String? = nil, seam: Bool = false,
              settling: () -> Void = {}) async -> SaveResult {
        // A game that saves from its own menu is never saved by the app, not
        // even an autosave (Sierra's engine would allow it; unproven there).
        guard !library.savesInOwnMenu(game) else { return .failed }
        let calmNow = await engine.canSaveNow()
        noteCanSave(calmNow)
        if !calmNow {
            guard wait > 0 else { return .notCalm }
            settling()
            guard await waitForCalm(maxWait: wait) else { return .notCalm }
        }
        if seam { library.makeSeamRoom(for: game) }
        let slot = kind == .kept ? library.makeKeptRoom(for: game) : library.nextSlot(kind, for: game)
        guard let slot else { return kind == .kept ? .noRoom : .failed }
        let name = name ?? {
            switch kind {
            // Plain ASCII, as the bridge keeps every name (pt_host's plainName): "Quicksave - iPhone - 9:41 PM".
            case .quick: "\(SaveFiles.quickName) - \(UIDevice.current.model) - \(Date.now.formatted(date: .omitted, time: .shortened).replacingOccurrences(of: "\u{202F}", with: " "))"
            case .kept: SaveFiles.keptName
            case .auto: SaveFiles.autoName
            }
        }()
        guard await write(slot: slot, name: name, seam: seam, library: library) else { return .failed }
        library.tidy(kind, for: game)
        return .saved(slot: slot)
    }

    /// Before a rewind in play: where you are, saved as a kept moment marked as the seam
    /// ("Before you went back"), so the rewind can be taken back. Anything but `.saved`
    /// (a cutscene that won't settle, the player's own kept moments in every slot) means: don't rewind.
    func keepPlace(library: Library) async -> SaveResult {
        await save(.kept, wait: 10, library: library, name: SaveFiles.seamName, seam: true)
    }

    enum RewindResult: Equatable {
        /// Back at the moment; where you were is the seam's slot.
        case rewound(seam: Int)
        /// Where you are couldn't be saved (a cutscene, the engine refused): nothing loaded.
        case notCalm
        /// No kept slot for where you are (the player's own moments fill them): nothing loaded.
        case noRoom
        /// The scene refuses every load while you're in it (Monkey Island 2's coffin): nothing
        /// kept, nothing loaded; once you've moved on it works again.
        case sceneHolds
        /// Kept, but the moment wouldn't open.
        case failed
    }

    /// Every rewind in play goes this way (RewindSheet, the rewind proof): first, would the game
    /// take a load here at all (a scene that refuses every load keeps nothing: a seam made there
    /// couldn't be gone back to from it either); then where you are kept (keepPlace); only then
    /// the moment loaded.
    func rewind(to slot: Int, library: Library) async -> RewindResult {
        await running {
            guard await waitForLoad(maxWait: 10) else { return .sceneHolds }
            switch await keepPlace(library: library) {
            case .saved(let seam): return await load(slot: slot, how: .rewind, library: library) ? .rewound(seam: seam) : .failed
            case .noRoom: return .noRoom
            case .notCalm, .failed: return .notCalm
            }
        }
    }

    /// The write itself. The bridge answers once the file is on disk, so the
    /// rest follows at once: the picture, the journal copied beside the save
    /// (iCloud is told), then the library's list catches up.
    private func write(slot: Int, name: String, seam: Bool = false, library: Library) async -> Bool {
        writing = true
        defer { writing = false }
        guard let written = await engine.save(slot: slot, name: name) else { return false }
        library.noteName(name, slot: slot, of: game)
        // The save's picture: the game screen at its own resolution, taken as the save was made
        // (sharper than an engine's half-size thumbnail, and there for engines that keep none).
        // None read: the slot's old picture goes (it showed the save before) and the engine's
        // thumbnail stands in (syncSaves).
        let picture = SaveFiles.picture(slot: slot, game: game)
        if let data = written.picture?.pngData() {
            try? FileManager.default.createDirectory(at: Paths.saves(for: game), withIntermediateDirectories: true)
            try? data.write(to: picture, options: .atomic)
        } else {
            try? FileManager.default.removeItem(at: picture)
        }
        library.journalSaved(game, slot: slot, run: recorder.runNow(), seam: seam)
        if engine.supportsSaves { library.syncSaves(game, with: await engine.listSaves()) }
        return true
    }

    /// A save the game wrote from its own menu (no app save, so no journal
    /// copied): seen on the play screen's two-second watch, it gets the live
    /// journal now, which is that moment's within a tick. Only saves written in
    /// this session whose journal is missing or older than the save itself.
    func noteOwnSaves(library: Library) {
        guard !writing else { return }      // the app's own save copies its journal itself
        let fm = FileManager.default, root = Paths.root(for: game)
        func modified(_ url: URL) -> Date? { (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate }
        for (slot, file) in SaveFiles.files(for: game) {
            guard let written = modified(file), written > opened else { continue }
            let journal = root.appendingPathComponent(SaveFiles.journal(slot))
            if fm.fileExists(atPath: journal.path), let kept = modified(journal), kept >= written.addingTimeInterval(-2) { continue }
            AppLog.note("saves: %@ slot %d was saved from the game's own menu; its journal follows", game.id, slot)
            library.journalSaved(game, slot: slot, run: recorder.runNow())
        }
    }

    /// How many readings, a quarter of a second apart, a Continue's scene has to change in.
    private static let sceneReadings = 24

    /// Every load goes this way (Continue, quickload, Rewind): the
    /// save's journal becomes the live one; a save without one starts the
    /// journal again. `verify` (Continue) also waits for the scene to change,
    /// since a load can be accepted and still not take; engines that can't
    /// report a room are trusted. `force`: load past a start screen that
    /// switches loading off (MI2's "Check one"). Watched by the crash catch (CrashCatch): its
    /// marker before, gone once the game has run `CrashCatch.settle` after a load that took (or the
    /// player holds it first), at once after one refused. `how` is the report's word for it (a Continue when verified, else a load).
    /// A save cut short (SaveFiles.cutShort) is refused before any of it: the engine never sees it.
    func load(slot: Int, force: Bool = false, verify: Bool = false, how: CrashCatch.How? = nil, library: Library) async -> Bool {
        // A save cut short is never handed to the engine (SaveFiles.cutShort): refused, as a load the game turned down.
        if SaveFiles.cutShort(slot: slot, of: game) {
            AppLog.note("saves: %@ slot %d is cut short (its file doesn't read to its end); not loaded", game.id, slot)
            return false
        }
        let booted = engine.bootSlot == slot && force
        // A game that booted into its save wrote its marker as it started (ScummVMEngine.start).
        let watch = booted ? CrashCatch.current(game, slot: slot) : CrashCatch.loading(game, slot: slot, how: how ?? (verify ? .continue : .load))
        let ok = await loadNow(slot: slot, force: force, verify: verify, library: library)
        if let watch {
            if ok { settle(watch) } else { CrashCatch.clear(watch) }
        }
        return ok
    }

    /// The honest "loaded and running": the game's own running time (`ran`: never while held under a
    /// pause or the app away) past `CrashCatch.settle` since the load took, or the player holding the game
    /// first (a pause, THE STORY SO FAR, leaving the app: the engine ran the load fine, and a marker kept
    /// past that would ask falsely after iOS reaps the app). The screen gone first: done too.
    /// Judged from the moment the load took (`CrashCatch.Settling`): THE STORY SO FAR, up straight after a
    /// Continue, holds a game that never ran free, and that hold counts (27 Dec 2026: Steel Sky asked falsely).
    private func settle(_ watch: CrashCatch.Marker) {
        let from = ContinuousClock.now, heldAsItTook = held
        Task { [weak self] in
            var settling = CrashCatch.Settling(heldAsItTook: heldAsItTook)
            while let s = self, !settling.done(held: s.held, ran: s.ran(since: from)) {
                try? await Task.sleep(for: .milliseconds(250))
            }
            CrashCatch.clear(watch)
        }
    }

    /// A picture coming in after a load. Many engines fade a room in from black by its palette once the
    /// room is set (Queen's palFadeIn, about a third of a second), so `load` sees the scene change while
    /// the screen is still black, and a hold at that moment froze the fade there: THE STORY SO FAR over a
    /// black Flight of the Amazon Queen (29 Dec 2026). Settled once the picture is lit and has stopped
    /// brightening; judged from the frame itself (palette applied), so it holds for every engine.
    struct PictureSettle {
        /// Mean brightness (0...1) under which the picture is still black.
        static let lit = 0.02
        /// Brighter than the reading before by more than this: still coming in (a share of it, and a
        /// little over for a nearly black room), not a sprite moving.
        static let rising = 0.02
        /// The longest it's waited on, in the game's running time: a scene truly black (a cutscene's) is held anyway.
        static let limit: Duration = .seconds(3)
        private var last: Double?
        /// One reading (nil: the engine gave no picture, so nothing to wait for); true once settled.
        mutating func settled(_ brightness: Double?) -> Bool {
            guard let b = brightness else { return true }
            defer { last = b }
            guard b >= Self.lit, let last else { return false }
            return b <= last * (1 + Self.rising) + 0.002
        }
    }

    /// Waits, with the game running, until its picture has settled (PictureSettle): before a hold that
    /// would freeze it, as THE STORY SO FAR's after a Continue. A reading every tenth of a second.
    func pictureSettles() async {
        let from = ContinuousClock.now
        var settle = PictureSettle()
        var seen: [String] = []
        while !Task.isCancelled, ran(since: from) < PictureSettle.limit {
            guard await letGoes() else { break }        // held (a sheet, the app away): no readings till it runs
            let b = await engine.screenshot().flatMap(Self.brightness)
            seen.append(b.map { String(format: "%.2f", $0) } ?? "none")
            if settle.settled(b) { break }
            try? await Task.sleep(for: .milliseconds(100))
        }
        AppLog.note("play: the picture settled after %d readings (%@)", seen.count, seen.joined(separator: " "))
    }

    /// A frame's mean brightness (0...1), read from a small copy of it.
    private static func brightness(_ image: UIImage) -> Double? {
        guard let cg = image.cgImage else { return nil }
        let w = 32, h = 20
        var px = [UInt8](repeating: 0, count: w * h * 4)
        let drawn: Bool = px.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            ctx.interpolationQuality = .low
            ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        guard drawn else { return nil }
        var sum = 0
        for i in stride(from: 0, to: px.count, by: 4) { sum += 299 * Int(px[i]) + 587 * Int(px[i + 1]) + 114 * Int(px[i + 2]) }
        return Double(sum) / Double(w * h * 255 * 1000)
    }

    private func loadNow(slot: Int, force: Bool, verify: Bool, library: Library) async -> Bool {
        // An engine that booted straight into this save (Steel Sky) has loaded it already.
        if engine.bootSlot == slot, force {
            if library.journalLoaded(game, slot: slot) { recorder.reload() } else { recorder.reset(fromStart: false) }
            return true
        }
        // A Continue under a pause (the app left as the game came up) waits for the player.
        if verify, game.continueMode == .afterSkip {
            for _ in 0..<2 {
                guard await letGoes() else { return false }
                engine.skip(); try? await Task.sleep(for: .milliseconds(1500))
            }
        }
        if verify, await !letGoes() { return false }
        // Every reading bounded (BoundedRead), so a Continue is truly never past the boot card's limit.
        let read = BoundedRead<GameState?>()
        func room() async -> Int? { await read.answer(within: Self.readLimit) { [engine] in await engine.captureState() }??.room }
        let before = verify ? (await room() ?? -1) : -1
        var ok = await engine.load(slot: slot, force: force)
        // Simon the Sorcerer refuses a load during its intro and cutscenes, as the
        // original's own quick load did: get past it (Skip) and ask again.
        var tries = 0
        while !ok, verify, game.continueMode == .whenAllowed, tries < 10 {
            guard await letGoes() else { return false }
            tries += 1
            engine.skip()
            try? await Task.sleep(for: .milliseconds(2500))
            ok = await engine.load(slot: slot)
        }
        guard ok else { return false }
        if verify, engine.supportsState {
            // It took if the scene changed, or (a save made in the very room the
            // game boots into) the game is in the room that save's journal recorded. Judged by
            // `sceneReadings` answers, not by the clock: six seconds on a phone that answers at once,
            // longer on one so busy that a load which took hasn't shown yet (never past the boot card's limit).
            // Only the running game's count, from the first again once it's let go (`ran`). A read that
            // doesn't answer within `readLimit` counts as a reading.
            let saved = Journal.load(game: game.id, slot: slot)?.lastRoom ?? -1
            let asked = ContinuousClock.now
            var moved = false
            var readings = 0
            while !moved, readings < Self.sceneReadings, ran(since: asked) < Self.bootLimit {
                if held { guard await letGoes() else { return false }; readings = 0 }
                readings += 1
                try? await Task.sleep(for: .milliseconds(250))
                if let room = await room(), room > 0,
                   room != before || (room == saved && ran(since: asked) > .seconds(1)) { moved = true }
            }
            guard moved else { return false }
        }
        if library.journalLoaded(game, slot: slot) { recorder.reload() } else { recorder.reset(fromStart: false) }
        return true
    }
}
