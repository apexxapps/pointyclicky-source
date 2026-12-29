// Android: services/Manuals.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import CoreGraphics
import Observation

/// A game's manual, the best we can have (1.9.0; docs/DESIGN.md, "The game's manual"): our own
/// collection's first (Simon, 24-25 Dec 2026: one best manual per game, restored, served privately
/// by GET /v1/manual/<id>/<v> to a proven copy of the app), then GOG's (GOGAccount.fetchManual), then a
/// PDF the game's own files brought (Trim keeps it as Manual.pdf). Only ever for a game whose files
/// are on the device.
///
/// The game list says which games the collection has (`Game.manual`: its `v`, size and pages,
/// from content/manuals.json), so a new or better manual reaches phones without an app update. Ours
/// is fetched quietly, as every download is (the Downloader: carried on, retried, checked by its
/// md5), with the hint books' proof (ShelfPass), checked again (a PDF, the size and pages the list
/// says) and filed as Documents/Manuals/<id>.pdf, where Manual.url looks first; the `v` it came as
/// is kept, and a newer one replaces it. A `v` that fails (not there, or not what the list says) is
/// left for the day (`failed`): no fetch after fetch. The quiet sync waits for a network that costs
/// nothing (Downloader.unmetered); a game's page opened fetches on any. Withdrawn from the list, ours
/// goes. Removing the game from the device removes it (`forget`). Saves are never touched.
@MainActor @Observable
final class Manuals {
    static let shared = Manuals()

    /// Counts the manuals filed (or withdrawn) this run, ours or GOG's: the game page's row and the
    /// pause menu read the folders again on each.
    private(set) var filed = 0
    func didFile() { filed += 1 }

    @ObservationIgnored private var fetching: Set<String> = []

    nonisolated static let folder = Paths.documents.appendingPathComponent("Manuals")
    nonisolated static func file(_ gameID: String) -> URL { folder.appendingPathComponent("\(gameID).pdf") }
    /// The `v` of the collection's manual on the device, per game (beside Manual.pageKey's page).
    nonisolated static let versionKey = "manual.v."
    /// A version that failed, per game, as "<v> <day> <tries>" (`failed`).
    nonisolated static let failedKey = "manual.failed."

    /// Every installed game's manual from the collection, brought up to date: at launch and each
    /// return to the front (RootView.refreshServer), after the game list, and only on a network that
    /// costs nothing (Wi-Fi, not Low Data Mode): nobody asked for these. GOG's waits for the page.
    func sync(_ library: Library) async {
        guard Downloader.shared.unmetered else { return }
        for game in Catalog.all where library.isOnDevice(game) { _ = await collection(game) }
    }

    /// A game's page opened: ours if the collection has it, else GOG's where the player owns it there.
    func ensure(_ game: Game) async {
        if await collection(game) { return }
        if Manual.of(game) == nil { _ = await GOGAccount.shared.fetchManual(game) }
    }

    /// The game's files are gone (Library.removeFromDevice): so is our manual of it.
    nonisolated static func forget(_ gameID: String) {
        try? FileManager.default.removeItem(at: file(gameID))
        UserDefaults.standard.removeObject(forKey: versionKey + gameID)
        UserDefaults.standard.removeObject(forKey: failedKey + gameID)
        Manual.reread(file(gameID))
    }

    /// The collection's manual of this game on the device and current: whether it is, after
    /// fetching it if the list names a newer one. Nothing is said either way; a failure is asked
    /// again next time (unless `failed` says to leave that version for the day), and a good file is
    /// never thrown away for a bad download.
    private func collection(_ game: Game) async -> Bool {
        let fm = FileManager.default, to = Self.file(game.id), key = Self.versionKey + game.id
        let have = UserDefaults.standard.string(forKey: key)
        guard let listing = game.manual else {
            // Withdrawn from the collection: ours goes (a PDF put there by hand, never recorded, stays).
            if have != nil { Self.forget(game.id); filed += 1 }
            return false
        }
        if have == listing.v, fm.fileExists(atPath: to.path) { return true }
        guard fm.fileExists(atPath: Paths.game(for: game).path), !fetching.contains(game.id),
              !Self.failed(game.id, listing.v) else { return false }
        fetching.insert(game.id)
        defer { fetching.remove(game.id) }

        let id = game.id + "~collection"
        let pass = await ShelfPass.shared.headers()
        let fetch = Downloader.Fetch(id: id, url: AppLinks.server.appendingPathComponent("v1/manual/\(game.id)/\(listing.v)"),
                                     headers: pass, md5InETag: true)
        let got: URL
        do { got = try await Downloader.shared.download(fetch, progress: { _, _ in }) }
        catch {
            // A 404 with our token may be a refused token (its key changed): the next ask gets a new one.
            if case Downloader.DownloadError.status(404) = error {
                if pass["X-PC-Shelf"] != nil { await ShelfPass.shared.drop() }
                Self.fail(game.id, listing.v, certain: false)
            }
            AppLog.note("manual: %@ from the collection didn't come (%@); asked again next time", game.id, "\(error)")
            return false
        }
        defer {
            try? fm.removeItem(at: got.deletingLastPathComponent())       // Arrived/<id>
            try? fm.removeItem(at: Downloader.folder(id))                  // its meta in Partial
        }
        // Checked as the list says it: a PDF, its size, its sheets as Core Graphics counts them (which
        // tools/manuals.py holds to the reader's booklet pages: no spread left in a published manual).
        let pages = CGPDFDocument(got as CFURL)?.numberOfPages
        guard Manual.isPDF(got), Downloader.size(got) == listing.size, pages == listing.pages else {
            AppLog.note("manual: \(game.id) from the collection isn't the one listed (\(Downloader.size(got)) bytes, \(pages ?? 0) pages); left for today")
            Self.fail(game.id, listing.v, certain: true)
            return false
        }
        do {
            try fm.createDirectory(at: Self.folder, withIntermediateDirectories: true)
            if fm.fileExists(atPath: to.path) { _ = try fm.replaceItemAt(to, withItemAt: got) } else { try fm.moveItem(at: got, to: to) }
        } catch {
            AppLog.note("manual: %@ couldn't be filed (%@)", game.id, "\(error)")
            return false
        }
        UserDefaults.standard.set(listing.v, forKey: key)
        UserDefaults.standard.removeObject(forKey: Self.failedKey + game.id)
        Manual.reread(to)
        filed += 1
        AppLog.note("manual: \(game.id) from the collection, v \(listing.v), \(listing.pages) pages")
        return true
    }

    /// This version of the game's manual failed today: not what the list says (`certain`), or a 404
    /// twice (the first may have been a refused token, dropped for a fresh one). Tomorrow, or a new
    /// `v`, it's asked again.
    nonisolated static func failed(_ gameID: String, _ v: String, today: Date = .now) -> Bool {
        guard let mark = UserDefaults.standard.string(forKey: failedKey + gameID) else { return false }
        let p = mark.split(separator: " ").map(String.init)
        return p.count == 3 && p[0] == v && p[1] == day(today) && (Int(p[2]) ?? 0) >= 2
    }

    nonisolated static func fail(_ gameID: String, _ v: String, certain: Bool, today: Date = .now) {
        let d = day(today), p = (UserDefaults.standard.string(forKey: failedKey + gameID) ?? "").split(separator: " ").map(String.init)
        let before = p.count == 3 && p[0] == v && p[1] == d ? Int(p[2]) ?? 0 : 0
        UserDefaults.standard.set("\(v) \(d) \(certain ? 2 : before + 1)", forKey: failedKey + gameID)
    }

    private nonisolated static func day(_ d: Date) -> String {
        let c = Calendar.current.dateComponents([.year, .month, .day], from: d)
        return "\(c.year ?? 0)-\(c.month ?? 0)-\(c.day ?? 0)"
    }
}
