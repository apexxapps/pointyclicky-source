// Twin: AppLinks.swift
package app.apexx.pointyclicky.services

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** The one place the app's own addresses live, so the domain can't drift. */
object AppLinks {
    const val HOST = "pointyclicky.app"
    const val SITE = "https://$HOST"
    /** Our server, api.pointyclicky.app (the Worker in server/api): hints, the feed, covers, the
     *  proof, the usage pings, feedback and the private collection. It holds the one Anthropic key;
     *  the app carries no secret. `-server <url>` points a debug run at a local Worker. */
    val server: String get() = DevArgs.value("-server") ?: "https://api.$HOST"   // read each time: the launch's extras come after the process starts
    const val SUPPORT_MAIL = "support@$HOST"
    /** A page on the site, by path ("whatsnew", "support", "privacy", "terms"). */
    fun page(path: String) = "$SITE/$path/"

    val version: String get() = BuildConfig.VERSION_NAME
    val build: String get() = BuildConfig.VERSION_CODE.toString()
    /** The version a note to us carries (the review note, a problem report): a debug build says so. */
    val versionSaid: String get() = if (BuildConfig.DEBUG) "$version-debug" else version

    /** A web page in the player's browser (Twin's mapping: `openURL` → `ACTION_VIEW`). */
    fun open(context: Context, url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Every request to our server (and the few to GOG's public API): one shape, so a header the
 *  server comes to want is added once. A request that gets no answer is null. */
object Http {
    class Reply(val status: Int, val body: ByteArray, val etag: String?, private val fields: Map<String, String> = emptyMap()) {
        /** A header of the reply, by any case of its name. */
        fun header(name: String): String? = fields[name.lowercase()]
    }

    suspend fun get(path: String, timeoutSeconds: Int = 15, etag: String? = null, headers: Map<String, String> = emptyMap()): Reply? =
        request("GET", url(path), null, timeoutSeconds, etag, headers)

    /** Every JSON POST to our server: the reply's body and HTTP status. */
    suspend fun post(path: String, body: JSONObject, timeoutSeconds: Int = 10, headers: Map<String, String> = emptyMap()): Reply? =
        request("POST", url(path), body.toString().toByteArray(), timeoutSeconds, null, headers + ("Content-Type" to "application/json"))

    /** A POST of exactly these bytes (a body something signs, ShelfPass's), with the reply's headers. */
    suspend fun post(path: String, body: ByteArray, timeoutSeconds: Int = 15, headers: Map<String, String> = emptyMap()): Reply? =
        request("POST", url(path), body, timeoutSeconds, null, headers + ("Content-Type" to "application/json"))

    suspend fun absolute(url: String, method: String = "GET", timeoutSeconds: Int = 10, headers: Map<String, String> = emptyMap()): Reply? =
        request(method, url, null, timeoutSeconds, null, headers)

    private fun url(path: String) = if (path.startsWith("http")) path else AppLinks.server.trimEnd('/') + "/" + path

    private suspend fun request(method: String, url: String, body: ByteArray?, timeout: Int, etag: String?, headers: Map<String, String>): Reply? =
        withContext(Dispatchers.IO) {
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.requestMethod = method
                c.connectTimeout = timeout * 1000; c.readTimeout = timeout * 1000
                etag?.let { c.setRequestProperty("If-None-Match", it) }
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body) } }
                val status = c.responseCode
                val bytes = (if (status >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
                val fields = c.headerFields.entries.mapNotNull { (k, v) -> k?.let { it.lowercase() to v.joinToString(",") } }.toMap()
                Reply(status, bytes, c.getHeaderField("ETag"), fields).also { c.disconnect() }
            }.getOrNull()
        }
}
