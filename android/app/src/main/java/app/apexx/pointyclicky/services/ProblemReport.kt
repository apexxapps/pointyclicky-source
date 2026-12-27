// Twin: ProblemReport.swift
package app.apexx.pointyclicky.services

import android.os.Build
import android.os.LocaleList
import app.apexx.pointyclicky.models.Library
import org.json.JSONObject

/** Setup's "Something wrong? Tell us" with its log ticked (ReviewSheet; 24 Dec 2026): the
 *  player's line, the phone's state and how recent runs ended (Diagnostics, 26 Dec 2026), and the
 *  app's own recent lines (AppLog, scrubbed), sent only when they tap Send,
 *  with "What's sent" a tap away showing every word of it. The server (/v1/feedback with a `log`) keeps it and tells us through the
 *  feedback alert; the reference code it answers with is the player's to quote. */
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

    /** Sends the player's note and `sent` (what "What's sent" showed them, word for word); the
     *  reference code, or null if it didn't get there. */
    suspend fun send(note: String, sent: String): String? {
        val body = JSONObject().put("install", Usage.install).put("stars", 0).put("note", note)
            .put("version", AppLinks.versionSaid).put("platform", "android").put("log", sent)
        // The reply address is the review sheet's, one remembered value (ReviewAsk.email).
        ReviewAsk.replyTo?.let { body.put("email", it) }
        val reply = Http.post("v1/feedback", body, timeoutSeconds = 20)?.takeIf { it.status == 200 } ?: return null
        val code = runCatching { JSONObject(String(reply.body)).optString("code") }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        AppLog.note("report", "sent $code")
        return code
    }
}
