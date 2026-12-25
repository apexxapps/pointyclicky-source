// Twin: Downloader.swift. iOS's background URLSession becomes (Twin's mapping) transfers in the
// app's own process, kept alive by a user-initiated data transfer job on API 34+ with Android's
// required notification; on 31-33 no foreground service, so only while the app is open, and
// leaving the app pauses a download, which carries on on the return (DownloadKeeper.kt).
// Carried on until done (5 Dec 2026, reversing 27 Nov's "works or it doesn't";
// docs/DOWNLOADS.md). iOS fetches pieces (its session hands over whole files only); Android
// streams into its own kept file, so it needs none (android/DECISIONS.md).
package app.apexx.pointyclicky.services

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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.URL
import java.net.URLDecoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/** Game downloads, carried on until they're done (5 Dec 2026: "whatever we do, needs to
 *  be bombproof"; docs/DOWNLOADS.md). This reverses 27 Nov 2026's rule (a download works or it
 *  doesn't: nothing kept, nothing tried again), which sent players back to 0% at every hiccup:
 *  Monkey Island 2 stood at 6% for a player in Spain.
 *  - Every byte that has come down and checked out is kept, in Partial/<id>/data, until the game
 *    is in, the player stops it, or it has been left for 14 days.
 *  - A download keeps trying for as long as the player hasn't stopped it: no connection is
 *    "Waiting for a connection…" (Installs.watch), and it goes on by itself when it's back.
 *  - Nothing is stitched from two files: every answer is checked against the first one's size
 *    and validator (ETag, else Last-Modified); a change starts again.
 *  - A finished file is checked (an md5, when the source gives one) before it's handed over; one
 *    that fails is fetched again, and twice is the end.
 *  - The app ending is no end: Installer's jobs carry every download that hadn't ended on at the
 *    next launch. On API 34+ the process is kept while a download runs (DownloadKeeper); on 31-33
 *    leaving the app pauses it (nothing deleted) and the return carries it on. */
object Downloader {
    class StatusError(val code: Int) : IOException("Download failed (HTTP $code).")
    /** The transfer was stopped (the player's stop): quiet, as iOS's NSURLErrorCancelled. */
    class Cancelled : CancellationException("cancelled")
    /** No tokens to sign GOG's requests with (signed out): waiting won't change it. */
    class SignedOut : IOException("not signed in")

    /** Where finished files wait to be filed, one folder per game. */
    val arrived: File get() = File(Paths.appSupport, "Arrived")
    /** Where a download's bytes gather until the file is whole (docs/DOWNLOADS.md). */
    val partial: File get() = File(Paths.appSupport, "Partial")

    /** A Windows installer's .bin parts download under their own ids ("gk2~part1"). */
    fun partID(gameID: String, n: Int) = "$gameID~part$n"
    /** A GOG per-file download's lanes ("monkey~cs1"…): never filed as a game. */
    fun laneID(gameID: String, n: Int) = "$gameID~cs$n"
    fun isPart(id: String) = id.contains("~")
    fun isLane(id: String) = id.contains("~cs")
    /** The game a download, part or lane belongs to. */
    fun game(of: String) = of.substringBefore("~").substringBefore("#")
    fun partFolders(gameID: String): List<File> =
        (arrived.listFiles() ?: emptyArray()).filter { it.name.startsWith("$gameID~part") }.sortedBy { it.name }
    /** Everything a game's download has kept, gone: its file and a split installer's parts
     *  (Arrived), the bytes still gathering (Partial), a per-file fetch's folder (GOGContent).
     *  The one place that removes them: a stop (`cancel`), an install that ended with what came
     *  down of no more use (Installer.finish), and a file once it's filed (Installer.fileDownload). */
    fun clear(gameID: String) {
        for (root in listOf(arrived, partial))
            (root.listFiles() ?: emptyArray()).filter { it.name == gameID || it.name.startsWith("$gameID~") }.forEach { it.deleteRecursively() }
        File(GOGContent.fetching, gameID).deleteRecursively()
    }

    /** Kept downloads left untouched this long, with no install carrying them on, are deleted at
     *  launch: long enough for a holiday or a week offline, short enough that a game given up on
     *  doesn't sit unseen in a few GB of the phone (iOS's `abandoned`). */
    const val ABANDONED_MS = 14L * 86_400_000

    // MARK: What to fetch

    /** One file to bring down (iOS's Fetch): `renew` hands over a fresh link when the old one is
     *  refused (GOG's are signed); `md5` is the whole file's when the source says, `md5InETag` says
     *  the server's ETag is its md5 (ours: R2's). `room`: what else must fit once it's here. */
    class Fetch(
        val id: String,
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val renew: (suspend () -> String?)? = null,
        val md5: String? = null,
        val md5InETag: Boolean = false,
        val room: (Long) -> Long = { 0L },
    )

    /** What a download's folder says about it. */
    data class Meta(val url: String, val total: Long, val validator: String?, val name: String, val ranged: Boolean, val done: Boolean = false) {
        fun encode() = JSONObject().put("url", url).put("total", total).put("validator", validator ?: JSONObject.NULL)
            .put("name", name).put("ranged", ranged).put("done", done).toString()
        companion object {
            fun decode(s: String) = runCatching {
                val j = JSONObject(s)
                Meta(j.getString("url"), j.getLong("total"), if (j.isNull("validator")) null else j.getString("validator"),
                    j.getString("name"), j.getBoolean("ranged"), j.optBoolean("done"))
            }.getOrNull()
        }
    }

    /** Five refusals in a row, each with a fresh link and no byte between: the source has said no. */
    const val REFUSALS_ALLOWED = 5

    fun folder(id: String) = File(partial, id)
    fun dataFile(id: String) = File(folder(id), "data")
    private fun metaFile(id: String) = File(folder(id), "meta.json")
    fun loadMeta(id: String): Meta? = runCatching { Meta.decode(metaFile(id).readText()) }.getOrNull()
    private fun saveMeta(m: Meta, id: String) {
        folder(id).mkdirs()
        val tmp = File(folder(id), "meta.json.tmp")
        tmp.writeText(m.encode()); tmp.renameTo(metaFile(id))
    }
    /** The finished file a download left in Arrived, if it's there. */
    fun arrivedFile(id: String): File? = File(arrived, id).listFiles()?.firstOrNull { !it.name.startsWith(".") && !it.name.endsWith(PARTIAL) }

    // MARK: Being online, pausing, trying again

    /** Whether the phone has a way out (Installs' ConnectivityManager); a test sets its own. */
    @Volatile var online: () -> Boolean = { Installs.online }
    /** The way out costs nothing to use freely (Installs.unmetered): what nobody asked for (Manuals.sync) waits for it. */
    val unmetered: Boolean get() = Installs.unmetered

    /** The player stopped this game's install (or left the app on 31-33: paused): the work ends here, quietly. */
    fun checkStopped(game: String) { if (Installs.isStopped(game) || DownloadKeeper.isPaused(game)) throw Cancelled() }

    suspend fun waitForConnection(game: String) {
        while (!online()) { checkStopped(game); delay(1000) }
    }

    /** The current pause, doubled for next time (to a minute), looking for a stop every half second. */
    class Backoff { var seconds = 1.0 }
    /** The shortest pause (tests shorten it). */
    @Volatile var pauseUnitMs = 1000L

    suspend fun pause(b: Backoff, game: String) {
        val until = System.currentTimeMillis() + (b.seconds * pauseUnitMs).toLong()
        b.seconds = minOf(b.seconds * 2, 60.0)
        while (System.currentTimeMillis() < until) { checkStopped(game); delay(minOf(500L, pauseUnitMs)) }
        waitForConnection(game)
    }

    /** An error the connection caused, worth trying again after a pause (iOS's `passing`). */
    fun passing(e: Throwable): Boolean = when (e) {
        is StatusError -> e.code >= 500 || e.code == 429 || e.code == 408
        is SignedOut -> false
        is CancellationException -> false
        is SocketException, is UnknownHostException, is ConnectException, is NoRouteToHostException,
        is InterruptedIOException, is SSLException, is java.io.EOFException, is ShortRead -> true
        else -> false
    }
    /** The phone is out of room (a write that failed for it). */
    fun isNoSpace(e: Throwable): Boolean = e is Installer.InstallError.NoSpace ||
        (e is IOException && ((e.message ?: "").contains("ENOSPC") || (e.message ?: "").contains("No space left")))
    /** An error as the install's end should take it: the phone's room is said as such (and keeps what's here). */
    fun plain(e: Throwable): Throwable = if (isNoSpace(e) && e !is Installer.InstallError) Installer.InstallError.NoSpace(Installer.noRoom(32L shl 20)?.let { it.first - it.second } ?: (32L shl 20)) else e

    /** An answer that ended before its length. */
    class ShortRead : IOException("short read")

    /** Runs `work` until it gets through the connection's trouble: an error that isn't the
     *  connection's is thrown at once, a stop ends it. */
    suspend fun <T> patiently(game: String, work: suspend () -> T): T {
        val b = Backoff()
        while (true) {
            checkStopped(game)
            waitForConnection(game)
            try { return work() } catch (e: Throwable) { if (!passing(e)) throw e; pause(b, game) }
        }
    }

    /** The game whose install is under way on this coroutine: every question on its way to GOG is
     *  asked patiently (iOS's TaskLocal `installing`). */
    class Installing(val game: String) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<Installing>
    }
    suspend fun installing(): String? = kotlin.coroutines.coroutineContext[Installing]?.game

    // MARK: The transfers

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<File>>()
    /** Bytes so far and expected, by transfer, for the notification (DownloadKeeper). */
    val progress = ConcurrentHashMap<String, Pair<Long, Long>>()
    private var library: Library? = null
    private var filedArrived = false

    /** At launch: a GOG piece nobody waits for is swept, long-abandoned downloads are deleted, and
     *  files that finished before and weren't filed are filed now (with the jobs carried on). */
    fun start(library: Library) {
        this.library = library
        sweep()
        sweepTemporary()
        fileArrived()
    }

    /** iOS sweeps the system's own copies of a download's bytes (`tmp/CFNetworkDownload_*.tmp`),
     *  which nothing can carry on from once their resume data has gone. Android's transfer keeps
     *  no copy of its own: what can carry on is a kept folder's `data` and `meta.json` (and an
     *  Arrived file), swept by `sweep`'s 14 days. Its twin of iOS's leftovers is anything else in a
     *  `Partial/<id>` folder (a `meta.json.tmp` from a write the app was killed in): no download
     *  reads it. Taken stock of before any transfer of this run (`start`): it goes when no
     *  transfer is going, or only once untouched for 14 days while one is. Returns the names gone. */
    fun sweepTemporary(now: Long = System.currentTimeMillis()): List<String> {
        val gone = ArrayList<String>()
        val busy = jobs.isNotEmpty()
        for (folder in partial.listFiles() ?: emptyArray()) {
            for (f in folder.listFiles() ?: emptyArray()) {
                if (f.name == "data" || f.name == "meta.json") continue
                if (busy && now - lastTouched(f) <= ABANDONED_MS) continue
                if (f.deleteRecursively()) { gone += "${folder.name}/${f.name}"; AppLog.note("downloader", "${folder.name}/${f.name} (no download needs it): deleted") }
            }
        }
        return gone
    }

    /** A GOG lane's leftovers, a `.partial` of the old downloader, and what's been left untouched
     *  for 14 days with no job carrying it on: gone. Returns the games something was swept for. */
    fun sweep(now: Long = System.currentTimeMillis()): Set<String> {
        val swept = HashSet<String>()
        val jobs = Installer.jobs().keys
        for (f in arrived.listFiles() ?: emptyArray()) {
            if (isLane(f.name) || f.listFiles()?.any { it.name.endsWith(PARTIAL) } == true) { f.deleteRecursively(); swept += game(f.name) }
        }
        for (root in listOf(partial, arrived, GOGContent.fetching)) {
            for (f in root.listFiles() ?: emptyArray()) {
                if (game(f.name) in jobs) continue
                if (now - lastTouched(f) > ABANDONED_MS) { AppLog.note("downloader", "${f.name} left for 14 days: deleted"); f.deleteRecursively(); swept += game(f.name) }
            }
        }
        return swept
    }

    /** The newest modification of a folder or anything in it. */
    fun lastTouched(f: File): Long = f.walkTopDown().maxOfOrNull { it.lastModified() } ?: 0L

    /** Files that finished in an earlier run and weren't filed yet, filed now, unless a job will
     *  carry that game on (Installer.carryOn, which finds the file kept). Only once the game list
     *  is here to recognise them by. */
    fun fileArrived() {
        val library = library ?: return
        if (Catalog.isEmpty || filedArrived) return
        filedArrived = true
        val jobs = Installer.jobs()
        for (folder in arrived.listFiles() ?: emptyArray()) {
            val id = folder.name
            if (isPart(id) || id in jobs) continue
            for (file in folder.listFiles() ?: emptyArray()) {
                if (file.name.endsWith(PARTIAL) || file.name.startsWith(".")) continue
                CoroutineScope(Dispatchers.Main).launch { Installer.takeArrived(file, id, library) }
            }
        }
        CoroutineScope(Dispatchers.Main).launch { Installer.carryOn(library) }
    }

    /** One transfer under a name at a time, tied to its caller (Twin's continuation row): an older
     *  one still going (its caller gone) is ended and waited for first; a caller that stops
     *  waiting takes its transfer with it; progress reaches only the name's current caller. */
    private suspend fun run(id: String, progress: (Long, Long) -> Unit, work: suspend ((Long, Long) -> Unit) -> File): File {
        NotificationAsk.firstDownload()
        val done = CompletableDeferred<File>()
        waiters[id] = done
        try { jobs.remove(id)?.let { it.cancel(Cancelled()); it.join() } }
        catch (e: CancellationException) { waiters.remove(id, done); throw e }
        val toCaller: (Long, Long) -> Unit = { w, t -> if (waiters[id] === done) progress(w, t) }
        val job = scope.launch {
            try { done.complete(work(toCaller)) }
            catch (e: Throwable) { done.completeExceptionally(if (e is CancellationException) Cancelled() else e) }
            finally {
                this@Downloader.progress.remove(id)
                jobs.remove(id, coroutineContext.job)
                DownloadKeeper.update()
            }
        }
        jobs[id] = job
        DownloadKeeper.update()
        try { return done.await() }
        catch (e: CancellationException) { job.cancel(Cancelled()); throw e }
        finally { waiters.remove(id, done) }
    }

    /** A GOG per-file piece (GOGContent): one small thing, once; GOGContent checks it and asks
     *  again itself. Returns the file, in Arrived/<lane>/. */
    suspend fun download(url: String, gameID: String, headers: Map<String, String> = emptyMap(),
                         progress: (Long, Long) -> Unit): File = run(gameID, progress) { p -> transferring(url, gameID, headers, p) }

    /** Brings `fetch` down, carrying on from whatever was kept, and returns the whole, checked
     *  file in Arrived/<id>/; the caller files it, and `clear` removes it. Throws only for a stop,
     *  an honest end the player is told of (no room, refused, damaged), or a file that isn't there. */
    suspend fun download(fetch: Fetch, progress: (Long, Long) -> Unit): File = run(fetch.id, progress) { p -> resuming(fetch, p) }

    /** A whole file's transfer; a test puts a fake in its place (DownloaderTest). */
    internal var resuming: suspend (Fetch, (Long, Long) -> Unit) -> File = { f, p -> resumable(f, p) }

    /** A lane's transfer; a test puts a fake in its place (DownloaderTest). */
    internal var transferring: suspend (String, String, Map<String, String>, (Long, Long) -> Unit) -> File =
        { url, id, headers, progress -> once(url, id, headers, progress) }

    /** The transfers under way, by name (a test's eye; the keeper asks Installs.downloading). */
    val active: Set<String> get() = jobs.keys

    /** The player stopped this game's install (Installs.stop): every transfer for it is cancelled,
     *  and whatever had come down is deleted. `endsNow`: nothing is left to cancel, so the stop is
     *  over now (never a bar left saying Stopping…). */
    fun cancel(gameID: String, endsNow: Boolean) {
        val mine = jobs.filterKeys { game(it) == gameID }
        AppLog.note("downloader", "stop $gameID: ${mine.size} of ${jobs.size} transfers")
        mine.values.forEach { it.cancel(Cancelled()) }
        if (mine.isEmpty() && endsNow) launchMain { Installer.finish(gameID, Installer.End.Failed(Cancelled())) }
        scope.launch {
            mine.values.forEach { it.join() }
            clear(gameID)
        }
    }

    /** Leaving the app on 31-33 (DownloadKeeper): every transfer ends, and nothing is deleted.
     *  Each install's route sees `Cancelled` and ends quietly; its job stays, and the return
     *  carries it on (Installer.carryOn). */
    fun pauseAll() {
        AppLog.note("downloader", "pausing ${jobs.size} transfers: the app was left")
        jobs.values.forEach { it.cancel(Cancelled()) }
    }

    // MARK: One file, carried on until it's here

    private const val PARTIAL = ".partial"

    private sealed class Round {
        class Done(val file: File) : Round()
        data object Refused : Round()
        data object Changed : Round()
        data object Damaged : Round()
        data object Busy : Round()
    }

    private class Refusal : IOException("refused")
    private class Changed : IOException("changed")

    private suspend fun resumable(f: Fetch, progress: (Long, Long) -> Unit): File {
        val id = f.id; val game = game(id)
        loadMeta(id)?.let { m -> if (m.done) arrivedFile(id)?.let { return it } }
        var url = f.url
        var refusals = 0; var damaged = 0
        val b = Backoff()
        while (true) {
            kotlin.coroutines.coroutineContext.ensureActive()
            checkStopped(game)
            waitForConnection(game)
            val before = kept(id)
            val r = try { round(f, url, progress) } catch (e: Throwable) { if (passing(e)) Round.Busy else throw plain(e) }
            when (r) {
                is Round.Done -> return r.file
                Round.Refused -> {
                    refusals++
                    val renew = f.renew ?: throw StatusError(403)       // our own server has no other link: its refusal is its answer
                    if (refusals > REFUSALS_ALLOWED) throw Installer.InstallError.NotHandedOver(title(game))
                    AppLog.note("downloader", "$id refused ($refusals): a fresh link")
                    val fresh = patiently(game) { renew() }
                    if (fresh != null) url = fresh else pause(b, game)
                    continue
                }
                Round.Changed -> { AppLog.note("downloader", "$id changed at the source: starting again"); wipe(id) }
                Round.Damaged -> {
                    damaged++
                    AppLog.warn("downloader", "$id didn't check out ($damaged)")
                    wipe(id)
                    if (damaged >= 2) throw Installer.InstallError.DamagedDownload(title(game))
                }
                Round.Busy -> {}
            }
            if (kept(id) > before) { b.seconds = 1.0; refusals = 0 } else pause(b, game)
        }
    }

    fun title(game: String) = Catalog.game(game)?.shortTitle ?: "The game"

    private fun kept(id: String) = maxOf(0L, dataFile(id).length())

    private fun wipe(id: String) { folder(id).deleteRecursively(); File(arrived, id).deleteRecursively() }

    /** One go: the probe, then the rest of the file from what's kept (`Range: bytes=<kept>-`). */
    private suspend fun round(f: Fetch, url: String, progress: (Long, Long) -> Unit): Round {
        val id = f.id; val game = game(id)
        val head = try { probe(url, f.headers) } catch (e: Refusal) { return Round.Refused }
        var meta = loadMeta(id)
        // Where the source gives the whole file's md5 (GOG), that and the size are its identity: a fresh
        // link may come from another CDN with its own validator, and the md5 decides at the end.
        val strict = f.md5 == null
        if (meta != null && (meta.total != head.total || meta.ranged != head.ranged ||
                (strict && meta.validator != null && head.validator != null && meta.validator != head.validator) || (meta.done && arrivedFile(id) == null))) {
            AppLog.note("downloader", "$id isn't what was kept (${meta.total}/${meta.validator} now ${head.total}/${head.validator}): starting again")
            wipe(id); meta = null
        }
        var m = (meta ?: Meta(url, head.total, head.validator, head.name, head.ranged)).copy(url = url)
        if (m.validator == null || !strict) m = m.copy(validator = head.validator)
        saveMeta(m, id)
        if (m.done) arrivedFile(id)?.let { return Round.Done(it) }
        val data = dataFile(id)
        if (!m.ranged) data.delete()        // a server that won't send part of a file: whole, from the start, each time
        if (m.total > 0 && data.length() > m.total) data.delete()
        val have = kept(id)
        Installer.noRoom((m.total - have) + f.room(m.total))?.let { throw Installer.InstallError.NoSpace(it.first - it.second) }
        if (m.total < 0 || have < m.total) {
            try { stream(f, url, m, progress) }
            catch (e: Refusal) { return Round.Refused }
            // An answer that wasn't the rest of the file: the next round's probe says whether the file
            // changed (then what's kept goes); one odd answer never throws away what's kept (iOS's rule).
            catch (e: Changed) { return Round.Busy }
        }
        checkStopped(game)
        if (m.total > 0 && data.length() != m.total) return Round.Busy
        val want = f.md5?.lowercase() ?: if (f.md5InETag) m.validator?.trim('"')?.lowercase()?.takeIf { it.length == 32 && it.all { c -> c in "0123456789abcdef" } } else null
        if (want != null && md5(data) != want) return Round.Damaged
        val dir = File(arrived, id); dir.deleteRecursively(); dir.mkdirs()
        val file = File(dir, m.name)
        if (!data.renameTo(file)) throw IOException("couldn't keep the download")
        saveMeta(m.copy(total = file.length(), done = true), id)
        return Round.Done(file)
    }

    data class Probe(val total: Long, val validator: String?, val name: String, val ranged: Boolean)

    /** One answer's first byte and headers: what the file is, and whether the server sends parts. */
    private fun probe(url: String, headers: Map<String, String>): Probe {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 30_000; c.readTimeout = 30_000
        for ((k, v) in headers) c.setRequestProperty(k, v)
        c.setRequestProperty("Range", "bytes=0-0")
        try {
            val code = c.responseCode
            if (code in listOf(401, 403, 410)) throw Refusal()
            if (code != 200 && code != 206) throw StatusError(code)
            val validator = c.getHeaderField("ETag") ?: c.getHeaderField("Last-Modified")
            val name = suggestedName(c, url)
            if (code == 206) contentRange(c.getHeaderField("Content-Range"))?.let { if (it.third > 0) return Probe(it.third, validator, name, true) }
            val length = c.contentLengthLong
            return Probe(if (length > 0) length else -1, validator, name, false)
        } finally { c.disconnect() }
    }

    /** "bytes 0-0/1138170508": the first, last and total. */
    fun contentRange(v: String?): Triple<Long, Long, Long>? {
        val m = Regex("bytes (\\d+)-(\\d+)/(\\d+)").find(v ?: return null) ?: return null
        return Triple(m.groupValues[1].toLong(), m.groupValues[2].toLong(), m.groupValues[3].toLong())
    }

    /** The rest of the file onto `data`, from its end; every answer checked against what's kept. */
    private suspend fun stream(f: Fetch, url: String, m: Meta, progress: (Long, Long) -> Unit) {
        val id = f.id; val game = game(id)
        val data = dataFile(id)
        val from = maxOf(0L, data.length())
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 60_000; c.readTimeout = 60_000      // a silent connection: this try ends, and the next carries on
        c.instanceFollowRedirects = true
        for ((k, v) in f.headers) c.setRequestProperty(k, v)
        if (m.ranged) c.setRequestProperty("Range", "bytes=$from-")
        try {
            val code = c.responseCode
            if (code in listOf(401, 403, 410)) throw Refusal()
            if (code == 404) throw StatusError(404)
            if (code == 416) throw Changed()
            if (m.ranged) {
                if (code == 200) throw Changed()            // the whole file where its rest was asked: ranges refused, or it changed
                if (code != 206) throw StatusError(code)
                val r = contentRange(c.getHeaderField("Content-Range"))
                if (r == null || r.first != from || r.third != m.total) throw Changed()
                val etag = c.getHeaderField("ETag")
                if (m.validator != null && (m.validator.startsWith("\"") || m.validator.startsWith("W/")) && etag != null && etag != m.validator) throw Changed()
            } else if (code != 200) throw StatusError(code)
            var written = from
            var lastTold = 0L
            c.inputStream.use { input ->
                FileOutputStream(data, m.ranged).use { out ->
                    val buf = ByteArray(256 shl 10)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        checkStopped(game)
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        val now = System.nanoTime()
                        if (now - lastTold > 100_000_000) {
                            lastTold = now
                            this.progress[id] = written to m.total
                            progress(written, m.total)
                        }
                    }
                    out.fd.sync()
                }
            }
            this.progress[id] = written to m.total
            progress(written, m.total)
            if (m.total > 0 && written < m.total) throw ShortRead()
        } finally { c.disconnect() }
    }

    /** A file's md5, read in 8 MiB blocks. */
    fun md5(file: File): String {
        val h = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buf = ByteArray(8 shl 20)
            while (true) { val n = input.read(buf); if (n < 0) break; h.update(buf, 0, n) }
        }
        return h.digest().joinToString("") { "%02x".format(it) }
    }

    // MARK: A lane's single transfer (GOGContent's pieces)

    private suspend fun once(url: String, id: String, headers: Map<String, String>, progress: (Long, Long) -> Unit): File {
        val folder = File(arrived, id)
        folder.deleteRecursively()
        folder.mkdirs()
        val game = game(id)
        try {
            kotlin.coroutines.coroutineContext.ensureActive()
            checkStopped(game)
            return fetchOnce(url, folder, headers, game, id, progress)
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e
        }
    }

    private suspend fun fetchOnce(url: String, folder: File, headers: Map<String, String>, game: String, id: String,
                                  progress: (Long, Long) -> Unit): File {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 60_000; c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        // A caller's own byte range (a GOG generation 1 piece).
        for ((k, v) in headers) c.setRequestProperty(k, v)
        try {
            val code = c.responseCode
            if (code != 200 && code != 206) throw StatusError(code)
            val name = suggestedName(c, url)
            val target = File(folder, name + PARTIAL)
            val length = c.contentLengthLong
            val expected = if (length > 0) length else -1L
            var written = 0L
            c.inputStream.use { input ->
                FileOutputStream(target).use { out ->
                    val buf = ByteArray(256 shl 10)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        checkStopped(game)
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                    }
                }
            }
            this.progress[id] = written to expected
            progress(written, expected)
            if (expected > 0 && written < expected) throw ShortRead()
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
