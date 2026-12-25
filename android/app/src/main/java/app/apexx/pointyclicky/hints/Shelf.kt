// Twin: Shelf.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Http
import app.apexx.pointyclicky.services.Prefs
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.File

/** Per-game data kept in step with the server. The app ships none (decided 6 Nov 2026): on
 *  launch, and whenever it comes back to the front, it asks the server's index (GET /v1/<kind>)
 *  what's published, fetches anything new or changed, and drops whatever the server no longer
 *  lists. Files are kept in the app's storage (<folder>), so they work offline. */
class Shelf<Item : Any>(
    val kind: String,
    /** What one item is called, for `-local-<item>`. */
    val item: String,
    /** A shelf an older server may not have yet (books2): the shelf this one stands in for. */
    val fallback: String? = null,
    val folder: File,
    private val decode: (JSONObject) -> Item,
    private val gameOf: (Item) -> String,
) {
    /** Games with an item on this device. Screens read it, so they redraw when one arrives. */
    var available by mutableStateOf(
        (folder.list() ?: emptyArray()).filter { it.endsWith(".json") && it != "index.json" }.map { it.dropLast(5) }.toSet(),
    ); private set
    private val syncing = Mutex()
    /** Games whose item came from the Mac, not the server (DEBUG `-local-book`). */
    private val pinned = HashSet<String>()
    private val indexFile get() = File(folder, "index.json")

    init { pinLocal() }

    fun file(gameID: String) = File(folder, "$gameID.json")

    /** `-local-book <path>[|<path>…]`: hint books built on the Mac go on the shelf as if they had
     *  been downloaded, without publishing them. Debug builds only (DevArgs is empty otherwise). */
    fun pinLocal() {
        for (f in DevArgs.paths("-local-$item")) {
            val text = runCatching { f.readText() }.getOrNull() ?: run { AppLog.warn(kind, "-local file ${f.path} not found"); null } ?: continue
            runCatching {
                val it = decode(JSONObject(text))
                folder.mkdirs()
                Paths.writeAtomically(file(gameOf(it)), text.toByteArray())
                pinned += gameOf(it)
                available = available + gameOf(it)
            }.onFailure { AppLog.warn(kind, "-local file ${f.path} didn't load: $it") }
        }
    }

    /** The item as last downloaded, if there is one. Decoded once per version of the file. */
    fun load(gameID: String): Item? {
        val f = file(gameID)
        if (!f.exists()) return null
        val stamp = f.lastModified()
        synchronized(cache) { cache[f.path]?.let { (s, i) -> if (s == stamp) @Suppress("UNCHECKED_CAST") return i as Item } }
        return runCatching { decode(JSONObject(f.readText())) }.onFailure { AppLog.warn(kind, "$gameID failed to decode: $it") }.getOrNull()
            ?.also { synchronized(cache) { cache[f.path] = stamp to it } }
    }

    private data class Entry(val version: Int, val sha: String, val status: String)
    private fun entries(text: String, kind: String): Map<String, Entry>? = runCatching {
        val o = JSONObject(text).getJSONObject(kind)
        o.keys().asSequence().associateWith { val e = o.getJSONObject(it); Entry(e.getInt("version"), e.getString("sha"), e.getString("status")) }
    }.getOrNull()

    /** Asks once; a 304 costs nothing. Never throws away a good file for a bad download. */
    suspend fun sync() {
        if (!syncing.tryLock()) return
        try {
            folder.mkdirs()
            if (sync(kind) == Synced.Missing && fallback != null) sync(fallback)
        } finally { syncing.unlock() }
    }

    private enum class Synced { Done, Missing }

    private suspend fun sync(kind: String): Synced {
        val etagKey = "${kind}ETag"
        val local = runCatching { indexFile.readText() }.getOrNull()?.let { entries(it, kind) }
        val tag = if (local != null) Prefs.string(etagKey) else null
        // The shelf is locked (1.5.1; ShelfPass): every request carries this session's token.
        val pass = ShelfPass.headers()
        val r = Http.get("v1/$kind", timeoutSeconds = 15, etag = tag, headers = pass) ?: return Synced.Done      // no network: next time
        if (r.status == 304) return Synced.Done
        if (r.status == 404) {
            // No such shelf, or a refusal: either way nothing is thrown away. Any request from 1.5.1 on
            // (it says X-PC-Version, with or without a token: the session's ask may have failed) reads a
            // 404 as a refusal, never as the shelf missing: no fallback, or the frozen v1 books would be
            // written over the v2 ones (Twin, 30 Nov 2026; recce 1 Dec, C1). A refused token is asked
            // for afresh next time. Only a debug run that sends no headers keeps the fallback.
            if ("X-PC-Shelf" in pass) ShelfPass.drop()
            if ("X-PC-Version" in pass) return Synced.Done
            return Synced.Missing
        }
        if (r.status != 200) return Synced.Done
        val text = r.body.decodeToString()
        val index = entries(text, kind) ?: return Synced.Missing
        val have = available.toMutableSet()
        for ((game, entry) in index) {
            if (game in pinned || (local?.get(game)?.sha == entry.sha && game in have)) continue
            val body = Http.get("v1/$kind/$game", headers = pass)
            val decoded = body?.takeIf { it.status == 200 }?.let { runCatching { decode(JSONObject(it.body.decodeToString())) }.getOrNull() }
            if (decoded == null || gameOf(decoded) != game) {
                AppLog.warn(kind, "$game didn't arrive whole; keeping what we have")
                return Synced.Done     // try the whole index again next time
            }
            Paths.writeAtomically(file(game), body.body)
            have += game
            AppLog.note(kind, "$game version ${entry.version} (${entry.status})")
        }
        for (game in have.toList()) if (index[game] == null && game !in pinned) { file(game).delete(); have -= game }   // withdrawn
        Paths.writeAtomically(indexFile, text.toByteArray())
        r.etag?.let { Prefs.set(etagKey, it) }
        if (have != available) available = have
        return Synced.Done
    }

    companion object { private val cache = HashMap<String, Pair<Long, Any>>() }
}

/** The two shelves: hint books (walkthroughs) and room maps. */
object Shelves {
    val booksFolder get() = File(Paths.appSupport, "Hints")
    val mapsFolder get() = File(Paths.appSupport, "Maps")
    /** The hint books: v2 (books2, forks and the rest: 1.4.6), or v1 from a server without them. */
    val books by lazy { Shelf("books2", "book", "books", booksFolder, HintBook::decode) { it.game } }
    val maps by lazy { Shelf("maps", "map", null, mapsFolder, RoomMap::decode) { it.game } }

    fun book(gameID: String): HintBook? = books.load(gameID)
    fun map(gameID: String): RoomMap? = maps.load(gameID)

    suspend fun sync() = coroutineScope {
        val b = async { books.sync() }; val m = async { maps.sync() }
        b.await(); m.await()
    }

}
