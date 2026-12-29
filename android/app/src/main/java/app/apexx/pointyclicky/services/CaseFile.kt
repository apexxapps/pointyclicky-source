// Twin: CaseFile.swift
package app.apexx.pointyclicky.services

import app.apexx.pointyclicky.hints.AppProof
import app.apexx.pointyclicky.hints.NudgeAI
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveSlot
import app.apexx.pointyclicky.app.AppWork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The case file (26 Dec 2026; his name for it, and never called AI in the app). After the player
 *  writes "Something wrong? Tell us" and taps Send, the server is sent their note and a MANIFEST of the
 *  files that could help: names, dates and sizes only, never a byte of what is in them, and only game
 *  things: each installed game's saves (each one its file, journal and picture), its copy details and
 *  language settings (written out here: `copyText`), ScummVM's own log and settings, and the app's log.
 *  The server (/v1/casefile, server/api/src/casefile.ts) picks the entries that fit the note and says why,
 *  held to this manifest. ReviewSheet then shows YOUR CASE FILE, the picks in plain words (`lines`), and
 *  only Send it uploads them (ProblemReport.send with the files and the server's token). No answer within
 *  `PATIENCE_MS`, or any refusal: null, and the report goes as before, saying nothing. */
object CaseFile {
    enum class Kind(val raw: String) { Save("save"), Copy("copy"), EngineLog("engine-log"), EngineConfig("engine-config"), AppLog("app-log") }

    data class Entry(
        val id: String,
        val kind: Kind,
        val game: Game?,
        val name: String,
        val date: Instant,
        val files: List<ProblemReport.File>,
        /** A save's place among its game's saves, newest first (0 the newest). */
        val rank: Int = 0,
        val slot: Int? = null,
        val type: SaveFiles.Kind? = null,
        /** The app's log has no file: it is the report's `log`; its size is the log's. */
        val logSize: Int = 0,
    ) {
        val size: Int get() = if (kind == Kind.AppLog) logSize else files.sumOf { it.size }
    }

    /** What the server picked: the entries, its one line, and the token the report carries them by. */
    class Picked(val token: String, val reason: String, val entries: List<Entry>) {
        val appLog: Boolean get() = entries.any { it.kind == Kind.AppLog }
        /** Each file once: saves can share one (Steel Sky's index of names, SKY-VM.SAV, goes with every save),
         *  and the server refuses a report that names a file twice. */
        val files: List<ProblemReport.File> get() = entries.flatMap { it.files }.distinctBy { it.name }
    }

    /** The whole ask waits this long, then the report goes as before. */
    const val PATIENCE_MS = 6_000L
    /** A manifest's most entries: the server refuses more (casefile.ts MANIFEST_MAX: change both). */
    const val MANIFEST_MAX = 300
    /** ScummVM's log goes as its end, at most this much. */
    const val ENGINE_LOG_MAX = 1_048_576

    // MARK: The manifest

    /** Every candidate on the device now, at most `MANIFEST_MAX`: the game written about (`about`) first, then
     *  the rest by when they were last played, each with its newest saves (Diagnostics.SAVES_LISTED) and its copy
     *  details; then the engine's log and settings and the app's log. `log`: the report's log as it would go
     *  (its size is the app log's). The library is read here; the files (sizes, the folder walks, the engine
     *  log's tail) off the main thread. */
    suspend fun manifest(library: Library, log: String, about: String?): List<Entry> {
        class Plan(val game: Game, val saves: List<SaveSlot>, val head: List<String>)
        val played = library.games.sortedByDescending { library.lastPlayed(it) ?: Instant.EPOCH }
        val ordered = played.filter { it.id == about } + played.filter { it.id != about }
        val plans = ordered.map { Plan(it, library.saves(it).take(Diagnostics.SAVES_LISTED), copyHead(it, library)) }
        val logSize = log.toByteArray().size
        return withContext(Dispatchers.IO) {
            val out = ArrayList<Entry>()
            fun id() = "f${out.size + 1}"
            val room = MANIFEST_MAX - 3                 // the engine's log and settings, and the app's log, always fit
            for (plan in plans) {
                if (out.size >= room) break
                val game = plan.game
                for ((rank, save) in plan.saves.withIndex()) {
                    if (out.size >= room - 1) break     // its copy details still fit
                    val files = ProblemReport.saveFiles(game, save.slot)
                    val first = files.firstOrNull() ?: continue
                    out += Entry(id(), Kind.Save, game, first.name.substringAfterLast('/'), save.date, files, rank = rank, slot = save.slot, type = save.kind)
                }
                val text = copyText(game, plan.head).toByteArray()
                out += Entry(id(), Kind.Copy, game, "copy.txt", Instant.now(),
                    listOf(ProblemReport.File("games/${game.id}/copy.txt", data = text, size = text.size)))
            }
            val engineLog = File(Paths.appSupport, "scummvm.log")
            tail(engineLog, "engine/scummvm.log")?.let { out += Entry(id(), Kind.EngineLog, null, "scummvm.log", Instant.ofEpochMilli(engineLog.lastModified()), listOf(it)) }
            val ini = File(Paths.appSupport, "scummvm.ini")
            ProblemReport.File.at(ini, "engine/scummvm.ini")?.let { out += Entry(id(), Kind.EngineConfig, null, "scummvm.ini", Instant.ofEpochMilli(ini.lastModified()), listOf(it)) }
            out += Entry(id(), Kind.AppLog, null, "the app's log", Instant.now(), emptyList(), logSize = logSize)
            out
        }
    }

    /** A game's copy details' first lines, from the library: what ScummVM found and the language it plays in here. */
    fun copyHead(game: Game, library: Library): List<String> {
        val copy = library.copy(game)
        return listOf("${game.id} · ${game.title}",
            "copy: " + Diagnostics.copySaid(game, library),
            "engine: ${copy?.engine?.takeIf { it.isNotEmpty() } ?: game.engineID}",
            "language here: ${library.language(game).name}" + (library.startLanguage(game)?.let { " (the start's word: $it)" } ?: ""))
    }

    /** A game's copy details, as the case file sends them: `head` (copyHead), then its folder's files by name
     *  and size (never what is in them). */
    fun copyText(game: Game, head: List<String>): String {
        val lines = ArrayList(head + listOf("", "files in its folder:"))
        val folder = Paths.game(game)
        val base = folder.path + "/"
        for (f in folder.walkTopDown().filter { it.isFile }.take(500)) lines += "  ${f.path.removePrefix(base)} · ${f.length()}"
        return lines.joinToString("\n")
    }

    /** ScummVM's log, or its last `ENGINE_LOG_MAX` bytes when it is longer (the engine's root, release and
     *  debug alike: EngineHost's log path; iOS's debug build keeps it in Documents too). */
    private fun tail(file: File, name: String): ProblemReport.File? {
        val f = ProblemReport.File.at(file, name) ?: return null
        if (f.size <= ENGINE_LOG_MAX) return f
        val data = runCatching {
            RandomAccessFile(file, "r").use { r -> r.seek(r.length() - ENGINE_LOG_MAX); ByteArray(ENGINE_LOG_MAX).also { r.readFully(it) } }
        }.getOrNull() ?: return f
        return ProblemReport.File(name, data = data, size = data.size)
    }

    // MARK: Asking

    /** The server's picks for `note`, or null (no answer in time, a refusal, nothing picked). Never mind while
     *  it waits cancels the caller, which ends this too. */
    suspend fun ask(note: String, game: String?, library: Library, log: String): Picked? {
        val entries = manifest(library, log, game)
        val body = JSONObject().put("note", note).put("manifest", JSONArray(entries.map { e ->
            JSONObject().put("id", e.id).put("kind", e.kind.raw).put("name", e.name).put("date", e.date.toString()).put("size", e.size)
                .put("paths", JSONArray(e.files.map { it.name })).apply {
                    e.game?.let { put("game", it.id) }
                    e.slot?.let { put("slot", it) }
                    e.type?.let { put("type", SaveFiles.label(it).lowercase()) }
                }
        }))
        game?.let { body.put("game", it) }
        // The send runs on its own (a connection mid-read can't be stopped at once); only its answer is waited
        // for, up to the patience, as iOS's task group races it against a sleep. Never mind stops the wait at once.
        val reply = CompletableDeferred<Answer?>()
        val sending = AppWork.launch("case file ask") { reply.complete(send(body.toString().toByteArray(), game)) }
        val answer = try {
            withTimeoutOrNull(PATIENCE_MS) { reply.await() }
        } catch (e: CancellationException) {
            AppLog.note("case file: Never mind; nothing goes")
            throw e
        } finally { sending.cancel() }
        if (answer == null) { AppLog.note("case file: no answer; the report goes as before"); return null }
        val byId = entries.associateBy { it.id }
        val picked = answer.picks.mapNotNull { byId[it] }
        if (picked.isEmpty()) return null
        AppLog.note("case file: ${picked.size} of ${entries.size} picked")
        return Picked(answer.token, answer.reason, picked)
    }

    private class Answer(val token: String, val picks: List<String>, val reason: String)

    private suspend fun send(payload: ByteArray, game: String?): Answer? = try {
        val sent = NudgeAI().send(payload, game ?: "", path = "v1/casefile", askStore = false)
        if (sent.headers["X-PC-Reattest"] == "1" || sent.code == 401) AppProof.forget()
        val json = runCatching { JSONObject(String(sent.body)) }.getOrElse { JSONObject() }
        val token = json.optString("token")
        val picks = json.optJSONArray("picks")
        if (sent.code != 200 || token.isEmpty() || picks == null) {
            AppLog.note("case file: server ${sent.code} ${json.optString("reason").ifEmpty { "-" }}")
            null
        } else Answer(token, (0 until picks.length()).map { picks.optString(it) }, json.optString("reason"))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    // MARK: Saying it

    /** The case file in plain words, a line a thing (through the copy editor, 26 Dec 2026); the app's log
     *  left out when it goes anyway (`withLog`). Empty: nothing more than the report would carry. */
    fun lines(p: Picked, withLog: Boolean): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (e in p.entries) {
            when (e.kind) {
                Kind.Save -> {
                    val g = e.game ?: continue
                    if (!seen.add(g.id)) continue
                    val saves = p.entries.filter { it.kind == Kind.Save && it.game?.id == g.id }
                    val newest = saves.map { it.rank }.toSet() == (0 until saves.size).toSet()
                    out += Words.saves(saves.size, g.shortTitle, newest, saves[0].date)
                }
                Kind.Copy -> e.game?.let { out += Words.copy(it.shortTitle) }
                Kind.EngineLog -> out += Words.ENGINE_LOG
                Kind.EngineConfig -> out += Words.ENGINE_CONFIG
                Kind.AppLog -> if (!withLog) out += Words.APP_LOG
            }
        }
        return out
    }

    /** All it adds, said: "1.2 MB in all". */
    fun total(p: Picked, withLog: Boolean): String {
        val log = if (withLog) 0 else p.entries.filter { it.kind == Kind.AppLog }.sumOf { it.size }
        return Words.total(Diagnostics.bytes((p.files.sumOf { it.size } + log).toLong()))
    }

    /** Each file and its size, for THE FILES. */
    fun fileLines(p: Picked, withLog: Boolean): List<String> =
        p.files.map { "${it.name} · ${Diagnostics.bytes(it.size.toLong())}" } + (if (p.appLog && !withLog) listOf(Words.APP_LOG) else emptyList())

    /** The words (through the copy editor, 26 Dec 2026). */
    object Words {
        const val TITLE = "Your case file"
        const val INTRO = "To look into this, we'd like to add:"
        fun saves(n: Int, game: String, newest: Boolean, date: Instant): String = when {
            n == 1 && newest -> "Your newest $game save"
            newest -> "Your $n newest $game saves"
            n == 1 -> "A $game save from ${DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()).format(date.atZone(ZoneId.systemDefault()))}"
            else -> "$n of your $game saves"
        }
        fun copy(game: String) = "Your copy of $game: its details and language settings"
        const val ENGINE_LOG = "The game engine's log"
        const val ENGINE_CONFIG = "The game engine's settings"
        const val APP_LOG = "The app's log"
        fun total(size: String) = "$size in all"
        const val REVEAL = "THE FILES"
        const val REVEAL_NOTE = "See each file and its size"
        const val SEND_IT = "Send it"
        const val JUST_NOTE = "Just the note"
        const val KEPT = "We keep them with your report for ${ProblemReport.KEPT_DAYS} days. We use them only to fix the problem."
    }
}
