// Twin: Feed.swift
package app.apexx.pointyclicky.services

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.design.Theme
import app.apexx.pointyclicky.hints.ShelfPass
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Paths
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import java.io.File

/** The feed: the master list's games with their details and box art, kept on our server and
 *  versioned. The app ships none of it; on launch it asks the server whether there is a newer
 *  feed, and if so downloads it and any covers it doesn't have. Covers are named by their
 *  content, so a changed box is a new file. Everything that shows a game reads the same feed. */
object Feed {
    /** Bumped when a new feed is applied, so the screens redraw. */
    var revision by mutableIntStateOf(0); private set
    /** Every screen drawn again from the top (after a reset to a fresh install). */
    fun redraw() { revision += 1 }
    var syncing by mutableStateOf(false); private set
    var unreachable by mutableStateOf(false); private set

    val folder: File get() = File(Paths.appSupport, "Feed")
    val coverFolder: File get() = File(folder, "covers")
    val catalogFile: File get() = File(folder, "catalog.json")
    private const val ETAG_KEY = "feedETag"

    /** Asks once; does nothing if the server says nothing has changed. */
    suspend fun sync() {
        if (syncing) return
        syncing = true; unreachable = false
        try {
            // The game list is locked as the hint books are (1.5.1; ShelfPass): at a first launch this
            // is where the session's token is asked for, before the list itself.
            val pass = ShelfPass.headers()
            val tag = if (catalogFile.exists()) Prefs.string(ETAG_KEY) else null
            val r = Http.get("v1/feed", 15, tag, pass)
            if (r == null) { unreachable = true; return }
            if (BuildConfig.DEBUG) {
                // Games not live yet (Documents/coming.json, Catalog): their covers too.
                val coming = Catalog.all.map { it.cover }.filter { it.startsWith("cover-") }
                if (coming.isNotEmpty()) { fetchCovers(coming.flatMap { listOf(it, "$it-half") }); revision += 1 }
            }
            if (r.status == 304) return
            if (r.status != 200) {
                // Refused (no token, or ours out of date) or the server's trouble: keep the list we
                // have; with none, the Add tab offers Try again, which asks for a token afresh.
                if (r.status == 404 && "X-PC-Shelf" in pass) ShelfPass.drop()
                Log.i("feed", "server ${r.status}; keeping what we have")
                unreachable = true
                return
            }
            val text = r.body.decodeToString()
            val games = runCatching { JSONObject(text).getJSONArray("games") }.getOrNull() ?: return
            // Every cover (and ending still) the feed names, fetched if we haven't got it.
            val names = (0 until games.length()).mapNotNull { games.optJSONObject(it) }.flatMap { g ->
                (g.optString("cover").takeIf { it.isNotEmpty() }?.let { listOf(it, "$it-half") } ?: emptyList()) +
                    listOfNotNull(g.optString("endFrame").takeIf { it.isNotEmpty() })   // a game's ending still (Game.endFrame)
            }
            fetchCovers(names)
            // Only adopt a feed whose games decode; a bad publish can't break the app.
            if (!Catalog.decodes(text)) { Log.w("feed", "new feed doesn't decode; keeping the old one"); return }
            Paths.writeAtomically(catalogFile, r.body)
            r.etag?.let { Prefs.set(ETAG_KEY, it) }
            Catalog.reload()
            Theme.clearCache()
            revision += 1
            Log.i("feed", "applied version ${runCatching { JSONObject(text).optString("version") }.getOrNull()}")
        } finally { syncing = false }
    }

    /** Fetches whichever of these covers we haven't got. */
    private suspend fun fetchCovers(names: List<String>) = coroutineScope {
        coverFolder.mkdirs()
        names.toSet().filter { image(it) == null }.map { name ->
            async {
                val r = Http.get("v1/covers/$name.png")
                if (r?.status == 200 && BitmapFactory.decodeByteArray(r.body, 0, r.body.size) != null) {
                    Paths.writeAtomically(File(coverFolder, "$name.png"), r.body)
                }
            }
        }.awaitAll()
    }

    private val images = HashMap<String, ImageBitmap>()

    /** An image by name: the app's own art (Art/<name>.png), or a cover the feed brought. */
    fun image(name: String): ImageBitmap? = synchronized(images) {
        images[name] ?: run {
            val b = Assets.bitmap("Art/$name.png")
                ?: File(coverFolder, "$name.png").takeIf { it.exists() }?.let { f ->
                    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inScaled = false })
                }
            b?.asImageBitmap()?.also { images[name] = it }
        }
    }
}
