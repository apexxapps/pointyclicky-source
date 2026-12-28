// Android: services/CrashCatch.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The crash catch (26 Dec 2026: "ask only when a save breaks"). A player's King's Quest VII
/// save closed the app as it loaded, and only he had it. So every load of a save (Continue, a
/// quickload, a rewind, a game that boots straight into its save) writes a small marker first: the
/// game, the slot, the save's file, how it was loaded and when. Once the game has run a few seconds
/// after the load (`settle`, in the game's own running time: PlaySession), or the player holds the game
/// after a load that took (a pause, THE STORY SO FAR, leaving the app: the engine ran the load fine), or
/// the load is refused, or the play screen goes, the marker goes. A run that ended with the app away
/// (LastSession) is never asked about: iOS reaped it in the background, it didn't die loading. Still there at the next launch, the app died loading that
/// save: it is kept as the ask (`pending`), and Home asks once, plainly, whether to send that save to
/// us (CrashAskCard). Send or No thanks, the ask goes. A marker older than `fresh` is never asked about.
/// Send puts it in the outbox (27 Dec 2026: "it goes in a queue and sends when it can, that's
/// it"): tried there and then, and again each launch and each time the app comes to the front until it
/// gets there. Three small files of their own in Application Support, written whole each time.
enum CrashCatch {
    /// How the save was being loaded, said in the report.
    enum How: String, Codable { case `continue`, load, rewind }

    struct Marker: Codable, Equatable {
        /// This load's own name: a marker is cleared only by the load that wrote it.
        var id = UUID().uuidString
        var game: String
        var slot: Int
        /// The save's file as the engine named it (in the game's Saves folder).
        var file: String
        var how: How
        var began: Date
    }

    /// The game runs this long after a load before the load counts as done.
    static let settle: Duration = .seconds(5)
    /// When a load that took is over (PlaySession.settle, asked each quarter second): the game has run
    /// `settle` since, or the player has held it (a pause, THE STORY SO FAR, leaving the app): the engine
    /// ran the load, and a marker kept past that would ask falsely once iOS ends the app. A hold already
    /// there as the load took (a game that booted into its save as the app was left) proves nothing yet:
    /// that one waits until the game has run first. A crash in the load itself never gets here.
    struct Settling {
        /// Let go since the load took: a hold from here is the player's.
        private var letGo: Bool
        init(heldAsItTook held: Bool) { letGo = !held }
        mutating func done(held: Bool, ran: Duration) -> Bool {
            if ran >= CrashCatch.settle || (letGo && held) { return true }
            letGo = letGo || !held
            return false
        }
    }

    /// A marker older than this is never asked about.
    static let fresh: TimeInterval = 7 * 86_400

    nonisolated static let file = Paths.appSupport.appendingPathComponent("crash-catch.json")
    nonisolated static let pendingFile = Paths.appSupport.appendingPathComponent("crash-catch-ask.json")
    /// The saves the player said Send to, until each gets there.
    nonisolated static let outboxFile = Paths.appSupport.appendingPathComponent("crash-catch-send.json")

    // MARK: Loading

    /// A load of `slot` begins: the marker, returned to be cleared by. Nil with no save file in that slot.
    @discardableResult
    static func loading(_ game: Game, slot: Int, how: How) -> Marker? {
        guard let save = SaveFiles.files(for: game)[slot] else { return nil }
        let m = Marker(game: game.id, slot: slot, file: save.lastPathComponent, how: how, began: Date())
        write(m, to: file)
        return m
    }

    /// The marker now, if it is `game`'s load of `slot` (a game that booted into its save wrote it as it started).
    static func current(_ game: Game, slot: Int) -> Marker? {
        guard let m = read(file), m.game == game.id, m.slot == slot else { return nil }
        return m
    }

    /// That load is over (it ran, or it was refused): its marker goes, never a newer one's.
    static func clear(_ m: Marker) {
        guard read(file)?.id == m.id else { return }
        try? FileManager.default.removeItem(at: file)
    }

    /// The play screen went (Orientation.dismissPlay): no load is under way.
    static func left() { try? FileManager.default.removeItem(at: file) }

    // MARK: At launch

    /// At launch (Diagnostics.start), before any game: a marker still there was a load the app died in,
    /// unless the last run ended with the app away (`lastRun`, LastSession's marker: iOS ended it in the
    /// background). A fresh one becomes the ask; the marker goes either way.
    static func atLaunch(lastRun: LastSession.Marker?, now: Date = Date()) {
        guard let m = read(file) else { return }
        try? FileManager.default.removeItem(at: file)
        if lastRun?.away != nil {
            AppLog.note("crash catch: the last run ended away from the app while %@ save %d was loading; not asked", m.game, m.slot)
        } else {
            AppLog.note("crash catch: the last run ended while loading %@ save %d (%@, %@)", m.game, m.slot, m.how.rawValue, Diagnostics.stamp.string(from: m.began))
        }
        if asks(m, lastRun: lastRun, now: now) { write(m, to: pendingFile) }
    }

    /// Whether a marker found at launch becomes the ask: fresh, and the last run not ended away.
    static func asks(_ m: Marker, lastRun: LastSession.Marker?, now: Date = Date()) -> Bool {
        lastRun?.away == nil && now.timeIntervalSince(m.began) < fresh
    }

    /// The ask still to be made, if its save is still on the device and it is fresh.
    @MainActor static func pending(now: Date = Date()) -> (Marker, Game)? {
        guard let m = read(pendingFile) else { return nil }
        guard now.timeIntervalSince(m.began) < fresh, let game = Catalog.game(m.game),
              SaveFiles.files(for: game)[m.slot]?.lastPathComponent == m.file else { answered(); return nil }
        return (m, game)
    }

    /// The ask was answered, either way: never made again.
    static func answered() { try? FileManager.default.removeItem(at: pendingFile) }

    #if DEBUG
    /// Dev: `-crash-ask <game>`: an ask for that game's newest save, as if the last run died loading it.
    @MainActor static func fake(_ game: Game, library: Library) {
        guard let slot = library.newestSlot(for: game), let save = SaveFiles.files(for: game)[slot] else { return }
        write(Marker(game: game.id, slot: slot, file: save.lastPathComponent, how: .continue, began: Date()), to: pendingFile)
    }
    #endif

    // MARK: Sending

    /// Send: the ask is answered and its save joins the outbox, then the outbox is tried. True if it got there.
    @MainActor static func send(_ m: Marker, library: Library) async -> Bool {
        writeOutbox(readOutbox().filter { $0.id != m.id } + [m])
        answered()
        await flush(library: library)
        return !readOutbox().contains { $0.id == m.id }
    }

    private static var flushing = false

    /// The outbox tried, oldest first (at launch, each time the app comes to the front, and at Send); a
    /// save that gets there leaves it, the rest wait for the next try. Each is a problem report with the
    /// save's files (the save, its journal, its picture), the app's log as What's sent would show it, and
    /// the marker's facts; a save that's gone, or too big to send, goes as the note alone.
    @MainActor static func flush(library: Library) async {
        guard !flushing else { return }
        flushing = true
        defer { flushing = false }
        for m in readOutbox() {
            guard await deliver(m, library: library) else {
                AppLog.note("crash catch: %@ save %d waits to be sent", m.game, m.slot)
                return
            }
            writeOutbox(readOutbox().filter { $0.id != m.id })
        }
    }

    @MainActor private static func deliver(_ m: Marker, library: Library) async -> Bool {
        let files = Catalog.game(m.game).map { ProblemReport.saveFiles(of: $0, slot: m.slot) } ?? []
        let crash: [String: Any] = ["game": m.game, "slot": m.slot, "how": m.how.rawValue, "at": ISO8601DateFormatter().string(from: m.began)]
        let note = "The crash catch: the app stopped while loading this save (\(m.how.rawValue), \(m.file))."
        let sent = ProblemReport.sent(library: library)
        var outcome = await ProblemReport.send(note: note, sent: sent, about: m.game, files: files, extra: ["crash": crash])
        if case .failure(.tooBig) = outcome {
            outcome = await ProblemReport.send(note: note + " Its files were too big to send.", sent: sent, about: m.game, extra: ["crash": crash])
        }
        if case .success = outcome { return true }
        return false
    }

    nonisolated private static func readOutbox() -> [Marker] {
        guard let data = try? Data(contentsOf: outboxFile) else { return [] }
        let d = JSONDecoder(); d.dateDecodingStrategy = .secondsSince1970
        return (try? d.decode([Marker].self, from: data)) ?? []
    }

    nonisolated private static func writeOutbox(_ ms: [Marker]) {
        guard !ms.isEmpty else { try? FileManager.default.removeItem(at: outboxFile); return }
        let e = JSONEncoder(); e.dateEncodingStrategy = .secondsSince1970
        try? e.encode(ms).write(to: outboxFile, options: .atomic)
    }

    // MARK: Files

    nonisolated private static func read(_ url: URL) -> Marker? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        let d = JSONDecoder(); d.dateDecodingStrategy = .secondsSince1970
        return try? d.decode(Marker.self, from: data)
    }

    nonisolated private static func write(_ m: Marker, to url: URL) {
        let e = JSONEncoder(); e.dateEncodingStrategy = .secondsSince1970
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? e.encode(m).write(to: url, options: .atomic)
    }
}
