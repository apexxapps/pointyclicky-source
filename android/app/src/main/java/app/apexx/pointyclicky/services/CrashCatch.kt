// Twin: CrashCatch.swift
package app.apexx.pointyclicky.services

import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.util.UUID

/** The crash catch (26 Dec 2026: "ask only when a save breaks"). A player's King's Quest VII
 *  save closed the app as it loaded, and only he had it. So every load of a save (Continue, a
 *  quickload, a rewind, a game that boots straight into its save) writes a small marker first: the
 *  game, the slot, the save's file, how it was loaded and when. Once the game has run a few seconds
 *  after the load (`SETTLE_MS`, in the game's own running time: PlaySession), or the player holds the
 *  game after a load that took (a pause, THE STORY SO FAR, leaving the app: the engine ran the load
 *  fine), or the load is refused, or the play screen goes, the marker goes. A run that ended with the
 *  app away (LastSession) is never asked about: Android ended it in the background, it didn't die
 *  loading. Still there at the next launch, the app died loading that save: it is kept as the ask
 *  (`pending`), and Home asks once, plainly, whether to send that save to us (CrashAskCard). Send or
 *  No thanks, the ask goes. A marker older than `FRESH_MS` is never asked about. Send puts it in the
 *  outbox (27 Dec 2026: "it goes in a queue and sends when it can, that's it"): tried there
 *  and then, and again each launch and each time the app comes to the front until it gets there.
 *  Three small files of their own in the app's storage, written whole each time; this phone's own,
 *  never carried to a new one (the backup agent doesn't name them: DECISIONS.md, 27 Dec 2026). */
object CrashCatch {
    /** How the save was being loaded, said in the report. */
    enum class How(val raw: String) {
        Continue("continue"), Load("load"), Rewind("rewind");
        companion object { fun of(s: String?): How? = entries.firstOrNull { it.raw == s } }
    }

    data class Marker(
        /** This load's own name: a marker is cleared only by the load that wrote it. */
        val id: String = UUID.randomUUID().toString().uppercase(),
        val game: String,
        val slot: Int,
        /** The save's file as the engine named it (in the game's Saves folder). */
        val file: String,
        val how: How,
        /** When the load began (epoch ms). */
        val began: Long,
    ) {
        fun json(): JSONObject = JSONObject().put("id", id).put("game", game).put("slot", slot).put("file", file).put("how", how.raw).put("began", began)
        companion object {
            fun of(o: JSONObject?): Marker? = o?.let { runCatching {
                Marker(it.getString("id"), it.getString("game"), it.getInt("slot"), it.getString("file"), How.of(it.getString("how"))!!, it.getLong("began"))
            }.getOrNull() }
        }
    }

    /** The game runs this long after a load before the load counts as done. */
    const val SETTLE_MS = 5_000L
    /** When a load that took is over (PlaySession.settle, asked each quarter second): the game has run
     *  `SETTLE_MS` since, or the player has held it (a pause, THE STORY SO FAR, leaving the app): the engine
     *  ran the load, and a marker kept past that would ask falsely once Android ends the app. A hold already
     *  there as the load took (a game that booted into its save as the app was left) proves nothing yet:
     *  that one waits until the game has run first. A crash in the load itself never gets here. */
    class Settling(heldAsItTook: Boolean) {
        /** Let go since the load took: a hold from here is the player's. */
        private var letGo = !heldAsItTook
        /** `ranMs`: the game's own running time since the load took. */
        fun done(held: Boolean, ranMs: Long): Boolean {
            if (ranMs >= SETTLE_MS || (letGo && held)) return true
            letGo = letGo || !held
            return false
        }
    }

    /** A marker older than this is never asked about. */
    const val FRESH_MS = 7 * 86_400_000L

    private val file: File get() = File(Paths.appSupport, "crash-catch.json")
    private val pendingFile: File get() = File(Paths.appSupport, "crash-catch-ask.json")
    /** The saves the player said Send to, until each gets there. */
    private val outboxFile: File get() = File(Paths.appSupport, "crash-catch-send.json")

    // MARK: Loading

    /** A load of `slot` begins: the marker, returned to be cleared by. Null with no save file in that slot. */
    fun loading(game: Game, slot: Int, how: How): Marker? {
        val save = SaveFiles.files(game)[slot] ?: return null
        val m = Marker(game = game.id, slot = slot, file = save.name, how = how, began = System.currentTimeMillis())
        write(m, file)
        return m
    }

    /** The marker now, if it is `game`'s load of `slot` (a game that booted into its save wrote it as it started). */
    fun current(game: Game, slot: Int): Marker? = read(file)?.takeIf { it.game == game.id && it.slot == slot }

    /** That load is over (it ran, or it was refused): its marker goes, never a newer one's. */
    fun clear(m: Marker) { if (read(file)?.id == m.id) file.delete() }

    /** The play screen went (PlayHost.dismiss): no load is under way. */
    fun left() { file.delete() }

    // MARK: At launch

    /** At launch (Diagnostics.start), before any game: a marker still there was a load the app died in,
     *  unless the last run ended with the app away (`lastRun`, LastSession's marker: Android ended it in
     *  the background). A fresh one becomes the ask; the marker goes either way. */
    fun atLaunch(lastRun: LastSession.Marker?, now: Long = System.currentTimeMillis()) {
        val m = read(file) ?: return
        file.delete()
        if (lastRun?.away != null) AppLog.note("crash catch: the last run ended away from the app while ${m.game} save ${m.slot} was loading; not asked")
        else AppLog.note("crash catch: the last run ended while loading ${m.game} save ${m.slot} (${m.how.raw}, ${Diagnostics.stamp(m.began)})")
        if (asks(m, lastRun, now)) write(m, pendingFile)
    }

    /** Whether a marker found at launch becomes the ask: fresh, and the last run not ended away. Pure, for JUnit. */
    fun asks(m: Marker, lastRun: LastSession.Marker?, now: Long = System.currentTimeMillis()): Boolean =
        lastRun?.away == null && now - m.began < FRESH_MS

    /** The ask still to be made, if its save is still on the device and it is fresh. */
    fun pending(now: Long = System.currentTimeMillis()): Pair<Marker, Game>? {
        val m = read(pendingFile) ?: return null
        val game = Catalog.game(m.game)
        if (now - m.began >= FRESH_MS || game == null || SaveFiles.files(game)[m.slot]?.name != m.file) { answered(); return null }
        return m to game
    }

    /** The ask was answered, either way: never made again. */
    fun answered() { pendingFile.delete() }

    /** Dev (a debug build's DevArgs only): `-crash-ask <game>`: an ask for that game's newest save, as if the last run died loading it. */
    fun fake(game: Game, library: Library) {
        val slot = library.newestSlot(game) ?: return
        val save = SaveFiles.files(game)[slot] ?: return
        write(Marker(game = game.id, slot = slot, file = save.name, how = How.Continue, began = System.currentTimeMillis()), pendingFile)
    }

    // MARK: Sending

    /** Send: the ask is answered and its save joins the outbox, then the outbox is tried. True if it got there. */
    suspend fun send(m: Marker, library: Library): Boolean {
        writeOutbox(readOutbox().filter { it.id != m.id } + m)
        answered()
        flush(library)
        return readOutbox().none { it.id == m.id }
    }

    /** On the main thread only (its callers are the screens' and the launch's work), as iOS's main actor. */
    private var flushing = false

    /** The outbox tried, oldest first (at launch, each time the app comes to the front, and at Send); a
     *  save that gets there leaves it, the rest wait for the next try. Each is a problem report with the
     *  save's files (the save, its journal, its picture), the app's log as What's sent would show it, and
     *  the marker's facts; a save that's gone, or too big to send, goes as the note alone. */
    suspend fun flush(library: Library) {
        if (flushing) return
        flushing = true
        try {
            for (m in readOutbox()) {
                if (!deliver(m, library)) {
                    AppLog.note("crash catch: ${m.game} save ${m.slot} waits to be sent")
                    return
                }
                writeOutbox(readOutbox().filter { it.id != m.id })
            }
        } finally { flushing = false }
    }

    private suspend fun deliver(m: Marker, library: Library): Boolean {
        val files = Catalog.game(m.game)?.let { ProblemReport.saveFiles(it, m.slot) } ?: emptyList()
        val crash = JSONObject().put("game", m.game).put("slot", m.slot).put("how", m.how.raw).put("at", Instant.ofEpochMilli(m.began).toString())
        val note = "The crash catch: the app stopped while loading this save (${m.how.raw}, ${m.file})."
        val sent = ProblemReport.sent(state = Diagnostics.state(library))   // the log as What's sent would show it
        var outcome = ProblemReport.send(note, sent, about = m.game, files = files, extra = mapOf("crash" to crash))
        if (outcome == ProblemReport.Outcome.NotSent(ProblemReport.Failure.TooBig))
            outcome = ProblemReport.send("$note Its files were too big to send.", sent, about = m.game, extra = mapOf("crash" to crash))
        return outcome is ProblemReport.Outcome.Sent
    }

    private fun readOutbox(): List<Marker> = runCatching {
        val a = JSONArray(outboxFile.readText())
        (0 until a.length()).mapNotNull { Marker.of(a.optJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun writeOutbox(ms: List<Marker>) {
        if (ms.isEmpty()) { outboxFile.delete(); return }
        whole(outboxFile, JSONArray(ms.map { it.json() }).toString())
    }

    // MARK: Files

    private fun read(f: File): Marker? = runCatching { Marker.of(JSONObject(f.readText())) }.getOrNull()

    private fun write(m: Marker, f: File) = whole(f, m.json().toString())

    /** Written whole: a temporary file beside it, then renamed over it. */
    private fun whole(f: File, text: String) {
        runCatching { f.parentFile?.mkdirs(); val t = File(f.parentFile, f.name + ".tmp"); t.writeText(text); t.renameTo(f) }
    }
}
