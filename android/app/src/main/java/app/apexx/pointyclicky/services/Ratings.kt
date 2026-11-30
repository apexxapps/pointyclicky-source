// Twin: Ratings.swift
package app.apexx.pointyclicky.services

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** What a game is rated (29 Nov 2026; a player asked to rate the games, "so people get an
 *  overview of games they might want to try next"). Two numbers: the critics' score, which every
 *  game on the list has (Game.critic, from the game list), and the players' average, which our
 *  server gives out only once enough players have rated a game for it to mean something (the bar
 *  is the server's: server/api/src/ratings.ts). The app shows what the server's list holds and
 *  nothing else.
 *
 *  A player rates any game on the list, one to five stars, from its page, and can change it. A
 *  rating is the game's id, the stars and the random number the "add it" votes use
 *  (Roadmap.voter), kept by the server only as a salted hash: no account, no name, nothing about
 *  the player. The stars are kept here too, so the page shows them at once; one that couldn't be
 *  sent waits and goes with the next load. Nothing here ever shows an error or holds a page up:
 *  without the list there is simply no players' average.
 *  A debug build sends only to a `-server` (as Roadmap), so testing never rates. */
object Ratings {
    private const val MINE_KEY = "myRatings"
    private const val UNSENT_KEY = "ratingsUnsent"
    /** The server's list is asked for again no sooner than this (it keeps one answer as long). */
    private const val FRESH = 60_000L
    /** A star is sent once the player has stopped tapping (three taps on the way to five are one rating). */
    private const val SETTLE = 1500L

    /** A game's players' rating, as the server gives it once it is showable. */
    data class Players(val n: Int, val avg: Double)

    /** (On Main: what the screens watch changes there, as iOS's @MainActor.) */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The games with a players' average to show, by id. */
    var players: Map<String, Players> by mutableStateOf(emptyMap())
        private set
    /** This player's own stars, by game id. */
    var mine: Map<String, Int> by mutableStateOf(runCatching { Json.intMap(JSONObject(Prefs.string(MINE_KEY) ?: "{}")) }.getOrDefault(emptyMap()))
        private set
    /** The games whose stars the server hasn't had yet. */
    private var unsent: Set<String> = runCatching { Json.strings(JSONArray(Prefs.string(UNSENT_KEY) ?: "[]")).toSet() }.getOrDefault(emptySet())
    private var loaded: Long? = null
    private var loading = false
    private val sending = HashMap<String, Job>()

    /** The server's list, at launch and when All games opens; then any stars still waiting to go. */
    suspend fun load() {
        if (loading || loaded?.let { System.currentTimeMillis() - it <= FRESH } == true) return
        loading = true
        try {
            val reply = Http.get("v1/ratings", timeoutSeconds = 10)
            if (reply?.status == 200) parse(reply.body.toString(Charsets.UTF_8))?.let { players = it; loaded = System.currentTimeMillis() }
            for (game in unsent.toList()) if (sending[game] == null) send(game)
        } finally {
            loading = false
        }
    }

    /** The server's answer: `{"games": {"<id>": {"n": 12, "avg": 4.3}}}`. Null when it isn't that. */
    internal fun parse(text: String): Map<String, Players>? = runCatching {
        val games = JSONObject(text).getJSONObject("games")
        games.keys().asSequence().associateWith { id -> games.getJSONObject(id).let { Players(it.getInt("n"), it.getDouble("avg")) } }
    }.getOrNull()

    /** The player's stars for `game`, shown at once and sent when the tapping stops. */
    fun rate(game: Game, stars: Int) {
        if (stars !in 1..5 || mine[game.id] == stars) return
        mine = mine + (game.id to stars)
        Prefs.set(MINE_KEY, Json.obj(mine).toString())
        unsent = unsent + game.id
        keepUnsent()
        sending[game.id]?.cancel()
        sending[game.id] = scope.launch {
            delay(SETTLE)
            send(game.id)
            sending.remove(game.id)
        }
    }

    /** One game's stars to the server; kept as unsent until it says yes. */
    private suspend fun send(game: String) {
        val stars = mine[game] ?: return
        if (Roadmap.sends) {
            val reply = Http.post("v1/rating", JSONObject().put("game", game).put("stars", stars).put("voter", Roadmap.voter)) ?: return
            // Yes, or a no that asking again won't change (a game the list has dropped): done either way.
            if (reply.status != 200 && reply.status != 400) return
        }
        if (mine[game] == stars) { unsent = unsent - game; keepUnsent() }
    }

    private fun keepUnsent() = Prefs.set(UNSENT_KEY, Json.array(unsent.sorted()).toString())

    // MARK: What a game is rated

    /** The one number "top rated" sorts by (`score` below, with the server's list). */
    fun score(game: Game): Double? = score(game, players)
    /** Top rated first (`topRated` below, with the server's list). */
    fun topRated(games: List<Game>): List<Game> = topRated(games, players)

    /** "85%": a critics' score as it is written everywhere. */
    fun percent(critic: Int): String = "$critic%"
    /** "4.3": a players' average as it is written everywhere (one decimal, as the server rounds it). */
    fun average(avg: Double): String = String.format(Locale.ROOT, "%.1f", avg)
}

/** The one number "top rated" sorts by, out of 100: the players' average where the server shows
 *  one (five stars are 100), else the critics' score. Null for a game with neither, which sorts
 *  last. (Apart from Ratings' stored state, so the JUnit reads the rule with no phone.) */
internal fun score(game: Game, players: Map<String, Ratings.Players>): Double? =
    players[game.id]?.let { it.avg * 20 } ?: game.critic?.toDouble()

/** Top rated first: by `score`, the critics' score settling a tie, then the shelf's A to Z
 *  (`games` arrive in it, and the sort keeps their order). */
internal fun topRated(games: List<Game>, players: Map<String, Ratings.Players>): List<Game> =
    games.sortedWith(compareByDescending<Game> { score(it, players) ?: -1.0 }.thenByDescending { it.critic ?: -1 })
