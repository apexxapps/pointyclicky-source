// Android: hints/FreeWeek.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// NudgeAI's free week (11 Nov 2026): without PointyClicky+, three
/// puzzles a week, Sunday to Sunday in this phone's time zone. A puzzle is one
/// walkthrough step: its Nudge, Hint and Just Tell Me count once, and asking
/// again about one already counted is free. PointyClicky+ is unlimited.
///
/// The server keeps the count (per App Attest key, and DeviceCheck so a
/// reinstall doesn't start a new week); this is the phone's copy of what it
/// last said, so the sheet can show what's left and, once the three are used,
/// the offer without asking. See docs/HINTS.md, "The free week".
@MainActor @Observable
final class FreeWeek {
    static let shared = FreeWeek()

    /// What the server last said: puzzles left this week (nil: not asked yet this week), of how many, and when it turns.
    private(set) var left: Int?
    private(set) var of = 3
    private(set) var resets: Date?
    /// The puzzles answered this week ("game/step"): free to ask again.
    private(set) var counted: Set<String> = []

    private let store = "freeWeek"
    private struct Saved: Codable { var left: Int?; var of: Int; var resets: Date?; var counted: [String] }

    private init() {
        if let data = UserDefaults.standard.data(forKey: store), let s = try? JSONDecoder().decode(Saved.self, from: data) {
            left = s.left; of = s.of; resets = s.resets; counted = Set(s.counted)
        }
        #if DEBUG
        // Dev: `-free-left N` shows the sheet as if the server had said N were left (0: the offer).
        if let n = (DevArgs.value("-free-left").flatMap { Int($0) }) {
            left = n; counted = []; resets = Self.nextSunday()
        }
        #endif
        turnOver()
    }

    static func key(_ game: String, _ step: String) -> String { "\(game)/\(step)" }

    /// No free puzzle left this week for this one (it isn't one already counted).
    func spent(_ puzzle: String) -> Bool {
        turnOver()
        return left == 0 && !counted.contains(puzzle)
    }

    func isCounted(_ puzzle: String) -> Bool { turnOver(); return counted.contains(puzzle) }

    /// The server answered from the free week.
    func heard(left: Int, of: Int, resets: Date?, puzzle: String) {
        self.left = left; self.of = of; self.resets = resets ?? self.resets
        counted.insert(puzzle)
        save()
    }

    /// The server said the week's puzzles are used up.
    func usedUp(of: Int?, resets: Date?) {
        left = 0; self.of = of ?? self.of; self.resets = resets ?? self.resets ?? Self.nextSunday()
        save()
    }

    /// Sunday came: forget last week's count (the server starts a new one).
    private func turnOver() {
        guard let resets, resets <= .now else { return }
        left = nil; counted = []; self.resets = nil
        save()
    }

    private func save() {
        let s = Saved(left: left, of: of, resets: resets, counted: Array(counted))
        UserDefaults.standard.set(try? JSONEncoder().encode(s), forKey: store)
    }

    /// The next Sunday 00:00 here (only a guess for when the server hasn't said).
    static func nextSunday(after date: Date = .now) -> Date {
        Calendar.current.nextDate(after: date, matching: DateComponents(hour: 0, minute: 0, second: 0, weekday: 1),
                                  matchingPolicy: .nextTime) ?? date.addingTimeInterval(7 * 86_400)
    }

    /// The phone's offset from UTC in minutes, sent so the server knows when this phone's Sunday starts.
    static var offsetMinutes: Int { TimeZone.current.secondsFromGMT() / 60 }
}
