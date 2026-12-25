// Twin: Usage.swift
package app.apexx.pointyclicky.services

import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.models.Game
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/** Anonymous usage counts for the dash (16 Nov 2026), as the privacy page describes: a
 *  random install number made here (not the device's ID or anything about the player), whether
 *  this install has PointyClicky+, the app's version, which controls are on (Direct Touch or the
 *  trackpad, the open ping only), the platform ("android": a phone tells the
 *  server which it is), and which game was started. Sent when the app opens and when a game
 *  starts. Fire-and-forget. Off in debug builds, so testing doesn't count. */
object Usage {
    const val KEY = "usageInstall"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** This install's number, made once. A reinstall makes a new one (it stays on this phone). */
    val install: String
        get() = Prefs.string(KEY) ?: UUID.randomUUID().toString().uppercase().also { Prefs.set(KEY, it) }

    /** The app opened (or came back to the front). */
    fun opened() = send(mapOf("kind" to "open", "controls" to if (app.apexx.pointyclicky.models.ControlsSetting.isDirect) "direct" else "trackpad"))

    /** A game started. */
    fun played(game: Game) = send(mapOf("kind" to "play", "game" to game.id))

    /** Whether this install has PointyClicky+: told by Plus (Play Billing) once it's ported. */
    var entitled: () -> Boolean = { false }

    private fun send(fields: Map<String, Any>) {
        if (BuildConfig.DEBUG) return
        val body = JSONObject(fields).put("install", install).put("plus", entitled()).put("version", AppLinks.version).put("platform", "android")
        scope.launch { Http.post("v1/ping", body) }
    }
}
