// Android: models/Catalog.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The games PointyClicky supports, from the feed: the master list's games
/// whose details are written (title, year, synopsis, box front, where it is
/// sold, the files that identify it, the engine, the native frame). "wall" is
/// the Hall of Fame, in the studio's order.
enum Catalog {
    private struct File: Decodable, Sendable {
        var wall: [String]; var games: [Game]; var disclosures: [String: String]?
        /// The controls guide (content/controls.json): families and which each game plays as.
        var controls: ControlsGuide.Book? = nil
    }

    /// The feed the server last sent. Nothing ships in the app: until the
    /// first feed arrives (seconds after install) the catalogue is empty.
    private static func load() -> File {
        var f = (try? Data(contentsOf: Feed.catalogFile)).flatMap { try? JSONDecoder().decode(File.self, from: $0) }
            ?? File(wall: [], games: [])
        #if DEBUG
        // Testing games before they're published: Documents/coming.json (same
        // shape as content/details-coming.json) adds them on this device only,
        // and replaces a published game's details with its own.
        // It may carry the whole wall too, games not live yet included (build/feed/coming.json).
        struct Coming: Decodable { var games: [Game]; var wall: [String]?; var controls: ControlsGuide.Book? }
        if let data = try? Data(contentsOf: Paths.documents.appendingPathComponent("coming.json")),
           let coming = try? JSONDecoder().decode(Coming.self, from: data) {
            // A game already in the feed takes the local copy's details (testing a change to it),
            // but keeps the feed's manual when the copy names none: an old copy without manuals read
            // as every manual withdrawn, and Manuals deleted them (Simon's Monkey 2, 30 Dec 2026).
            let local = Dictionary(coming.games.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
            f.games = f.games.map { live in
                guard var g = local[live.id] else { return live }
                if g.manual == nil { g.manual = live.manual }
                return g
            }
            let have = Set(f.games.map(\.id))
            f.games += coming.games.filter { !have.contains($0.id) }
            if let wall = coming.wall { f.wall = wall }
            if let controls = coming.controls { f.controls = controls }
        }
        #endif
        return f
    }
    /// One reading of the feed, never changed once made: a new feed swaps in a
    /// whole new one, so an import reading it off the main thread never sees
    /// half of each.
    private final class Snapshot: Sendable {
        let file: File
        let byID: [String: Game]
        let sharedFolders: Set<String>
        init(_ file: File) {
            self.file = file
            byID = Dictionary(file.games.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            sharedFolders = Catalog.sharedFolders(among: file.games)
        }
    }
    private static let lock = NSLock()
    nonisolated(unsafe) private static var current = Snapshot(load())
    private static var snapshot: Snapshot { lock.withLock { current } }

    /// A new feed has been written: read it.
    static func reload() { let next = Snapshot(load()); lock.withLock { current = next } }
    static func decodes(_ data: Data) -> Bool { (try? JSONDecoder().decode(File.self, from: data)) != nil }

    static var isEmpty: Bool { snapshot.file.games.isEmpty }
    static var all: [Game] { snapshot.file.games }
    /// The Hall of Fame: the games on the wall, box art first, in the wall's order.
    static var hallOfFame: [Game] { let s = snapshot; return s.file.wall.compactMap { s.byID[$0] } }
    static func game(_ id: String) -> Game? { snapshot.byID[id] }
    /// Short folder names (lowercased: the phone's folders ignore case) that two or
    /// more games would take. Those games' folders carry their whole titles (Game.folderName).
    static var sharedFolders: Set<String> { snapshot.sharedFolders }
    static func sharedFolders(among games: [Game]) -> Set<String> {
        var seen: Set<String> = [], shared: Set<String> = []
        for name in games.map({ $0.shortFolderName.lowercased() }) where !seen.insert(name).inserted { shared.insert(name) }
        return shared
    }
    /// The games that would share this folder's name by their short titles (none: it is one game's).
    static func sharers(ofFolder name: String) -> [Game] {
        let s = snapshot, key = name.lowercased()
        return s.sharedFolders.contains(key) ? s.file.games.filter { $0.shortFolderName.lowercased() == key } : []
    }
    /// What to say beside a store's link when it's an affiliate link (from the feed; nil when it isn't).
    static func disclosure(for store: String) -> String? { snapshot.file.disclosures?[store] }
    /// The controls guide's families and games, as the feed has them (nil before a feed that carries them).
    static var controls: ControlsGuide.Book? { snapshot.file.controls }
}
