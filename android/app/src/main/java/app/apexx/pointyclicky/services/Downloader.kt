// Twin: Downloader.swift. iOS's background URLSession becomes (Twin's mapping) transfers in the
// app's own process, kept alive by a user-initiated data transfer job on API 34+ with Android's
// required notification; on 31-33 no foreground service, so only while the app is open (DownloadKeeper.kt). Never
// resumed (Twin's Settled list, Simon 27 Nov 2026: a download works or it doesn't).
package app.apexx.pointyclicky.services

import android.util.Log
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/** Game downloads, straight to disk, with progress. A download keeps going whatever the player
 *  does (9 Nov 2026):
 *  - The app in the background (another app, the home screen, a call): on API 34+ the transfer
 *    goes on in the process, which Android keeps while the download's job runs, notification
 *    showing (DownloadKeeper). On 31-33 there's no job and no foreground service (Twin's Settled
 *    list), so leaving the app stops the download, nothing kept, and the return says so.
 *  - Android ending the process anyway, or a dropped connection (silent for a minute): the
 *    download fails and nothing of it is kept; the game's page offers it again. A download works
 *    or it doesn't: nothing is ever resumed from a part or tried again (27 Nov 2026: no
 *    partial downloads, no carrying on, no orphaned parts: `clear`), and a launch sweeps whatever
 *    a killed app left (`sweep`). The one exception is a GOG piece (a few MB of a per-file
 *    fetch), which GOGContent asks for up to three times, across GOG's CDNs, each try from nothing.
 *  - The app ended while unpacking: the finished file waits in Arrived and is filed at the next launch. */
object Downloader {
    class StatusError(val code: Int) : IOException("Download failed (HTTP $code).")
    /** The transfer was stopped (the player's stop): quiet, as iOS's NSURLErrorCancelled. */
    class Cancelled : CancellationException("cancelled")

    /** Where finished files wait to be filed, one folder per game. */
    val arrived: File get() = File(Paths.appSupport, "Arrived")

    /** A Windows installer's .bin parts download under their own ids ("gk2~part1"). */
    fun partID(gameID: String, n: Int) = "$gameID~part$n"
    /** A GOG per-file download's lanes ("monkey~cs1"…): never filed as a game. */
    fun laneID(gameID: String, n: Int) = "$gameID~cs$n"
    fun isPart(id: String) = id.contains("~")
    fun isLane(id: String) = id.contains("~cs")
    fun partFolders(gameID: String): List<File> =
        (arrived.listFiles() ?: emptyArray()).filter { it.name.startsWith("$gameID~part") }.sortedBy { it.name }
    /** Everything a game's download has put in Arrived, gone: its own folder and a split
     *  installer's part folders. The one place that removes them: a stop (`cancel`), every install
     *  that ends without the game in (Installer.finish), and a file once it's filed
     *  (Installer.fileDownload). */
    fun clear(gameID: String) {
        File(arrived, gameID).deleteRecursively()
        partFolders(gameID).forEach { it.deleteRecursively() }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<File>>()
    /** Bytes so far and expected, by transfer, for the notification (DownloadKeeper). */
    val progress = ConcurrentHashMap<String, Pair<Long, Long>>()
    private var library: Library? = null
    private var filedArrived = false

    /** At launch: files that finished before and weren't filed are filed now; anything a killed
     *  app left half done is swept (never carried on). */
    fun start(library: Library) {
        this.library = library
        // A swept install is over: where its copy was to come from is forgotten with it, so a later
        // import of that game from files isn't recorded as GOG's or ours (Installer.expect).
        sweep().forEach(Installer::forgetExpected)
        fileArrived()
    }

    /** A piece of a per-file download, a download cut short, any GOG per-file install the last
     *  run left half done, and a split installer's parts whose setup file never finished: gone.
     *  Only finished downloads stay, to be filed (a setup file with its parts). Nothing is running
     *  at a launch (the transfers are this process's own), so everything here is the last run's.
     *  Returns the games something was swept for. */
    fun sweep(): Set<String> {
        val swept = HashSet<String>()
        val folders = arrived.listFiles() ?: emptyArray()
        for (f in folders) {
            if (isLane(f.name) || f.listFiles()?.any { it.name.endsWith(PARTIAL) } == true) {
                f.deleteRecursively(); swept += f.name.substringBefore("~")
            }
        }
        // Parts wait for their setup file only: without one that finished, nothing will ever ask for them.
        for (f in folders) {
            if (!f.exists() || !isPart(f.name) || isLane(f.name)) continue
            val game = f.name.substringBefore("~")
            if (File(arrived, game).listFiles().isNullOrEmpty()) { f.deleteRecursively(); swept += game }
        }
        GOGContent.fetching.listFiles()?.forEach { swept += it.name }
        GOGContent.fetching.deleteRecursively()
        return swept
    }

    /** Files that finished in an earlier run and weren't filed yet, filed now. Only once the
     *  game list is here to recognise them by. */
    fun fileArrived() {
        val library = library ?: return
        if (Catalog.isEmpty || filedArrived) return
        filedArrived = true
        for (folder in arrived.listFiles() ?: emptyArray()) {
            val id = folder.name
            if (isPart(id)) continue
            for (file in folder.listFiles() ?: emptyArray()) {
                if (file.name.endsWith(PARTIAL)) continue
                CoroutineScope(Dispatchers.Main).launch { Installer.takeArrived(file, id, library) }
            }
        }
    }

    /** Downloads `url` for a game. Returns the file, in Arrived/<game>/; the caller removes its
     *  folder once it's filed. Progress is (written, expected); expected is -1 when unknown. */
    suspend fun download(url: String, gameID: String, headers: Map<String, String> = emptyMap(),
                         progress: (Long, Long) -> Unit): File {
        NotificationAsk.firstDownload()
        val done = CompletableDeferred<File>()
        // One transfer under a name: an older one still going (its caller gone) is ended first, so
        // two never write one game's bar or one lane's folder (Twin: one writer per install). Ended
        // and waited for: its last act deletes the name's folder, which must not be the new one's.
        // (The wait is as long as the old one's read: a moment, or up to the minute's timeout if
        // its connection had gone silent. A stop waits the same way.)
        waiters[gameID] = done
        try { jobs.remove(gameID)?.let { it.cancel(Cancelled()); it.join() } }
        catch (e: CancellationException) { waiters.remove(gameID, done); throw e }
        // Progress reaches the caller only while it is this name's waiter (iOS: through its Waiter).
        val toCaller: (Long, Long) -> Unit = { w, t -> if (waiters[gameID] === done) progress(w, t) }
        val job = scope.launch {
            try { done.complete(transferring(url, gameID, headers, toCaller)) }
            catch (e: Throwable) { done.completeExceptionally(if (e is CancellationException) Cancelled() else e) }
            finally {
                this@Downloader.progress.remove(gameID)
                jobs.remove(gameID, coroutineContext.job)
                DownloadKeeper.update()
            }
        }
        jobs[gameID] = job
        DownloadKeeper.update()
        // The transfer and its caller live and die together: a caller that stops waiting (its
        // coroutine cancelled) takes its transfer with it, never leaving it running for nobody.
        try { return done.await() }
        catch (e: CancellationException) { job.cancel(Cancelled()); throw e }
        finally { waiters.remove(gameID, done) }
    }

    /** The transfer itself; a test puts a fake in its place (DownloaderTest). */
    internal var transferring: suspend (String, String, Map<String, String>, (Long, Long) -> Unit) -> File =
        { url, id, headers, progress -> transfer(url, id, headers, progress) }

    /** The transfers under way, by name (a test's eye; the keeper asks Installs.downloading). */
    val active: Set<String> get() = jobs.keys

    /** The player stopped this game's install (Installs.stop): every transfer for it, its parts
     *  and GOG's pieces included, is cancelled, and whatever had come down is deleted.
     *  `endsNow`: the game was still downloading, so if nothing is left to cancel the stop is
     *  over now (never a bar left saying Stopping…). */
    fun cancel(gameID: String, endsNow: Boolean) {
        val mine = jobs.filterKeys { it == gameID || it.startsWith("$gameID~") }
        Log.i("downloader", "stop $gameID: ${mine.size} of ${jobs.size} transfers")
        mine.values.forEach { it.cancel(Cancelled()) }
        if (mine.isEmpty() && endsNow) launchMain { Installer.finish(gameID, Installer.End.Failed(Cancelled())) }
        scope.launch {
            mine.values.forEach { it.join() }
            clear(gameID)
        }
    }

    // MARK: The transfer

    private const val PARTIAL = ".partial"

    /** One try, from nothing: no retries, no resume. Any failure (a dropped connection, a stop, the
     *  server) takes everything of it with it. (A GOG piece's three tries are GOGContent's own,
     *  each a new transfer here: the header's one exception.) */
    private suspend fun transfer(url: String, id: String, headers: Map<String, String>, progress: (Long, Long) -> Unit): File {
        val folder = File(arrived, id)
        folder.deleteRecursively()
        folder.mkdirs()
        val game = id.substringBefore("~")
        try {
            kotlin.coroutines.coroutineContext.ensureActive()
            if (Installs.isStopped(game)) throw Cancelled()
            return fetch(url, folder, headers, game, id, progress)
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e
        }
    }

    private suspend fun fetch(url: String, folder: File, headers: Map<String, String>, game: String, id: String,
                              progress: (Long, Long) -> Unit): File {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 60_000; c.readTimeout = 60_000      // a silent connection: the download fails
        c.instanceFollowRedirects = true
        // A caller's own byte range (a GOG generation 1 piece) is a request, not a resume.
        for ((k, v) in headers) c.setRequestProperty(k, v)
        try {
            val code = c.responseCode
            // 206: the caller's own range (a GOG generation 1 file, GOGContent).
            if (code != 200 && code != 206) throw StatusError(code)
            val name = suggestedName(c, url)
            val target = File(folder, name + PARTIAL)
            val length = c.contentLengthLong
            val expected = if (length > 0) length else -1L
            var written = 0L
            var lastTold = 0L
            c.inputStream.use { input ->
                FileOutputStream(target).use { out ->
                    val buf = ByteArray(256 shl 10)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        // Stopped (Installs.stop): this very transfer ends here.
                        if (Installs.isStopped(game)) throw Cancelled()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        val now = System.nanoTime()
                        if (now - lastTold > 100_000_000) {
                            lastTold = now
                            this.progress[id] = written to expected
                            progress(written, expected)
                        }
                    }
                }
            }
            this.progress[id] = written to expected
            progress(written, expected)
            if (expected > 0 && written < expected) throw IOException("short read")
            val keep = File(folder, name)
            if (!target.renameTo(keep)) throw IOException("couldn't keep the download")
            return keep
        } finally { c.disconnect() }
    }

    /** The server's name for the file (Content-Disposition), else the address's last part. */
    private fun suggestedName(c: HttpURLConnection, url: String): String {
        c.getHeaderField("Content-Disposition")?.let { d ->
            Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(d)?.let { return clean(URLDecoder.decode(it.groupValues[1], "UTF-8")) }
            Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(d)?.let { return clean(it.groupValues[1]) }
        }
        val last = c.url.path.substringAfterLast('/').ifEmpty { URL(url).path.substringAfterLast('/') }
        return clean(URLDecoder.decode(last, "UTF-8")).ifEmpty { "download.zip" }
    }

    private fun clean(n: String) = n.substringAfterLast('/').substringAfterLast('\\').trim().ifEmpty { "download.zip" }

    private fun launchMain(block: suspend () -> Unit) { CoroutineScope(Dispatchers.Main).launch { block() } }
}
