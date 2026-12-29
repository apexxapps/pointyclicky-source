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

    /// Bumped when a new feed is applied, or pictures it names arrive after it, so the screens redraw.
    private(set) var revision = 0
    /// Every screen drawn again from the top (after a reset to a fresh install).
    func redraw() { revision += 1 }
    private(set) var syncing = false
    private(set) var unreachable = false

    // Fixed paths, read from anywhere (the catalogue loads off the main thread during imports).
    nonisolated static let folder = Paths.appSupport.appendingPathComponent("Feed")
    nonisolated static let coverFolder = folder.appendingPathComponent("covers")
    nonisolated static let catalogFile = folder.appendingPathComponent("catalog.json")
    nonisolated static let etagKey = "feedETag"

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
        if FileManager.default.fileExists(atPath: Self.catalogFile.path), let tag = UserDefaults.standard.string(forKey: Self.etagKey) {
            req.setValue(tag, forHTTPHeaderField: "If-None-Match")
        }
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let http = response as? HTTPURLResponse else { unreachable = true; return }
        #if DEBUG
        // Games not live yet (Documents/coming.json, Catalog): their covers too.
        let comingCovers = Catalog.all.map(\.cover).filter { $0.hasPrefix("cover-") }
        if !comingCovers.isEmpty { await Self.fetchCovers(comingCovers.flatMap { [$0, $0 + "-half"] }, from: server); revision += 1 }
        #endif
        if http.statusCode == 304 {
            // The list we have is current: a picture it names that failed before is asked for again.
            fetchMissing(Self.pictureNames(of: Catalog.all), from: server)
            return
        }
        if http.statusCode != 200 {
            // Refused (no token, or ours out of date) or the server's trouble: keep the list we
            // have; with none, the Add tab offers Try again, which asks for a token afresh.
            if http.statusCode == 404, pass["X-PC-Shelf"] != nil { await ShelfPass.shared.drop() }
            AppLog.note("feed: server %d; keeping what we have", http.statusCode)
            unreachable = true
            return
        }
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let games = root["games"] as? [[String: Any]] else { return }
        // Every box the feed names, fetched if we haven't got it, before the list shows them.
        await Self.fetchCovers(games.compactMap { $0["cover"] as? String }.flatMap { [$0, $0 + "-half"] }, from: server)
        // Only adopt a feed whose games decode; a bad publish can't break the app.
        guard Catalog.decodes(data) else { AppLog.note("feed: new feed doesn't decode; keeping the old one"); return }
        try? data.write(to: Self.catalogFile, options: .atomic)
        if let tag = http.value(forHTTPHeaderField: "ETag") { UserDefaults.standard.set(tag, forKey: Self.etagKey) }
        Catalog.reload()
        HoldAction.settleWaiting()   // games started before a feed said which hold they start at
        Theme.clearCache()
        revision += 1
        AppLog.note("feed: applied version %@", (root["version"] as? String) ?? "?")
        // The ending stills after the list (shown only to a player who has finished a game, in THE END):
        // nothing waits for them. A box missed above is asked for again with them.
        fetchMissing(Self.pictureNames(of: Catalog.all), from: server)
    }

    /// Every picture a list names: each box (whole and half) and each ending still (Game.endFrame).
    private static func pictureNames(of games: [Game]) -> [String] {
        games.flatMap { g in [g.cover, g.cover + "-half"] + (g.endFrame.map { [$0] } ?? []) }
    }

    /// Whichever of these pictures we haven't got, fetched in the background (recce 16 Dec 2026, C5):
    /// the list is never held for them, and one that fails is asked for at the next sync, 304 or not.
    /// The screens read a picture as they are drawn (`image(named:)`): any that arrive, the screens are drawn again.
    private func fetchMissing(_ names: [String], from server: URL) {
        Task { if await Self.fetchCovers(names, from: server) { revision += 1 } }
    }

    /// Fetches whichever of these covers we haven't got; true if it brought any.
    @discardableResult
    private static func fetchCovers(_ names: [String], from server: URL) async -> Bool {
        try? FileManager.default.createDirectory(at: coverFolder, withIntermediateDirectories: true)
        let missing = Set(names).filter { image(named: $0) == nil }
        let folder = coverFolder
        return await withTaskGroup(of: Bool.self) { group in
            for name in missing {
                group.addTask {
                    let url = server.appendingPathComponent("v1/covers/\(name).png")
                    guard let (png, r) = try? await URLSession.shared.data(from: url), (r as? HTTPURLResponse)?.statusCode == 200,
                          UIImage(data: png) != nil else { return false }
                    return (try? png.write(to: folder.appendingPathComponent("\(name).png"), options: .atomic)) != nil
                }
            }
            return await group.reduce(false) { $0 || $1 }
        }
    }

    /// An image by name: the bundle's own art, or a cover the feed brought.
    nonisolated static func image(named name: String) -> UIImage? {
        if let ui = UIImage(named: name) { return ui }
        return UIImage(contentsOfFile: coverFolder.appendingPathComponent("\(name).png").path)
    }
}
