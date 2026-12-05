// Android: models/Activity.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Synchronization
import Observation

/// What's happening right now, for the screens to show: downloads in
/// flight, and the word at the bottom of the shelf. Kept apart from Library,
/// which is what you own and have played.
@MainActor @Observable
final class Installs {
    static let shared = Installs()
    /// gameID -> what its install is doing, while it downloads and unpacks.
    /// Writers say what's happening; no screen decodes a number.
    var stage: [String: Stage] = [:]

    // MARK: Stopping (14 Nov 2026: every download bar can stop its download)

    /// Games the player has stopped, until their install has wound down. Read
    /// off the main thread by the unpacking (Installer.unpack), so it lives in a lock.
    nonisolated private static let stopped = Mutex<Set<String>>([])
    nonisolated static func isStopped(_ gameID: String) -> Bool { stopped.withLock { $0.contains(gameID) } }
    /// Shown on the bar while it winds down ("Stopping…").
    var stopping: Set<String> = []

    /// Stops a game's install wherever it's got to: its downloads are cancelled
    /// (parts and GOG's pieces too) and what came down is deleted; an unpack
    /// already under way finishes into its scratch folder and is thrown away, so
    /// nothing is placed and a copy being upgraded stays exactly as it was.
    /// Only a download nobody has in hand can be over at once (nothing left in
    /// the session to cancel: one from before a relaunch); an install a route
    /// is running, and every unpack or recognising, winds down to that route's
    /// own end, Installer.finish, which says "Stopped" (never "ready": it placed nothing).
    func stop(_ gameID: String) {
        guard let now = stage[gameID] else { return }
        _ = Self.stopped.withLock { $0.insert(gameID) }
        stopping.insert(gameID)
        Downloader.shared.cancel(gameID, endsNow: now.isDownloading && !working.contains(gameID))
    }

    /// Games whose install a route has in hand, from Installer.begin to Installer.finish.
    @ObservationIgnored private var working: Set<String> = []
    func begin(_ gameID: String) { working.insert(gameID) }
    /// Installer.finish: the route is done with this game and its bar goes.
    /// Whether the player had stopped it; the stop is forgotten either way.
    func end(_ gameID: String) -> Bool {
        working.remove(gameID)
        stage[gameID] = nil
        stopping.remove(gameID)
        return Self.stopped.withLock { $0.remove(gameID) } != nil
    }

    /// Everything coming in, as one fill for the Library tab's arrow: the
    /// stages' bars averaged (sizes aren't known for every route, and each
    /// game's bar already runs once from empty to full). Nil when nothing is
    /// coming in, and the tab is the shelf again (14 Nov 2026).
    var total: Double? {
        guard !stage.isEmpty else { return nil }
        return stage.values.reduce(0) { $0 + $1.bar } / Double(stage.count)
    }

    /// A download's progress, `fraction` of the whole: the bar moves only while the install is
    /// still downloading (or waiting for its connection), so a late callback never overwrites
    /// Unpacking or brings back a bar that has ended. Every download's progress comes through here.
    func downloading(_ id: String, _ fraction: Double) {
        if stage[id]?.isDownloading == true { stage[id] = .downloading(fraction) }
    }

    /// The games arriving for the first time, which the Library shows before
    /// they're in (14 Nov 2026): no copy here, or the copy here was put
    /// in by this very install (it's being recognised). An upgrade over a copy
    /// you already had isn't one: that game is in, and keeps its colour.
    func arriving(_ library: Library) -> [Game] {
        stage.keys.sorted().compactMap(Catalog.game).filter { isArriving($0, library) }
    }
    func isArriving(_ game: Game, _ library: Library) -> Bool {
        guard stage[game.id] != nil else { return false }
        guard library.isOnDevice(game) else { return true }
        guard let began = began[game.id], let placed = library.placedAt(game) else { return false }
        return placed >= began
    }

    /// When each install showed up here, so `arriving` can tell a first
    /// install being recognised (placed after it began) from an upgrade.
    @ObservationIgnored private var began: [String: Date] = [:]
    /// The download's fraction as last seen, and since when, for `watch`.
    @ObservationIgnored private var heard: [String: (fraction: Double, at: Date)] = [:]
    private init() {
        Task { await watch() }
    }

    /// A download that has stopped coming in says so instead of looking
    /// frozen (14 Nov 2026): the background session waits for the
    /// connection by itself and carries on, and URLSession gives no clean
    /// signal while it waits. So: no connection, or no bytes for a while,
    /// is "Waiting for a connection…"; the next bytes put it back
    /// (every writer sets .downloading as they arrive). Every two seconds,
    /// only looking at what's already here.
    private func watch() async {
        let quiet: TimeInterval = 20
        while true {
            try? await Task.sleep(for: .seconds(2))
            let now = Date.now
            for id in Array(began.keys) where stage[id] == nil { began[id] = nil; heard[id] = nil }
            for (id, s) in stage {
                if began[id] == nil { began[id] = now }
                switch s {
                case .downloading(let f):
                    if heard[id]?.fraction != f { heard[id] = (f, now) }
                    // No way out: the downloads' own reading of it (Downloader.online), which their retries wait on too.
                    if !Downloader.shared.online || now.timeIntervalSince(heard[id]?.at ?? now) >= quiet { stage[id] = .waiting(f) }
                case .waiting: continue
                case .unpacking, .recognising: heard[id] = nil
                }
            }
        }
    }

    enum Stage: Equatable {
        /// Bytes coming down: how much of the whole download (every part of a split installer) is here.
        case downloading(Double)
        /// A download that has stopped, with how much is here: no connection,
        /// or nothing has come for a while (Installs.watch). Its bar stays where it got to.
        case waiting(Double)
        /// The archive or installer opening: how much of it is written out
        /// (Installer.unpack measures it). Shown as a percentage like a download
        /// (14 Nov 2026: "I like to see the numerical percentage so make that the standard").
        case unpacking(Double)
        /// ScummVM's own detection, making sure the game is what it says. Seconds, so words only.
        case recognising

        /// The strip on a page or Home, filling once from empty to full across
        /// the stages and never going back: the download takes most of it,
        /// the unpacking the next stretch, recognising the last sliver.
        var bar: Double {
            switch self {
            case .downloading(let f), .waiting(let f): 0.8 * Self.clamp(f)
            case .unpacking(let f): 0.8 + 0.17 * Self.clamp(f)
            case .recognising: 0.98
            }
        }
        /// How far this stage has got, as a whole percentage; nil where it's words only.
        var percent: Int? {
            switch self {
            case .downloading(let f), .waiting(let f), .unpacking(let f): Int(Self.clamp(f) * 100)
            case .recognising: nil
            }
        }
        /// Still downloading, bytes coming or not.
        var isDownloading: Bool {
            switch self { case .downloading, .waiting: true; default: false }
        }
        /// "Downloading", "Waiting for a connection", "Unpacking", "Recognising".
        var label: String {
            switch self {
            case .downloading: "Downloading"; case .waiting: "Waiting for a connection"
            case .unpacking: "Unpacking"; case .recognising: "Recognising"
            }
        }
        /// The pill on a cover (GameCard): the caption's percentage, or
        /// "Waiting" while a download waits for its connection. Recognising
        /// (words only) holds at 100%.
        var badge: String {
            if case .waiting = self { return "Waiting" }
            return "\(percent ?? 100)%"
        }
        /// The one line for an install under way, wherever it shows (InstallBar,
        /// the GOG guide's panel, Check a folder's button):
        /// "Downloading 5.47 GB… 42%", "Unpacking… 42%", "Recognising…",
        /// "Waiting for a connection…" (its bar shows how far it got).
        /// `size` is the download's (Game.downloadBytes), only where it's
        /// measured and the line has room; never an estimate.
        func caption(size: String? = nil) -> String {
            if case .waiting = self { return "\(label)…" }
            let sized = isDownloading ? size.map { " \($0)" } ?? "" : ""
            return "\(label)\(sized)…" + (percent.map { " \($0)%" } ?? "")
        }
        private static func clamp(_ f: Double) -> Double { f.isFinite ? min(1, max(0, f)) : 0 }
    }
}

@MainActor @Observable
final class Toast {
    static let shared = Toast()
    private(set) var message: String?      // set through say(), so a failure never shows with a tick
    private(set) var good = true
    /// The one game whose install the toast announces (`ready`, or `say`'s
    /// `arrived`): its page, already showing the moment, clears the toast by this id.
    private(set) var readyGame: String?

    /// A word at the bottom of the shelf, with the right icon for how it went.
    /// `arrived`: the game this toast announces as installed.
    static func say(_ text: String, good: Bool = true, arrived gameID: String? = nil) {
        shared.good = good; shared.message = text; shared.readyGame = gameID
    }
    /// "Monkey Island 2 is ready": a download arrived, by any route.
    static func ready(_ game: Game) { ready(game.id, title: game.title) }
    static func ready(_ gameID: String, title: String) { say("\(title) is ready", arrived: gameID) }
    func clear() { message = nil; readyGame = nil }
}
