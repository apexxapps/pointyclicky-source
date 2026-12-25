// Android: services/Downloader.kt and DownloadKeeper.kt (the job and its notification) (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import CryptoKit
import Network
import Synchronization
import UIKit

/// Game downloads, carried on until they're done (5 Dec 2026: "whatever
/// we do, needs to be bombproof"; docs/DOWNLOADS.md has the design and its
/// proof). This reverses the rule of 27 Nov 2026 (a download works or it
/// doesn't: nothing kept, nothing tried again), which sent players back to 0%
/// at every hiccup: GK2 never got past 20% in Finland.
///
/// - Every byte that has come down and checked out is kept, in Partial/<id>,
///   until the game is in, the player stops it, or it has been left for 14 days.
/// - A download keeps trying for as long as the player hasn't stopped it:
///   no connection is "Waiting for a connection…" (Installs.watch), and it
///   goes on by itself when the connection is back.
/// - Nothing is stitched from two files: every answer is checked against the
///   first one's size and validator (ETag, else Last-Modified); a change starts again.
/// - A finished file is checked (an md5, when the source gives one) before it
///   is handed over; one that fails is fetched again, and twice is the end.
///
/// One background session for the life of the app, under one fixed name, made
/// again at every launch (PointyClickyApp): iOS carries the transfers on while
/// the app is away, and hands over what finished when it's back. A background
/// download task hands over a whole file only at its end, so a file comes in
/// pieces (32 MiB byte ranges), each kept the moment it lands: whatever
/// happens, at most one piece in flight is lost, and iOS's resume data
/// usually saves even that. The app ending is no end: Installer's jobs carry
/// every download that hadn't ended on at the next launch.
final class Downloader: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    static let shared = Downloader()
    static let identifier = "app.apexx.pointyclicky.downloads"

    enum DownloadError: LocalizedError {
        case status(Int)
        var errorDescription: String? { switch self { case .status(let c): return "Download failed (HTTP \(c))." } }
    }

    /// Where finished files wait to be filed, one folder per game.
    static let arrived = Paths.appSupport.appendingPathComponent("Arrived")
    /// Where a download's pieces gather until the file is whole (docs/DOWNLOADS.md).
    static let partial = Paths.appSupport.appendingPathComponent("Partial")

    /// A Windows installer's .bin parts download under their own ids
    /// ("gk2~part1"), into their own folders; they're filed with the .exe.
    static func partID(_ gameID: String, _ n: Int) -> String { "\(gameID)~part\(n)" }
    /// A GOG per-file download's lanes ("monkey~cs1"…): one piece at a time
    /// each (GOGContent), taken by whoever asked; never filed as a game.
    static func laneID(_ gameID: String, _ n: Int) -> String { "\(gameID)~cs\(n)" }
    static func isPart(_ id: String) -> Bool { id.contains("~") }
    static func isLane(_ id: String) -> Bool { id.contains("~cs") }
    /// The game a download, part, lane or piece belongs to.
    static func game(of key: String) -> String { String(key.prefix { $0 != "~" && $0 != "#" }) }
    static func partFolders(for gameID: String) -> [URL] {
        let all = (try? FileManager.default.contentsOfDirectory(at: arrived, includingPropertiesForKeys: nil)) ?? []
        return all.filter { $0.lastPathComponent.hasPrefix(gameID + "~part") }.sorted { $0.lastPathComponent < $1.lastPathComponent }
    }
    /// Everything a game's download has kept, gone: its file and a split
    /// installer's parts (Arrived), the pieces still gathering (Partial), a
    /// per-file fetch's folder (GOGContent.fetching). The one place that removes
    /// them: a stop (`cancel`), an install that ended with what came down of no
    /// more use (Installer.finish), and a file once it's filed (Installer.fileDownload).
    static func clear(_ gameID: String) {
        let fm = FileManager.default
        for root in [arrived, partial] {
            for f in (try? fm.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? []
            where f.lastPathComponent == gameID || f.lastPathComponent.hasPrefix(gameID + "~") {
                try? fm.removeItem(at: f)
            }
        }
        try? fm.removeItem(at: GOGContent.fetching.appendingPathComponent(gameID))
    }

    /// Kept downloads left untouched this long, with no install carrying them
    /// on, are deleted at launch: long enough for a holiday or a week offline,
    /// short enough that a game given up on doesn't sit unseen in a few GB of
    /// the phone (nothing shows a kept part once its download has ended).
    static let abandoned: TimeInterval = 14 * 86_400

    // MARK: What to fetch

    /// One file to bring down. `id` names it ("sky", "gk2~part1"); `renew`
    /// hands over a fresh link when the old one is refused (GOG's are signed);
    /// `md5` is the whole file's when the source says (GOG's checksum file),
    /// and `md5InETag` says the server's ETag is the file's md5 (ours: R2's is,
    /// for a file uploaded in one go). `room`: what else must fit once this file
    /// is here (the unpack), given its size.
    struct Fetch: Sendable {
        let id: String
        var url: URL
        var headers: [String: String] = [:]
        var renew: (@Sendable () async -> URL?)? = nil
        var md5: String? = nil
        var md5InETag = false
        var room: @Sendable (Int64) -> Int64 = { _ in 0 }
    }

    /// What a download's folder says about it.
    struct Meta: Codable, Equatable {
        var url: URL
        var total: Int64
        var validator: String?
        var name: String
        var ranged: Bool
        var done = false
        var touched = Date()
    }

    static let pieceSize: Int64 = 32 << 20
    /// Pieces in flight at once while the app is open.
    static let window = 4
    /// Five refusals in a row, each with a fresh link and no byte between: the source has said no.
    static let refusalsAllowed = 5

    static func folder(_ id: String) -> URL { partial.appendingPathComponent(id) }
    static func metaURL(_ id: String) -> URL { folder(id).appendingPathComponent("meta.json") }
    static func dataURL(_ id: String) -> URL { folder(id).appendingPathComponent("data") }
    static func pieceURL(_ id: String, _ n: Int) -> URL { folder(id).appendingPathComponent("piece-\(n)") }
    static func resumeURL(_ id: String, _ n: Int) -> URL { folder(id).appendingPathComponent("piece-\(n).resume") }
    static func loadMeta(_ id: String) -> Meta? {
        (try? Data(contentsOf: metaURL(id))).flatMap { try? JSONDecoder().decode(Meta.self, from: $0) }
    }
    static func saveMeta(_ m: Meta, _ id: String) {
        var m = m
        m.touched = Date()
        try? FileManager.default.createDirectory(at: folder(id), withIntermediateDirectories: true)
        if let d = try? JSONEncoder().encode(m) { try? d.write(to: metaURL(id), options: .atomic) }
    }
    /// The finished file a download left in Arrived, if it's there.
    static func arrivedFile(_ id: String) -> URL? {
        let dir = arrived.appendingPathComponent(id)
        return ((try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? [])
            .first { !$0.lastPathComponent.hasPrefix(".") }
    }
    static func size(_ url: URL) -> Int64 {
        ((try? FileManager.default.attributesOfItem(atPath: url.path))?[.size] as? NSNumber)?.int64Value ?? -1
    }
    /// Piece n's bytes: where it starts and how long it is.
    static func span(_ n: Int, total: Int64) -> (start: Int64, length: Int64) {
        let start = Int64(n) * pieceSize
        return (start, min(pieceSize, total - start))
    }
    static func pieceCount(_ total: Int64) -> Int { Int((total + pieceSize - 1) / pieceSize) }

    // MARK: Being online

    private let path = NWPathMonitor()
    private let onlineNow = Mutex(true)
    var online: Bool { onlineNow.withLock { $0 } }
    private let unmeteredNow = Mutex(false)
    /// The way out costs the player nothing to use freely: online, not mobile data or a personal
    /// hotspot (`isExpensive`), not Low Data Mode (`isConstrained`). What nobody asked for (Manuals.sync)
    /// waits for it; anything the player is waiting on goes on any network.
    var unmetered: Bool { unmeteredNow.withLock { $0 } }

    /// Waits while the phone has no way out, checking for a stop.
    func waitForConnection(_ game: String) async throws {
        while !online {
            try Self.checkStopped(game)
            try Task.checkCancellation()
            try? await Task.sleep(for: .seconds(1))
        }
    }

    /// The player stopped this game's install: the work ends here, quietly (a
    /// cancelled transfer says nothing; Installer.finish says "Stopped").
    static func checkStopped(_ game: String) throws {
        if Installs.isStopped(game) { throw URLError(.cancelled) }
    }

    /// Waits `seconds` (doubling them for next time, to a minute), looking for a stop
    /// every half second, and for the connection if it's gone.
    func pause(_ seconds: inout Double, _ game: String) async throws {
        let until = Date().addingTimeInterval(seconds)
        seconds = min(seconds * 2, 60)
        while Date() < until {
            try Self.checkStopped(game)
            try Task.checkCancellation()
            try? await Task.sleep(for: .milliseconds(500))
        }
        try await waitForConnection(game)
    }

    /// The phone is out of room (a write that failed for it, wherever it came from).
    static func isNoSpace(_ error: Error) -> Bool {
        if case Installer.InstallError.noSpace = error { return true }
        let ns = error as NSError
        if ns.domain == NSCocoaErrorDomain, ns.code == NSFileWriteOutOfSpaceError { return true }
        if ns.domain == NSPOSIXErrorDomain, ns.code == Int(ENOSPC) { return true }
        if ns.domain == NSURLErrorDomain, ns.code == NSURLErrorCannotWriteToFile || ns.code == NSURLErrorCannotCreateFile { return true }
        if let under = ns.userInfo[NSUnderlyingErrorKey] as? Error { return isNoSpace(under) }
        return false
    }

    /// An error as the install's end should take it: one that is the phone's room is said as such.
    static func plain(_ error: Error) -> Error {
        guard isNoSpace(error), !(error is Installer.InstallError) else { return error }
        return Installer.InstallError.noSpace(Installer.noRoom(for: pieceSize).map { $0.need - $0.free } ?? pieceSize)
    }

    /// An error the connection caused, worth trying again after a pause.
    static func passing(_ error: Error) -> Bool {
        if let e = error as? DownloadError, case .status(let c) = e { return c >= 500 || c == 429 || c == 408 || c == 0 }
        let ns = error as NSError
        guard ns.domain == NSURLErrorDomain else { return false }
        return Self.connection.contains(URLError.Code(rawValue: ns.code))
    }
    /// The URL errors that are the connection's (never a refusal, a stop or the phone's own files).
    private static let connection: Set<URLError.Code> = [
        .timedOut, .cannotFindHost, .cannotConnectToHost, .networkConnectionLost, .dnsLookupFailed,
        .notConnectedToInternet, .internationalRoamingOff, .callIsActive, .dataNotAllowed,
        .secureConnectionFailed, .cannotLoadFromNetwork, .backgroundSessionWasDisconnected,
        .cannotParseResponse, .badServerResponse, .zeroByteResource, .unknown, .resourceUnavailable,
        .downloadDecodingFailedMidStream, .downloadDecodingFailedToComplete,
    ]

    /// The game whose install is under way in this task: every question asked
    /// on its way (GOG's API, its plan, its links) is asked patiently.
    @TaskLocal static var installing: String?

    /// Runs `work` until it gets through the connection's trouble: an error that
    /// isn't the connection's is thrown at once, a stop ends it.
    func patiently<T>(_ game: String, _ work: () async throws -> T) async throws -> T {
        var wait = 1.0
        while true {
            try Self.checkStopped(game)
            try await waitForConnection(game)
            do { return try await work() }
            catch where Self.passing(error) {
                AppLog.note("Downloader: %@: the connection again (%@): trying after %.0f s", game, error.localizedDescription, wait)
                try await pause(&wait, game)
            }
        }
    }

    // MARK: The session

    private let lock = NSLock()
    /// Someone in this run waiting for a task's end (a piece, a lane), by the task's identifier.
    private var waiters: [Int: CheckedContinuation<URL, Error>] = [:]
    /// A piece's end that came before anyone waited for that task, by its identifier.
    private var finished: [Int: (key: String, result: Result<URL, Error>)] = [:]
    private var outcome: [Int: Result<URL, Error>] = [:]       // by task, from its file to its last word
    private var live: [String: Int64] = [:]            // bytes of each piece in flight
    private var kept: [String: Int64] = [:]            // bytes kept on disk, by download id
    private var sinks: [String: @Sendable (Int64, Int64) -> Void] = [:]   // each download's progress, by id
    private var totals: [String: Int64] = [:]
    private var shown: [String: Int64] = [:]           // the most each download's bar has said
    private var made: Set<Int> = []                    // tasks made while the app was in the background
    private var gates: [String: Gate] = [:]
    private let active = Mutex(true)
    private weak var library: Library?

    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.background(withIdentifier: Self.identifier)
        config.isDiscretionary = false              // the player is waiting: now, not when iOS fancies
        config.sessionSendsLaunchEvents = true
        // Apple's default, kept: a background session's task that times out is tried again by the
        // system itself, up to timeoutIntervalForResource (7 days); our own tries cover the rest.
        config.timeoutIntervalForRequest = 60
        config.httpMaximumConnectionsPerHost = 6
        return URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }()

    /// The probe's: an ordinary session, for one byte and the answer's headers.
    private let quick: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 30
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: c)
    }()

    override init() {
        super.init()
        path.pathUpdateHandler = { [weak self] p in
            self?.onlineNow.withLock { $0 = p.status == .satisfied }
            self?.unmeteredNow.withLock { $0 = p.status == .satisfied && !p.isExpensive && !p.isConstrained }
        }
        path.start(queue: DispatchQueue(label: "downloader.path", qos: .utility))
        let nc = NotificationCenter.default
        nc.addObserver(forName: UIApplication.willResignActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.leaving() }
        }
        nc.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.back() }
        }
    }

    /// The player is leaving the app: every piece still to come is handed to iOS
    /// now, while the app is still in front. A task made once the app is in the
    /// background runs "at the system's discretion" (Apple's isDiscretionary),
    /// which can be hours; one made now runs as soon as it can.
    @MainActor private func leaving() {
        active.withLock { $0 = false }
        let open = lock.withLock { Array(gates.values) }
        guard !open.isEmpty else { return }
        let grace = Grace("queue-pieces")
        Task {
            for g in open { await g.openAll() }
            try? await Task.sleep(for: .seconds(3))      // the pieces' tasks made meanwhile
            grace.end()
        }
    }

    /// Back in front: four at a time again, and any piece made while the app
    /// was away that hasn't started is made again, so it isn't left to iOS's discretion.
    @MainActor private func back() {
        active.withLock { $0 = true }
        let open = lock.withLock { Array(gates.values) }
        Task { for g in open { await g.close() } }
        session.getAllTasks { [weak self] tasks in
            guard let self else { return }
            let stale = self.lock.withLock { tasks.filter { self.made.contains($0.taskIdentifier) && $0.countOfBytesReceived == 0 && $0.state == .running } }
            for t in stale { AppLog.note("Downloader: %@ made in the background and not started: made again", t.taskDescription ?? "?"); t.cancel() }
        }
    }

    /// At launch: the session is made again, so iOS hands over anything that
    /// finished (or is still going) from before; files that finished in an
    /// earlier run but weren't filed yet are filed now; long-abandoned kept
    /// downloads are deleted.
    @MainActor func start(library: Library) {
        self.library = library
        // iOS may have launched the app in the background for the session's events: no
        // notification says so, so the app's own state does (`leaving` and `back` keep it after).
        active.withLock { $0 = UIApplication.shared.applicationState == .active }
        _ = session
        if watching == nil { watching = Task { await self.watchdog() } }
        let fm = FileManager.default
        // A GOG per-file piece nobody is waiting for any more: gone (its file is
        // whole or not on its own; the fetch's own folder is what's kept).
        for folder in (try? fm.contentsOfDirectory(at: Self.arrived, includingPropertiesForKeys: nil)) ?? []
        where Self.isLane(folder.lastPathComponent) { try? fm.removeItem(at: folder) }
        sweepAbandoned()
        sweepTemporary()
        fileArrived()
    }

    /// iOS's own copies of a download's bytes (`tmp/CFNetworkDownload_*.tmp`), which it keeps
    /// for a broken task's resume data and never removes when the resume data goes (a stop, a
    /// changed link, a finished install): gone once nothing can carry on from them. Taken stock
    /// of before any task of this run is made (`fileArrived` makes them): a file named inside a
    /// kept `piece-N.resume` is kept (the name is plain bytes in iOS's blob); the rest go when
    /// the session has no task at all, or only once untouched for `abandoned` when it has.
    @MainActor private func sweepTemporary() {
        let fm = FileManager.default, tmp = fm.temporaryDirectory
        let names = ((try? fm.contentsOfDirectory(atPath: tmp.path)) ?? []).filter { $0.hasPrefix("CFNetworkDownload_") && $0.hasSuffix(".tmp") }
        guard !names.isEmpty else { return }
        var resumes: [Data] = []
        if let e = fm.enumerator(at: Self.partial, includingPropertiesForKeys: nil) {
            for case let f as URL in e where f.pathExtension == "resume" { if let d = try? Data(contentsOf: f) { resumes.append(d) } }
        }
        let loose = names.filter { name in !resumes.contains { $0.range(of: Data(name.utf8)) != nil } }
        guard !loose.isEmpty else { return }
        session.getAllTasks { tasks in
            let old = Date().addingTimeInterval(-Self.abandoned)
            for name in loose {
                let url = tmp.appendingPathComponent(name)
                guard tasks.isEmpty || Self.lastTouched(url) < old else { continue }
                if (try? FileManager.default.removeItem(at: url)) != nil { AppLog.note("Downloader: %@ (no download needs it): deleted", name) }
            }
        }
    }

    /// Kept downloads untouched for `abandoned` with no job carrying them on: deleted.
    @MainActor private func sweepAbandoned() {
        let fm = FileManager.default
        let jobs = Set(Installer.jobs.keys)
        let old = Date().addingTimeInterval(-Self.abandoned)
        for root in [Self.partial, Self.arrived, GOGContent.fetching] {
            for f in (try? fm.contentsOfDirectory(at: root, includingPropertiesForKeys: [.contentModificationDateKey])) ?? [] {
                let game = Self.game(of: f.lastPathComponent)
                guard !jobs.contains(game) else { continue }
                if Self.lastTouched(f) < old { AppLog.note("Downloader: %@ left for 14 days: deleted", f.lastPathComponent); try? fm.removeItem(at: f) }
            }
        }
    }

    /// The newest modification of a folder or anything in it.
    static func lastTouched(_ url: URL) -> Date {
        let keys: [URLResourceKey] = [.contentModificationDateKey]
        var newest = (try? url.resourceValues(forKeys: Set(keys)))?.contentModificationDate ?? .distantPast
        if let e = FileManager.default.enumerator(at: url, includingPropertiesForKeys: keys) {
            for case let f as URL in e {
                if let d = (try? f.resourceValues(forKeys: Set(keys)))?.contentModificationDate, d > newest { newest = d }
            }
        }
        return newest
    }

    /// Files that finished in an earlier run (or while the app was away) and
    /// weren't filed yet, filed now: unpacked from the start, whatever had
    /// been unpacked before iOS ended the app having been swept
    /// (Installer.sweepStaging). A game whose install is a job is left to it
    /// (Installer.carryOn, which finds the file kept). Only once the game list
    /// is here to recognise them by: on a first launch it isn't yet, and they
    /// wait for the feed (RootView calls again) instead of failing and being thrown away.
    @MainActor func fileArrived() {
        guard let library, !Catalog.isEmpty, !filedArrived else { return }
        filedArrived = true
        let fm = FileManager.default
        let jobs = Installer.jobs
        let folders = (try? fm.contentsOfDirectory(at: Self.arrived, includingPropertiesForKeys: nil)) ?? []
        // Only a file from before this version (no meta in Partial): a kept file of this version waits
        // for its job or the player's tap (a download that ended for want of room to unpack, an
        // upgrade whose saves Upgrades sees to), never installing itself at a launch.
        for folder in folders where !Self.isPart(folder.lastPathComponent) && jobs[folder.lastPathComponent] == nil
            && Self.loadMeta(folder.lastPathComponent) == nil {
            for file in (try? fm.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where !file.lastPathComponent.hasPrefix(".") {
                Task { await Installer.takeArrived(file, gameID: folder.lastPathComponent, into: library) }
            }
        }
        Installer.carryOn(into: library)
    }
    @MainActor private var filedArrived = false
    @MainActor private var watching: Task<Void, Never>?

    // MARK: One file, carried on until it's here

    /// Brings `fetch` down, carrying on from whatever was kept, and returns
    /// the whole, checked file in Arrived/<id>/; the caller files it, and
    /// `clear` removes it. Progress is (bytes here, the whole); the whole is -1
    /// until the server has said. Throws only for a stop (URLError.cancelled),
    /// an honest end the player is told of (no room, refused, damaged), or a
    /// file that isn't there.
    func download(_ fetch: Fetch, progress: @escaping @Sendable (Int64, Int64) -> Void) async throws -> URL {
        let id = fetch.id, game = Self.game(of: id)
        // Whole already (a part from an earlier try, or the app ended before it was filed).
        if Self.loadMeta(id)?.done == true, let file = Self.arrivedFile(id) { return file }
        lock.withLock { sinks[id] = progress }
        defer { lock.withLock { sinks[id] = nil; kept[id] = nil; totals[id] = nil; gates[id] = nil; shown[id] = nil } }
        var url = fetch.url
        var refusals = 0, damaged = 0, wait = 1.0
        while true {
            try Self.checkStopped(game)
            try await waitForConnection(game)
            let before = keptBytes(id)
            let round: Round
            do { round = try await self.round(fetch, url: url) }
            catch where Self.passing(error) { round = .busy }
            switch round {
            case .done(let file): return file
            case .refused:
                refusals += 1
                // Our own server has no other link to give: its refusal is its answer.
                guard let renew = fetch.renew else { throw DownloadError.status(403) }
                guard refusals <= Self.refusalsAllowed else { throw Installer.InstallError.notHandedOver(Self.title(game)) }
                AppLog.note("Downloader: %@ refused (%d): a fresh link", id, refusals)
                if let fresh = try await patiently(game, { await renew() }) { url = fresh } else { try await pause(&wait, game) }
                continue
            case .changed:
                AppLog.note("Downloader: %@ changed at the source: starting again", id)
                wipe(id)
            case .damaged:
                damaged += 1
                AppLog.note("Downloader: %@ didn't check out (%d)", id, damaged)
                wipe(id)
                if damaged >= 2 { throw Installer.InstallError.damagedDownload(Self.title(game)) }
            case .busy:
                break
            }
            // Bytes came: the next pause is short again; nothing came: longer each time.
            if keptBytes(id) > before { wait = 1; refusals = 0 } else { try await pause(&wait, game) }
        }
    }

    static func title(_ game: String) -> String { Catalog.game(game)?.shortTitle ?? "The game" }

    private enum Round { case done(URL), refused, changed, damaged, busy }

    /// What a piece's answer was, when it wasn't the piece.
    enum PieceError: Error { case refused, changed, missing }

    /// One go at the file: the probe, then every piece not yet kept.
    private func round(_ f: Fetch, url: URL) async throws -> Round {
        let id = f.id, game = Self.game(of: id)
        let head: Probe
        do { head = try await probe(url, headers: f.headers) } catch let e as PieceError {
            switch e { case .refused: return .refused; case .missing: throw DownloadError.status(404); case .changed: return .busy }
        }
        // The same file as what's kept, or none of it is kept.
        var meta = Self.loadMeta(id)
        // Where the source gives the whole file's md5 (GOG), that and the size are its identity: a
        // fresh link may come from another CDN with its own validator, and the md5 decides at the end.
        let strict = f.md5 == nil
        if let m = meta, m.total != head.total || m.ranged != head.ranged || (strict && m.validator != nil && head.validator != nil && m.validator != head.validator)
            || (m.done && Self.arrivedFile(id) == nil) {
            AppLog.note("Downloader: %@ isn't what was kept (%lld/%@ now %lld/%@): starting again", id, m.total, m.validator ?? "-", head.total, head.validator ?? "-")
            wipe(id)
            meta = nil
        }
        var m = meta ?? Meta(url: url, total: head.total, validator: head.validator, name: head.name, ranged: head.ranged)
        if m.url != url {
            // Resume data is for the link it came from, which has been replaced.
            for n in 0..<Self.pieceCount(m.total) { try? FileManager.default.removeItem(at: Self.resumeURL(id, n)) }
            m.url = url
        }
        if m.validator == nil || !strict { m.validator = head.validator }     // with an md5 known, the pieces from here on are checked against this link's
        Self.saveMeta(m, id)
        if m.done, let file = Self.arrivedFile(id) { return .done(file) }
        lock.withLock { totals[id] = m.total }

        // Room for what's still to come, and for what follows (the unpack).
        tidy(id, m)
        let have = keptBytes(id)
        if let short = Installer.noRoom(for: (m.total - have) + f.room(m.total)) {
            throw Installer.InstallError.noSpace(short.need - short.free)
        }
        report(id)

        let expected = Self.expectedMD5(f, validator: m.validator)
        let attached = await existingTasks(id)
        if !m.ranged {
            // The server won't send part of a file: it comes whole, as one task (from the start, each time).
            try await piece(-1, f, url: url, meta: m, attach: attached["\(id)#all"])
            if m.total <= 0 { m.total = Self.size(Self.dataURL(id)); Self.saveMeta(m, id) }     // a size the server never said
            return finish(id, m, md5: expected)
        }
        let whole = Self.size(Self.dataURL(id)) == m.total
        let missing = whole ? [] : (0..<Self.pieceCount(m.total)).filter { n in
            n >= joinedPieces(id) && Self.size(Self.pieceURL(id, n)) != Self.span(n, total: m.total).length
        }
        let gate = Gate(Self.window, open: !active.withLock { $0 })
        lock.withLock { gates[id] = gate }
        do {
            try await withThrowingTaskGroup(of: Void.self) { group in
                for n in missing {
                    group.addTask {
                        await gate.enter()
                        defer { Task { await gate.leave() } }
                        try Task.checkCancellation()
                        try await self.piece(n, f, url: url, meta: m, attach: attached["\(id)#\(n)"])
                        try self.join(id, m)
                    }
                }
                // The first piece that says the file has changed, or was refused, ends the round for all.
                do { try await group.waitForAll() } catch {
                    group.cancelAll(); cancelTasks(id)
                    await gate.openAll()            // pieces waiting their turn see the end at once
                    throw error
                }
            }
        } catch let e as PieceError {
            // A piece that wasn't its piece: the next round's probe says whether the file changed
            // (then what's kept goes); one odd answer never throws away what's kept.
            switch e { case .refused: return .refused; case .changed: return .busy; case .missing: throw DownloadError.status(404) }
        }
        try Self.checkStopped(game)
        try join(id, m)
        guard Self.size(Self.dataURL(id)) == m.total else { return .busy }
        return finish(id, m, md5: expected)
    }

    /// The md5 the whole file must have, when anyone says.
    static func expectedMD5(_ f: Fetch, validator: String?) -> String? {
        if let m = f.md5 { return m.lowercased() }
        guard f.md5InETag, let v = validator else { return nil }
        let bare = v.trimmingCharacters(in: CharacterSet(charactersIn: "\"")).lowercased()
        return bare.count == 32 && bare.allSatisfy(\.isHexDigit) ? bare : nil
    }

    /// The file is whole: checked, then moved to Arrived.
    private func finish(_ id: String, _ m: Meta, md5: String?) -> Round {
        let data = Self.dataURL(id)
        guard Self.size(data) == m.total else { return .busy }
        if let want = md5 {
            guard let got = Self.md5(of: data) else { return .busy }
            if got != want { return .damaged }
        }
        let fm = FileManager.default
        let dir = Self.arrived.appendingPathComponent(id)
        try? fm.removeItem(at: dir)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        let file = dir.appendingPathComponent(m.name)
        do { try fm.moveItem(at: data, to: file) } catch { return .busy }
        var done = m
        done.done = true
        Self.saveMeta(done, id)
        // Only the meta stays in Partial (it says the file is whole), until the file is filed.
        for f in (try? fm.contentsOfDirectory(at: Self.folder(id), includingPropertiesForKeys: nil)) ?? [] where f.lastPathComponent != "meta.json" {
            try? fm.removeItem(at: f)
        }
        return .done(file)
    }

    /// A file's md5, read in 8 MiB blocks.
    static func md5(of url: URL) -> String? {
        guard let h = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? h.close() }
        var hasher = Insecure.MD5()
        while true {
            let ok: Bool = autoreleasepool {
                guard let d = try? h.read(upToCount: 8 << 20), !d.isEmpty else { return false }
                hasher.update(data: d)
                return true
            }
            if !ok { break }
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }

    /// Everything kept for this download, gone (it changed at the source, or didn't check out).
    private func wipe(_ id: String) {
        try? FileManager.default.removeItem(at: Self.folder(id))
        try? FileManager.default.removeItem(at: Self.arrived.appendingPathComponent(id))
        lock.withLock { kept[id] = 0; shown[id] = 0 }
    }

    // MARK: Pieces kept on disk

    private func joinedPieces(_ id: String) -> Int { Int(max(0, Self.size(Self.dataURL(id))) / Self.pieceSize) }

    /// The folder as the next round expects it: `data` holds whole pieces only
    /// (cut back if the app ended mid-append), a piece already in it is gone,
    /// a piece of the wrong size is gone. Then what's kept is counted.
    private func tidy(_ id: String, _ m: Meta) {
        let fm = FileManager.default
        let data = Self.dataURL(id)
        if !m.ranged { try? fm.removeItem(at: data) }       // a whole-file fetch keeps nothing between tries: it starts again from 0 (docs/DOWNLOADS.md)
        let size = max(0, Self.size(data))
        if m.ranged, size % Self.pieceSize != 0, size != m.total, let h = try? FileHandle(forWritingTo: data) {
            try? h.truncate(atOffset: UInt64(size / Self.pieceSize * Self.pieceSize))
            try? h.close()
        }
        if m.ranged {
            let joined = joinedPieces(id)
            for n in 0..<Self.pieceCount(m.total) {
                let p = Self.pieceURL(id, n)
                let s = Self.size(p)
                if s >= 0, n < joined || s != Self.span(n, total: m.total).length { try? fm.removeItem(at: p) }
            }
        }
        try? join(id, m)
        recount(id, m)
    }

    private func recount(_ id: String, _ m: Meta) {
        var have = max(0, Self.size(Self.dataURL(id)))
        if m.ranged {
            for n in joinedPieces(id)..<Self.pieceCount(m.total) { have += max(0, Self.size(Self.pieceURL(id, n))) }
        }
        lock.withLock { kept[id] = have }
    }

    private func keptBytes(_ id: String) -> Int64 { lock.withLock { kept[id] ?? 0 } }

    private let joining = NSLock()

    /// Every piece that has come and follows on from `data`, appended to it in
    /// order and then deleted: the disk holds the file once, plus the pieces in flight.
    private func join(_ id: String, _ m: Meta) throws {
        guard m.ranged else { return }
        joining.lock(); defer { joining.unlock() }
        let fm = FileManager.default
        let data = Self.dataURL(id)
        if !fm.fileExists(atPath: data.path) { fm.createFile(atPath: data.path, contents: nil) }
        var n = joinedPieces(id)
        while n < Self.pieceCount(m.total) {
            let p = Self.pieceURL(id, n)
            guard Self.size(p) == Self.span(n, total: m.total).length,
                  let out = try? FileHandle(forWritingTo: data), let input = try? FileHandle(forReadingFrom: p) else { break }
            var ok = true
            do {
                try out.seek(toOffset: UInt64(Self.span(n, total: m.total).start))
                while true {
                    let more: Bool = try autoreleasepool {
                        guard let d = try input.read(upToCount: 4 << 20), !d.isEmpty else { return false }
                        try out.write(contentsOf: d)
                        return true
                    }
                    if !more { break }
                }
                try out.synchronize()
            } catch {
                ok = false
                if Self.isNoSpace(error) { try? out.close(); try? input.close(); throw Self.plain(error) }
            }
            try? out.close(); try? input.close()
            guard ok else { break }
            try? fm.removeItem(at: p)
            n += 1
        }
    }

    // MARK: One piece

    /// The session's tasks for this download, still going (from before a relaunch, or a round ago).
    private func existingTasks(_ id: String) async -> [String: URLSessionTask] {
        let tasks = await session.allTasks
        // Ends that came before anyone was waiting are on disk (the delegate kept them): forgotten,
        // but for a task still listed as going (its end is on its way to its next waiter).
        let going = Set(tasks.filter { $0.state == .running || $0.state == .suspended }.map(\.taskIdentifier))
        lock.withLock { for (t, f) in finished where f.key.hasPrefix(id + "#") && !going.contains(t) { finished[t] = nil } }
        var out: [String: URLSessionTask] = [:]
        let inFront = active.withLock { $0 }
        for t in tasks where (t.state == .running || t.state == .suspended) {
            guard let key = t.taskDescription, key.hasPrefix(id + "#") else { continue }
            // In front, a task from before is taken over: cancelled with iOS's resume data and made
            // again, so it runs now (one left from an earlier run may sit in the system's own retry
            // wait, or at its discretion). In the background it's left to go on (a task made now would wait).
            if inFront, let d = t as? URLSessionDownloadTask, let n = Int(key.split(separator: "#").last ?? "") {
                takeBack(d, id, n)
                continue
            }
            out[key] = t
        }
        return out
    }

    /// A transfer with no new byte for this long, while the app is open, is taken back from iOS;
    /// one that hasn't had its first byte yet, after `unstarted` (a slow server's first answer).
    static let stalled: TimeInterval = 12
    static let unstarted: TimeInterval = 45

    /// While the app is open, every transfer of ours (a file's pieces, GOG's lanes): one that has
    /// had no new byte for `stalled` is cancelled (with iOS's resume data, for a piece) and made
    /// again at once. A background session tries a broken transfer again by itself, but after
    /// waits of its own that grow (a minute and more, seen on the simulator against tools/dltest's
    /// stalls, 5 Dec 2026), and nothing of that reaches the app. With no connection at all, the
    /// new task simply waits for one, as the old did. Runs for the life of the app (`start`).
    private func watchdog() async {
        var seen: [Int: (bytes: Int64, at: Date)] = [:]
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(5))
            guard active.withLock({ $0 }), online else { seen = [:]; continue }
            let now = Date()
            let tasks = await session.allTasks
            let live = Set(tasks.map(\.taskIdentifier))
            seen = seen.filter { live.contains($0.key) }
            for t in tasks where t.state == .running {
                guard let key = t.taskDescription, key.contains("#") || Self.isLane(key) else { continue }
                let bytes = t.countOfBytesReceived
                guard let s = seen[t.taskIdentifier], s.bytes == bytes else { seen[t.taskIdentifier] = (bytes, now); continue }
                let quiet = now.timeIntervalSince(s.at)
                guard quiet >= (bytes > 0 ? Self.stalled : Self.unstarted) else { continue }
                AppLog.note("Downloader: %@ has had nothing for %.0f s: taken back from iOS and made again", key, quiet)
                seen[t.taskIdentifier] = nil
                let parts = key.split(separator: "#")
                if parts.count == 2, let n = Int(parts[1]), let d = t as? URLSessionDownloadTask {
                    takeBack(d, String(parts[0]), n)
                } else {
                    t.cancel()
                }
            }
        }
    }

    /// A piece's task cancelled with iOS's resume data, kept for the piece's next task. Never
    /// awaited: the async form was seen to wait for good on a task already ending (the
    /// simulator, 5 Dec 2026), which froze the watchdog. The piece's own loop makes the next task
    /// a second later, and its end (didComplete) also keeps the resume data where iOS gives it there.
    private func takeBack(_ d: URLSessionDownloadTask, _ id: String, _ n: Int) {
        d.cancel(byProducingResumeData: { data in
            guard let data, FileManager.default.fileExists(atPath: Self.folder(id).path) else { return }
            try? data.write(to: Self.resumeURL(id, n), options: .atomic)
        })
    }

    private func cancelTasks(_ id: String) {
        session.getAllTasks { tasks in
            for t in tasks where (t.taskDescription ?? "").hasPrefix(id + "#") { t.cancel() }
        }
    }

    /// Waits for one task's end: the waiter is that very task's (by its identifier), so a late
    /// end of another task under the same name never answers it. `make` is called once, under
    /// no lock, and returns the task (made and not yet resumed, or one already going).
    private func await(_ key: String, _ make: () -> (URLSessionTask, fresh: Bool)) async throws -> URL {
        let (task, fresh) = make()
        task.taskDescription = key
        if fresh, !active.withLock({ $0 }) { lock.withLock { _ = made.insert(task.taskIdentifier) } }
        return try await withCheckedThrowingContinuation { (c: CheckedContinuation<URL, Error>) in
            let early: Result<URL, Error>? = lock.withLock {
                if let r = finished.removeValue(forKey: task.taskIdentifier) { return r.result }
                waiters[task.taskIdentifier] = c
                return nil
            }
            if let early { c.resume(with: early); return }
            if fresh { task.resume() }
        }
    }

    /// Piece `n` (-1: the whole file, for a server that won't send part of
    /// one), asked for until it's kept: a broken one carries on from iOS's
    /// resume data where there is some, and anything the connection did is
    /// tried again after a pause. A refusal, a changed file or a missing one
    /// is the round's to deal with.
    private func piece(_ n: Int, _ f: Fetch, url: URL, meta m: Meta, attach: URLSessionTask? = nil) async throws {
        let id = f.id, game = Self.game(of: id)
        let key = "\(id)#\(n < 0 ? "all" : String(n))"
        var wait = 1.0
        var attach = attach
        while true {
            try Self.checkStopped(game)
            try Task.checkCancellation()        // the round has ended (another piece's answer)
            if n >= 0, Self.size(Self.pieceURL(id, n)) == Self.span(n, total: m.total).length { return }
            if n >= 0, n < joinedPieces(id) { return }
            do {
                _ = try await self.await(key) {
                    // A task still going from before (a relaunch, a round ago): its end comes to this waiter.
                    if let t = attach { attach = nil; return (t, false) }
                    if n >= 0, let resume = try? Data(contentsOf: Self.resumeURL(id, n)) {
                        try? FileManager.default.removeItem(at: Self.resumeURL(id, n))
                        return (session.downloadTask(withResumeData: resume), true)
                    }
                    var req = URLRequest(url: url)
                    for (k, v) in f.headers { req.setValue(v, forHTTPHeaderField: k) }
                    if n >= 0 {
                        let s = Self.span(n, total: m.total)
                        req.setValue("bytes=\(s.start)-\(s.start + s.length - 1)", forHTTPHeaderField: "Range")
                    }
                    return (session.downloadTask(with: req), true)
                }
                return
            } catch let e as PieceError {
                throw e
            } catch {
                try Self.checkStopped(game)
                try Task.checkCancellation()
                if Self.isNoSpace(error) { throw Self.plain(error) }
                // Cancelled without a stop (the watchdog, `back`, iOS itself): made again after a breath.
                if (error as? URLError)?.code == .cancelled { try await Task.sleep(for: .seconds(1)); continue }
                if let s = error as? DownloadError, case .status(let c) = s, !Self.passing(s) { throw DownloadError.status(c) }
                AppLog.note("Downloader: %@ broke off (%@): again", key, error.localizedDescription)
                // It got somewhere (iOS kept what came, to carry on from): straight back to it.
                // Nothing came: a pause, longer each time.
                if n >= 0, FileManager.default.fileExists(atPath: Self.resumeURL(id, n).path) { wait = 1 }
                try await pause(&wait, game)
            }
        }
    }

    /// One answer's first byte and headers: what the file is, and whether the
    /// server sends parts of it. Never more than its headers are read.
    struct Probe { let total: Int64; let validator: String?; let name: String; let ranged: Bool }

    private func probe(_ url: URL, headers: [String: String]) async throws -> Probe {
        var req = URLRequest(url: url)
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        req.setValue("bytes=0-0", forHTTPHeaderField: "Range")
        let (bytes, response) = try await quick.bytes(for: req)
        bytes.task.cancel()
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        let code = http.statusCode
        if [401, 403, 410].contains(code) { throw PieceError.refused }
        if code == 404 { throw PieceError.missing }
        guard code == 200 || code == 206 else { throw DownloadError.status(code) }
        let validator = http.value(forHTTPHeaderField: "ETag") ?? http.value(forHTTPHeaderField: "Last-Modified")
        let name = Self.name(http, url: url)
        if code == 206, let total = Self.contentRange(http)?.total, total > 0 {
            return Probe(total: total, validator: validator, name: name, ranged: true)
        }
        let total = http.expectedContentLength
        return Probe(total: total > 0 ? total : -1, validator: validator, name: name, ranged: false)
    }

    /// The file's name: the server's (Content-Disposition), else the address's last part.
    static func name(_ r: HTTPURLResponse, url: URL) -> String {
        let n = r.suggestedFilename ?? url.lastPathComponent
        let clean = (n as NSString).lastPathComponent.trimmingCharacters(in: .whitespaces)
        return clean.isEmpty ? "download.zip" : clean
    }

    /// "bytes 0-0/1138170508": the first, last and total.
    static func contentRange(_ r: HTTPURLResponse) -> (first: Int64, last: Int64, total: Int64)? {
        guard let v = r.value(forHTTPHeaderField: "Content-Range") else { return nil }
        let parts = v.replacingOccurrences(of: "bytes ", with: "").split(separator: "/")
        guard parts.count == 2, let total = Int64(parts[1]) else { return nil }
        let span = parts[0].split(separator: "-")
        guard span.count == 2, let a = Int64(span[0]), let b = Int64(span[1]) else { return nil }
        return (a, b, total)
    }

    // MARK: Progress

    private func report(_ id: String) {
        let (sink, have, total): ((@Sendable (Int64, Int64) -> Void)?, Int64, Int64) = lock.withLock {
            let flying = live.filter { $0.key.hasPrefix(id + "#") }.values.reduce(0, +)
            // Never back while the bytes are still kept (a broken piece's bytes sit in iOS's resume
            // data, not in `live`); only `wipe` (the file changed, or didn't check out) starts it again.
            let have = max(shown[id] ?? 0, (kept[id] ?? 0) + flying)
            shown[id] = have
            return (sinks[id], have, totals[id] ?? -1)
        }
        sink?(min(have, total > 0 ? total : have), total)
    }

    // MARK: The player's stop

    /// The player stopped this game's install (Installs.stop): every transfer
    /// for it, its parts and GOG's pieces included, is cancelled, and whatever
    /// had come down is deleted. `endsNow`: the game was still downloading, so
    /// if nothing is left to cancel the stop is over now (never a bar left
    /// saying Stopping…). Otherwise it is unpacking or recognising, nothing of
    /// ours is in the session, and the unpack's own end finishes the stop.
    func cancel(_ gameID: String, endsNow: Bool) {
        session.getAllTasks { tasks in
            let mine = tasks.filter { Self.game(of: $0.taskDescription ?? "") == gameID }
            AppLog.note("Downloader: stop %@: %d of %d tasks", gameID, mine.count, tasks.count)
            for t in mine { t.cancel() }
            if mine.isEmpty, endsNow { self.complete(gameID, nil, .failure(URLError(.cancelled))) }
        }
        Self.clear(gameID)
    }

    // MARK: A GOG per-file piece (GOGContent)

    /// One small thing through the background session, once: GOGContent's
    /// chunks and ranges, which it checks and asks for again itself. Returns
    /// the file, in Arrived/<lane>/; the caller removes its folder.
    func piece(_ url: URL, lane: String, headers: [String: String] = [:]) async throws -> URL {
        var req = URLRequest(url: url)
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        return try await self.await(lane) { (session.downloadTask(with: req), true) }
    }

    // MARK: The session's side

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        let key = downloadTask.taskDescription ?? "unknown"
        let game = Self.game(of: key)
        if Installs.isStopped(game) { setOutcome(downloadTask, .failure(URLError(.cancelled))); return }
        let http = downloadTask.response as? HTTPURLResponse
        let code = http?.statusCode ?? 0
        if key.contains("#") {
            let r = keep(key, location, http)
            // A piece that wasn't its piece: what iOS kept of it isn't to be carried on from.
            if case .failure(PieceError.changed) = r, let n = Int(key.split(separator: "#").last ?? "") {
                try? FileManager.default.removeItem(at: Self.resumeURL(String(key.split(separator: "#")[0]), n))
            }
            setOutcome(downloadTask, r)
            return
        }
        // 206: a byte range (a GOG generation 1 file, GOGContent).
        guard code == 200 || code == 206 else { setOutcome(downloadTask, .failure(DownloadError.status(code))); return }
        // The system deletes `location` when this returns: move it first.
        let name = downloadTask.response?.suggestedFilename ?? "download.zip"
        let folder = Self.arrived.appendingPathComponent(key)
        let file = folder.appendingPathComponent(name)
        let fm = FileManager.default
        do {
            try? fm.removeItem(at: folder)            // an older copy for the same game
            try fm.createDirectory(at: folder, withIntermediateDirectories: true)
            try fm.moveItem(at: location, to: file)
            setOutcome(downloadTask, .success(file))
        } catch { setOutcome(downloadTask, .failure(error)) }
    }

    /// A piece has landed: kept if it is exactly the piece asked for, of the
    /// file that's kept; otherwise what the answer means. Done here, whoever is
    /// waiting, so a piece that lands after a relaunch is kept too.
    private func keep(_ key: String, _ location: URL, _ http: HTTPURLResponse?) -> Result<URL, Error> {
        let parts = key.split(separator: "#")
        let id = String(parts[0]), which = String(parts.last ?? "")
        guard let m = Self.loadMeta(id) else { return .failure(PieceError.changed) }     // stopped, or started again
        let code = http?.statusCode ?? 0
        if [401, 403, 410].contains(code) { return .failure(PieceError.refused) }
        if code == 404 { return .failure(PieceError.missing) }
        if code == 416 { return .failure(PieceError.changed) }
        let fm = FileManager.default
        let target: URL
        if which == "all" {
            guard code == 200 else { return .failure(code == 206 ? PieceError.changed : DownloadError.status(code)) }
            guard m.total <= 0 || Self.size(location) == m.total else { return .failure(URLError(.networkConnectionLost)) }
            target = Self.dataURL(id)
        } else {
            guard let n = Int(which) else { return .failure(PieceError.changed) }
            // A whole file where a part was asked: the server stopped sending parts, or the file changed.
            guard code == 206 else { return .failure(code == 200 ? PieceError.changed : DownloadError.status(code)) }
            let s = Self.span(n, total: m.total)
            guard let range = http.flatMap(Self.contentRange), range.total == m.total, range.last == s.start + s.length - 1
            else { return .failure(PieceError.changed) }
            // The same file: its ETag, or where the server gave none, its Last-Modified.
            if let v = m.validator {
                let isTag = v.hasPrefix("\"") || v.hasPrefix("W/")
                if let now = http?.value(forHTTPHeaderField: isTag ? "ETag" : "Last-Modified"), now != v { return .failure(PieceError.changed) }
            }
            guard Self.size(location) == s.length else { return .failure(URLError(.networkConnectionLost)) }
            target = Self.pieceURL(id, n)
        }
        do {
            try? fm.removeItem(at: target)
            try fm.moveItem(at: location, to: target)
        } catch {
            if Self.isNoSpace(error) { return .failure(Installer.InstallError.noSpace(Self.size(location))) }
            return .failure(error)
        }
        let length = Self.size(target)
        lock.withLock { kept[id] = (kept[id] ?? 0) + length; live[key] = nil }
        return .success(target)
    }

    private func setOutcome(_ task: URLSessionTask, _ r: Result<URL, Error>) {
        lock.withLock { outcome[task.taskIdentifier] = r }
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        let key = downloadTask.taskDescription ?? "unknown"
        // Stopped (Installs.stop): this very task ends here, whichever way the
        // stop's sweep of the session missed it (one from before a relaunch).
        if Installs.isStopped(Self.game(of: key)) {
            AppLog.note("Downloader: %@ stopped mid-transfer, cancelling it", key)
            downloadTask.cancel()
            return
        }
        if key.contains("#") {
            let id = String(key.split(separator: "#")[0])
            lock.withLock { live[key] = totalBytesWritten }
            // More than a piece coming for a piece (a server that ignored the range): ended now, not
            // after a whole file's worth; the round's next probe says what the server does.
            // The total from memory while a round runs; from meta.json only for a piece landing after a relaunch.
            if let n = Int(key.split(separator: "#").last ?? ""),
               let total = lock.withLock({ totals[id] }) ?? Self.loadMeta(id)?.total,
               totalBytesWritten > Self.span(n, total: total).length || totalBytesExpectedToWrite > Self.span(n, total: total).length {
                AppLog.note("Downloader: %@ is more than its piece: ended", key)
                downloadTask.cancel()
            }
            report(id)
            return
        }
        if lock.withLock({ waiters[downloadTask.taskIdentifier] != nil }) { return }
        if totalBytesExpectedToWrite > 0, !Self.isPart(key) {
            // A download from before this version, after a relaunch: its bar comes back on the game's page.
            let share = Double(totalBytesWritten) / Double(totalBytesExpectedToWrite)
            Task { @MainActor in Installs.shared.stage[key] = .downloading(share) }
        }
    }

    /// The last word on every task: its outcome to whoever waits. A piece that
    /// broke off keeps iOS's resume data, to carry on from.
    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        let key = task.taskDescription ?? "unknown"
        let kept = lock.withLock { () -> Result<URL, Error>? in
            live[key] = nil
            made.remove(task.taskIdentifier)
            return outcome.removeValue(forKey: task.taskIdentifier)
        }
        let result: Result<URL, Error>
        if let error {
            if key.contains("#"), let n = Int(key.split(separator: "#").last ?? ""),
               let data = (error as NSError).userInfo[NSURLSessionDownloadTaskResumeData] as? Data,
               !Installs.isStopped(Self.game(of: key)) {
                let id = String(key.split(separator: "#")[0])
                if FileManager.default.fileExists(atPath: Self.folder(id).path) { try? data.write(to: Self.resumeURL(id, n), options: .atomic) }
            }
            result = .failure(error)
        } else {
            result = kept ?? .failure(URLError(.unknown))
        }
        if key.contains("#") {
            if let id = key.split(separator: "#").first { report(String(id)) }
            settle(key, task.taskIdentifier, result)
        } else {
            complete(key, task.taskIdentifier, result)
        }
    }

    /// A piece's end, to its waiter, or kept for whoever asks next.
    private func settle(_ key: String, _ task: Int, _ r: Result<URL, Error>) {
        let waiter = lock.withLock { () -> CheckedContinuation<URL, Error>? in
            if let w = waiters.removeValue(forKey: task) { return w }
            finished[task] = (key, r)
            return nil
        }
        waiter?.resume(with: r)
    }

    /// Everything the background session had for us has arrived: tell iOS.
    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        Task { @MainActor in Downloader.eventsDelivered() }
    }

    /// A lane's (or an older version's download's) end: to whoever is waiting,
    /// or, for a whole download from before this version, straight to the installer.
    private func complete(_ id: String, _ task: Int?, _ result: Result<URL, Error>) {
        let waiter = task.flatMap { t in lock.withLock { waiters.removeValue(forKey: t) } }
        if let waiter { waiter.resume(with: result); return }
        if Self.isPart(id) { return }
        Task { @MainActor [weak self] in
            switch result {
            case .success(let file):
                guard let library = self?.library else { return }   // filed at the next launch
                await Installer.takeArrived(file, gameID: id, into: library)
            case .failure(let error):
                // A stop of a download nobody has in hand (Installs.stop's endsNow) ends here.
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

/// How many of a download's pieces are in flight: four while the app is
/// open, all of them once the player leaves it (Downloader.leaving).
actor Gate {
    private let window: Int
    private var open: Bool
    private var inside = 0
    private var waiting: [CheckedContinuation<Void, Never>] = []
    init(_ window: Int, open: Bool) { self.window = window; self.open = open }

    func enter() async {
        if open || inside < window { inside += 1; return }
        await withCheckedContinuation { waiting.append($0) }
        inside += 1
    }
    func leave() {
        inside -= 1
        wake()
    }
    func openAll() { open = true; wake() }
    func close() { open = false }
    private func wake() {
        while !waiting.isEmpty, open || inside + 1 <= window {
            let w = waiting.removeFirst()
            w.resume()
            if !open { break }
        }
    }
}
