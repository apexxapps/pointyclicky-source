// Twin: ProblemReport.swift
package app.apexx.pointyclicky.services

import android.os.Build
import android.os.LocaleList
import android.util.Base64
import app.apexx.pointyclicky.hints.AppProof
import app.apexx.pointyclicky.hints.NudgeAI
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SkyIndex
import org.json.JSONArray
import org.json.JSONObject

/** Setup's "Something wrong? Tell us" with its log ticked (ReviewSheet; 24 Dec 2026): the
 *  player's line, the phone's state and how recent runs ended (Diagnostics, 26 Dec 2026), and the
 *  app's own recent lines (AppLog, scrubbed), sent only when they tap Send,
 *  with "What's sent" a tap away showing every word of it. The server (/v1/feedback with a `log`) keeps it and tells us through the
 *  feedback alert; the reference code it answers with is the player's to quote. A report can
 *  carry files (File): the crash catch's save (CrashCatch) and the case file's (CaseFile). */
object ProblemReport {
    /** What's sent stays under this (the server keeps up to 256 KB from the server of 26 Dec 2026, 64 KB
     *  before it, keeping the end: so this app needs that server live first). The head and the
     *  diagnostics are always kept; the lines get what's left, the newest winning. */
    const val MAX_BYTES = 120_000

    /** The headings of What's sent, after its first facts (the player reads them there). */
    object Section {
        const val DEVICE = "This device right now"
        const val ENDS = "The last few times the app closed"
        const val NO_ENDS = "Nothing to report. Each time, the app closed as it should."
        const val LOG = "The app's log"
    }

    /** Exactly what goes besides the player's own line: a few facts about the app and phone, the
     *  device now and the games played last (Diagnostics.state), how recent runs ended
     *  (Diagnostics.Ends), then the kept lines, newest last. Scrubbed as the lines are. `head` and
     *  `state`: those facts (the tests give their own). */
    fun sent(lines: List<String> = AppLog.lines(), head: List<String> = head(), state: List<String> = Diagnostics.state(Library.shared),
             ends: List<String> = Diagnostics.Ends.shared.lines()): String {
        val top = AppLog.scrubbed(head + listOf("", "== ${Section.DEVICE} ==") + state + listOf("", "== ${Section.ENDS} ==") +
            ends.ifEmpty { listOf(Section.NO_ENDS) } + listOf("", "== ${Section.LOG} =="))
        var budget = MAX_BYTES - top.joinToString("\n").toByteArray().size - 1
        val kept = ArrayList<String>()
        for (line in lines.asReversed()) {
            budget -= line.toByteArray().size + 1
            if (budget < 0) break
            kept += line
        }
        return (top + kept.asReversed()).joinToString("\n")
    }

    /** The app, the phone's Android and model (never its name), its language, and GOG. */
    private fun head(): List<String> = listOf(
        "PointyClicky ${AppLinks.version} (${AppLinks.build})",
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL} · ${LocaleList.getDefault()[0]?.toLanguageTag() ?: "-"}",
        "GOG: ${if (GOGAccount.connected) "connected" else "not connected"}",
    )

    // MARK: Files

    /** A report's files stay under this, all together (the server's REPORT_FILES_MAX, report.ts: change both). */
    const val FILES_MAX = 8 * 1_048_576
    /** A save's picture goes only when it is small: a game screen is a few tens of KB. */
    const val PICTURE_MAX = 512 * 1024

    /** One file a report carries, by the name the server keeps it under (report.ts allowedPath: a game's
     *  games/<id>/Saves/… and Journal/…, its copy.txt, engine/scummvm.log and .ini), read as it is sent:
     *  from a file on the device (`file`) or bytes made here (`data`). */
    class File(val name: String, val file: java.io.File? = null, val data: ByteArray? = null, val size: Int) {
        val bytes: ByteArray? get() = data ?: file?.let { runCatching { it.readBytes() }.getOrNull() }

        companion object {
            /** A file on the device, if it is there. */
            fun at(file: java.io.File, name: String): File? = if (file.isFile) File(name, file = file, size = file.length().toInt()) else null
        }
    }

    /** One save's files (26 Dec 2026: a player's King's Quest VII save closed the app on Android
     *  and only he had it; a save lives where no file manager reaches): the save the engine wrote, its
     *  journal, and its picture if small (and Steel Sky's index of names, which its saves need), as
     *  SaveFiles.bundle names them. Empty with no save file in that slot. */
    fun saveFiles(game: Game, slot: Int): List<File> {
        val file = SaveFiles.files(game)[slot] ?: return emptyList()
        val root = Paths.root(game)
        val names = SaveFiles.bundle(Paths.SAVES_FOLDER + "/" + file.name, slot, game.id).toMutableList()
        if (game.id == "sky") names += Paths.SAVES_FOLDER + "/" + SkyIndex.FILE
        val files = names.mapNotNull { name ->
            val f = File.at(java.io.File(root, name), "games/${game.id}/$name") ?: return@mapNotNull null
            if (name.endsWith(".png") && f.size > PICTURE_MAX) null else f
        }
        return if (files.firstOrNull()?.name == "games/${game.id}/${names[0]}") files else emptyList()
    }

    // MARK: Sending

    /** Why a report didn't get there: `TooBig` when its files are more than the server takes. */
    enum class Failure { Failed, TooBig }
    /** The reference code, or why it didn't get there (Swift's Result). */
    sealed class Outcome {
        data class Sent(val code: String) : Outcome()
        data class NotSent(val why: Failure) : Outcome()
    }

    /** A report, its files and its case file are kept this many days (the server's REPORT_KEPT_DAYS,
     *  report.ts, and the site's privacy page, site/build.py: change all together). */
    const val KEPT_DAYS = 180

    /** Sending a report, said the same way wherever one goes (ReviewSheet, CrashAskCard). */
    object Words {
        const val SENDING = "Sending"
        /** Each place adds what to do next. */
        const val COULDNT_SEND = "Couldn't send it."
    }

    /** Sends the player's note, `sent` (what "What's sent" showed them, word for word; empty when the log
     *  is unticked), `about` (the game whose page it came from, or the crash's), `files` and `extra` (the
     *  crash catch's `crash`, the case file's `case`); the reference code, or why it didn't get there.
     *  A report with files goes proven, as the case file's ask does (NudgeAI.send: the Keystore key, or a
     *  purchase standing in): the server takes the crash catch's files from nobody else. */
    suspend fun send(note: String, sent: String, about: String? = null, files: List<File> = emptyList(), extra: Map<String, Any> = emptyMap()): Outcome {
        val body = JSONObject().put("install", Usage.install).put("stars", 0).put("note", note)
            .put("version", AppLinks.versionSaid).put("platform", "android").put("log", sent)
        about?.let { body.put("about", it) }
        for ((k, v) in extra) body.put(k, v)
        // The reply address is the review sheet's, one remembered value (ReviewAsk.email).
        ReviewAsk.replyTo?.let { body.put("email", it) }
        if (files.isNotEmpty()) {
            if (files.sumOf { it.size.toLong() } > FILES_MAX) return Outcome.NotSent(Failure.TooBig)
            val out = JSONArray()
            for (file in files) {
                val data = file.bytes ?: return Outcome.NotSent(Failure.Failed)
                out.put(JSONObject().put("name", file.name).put("data", Base64.encodeToString(data, Base64.NO_WRAP)))
            }
            body.put("files", out)
        }
        // Files are up to 8 MB: a slow connection gets its time.
        val reply: Pair<ByteArray, Int> = (if (files.isEmpty()) Http.post("v1/feedback", body, timeoutSeconds = 20)?.let { it.body to it.status }
            else runCatching { proven(body.toString().toByteArray(), about ?: "") }.getOrNull()) ?: return Outcome.NotSent(Failure.Failed)
        if (reply.second == 413) return Outcome.NotSent(Failure.TooBig)
        if (reply.second != 200) return Outcome.NotSent(Failure.Failed)
        val code = runCatching { JSONObject(String(reply.first)).optString("code") }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: return Outcome.NotSent(Failure.Failed)
        AppLog.note("report", "sent $code${if (files.isEmpty()) "" else " with ${files.size} files"}")
        return Outcome.Sent(code)
    }

    /** A report with files, proven; a refused key is forgotten for a fresh one next time (as CaseFile.send). */
    private suspend fun proven(payload: ByteArray, game: String): Pair<ByteArray, Int> {
        val sent = NudgeAI().send(payload, game, path = "v1/feedback", timeoutSeconds = 120, askStore = false)
        if (sent.headers["X-PC-Reattest"] == "1" || sent.code == 401) AppProof.forget()
        return sent.body to sent.code
    }
}
