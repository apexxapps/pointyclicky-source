// Android: models/Format.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Time that counts only while running: the PLAYED clock (PlaySession) and a
/// playthrough's run clock (Recorder), both stopped while the game is paused
/// (15 Nov 2026). They differ only in when they're reset.
struct Stopwatch {
    private var carried: TimeInterval = 0
    private var since: Date? = .now

    /// Running time since the last reset.
    var elapsed: TimeInterval { carried + (since.map { Date.now.timeIntervalSince($0) } ?? 0) }
    mutating func start() { if since == nil { since = .now } }
    mutating func stop() { carried = elapsed; since = nil }
    /// Back to nothing, still running if it was.
    mutating func reset() { carried = 0; if since != nil { since = .now } }
}
