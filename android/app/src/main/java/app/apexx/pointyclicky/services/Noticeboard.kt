// Twin: Noticeboard.swift
package app.apexx.pointyclicky.services

import android.app.Activity
import android.content.Context
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameSource
import app.apexx.pointyclicky.models.Library
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

// THE NOTICEBOARD (docs/NOTICES.md, the law; 26 Dec 2026)
//
// A word from the studio on Home, and "Update ready" once a store has a newer version than this
// phone. ONE public JSON, GET /v1/board, the same for every phone: the look carries no identity, and
// nothing reports back that a notice was seen, tapped or answered. Who a notice is for (`to`) is
// decided here, on the phone. Never a system notification. Every button is the board's. Anything this
// build can't do means the notice isn't shown on this build.

/** Words the board gives: one string, or one per language. The phone's own language, else English. */
data class BoardText(val byLanguage: Map<String, String>) {
    val said: String get() = byLanguage[Noticeboard.language] ?: byLanguage["en"] ?: byLanguage.toSortedMap().values.firstOrNull() ?: ""
    companion object {
        fun of(english: String) = BoardText(mapOf("en" to english))
        fun read(v: Any?): BoardText? = when (v) {
            is String -> of(v)
            is JSONObject -> BoardText(v.keys().asSequence().associateWith { v.optString(it) })
            else -> null
        }
    }
}

/** What a button does (docs/NOTICES.md, "Actions"). Every one answers the notice but Snooze and More. */
sealed class BoardAction {
    data object Close : BoardAction()
    data class Snooze(val days: Double) : BoardAction()
    data object Update : BoardAction()
    data object Add : BoardAction()
    data object Review : BoardAction()
    data object Tell : BoardAction()
    data object WhatsNew : BoardAction()
    data class GamePage(val id: String) : BoardAction()
    data class Play(val id: String) : BoardAction()
    data class Walkthrough(val id: String) : BoardAction()
    data class Gog(val id: String) : BoardAction()
    /** Setup, at a section by its board name (gog, language, controls, purchases, mt32, about), or its top. */
    data class Setup(val section: String?) : BoardAction()
    data class Url(val url: String) : BoardAction()
    data class More(val sheet: BoardSheet) : BoardAction()
    /** A `do` this build doesn't know, or one missing what it needs. */
    data class Unknown(val what: String) : BoardAction()

    val answers: Boolean get() = this !is Snooze && this !is More
}

/** A `more` sheet: its title, short paragraphs, a game's cover, its own one or two buttons. */
data class BoardSheet(val title: BoardText?, val text: List<BoardText>, val cover: String?, val buttons: List<BoardButton>?)

data class BoardButton(val label: BoardText, val action: BoardAction, val requires: String? = null) {
    companion object {
        /** The Setup sections a notice may name (iOS's SettingsView.Focus(board:)). */
        val sections = setOf("gog", "language", "controls", "purchases", "mt32", "about")

        fun read(o: JSONObject): BoardButton? {
            val label = BoardText.read(o.opt("label")) ?: return null
            val id = o.optString("id").ifEmpty { null }
            val kind = o.optString("do")
            val action = when (kind) {
                "close" -> BoardAction.Close
                "snooze" -> o.optDouble("days", 0.0).let { if (it > 0) BoardAction.Snooze(it) else BoardAction.Unknown(kind) }
                "update" -> BoardAction.Update
                "add" -> BoardAction.Add
                "review" -> BoardAction.Review
                "tell" -> BoardAction.Tell
                "whatsnew" -> BoardAction.WhatsNew
                "game" -> id?.let { BoardAction.GamePage(it) } ?: BoardAction.Unknown(kind)
                "play" -> id?.let { BoardAction.Play(it) } ?: BoardAction.Unknown(kind)
                "walkthrough" -> id?.let { BoardAction.Walkthrough(it) } ?: BoardAction.Unknown(kind)
                "gog" -> id?.let { BoardAction.Gog(it) } ?: BoardAction.Unknown(kind)
                "setup" -> if (!o.has("section")) BoardAction.Setup(null)
                           else o.optString("section").let { if (it in sections) BoardAction.Setup(it) else BoardAction.Unknown("setup:$it") }
                "url" -> o.optString("url").takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { BoardAction.Url(it) } ?: BoardAction.Unknown(kind)
                "more" -> {
                    val texts = when (val t = o.opt("text")) {
                        is JSONArray -> (0 until t.length()).mapNotNull { BoardText.read(t.opt(it)) }
                        null -> emptyList()
                        else -> listOfNotNull(BoardText.read(t))
                    }
                    val buttons = o.optJSONArray("buttons")?.let { a -> (0 until a.length()).map { a.optJSONObject(it)?.let(::read) } }
                    // A sheet button this build can't read leaves a hole: the sheet (and its notice) isn't shown.
                    if (buttons == null || buttons.any { it == null }) BoardAction.Unknown(kind)
                    else BoardAction.More(BoardSheet(BoardText.read(o.opt("title")), texts, o.optString("cover").ifEmpty { null }, buttons.filterNotNull()))
                }
                else -> BoardAction.Unknown(kind)
            }
            return BoardButton(label, action, o.optString("requires").ifEmpty { null })
        }

        fun list(a: JSONArray?): List<BoardButton>? =
            a?.let { (0 until it.length()).map { i -> it.optJSONObject(i)?.let(::read) } }?.let { l -> if (l.any { it == null }) null else l.filterNotNull() }
    }
}

/** Who a notice is for (`to`), every rule asked of the phone itself; left out, everyone. */
class BoardTarget(val rules: JSONObject) {
    companion object {
        val known = setOf("platform", "device", "versions", "has", "hasnt", "played", "finished", "plus", "pass", "gog", "language", "region", "newer")
    }
    /** One string or a list of them. */
    fun many(key: String): List<String>? {
        // Not a `when` on the platform-typed `opt`: Kotlin 2 warned it wasn't exhaustive, with an `else` there.
        val v: Any? = rules.opt(key)
        return if (v is String) listOf(v) else if (v is JSONArray) (0 until v.length()).map { v.optString(it) } else null
    }
}

/** The studio's notice: the next number up each time, its words, a game's cover, one or two buttons,
 *  who it's for, and when it goes (`until`, which the board must carry). */
data class Notice(val id: Int, val text: BoardText, val cover: String?, val buttons: List<BoardButton>,
                  val closable: Boolean?, val to: BoardTarget?, val until: Instant)

/** The newest version each store has live, its What's New in two or three lines, the card's buttons. */
data class BoardLatest(val ios: String?, val android: String?, val notes: List<BoardText>?, val buttons: List<BoardButton>?, val closable: Boolean?)

data class Board(val latest: BoardLatest?, val notice: Notice?) {
    companion object {
        /** `{"latest": {…}, "notice": {…}}`; either may be left out; a part this build can't read is left out alone. */
        fun read(text: String): Board? {
            val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
            val latest = root.optJSONObject("latest")?.let { l ->
                runCatching {
                    BoardLatest(l.optString("ios").ifEmpty { null }, l.optString("android").ifEmpty { null },
                        l.optJSONArray("notes")?.let { a -> (0 until a.length()).mapNotNull { BoardText.read(a.opt(it)) } },
                        if (l.has("buttons")) BoardButton.list(l.optJSONArray("buttons")) ?: listOf() else null,
                        if (l.has("closable")) l.optBoolean("closable") else null)
                }.getOrNull()
            }
            val notice = root.optJSONObject("notice")?.let { n ->
                runCatching {
                    Notice(n.getInt("id"), BoardText.read(n.opt("text"))!!, n.optString("cover").ifEmpty { null },
                        BoardButton.list(n.optJSONArray("buttons"))!!, if (n.has("closable")) n.optBoolean("closable") else null,
                        n.optJSONObject("to")?.let(::BoardTarget), date(n.getString("until"))!!)
                }.getOrNull()
            }
            return Board(latest, notice)
        }

        /** An ISO time, or a bare day ("2027-01-15": its start, UTC). */
        fun date(s: String): Instant? = runCatching { Instant.parse(s) }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: runCatching { LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
    }
}

/** The one card Home shows: the update first, the studio's word after it. */
sealed class NoticeCard {
    data class UpdateReady(val version: String, val latest: BoardLatest) : NoticeCard()
    data class Studio(val notice: Notice) : NoticeCard()

    val buttons: List<BoardButton> get() = when (this) {
        is UpdateReady -> latest.buttons ?: updateButtons
        is Studio -> notice.buttons
    }
    val closable: Boolean get() = when (this) {
        is UpdateReady -> latest.closable ?: false
        is Studio -> notice.closable ?: true
    }
    val logName: String get() = when (this) { is UpdateReady -> "update $version"; is Studio -> "notice ${notice.id}" }

    companion object {
        /** The update card's buttons when the board gives none (26 Dec 2026). */
        val updateButtons = listOf(BoardButton(BoardText.of("Not now"), BoardAction.Close), BoardButton(BoardText.of("Update"), BoardAction.Update))
    }
}

/** What a notice's `to` is asked of: this phone, as it already knows itself. Nothing here leaves it. */
class NoticePhone(val library: Library, val device: String = "phone", val now: Instant = Instant.now()) {
    fun onDevice(game: Game) = library.isOnDevice(game)

    fun reaches(to: BoardTarget?): Boolean {
        to ?: return true
        if (to.rules.keys().asSequence().any { it !in BoardTarget.known }) return false
        fun games(key: String) = to.many(key)?.mapNotNull(Catalog::game)
        val day = Noticeboard.day
        to.many("platform")?.let { if ("android" !in it) return false }
        to.many("device")?.let { if (device !in it) return false }
        to.many("versions")?.let { v -> if (v.none { Noticeboard.matches(AppLinks.version, it) }) return false }
        games("has")?.let { g -> if (g.none(library::isOnDevice)) return false }
        games("hasnt")?.let { g -> if (g.any(library::isOnDevice)) return false }
        when (val p = to.rules.opt("played")) {
            is Number -> if (library.games.none { g -> library.lastActive(g)?.let { now.epochSecond - it.epochSecond < p.toDouble() * day } == true }) return false
            null -> {}
            else -> games("played")?.let { g -> if (g.none(library::started)) return false }
        }
        games("finished")?.let { g -> if (g.none(library::isCompleted)) return false }
        if (to.rules.has("plus") && to.rules.optBoolean("plus") != Plus.entitled) return false
        if (to.rules.has("pass") && !Plus.holdsPass(to.rules.optString("pass"))) return false
        if (to.rules.has("gog") && to.rules.optBoolean("gog") != GOGAccount.connected) return false
        to.many("language")?.let { if (Noticeboard.language !in it) return false }
        to.many("region")?.let { r -> if (Locale.getDefault().country.uppercase() !in r.map { it.uppercase() }) return false }
        if (to.rules.has("newer")) {
            val at = Noticeboard.installed ?: return false
            if (now.epochSecond - at.epochSecond >= to.rules.optDouble("newer") * day) return false
        }
        return true
    }
}

object Noticeboard {
    /** At most one look this often on a release build (every return to the front on a debug one). */
    const val LOOK_EVERY_SECONDS = 3 * 3600L

    /** The board as last read: null until a look has worked. */
    var board by mutableStateOf<Board?>(null); private set
    private var lookedAt: Long? = null
    private var looking = false

    /** The highest notice number answered: ONE number, as the board holds one notice. */
    var answered by mutableIntStateOf(0); private set
    /** A notice put off by `snooze`, by its id ("update" for the update card), until when (epoch seconds). */
    private var snoozed by mutableStateOf(mapOf<String, Long>())
    /** The update card's Not now: hidden until a newer version than this one is live. */
    var updateClosed by mutableStateOf<String?>(null); private set
    /** Google Play's flexible update has downloaded and waits for a restart (DECISIONS.md, 26 Dec 2026). */
    var downloaded by mutableStateOf(false); private set

    // One card a session (docs/NOTICES.md): once a card is answered (its ✕, a button, a snooze), no
    // other card shows until the next session. Not kept: a cold open is a new session.
    /** A card was answered this session. */
    var answeredThisSession by mutableStateOf(false); private set
    /** When the app last went to the background (epoch seconds). */
    private var wentAway: Long? = null
    /** Back after at least this long away is a new session (as a cold open is): the app's one session
     *  (ReviewAsk.SESSION_GAP, 30 minutes), shortened with a debug build's quick day (`-board-day`) in proportion. */
    val sessionGap: Double get() = ReviewAsk.SESSION_GAP / 1000.0 * day / 86400

    private const val ANSWERED = "notices.answered"; private const val SNOOZED = "notices.snoozed"; private const val UPDATE_CLOSED = "notices.updateClosed"
    private var installedAt: Long? = null
    /** The application itself, never an activity (a process-wide object outlives every screen). */
    private lateinit var app: Application

    fun start(context: Context) {
        app = context.applicationContext as Application
        load()
        installedAt = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }.getOrNull()
    }

    private fun load() {
        answered = Prefs.int(ANSWERED) ?: 0
        snoozed = Prefs.string(SNOOZED)?.let { s -> runCatching { JSONObject(s).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } }.getOrNull() } ?: emptyMap()
        updateClosed = Prefs.string(UPDATE_CLOSED)
    }

    /** `-board-reset`, once a process: forget what was answered and snoozed (the launch's extras
     *  arrive after the process starts, so it's read at the first look, not in `start`). */
    private var resetLooked = false
    private fun devReset() {
        if (resetLooked) return
        resetLooked = true
        if (DevArgs.has("-board-reset")) { listOf(ANSWERED, SNOOZED, UPDATE_CLOSED).forEach(Prefs::remove); load() }
    }

    /** The phone's language, as the board's words are chosen by. */
    val language: String get() = Locale.getDefault().language.ifEmpty { "en" }
    /** When the app was first installed here (kept across updates). */
    val installed: Instant? get() = installedAt?.let(Instant::ofEpochMilli)

    /** A day, for `snooze` and `newer`; `-board-day <seconds>` shortens it on a debug build. */
    val day: Double get() = DevArgs.value("-board-day")?.toDoubleOrNull()?.takeIf { it > 0 } ?: 86400.0

    // MARK: Sessions

    /** The app went to the background. */
    fun leftApp(now: Long = System.currentTimeMillis() / 1000) { wentAway = now }

    /** The app came to the front: after `sessionGap` away, a new session. */
    fun cameBack(now: Long = System.currentTimeMillis() / 1000) {
        if (newSessionAfter(wentAway, now, sessionGap)) newSession()
        wentAway = null
    }

    /** A new session: the next card may show (`-board-press n` starts one too). */
    fun newSession() {
        if (answeredThisSession) AppLog.note("notices", "a new session")
        answeredThisSession = false
    }

    /** Away since `wentAway` (epoch seconds) until `now`: a new session once that's `gap` or more. */
    fun newSessionAfter(wentAway: Long?, now: Long, gap: Double): Boolean = wentAway != null && now - wentAway >= gap

    // MARK: Looking

    /** The app came to the front: look at the board (at most every 3 hours on a release build).
     *  `-board <path>` reads a file instead (a path on the phone, or a bare name in the app's files). */
    fun refresh() {
        devReset()
        DevArgs.paths("-board").firstOrNull()?.let { file ->
            board = runCatching { file.readText() }.getOrNull()?.let(Board::read)
            AppLog.note("notices", "board from ${file.name}: ${if (board == null) "unreadable" else "read"}")
            return
        }
        val every = if (BuildConfig.DEBUG) 0L else LOOK_EVERY_SECONDS
        if (looking) return
        lookedAt?.let { if (System.currentTimeMillis() / 1000 - it < every) return }
        looking = true
        AppWork.launch("noticeboard") {
            try {
                val reply = Http.get("v1/board", timeoutSeconds = 10) ?: return@launch
                if (reply.status != 200) return@launch
                val read = Board.read(String(reply.body)) ?: return@launch      // a look that failed changes nothing
                lookedAt = System.currentTimeMillis() / 1000
                if (read != board) board = read
            } finally { looking = false }
        }
        refreshUpdate()
    }

    // MARK: What shows

    /** The store's newest version, while this phone is behind it: the pip on Setup's gear and the
     *  row in About (neither can be put aside; both go once the phone is up to date). */
    val behind: String? get() = board?.latest?.android?.takeIf { compare(AppLinks.version, it) < 0 }

    /** The one card for Home now, if any: the update card first, then the studio's notice; none
     *  once a card has been answered this session. */
    fun card(phone: NoticePhone): NoticeCard? {
        if (answeredThisSession) return null
        val now = phone.now.epochSecond
        val version = behind; val latest = board?.latest
        if (version != null && latest != null && updateClosed != version && (snoozed["update"]?.let { now >= it } ?: true) &&
            usable(latest.buttons ?: NoticeCard.updateButtons, phone)) return NoticeCard.UpdateReady(version, latest)
        val n = board?.notice ?: return null
        return if (shows(n, phone)) NoticeCard.Studio(n) else null
    }

    fun shows(n: Notice, phone: NoticePhone): Boolean {
        val now = phone.now.epochSecond
        return n.id > answered && phone.now.isBefore(n.until) && (snoozed[n.id.toString()]?.let { now >= it } ?: true) &&
            n.text.said.isNotEmpty() && cover(n.cover) && usable(n.buttons, phone) && phone.reaches(n.to)
    }

    /** One or two buttons, every one of which this build can do (a `more` sheet's too, one level deep). */
    fun usable(buttons: List<BoardButton>, phone: NoticePhone, nested: Boolean = false): Boolean =
        buttons.size in 1..2 && buttons.all { b ->
            if (b.label.said.isEmpty()) return@all false
            if (b.requires != null && compare(AppLinks.version, b.requires) < 0) return@all false
            when (val a = b.action) {
                is BoardAction.Unknown -> false
                is BoardAction.GamePage -> Catalog.game(a.id) != null
                is BoardAction.Walkthrough -> Catalog.game(a.id) != null
                is BoardAction.Play -> Catalog.game(a.id)?.let(phone::onDevice) ?: false
                is BoardAction.Gog -> Catalog.game(a.id)?.let(::gogLink) != null
                is BoardAction.More -> !nested && cover(a.sheet.cover) && usable(a.sheet.buttons ?: emptyList(), phone, nested = true)
                else -> true
            }
        }

    /** A cover the board names must be a game we know: only our own art (the pixel law). */
    private fun cover(id: String?) = id?.let { Catalog.game(it) != null } ?: true

    /** A game's GOG page through our /go/gog (the feed's own link), told it came from a notice. */
    fun gogLink(game: Game): String? = (game.source as? GameSource.Shop)?.takeIf { it.store == "GOG" }?.url?.replace("from=app", "from=notice")

    // MARK: Answering

    /** A button pressed on the card or its sheet: answered (or put off); what it does is the screen's. */
    fun press(button: BoardButton, card: NoticeCard) {
        val now = System.currentTimeMillis() / 1000
        val action = button.action
        when {
            action is BoardAction.Snooze -> snoozed = snoozed + ((if (card is NoticeCard.Studio) card.notice.id.toString() else "update") to now + (action.days * day).toLong())
            action is BoardAction.More -> {}
            card is NoticeCard.UpdateReady -> updateClosed = card.version
            card is NoticeCard.Studio -> answered = maxOf(answered, card.notice.id)
        }
        if (action !is BoardAction.More) answeredThisSession = true      // a snooze too: one card a session
        AppLog.note("notices", "${action::class.simpleName} pressed on ${card.logName}")
        Prefs.set(ANSWERED, answered)
        Prefs.set(SNOOZED, JSONObject(snoozed).toString())
        Prefs.set(UPDATE_CLOSED, updateClosed)
    }

    // MARK: Updating

    /** Installed by Google Play: only then can Play update it in place. A debug or sideloaded build
     *  opens the Play listing instead. */
    fun fromPlay(context: Context): Boolean = runCatching {
        val pm = context.packageManager
        pm.getInstallSourceInfo(context.packageName).installingPackageName == "com.android.vending"
    }.getOrDefault(false)

    /** The update: Google Play's in-app update, flexible (it downloads while they play, then "Restart
     *  to update"), from the store's process; a build Play didn't install, or Play saying no, opens the
     *  Play listing (docs/NOTICES.md; DECISIONS.md, 26 Dec 2026). */
    fun update(activity: Activity) {
        if (!fromPlay(activity)) {
            AppLog.note("notices", "update: not installed by Play, the listing")
            AppLinks.open(activity, ReviewAsk.LISTING); return
        }
        AppLog.note("notices", "update: the store's in-app update asked for")
        AppWork.launch("in-app update") {
            when (Store.update(activity)) {
                Store.UpdateOutcome.Started -> AppLog.note("notices", "update: downloading")
                Store.UpdateOutcome.Downloaded -> downloaded = true
                Store.UpdateOutcome.Declined -> AppLog.note("notices", "update: declined in Play's dialog")
                Store.UpdateOutcome.None -> { AppLog.note("notices", "update: Play had none to give, the listing"); AppLinks.open(activity, ReviewAsk.LISTING) }
            }
        }
    }

    /** Asked on each look: has a flexible update finished downloading meanwhile? */
    private fun refreshUpdate() {
        if (!fromPlay(app)) return          // only Play's own install can have one
        AppWork.launch("in-app update state") { if (Store.updateDownloaded()) downloaded = true }
    }

    /** "Restart to update": Play installs what it downloaded, and the app starts again. */
    fun restart() {
        AppLog.note("notices", "update: restart to update")
        AppWork.launch("in-app update restart") { Store.completeUpdate() }
    }

    /** Told by the store when the download finishes (StoreWire.UPDATE_DOWNLOADED). */
    fun downloadFinished() { downloaded = true; AppLog.note("notices", "update: downloaded, ready to restart") }

    /** Dotted versions, numerically: "1.9.1" < "1.9.10". */
    fun compare(a: String, b: String): Int {
        fun parts(s: String) = s.split(".").map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val l = x.getOrElse(i) { 0 }; val r = y.getOrElse(i) { 0 }
            if (l != r) return if (l < r) -1 else 1
        }
        return 0
    }

    /** A version rule: "1.9.1" (exactly), "<1.9.0", "<=1.9.0", ">1.8.0", ">=1.8.0" (also "≥", "≤"). */
    fun matches(version: String, rule: String): Boolean {
        val r = rule.replace("≥", ">=").replace("≤", "<=").trim()
        for ((op, test) in listOf<Pair<String, (Int) -> Boolean>>(">=" to { it >= 0 }, "<=" to { it <= 0 }, ">" to { it > 0 }, "<" to { it < 0 }))
            if (r.startsWith(op)) return test(compare(version, r.removePrefix(op).trim()))
        return compare(version, r) == 0
    }
}
