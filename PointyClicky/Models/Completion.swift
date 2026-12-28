// Android: models/Completion.kt (android/app/src/main/java/app/apexx/pointyclicky/)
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
/// The full bar (18 Dec 2026): 100% is the whole journey, so a player who sees the
/// ending has reached it, because the steps tick, never by an override. The matcher reads
/// evidence while the player is in control and at THE END (the finale's state is final: its
/// steps tick there by their own evidence), and each book's last step has the end flag as
/// its evidence, so the bar is full exactly at the ending and never before (docs/HINTS.md,
/// "When evidence is read"; check.py, books.py and frontier.py hold every book to it).
///
/// Completed in hindsight: at each launch and whenever a book arrives or changes
/// (Library.rescore), a save whose own journal is past the end flag stamps the game with that
/// save's date, without the celebration (`SaveStory.ended`, Library.endingsInHindsight). A save
/// without its own journal (one imported from elsewhere) is never judged, and a save just
/// before the end never counts. Prefer a false negative to a false positive: a saved journal
/// proves the end only by what it kept itself (`proved`), never by a live value it can't hold.
/// The same reading settles its progress: past the end, its last step (whose evidence is the end
/// flag) is done with what it needs, so the bar is full by its steps (HintMatcher.readInHindsight).
///
/// Completion is the player's, not the installation's, library's or a save's (/// 9 Dec 2026): one record per game (`Game.id`, which every edition of the game shares), its
/// first date and every finish's, in completions.json beside library.json. Removing the
/// game keeps it (adding it again shows the stamp again); a new game, a rewind or a reset
/// never touch it; Start over (a fresh install) clears it here, and its iCloud copy brings it
/// back unless iCloud was reset too (docs/DESIGN.md, "Completion"). It travels between the player's
/// devices through iCloud (Store.mergeWithCloud, Simon's reviewer, 16 Dec 2026: the collection
/// survives a new phone): merged, never overwritten, so no finish is ever lost.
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

    /// A finish just made, for its celebration (TheEndCard), once: `again` on a replay; `before`, how
    /// many games were finished before it (a new trophy is a milestone crossed since: Trophy.won).
    struct Finish: Equatable {
        let gameID: String
        let at: Date
        let again: Bool
        let before: Int
    }

    /// completions.json, written whole each time (a handful of records).
    enum Store {
        private static var url: URL { Paths.appSupport.appendingPathComponent("completions.json") }
        static func load() -> [String: Record] {
            (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode([String: Record].self, from: $0) } ?? [:]
        }
        /// The records merged with their copy in the app's iCloud container (beside Saves/, never in
        /// it: SaveSync reads that as games), by `Completion.merge`. The copy is written back when it
        /// lacks something, but only over a copy that was read (or none at all): one not yet on this
        /// device (iCloud's placeholder; asked for here, merged next time), half-arrived or damaged is
        /// never mistaken for "iCloud has nothing" and written over. Read and written coordinated, as
        /// saves are. nil when nothing new came from iCloud (or there's no iCloud, or its copy couldn't
        /// be read this time). `url` and `coordinated` are for `-sync-test`. Can block: call off the main thread.
        nonisolated static func mergeWithCloud(_ local: [String: Record], at url: URL? = cloudURL(),
                                               coordinated: Bool = true) -> [String: Record]? {
            guard let url else { return nil }
            let there: [String: Record]
            switch read(cloud: url, coordinated: coordinated) {
            case .absent: there = [:]
            case .records(let r): there = r
            case .unreadable:
                AppLog.note("completion: iCloud's copy can't be read yet; left as it is, merged next time")
                return nil
            }
            let merged = merge(local, there)
            if merged != there, let data = try? JSONEncoder().encode(merged) {
                try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
                let write = { (to: URL) in try? data.write(to: to, options: .atomic) }
                if coordinated {
                    var err: NSError?
                    NSFileCoordinator().coordinate(writingItemAt: url, options: .forReplacing, error: &err) { _ = write($0) }
                } else { _ = write(url) }
            }
            return merged == local ? nil : merged
        }

        /// What the iCloud copy holds: no file at all, its records, or nothing to go on (not yet
        /// downloaded, mid-download, or not readable as records).
        enum CloudCopy { case absent, records([String: Record]), unreadable }

        nonisolated static func read(cloud url: URL, coordinated: Bool) -> CloudCopy {
            let fm = FileManager.default
            let placeholder = url.deletingLastPathComponent().appendingPathComponent(".\(url.lastPathComponent).icloud")
            if coordinated {
                let status = (try? url.resourceValues(forKeys: [.ubiquitousItemDownloadingStatusKey]))?.ubiquitousItemDownloadingStatus
                if fm.fileExists(atPath: placeholder.path) || (status != nil && status != .current) {
                    try? fm.startDownloadingUbiquitousItem(at: url)
                    return .unreadable
                }
            }
            guard fm.fileExists(atPath: url.path) else { return .absent }
            var data: Data?
            if coordinated {
                var err: NSError?
                NSFileCoordinator().coordinate(readingItemAt: url, options: [], error: &err) { data = try? Data(contentsOf: $0) }
            } else { data = try? Data(contentsOf: url) }
            guard let data, let records = try? JSONDecoder().decode([String: Record].self, from: data) else { return .unreadable }
            return .records(records)
        }
        /// The iCloud copy: the container's own folder, beside Saves/. nil without iCloud.
        nonisolated static func cloudURL() -> URL? {
            SaveSync.cloudRoot()?.deletingLastPathComponent().appendingPathComponent("completions.json")
        }
        static func save(_ records: [String: Record]) {
            if let data = try? JSONEncoder().encode(records) { try? data.write(to: url, options: .atomic) }
        }
    }

    /// Two collections as one: a game in either is kept, its first date the earlier, every finish of
    /// both, the time it took from whichever knows it (`a`'s first). Used for iCloud's copy and for
    /// adopting what came back from it over what this device recorded meanwhile (Library.syncCompletions).
    nonisolated static func merge(_ a: [String: Record], _ b: [String: Record]) -> [String: Record] {
        var merged = a
        for (id, r) in b {
            guard var m = merged[id] else { merged[id] = r; continue }
            m.first = min(m.first, r.first)
            m.finishes = Array(Set(m.finishes + r.finishes)).sorted()
            m.played = m.played ?? r.played
            merged[id] = m
        }
        return merged
    }

    /// A playthrough's progress as shown: 100% (a full bar) only once it has reached the
    /// ending; short of that, however many steps are ticked, it reads 99% at most. A guard
    /// only: at THE END the steps themselves read 100% (the full bar, above).
    static func shown(_ progress: Double, finished: Bool) -> Double { finished ? 1 : min(progress, 0.99) }

    /// Whether a saved journal proves the end flag by itself: the rooms it saw, the facts and
    /// branches it settled. A flag that names a live value (a variable, what's carried) or a
    /// `not` is never proved this way (in doubt, no stamp); the journal's own `ended`, kept
    /// as the flag held live, says it instead.
    static func proved(_ end: HintBook.Condition, by journal: Journal) -> Bool {
        guard !end.isEmpty, end.inventoryHas.isEmpty, end.holds.isEmpty, end.lacks.isEmpty, end.vars.isEmpty, end.not.isEmpty else { return false }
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
