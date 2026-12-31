// Twin: Feed.swift
package app.apexx.pointyclicky.services

import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.design.Theme
import app.apexx.pointyclicky.hints.ShelfPass
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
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
    /** Bumped when a new feed is applied, or pictures it names arrive after it, so the screens redraw. */
    var revision by mutableIntStateOf(0); private set
    /** Every screen drawn again from the top (after a reset to a fresh install). */
    fun redraw() { revision += 1 }
    var syncing by mutableStateOf(false); private set
    var unreachable by mutableStateOf(false); private set

    val folder: File get() = File(Paths.appSupport, "Feed")
    val coverFolder: File get() = File(folder, "covers")
    val catalogFile: File get() = File(folder, "catalog.json")
    const val ETAG_KEY = "feedETag"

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
            if (r.status == 304) {
                // The list we have is current: a picture it names that failed before is asked for again.
                fetchMissing(pictureNames(Catalog.all))
                return
            }
            if (r.status != 200) {
                // Refused (no token, or ours out of date) or the server's trouble: keep the list we
                // have; with none, the Add tab offers Try again, which asks for a token afresh.
                if (r.status == 404 && "X-PC-Shelf" in pass) ShelfPass.drop()
                AppLog.note("feed", "server ${r.status}; keeping what we have")
                unreachable = true
                return
            }
            val text = r.body.decodeToString()
            val games = runCatching { JSONObject(text).getJSONArray("games") }.getOrNull() ?: return
            // Every box the feed names, fetched if we haven't got it, before the list shows them.
            fetchCovers((0 until games.length()).mapNotNull { games.optJSONObject(it)?.optString("cover")?.takeIf { c -> c.isNotEmpty() } }
                .flatMap { listOf(it, "$it-half") })
            // Only adopt a feed whose games decode; a bad publish can't break the app.
            if (!Catalog.decodes(text)) { AppLog.warn("feed", "new feed doesn't decode; keeping the old one"); return }
            Paths.writeAtomically(catalogFile, r.body)
            r.etag?.let { Prefs.set(ETAG_KEY, it) }
            Catalog.reload()
            app.apexx.pointyclicky.models.HoldAction.settleWaiting()   // games started before a feed said which hold they start at
            Theme.clearCache()
            revision += 1
            AppLog.note("feed", "applied version ${runCatching { JSONObject(text).optString("version") }.getOrNull()}")
            // The ending stills after the list (shown only to a player who has finished a game, in THE END):
            // nothing waits for them. A box missed above is asked for again with them.
            fetchMissing(pictureNames(Catalog.all))
        } finally { syncing = false }
    }

    /** Every picture a list names: each box (whole and half) and each ending still (Game.endFrame). */
    private fun pictureNames(games: List<Game>): List<String> =
        games.flatMap { g -> listOf(g.cover, g.cover + "-half") + listOfNotNull(g.endFrame) }

    /** Whichever of these pictures we haven't got, fetched in the background (recce 16 Dec 2026, C5):
     *  the list is never held for them, and one that fails is asked for at the next sync, 304 or not.
     *  The screens read a picture as they are drawn (`image(name)`): any that arrive, the screens are drawn again. */
    private fun fetchMissing(names: List<String>) {
        AppWork.launch("the feed's pictures") { if (fetchCovers(names)) revision += 1 }
    }

    /** Fetches whichever of these covers we haven't got; true if it brought any. */
    private suspend fun fetchCovers(names: List<String>): Boolean = coroutineScope {
        coverFolder.mkdirs()
        names.toSet().filter { image(it) == null }.map { name ->
            async {
                val r = Http.get("v1/covers/$name.png")
                if (r?.status != 200 || BitmapFactory.decodeByteArray(r.body, 0, r.body.size) == null) return@async false
                val file = File(coverFolder, "$name.png")
                Paths.writeAtomically(file, r.body)
                file.exists()
            }
        }.awaitAll().any { it }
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
