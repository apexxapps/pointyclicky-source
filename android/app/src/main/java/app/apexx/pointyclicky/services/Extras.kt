// Twin: Extras.swift
package app.apexx.pointyclicky.services

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameSource
import app.apexx.pointyclicky.models.InstallOrigin
import app.apexx.pointyclicky.models.obj
import org.json.JSONObject

/** Extra downloads the server can grant to a device. The app knows nothing about them: a password
 *  goes to the server, and if the server accepts it, the server says what the buttons say and
 *  which games they offer. The password is kept so downloads can present it; the server checks it
 *  on every request. */
object Extras {
    data class Master(val edition: String, val version: String)
    data class Grant(val button: String, val status: String, val games: Map<String, Long>, val masters: Map<String, Master>?) {
        fun encode(): JSONObject = JSONObject().put("button", button).put("status", status)
            .put("games", JSONObject(games as Map<*, *>))
            .apply { masters?.let { m -> put("masters", JSONObject().apply { m.forEach { (k, v) -> put(k, JSONObject().put("edition", v.edition).put("version", v.version)) } }) } }

        companion object {
            fun decode(o: JSONObject) = Grant(
                o.getString("button"), o.getString("status"),
                o.getJSONObject("games").let { g -> g.keys().asSequence().associateWith { g.getLong(it) } },
                o.obj("masters")?.let { m -> m.keys().asSequence().associateWith { m.getJSONObject(it).let { x -> Master(x.getString("edition"), x.getString("version")) } } },
            )
        }
    }

    var grant by mutableStateOf<Grant?>(null); private set
    private var password = ""
    private const val PASSWORD_KEY = "extrasPassword"
    private const val GRANT_KEY = "extrasGrant"

    val unlocked: Boolean get() = grant != null

    fun start() {
        password = Prefs.string(PASSWORD_KEY) ?: ""
        grant = Prefs.string(GRANT_KEY)?.let { runCatching { Grant.decode(JSONObject(it)) }.getOrNull() }
    }

    enum class Answer { Yes, No, Busy, Offline }

    /** Asks the server. Yes keeps the password and what the server granted. */
    suspend fun unlock(entered: String): Answer {
        val (answer, g) = ask(entered)
        if (answer == Answer.Yes && g != null) { password = entered; keep(g) }
        return answer
    }

    /** On launch: the server may have changed what's granted, or the password. */
    suspend fun refresh() {
        if (password.isEmpty()) return
        val (answer, g) = ask(password)
        when (answer) {
            Answer.Yes -> g?.let(::keep)
            Answer.No -> lock()
            else -> {}      // offline or busy: keep what we had
        }
    }

    fun lock() {
        password = ""; grant = null
        Prefs.remove(PASSWORD_KEY); Prefs.remove(GRANT_KEY)
    }

    fun offers(game: Game): Boolean = grant?.games?.get(game.id) != null

    /** The master the private collection serves for this game now, if the grant says. */
    fun master(game: Game): Master? = if (offers(game)) grant?.masters?.get(game.id) else null

    /** The private collection's addresses and its code, built here only. */
    fun url(path: String) = "v1/private/$path"
    val headers: Map<String, String> get() = mapOf("X-PC-Code" to password)

    private suspend fun ask(entered: String): Pair<Answer, Grant?> {
        val r = Http.post("v1/unlock", JSONObject(), headers = mapOf("X-PC-Code" to entered.trim())) ?: return Answer.Offline to null
        if (r.status == 200) runCatching { Grant.decode(JSONObject(r.body.decodeToString())) }.getOrNull()?.let { return Answer.Yes to it }
        if (r.status == 429) return Answer.Busy to null
        if (r.status == 404) return Answer.No to null
        return Answer.Offline to null
    }

    private fun keep(g: Grant) {
        grant = g
        Prefs.set(PASSWORD_KEY, password)
        Prefs.set(GRANT_KEY, g.encode().toString())
    }
}

/** The one size of a game the app shows, by the way it comes, and only ever one we've measured
 *  (13 Nov 2026). The game list's `size` is an estimate and is never shown. */
fun Game.downloadBytes(route: InstallOrigin.Route): Long? = when (route) {
    InstallOrigin.Route.Gog -> GOGAccount.downloadBytes(this)
    InstallOrigin.Route.PrivateCollection -> Extras.grant?.games?.get(id)
    InstallOrigin.Route.Free -> (source as? GameSource.Freeware)?.bytes?.takeIf { it > 0 }
    InstallOrigin.Route.Files -> null
}

