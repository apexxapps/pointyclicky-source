// Android: ProblemReport.kt
import Foundation
import UIKit

/// Setup's "Something wrong? Tell us" with its log ticked (ReviewSheet; 24 Dec 2026): the
/// player's line and the app's own recent lines (AppLog, scrubbed), sent only when they tap
/// Send, with "What's sent" a tap away showing every word of it. The server (/v1/feedback with a `log`) keeps it and tells us
/// through the feedback alert; the reference code it answers with is the player's to quote.
@MainActor
enum ProblemReport {

    /// What's sent stays under this (the server's cap is 64 KB): the newest lines win.
    static let maxBytes = 60_000

    /// Exactly what goes besides the player's own line: a few facts about the app and phone,
    /// then the kept lines, newest last.
    static func sent(lines: [String] = AppLog.lines()) -> String {
        let os = ProcessInfo.processInfo.operatingSystemVersion
        let head = [
            "PointyClicky \(AppLinks.version) (\(AppLinks.build))",
            "\(UIDevice.current.systemName) \(os.majorVersion).\(os.minorVersion).\(os.patchVersion) · \(Self.model) · \(Locale.preferredLanguages.first ?? "-")",
            "GOG: \(GOGAccount.shared.connected ? "connected" : "not connected")",
            "",
        ]
        var budget = Self.maxBytes - head.joined(separator: "\n").utf8.count - 1
        var kept: [String] = []
        for line in lines.reversed() {
            budget -= line.utf8.count + 1
            if budget < 0 { break }
            kept.append(line)
        }
        return (head + kept.reversed()).joined(separator: "\n")
    }

    /// Sends the player's note and `sent` (what "What's sent" showed them, word for word); the
    /// reference code, or nil if it didn't get there.
    static func send(note: String, sent: String) async -> String? {
        var body: [String: Any] = ["install": Usage.install, "stars": 0, "note": note, "version": AppLinks.versionSaid, "log": sent]
        // The reply address is the review sheet's, one remembered value (ReviewAsk.email).
        if let replyTo = ReviewAsk.shared.replyTo { body["email"] = replyTo }
        guard let (data, status) = try? await Server.post("v1/feedback", body, timeout: 20), status == 200,
              let reply = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let code = reply["code"] as? String, !code.isEmpty else { return nil }
        AppLog.note("report: sent %@", code)
        return code
    }

    /// The phone's model ("iPhone17,3"), never its name.
    private static let model: String = {
        if let sim = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] { return sim }
        var u = utsname()
        uname(&u)
        return withUnsafeBytes(of: &u.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }()
}
