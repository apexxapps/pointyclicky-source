// Twin: Roadmap.swift
package app.apexx.pointyclicky.services

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.Askable
import app.apexx.pointyclicky.models.Json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What players ask us for (Add › All games; 28 Nov 2026): a vote to add a game, and the
 *  searches that found nothing. The server's own two routes, the ones the site's /games/ page uses
 *  (server/api: /v1/add-request, /v1/search-miss): a vote is the game's id and a random number
 *  made here (not the usage ping's install number: the two are never joined), kept by the server
 *  only as a salted hash, so asking twice is one vote; a missed search is only its words. No
 *  email, nothing about the player. A debug build sends only to a `-server`, so testing never votes. */
object Roadmap {
    private const val ASKED_KEY = "addAsked"
    private const val VOTER_KEY = "roadmapVoter"
    /** The shortest search worth keeping as missed (the server's own floor). */
    const val SHORTEST = 3
    /** A missed search's words, at most (the server's own cap). */
    private const val LONGEST = 60

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The games this install has asked for (the vote ids). */
    var asked: Set<String> by mutableStateOf(
        runCatching { Json.strings(JSONArray(Prefs.string(ASKED_KEY) ?: "[]")).toSet() }.getOrDefault(emptySet()),
    )
        private set
    /** Votes on their way. */
    var sending: Set<String> by mutableStateOf(emptySet())
        private set
    /** Searches already sent as missed, since launch. */
    private val sentMisses = HashSet<String>()

    /** The number a vote is counted by, made once (the form the server takes: a lower-case UUID).
     *  A game's rating is counted by the same one (Ratings): it is this install's voter, for
     *  votes of every kind and nothing else. */
    val voter: String
        get() = Prefs.string(VOTER_KEY) ?: UUID.randomUUID().toString().lowercase().also { Prefs.set(VOTER_KEY, it) }

    /** Whether this build sends votes at all: a debug build only to a `-server` (Ratings asks too). */
    val sends: Boolean get() = if (BuildConfig.DEBUG) DevArgs.value("-server") != null else true

    /** One vote to add `game`. False when it couldn't be sent (nothing is kept: ask again). */
    suspend fun ask(game: Askable): Boolean {
        if (game.id in asked) return true
        if (game.id in sending) return false
        sending = sending + game.id
        try {
            if (sends) {
                val reply = Http.post("v1/add-request", JSONObject().put("game", game.id).put("voter", voter))
                if (reply?.status != 200) return false
            }
            asked = asked + game.id
            Prefs.set(ASKED_KEY, Json.array(asked.sorted()).toString())
            return true
        } finally {
            sending = sending - game.id
        }
    }

    /** A search that found nothing, once per search: its words, as the server keeps them (lower
     *  case, 60 characters at most, three at least). */
    fun missed(query: String) {
        val q = query.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").lowercase().take(LONGEST)
        if (q.length < SHORTEST || !sentMisses.add(q) || !sends) return
        scope.launch { Http.post("v1/search-miss", JSONObject().put("q", q)) }
    }
}
