// Android: services/ProblemReport.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import UIKit

/// Setup's "Something wrong? Tell us" with its log ticked (ReviewSheet; 24 Dec 2026): the
/// player's line, the phone's state and how recent runs ended (Diagnostics, 26 Dec 2026), and the
/// app's own recent lines (AppLog, scrubbed), sent only when they tap
/// Send, with "What's sent" a tap away showing every word of it. The server (/v1/feedback with a `log`) keeps it and tells us
/// through the feedback alert; the reference code it answers with is the player's to quote. A report can
/// carry files (File): the crash catch's save (CrashCatch) and the case file's (CaseFile).
@MainActor
enum ProblemReport {

    /// What's sent stays under this (the server keeps up to 256 KB from the server of 26 Dec 2026, 64 KB
    /// before it, keeping the end: so this app needs that server live first). The head and the
    /// diagnostics are always kept; the lines get what's left, the newest winning.
    static let maxBytes = 120_000

    /// The headings of What's sent, after its first facts (the player reads them there).
    enum Section {
        static let device = "This device right now"
        static let ends = "The last few times the app closed"
        static let noEnds = "Nothing to report. Each time, the app closed as it should."
        static let log = "The app's log"
    }

    /// Exactly what goes besides the player's own line: a few facts about the app and phone, the
    /// device now and the games played last (Diagnostics.state), how recent runs ended
    /// (Diagnostics.Ends), then the kept lines, newest last. Scrubbed as the lines are.
    static func sent(lines: [String] = AppLog.lines(), library: Library? = nil,
                     ends: [String] = Diagnostics.Ends.shared.lines()) -> String {
        let os = ProcessInfo.processInfo.operatingSystemVersion
        let head = AppLog.scrubbed([
            "PointyClicky \(AppLinks.version) (\(AppLinks.build))",
            "\(UIDevice.current.systemName) \(os.majorVersion).\(os.minorVersion).\(os.patchVersion) · \(Self.model) · \(Locale.preferredLanguages.first ?? "-")",
            "GOG: \(GOGAccount.shared.connected ? "connected" : "not connected")",
            "",
            "== \(Section.device) ==",
        ] + Diagnostics.state(library: library) + [
            "",
            "== \(Section.ends) ==",
        ] + (ends.isEmpty ? [Section.noEnds] : ends) + [
            "",
            "== \(Section.log) ==",
        ])
        var budget = Self.maxBytes - head.joined(separator: "\n").utf8.count - 1
        var kept: [String] = []
        for line in lines.reversed() {
            budget -= line.utf8.count + 1
            if budget < 0 { break }
            kept.append(line)
        }
        return (head + kept.reversed()).joined(separator: "\n")
    }

    // MARK: Files

    /// A report's files stay under this, all together (the server's REPORT_FILES_MAX, report.ts: change both).
    nonisolated static let filesMax = 8 * 1_048_576
    /// A save's picture goes only when it is small: a game screen is a few tens of KB.
    nonisolated static let pictureMax = 512 * 1024

    /// One file a report carries, by the name the server keeps it under (report.ts allowedPath: a game's
    /// games/<id>/Saves/… and Journal/…, its copy.txt, engine/scummvm.log and .ini), read as it is sent.
    struct File: Equatable {
        enum Source: Equatable { case url(URL), data(Data) }
        let name: String
        let source: Source
        let size: Int
        var bytes: Data? {
            switch source { case .url(let url): try? Data(contentsOf: url); case .data(let d): d }
        }
        /// A file on the device, if it is there.
        static func at(_ url: URL, as name: String) -> File? {
            guard let size = (try? url.resourceValues(forKeys: [.fileSizeKey]))?.fileSize else { return nil }
            return File(name: name, source: .url(url), size: size)
        }
    }

    /// One save's files (26 Dec 2026: a player's King's Quest VII save closed the app on Android
    /// and only he had it; a save lives where Files can't reach): the save the engine wrote, its journal,
    /// and its picture if small (and Steel Sky's index of names, which its saves need), as
    /// SaveFiles.bundle names them. Empty with no save file in that slot.
    nonisolated static func saveFiles(of game: Game, slot: Int) -> [File] {
        guard let file = SaveFiles.files(for: game)[slot] else { return [] }
        let root = Paths.root(for: game)
        var names = SaveFiles.bundle(savePath: Paths.savesFolder + "/" + file.lastPathComponent, slot: slot, gameID: game.id)
        if game.id == "sky" { names.append(Paths.savesFolder + "/" + SkyIndex.file) }
        let files: [File] = names.compactMap { name in
            guard let f = File.at(root.appendingPathComponent(name), as: "games/\(game.id)/\(name)") else { return nil }
            return name.hasSuffix(".png") && f.size > pictureMax ? nil : f
        }
        return files.first?.name == "games/\(game.id)/\(names[0])" ? files : []
    }

    // MARK: Sending

    enum Failure: Error { case failed, tooBig }

    /// A report, its files and its case file are kept this many days (the server's REPORT_KEPT_DAYS,
    /// report.ts, and the site's privacy page, site/build.py: change all together).
    nonisolated static let keptDays = 180

    /// Sending a report, said the same way wherever one goes (ReviewSheet, CrashAskCard).
    enum Words {
        static let sending = "Sending"
        /// Each place adds what to do next.
        static let couldntSend = "Couldn't send it."
    }

    /// Sends the player's note, `sent` (what "What's sent" showed them, word for word; empty when the log
    /// is unticked), `about` (the game whose page it came from, or the crash's), `files` and `extra` (the
    /// crash catch's `crash`, the case file's `case`); the reference code, or why it didn't get there.
    /// A report with files goes proven, as the case file's ask does (NudgeAI.send: App Attest, or a purchase
    /// standing in): the server takes the crash catch's files from nobody else.
    static func send(note: String, sent: String, about: String? = nil, files: [File] = [], extra: [String: Any] = [:]) async -> Result<String, Failure> {
        var body: [String: Any] = ["install": Usage.install, "stars": 0, "note": note, "version": AppLinks.versionSaid, "log": sent]
        if let about { body["about"] = about }
        body.merge(extra) { $1 }
        // The reply address is the review sheet's, one remembered value (ReviewAsk.email).
        if let replyTo = ReviewAsk.shared.replyTo { body["email"] = replyTo }
        if !files.isEmpty {
            guard files.reduce(0, { $0 + $1.size }) <= filesMax else { return .failure(.tooBig) }
            var out: [[String: String]] = []
            for file in files {
                guard let data = file.bytes else { return .failure(.failed) }
                out.append(["name": file.name, "data": data.base64EncodedString()])
            }
            body["files"] = out
        }
        // Files are up to 8 MB: a slow connection gets its time.
        let reply: (Data, Int)?
        if files.isEmpty {
            reply = try? await Server.post("v1/feedback", body, timeout: 20)
        } else {
            guard let payload = try? JSONSerialization.data(withJSONObject: body) else { return .failure(.failed) }
            reply = try? await proven(payload, game: about ?? "")
        }
        guard let (data, status) = reply else { return .failure(.failed) }
        if status == 413 { return .failure(.tooBig) }
        guard status == 200, let reply = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let code = reply["code"] as? String, !code.isEmpty else { return .failure(.failed) }
        AppLog.note("report: sent %@%@", code, files.isEmpty ? "" : " with \(files.count) files")
        return .success(code)
    }

    /// A report with files, proven; a refused key is forgotten for a fresh one next time (as CaseFile.send).
    private static func proven(_ payload: Data, game: String) async throws -> (Data, Int) {
        let (data, code, response, _) = try await NudgeAI().send(payload, game: game, path: "v1/feedback", timeout: 120, askStore: false)
        if response?.value(forHTTPHeaderField: "X-PC-Reattest") == "1" || code == 401 { await AppProof.shared.forget() }
        return (data, code)
    }

    /// The phone's model ("iPhone17,3"), never its name.
    private static let model: String = {
        if let sim = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] { return sim }
        var u = utsname()
        uname(&u)
        return withUnsafeBytes(of: &u.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }()
}
