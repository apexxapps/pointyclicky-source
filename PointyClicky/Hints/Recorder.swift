// Android: hints/Recorder.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// Keeps a game's journal while it's played, for every game, with or without
/// a walkthrough: the record of what this playthrough has done. Scoring it is
/// someone else's job (Progress), so a walkthrough or room map published
/// mid-game counts everything already recorded.
@MainActor @Observable
final class Recorder {
    let game: String
    var journal: Journal
    private let keeps: Bool

    /// The live journal. `fresh` starts a new one: a new game has done nothing
    /// yet, and its run clock starts at nothing.
    init(game: String, fresh: Bool) {
        self.game = game
        keeps = true
        journal = fresh ? Journal() : Journal.load(game: game)
        if fresh {
            journal.run = 0
            journal.held = []
            // The old run's live journal is copied aside before the blank one replaces it.
            if let g = Catalog.game(game) { SaveHistory.keepLiveJournal(of: g) }
            journal.save(game: game)
        }
    }

    /// A journal read for scoring only (a save's copy): never written back.
    init(game: String, reading journal: Journal) {
        self.game = game
        self.journal = journal
        keeps = false
    }

    /// After a save is loaded, its journal is the live one: read it back (its
    /// run clock is the save's).
    func reload() { journal = Journal.load(game: game); restartClock() }

    /// The game started again (`fromStart`: its run clock starts at nothing), or
    /// a save with no journal came in (how far into its run it is isn't known:
    /// no clock). Nothing is done until the game shows it. Hints NudgeAI already
    /// wrote are kept.
    func reset(fromStart: Bool) {
        var fresh = Journal()
        fresh.told = journal.told
        fresh.rungs = journal.rungs
        fresh.run = fromStart ? 0 : nil
        fresh.held = fromStart ? [] : nil       // only a playthrough seen from its start knows everything it held
        journal = fresh
        restartClock()
        persist()
        AppLog.note("journal: reset")
    }

    // MARK: The run clock

    /// Play not yet added to the run clock; stopped while paused or away (Stopwatch).
    @ObservationIgnored private var runClock = Stopwatch()
    private var unbanked: TimeInterval { runClock.elapsed }
    private func restartClock() { runClock.reset() }
    /// The session paused or resumed (PlaySession.pause / resume).
    func clock(running: Bool) {
        if running { runClock.start() } else { runClock.stop() }
    }
    /// This run's play time now, banked or not; nil when the run's clock isn't known.
    func runNow() -> TimeInterval? { journal.run.map { $0 + unbanked } }
    /// Adds the play since the last bank to the run clock (wherever the session banks its time).
    func bankRun() {
        if let now = runNow() { journal.run = now; persist() }
        restartClock()
    }

    func observe(_ s: GameState) {
        if journal.observe(s) { persist() }
    }

    func persist() { if keeps { journal.save(game: game) } }
}
