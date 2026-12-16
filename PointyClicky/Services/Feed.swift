// Android: services/Feed.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import UIKit
import Observation

/// The feed: the master list's games with their details and box art, kept on
/// our server and versioned. The app ships none of it; on launch it asks the
/// server whether there is a newer feed, and if so downloads it and any covers
/// it doesn't have.
/// Covers are named by their content, so a changed box is a new file and an
/// old one can never be shown by mistake. Everything that shows a game
/// (Hall of Fame, Library, Home, a game's page) reads the same feed.
@MainActor @Observable
final class Feed {
    static let shared = Feed()

    /// Bumped when a new feed is applied, so the screens redraw.
    private(set) var revision = 0
    /// Every screen drawn again from the top (after a reset to a fresh install).
    func redraw() { revision += 1 }
    private(set) var syncing = false
    private(set) var unreachable = false

    // Fixed paths, read from anywhere (the catalogue loads off the main thread during imports).
    nonisolated static let folder = Paths.appSupport.appendingPathComponent("Feed")
    nonisolated static let coverFolder = folder.appendingPathComponent("covers")
    nonisolated static let catalogFile = folder.appendingPathComponent("catalog.json")
    private let etagKey = "feedETag"

    /// Asks once; does nothing if the server says nothing has changed.
    func sync() async {
        guard !syncing else { return }
        syncing = true; unreachable = false
        defer { syncing = false }
        let server = AppLinks.server
        // The game list is locked as the hint books are (1.5.1; ShelfPass): at a first launch this
        // is where the session's token is asked for, before the list itself.
        let pass = await ShelfPass.shared.headers()
        var req = URLRequest(url: server.appendingPathComponent("v1/feed"))
        req.timeoutInterval = 15
        for (k, v) in pass { req.setValue(v, forHTTPHeaderField: k) }
        if FileManager.default.fileExists(atPath: Self.catalogFile.path), let tag = UserDefaults.standard.string(forKey: etagKey) {
            req.setValue(tag, forHTTPHeaderField: "If-None-Match")
        }
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let http = response as? HTTPURLResponse else { unreachable = true; return }
        #if DEBUG
        // Games not live yet (Documents/coming.json, Catalog): their covers too.
        let comingCovers = Catalog.all.map(\.cover).filter { $0.hasPrefix("cover-") }
        if !comingCovers.isEmpty { await Self.fetchCovers(comingCovers.flatMap { [$0, $0 + "-half"] }, from: server); revision += 1 }
        #endif
        if http.statusCode == 304 { return }
        if http.statusCode != 200 {
            // Refused (no token, or ours out of date) or the server's trouble: keep the list we
            // have; with none, the Add tab offers Try again, which asks for a token afresh.
            if http.statusCode == 404, pass["X-PC-Shelf"] != nil { await ShelfPass.shared.drop() }
            NSLog("feed: server %d; keeping what we have", http.statusCode)
            unreachable = true
            return
        }
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let games = root["games"] as? [[String: Any]] else { return }
        // Every cover (and ending still) the feed names, fetched if we haven't got it.
        var names: [String] = []
        for g in games {
            if let c = g["cover"] as? String { names += [c, c + "-half"] }
            if let e = g["endFrame"] as? String { names.append(e) }   // a game's ending still (Game.endFrame)
        }
        await Self.fetchCovers(names, from: server)
        // Only adopt a feed whose games decode; a bad publish can't break the app.
        guard Catalog.decodes(data) else { NSLog("feed: new feed doesn't decode; keeping the old one"); return }
        try? data.write(to: Self.catalogFile, options: .atomic)
        if let tag = http.value(forHTTPHeaderField: "ETag") { UserDefaults.standard.set(tag, forKey: etagKey) }
        Catalog.reload()
        Theme.clearCache()
        revision += 1
        NSLog("feed: applied version %@", (root["version"] as? String) ?? "?")
    }

    /// Fetches whichever of these covers we haven't got.
    private static func fetchCovers(_ names: [String], from server: URL) async {
        try? FileManager.default.createDirectory(at: coverFolder, withIntermediateDirectories: true)
        let missing = Set(names).filter { image(named: $0) == nil }
        let folder = coverFolder
        await withTaskGroup(of: Void.self) { group in
            for name in missing {
                group.addTask {
                    let url = server.appendingPathComponent("v1/covers/\(name).png")
                    if let (png, r) = try? await URLSession.shared.data(from: url), (r as? HTTPURLResponse)?.statusCode == 200, UIImage(data: png) != nil {
                        try? png.write(to: folder.appendingPathComponent("\(name).png"), options: .atomic)
                    }
                }
            }
        }
    }

    /// An image by name: the bundle's own art, or a cover the feed brought.
    nonisolated static func image(named name: String) -> UIImage? {
        if let ui = UIImage(named: name) { return ui }
        return UIImage(contentsOfFile: coverFolder.appendingPathComponent("\(name).png").path)
    }
}
