// Twin: ShelfPass.swift (server: server/api/src/shelf.ts; the contract: android/SERVER.md §7)
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Http
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** The key to the shelf (from 1.5.1; docs/HINTS.md, "Locking the books"). The hint books, the
 *  room maps and the game list are served only to a genuine copy of the app, so a copy built from
 *  the published source gets none of them. Once a session the app proves itself to the server
 *  with one request (POST /v1/shelf/token) and is given a token good for twelve hours, which
 *  every shelf request carries (X-PC-Shelf, with X-PC-Version).
 *
 *  The proof is a hint's (AppProof, its `fallback` shared with NudgeAI.send): the Keystore key's signature over the
 *  request's body (the emulator's `-dev-token` in debug builds). When this phone can't prove
 *  itself, the same request goes with what else shows it's ours: PointyClicky+'s purchase token,
 *  a Hint Pass's, and, holding neither, a Play Integrity token over the body (DeviceCheck's twin).
 *  So a paying player, or any real copy, is never without its books. Without a token a shelf
 *  request is simply refused; the shelves and the game list keep what they have, and ask again
 *  next time. The token is kept in memory only, as iOS's actor keeps it. */
object ShelfPass {
    private var token: String? = null
    private var expires = 0L                     // unix seconds
    /** One ask at a time: the feed and both shelves ask at once at a launch, and share its answer. */
    private val asking = Mutex()

    /** Headers for a shelf request (a book, a map, an index, the game list). Never throws. */
    suspend fun headers(): Map<String, String> {
        // Dev runs started without the dev token (tools/shoot, Twin's flows) can't prove anything:
        // they ask as an app before 1.5.1 did, which the server lets in while
        // SHELF_MARK_FOR_OLD_APPS is on. Never in a release build. (iOS asks first and then sends
        // nothing; a debug build here can't win a token at all, its signing key failing the key's
        // attestation and its store selling nothing, so it doesn't ask: DECISIONS.md.)
        if (BuildConfig.DEBUG && DevArgs.value("-dev-token") == null) return emptyMap()
        val token = current()
        val h = linkedMapOf("X-PC-Version" to AppLinks.version)
        token?.let { h["X-PC-Shelf"] = it }
        return h
    }

    /** A shelf request carrying our token was refused (the server's key changed, or the phone's
     *  clock is out): the next one asks for a new token. */
    suspend fun drop() = asking.withLock { token = null; expires = 0L }

    private suspend fun current(): String? = asking.withLock {
        val now = System.currentTimeMillis() / 1000
        token?.let { if (expires - now > 30 * 60) return@withLock it }
        val got = ask()
        if (got != null) { token = got.first; expires = got.second }
        got?.first
    }

    /** One token from the server: the Keystore key first, then the fallbacks. Null: none this time. */
    private suspend fun ask(): Pair<String, Long>? {
        val now = System.currentTimeMillis() / 1000
        val signed = JSONObject().put("shelf", 1).put("version", AppLinks.version).put("at", now).toString().toByteArray()
        var why = "shelf refused"                    // the key proved it, and the server said no
        if (AppProof.forcedFallback) why = "shelf forced"     // dev: `-proof-fallback`
        else try {
            send(signed, AppProof.headers(signed))?.let { return it }
        } catch (e: Exception) {
            why = "shelf ${AppProof.word(e)}"
            AppLog.note("shelfpass", "couldn't prove this phone ($e), trying the fallbacks")
        }
        // The fallbacks, a hint's (AppProof.fallback): the subscription, a Hint Pass (the body names
        // its game), and Play Integrity for a real copy that holds neither.
        val (held, passGame) = AppProof.fallback(why, passFor = null)
        val headers = LinkedHashMap(held)
        val body = JSONObject().put("shelf", 1).put("version", AppLinks.version).put("at", now)
        passGame?.let { body.put("game", it) }
        // The body is fixed before Integrity is asked: its requestHash is the SHA-256 of these bytes.
        val payload = body.toString().toByteArray()
        if ("X-PC-Play-Token" !in held && "X-PC-Play-Pass" !in held) AppProof.integrity(payload)?.let { headers["X-PC-Integrity"] = it }
        return send(payload, headers)
    }

    private suspend fun send(payload: ByteArray, proof: Map<String, String>): Pair<String, Long>? {
        val r = Http.post("v1/shelf/token", payload, timeoutSeconds = 15, headers = proof + ("X-PC-Platform" to "android")) ?: return null
        // The server refused our key: make a fresh one next time (as a hint does).
        if (r.header("X-PC-Reattest") == "1") AppProof.forget()
        val json = runCatching { JSONObject(r.body.decodeToString()) }.getOrNull()
        val token = json?.optString("token")?.takeIf { it.isNotEmpty() }
        val expires = json?.optDouble("expires", Double.NaN)?.takeIf { !it.isNaN() }
        if (r.status != 200 || token == null || expires == null) {
            AppLog.note("shelfpass", "no token (${r.status})")
            return null
        }
        return token to expires.toLong()
    }
}
