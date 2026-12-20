// Twin: SaveStory.swift, Progress.swift, RoomMap.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.models.Json
import app.apexx.pointyclicky.models.arr
import app.apexx.pointyclicky.models.bool
import app.apexx.pointyclicky.models.dbl
import app.apexx.pointyclicky.models.obj
import app.apexx.pointyclicky.models.str
import org.json.JSONObject

/** A save's story, for its card: how far through, the chapter and the place, the line of the
 *  latest step done, and how far into its run it was made. Read from the journal copied beside the
 *  save, scored against the book (or room map) on this device. Kept on the SaveSlot in
 *  library.json as a cache: every field is optional. */
data class SaveStory(
    val progress: Double? = null,      // how far, 0...1
    val walkthrough: Boolean? = null,  // scored against a walkthrough: the card's "% COMPLETE" is shown only then
    val chapter: String? = null,       // the latest done step's chapter title
    val place: String? = null,         // where the player was
    val line: String? = null,          // the latest done step's done_line, or "Latest: <its title>"
    val run: Double? = null,           // its playthrough's clock when it was made; null: not known
    val seam: Boolean? = null,         // the place kept before a rewind (Journal.seam): Rewind's "Before you went back"
    val ended: Boolean? = null,        // its own journal is at or past THE END (Completion.reached): the game completed in hindsight
) {
    /** "Part I: The Largo Embargo · Woodtick", whichever there is. */
    val placeLine: String?
        get() {
            // A place the chapter already names ("Bumpusville · Bumpusville") is said once.
            val p = place?.takeIf { chapter?.contains(it, ignoreCase = true) != true }
            val parts = listOfNotNull(chapter, p).filter { it.isNotEmpty() }
            return if (parts.isEmpty()) null else parts.joinToString(" · ")
        }

    fun encode(): JSONObject = JSONObject().apply {
        progress?.let { put("progress", it) }; walkthrough?.let { put("walkthrough", it) }
        chapter?.let { put("chapter", it) }; place?.let { put("place", it) }; line?.let { put("line", it) }; run?.let { put("run", it) }
        seam?.let { put("seam", it) }
        ended?.let { put("ended", it) }
    }

    companion object {
        fun decode(o: JSONObject) = SaveStory(o.dbl("progress"), o.bool("walkthrough"), o.str("chapter"), o.str("place"), o.str("line"), o.dbl("run"), o.bool("seam"), o.bool("ended"))

        /** The one reader of a save's journal: told as a story, its progress with it. */
        fun of(gameID: String, journal: Journal): SaveStory = told(gameID, journal).first

        /** The story, and whether the journal is at or past THE END (Completion.reached, as
         *  readInHindsight answers it: one read of the fact for the story and its stamp). */
        private fun told(gameID: String, journal: Journal): Pair<SaveStory, Boolean> {
            val book = HintBook.load(gameID)
                ?: return SaveStory(run = journal.run, progress = Progress.of(gameID, journal), place = engineName(journal)) to false
            val matcher = HintMatcher(book, Recorder.reading(gameID, journal))
            // A journal at or past THE END: its last step done by the same rule (the full bar).
            val reached = matcher.readInHindsight()
            val finished = matcher.finished
            // The latest step done: the one the journal saw ticked last; else the furthest done.
            val latest = matcher.journal.latest?.let { id -> finished.firstOrNull { it.id == id } } ?: finished.lastOrNull()
            val chapter = if (latest != null) book.chapters.firstOrNull { it.id == latest.chapter }?.title else book.chapters.firstOrNull()?.title
            val line = latest?.let { it.doneLine ?: "Latest: ${it.title ?: it.goal}" }
            // The room the player stood in, if the book knows it; else the latest step's place.
            val here = book.steps.firstOrNull { journal.lastRoom in it.where.rooms }?.let(matcher::place)
            val place = (here ?: latest?.let(matcher::place))?.let(::capitalised)
            return SaveStory(matcher.progress, true, chapter, place, line, journal.run) to reached
        }

        /** A save's story, from the journal copied beside it. Null when there's no journal,
         *  except an autosave, told from the live journal (the autosave is where play stopped). */
        fun of(gameID: String, slot: Int, isAutosave: Boolean): SaveStory? {
            Journal.load(gameID, slot)?.let { j ->
                // Only a save's own journal judges THE END (never the live one an autosave is told from).
                val (story, reached) = told(gameID, j)
                return story.copy(seam = j.seam, ended = if (reached) true else null)
            }
            return if (isAutosave) of(gameID, Journal.load(gameID)) else null
        }

        /** A game with no walkthrough: the engine's own name for the room, when it has a readable one. */
        private fun engineName(journal: Journal): String? {
            if (journal.lastRoom < 0) return null
            val raw = journal.roomNames[journal.lastRoom.toString()] ?: return null
            return readableRoom(raw)?.let(::capitalised)
        }

        /** An engine's room name as words, if it is one ("wood-street": "wood street"; "room 12" is no name). The recap's too. */
        fun readableRoom(raw: String): String? {
            val name = raw.replace(Regex("[-_]+"), " ").trim()
            return if (name.length > 2 && name.any { it.isLetter() }) name else null
        }

        private fun capitalised(s: String) = s.take(1).uppercase() + s.drop(1)
    }
}

/** How far a playthrough is, read from its journal: by the walkthrough's steps where the game has
 *  one (finer), else by its room map. Null when there's nothing to measure against yet. */
object Progress {
    fun of(gameID: String, journal: Journal): Double? {
        HintBook.load(gameID)?.let {
            val matcher = HintMatcher(it, Recorder.reading(gameID, journal))
            matcher.readInHindsight()     // as a save's (SaveStory): at or past THE END, its last step is done
            return matcher.progress
        }
        return Shelves.map(gameID)?.progress(journal.visitedRooms)
    }

    /** Whether this game's progress can be measured at all, for "No progress tracking yet". */
    fun tracked(gameID: String): Boolean = gameID in Shelves.books.available || gameID in Shelves.maps.available
}

/** A game's room map, from the server (content/maps/<game>.json): which of its rooms count
 *  towards finishing it. Reaching an `end` room is finishing. */
data class RoomMap(val game: String, val total: Int, val skip: List<Int>, val end: List<Int>, val paths: Map<String, List<Int>>?) {
    /** How far through, from the rooms a playthrough has visited: the route it's furthest along.
     *  Only an ending room makes it whole. */
    fun progress(visited: Set<Int>): Double {
        if (visited.any { it in end }) return 1.0
        val common = skip.toSet()
        val routes = paths?.values?.map { common + it } ?: listOf(common)
        val best = routes.maxOfOrNull { skipped ->
            val counted = total - skipped.size
            if (counted > 0) (visited - skipped).size.toDouble() / counted else 0.0
        } ?: 0.0
        return minOf(best, 0.99)
    }

    companion object {
        fun decode(o: JSONObject) = RoomMap(
            o.getString("game"), o.getInt("total"), Json.ints(o.getJSONArray("skip")), Json.ints(o.getJSONArray("end")),
            o.obj("paths")?.let { p -> p.keys().asSequence().associateWith { Json.ints(p.getJSONObject(it).arr("skip")) } },
        )
    }
}
