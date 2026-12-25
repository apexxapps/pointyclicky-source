// Twin: Recorder.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.SaveHistory
import app.apexx.pointyclicky.models.Stopwatch

/** Keeps a game's journal while it's played, for every game, with or without a walkthrough: the
 *  record of what this playthrough has done. Scoring it is someone else's job (Progress), so a
 *  walkthrough or room map published mid-game counts everything already recorded. */
class Recorder private constructor(val game: String, journal: Journal, private val keeps: Boolean) {
    var journal by mutableStateOf(journal)

    companion object {
        /** The live journal. `fresh` starts a new one: a new game has done nothing yet, and its
         *  run clock starts at nothing. */
        fun live(game: String, fresh: Boolean): Recorder {
            val r = Recorder(game, if (fresh) Journal(run = 0.0, held = emptySet()) else Journal.load(game), true)
            if (fresh) {
                // The old run's live journal is copied aside before the blank one replaces it.
                Catalog.game(game)?.let { SaveHistory.keepLiveJournal(it) }
                r.journal.save(game)
            }
            return r
        }

        /** A journal read for scoring only (a save's copy): never written back. */
        fun reading(game: String, journal: Journal): Recorder = Recorder(game, journal, false)
    }

    /** After a save is loaded, its journal is the live one: read it back (its run clock is the save's). */
    fun reload() { journal = Journal.load(game); restartClock() }

    /** The game started again (`fromStart`: its run clock starts at nothing), or a save with no
     *  journal came in (no clock). Hints NudgeAI already wrote are kept. */
    fun reset(fromStart: Boolean) {
        journal = Journal(
            told = journal.told, rungs = journal.rungs, run = if (fromStart) 0.0 else null,
            held = if (fromStart) emptySet() else null,     // only a playthrough seen from its start knows everything it held
        )
        restartClock()
        persist()
        AppLog.note("journal", "reset")
    }

    // MARK: The run clock

    /** Play not yet added to the run clock; stopped while paused or away (Stopwatch). */
    private var runClock = Stopwatch()
    private val unbanked: Double get() = runClock.elapsed
    private fun restartClock() = runClock.reset()
    /** The session paused or resumed (PlaySession.pause / resume). */
    fun clock(running: Boolean) { if (running) runClock.start() else runClock.stop() }
    /** This run's play time now, banked or not; null when the run's clock isn't known. */
    fun runNow(): Double? = journal.run?.let { it + unbanked }
    /** Adds the play since the last bank to the run clock. */
    fun bankRun() {
        runNow()?.let { journal = journal.copy(run = it); persist() }
        restartClock()
    }

    fun observe(s: GameState) {
        journal.observe(s)?.let { journal = it; persist() }
    }

    fun persist() { if (keeps) journal.save(game) }
}
