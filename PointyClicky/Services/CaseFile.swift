// Android: services/CaseFile.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The case file (26 Dec 2026; his name for it, and never called AI in the app). After the player
/// writes "Something wrong? Tell us" and taps Send, the server is sent their note and a MANIFEST of the
/// files that could help: names, dates and sizes only, never a byte of what is in them, and only game
/// things: each installed game's saves (each one its file, journal and picture), its copy details and
/// language settings (written out here: `copyText`), ScummVM's own log and settings, and the app's log.
/// The server (/v1/casefile, server/api/src/casefile.ts) picks the entries that fit the note and says why,
/// held to this manifest. ReviewSheet then shows YOUR CASE FILE, the picks in plain words (`lines`), and
/// only Send it uploads them (ProblemReport.send with the files and the server's token). No answer within
/// `patience`, or any refusal: nil, and the report goes as before, saying nothing.
@MainActor
enum CaseFile {
    enum Kind: String { case save, copy, engineLog = "engine-log", engineConfig = "engine-config", appLog = "app-log" }

    struct Entry {
        let id: String
        let kind: Kind
        let game: Game?
        let name: String
        let date: Date
        let files: [ProblemReport.File]
        /// A save's place among its game's saves, newest first (0 the newest).
        var rank = 0
        var slot: Int?
        var type: SaveFiles.Kind?
        /// The app's log has no file: it is the report's `log`; its size is the log's.
        var logSize = 0
        var size: Int { kind == .appLog ? logSize : files.reduce(0) { $0 + $1.size } }
    }

    /// What the server picked: the entries, its one line, and the token the report carries them by.
    struct Picked {
        let token: String
        let reason: String
        let entries: [Entry]
        var appLog: Bool { entries.contains { $0.kind == .appLog } }
        /// Each file once: saves can share one (Steel Sky's index of names, SKY-VM.SAV, goes with every save),
        /// and the server refuses a report that names a file twice.
        var files: [ProblemReport.File] {
            var seen: Set<String> = []
            return entries.flatMap(\.files).filter { seen.insert($0.name).inserted }
        }
    }

    /// The whole ask waits this long, then the report goes as before.
    static let patience: Duration = .seconds(6)
    /// A manifest's most entries: the server refuses more (casefile.ts MANIFEST_MAX: change both).
    nonisolated static let manifestMax = 300
    /// ScummVM's log goes as its end, at most this much.
    nonisolated static let engineLogMax = 1_048_576

    // MARK: The manifest

    /// Every candidate on the device now, at most `manifestMax`: the game written about (`about`) first, then
    /// the rest by when they were last played, each with its newest saves (Diagnostics.savesListed) and its copy
    /// details; then the engine's log and settings and the app's log. `log`: the report's log as it would go
    /// (its size is the app log's). The library is read here; the files (sizes, the folder walks, the engine
    /// log's tail) off the main actor.
    static func manifest(library: Library, log: String, about: String?) async -> [Entry] {
        struct Plan { let game: Game; let saves: [SaveSlot]; let head: [String] }
        let played = library.games.sorted { (library.lastPlayed($0) ?? .distantPast) > (library.lastPlayed($1) ?? .distantPast) }
        let ordered = played.filter { $0.id == about } + played.filter { $0.id != about }
        let plans = ordered.map { Plan(game: $0, saves: Array(library.saves(for: $0).prefix(Diagnostics.savesListed)), head: copyHead($0, library: library)) }
        let logSize = log.utf8.count
        return await Task.detached(priority: .userInitiated) {
            var out: [Entry] = []
            func id() -> String { "f\(out.count + 1)" }
            let room = manifestMax - 3                  // the engine's log and settings, and the app's log, always fit
            for plan in plans where out.count < room {
                let game = plan.game
                for (rank, save) in plan.saves.enumerated() where out.count < room - 1 {   // its copy details still fit
                    let files = ProblemReport.saveFiles(of: game, slot: save.slot)
                    guard let first = files.first else { continue }
                    out.append(Entry(id: id(), kind: .save, game: game, name: (first.name as NSString).lastPathComponent, date: save.date,
                                     files: files, rank: rank, slot: save.slot, type: save.kind))
                }
                let text = Data(copyText(game, head: plan.head).utf8)
                out.append(Entry(id: id(), kind: .copy, game: game, name: "copy.txt", date: Date(),
                                 files: [ProblemReport.File(name: "games/\(game.id)/copy.txt", source: .data(text), size: text.count)]))
            }
            if let (url, date) = newest(engineLogs), let file = tail(url, as: "engine/scummvm.log") {
                out.append(Entry(id: id(), kind: .engineLog, game: nil, name: "scummvm.log", date: date, files: [file]))
            }
            let ini = Paths.appSupport.appendingPathComponent("scummvm.ini")
            if let file = ProblemReport.File.at(ini, as: "engine/scummvm.ini") {
                out.append(Entry(id: id(), kind: .engineConfig, game: nil, name: "scummvm.ini", date: modified(ini) ?? Date(), files: [file]))
            }
            out.append(Entry(id: id(), kind: .appLog, game: nil, name: "the app's log", date: Date(), files: [], logSize: logSize))
            return out
        }.value
    }

    /// A game's copy details' first lines, from the library: what ScummVM found and the language it plays in here.
    static func copyHead(_ game: Game, library: Library) -> [String] {
        let copy = library.copy(of: game)
        return ["\(game.id) · \(game.title)",
                "copy: " + Diagnostics.copySaid(game, library: library),
                "engine: \(copy?.engine.isEmpty == false ? copy!.engine : game.engineID)",
                "language here: \(library.language(of: game).name)" + (library.startLanguage(of: game).map { " (the start's word: \($0))" } ?? "")]
    }

    /// A game's copy details, as the case file sends them: `head` (copyHead), then its folder's files by name
    /// and size (never what is in them).
    nonisolated static func copyText(_ game: Game, head: [String]) -> String {
        var lines = head + ["", "files in its folder:"]
        let folder = Paths.game(for: game)
        let walk = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: [.fileSizeKey, .isRegularFileKey])
        var listed = 0
        while let url = walk?.nextObject() as? URL, listed < 500 {
            guard (try? url.resourceValues(forKeys: [.isRegularFileKey]))?.isRegularFile == true else { continue }
            let size = (try? url.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0
            lines.append("  \(url.path.replacingOccurrences(of: folder.path + "/", with: "")) · \(size)")
            listed += 1
        }
        return lines.joined(separator: "\n")
    }

    /// ScummVM's log: in the engine's root in a release build, in Documents in a debug one (PTScummVM).
    nonisolated private static var engineLogs: [URL] { [Paths.appSupport.appendingPathComponent("scummvm.log"), Paths.documents.appendingPathComponent("scummvm.log")] }
    nonisolated private static func modified(_ url: URL) -> Date? { (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate }
    nonisolated private static func newest(_ urls: [URL]) -> (URL, Date)? {
        urls.compactMap { u in modified(u).map { (u, $0) } }.max { $0.1 < $1.1 }
    }
    /// A file, or its last `engineLogMax` bytes when it is longer.
    nonisolated private static func tail(_ url: URL, as name: String) -> ProblemReport.File? {
        guard let f = ProblemReport.File.at(url, as: name) else { return nil }
        guard f.size > engineLogMax, let h = try? FileHandle(forReadingFrom: url) else { return f }
        defer { try? h.close() }
        try? h.seek(toOffset: UInt64(f.size - engineLogMax))
        let data = h.readDataToEndOfFile()
        return ProblemReport.File(name: name, source: .data(data), size: data.count)
    }

    // MARK: Asking

    /// The server's picks for `note`, or nil (no answer in time, a refusal, nothing picked).
    static func ask(note: String, game: String?, library: Library, log: String) async -> Picked? {
        let entries = await manifest(library: library, log: log, about: game)
        let iso = ISO8601DateFormatter()
        var body: [String: Any] = ["note": note, "manifest": entries.map { e -> [String: Any] in
            var m: [String: Any] = ["id": e.id, "kind": e.kind.rawValue, "name": e.name, "date": iso.string(from: e.date), "size": e.size,
                                    "paths": e.files.map(\.name)]
            if let g = e.game { m["game"] = g.id }
            if let s = e.slot { m["slot"] = s }
            if let t = e.type { m["type"] = SaveFiles.label(t).lowercased() }
            return m
        }]
        if let game { body["game"] = game }
        guard let payload = try? JSONSerialization.data(withJSONObject: body) else { return nil }
        let answer: (token: String, picks: [String], reason: String)? = await withTaskGroup(of: (String, [String], String)?.self) { group in
            group.addTask { await send(payload, game: game) }
            group.addTask { try? await Task.sleep(for: patience); return nil }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
        guard let answer else {
            AppLog.note(Task.isCancelled ? "case file: Never mind; nothing goes" : "case file: no answer; the report goes as before")
            return nil
        }
        let byId = Dictionary(uniqueKeysWithValues: entries.map { ($0.id, $0) })
        let picked = answer.picks.compactMap { byId[$0] }
        guard !picked.isEmpty else { return nil }
        AppLog.note("case file: %d of %d picked", picked.count, entries.count)
        return Picked(token: answer.token, reason: answer.reason, entries: picked)
    }

    private static func send(_ payload: Data, game: String?) async -> (String, [String], String)? {
        do {
            let (data, code, response, _) = try await NudgeAI().send(payload, game: game ?? "", path: "v1/casefile", askStore: false)
            if response?.value(forHTTPHeaderField: "X-PC-Reattest") == "1" || code == 401 { await AppProof.shared.forget() }
            let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
            guard code == 200, let token = json["token"] as? String, let picks = json["picks"] as? [String] else {
                AppLog.note("case file: server %d %@", code, json["reason"] as? String ?? "-")
                return nil
            }
            return (token, picks, json["reason"] as? String ?? "")
        } catch {
            return nil
        }
    }

    // MARK: Saying it

    /// The case file in plain words, a line a thing (through the copy editor, 26 Dec 2026); the app's log
    /// left out when it goes anyway (`withLog`). Empty: nothing more than the report would carry.
    static func lines(_ p: Picked, withLog: Bool) -> [String] {
        var out: [String] = []
        var seen: Set<String> = []
        for e in p.entries {
            switch e.kind {
            case .save:
                guard let g = e.game, !seen.contains(g.id) else { continue }
                seen.insert(g.id)
                let saves = p.entries.filter { $0.kind == .save && $0.game == g }
                let newest = Set(saves.map(\.rank)) == Set(0..<saves.count)
                out.append(Words.saves(saves.count, g.shortTitle, newest: newest, date: saves[0].date))
            case .copy: if let g = e.game { out.append(Words.copy(g.shortTitle)) }
            case .engineLog: out.append(Words.engineLog)
            case .engineConfig: out.append(Words.engineConfig)
            case .appLog: if !withLog { out.append(Words.appLog) }
            }
        }
        return out
    }

    /// All it adds, said: "1.2 MB in all".
    static func total(_ p: Picked, withLog: Bool) -> String {
        let log = withLog ? 0 : p.entries.filter { $0.kind == .appLog }.reduce(0) { $0 + $1.size }
        return Words.total(Diagnostics.bytes(Int64(p.files.reduce(log) { $0 + $1.size })))
    }

    /// Each file and its size, for THE FILES.
    static func fileLines(_ p: Picked, withLog: Bool) -> [String] {
        p.files.map { "\($0.name) · \(Diagnostics.bytes(Int64($0.size)))" } + (p.appLog && !withLog ? [Words.appLog] : [])
    }

    /// The words (through the copy editor, 26 Dec 2026).
    enum Words {
        static let title = "Your case file"
        static let intro = "To look into this, we'd like to add:"
        static func saves(_ n: Int, _ game: String, newest: Bool, date: Date) -> String {
            switch (n, newest) {
            case (1, true): "Your newest \(game) save"
            case (_, true): "Your \(n) newest \(game) saves"
            case (1, false): "A \(game) save from \(date.formatted(date: .abbreviated, time: .omitted))"
            default: "\(n) of your \(game) saves"
            }
        }
        static func copy(_ game: String) -> String { "Your copy of \(game): its details and language settings" }
        static let engineLog = "The game engine's log"
        static let engineConfig = "The game engine's settings"
        static let appLog = "The app's log"
        static func total(_ size: String) -> String { "\(size) in all" }
        static let reveal = "THE FILES"
        static let revealNote = "See each file and its size"
        static let sendIt = "Send it"
        static let justNote = "Just the note"
        static let kept = "We keep them with your report for \(ProblemReport.keptDays) days. We use them only to fix the problem."
    }
}
