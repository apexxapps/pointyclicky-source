// Twin: ReviewAsk.swift
package app.apexx.pointyclicky.services

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The review ask, the house pattern (16 Nov 2026): OUR sheet first, five stars; 4–5 hand
 *  over to Play's In-App Review (Twin's mapping), 1–3 open a note that comes to the studio, with the
 *  Play listing still a tap away.
 *
 *  Asked only after a game has just moved forward, back on the shelf, never in a game:
 *    tenure ≥ 3 days AND ≥ 5 sessions AND a session that gained ≥ 3% in a game in the last day
 *    AND not asked this version AND ≥ 120 days since the last ask AND fewer than 3 asks ever AND
 *    never after a low score.
 *  Setup's "Rate PointyClicky" opens the same sheet at any time without counting as an ask; there
 *  4–5 go to the Play listing, which always opens (Play's prompt may decide not to appear). A 1–3
 *  from either ends the automatic ask for good. */
object ReviewAsk {
    /** Why the sheet is up: the automatic ask, Setup's Rate row, or "Something wrong? Tell us". */
    enum class Mode { Ask, Rate, Tell }
    /** The sheet on screen (RootView draws it over everything on the shelf). */
    var mode by mutableStateOf<Mode?>(null)
    /** "Something wrong?" opened from a game's page: the game the report is about. Null from Setup and elsewhere. */
    var tellAbout: String? = null

    /** Opens "Something wrong?", about `game` if it was opened from one. */
    fun tell(about: app.apexx.pointyclicky.models.Game? = null) { tellAbout = about?.id; mode = Mode.Tell }

    private const val FIRST_SEEN = "review.firstSeen"; private const val SESSIONS = "review.sessions"
    private const val LAST_SESSION = "review.lastSession"; private const val VALUE_AT = "review.valueAt"
    private const val ASKED_VERSION = "review.askedVersion"; private const val ASKED_AT = "review.askedAt"
    private const val ASKS = "review.asks"; private const val LOW = "review.low"; private const val EMAIL = "review.email"
    /** The Play listing, for a written review (iOS's AppLinks.writeReview). */
    const val LISTING = "https://play.google.com/store/apps/details?id=app.apexx.pointyclicky"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The address a reply goes to: optional, remembered for next time (20 Nov 2026). */
    private var typed by mutableStateOf(Prefs.string(EMAIL) ?: "")
    var email: String
        get() = typed
        set(v) { typed = v; Prefs.set(EMAIL, v) }

    /** `email` if it's an address, else null: the server's rule, character for character
     *  (server/api/src/index.ts, feedback()). */
    val replyTo: String?
        get() = email.trim().takeIf { Regex("^[^@\\s]{1,64}@[^@\\s]{1,190}\\.[^@\\s]{2,}$").matches(it) }

    private const val MIN_TENURE = 3 * 86_400_000L
    private const val MIN_SESSIONS = 5
    /** Back within half an hour is the same session: the app's one session (the noticeboard's too, Noticeboard.sessionGap). */
    const val SESSION_GAP = 30 * 60_000L
    private const val VALUE_FRESH = 86_400_000L
    private const val ASK_GAP = 120 * 86_400_000L
    private const val MAX_ASKS = 3
    const val MIN_GAIN = 3                                // percent of a game in one session
    private const val REST_DELAY = 2_000L                 // the beat after landing on the shelf

    private fun long(key: String): Long? = Prefs.string(key)?.toLongOrNull()
    private fun setLong(key: String, v: Long) = Prefs.set(key, v.toString())

    // MARK: Inputs

    /** The app came to the front. */
    fun noteSession() {
        val now = System.currentTimeMillis()
        if (long(FIRST_SEEN) == null) setLong(FIRST_SEEN, now)
        long(LAST_SESSION)?.let { if (now - it < SESSION_GAP) return }
        setLong(LAST_SESSION, now)
        Prefs.set(SESSIONS, (Prefs.int(SESSIONS) ?: 0) + 1)
    }

    /** A game was left: `from` and `to` are its percentages either side of the session. */
    fun played(from: Int, to: Int, shelfFree: () -> Boolean) {
        if (to - from < MIN_GAIN) return
        setLong(VALUE_AT, System.currentTimeMillis())
        if (!eligible) return
        scope.launch {
            delay(REST_DELAY)
            if (!eligible || mode != null || !shelfFree()) return@launch
            Prefs.set(ASKED_VERSION, AppLinks.version)
            setLong(ASKED_AT, System.currentTimeMillis())
            Prefs.set(ASKS, (Prefs.int(ASKS) ?: 0) + 1)
            mode = Mode.Ask
        }
    }

    private val eligible: Boolean
        get() {
            val now = System.currentTimeMillis()
            if (Prefs.string(ASKED_VERSION) == AppLinks.version || Prefs.bool(LOW) || (Prefs.int(ASKS) ?: 0) >= MAX_ASKS) return false
            val first = long(FIRST_SEEN) ?: return false
            if (now - first < MIN_TENURE || (Prefs.int(SESSIONS) ?: 0) < MIN_SESSIONS) return false
            val value = long(VALUE_AT) ?: return false
            if (now - value >= VALUE_FRESH) return false
            long(ASKED_AT)?.let { if (now - it < ASK_GAP) return false }
            return true
        }

    // MARK: Outcomes

    /** The stars were chosen. 4–5: Play's prompt (the automatic ask) or the listing (Setup), and
     *  the sheet closes. 1–3: the automatic ask never comes back, and true: on to the note. */
    fun rated(stars: Int): Boolean {
        if (stars < 4) { Prefs.set(LOW, true); return true }
        val fromSetup = mode == Mode.Rate
        mode = null
        val activity = Plus.Front.activity ?: return false
        if (fromSetup) { AppLinks.open(activity, LISTING); return false }
        Store.review(activity)          // Play's card, from the store's process (Store.kt)
        return false
    }

    /** The note, with its stars (0 from "Something wrong?"), to the server, which pushes it to
     *  Simon. False if it didn't get there. */
    suspend fun send(stars: Int, note: String): Boolean {
        val body = JSONObject().put("install", Usage.install).put("stars", stars).put("note", note).put("version", AppLinks.versionSaid).put("platform", "android")
        replyTo?.let { body.put("email", it) }
        return Http.post("v1/feedback", body, timeoutSeconds = 15)?.status == 204
    }
}
