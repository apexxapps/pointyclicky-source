// Android: Completion.kt
import Foundation

/// When a game counts as completed (10 Dec 2026): the player's live position reached
/// THE END, one system for every game. Each master walkthrough carries an end flag on its last
/// moment: a state that exists only once the finale has played (the final cutscene's room, the
/// game's own end flag), never "in the last room". It travels in the game's hint book from the
/// server (`HintBook.end`), so marking a game is a publish, never an app update, and books.py
/// ships it only once a runthrough has played through it from a new game. The matcher reads it
/// on every reading, cutscenes included (a finale is one), and keeps it in the journal
/// (`Journal.ended`), so it travels with each save (HintMatcher.update). No engine code is
/// involved: every game runs the same.
///
/// Completed in hindsight: at each launch and whenever a book arrives or changes
/// (Library.rescore), a save whose own journal is past the end flag stamps the game with that
/// save's date, without the celebration (`SaveStory.ended`, Library.endingsInHindsight). A save
/// without its own journal (one imported from elsewhere) is never judged, and a save just
/// before the end never counts. Prefer a false negative to a false positive: a saved journal
/// proves the end only by what it kept itself (`proved`), never by a live value it can't hold.
///
/// Completion is the player's, not the installation's, library's or a save's (/// 9 Dec 2026): one record per game (`Game.id`, which every edition of the game shares), its
/// first date and every finish's, in completions.json beside library.json. Removing the
/// game keeps it (adding it again shows the stamp again); a new game, a rewind or a reset
/// never touch it; only Start over (a fresh install) clears it. It doesn't travel between
/// devices: no player record does yet (iCloud carries saves and their journals only).
/// The playthrough that reached the ending is the current one until the player starts
/// again, rewinds or plays on from a save (Library.playthroughFinished).
enum Completion {
    /// One game's finishes: `first`, the date the stamp shows; `finishes`, every one (the
    /// first included), kept for a count later.
    struct Record: Codable, Equatable {
        var first: Date
        var finishes: [Date]
        /// The play time the first finish was shown with (its celebration), for the card the
        /// stamp opens later; nil until then. A finish found in hindsight keeps its proving save's
        /// own run time (0, no time on the card, when the save has none).
        var played: TimeInterval? = nil
    }

    /// A finish just made, for its celebration (TheEndCard), once: `again` on a replay.
    struct Finish: Equatable {
        let gameID: String
        let at: Date
        let again: Bool
    }

    /// completions.json, written whole each time (a handful of records).
    enum Store {
        private static var url: URL { Paths.appSupport.appendingPathComponent("completions.json") }
        static func load() -> [String: Record] {
            (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode([String: Record].self, from: $0) } ?? [:]
        }
        static func save(_ records: [String: Record]) {
            if let data = try? JSONEncoder().encode(records) { try? data.write(to: url, options: .atomic) }
        }
    }

    /// A playthrough's progress as shown: 100% (a full bar) only once it has reached the
    /// ending; short of that, however many steps are ticked, it reads 99% at most.
    static func shown(_ progress: Double, finished: Bool) -> Double { finished ? 1 : min(progress, 0.99) }

    /// Whether a saved journal proves the end flag by itself: the rooms it saw, the facts and
    /// branches it settled. A flag that names a live value (a variable, what's carried) or a
    /// `not` is never proved this way (in doubt, no stamp); the journal's own `ended`, kept
    /// as the flag held live, says it instead.
    static func proved(_ end: HintBook.Condition, by journal: Journal) -> Bool {
        guard !end.isEmpty, end.inventoryHas.isEmpty, end.holds.isEmpty, end.vars.isEmpty, end.not.isEmpty else { return false }
        return (end.visitedRoom.map { journal.visitedRooms.contains($0) } ?? true)
            && (end.any.isEmpty || end.any.contains { proved($0, by: journal) })
            && end.all.allSatisfy { proved($0, by: journal) }
            && (end.fact.map { journal.facts[$0] == true } ?? true)
            && (end.branch.map { b in HintBook.branchRef(b).map { journal.forks[$0.fork]?.branch == $0.branch } ?? false } ?? true)
    }

    /// A save's journal is at or past THE END: it kept the flag holding live, or proves it by
    /// itself. Only while the game's book carries an end flag.
    static func reached(_ journal: Journal, book: HintBook) -> Bool {
        guard let end = book.end else { return false }
        return journal.ended == true || proved(end.when, by: journal)
    }
}
