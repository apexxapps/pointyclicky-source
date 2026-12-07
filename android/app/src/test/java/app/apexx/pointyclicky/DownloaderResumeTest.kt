// Downloads carried on until done (5 Dec 2026; docs/DOWNLOADS.md), against a local server:
// what came down is kept and carried on from, never stitched from two files, checked before it's
// handed over; a stop takes it all; a launch sweeps only what was left 14 days. The device proof
// is DownloadTest's (-dl-test) against tools/dltest/server.py; these hold the rules in every check.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Downloader
import app.apexx.pointyclicky.services.GOGContent
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Prefs
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest

class DownloaderResumeTest {
    private var body = ByteArray(600_000) { (it * 7 % 251).toByte() }
    private val other = ByteArray(600_000) { (it * 13 % 241).toByte() }
    private val asked = java.util.Collections.synchronizedList(ArrayList<String?>())
    /** What the server does: how many answers to cut half-way, refuse, or serve whole. */
    @Volatile private var cut = 0
    @Volatile private var refuse = 0
    @Volatile private var ranges = true
    @Volatile private var lie = false          // an ETag that isn't the body's md5
    private lateinit var server: HttpServer
    private lateinit var root: File
    private fun url(path: String) = "http://127.0.0.1:${server.address.port}/$path"
    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

    private fun serve(x: HttpExchange) {
        val range = x.requestHeaders.getFirst("Range")
        asked += range
        if (x.requestURI.path != "/game.zip") { x.sendResponseHeaders(404, -1); x.close(); return }
        if (refuse > 0) { refuse--; x.sendResponseHeaders(403, -1); x.close(); return }
        val b = body
        x.responseHeaders.add("ETag", "\"" + (if (lie) "0".repeat(32) else md5(b)) + "\"")
        var from = 0; var to = b.size - 1; var code = 200
        if (range != null && ranges) {
            val m = Regex("bytes=(\\d+)-(\\d*)").find(range)!!
            from = m.groupValues[1].toInt(); to = m.groupValues[2].toIntOrNull()?.coerceAtMost(b.size - 1) ?: (b.size - 1)
            code = 206
            x.responseHeaders.add("Content-Range", "bytes $from-$to/${b.size}")
        }
        val len = to - from + 1
        x.sendResponseHeaders(code, len.toLong())
        runCatching {
            if (len > 1 && cut > 0) { cut--; x.responseBody.write(b, from, len / 2); x.responseBody.flush(); return@runCatching }
            x.responseBody.use { o -> for (i in from..to step 10_000) { o.write(b, i, minOf(10_000, to - i + 1)); o.flush(); if (slow) Thread.sleep(20) } }
        }
        x.close()
    }
    @Volatile private var slow = false

    @Before fun up() {
        root = Files.createTempDirectory("twin-files").toFile()
        Paths.appSupport = root
        Prefs.start(FakePrefs(), FakePrefs())
        Downloader.online = { true }
        Downloader.pauseUnitMs = 10
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { serve(it) }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        server.start()
    }

    @After fun down() { server.stop(0); root.deleteRecursively(); Downloader.pauseUnitMs = 1000 }

    private fun fetch(renew: (suspend () -> String?)? = null) = Downloader.Fetch("monkey2", url("game.zip"), renew = renew, md5InETag = true)

    @Test fun aWholeDownloadIsCheckedAndKeptNothingElse() = runBlocking {
        val f = Downloader.download(fetch()) { _, _ -> }
        assertArrayEquals(body, f.readBytes())
        assertEquals("the probe, then the file from its start", listOf("bytes=0-0", "bytes=0-"), asked.toList())
    }

    @Test fun aBrokenAnswerIsCarriedOnFromWhatCame() = runBlocking {
        cut = 2
        val f = Downloader.download(fetch()) { _, _ -> }
        assertArrayEquals(body, f.readBytes())
        val resumed = asked.filterNotNull().filter { it != "bytes=0-0" }
        assertEquals("from 0, then from half, then from three quarters", listOf("bytes=0-", "bytes=300000-", "bytes=450000-"), resumed)
    }

    @Test fun aChangedFileIsNeverStitched() = runBlocking {
        slow = true
        val caller = launch(Dispatchers.Default) { runCatching { Downloader.download(fetch()) { _, _ -> } } }
        delay(400)
        caller.cancelAndJoin()                   // the app ended part-way (a caller gone; the bytes are kept)
        assertTrue("something kept", Downloader.dataFile("monkey2").length() > 0)
        slow = false
        body = other                              // a new file under the same link
        val f = Downloader.download(fetch()) { _, _ -> }
        assertArrayEquals("the new file, whole, never the old one's start", other, f.readBytes())
    }

    @Test fun aRefusedLinkIsRenewed() = runBlocking {
        refuse = 1
        var renewed = 0
        val f = Downloader.download(fetch(renew = { renewed++; url("game.zip") })) { _, _ -> }
        assertArrayEquals(body, f.readBytes())
        assertEquals(1, renewed)
    }

    @Test fun ourServerRefusingIsItsAnswer() = runBlocking {
        refuse = 1
        val r = runCatching { Downloader.download(fetch()) { _, _ -> } }
        assertEquals(403, (r.exceptionOrNull() as Downloader.StatusError).code)
    }

    @Test fun aFileThatDoesntCheckOutTwiceIsThrownAway() = runBlocking {
        lie = true
        val r = runCatching { Downloader.download(fetch()) { _, _ -> } }
        assertTrue(r.exceptionOrNull() is Installer.InstallError.DamagedDownload)
        assertFalse("nothing kept", Downloader.folder("monkey2").exists())
    }

    @Test fun aServerWithoutRangesSendsTheWhole() = runBlocking {
        ranges = false; cut = 1
        val f = Downloader.download(fetch()) { _, _ -> }
        assertArrayEquals(body, f.readBytes())
    }

    @Test fun aFileWholeBeforeIsHandedStraightBack() = runBlocking {
        Downloader.download(fetch()) { _, _ -> }
        asked.clear()
        val f = Downloader.download(fetch()) { _, _ -> }
        assertArrayEquals(body, f.readBytes())
        assertTrue("never asked again", asked.isEmpty())
    }

    @Test fun aStopKeepsNothing() = runBlocking {
        slow = true
        val caller = launch(Dispatchers.Default) { runCatching { Downloader.download(fetch()) { _, _ -> } } }
        delay(400)
        Downloader.cancel("monkey2", endsNow = false)
        caller.join()
        delay(300)
        assertFalse(Downloader.folder("monkey2").exists())
        assertFalse(File(Downloader.arrived, "monkey2").exists())
    }

    @Test fun aLaunchSweepsOnlyWhatWasLeftFourteenDays() {
        val now = System.currentTimeMillis()
        fun made(dir: File, age: Long) = dir.apply { mkdirs(); File(this, "f").apply { writeBytes(ByteArray(10)); setLastModified(now - age) }; setLastModified(now - age) }
        val day = 86_400_000L
        val lane = made(File(Downloader.arrived, "monkey2~cs1"), 0)
        val fresh = made(Downloader.folder("monkey2"), 2 * day)
        val old = made(Downloader.folder("sky"), 15 * day)
        val oldFetch = made(File(GOGContent.fetching, "dig"), 15 * day)
        val held = made(Downloader.folder("gk2~part1"), 20 * day)
        Installer.record("gk2", Installer.Job(Installer.Job.Route.Gog, "en"))
        val swept = Downloader.sweep(now)
        assertFalse("a lane nobody waits for", lane.exists())
        assertTrue("kept: two days old", fresh.exists())
        assertFalse("left 15 days", old.exists())
        assertFalse("a fetch left 15 days", oldFetch.exists())
        assertTrue("a job still carries it on", held.exists())
        assertEquals(setOf("monkey2", "sky", "dig"), swept)
    }

    /** iOS's `sweepTemporary`'s twin: in a kept folder only `data` and `meta.json` can carry a
     *  download on; anything else there goes at launch, and the kept bytes stay. */
    @Test fun aLaunchSweepsWhatNoDownloadReads() {
        val kept = Downloader.folder("monkey2").apply { mkdirs() }
        for (n in listOf("data", "meta.json", "meta.json.tmp")) File(kept, n).writeBytes(ByteArray(10))
        assertEquals(listOf("monkey2/meta.json.tmp"), Downloader.sweepTemporary())
        assertTrue("the kept bytes stay", File(kept, "data").exists() && File(kept, "meta.json").exists())
        assertFalse(File(kept, "meta.json.tmp").exists())
    }

    /** A stop, a damaged file, a filed download: the game's own folders go, in Arrived, Partial and
     *  Fetching, and nobody else's. */
    @Test fun clearingAGameTakesItsOwnAndOnlyIts() {
        for (n in listOf("gk2", "gk2~part1", "gk2~part2", "gk", "gk~part1", "gk22~part1")) {
            File(Downloader.arrived, n).apply { mkdirs(); File(this, "f.bin").writeBytes(ByteArray(10)) }
            Downloader.folder(n).apply { mkdirs(); File(this, "data").writeBytes(ByteArray(10)) }
        }
        File(GOGContent.fetching, "gk2").mkdirs()
        Downloader.clear("gk2")
        assertEquals(listOf("gk", "gk22~part1", "gk~part1"), Downloader.arrived.list()!!.sorted())
        assertEquals(listOf("gk", "gk22~part1", "gk~part1"), Downloader.partial.list()!!.sorted())
        assertFalse(File(GOGContent.fetching, "gk2").exists())
    }

    @Test fun aHalfWrittenPartCountsOnlyWholePieces() {
        assertEquals(2 to 30L, GOGContent.whole(35, listOf(10, 20, 30)))
        assertEquals(0 to 0L, GOGContent.whole(9, listOf(10, 20)))
        assertEquals(2 to 30L, GOGContent.whole(30, listOf(10, 20)))
    }

    @Test fun gogsChecksumFileGivesTheWholeFilesMd5() {
        val xml = "<file name=\"setup.exe\" available=\"1\" md5=\"AE76899289FF9FD2A1ED439434389464\" chunks=\"2\">\n<chunk id=\"0\" from=\"0\" to=\"9\" method=\"md5\">1b8ef8bf99c35c449dd3b9d05c6083a7</chunk></file>"
        assertEquals("ae76899289ff9fd2a1ed439434389464", app.apexx.pointyclicky.services.GOGAccount.md5FromChecksum(xml))
        assertEquals(null, app.apexx.pointyclicky.services.GOGAccount.md5FromChecksum("<html>not found</html>"))
    }
}
