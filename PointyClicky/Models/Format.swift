// Android: models/Format.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// How times, dates and sizes are written, everywhere in the app.
enum Format {
    /// How far through, as a whole percentage, rounded: one measure for a save's
    /// card, Home and a game's page (34.6% reads 35% on every one of them).
    static func percent(_ fraction: Double) -> Int { Int((fraction * 100).rounded()) }
    /// "Perfection 7/9": a Library tab's word with its score (Perfection's, the one tab that keeps one).
    static func score(_ word: String, _ n: Int, of total: Int) -> String { "\(word) \(n)/\(total)" }
    /// "2h 14m into the game": how far into its own playthrough a save was
    /// made, so it never reads against the game's total (12 Nov 2026).
    static func intoGame(_ t: TimeInterval) -> String { "\(duration(t)) into the game" }
    /// "2h 14m", "6m".
    static func duration(_ t: TimeInterval) -> String {
        let h = Int(t) / 3600, m = (Int(t) % 3600) / 60
        return h > 0 ? "\(h)h \(m)m" : "\(m)m"
    }
    /// "just now", "17m ago", "11h ago", "3d ago": the same shape as play time.
    static func date(_ d: Date) -> String {
        let s = Int(Date.now.timeIntervalSince(d))
        if s < 60 { return "just now" }
        if s < 3600 { return "\(s / 60)m ago" }
        if s < 86400 { return "\(s / 3600)h ago" }
        return "\(s / 86400)d ago"
    }

    /// "9 Dec 2026": a day to keep (a game's completion, a subscription's renewal), always in British order.
    static func day(_ d: Date) -> String { dayFormat.string(from: d) }
    private static let dayFormat: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_GB")
        f.dateFormat = "d MMM yyyy"
        return f
    }()

    /// "1.2 GB", the way Files writes sizes.
    nonisolated static func bytes(_ n: Int64) -> String { ByteCountFormatter.string(fromByteCount: n, countStyle: .file) }
}
