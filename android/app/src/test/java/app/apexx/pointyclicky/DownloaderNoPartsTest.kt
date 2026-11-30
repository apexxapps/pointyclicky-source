// Twin's Settled "never resume a download" (27 Nov 2026; iOS c9a7ce3f), against a local server:
// a download works or it doesn't, nothing partial survives a failure, a stop or a launch.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Downloader
import app.apexx.pointyclicky.services.GOGContent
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

class DownloaderNoPartsTest {
    private val body = ByteArray(200_000) { (it * 7 % 251).toByte() }
    private val asked = java.util.Collections.synchronizedList(ArrayList<String?>())
    private lateinit var server: HttpServer
    private lateinit var root: File
    private fun url(path: String) = "http://127.0.0.1:${server.address.port}/$path"

    @Before fun up() {
        root = Files.createTempDirectory("twin-files").toFile()
        Paths.appSupport = root
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            asked += x.requestHeaders.getFirst("Range")
            when (x.requestURI.path) {
                "/whole.zip" -> { x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) } }
                "/broken.zip" -> {                        // says 200 000 bytes, sends half, then the line drops
                    x.sendResponseHeaders(200, body.size.toLong())
                    runCatching { x.responseBody.write(body, 0, body.size / 2); x.responseBody.flush() }
                }
                "/slow.zip" -> {                          // a trickle, so a stop lands mid-way
                    x.sendResponseHeaders(200, body.size.toLong())
                    runCatching { x.responseBody.use { o -> for (i in 0 until 200) { o.write(body, i * 1000, 1000); o.flush(); Thread.sleep(20) } } }
                }
                "/error.zip" -> x.sendResponseHeaders(500, -1)
            }
            x.close()
        }
        // A thread per request: one download's slow answer never holds up the next one's.
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        server.start()
    }

    @After fun down() { server.stop(0); root.deleteRecursively() }

    private val folder get() = File(Downloader.arrived, "monkey2")
    private fun parts() = root.walkTopDown().filter { it.isFile && it.name.endsWith(".partial") }.toList()

    @Test fun aFinishedDownloadIsWholeAndAskedFromTheStart() = runBlocking {
        val f = Downloader.download(url("whole.zip"), "monkey2") { _, _ -> }
        assertArrayEquals(body, f.readBytes())
        assertNull("never a Range of ours", asked.single())
        assertTrue(parts().isEmpty())
    }

    @Test fun aFailureKeepsNothing() = runBlocking {
        val r = runCatching { Downloader.download(url("broken.zip"), "monkey2") { _, _ -> } }
        assertTrue(r.isFailure)
        assertFalse("its folder went with it", folder.exists())
        assertEquals("one try, no retries", 1, asked.size)
        assertTrue(parts().isEmpty())
    }

    @Test fun aServerErrorKeepsNothing() = runBlocking {
        val r = runCatching { Downloader.download(url("error.zip"), "monkey2") { _, _ -> } }
        assertTrue(r.exceptionOrNull() is Downloader.StatusError)
        assertFalse(folder.exists())
    }

    @Test fun aStopKeepsNothing() = runBlocking {
        val caller = launch(Dispatchers.Default) { runCatching { Downloader.download(url("slow.zip"), "monkey2") { _, _ -> } } }
        delay(500)
        assertTrue("under way", parts().isNotEmpty())
        caller.cancelAndJoin()
        delay(300)
        assertFalse(folder.exists())
        assertTrue(parts().isEmpty())
    }

    @Test fun anEarlierPartIsNeverCarriedOn() = runBlocking {
        folder.mkdirs()
        File(folder, "whole.zip.partial").writeBytes(ByteArray(5000) { 9 })
        val f = Downloader.download(url("whole.zip"), "monkey2") { _, _ -> }
        assertArrayEquals(body, f.readBytes())
        assertNull("asked from the start", asked.single())
    }

    @Test fun aLaunchSweepsEveryPartAndHalfDoneFetchButKeepsFinishedOnes() {
        File(Downloader.arrived, "monkey2").apply { mkdirs(); File(this, "monkey2.zip.partial").writeBytes(ByteArray(10)) }
        File(Downloader.arrived, "monkey2~cs1").apply { mkdirs(); File(this, "piece").writeBytes(ByteArray(10)) }
        File(GOGContent.fetching, "monkey2").apply { mkdirs(); File(this, "MONKEY2.000").writeBytes(ByteArray(10)) }
        val done = File(Downloader.arrived, "sky").apply { mkdirs(); File(this, "sky.zip").writeBytes(ByteArray(10)) }
        // A split installer killed before its setup file finished: its finished parts are nobody's.
        val orphan = File(Downloader.arrived, "gk2~part1").apply { mkdirs(); File(this, "setup-1.bin").writeBytes(ByteArray(10)) }
        // One whose setup file did finish (the app ended while unpacking): filed at this launch, parts and all.
        File(Downloader.arrived, "phantasmagoria").apply { mkdirs(); File(this, "setup.exe").writeBytes(ByteArray(10)) }
        val wanted = File(Downloader.arrived, "phantasmagoria~part1").apply { mkdirs(); File(this, "setup-1.bin").writeBytes(ByteArray(10)) }
        val swept = Downloader.sweep()
        assertFalse(File(Downloader.arrived, "monkey2").exists())
        assertFalse(File(Downloader.arrived, "monkey2~cs1").exists())
        assertFalse(GOGContent.fetching.exists())
        assertTrue("a finished download waits to be filed", File(done, "sky.zip").exists())
        assertFalse("parts with no setup file are swept", orphan.exists())
        assertTrue("parts beside their finished setup file wait with it", File(wanted, "setup-1.bin").exists())
        assertEquals("the swept games, whose install origins are forgotten (Downloader.start)", setOf("monkey2", "gk2"), swept)
        assertTrue(parts().isEmpty())
    }

    /** Installer.finish on every end that isn't "installed", a stop, and a filed download: the
     *  game's folder and its split installer's parts go together, and nobody else's. */
    @Test fun clearingAGameTakesItsPartsAndOnlyIts() {
        for (n in listOf("gk2", "gk2~part1", "gk2~part2", "gk", "gk~part1", "gk22~part1"))
            File(Downloader.arrived, n).apply { mkdirs(); File(this, "f.bin").writeBytes(ByteArray(10)) }
        Downloader.clear("gk2")
        assertEquals(listOf("gk", "gk22~part1", "gk~part1"), Downloader.arrived.list()!!.sorted())
    }

    /** A second transfer under one name waits for the first to be gone: the first's last act
     *  deletes the name's folder, which must never be the second's (the real transfer, both times). */
    @Test fun aSecondTransferUnderOneNameKeepsItsFile() = runBlocking {
        repeat(5) {
            val first = launch(Dispatchers.Default) { runCatching { Downloader.download(url("slow.zip"), "monkey2") { _, _ -> } } }
            delay(150)
            val f = Downloader.download(url("whole.zip"), "monkey2") { _, _ -> }
            delay(60)           // the first's cleanup would land now
            assertTrue("the second's file is still there", f.exists())
            assertArrayEquals(body, f.readBytes())
            first.join()
            folder.deleteRecursively()
        }
    }
}
