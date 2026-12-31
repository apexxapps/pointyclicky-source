// Twin: Usage.swift
package app.apexx.pointyclicky.services

import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.models.Game
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/** Anonymous usage counts for the dash (16 Nov 2026), as the privacy page describes: a
 *  random install number made here (not the device's ID or anything about the player), whether
 *  this install has PointyClicky+, the app's version, which controls are on (Direct Touch or the
 *  trackpad, the open ping only), whether Google Play gave PointyClicky+ when asked (`store`: ok,
 *  empty or error, the open ping only, left out when the store is slow to answer: the server's alarm for a store that has stopped selling,
 *  server/api/src/storehealth.ts), the platform ("android": a phone tells the
 *  server which it is), and which game was started. Sent when the app opens and when a game
 *  starts. Fire-and-forget. Off in debug builds, so testing doesn't count. */
object Usage {
    const val KEY = "usageInstall"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** This install's number, made once. A reinstall makes a new one (it stays on this phone). */
    val install: String
        get() = Prefs.string(KEY) ?: UUID.randomUUID().toString().uppercase().also { Prefs.set(KEY, it) }

    /** The app opened (or came back to the front). It waits a moment for Google Play's answer first
     *  (one row a day is kept, so the first ping should carry it), never longer (Plus.storeAnswer's
     *  limit): then it goes without `store`. */
    fun opened() {
        val controls = if (app.apexx.pointyclicky.models.ControlsSetting.isDirect) "direct" else "trackpad"
        scope.launch {
            val store = withContext(Dispatchers.Main) { Plus.storeAnswer() }
            send(mapOf("kind" to "open", "controls" to controls) + (store?.let { mapOf("store" to it.raw) } ?: emptyMap()))
        }
    }

    /** A game started. */
    fun played(game: Game) = send(mapOf("kind" to "play", "game" to game.id))

    /** Whether this install has PointyClicky+: told by Plus (Play Billing) once it's ported. */
    var entitled: () -> Boolean = { false }

    private fun send(fields: Map<String, Any>) {
        if (BuildConfig.DEBUG) {
            AppLog.note("usage", "${fields.toSortedMap().entries.joinToString(" ") { "${it.key}=${it.value}" }} (not sent from a dev build)")
            return
        }
        val body = JSONObject(fields).put("install", install).put("plus", entitled()).put("version", AppLinks.version).put("platform", "android")
        scope.launch { Http.post("v1/ping", body) }
    }
}
