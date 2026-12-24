// Android: hints/Shelf.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// Something the server publishes per game: a hint book or a room map.
protocol ShelfItem: Decodable { var game: String { get } }

/// Per-game data kept in step with the server. The app ships none (decided
/// 6 Nov 2026): on launch, and whenever it comes back to the front, it asks
/// the server's index (GET /v1/<kind>) what's published, fetches anything new
/// or changed, and drops whatever the server no longer lists. So a game gets
/// hints, a progress map or a better one the day it's published, with no app
/// update. Files are kept in Application Support/<folder>, so they work offline.
@MainActor @Observable
final class Shelf<Item: ShelfItem> {
    let kind: String
    /// A shelf an older server may not have yet (books2, 1.4.6's hint books): when the
    /// server says it has no `kind`, the shelf this one stands in for (books, v1).
    /// Every book decodes either way (HintBook reads v1 and v2).
    let fallback: String?
    /// What one item is called, for `-local-<item>`.
    let item: String
    /// Games with an item on this device. Screens read it, so they redraw when one arrives.
    private(set) var available: Set<String>
    private var syncing = false
    /// Games whose item came from the Mac, not the server (DEBUG `-local-book`):
    /// a sync neither replaces nor drops them.
    private var pinned: Set<String> = []

    let folder: URL
    private var indexFile: URL { folder.appendingPathComponent("index.json") }

    func file(for gameID: String) -> URL { Self.file(gameID, in: folder) }
    nonisolated static func file(_ gameID: String, in folder: URL) -> URL { folder.appendingPathComponent("\(gameID).json") }

    init(kind: String, item: String, fallback: String? = nil, folder: URL) {
        self.kind = kind
        self.item = item
        self.fallback = fallback
        self.folder = folder
        let files = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        available = Set(files.filter { $0.hasSuffix(".json") && $0 != "index.json" }.map { String($0.dropLast(5)) })
        #if DEBUG
        pinLocal()
        #endif
    }

    #if DEBUG
    /// `-local-book <path>[|<path>…]`: hint books built on the Mac (server/api/books.py's
    /// app_book, written to files) go on the shelf as if they had been downloaded,
    /// without publishing them. Kept until the next launch without the flag (then the
    /// server's index decides again). Paths as DevArgs.paths reads them.
    private func pinLocal() {
        for url in DevArgs.paths("-local-\(item)") {
            let path = url.path
            guard let data = try? Data(contentsOf: url) else { AppLog.note("%@: -local file %@ not found", kind, path); continue }
            do {
                let item = try JSONDecoder().decode(Item.self, from: data)
                try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
                try data.write(to: file(for: item.game), options: .atomic)
                pinned.insert(item.game)
                available.insert(item.game)
                AppLog.note("%@: %@ from %@ (local, not the server's)", kind, item.game, path)
            } catch { AppLog.note("%@: -local file %@ didn't load: %@", kind, path, "\(error)") }
        }
    }
    #endif

    /// The item as last downloaded, if there is one. Callable from anywhere.
    /// Decoded once per version of the file: scoring every save reads the
    /// same book many times over.
    nonisolated static func load(_ gameID: String, from folder: URL) -> Item? {
        let url = file(gameID, in: folder)
        guard let stamp = (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate else { return nil }
        if let hit = ShelfCache.get(url.path, stamp) as? Item { return hit }
        guard let data = try? Data(contentsOf: url) else { return nil }
        do {
            let item = try JSONDecoder().decode(Item.self, from: data)
            ShelfCache.put(url.path, stamp, item)
            return item
        } catch { AppLog.note("%@ failed to decode: %@", gameID, "\(error)"); return nil }
    }

    /// The server's index: { "<kind>": { "<game>": { version, sha, status } } }.
    private struct Entry: Codable { let version: Int; let sha: String; let status: String }
    private func entries(_ data: Data, _ kind: String) -> [String: Entry]? {
        (try? JSONDecoder().decode([String: [String: Entry]].self, from: data))?[kind]
    }

    /// Asks once; a 304 costs nothing. Never throws away a good file for a bad download.
    func sync() async {
        guard !syncing else { return }
        syncing = true
        defer { syncing = false }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        if await sync(from: kind) == .missing, let fallback { _ = await sync(from: fallback) }
    }

    private enum Synced { case done, missing }

    /// One shelf of the server's into this one. `missing`: the server has no such shelf.
    private func sync(from kind: String) async -> Synced {
        let fm = FileManager.default
        let server = AppLinks.server
        let etagKey = "\(kind)ETag"
        // The shelf is locked (1.5.1; ShelfPass): every request carries this session's token.
        let pass = await ShelfPass.shared.headers()
        var req = URLRequest(url: server.appendingPathComponent("v1/\(kind)"))
        req.timeoutInterval = 15
        for (k, v) in pass { req.setValue(v, forHTTPHeaderField: k) }
        let local = (try? Data(contentsOf: indexFile)).flatMap { entries($0, kind) }
        if local != nil, let tag = UserDefaults.standard.string(forKey: etagKey) { req.setValue(tag, forHTTPHeaderField: "If-None-Match") }
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let http = response as? HTTPURLResponse else { return .done }     // no network: next time
        if http.statusCode == 304 { return .done }
        if http.statusCode == 404 {
            // No such shelf, or a refusal: either way nothing is thrown away. Any request from 1.5.1 on
            // (it says X-PC-Version, with or without a token: the session's ask may have failed) reads a
            // 404 as a refusal, never as the shelf missing: no fallback, or the frozen v1 books would be
            // written over the v2 ones (Twin, 30 Nov 2026; recce 1 Dec, C1). A refused token is asked
            // for afresh next time. Only a debug run that sends no headers keeps the fallback.
            if pass["X-PC-Shelf"] != nil { await ShelfPass.shared.drop() }
            if pass["X-PC-Version"] != nil { return .done }
            return .missing
        }
        guard http.statusCode == 200 else { return .done }
        guard let index = entries(data, kind) else { return .missing }

        var have = available
        for (game, entry) in index where !pinned.contains(game) && (local?[game]?.sha != entry.sha || !have.contains(game)) {
            var item = URLRequest(url: server.appendingPathComponent("v1/\(kind)/\(game)"))
            for (k, v) in pass { item.setValue(v, forHTTPHeaderField: k) }
            guard let (body, r) = try? await URLSession.shared.data(for: item), (r as? HTTPURLResponse)?.statusCode == 200,
                  let decoded = try? JSONDecoder().decode(Item.self, from: body), decoded.game == game else {
                AppLog.note("%@: %@ didn't arrive whole; keeping what we have", kind, game)
                return .done     // try the whole index again next time
            }
            try? body.write(to: file(for: game), options: .atomic)
            have.insert(game)
            AppLog.note("%@: %@ version %d (%@)", kind, game, entry.version, entry.status)
        }
        for game in have where index[game] == nil && !pinned.contains(game) {      // withdrawn on the server
            try? fm.removeItem(at: file(for: game))
            have.remove(game)
        }
        try? data.write(to: indexFile, options: .atomic)
        if let tag = http.value(forHTTPHeaderField: "ETag") { UserDefaults.standard.set(tag, forKey: etagKey) }
        if have != available { available = have }
        return .done
    }
}

/// Decoded shelf items by file, with the file's date: a newer file misses.
private enum ShelfCache {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var items: [String: (stamp: Date, item: Any)] = [:]
    static func get(_ path: String, _ stamp: Date) -> Any? {
        lock.withLock { items[path].flatMap { $0.stamp == stamp ? $0.item : nil } }
    }
    static func put(_ path: String, _ stamp: Date, _ item: Any) { lock.withLock { items[path] = (stamp, item) } }
}

/// The two shelves: hint books (walkthroughs) and room maps.
@MainActor
enum Shelves {
    nonisolated static let booksFolder = Paths.appSupport.appendingPathComponent("Hints")
    nonisolated static let mapsFolder = Paths.appSupport.appendingPathComponent("Maps")
    /// The hint books: v2 (books2, forks and the rest: 1.4.6), or v1 from a server without them.
    static let books = Shelf<HintBook>(kind: "books2", item: "book", fallback: "books", folder: booksFolder)
    static let maps = Shelf<RoomMap>(kind: "maps", item: "map", folder: mapsFolder)

    nonisolated static func book(_ gameID: String) -> HintBook? { Shelf<HintBook>.load(gameID, from: booksFolder) }
    nonisolated static func map(_ gameID: String) -> RoomMap? { Shelf<RoomMap>.load(gameID, from: mapsFolder) }

    static func sync() async {
        async let b: Void = books.sync()
        async let m: Void = maps.sync()
        _ = await (b, m)
    }
}
