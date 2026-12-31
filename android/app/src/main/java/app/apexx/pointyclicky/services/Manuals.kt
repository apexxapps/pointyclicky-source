// Twin: Manuals.swift
package app.apexx.pointyclicky.services

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.components.Manual
import app.apexx.pointyclicky.hints.ShelfPass
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import kotlinx.coroutines.CancellationException
import java.io.File
import java.time.ZoneId

/** A game's manual, the best we can have (1.9.0; docs/DESIGN.md, "The game's manual"): our own
 *  collection's first (Simon, 24-25 Dec 2026: one best manual per game, restored, served privately
 *  by GET /v1/manual/<id>/<v> to a proven copy of the app), then GOG's (GOGAccount.fetchManual), then a
 *  PDF the game's own files brought (Trim keeps it as Manual.pdf). Only ever for a game whose files
 *  are on the device.
 *
 *  The game list says which games the collection has (`Game.manual`: its `v`, size and pages, from
 *  content/manuals.json), so a new or better manual reaches phones without an app update. Ours is
 *  fetched quietly, as every download is (the Downloader: retried, checked by its md5), with the hint
 *  books' proof (ShelfPass), checked again (a PDF, the size and pages the list says) and filed as
 *  files/Manuals/<id>.pdf (iOS: Documents/Manuals, which Android's Documents is not: android/DECISIONS.md),
 *  where Manual.url looks first; the `v` it came as is kept, and a newer one replaces it. A `v` that
 *  fails (not there, or not what the list says) is left for the day (`failed`): no fetch after fetch.
 *  The quiet sync waits for a network that costs nothing (Downloader.unmetered); a game's page opened
 *  fetches on any. Withdrawn from the list, ours goes. Removing the game from the device removes it
 *  (`forget`). Saves are never touched. */
object Manuals {
    /** Counts the manuals filed (or withdrawn) this run, ours or GOG's: the game page's row and the
     *  pause menu read the folders again on each. */
    var filed by mutableIntStateOf(0); private set
    fun didFile() { filed++ }

    private val fetching = HashSet<String>()

    val folder: File get() = File(Paths.appSupport, "Manuals")
    fun file(gameID: String) = File(folder, "$gameID.pdf")
    /** The `v` of the collection's manual on the device, per game (beside Manual.PAGE_KEY's page). In
     *  device.xml: the file it describes doesn't move to a new phone (Prefs). */
    const val VERSION_KEY = "manual.v."
    /** A version that failed, per game, as "<v> <day> <tries>" (`failed`). In device.xml. */
    const val FAILED_KEY = "manual.failed."

    /** Every installed game's manual from the collection, brought up to date: at launch and each
     *  return to the front (RootView.refreshServer), after the game list, and only on a network that
     *  costs nothing (Wi-Fi, not metered): nobody asked for these. GOG's waits for the page. */
    suspend fun sync(library: Library) {
        if (!Downloader.unmetered) return
        for (game in Catalog.all) if (library.isOnDevice(game)) collection(game)
    }

    /** A game's page opened: ours if the collection has it, else GOG's where the player owns it there. */
    suspend fun ensure(game: Game) {
        if (collection(game)) return
        if (Manual.of(game) == null) GOGAccount.fetchManual(game)
    }

    /** The game's files are gone (Library.removeFromDevice): so is our manual of it. */
    fun forget(gameID: String) {
        file(gameID).delete()
        Prefs.remove(VERSION_KEY + gameID)
        Prefs.remove(FAILED_KEY + gameID)
        Manual.reread(file(gameID))
    }

    /** The collection's manual of this game on the device and current: whether it is, after fetching
     *  it if the list names a newer one. Nothing is said either way; a failure is asked again next time
     *  (unless `failed` says to leave that version for the day), and a good file is never thrown away
     *  for a bad download. */
    private suspend fun collection(game: Game): Boolean {
        val to = file(game.id); val key = VERSION_KEY + game.id
        val have = Prefs.string(key)
        val listing = game.manual ?: run {
            // Withdrawn from the collection: ours goes (a PDF put there by hand, never recorded, stays).
            if (have != null) { forget(game.id); filed++ }
            return false
        }
        if (have == listing.v && to.exists()) return true
        if (!Paths.game(game).exists() || game.id in fetching || failed(game.id, listing.v)) return false
        fetching += game.id
        val id = game.id + "~collection"
        try {
            val pass = ShelfPass.headers()
            val fetch = Downloader.Fetch(id, "${AppLinks.server}/v1/manual/${game.id}/${listing.v}", pass, md5InETag = true)
            val got = try { Downloader.download(fetch) { _, _ -> } }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) {
                // A 404 with our token may be a refused token (its key changed): the next ask gets a new one.
                if ((e as? Downloader.StatusError)?.code == 404) {
                    if (pass["X-PC-Shelf"] != null) ShelfPass.drop()
                    fail(game.id, listing.v, certain = false)
                }
                AppLog.note("manual", "${game.id} from the collection didn't come ($e); asked again next time")
                return false
            }
            try {
                // Checked as the list says it: a PDF, its size, its sheets as PdfRenderer counts them (which
                // tools/manuals.py holds to the reader's booklet pages: no spread left in a published manual).
                val pages = Manual.countPages(got)
                if (!Manual.isPDF(got) || got.length() != listing.size || pages != listing.pages) {
                    AppLog.note("manual", "${game.id} from the collection isn't the one listed (${got.length()} bytes, ${pages ?: 0} pages); left for today")
                    fail(game.id, listing.v, certain = true)
                    return false
                }
                folder.mkdirs()
                // One step over whatever is there (a rename on one volume, as replaceItemAt).
                if (!got.renameTo(to)) {
                    AppLog.note("manual", "${game.id} couldn't be filed")
                    return false
                }
            } finally {
                got.parentFile?.deleteRecursively()          // Arrived/<id>
                Downloader.folder(id).deleteRecursively()    // its meta in Partial
            }
            Prefs.set(key, listing.v)
            Prefs.remove(FAILED_KEY + game.id)
            Manual.reread(to)
            filed++
            AppLog.note("manual", "${game.id} from the collection, v ${listing.v}, ${listing.pages} pages")
            return true
        } finally { fetching -= game.id }
    }

    /** This version of the game's manual failed today: not what the list says (`certain`), or a 404
     *  twice (the first may have been a refused token, dropped for a fresh one). Tomorrow, or a new
     *  `v`, it's asked again. */
    fun failed(gameID: String, v: String, today: Long = System.currentTimeMillis()): Boolean {
        val mark = Prefs.string(FAILED_KEY + gameID) ?: return false
        val p = mark.split(" ")
        return p.size == 3 && p[0] == v && p[1] == day(today) && (p[2].toIntOrNull() ?: 0) >= 2
    }

    fun fail(gameID: String, v: String, certain: Boolean, today: Long = System.currentTimeMillis()) {
        val d = day(today); val p = (Prefs.string(FAILED_KEY + gameID) ?: "").split(" ")
        val before = if (p.size == 3 && p[0] == v && p[1] == d) p[2].toIntOrNull() ?: 0 else 0
        Prefs.set(FAILED_KEY + gameID, "$v $d ${if (certain) 2 else before + 1}")
    }

    private fun day(ms: Long): String {
        val d = java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        return "${d.year}-${d.monthValue}-${d.dayOfMonth}"
    }
}
