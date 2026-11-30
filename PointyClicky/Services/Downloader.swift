// Android: services/Downloader.kt and DownloadKeeper.kt (the job and its notification) (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Game downloads, straight to disk, with progress. A download task streams to
/// a file, so a 300 MB zip never sits in memory.
///
/// A download keeps going whatever the player does (9 Nov 2026). One
/// background session for the life of the app, under one fixed name, made
/// again at every launch (PointyClickyApp). What that covers:
/// - The app in the background or suspended (another tab, the home screen, a
///   call): iOS carries on, and the file is filed as soon as the app is back.
/// - iOS ending the app while it's away (to free memory): iOS finishes the
///   download and relaunches the app in the background; the session is made
///   again, the file is filed as the game (Installer.takeArrived), and if the
///   app is open meanwhile the game's progress bar picks up where iOS is.
/// - A dropped connection: iOS's background session may wait for it and go on
///   with the same transfer by itself (the bar says "Waiting for a
///   connection…" meanwhile, Installs.watch); if the transfer fails instead,
///   nothing of it is kept and the game's page offers it again. Which of the
///   two a given drop does hasn't been confirmed on a phone (docs/revamp/held.md,
///   E2). A download works or it doesn't: our code never resumes one from a
///   part or tries it again (27 Nov 2026: no partial downloads, no
///   carrying on, no orphaned parts: `clear`). The one exception is a GOG piece
///   (a few MB of a per-file fetch), which GOGContent asks for up to three
///   times, across GOG's CDNs, each try from nothing.
/// - The app ended while unpacking: the finished file waits in
///   Application Support/Arrived and is filed at the next launch.
/// What it can't cover: the player swiping the app away in the switcher.
/// iOS cancels that app's downloads; the game's page offers the download again.
final class Downloader: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    static let shared = Downloader()
    static let identifier = "app.apexx.pointyclicky.downloads"

    enum DownloadError: LocalizedError {
        case status(Int)
        var errorDescription: String? { switch self { case .status(let c): return "Download failed (HTTP \(c))." } }
    }

    /// Where finished files wait to be filed, one folder per game.
    static let arrived = Paths.appSupport.appendingPathComponent("Arrived")

    /// A Windows installer's .bin parts download under their own ids
    /// ("gk2~part1"), into their own folders; they're filed with the .exe.
    static func partID(_ gameID: String, _ n: Int) -> String { "\(gameID)~part\(n)" }
    /// A GOG per-file download's lanes ("monkey~cs1"…): one piece at a time
    /// each (GOGContent), taken by whoever asked; never filed as a game.
    static func laneID(_ gameID: String, _ n: Int) -> String { "\(gameID)~cs\(n)" }
    static func isPart(_ id: String) -> Bool { id.contains("~") }
    static func isLane(_ id: String) -> Bool { id.contains("~cs") }
    static func partFolders(for gameID: String) -> [URL] {
        let all = (try? FileManager.default.contentsOfDirectory(at: arrived, includingPropertiesForKeys: nil)) ?? []
        return all.filter { $0.lastPathComponent.hasPrefix(gameID + "~part") }.sorted { $0.lastPathComponent < $1.lastPathComponent }
    }
    /// Everything a game's download has put in Arrived, gone: its own folder and
    /// a split installer's part folders. The one place that removes them: a
    /// stop (`cancel`), every install that ends without the game in
    /// (Installer.finish), and a file once it's filed (Installer.fileDownload).
    static func clear(_ gameID: String) {
        let fm = FileManager.default
        try? fm.removeItem(at: arrived.appendingPathComponent(gameID))
        for f in partFolders(for: gameID) { try? fm.removeItem(at: f) }
    }

    /// Someone in this run is waiting for a game's file (Installer.download).
    private struct Waiter {
        let continuation: CheckedContinuation<URL, Error>
        let progress: (Int64, Int64) -> Void
    }
    private let lock = NSLock()
    private var waiters: [String: Waiter] = [:]     // by game id (each task's taskDescription)
    private weak var library: Library?

    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.background(withIdentifier: Self.identifier)
        config.isDiscretionary = false              // the player is waiting: now, not when iOS fancies
        config.sessionSendsLaunchEvents = true
        config.timeoutIntervalForRequest = 60       // a silent connection for this long: the download fails
        return URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }()

    /// At launch: the session is made again, so iOS hands over anything that
    /// finished (or is still going) from before; files that finished in an
    /// earlier run but weren't filed yet are filed now.
    @MainActor func start(library: Library) {
        self.library = library
        _ = session
        let fm = FileManager.default
        let folders = (try? fm.contentsOfDirectory(at: Self.arrived, includingPropertiesForKeys: nil)) ?? []
        // A piece of a per-file download nobody is waiting for any more, and any GOG
        // per-file install the last run left half done: gone (never carried on).
        for folder in folders where Self.isLane(folder.lastPathComponent) { try? fm.removeItem(at: folder) }
        try? fm.removeItem(at: GOGContent.fetching)
        fileArrived()
        // Downloads still under way from before the relaunch show at once, cover and all
        // (14 Nov 2026), not only when their next bytes come (a dropped connection may
        // be holding them: Installs.watch then says so).
        session.getAllTasks { tasks in
            let going = tasks.compactMap { t -> (String, Double)? in
                guard t.state == .running || t.state == .suspended, let id = t.taskDescription, !Self.isPart(id) else { return nil }
                let expected = t.countOfBytesExpectedToReceive
                return (id, expected > 0 ? Double(t.countOfBytesReceived) / Double(expected) : 0)
            }
            Task { @MainActor in
                for (id, share) in going where !self.lock.withLock({ self.waiters[id] != nil }) && Installs.shared.stage[id] == nil {
                    Installs.shared.stage[id] = .downloading(share)
                }
            }
        }
    }

    /// Files that finished in an earlier run (or while the app was away) and
    /// weren't filed yet, filed now: unpacked from the start, whatever had
    /// been unpacked before iOS ended the app having been swept
    /// (Installer.sweepStaging). Only once the game list is here to recognise
    /// them by: on a first launch it isn't yet, and they wait for the feed
    /// (RootView calls again) instead of failing and being thrown away.
    @MainActor func fileArrived() {
        guard let library, !Catalog.isEmpty, !filedArrived else { return }
        filedArrived = true
        let fm = FileManager.default
        let folders = (try? fm.contentsOfDirectory(at: Self.arrived, includingPropertiesForKeys: nil)) ?? []
        for folder in folders where !Self.isPart(folder.lastPathComponent) {
            for file in (try? fm.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] {
                Task { await Installer.takeArrived(file, gameID: folder.lastPathComponent, into: library) }
            }
        }
    }
    @MainActor private var filedArrived = false

    /// Downloads `url` for a game. Returns the file, in Arrived/<game>/; the
    /// caller removes its folder once it's filed. Progress is (written, expected);
    /// expected is -1 when unknown.
    func download(_ url: URL, gameID: String, headers: [String: String] = [:],
                  progress: @escaping (Int64, Int64) -> Void) async throws -> URL {
        var req = URLRequest(url: url)
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        return try await withCheckedThrowingContinuation { c in
            lock.withLock { waiters[gameID] = Waiter(continuation: c, progress: progress) }
            let task = session.downloadTask(with: req)
            task.taskDescription = gameID
            task.resume()
        }
    }

    /// The player stopped this game's install (Installs.stop): every transfer
    /// for it, its parts and GOG's pieces included, is cancelled, and whatever
    /// had come down is deleted. `endsNow`: the game was still downloading, so
    /// if nothing is left to cancel the stop is over now (never a bar left
    /// saying Stopping…). Otherwise it is unpacking or recognising, nothing of
    /// ours is in the session, and the unpack's own end finishes the stop.
    func cancel(_ gameID: String, endsNow: Bool) {
        session.getAllTasks { tasks in
            let mine = tasks.filter { $0.taskDescription == gameID || ($0.taskDescription ?? "").hasPrefix(gameID + "~") }
            NSLog("Downloader: stop %@: %d of %d tasks", gameID, mine.count, tasks.count)
            for t in mine { t.cancel() }
            if mine.isEmpty, endsNow { self.complete(gameID, .failure(URLError(.cancelled))) }
        }
        Self.clear(gameID)
    }

    // MARK: The session's side

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        let id = downloadTask.taskDescription ?? "unknown"
        if Installs.isStopped(id.components(separatedBy: "~").first ?? id) {
            complete(id, .failure(URLError(.cancelled)))
            return
        }
        let code = (downloadTask.response as? HTTPURLResponse)?.statusCode ?? 0
        // 206: a byte range (a GOG generation 1 file, GOGContent).
        guard code == 200 || code == 206 else { complete(id, .failure(DownloadError.status(code))); return }
        // The system deletes `location` when this returns: move it first.
        let name = downloadTask.response?.suggestedFilename ?? "download.zip"
        let folder = Self.arrived.appendingPathComponent(id)
        let keep = folder.appendingPathComponent(name)
        let fm = FileManager.default
        do {
            try? fm.removeItem(at: folder)            // an older copy for the same game
            try fm.createDirectory(at: folder, withIntermediateDirectories: true)
            try fm.moveItem(at: location, to: keep)
            complete(id, .success(keep))
        } catch { complete(id, .failure(error)) }
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        let id = downloadTask.taskDescription ?? "unknown"
        // Stopped (Installs.stop): this very task ends here, whichever way the
        // stop's sweep of the session missed it (one from before a relaunch).
        let game = id.components(separatedBy: "~").first ?? id
        if Installs.isStopped(game) {
            NSLog("Downloader: %@ stopped mid-transfer, cancelling it", id)
            downloadTask.cancel()
            return
        }
        if let waiter = lock.withLock({ waiters[id] }) {
            waiter.progress(totalBytesWritten, totalBytesExpectedToWrite)
        } else if totalBytesExpectedToWrite > 0, !Self.isPart(id) {
            // A download from before a relaunch: its bar comes back on the game's page.
            let share = Double(totalBytesWritten) / Double(totalBytesExpectedToWrite)
            Task { @MainActor in Installs.shared.stage[id] = .downloading(share) }
        }
    }

    /// The last word on every task. Any error ends it: what came down is the
    /// system's and goes with the task (never resumed).
    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        let id = task.taskDescription ?? "unknown"
        guard let error else {
            // Finished: the file was handed over above. A waiter still here got nothing.
            if lock.withLock({ waiters[id] != nil }) { complete(id, .failure(URLError(.unknown))) }
            return
        }
        complete(id, .failure(error))
    }

    /// Everything the background session had for us has arrived: tell iOS.
    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        Task { @MainActor in Downloader.eventsDelivered() }
    }

    /// A game's download is over: to whoever is waiting, or, for one from
    /// before a relaunch, straight to the installer.
    private func complete(_ id: String, _ result: Result<URL, Error>) {
        let waiter = lock.withLock { waiters.removeValue(forKey: id) }
        if let waiter { waiter.continuation.resume(with: result); return }
        // A part with nobody waiting (it finished after a relaunch; the loop that
        // would ask for the next part and the .exe went with the old process):
        // its folder stays until the game's next install ends or is stopped
        // (`clear`). Sweeping it at launch is held (docs/revamp/held.md, C2).
        if Self.isPart(id) { return }
        Task { @MainActor [weak self] in
            switch result {
            case .success(let file):
                guard let library = self?.library else { return }   // filed at the next launch
                await Installer.takeArrived(file, gameID: id, into: library)
            case .failure(let error):
                Installer.finish(id, .failed(error))
            }
        }
    }

    // MARK: iOS's completion call

    /// iOS's "your background downloads are done" call, kept until the session
    /// has delivered everything (whichever of the two comes first).
    @MainActor private static var iosDone: (() -> Void)?
    @MainActor private static var delivered = false

    /// AppDelegate: iOS relaunched the app for this session's events.
    @MainActor static func backgroundEvents(_ identifier: String, done: @escaping () -> Void) {
        guard identifier == Self.identifier else { done(); return }
        if delivered { delivered = false; done() } else { iosDone = done }
    }

    @MainActor private static func eventsDelivered() {
        if let done = iosDone { iosDone = nil; done() } else { delivered = true }
    }
}
