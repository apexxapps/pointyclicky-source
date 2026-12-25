// Twin: Recap.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.components.AnswerSource
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.Paths
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** THE STORY SO FAR (1.8.0, Simon 18-19 Dec 2026): a few lines in the game's own tone on what has
 *  happened so far in this playthrough and where the player is, for anyone coming back to a game.
 *  Free for every player. Mostly stored: the book carries a story every few steps, written ahead and
 *  checked (walkthroughs/STORY.md), shown at once for nothing when the playthrough has followed the
 *  book. Otherwise (another language, its own order, a game with no stories) NudgeAI writes it live,
 *  when the player asks (after a while away it is offered, never awaited), by the recap's own rules
 *  (server/api/src/recap.ts), from the save's own journal: with a walkthrough, its finished steps'
 *  story lines; without, the rooms and things the journal saw. It only ever sees what's done, so it
 *  can't spoil ahead. A live one is kept on this phone by the progress it was told from, so the same
 *  progress is never paid for twice. Nothing to tell, or no answer: no recap, the game simply opens.
 *  After a while away it opens by itself only when its words are here already; one still to be
 *  written is offered, and written if the player asks. */
object Recap {
    /** How far back from the furthest step done a stored story may be (walkthroughs/engine/stories.py `EVERY`). */
    const val REACH = 5
    /** Away this long, a Continue opens on the story so far, or offers it (the pause menu has it any time). */
    const val AWAY_MS = 2L * 24 * 3600 * 1000

    /** What there is to tell: the words already (stored in the book, or kept on this phone), or what
     *  NudgeAI would write them from, which is only ever sent when the player asks (19 Dec 2026). */
    sealed class Found {
        data class Words(val text: String, val source: AnswerSource) : Found()
        data class Unwritten(val asking: Asking) : Found()
    }
    /** `source`: what it will have had behind it, the walkthrough or the save alone. */
    class Asking internal constructor(internal val payload: ByteArray, internal val key: String, val source: AnswerSource)

    /** The story so far for a save's journal, without asking the server. Null when there's nothing to tell.
     *  `given`: play's own matcher, reading this journal already (the pause menu's ask); else one is made for it (a save's). */
    fun find(game: Game, journal: Journal, nudgeAI: NudgeAI, given: HintMatcher? = null): Found? {
        val english = nudgeAI.language == GameLanguage.english
        val matcher = given ?: HintBook.load(game.id)?.let { HintMatcher(it, Recorder.reading(game.id, journal), otherLanguage = !english) }
        if (english) matcher?.storedStory(REACH)?.let { return Found.Words(it, AnswerSource.Written) }
        val told = told(game, journal, matcher, otherLanguage = !english) ?: return null
        val body = JSONObject().put("game", game.id).put("voice", told.first).put("context", told.second)
        if (!english) body.put("language", nudgeAI.language.code)
        // Kept by progress and the room it's in, not by every word of the journal (what was last heard changes every session).
        val progress = listOf(game.id, nudgeAI.language.code, journal.lastRoom.toString()) + (matcher?.finished?.map { it.id }
            ?: (journal.everHeld + journal.roomNames.values.mapNotNull(SaveStory::readableRoom).toSet().sorted()))
        val key = MessageDigest.getInstance("SHA-256").digest(progress.joinToString("\u001f").toByteArray())
            .joinToString("") { "%02x".format(it) }
        val source = if (matcher == null) AnswerSource.Least else AnswerSource.Live
        Kept.text(key)?.let { return Found.Words(it, source) }
        return Found.Unwritten(Asking(body.toString().toByteArray(), key, source))
    }

    /** NudgeAI writes it, and it's kept. Null when no answer came. */
    suspend fun write(asking: Asking, game: Game, nudgeAI: NudgeAI): String? = try {
        val sent = nudgeAI.send(asking.payload, game.id, path = "v1/recap")
        if (sent.headers["X-PC-Reattest"] == "1" || sent.code == 401) AppProof.forget()
        val json = runCatching { JSONObject(String(sent.body)) }.getOrElse { JSONObject() }
        val text = json.optString("text")
        if (sent.code != 200 || text.isEmpty()) {
            AppLog.note("recap", "server ${sent.code} ${json.optString("reason").ifEmpty { "-" }}")
            null
        } else {
            Kept.keep(text, asking.key)
            text
        }
    } catch (e: Exception) {
        AppLog.note("recap", "$e")
        null
    }

    /** What the recap is told: the game's voice, and the journal written out (SO FAR, NOW, UP NEXT).
     *  Null when the journal has nothing to tell yet. */
    fun told(game: Game, journal: Journal, matcher: HintMatcher?, otherLanguage: Boolean): Pair<String, String>? {
        // A copy in another language: the game's own words, with its accented letters put right.
        val own: (String) -> String = if (otherLanguage) GameLanguage::readable else { it -> it }
        val now = StringBuilder()
        SaveStory.of(game.id, journal).placeLine?.let { now.append("Where: $it\n") }
        now.append("Carrying: " + (if (journal.inventory.isEmpty()) "nothing" else journal.inventory.joinToString(", ", transform = own)) + "\n")
        if (journal.lines.isNotEmpty()) now.append("Recently heard: " + journal.lines.takeLast(6).joinToString(" / ", transform = own) + "\n")
        val tried = journal.tried.takeLast(5).map { own(it.sentence) }
        if (tried.isNotEmpty()) now.append("Recently pointed at (not necessarily done): " + tried.joinToString("; ") + "\n")

        if (matcher != null) {
            val done = matcher.finished
            if (done.isEmpty()) return null
            val s = StringBuilder("GAME: ${game.title}\n\nSO FAR (oldest first)\n")
            if (done.size > 14) s.append("- (${done.size - 14} earlier puzzles)\n")
            for (step in done.takeLast(14)) s.append("- ${step.doneLine ?: step.goal}\n")
            matcher.currentChapter?.title?.let { s.append("\nChapter now: $it\n") }
            s.append("\nNOW\n").append(now)
            // The open puzzles by their spoiler-free titles only: what they were in the middle of, never how.
            val next = matcher.open.mapNotNull { it.title }.take(3)
            if (next.isNotEmpty()) s.append("\nUP NEXT (titles only)\n" + next.joinToString("") { "- $it\n" })
            return matcher.book.voice to s.toString()
        }
        // No walkthrough: the rooms and things the journal saw.
        val rooms = journal.roomNames.values.mapNotNull(SaveStory::readableRoom)
        if (journal.everHeld.isEmpty() && rooms.isEmpty() && journal.lines.isEmpty()) return null
        val s = StringBuilder("GAME: ${game.title}\n\nSO FAR\n")
        if (rooms.isNotEmpty()) s.append("Places seen: " + rooms.toSet().sorted().take(20).joinToString(", ") + "\n")
        if (journal.everHeld.isNotEmpty()) s.append("Picked up along the way, in order: " + journal.everHeld.takeLast(20).joinToString(", ", transform = own) + "\n")
        s.append("\nNOW\n").append(now)
        return "${game.title}, in its own tone and humour as you know it." to s.toString()
    }

    /** Recaps already written, by what they were told from: the newest 60, in the caches (losing them costs a recap, nothing more). */
    private object Kept {
        private val file: File get() = File(Paths.caches, "recaps.json")
        private fun all(): List<Pair<String, String>> = runCatching {
            val a = JSONArray(file.readText())
            (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("key") to o.getString("text") } }
        }.getOrDefault(emptyList())
        fun text(key: String): String? = all().firstOrNull { it.first == key }?.second
        fun keep(text: String, key: String) {
            val entries = listOf(key to text) + all().filter { it.first != key }
            val a = JSONArray(entries.take(60).map { JSONObject().put("key", it.first).put("text", it.second) })
            Paths.writeAtomically(file, a.toString().toByteArray())
        }
    }
}
