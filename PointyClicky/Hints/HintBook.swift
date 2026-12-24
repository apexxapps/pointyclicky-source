// Android: hints/HintBook.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The master hint file for one game: compiled once from several walkthroughs
/// into our own words, grounded in the engine's room numbers and object names.
/// See docs/HINTS.md for the format and the authoring pipeline.
struct HintBook: Codable, ShelfItem {
    struct Chapter: Codable, Identifiable {
        let id: String
        let title: String
        let weight: Double          // share of the whole game, all chapters sum to 1
    }

    /// (v1 books) A branch by the value that shows it. The decoder turns a book's
    /// paths into a fork of their own, `path`, decided the old way (HintBook.forks).
    struct Path: Codable, Identifiable {
        struct Detect: Codable { let `var`: String; let equals: Int }
        let id: String
        let title: String
        let detect: Detect
    }

    /// Where the game forks (docs/HINTS.md, "Branches"): undecided until its
    /// `decidedBy` step is done (values before then are ignored: Atlantis's New
    /// York), then the branch whose `when` holds, leaning until `lockedWhen` holds
    /// (locked at once without one), or off when none does. `compat`: a v1 book's
    /// paths, decided the old way (the first live match, never cleared).
    struct Fork: Codable, Identifiable {
        struct Branch: Codable, Identifiable { let id: String; var title: String; var when = Condition() }
        let id: String
        var title: String
        var decidedBy: String?
        var lockedWhen: Condition?
        var branches: [Branch]
        var compat = false
        enum CodingKeys: String, CodingKey { case id, title, decidedBy = "decided_by", lockedWhen = "locked_when", branches }
        init(id: String, title: String, decidedBy: String?, lockedWhen: Condition?, branches: [Branch], compat: Bool) {
            self.id = id; self.title = title; self.decidedBy = decidedBy; self.lockedWhen = lockedWhen; self.branches = branches; self.compat = compat
        }
        init(from d: Decoder) throws {
            let c = try d.container(keyedBy: CodingKeys.self)
            id = try c.decode(String.self, forKey: .id)
            title = try c.decodeIfPresent(String.self, forKey: .title) ?? id
            decidedBy = try c.decodeIfPresent(String.self, forKey: .decidedBy)
            lockedWhen = try c.decodeIfPresent(Condition.self, forKey: .lockedWhen).flatMap { $0.isEmpty ? nil : $0 }
            branches = try c.decode([Branch].self, forKey: .branches)
        }
    }

    /// Something the game settles at a new game and the player learns as they go
    /// (Blade Runner's replicants, Maniac Mansion's party): steps say which they
    /// apply to (`applies_when: {"fact": ...}`).
    struct Fact: Codable, Identifiable { let id: String; var title: String?; var when = Condition() }

    // Every list below is optional in the file; missing means empty.

    struct Where: Codable {
        var rooms: [Int] = []
        var names: [String] = []
        init() {}
        init(from d: Decoder) throws {
            let c = try d.container(keyedBy: CodingKeys.self)
            rooms = try c.decodeIfPresent([Int].self, forKey: .rooms) ?? []
            names = try c.decodeIfPresent([String].self, forKey: .names) ?? []
        }
    }

    struct Needs: Codable {
        var inventory: [String] = []
        var done: [String] = []
        init() {}
        init(from d: Decoder) throws {
            let c = try d.container(keyedBy: CodingKeys.self)
            inventory = try c.decodeIfPresent([String].self, forKey: .inventory) ?? []
            done = try c.decodeIfPresent([String].self, forKey: .done) ?? []
        }
    }

    /// A fork branch reference ("path.wits"), split at its first dot: the one
    /// reading for a step's `branch` and a condition's. Nil without a dot.
    static func branchRef(_ text: String) -> (fork: String, branch: String)? {
        guard let dot = text.firstIndex(of: ".") else { return nil }
        return (String(text[..<dot]), String(text[text.index(after: dot)...]))
    }

    /// A condition on the game: every key holds (and). `holds` objects by the game's own
    /// number (survives the game renaming them), `lacks` none of these carried (from 1.8.3:
    /// an older app drops it, so a book live for one writes `not` + `holds`), `vars` values
    /// by key ("v213", "b46", "q22"), `visited_room`; and (v2 books) `any`, `all`, `not`, a `fact` or a fork's
    /// `branch` ("path.wits"). Nothing in it: it never holds. A key it doesn't know
    /// (a runthrough's `room`) is ignored, as 1.4.5 ignored it.
    struct Condition: Codable, Equatable {
        var inventoryHas: [String] = []
        var holds: [Int] = []
        var lacks: [Int] = []            // none of these carried (from 1.8.3; older apps drop it)
        var vars: [String: Int] = [:]
        var visitedRoom: Int? = nil
        var any: [Condition] = []
        var all: [Condition] = []
        var not: [Condition] = []        // none or one
        var fact: String? = nil
        var branch: String? = nil

        enum CodingKeys: String, CodingKey { case inventoryHas = "inventory_has", holds, lacks, vars, visitedRoom = "visited_room", any, all, not, fact, branch }
        init() {}
        init(vars: [String: Int]) { self.vars = vars }
        init(from d: Decoder) throws {
            let c = try d.container(keyedBy: CodingKeys.self)
            inventoryHas = try c.decodeIfPresent([String].self, forKey: .inventoryHas) ?? []
            holds = try c.decodeIfPresent([Int].self, forKey: .holds) ?? []
            lacks = try c.decodeIfPresent([Int].self, forKey: .lacks) ?? []
            vars = try c.decodeIfPresent([String: Int].self, forKey: .vars) ?? [:]
            visitedRoom = try c.decodeIfPresent(Int.self, forKey: .visitedRoom)
            any = (try c.decodeIfPresent([Condition].self, forKey: .any) ?? []).filter { !$0.isEmpty }
            all = (try c.decodeIfPresent([Condition].self, forKey: .all) ?? []).filter { !$0.isEmpty }
            not = (try c.decodeIfPresent(Condition.self, forKey: .not)).map { $0.isEmpty ? [] : [$0] } ?? []
            fact = try c.decodeIfPresent(String.self, forKey: .fact)
            branch = try c.decodeIfPresent(String.self, forKey: .branch)
        }
        func encode(to e: Encoder) throws {
            var c = e.container(keyedBy: CodingKeys.self)
            if !inventoryHas.isEmpty { try c.encode(inventoryHas, forKey: .inventoryHas) }
            if !holds.isEmpty { try c.encode(holds, forKey: .holds) }
            if !lacks.isEmpty { try c.encode(lacks, forKey: .lacks) }
            if !vars.isEmpty { try c.encode(vars, forKey: .vars) }
            try c.encodeIfPresent(visitedRoom, forKey: .visitedRoom)
            if !any.isEmpty { try c.encode(any, forKey: .any) }
            if !all.isEmpty { try c.encode(all, forKey: .all) }
            if let n = not.first { try c.encode(n, forKey: .not) }
            try c.encodeIfPresent(fact, forKey: .fact)
            try c.encodeIfPresent(branch, forKey: .branch)
        }
        var isEmpty: Bool {
            inventoryHas.isEmpty && holds.isEmpty && lacks.isEmpty && vars.isEmpty && visitedRoom == nil && any.isEmpty && all.isEmpty
                && not.isEmpty && fact == nil && branch == nil
        }
    }
    typealias DoneWhen = Condition

    /// A step as the app reads it. The book's runner fields (`do`, `via`,
    /// `via_from`, `show`, and the book's `hubs`) are the walkthrough engine's;
    /// the decoder skips them.
    struct Step: Codable, Identifiable {
        let id: String
        let chapter: String
        var path: String? = nil
        let goal: String
        var title: String? = nil     // the player's problem, spoiler-free ("Something of the dead")
        var `as`: String? = nil      // which hero plays it, in a game with several (Day of the Tentacle's "Hoagie")
        var `where` = Where()
        var needs = Needs()
        var objects: [String] = []
        let nudge: String
        let hint: String
        let solution: String
        var doneLine: String? = nil  // once it's done, the save cards' story line ("You've met Largo LaGrande and ..."); books from before engine 3.1 have none
        var story: String? = nil     // THE STORY SO FAR once it's done (walkthroughs/STORY.md), on every few steps: the recap card's (Recap)
        var doneWhen = DoneWhen()
        /// (v2) The fork branch it belongs to ("path.wits"); a v1 step's `path` is the fork `path`'s.
        var branch: String? = nil
        /// (v2) No longer possible in this playthrough once this holds (Lucy is dead).
        var lostWhen: Condition? = nil
        /// (v2) Only part of the game when this holds (a fact: Lucy is a replicant).
        var appliesWhen: Condition? = nil

        enum CodingKeys: String, CodingKey {
            case id, chapter, path, goal, title, `as`, `where`, needs, objects, nudge, hint, solution, story
            case doneWhen = "done_when", doneLine = "done_line", branch, lostWhen = "lost_when", appliesWhen = "applies_when"
        }

        /// The fork and branch it belongs to, if any.
        var forkBranch: (fork: String, branch: String)? {
            (branch ?? path.map({ "path.\($0)" })).flatMap(HintBook.branchRef)
        }

        init(from d: Decoder) throws {
            let c = try d.container(keyedBy: CodingKeys.self)
            id = try c.decode(String.self, forKey: .id)
            chapter = try c.decode(String.self, forKey: .chapter)
            path = try c.decodeIfPresent(String.self, forKey: .path)
            goal = try c.decode(String.self, forKey: .goal)
            title = try c.decodeIfPresent(String.self, forKey: .title)
            `as` = try c.decodeIfPresent(String.self, forKey: .`as`)
            `where` = try c.decodeIfPresent(Where.self, forKey: .where) ?? Where()
            needs = try c.decodeIfPresent(Needs.self, forKey: .needs) ?? Needs()
            objects = try c.decodeIfPresent([String].self, forKey: .objects) ?? []
            nudge = try c.decode(String.self, forKey: .nudge)
            hint = try c.decode(String.self, forKey: .hint)
            solution = try c.decode(String.self, forKey: .solution)
            doneLine = try c.decodeIfPresent(String.self, forKey: .doneLine)
            story = try c.decodeIfPresent(String.self, forKey: .story)
            doneWhen = try c.decodeIfPresent(DoneWhen.self, forKey: .doneWhen) ?? DoneWhen()
            branch = try c.decodeIfPresent(String.self, forKey: .branch)
            lostWhen = try c.decodeIfPresent(Condition.self, forKey: .lostWhen).flatMap { $0.isEmpty ? nil : $0 }
            appliesWhen = try c.decodeIfPresent(Condition.self, forKey: .appliesWhen).flatMap { $0.isEmpty ? nil : $0 }
        }
    }

    let game: String
    let voice: String
    var paths: [Path] = []
    var characters: [String: Int] = [:]   // several heroes: name -> actor number (the engine's "ego")
    /// Flags kept as bits of the variables (SCUMM v3: Loom): `b<n>` is bit n & 15 of Var[n >> 4].
    var bitsInVars = false
    /// Values its engine keeps by name, not in arrays (The Longest Journey): the
    /// key a step names ("v89900002") -> its archive's key in the engine's state
    /// store, so the reader can find it when its archive isn't loaded.
    var probe: [String: String] = [:]
    /// The chapters only go forward (Blade Runner's Acts, The Longest Journey's
    /// chapters): once a step of a later chapter is done, the chapters before it
    /// are over, their steps done by implication (HintMatcher.update).
    var chaptersClose = false
    /// (v2) Where the game forks; a v1 book's `paths` are the fork `path` (compat).
    var forks: [Fork] = []
    /// (v2) What the game settles at a new game.
    var facts: [Fact] = []
    /// (v2) The items the steps' `needs` name, lowercased -> the game's own numbers for each
    /// (every item the game calls that, read from its data by books.py): how a needed item
    /// is told, in every language (HintMatcher.carries; docs/HINTS.md). A book without it
    /// reads names only.
    var items: [String: [Int]] = [:]
    /// An item's numbers as a book writes them: a list, or one number alone (Sam & Max's
    /// book of 28 Nov 2026, published before the lists).
    private struct Numbers: Decodable {
        let all: [Int]
        init(from d: Decoder) throws {
            let c = try d.singleValueContainer()
            all = try (try? c.decode([Int].self)) ?? [c.decode(Int.self)]
        }
    }
    /// (v2, read from 1.6.0) THE END (Completion): the state that exists only once the game's
    /// finale has played, on the walkthrough's last moment. Shipped only once a runthrough has
    /// played through it from a new game (books.py); nil before, and the game is never stamped.
    struct End: Codable { var when: Condition }
    var end: End?
    let chapters: [Chapter]
    let steps: [Step]

    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        game = try c.decode(String.self, forKey: .game)
        voice = try c.decode(String.self, forKey: .voice)
        paths = try c.decodeIfPresent([Path].self, forKey: .paths) ?? []
        characters = try c.decodeIfPresent([String: Int].self, forKey: .characters) ?? [:]
        bitsInVars = try c.decodeIfPresent(Bool.self, forKey: .bitsInVars) ?? false
        probe = try c.decodeIfPresent([String: String].self, forKey: .probe) ?? [:]
        chaptersClose = try c.decodeIfPresent(Bool.self, forKey: .chaptersClose) ?? false
        forks = try c.decodeIfPresent([Fork].self, forKey: .forks) ?? []
        facts = try c.decodeIfPresent([Fact].self, forKey: .facts) ?? []
        items = Dictionary((try c.decodeIfPresent([String: Numbers].self, forKey: .items) ?? [:]).map { ($0.key.lowercased(), $0.value.all) }) { a, _ in a }
        end = try c.decodeIfPresent(End.self, forKey: .end).flatMap { $0.when.isEmpty ? nil : $0 }
        chapters = try c.decode([Chapter].self, forKey: .chapters)
        steps = try c.decode([Step].self, forKey: .steps)
        // A v1 book's paths: the fork `path`, decided the old way (unless the book declares one).
        if !paths.isEmpty, !forks.contains(where: { $0.id == "path" }) {
            forks.append(Fork(id: "path", title: "Path", decidedBy: nil, lockedWhen: nil,
                              branches: paths.map { Fork.Branch(id: $0.id, title: $0.title, when: Condition(vars: [$0.detect.var: $0.detect.equals])) },
                              compat: true))
        }
    }

    /// Does this game have a book on this device? Books come from the server
    /// (Shelves.books), so this changes as they arrive; screens redraw with it.
    @MainActor static func exists(for gameID: String) -> Bool { Shelves.books.available.contains(gameID) }

    /// The game's book as last downloaded, if there is one.
    static func load(for gameID: String) -> HintBook? { Shelves.book(gameID) }

    static func load(url: URL, gameID: String) -> HintBook? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        do { return try JSONDecoder().decode(HintBook.self, from: data) }
        catch { AppLog.note("hints: %@ failed to decode: %@", gameID, "\(error)"); return nil }
    }
}
