// Twin: Completion.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.hints.Journal
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import kotlin.math.min

/** When a game counts as completed (10 Dec 2026): the player's live position reached THE
 *  END, one system for every game. Each master walkthrough carries an end flag on its last moment:
 *  a state that exists only once the finale has played (the final cutscene's room, the game's own
 *  end flag), never "in the last room". It travels in the game's hint book from the server
 *  (`HintBook.end`), so marking a game is a publish, never an app update, and books.py ships it only
 *  once a runthrough has played through it from a new game. The matcher reads it on every reading,
 *  cutscenes included (a finale is one), and keeps it in the journal (`Journal.ended`), so it travels
 *  with each save (HintMatcher.update). No engine code is involved: every game runs the same.
 *
 *  The full bar (18 Dec 2026): 100% is the whole journey, so a player who sees the ending has
 *  reached it, because the steps tick, never by an override. The matcher reads evidence while the
 *  player is in control and at THE END (the finale's state is final: its steps tick there by their
 *  own evidence), and each book's last step has the end flag as its evidence, so the bar is full
 *  exactly at the ending and never before (docs/HINTS.md, "When evidence is read"; check.py, books.py
 *  and frontier.py hold every book to it).
 *
 *  Completed in hindsight: at each launch and whenever a book arrives or changes (Library.rescore),
 *  a save whose own journal is past the end flag stamps the game with that save's date, without the
 *  celebration (`SaveStory.ended`, Library.endingsInHindsight). A save without its own journal (one
 *  imported from elsewhere) is never judged, and a save just before the end never counts. Prefer a
 *  false negative to a false positive: a saved journal proves the end only by what it kept itself
 *  (`proved`), never by a live value it can't hold. The same reading settles its progress: past the
 *  end, its last step (whose evidence is the end flag) is done with what it needs, so the bar is full
 *  by its steps (HintMatcher.readInHindsight).
 *
 *  Completion is the player's, not the installation's, library's or a save's (9 Dec 2026):
 *  one record per game (`Game.id`, which every edition of the game shares), its first date and every
 *  finish's, in completions.json beside library.json. Removing the game keeps it (adding it again
 *  shows the stamp again); a new game, a rewind or a reset never touch it; only Start over (a fresh
 *  install) clears it. iOS's record travels between the player's devices through iCloud (its
 *  `Store.mergeWithCloud` and `Completion.merge`); Android has no iCloud and no twin of them: the
 *  file goes with the phone's own backup to a new phone (Backup.kt), never merged between two
 *  (android/DECISIONS.md, 16 Dec 2026). The
 *  playthrough that reached the ending is the current one until the player starts again, rewinds or
 *  plays on from a save (Library.playthroughFinished). */
object Completion {
    /** One game's finishes: `first`, the date the stamp shows; `finishes`, every one (the first
     *  included), kept for a count later. `played`: the play time the first finish was shown with
     *  (its celebration), for the card the stamp opens later; null until then. A finish found in
     *  hindsight keeps its proving save's own run time (0, no time on the card, when the save has none). */
    data class Record(val first: Instant, val finishes: List<Instant>, val played: Double? = null) {
        fun encode(): JSONObject = JSONObject().put("first", Json.seconds(first))
            .put("finishes", JSONArray().apply { finishes.forEach { put(Json.seconds(it)) } })
            .apply { played?.let { put("played", it) } }

        companion object {
            fun decode(o: JSONObject) = Record(Json.date(o.getDouble("first")),
                o.arr("finishes")?.let { a -> (0 until a.length()).map { Json.date(a.getDouble(it)) } } ?: emptyList(),
                o.dbl("played"))
        }
    }

    /** A finish just made, for its celebration (TheEndCard), once: `again` on a replay; `before`, how
     *  many games were finished before it (a new trophy is a milestone crossed since: Trophy.won). */
    data class Finish(val gameID: String, val at: Instant, val again: Boolean, val before: Int)

    /** completions.json, written whole each time (a handful of records). */
    object Store {
        private val file get() = File(Paths.appSupport, "completions.json")
        fun load(): Map<String, Record> = runCatching {
            val o = JSONObject(file.readText())
            o.keys().asSequence().mapNotNull { k -> runCatching { k to Record.decode(o.getJSONObject(k)) }.getOrNull() }.toMap()
        }.getOrDefault(emptyMap())
        fun save(records: Map<String, Record>) {
            runCatching {
                val o = JSONObject().apply { records.forEach { (k, v) -> put(k, v.encode()) } }
                Paths.writeAtomically(file, o.toString().toByteArray())
            }
        }
    }

    /** A playthrough's progress as shown: 100% (a full bar) only once it has reached the ending;
     *  short of that, however many steps are ticked, it reads 99% at most. A guard only: at THE END
     *  the steps themselves read 100% (the full bar, above). */
    fun shown(progress: Double, finished: Boolean): Double = if (finished) 1.0 else min(progress, 0.99)

    /** Whether a saved journal proves the end flag by itself: the rooms it saw, the facts and
     *  branches it settled. A flag that names a live value (a variable, what's carried) or a `not`
     *  is never proved this way (in doubt, no stamp); the journal's own `ended`, kept as the flag
     *  held live, says it instead. */
    fun proved(end: HintBook.Condition, journal: Journal): Boolean {
        if (end.isEmpty || end.inventoryHas.isNotEmpty() || end.holds.isNotEmpty() || end.lacks.isNotEmpty() || end.vars.isNotEmpty() || end.not.isNotEmpty()) return false
        return (end.visitedRoom?.let { it in journal.visitedRooms } ?: true) &&
            (end.any.isEmpty() || end.any.any { proved(it, journal) }) &&
            end.all.all { proved(it, journal) } &&
            (end.fact?.let { journal.facts[it] == true } ?: true) &&
            (end.branch?.let { b -> HintBook.branchRef(b)?.let { (fork, branch) -> journal.forks[fork]?.branch == branch } ?: false } ?: true)
    }

    /** A save's journal is at or past THE END: it kept the flag holding live, or proves it by
     *  itself. Only while the game's book carries an end flag. */
    fun reached(journal: Journal, book: HintBook): Boolean {
        val end = book.end ?: return false
        return journal.ended == true || proved(end.`when`, journal)
    }
}
