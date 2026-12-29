// Twin: NudgeAI.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.components.AnswerSource
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlin.random.Random

/** NudgeAI: the hints (named 8 Nov 2026); unlimited with PointyClicky+ or, in one game, that
 *  game's Hint Pass; three puzzles a game without (FreePuzzles, from 1.5.0; docs/GAME-PASS.md).
 *  Through our server the model writes each rung (Nudge, Hint, Just Tell
 *  Me) as an outside advisor, in the game's tone, from the walkthrough step and the live game. It
 *  only ever sees the frontier, so it cannot spoil ahead. No offline or plain version in the app:
 *  the plain walkthroughs are the website's. The proof is android/SERVER.md's (AppProof). */
class NudgeAI(
    /** The language the game is played in: the answers come in it (docs/LANGUAGES.md). English
     *  says nothing to the server, which then answers as it always has. */
    val language: GameLanguage = GameLanguage.english,
) {
    /** The three rungs of the hint screen, all from an advisor, in the game's tone. */
    enum class Ask(val raw: String) {
        Nudge("nudge"),     // where to look, nothing named
        Hint("hint"),       // the thing to look at, the action left to you
        Next("next");       // Just Tell Me: exactly what to do
        val index: Int get() = ordinal
    }

    data class Reply(val text: String, val cost: Double, val source: AnswerSource)

    /** `reason` is the server's word for why (docs/HINTS.md); `fellBack`: this phone couldn't
     *  prove itself and the subscription was sent instead. */
    sealed class Failure(message: String) : Exception(message) {
        data object Locked : Failure("NudgeAI comes with PointyClicky+")
        data object FreeSpent : Failure("This game's free puzzles are used")
        data class Http(val code: Int, val reason: String?, val msg: String, val fellBack: Boolean) : Failure("API $code ${reason ?: "-"}: $msg")
        data object Refused : Failure("The hint engine wouldn't answer that one")
        data object Empty : Failure("No answer came back")
        data object OffRoute : Failure("Off the routes the walkthrough covers")
    }

    var busy by mutableStateOf(false); private set
    /** Running spend this device, in dollars, so the price is never a guess. */
    var spent: Double = Prefs.double("hintSpend") ?: 0.0; private set

    // MARK: Asking

    suspend fun ask(what: Ask, matcher: HintMatcher): Reply {
        // Off the routes the walkthrough covers: nothing to ask about, and no free puzzle spent.
        if (matcher.offRoute != null) throw Failure.OffRoute
        // Without PointyClicky+ or the game's pass, the game's free puzzles; once they're used the
        // hint screen shows the offer instead. This is the backstop.
        val game = matcher.book.game
        val next = matcher.next
        if (!Plus.unlimited(game) && next != null && FreePuzzles.spent(game, next.id)) throw Failure.FreeSpent
        busy = true
        try {
            val reply = viaServer(what, matcher)
            spent += reply.cost
            Prefs.set("hintSpend", spent)
            return reply
        } finally { busy = false }
    }

    /** The real path: the Worker in server/api. */
    private suspend fun viaServer(what: Ask, matcher: HintMatcher): Reply {
        val body = JSONObject()
            .put("game", matcher.book.game)
            .put("voice", matcher.book.voice)
            .put("mode", if (what == Ask.Next) "guide" else "hint")
            .put("context", context(matcher, what))
            .put("hintsGiven", if (what == Ask.Nudge) 0 else 1)
            .put("route", matcher.route.raw)
        // A game played in another language: the answer in it (the server knows the code, or answers in English).
        if (language != GameLanguage.english) body.put("language", language.code)
        val next = matcher.next
        // Just Tell Me: the proven answer travels too, so the server can check the in-voice one keeps it.
        if (what == Ask.Next && next != null) { body.put("answer", next.solution); body.put("objects", JSONArray(next.objects)) }
        // The free puzzles (`free: 2`, three a game for good: docs/GAME-PASS.md): which puzzle this
        // is, and this phone's name for its count (Ledger), so a reinstall goes on where it was.
        // All signed with the rest by the Keystore key.
        if (next != null) {
            body.put("free", 2); body.put("step", next.id)
            Ledger.id?.let { body.put("ledger", it) }
        }
        AppLog.note("nudgeai", "asking ${body.optString("mode")} for ${matcher.book.game}, step ${next?.id ?: "-"}")
        val payload = body.toString().toByteArray()
        // One quiet retry for what's usually gone a moment later.
        var attempt = 0
        while (true) {
            attempt += 1
            try {
                return once(what, payload, matcher.book.game, next?.id)
            } catch (e: Exception) {
                if (attempt != 1 || !worthRetrying(e)) throw e
                AppLog.note("nudgeai", "retrying after $e")
                delay(Random.nextLong(800, 1500))
            }
        }
    }

    /** One request and its answer. */
    private suspend fun once(what: Ask, payload: ByteArray, game: String, step: String?): Reply {
        val sent = send(payload, game)
        // The server refused our key: make a fresh one next time.
        if (sent.headers["X-PC-Reattest"] == "1") AppProof.forget()
        val json = runCatching { JSONObject(String(sent.body)) }.getOrElse { JSONObject() }
        if (sent.code != 200) {
            val msg = json.optString("error").ifEmpty { "server ${sent.code}" }
            val reason = json.optString("reason").ifEmpty { null }
            AppLog.note("nudgeai", "server ${sent.code} $msg (${reason ?: "-"})${if (sent.fellBack) " after proof fell back" else ""}")
            if (sent.code == 401) AppProof.forget()
            if (sent.code == 402 && reason == "game_spent") {
                val access = json.optJSONObject("access")
                FreePuzzles.usedUp(game, access?.optInt("of")?.takeIf { access.has("of") })
                throw Failure.FreeSpent
            }
            throw if (sent.code == 422) Failure.Refused else Failure.Http(sent.code, reason, msg, sent.fellBack)
        }
        val text = json.optString("text")
        if (text.isEmpty()) throw Failure.Empty
        val cost = json.optDouble("cost", 0.0)
        // How the server let this one through (`access`): from the game's free puzzles, what's left there.
        json.optJSONObject("access")?.let { access ->
            if (access.optString("kind") == "free" && access.has("left") && step != null)
                FreePuzzles.heard(game, access.getInt("left"), access.optInt("of", FreePuzzles.of), step)
        }
        AppLog.note("nudgeai", "$what via ${json.optString("via", "server")} (${json.optString("model", "?")}) cost=$cost")
        return Reply(text, cost, AnswerSource.of(json.optString("model").ifEmpty { null }))
    }

    class Sent(val body: ByteArray, val code: Int, val headers: Map<String, String>, val fellBack: Boolean)

    /** The request, proven by the Keystore key (AppProof); or, when this phone can't prove itself,
     *  by the subscription alone (`X-PC-Proof: subscription; <why>`), so a paying player is never
     *  stopped by a key. The game's Hint Pass, when held, goes with it either way (X-PC-Play-Pass).
     *  A hint's, or a recap's, the case file's or a report with files (`path`; `timeoutSeconds` for a report's few MB;
     *  `askStore = false` for those two: the purchases already known, never a wait on the store, AppProof.fallback). */
    suspend fun send(payload: ByteArray, game: String, path: String = "v1/hint", timeoutSeconds: Int = 40, askStore: Boolean = true): Sent {
        val headers = linkedMapOf("Content-Type" to "application/json", "X-PC-Platform" to "android")
        var fellBack: String? = if (AppProof.forcedFallback) "forced" else null     // dev: `-proof-fallback`
        if (fellBack == null) {
            try { headers += AppProof.headers(payload) } catch (e: Exception) {
                fellBack = AppProof.word(e)
                AppLog.note("appproof", "couldn't prove this phone ($e), sending the subscription instead")
            }
        }
        if (BuildConfig.DEBUG) DevArgs.value("-free-as")?.let { headers["X-PC-Test-Device"] = it }
        // The purchases go either way; X-PC-Proof only when the key couldn't (AppProof.fallback).
        headers += AppProof.fallback(fellBack, passFor = game, askStore = askStore).first
        // The server may hand a busy model's question down to the next one (about 32 s at worst).
        return withContext(Dispatchers.IO) {
            val c = URL(AppLinks.server.trimEnd('/') + "/" + path).openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.connectTimeout = 40_000; c.readTimeout = timeoutSeconds * 1000; c.doOutput = true
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(payload) }
            val code = c.responseCode
            val bytes = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
            val reattest = c.getHeaderField("X-PC-Reattest")
            c.disconnect()
            Sent(bytes, code, if (reattest != null) mapOf("X-PC-Reattest" to reattest) else emptyMap(), fellBack != null)
        }
    }

    companion object {
        /** Gone a moment later, usually: worth one more go before saying anything. */
        fun worthRetrying(e: Exception): Boolean = when (e) {
            is SocketTimeoutException, is ConnectException, is UnknownHostException -> true
            is Failure.Http -> when {
                e.code == 401 -> !e.fellBack                 // a key it didn't know: attest again
                e.code == 429 -> e.reason == "rate"          // a burst, not a daily limit
                e.code >= 500 -> e.reason == null || e.reason == "drift" || e.reason == "empty"
                else -> false
            }
            is Failure.Empty -> true
            is IOException -> true
            else -> false
        }

        /** Dev: prove this install and send an empty request. "bad request" back means the proof passed. */
        suspend fun checkProof() {
            val payload = "{}".toByteArray()
            runCatching {
                val headers = AppProof.headers(payload)
                withContext(Dispatchers.IO) {
                    val c = URL(AppLinks.server.trimEnd('/') + "/v1/hint").openConnection() as HttpURLConnection
                    c.requestMethod = "POST"; c.doOutput = true
                    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                    c.setRequestProperty("X-PC-Platform", "android")
                    c.outputStream.use { it.write(payload) }
                    val code = c.responseCode
                    val text = (if (code >= 400) c.errorStream else c.inputStream)?.use { String(it.readBytes()) }
                    AppLog.note("appproof", "check $code $text")
                }
            }.onFailure { AppLog.note("appproof", "check failed $it") }
        }

        // MARK: Prompt

        /** What the model sees. A hint never carries a solution; Just Tell Me carries only the
         *  NEXT step's, so nothing beyond it can leak. */
        fun context(m: HintMatcher, ask: Ask): String {
            val s = StringBuilder("PROGRESS\n")
            s.append("Chapter: ${m.currentChapter?.title ?: "?"}\n")
            for (fork in m.book.forks) {
                when (val st = m.forkState(fork.id)) {
                    HintMatcher.ForkState.Locked, HintMatcher.ForkState.Leaning -> {
                        val b = m.branch(fork) ?: continue
                        val can = if (st == HintMatcher.ForkState.Leaning) " (can still change)" else ""
                        s.append(if (fork.compat) "Route: ${b.title}$can\n" else "Route: ${fork.title}: ${b.title}$can\n")
                    }
                    HintMatcher.ForkState.Undecided -> if (fork.decidedBy != null && fork.decidedBy == m.next?.id)
                        s.append("Route: ${fork.title}: being chosen now (the NEXT puzzle decides it; say nothing of what follows)\n")
                    else -> {}
                }
            }
            m.playing?.let { s.append("Playing as: $it (each puzzle says who it's for; if that's someone else, the first move is switching to them)\n") }
            val done = m.finished
            s.append(if (done.isEmpty()) "Finished: nothing yet\n" else "Finished (from the game's state; some inferred from later progress): " + done.takeLast(12).joinToString("; ") { it.goal } + "\n")

            s.append("\nOPEN PUZZLES (all the player can do right now)\n")
            val next = m.next
            for (step in m.open.take(8)) {
                val here = if (m.isHere(step)) " [here]" else ""
                val mark = if (step.id == next?.id) " [NEXT]" else ""
                s.append("- ${step.goal}$here$mark\n")
                step.`as`?.let { who -> if (m.playing != null) s.append("  for: $who\n") }
                if (step.where.names.isNotEmpty()) s.append("  place: ${step.where.names.joinToString(", ")}\n")
                if (step.objects.isNotEmpty()) s.append("  things: ${step.objects.joinToString(", ")}\n")
                s.append("  nudge: ${step.nudge}\n  hint: ${step.hint}\n")
                if (ask == Ask.Next && step.id == next?.id) s.append("  solution: ${step.solution}\n")
                m.journal.told[step.id]?.takeIf { it.isNotEmpty() }?.let { s.append("  already told: " + it.takeLast(3).joinToString(" | ") + "\n") }
            }

            val j = m.journal
            // A copy in another language: the game's own words, with its accented letters put right.
            val own: (String) -> String = if (m.otherLanguage) GameLanguage::readable else { it -> it }
            s.append("\nJOURNAL\n")
            if (next != null && m.isHere(next)) {
                // server/api/src/creditreview.ts (HERE) reads this sentence to count `here` and `standard`:
                // change its words there too, or the credit review counts zero for this version.
                s.append("Where: standing exactly where the NEXT puzzle happens. Do not send me anywhere.\n")
            } else if (next != null) {
                m.place(next)?.let { s.append("Where: at ${m.hereName ?: "somewhere else"}, not where the NEXT puzzle is; that is at $it.\n") }
            }
            s.append("Carrying: " + (if (j.inventory.isEmpty()) "nothing" else j.inventory.joinToString(", ", transform = own)) + "\n")
            // The game's list for this room, less what it hides (actors marked ~, objects with no place).
            val things = m.state.objects.filter { it.name.isNotEmpty() && !it.name.startsWith("~") && it.rect != null && !it.rect.isEmpty }
            if (things.isNotEmpty()) s.append("In this room (the game's list; not all may be in view): " + things.take(20).joinToString(", ") { own(it.name) } + "\n")
            val tried = j.tried.takeLast(8).map { own(it.sentence) }
            if (tried.isNotEmpty()) s.append("Recently pointed at (not necessarily done): " + tried.joinToString("; ") + "\n")
            if (j.lines.isNotEmpty()) s.append("Recently heard: " + j.lines.takeLast(6).joinToString(" / ", transform = own) + "\n")
            return s.toString()
        }
    }
}
