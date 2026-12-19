// Android: hints/Journal.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The Journal: what the app has seen the player do in one game. Ours, not
/// the game's. Written from engine snapshots, kept per game, and the thing the
/// hint engine compares against the Book. Travels with the cloud save later.
struct Journal: Codable, Equatable {
    struct Tried: Codable, Equatable { let room: Int; let sentence: String }

    /// What NudgeAI wrote for one puzzle, rung by rung, so reopening the hint
    /// screen shows it again without asking (and paying) twice.
    struct Rungs: Codable, Equatable {
        var nudge: String?
        var hint: String?
        var answer: String?
        subscript(ask: NudgeAI.Ask) -> String? {
            get { switch ask { case .nudge: nudge; case .hint: hint; case .next: answer } }
            set { switch ask { case .nudge: nudge = newValue; case .hint: hint = newValue; case .next: answer = newValue } }
        }
    }

    /// Where a fork went in this playthrough (HintMatcher): a branch, or none (off
    /// the routes the book covers); locked once it can't change.
    struct Fork: Codable, Equatable { var branch: String?; var locked = false }

    var done: Set<String> = []                 // step ids the Book says are finished
    var rungs: [String: Rungs] = [:]           // step id -> what the hint screen has shown
    var visitedRooms: Set<Int> = []
    var roomNames: [String: String] = [:]      // room number -> engine name, as seen
    var lastRoom: Int = -1
    var inventory: [String] = []               // what the player holds now
    var everHeld: [String] = []                // in order first seen
    /// The game's own numbers for everything held in this playthrough (HintMatcher.heldFor), kept from a new
    /// game on (1.7.4): nil in a journal begun before, which never learns it (what it held before is unknown).
    var held: Set<Int>?
    var tried: [Tried] = []                    // last sentences the player attempted
    var lines: [String] = []                   // recent dialogue seen
    var told: [String: [String]] = [:]         // step id -> nudges and hints already given (the model reads these, so it never repeats itself)
    var path: String?                          // the walkthrough route this playthrough is on, once known (also read by 1.4.5)
    var forks: [String: Fork] = [:]            // fork id -> where it went, once its deciding step is done
    var facts: [String: Bool] = [:]            // what the game settled at a new game, as last read
    var lost: Set<String> = []                 // steps no longer possible in this playthrough (never done by implication)
    var passed: Set<String> = []               // steps of chapters that are over, not seen done (never told as finished)
    var latest: String?                        // the step the Book saw finished last (the save card's story line)
    var ended: Bool?                           // this playthrough reached THE END: the book's end flag held (Completion); travels with each save
    /// This playthrough's clock: time played since the journal started fresh
    /// (a new game), carried into each save's copy and back on a load (so a
    /// save's card says how far into its own run it was made: "2h 14m into
    /// the game"). Nil when it isn't known: a journal from before the clock, or
    /// one restarted by a save that came without its own. Never the game's total.
    var run: TimeInterval?
    /// A save's copy only: this save is the place the player was when they rewound
    /// ("Before you went back", Rewind's seam). Set by `snapshot` and `markSeam`, never
    /// read from the live journal (a load copies a save's journal in; the next snapshot
    /// says again whether its save is a seam).
    var seam: Bool?

    init() {}

    /// Field by field, each optional: a journal from an older version (or a
    /// newer one) still reads, missing fields empty. The hint screen's words,
    /// once kept in `told` under "<step>#nudge" keys, move to `rungs`.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func get<T: Decodable>(_ key: CodingKeys, _ empty: T) -> T { (try? c.decodeIfPresent(T.self, forKey: key)) ?? empty }
        done = get(.done, []); rungs = get(.rungs, [:]); visitedRooms = get(.visitedRooms, [])
        roomNames = get(.roomNames, [:]); lastRoom = get(.lastRoom, -1); inventory = get(.inventory, [])
        everHeld = get(.everHeld, []); held = get(.held, nil); tried = get(.tried, []); lines = get(.lines, []); told = get(.told, [:])
        path = get(.path, nil); latest = get(.latest, nil); run = get(.run, nil); seam = get(.seam, nil); ended = get(.ended, nil)
        forks = get(.forks, [:]); facts = get(.facts, [:]); lost = get(.lost, []); passed = get(.passed, [])
        // (Older copies also carry `played`, the game's total at the save: not
        // this run's, so never read.)
        for (key, texts) in told {
            guard let hash = key.lastIndex(of: "#"), let text = texts.first else { continue }
            let step = String(key[..<hash])
            switch key[key.index(after: hash)...] {
            case "nudge": rungs[step, default: Rungs()].nudge = text
            case "hint": rungs[step, default: Rungs()].hint = text
            case "answer": rungs[step, default: Rungs()].answer = text
            default: continue
            }
            told[key] = nil
        }
    }

    private static let keep = (tried: 24, lines: 16)

    /// Folds one snapshot in. Returns true if anything changed.
    mutating func observe(_ s: GameState) -> Bool {
        var changed = false
        if s.room >= 0 {
            if visitedRooms.insert(s.room).inserted { changed = true }
            if !s.roomName.isEmpty, roomNames[String(s.room)] != s.roomName { roomNames[String(s.room)] = s.roomName; changed = true }
            if lastRoom != s.room { lastRoom = s.room; changed = true }
        }
        if held != nil, !Set(s.inventoryIds).isSubset(of: held!) { held!.formUnion(s.inventoryIds); changed = true }
        if inventory != s.inventory {
            inventory = s.inventory
            for item in s.inventory where !everHeld.contains(item) { everHeld.append(item) }
            changed = true
        }
        let sentence = s.sentence.trimmingCharacters(in: .whitespaces)
        if sentence.count > 4, !s.inCutscene, s.room >= 0 {
            let t = Tried(room: s.room, sentence: sentence)
            if tried.last != t { tried.append(t); tried = Array(tried.suffix(Self.keep.tried)); changed = true }
        }
        for line in s.recentText where !line.isEmpty && !lines.contains(line) {
            lines.append(line); changed = true
        }
        if lines.count > Self.keep.lines { lines = Array(lines.suffix(Self.keep.lines)) }
        return changed
    }

    mutating func remember(step: String, told text: String) {
        told[step, default: []].append(text)
    }

    func name(ofRoom room: Int) -> String { roomNames[String(room)] ?? "room \(room)" }

    // MARK: Persistence

    /// A save's copy, if it has one.
    static func load(game: String, slot: Int) -> Journal? {
        url(game: game, slot: slot).flatMap(read)
    }

    static func load(game: String) -> Journal {
        url(game: game).flatMap(read) ?? Journal()
    }

    /// Written atomically; a game the catalogue doesn't know keeps nothing.
    func save(game: String) {
        guard let url = Self.url(game: game), let data = try? JSONEncoder().encode(self) else { return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: url, options: .atomic)
    }

    private static func read(_ url: URL) -> Journal? {
        (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(Journal.self, from: $0) }
    }

    /// The live journal and a save's copy, named by SaveFiles.
    static func url(game: String) -> URL? {
        Catalog.game(game).map { Paths.root(for: $0).appendingPathComponent(Paths.journalFolder).appendingPathComponent(SaveFiles.liveJournal) }
    }
    static func url(game: String, slot: Int) -> URL? {
        Catalog.game(game).map { Paths.root(for: $0).appendingPathComponent(SaveFiles.journal(slot)) }
    }

    /// Journals follow saves (decided 4 Nov 2026): saving to a slot copies the
    /// live journal beside it, stamped with its run clock at that moment (the
    /// save card's "2h 14m into the game"); loading a slot brings that copy back.
    /// The one writer of a save's journal; SaveStory is its one reader.
    /// Written whole and atomically: a killed app leaves the old copy or the new.
    static func snapshot(game: String, slot: Int, run: TimeInterval?, seam: Bool = false) {
        guard let to = url(game: game, slot: slot) else { return }
        var copy = load(game: game)
        copy.run = run
        copy.seam = seam ? true : nil
        guard let data = try? JSONEncoder().encode(copy) else { return }
        try? FileManager.default.createDirectory(at: to.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: to, options: .atomic)
    }

    /// A save copied into a kept slot as Rewind's seam (Library.keepPlace): its journal
    /// says so (one made if the save came without one).
    static func markSeam(game: String, slot: Int) {
        guard let to = url(game: game, slot: slot) else { return }
        var copy = load(game: game, slot: slot) ?? Journal()
        copy.seam = true
        guard let data = try? JSONEncoder().encode(copy) else { return }
        try? FileManager.default.createDirectory(at: to.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: to, options: .atomic)
    }

    @discardableResult
    static func restore(game: String, slot: Int) -> Bool {
        guard let from = url(game: game, slot: slot), let to = url(game: game) else { return false }
        return replace(to, with: from)
    }

    /// Copies `source` over `target` in one step: a killed app leaves the old
    /// file or the new one, never neither.
    @discardableResult
    private static func replace(_ target: URL, with source: URL) -> Bool {
        let fm = FileManager.default
        guard fm.fileExists(atPath: source.path) else { return false }
        let temp = target.deletingLastPathComponent().appendingPathComponent(".copy-" + target.lastPathComponent)
        try? fm.removeItem(at: temp)
        guard (try? fm.copyItem(at: source, to: temp)) != nil else { return false }
        if fm.fileExists(atPath: target.path) {
            return (try? fm.replaceItemAt(target, withItemAt: temp)) != nil
        }
        return (try? fm.moveItem(at: temp, to: target)) != nil
    }
}
