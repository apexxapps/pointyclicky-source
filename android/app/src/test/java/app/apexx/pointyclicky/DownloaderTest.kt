// Twin's one-writer rule for an install's bar (the README's continuation row), with a fake transfer.
// No Swift twin: iOS's waiter (a checked continuation) is never left behind by its caller.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.services.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.coroutines.coroutineContext

/** the studio's Pixel, 27 Nov 2026: Monkey Island 2's bar jumped many times a second and never passed
 *  ~62% (a private download whose caller had gone kept writing its own fraction beside GOG's
 *  file-by-file total), and from the GOG list it sat at 6% (GOG's lanes reused names a dead
 *  install's transfers still held). Progress is sampled over time here, as the bar sees it. */
class DownloaderTest {
    private lateinit var real: suspend (String, String, Map<String, String>, (Long, Long) -> Unit) -> File

    /** A transfer of `size` bytes in steps, a few milliseconds apart, as the network gives them. */
    private fun fake(size: Long, steps: Int = 20, gap: Long = 4): suspend (String, String, Map<String, String>, (Long, Long) -> Unit) -> File =
        { _, _, _, progress ->
            for (i in 1..steps) { delay(gap); coroutineContext.ensureActive(); progress(size * i / steps, size) }
            File.createTempFile("twin", ".bin").apply { deleteOnExit() }
        }

    @Before fun swap() { real = Downloader.transferring }
    @After fun back() { Downloader.transferring = real }

    @Test fun aCallerThatStopsWaitingTakesItsTransferWithIt() = runBlocking {
        Downloader.transferring = fake(1000, steps = 200, gap = 5)
        val seen = java.util.Collections.synchronizedList(ArrayList<Long>())
        val caller = launch(Dispatchers.Default) { Downloader.download("u", "mi2") { w, _ -> seen += w } }
        delay(100)
        caller.cancelAndJoin()
        val atStop = seen.size
        delay(300)
        assertEquals("nothing written after its caller went", atStop, seen.size)
        assertFalse("its transfer ended with it", "mi2" in Downloader.active)
    }

    @Test fun aSecondTransferUnderOneNameEndsTheFirst() = runBlocking {
        Downloader.transferring = fake(1000, steps = 200, gap = 5)
        val first = java.util.Collections.synchronizedList(ArrayList<Long>())
        val a = launch(Dispatchers.Default) { runCatching { Downloader.download("u", "mi2~cs1") { w, _ -> first += w } } }
        delay(60)
        Downloader.transferring = fake(100, steps = 10)
        Downloader.download("u", "mi2~cs1") { _, _ -> }
        val after = first.size
        delay(200)
        assertEquals("the first wrote nothing once the second began", after, first.size)
        a.join()
    }

    /** Twin's download row, "the job lasts the install, not the transfer": between a split
     *  installer's parts, and between GOG's files, no transfer runs but the install is still
     *  downloading, so the keeper's job (API 34+) stays; it goes when the install unpacks or ends. */
    @Test fun anInstallIsDownloadingBetweenItsTransfers() {
        try {
            assertTrue(Installs.downloading.isEmpty())
            Installs.stage["gk2"] = Installs.Stage.Downloading(0.4)
            assertTrue("no transfer is running", Downloader.active.isEmpty())
            assertEquals("and the install is downloading all the same", listOf("gk2"), Installs.downloading)
            Installs.stage["gk2"] = Installs.Stage.Waiting(0.4)
            assertEquals("waiting for a connection is downloading", listOf("gk2"), Installs.downloading)
            Installs.stage["gk2"] = Installs.Stage.Unpacking(0.1)
            assertTrue("unpacking isn't", Installs.downloading.isEmpty())
            Installs.stage["sky"] = Installs.Stage.Downloading(0.0)
            assertEquals(listOf("sky"), Installs.downloading)
            Installs.end("sky")
            assertTrue("an ended install isn't", Installs.downloading.isEmpty())
        } finally { Installs.stage.clear() }
    }

    /** GOG's file-by-file install (GOGContent.install's `show`): the bar is the whole download's
     *  share, from one writer, never going back, ending at the whole. A private download for the
     *  same game whose caller went (the first Pixel bug) must not write into it. */
    @Test fun aMultiFileInstallsBarOneWriterMonotonicWhole() = runBlocking {
        val bar = java.util.Collections.synchronizedList(ArrayList<Double>())
        // The private download: its caller goes after a moment, as the page's scope did.
        Downloader.transferring = fake(5000, steps = 400, gap = 3)
        val orphan = launch(Dispatchers.Default) { Downloader.download("u", "mi2") { w, t -> bar += w.toDouble() / t } }
        delay(80)
        orphan.cancelAndJoin()
        bar.clear()
        // GOG: three files, each through its lane, the total as iOS sums it.
        val files = listOf(300L, 500L, 200L)
        val total = files.sum()
        var done = 0L
        files.forEachIndexed { n, size ->
            Downloader.transferring = fake(size)
            Downloader.download("u", Downloader.laneID("mi2", n + 1)) { w, _ -> bar += (done + w).toDouble() / total }
            done += size
            bar += done.toDouble() / total
        }
        delay(100)          // anything still writing would land now
        val samples = synchronized(bar) { bar.toList() }
        assertTrue("sampled over time", samples.size > 30)
        samples.zipWithNext().forEach { (a, b) -> assertTrue("never back: $a then $b", b >= a) }
        assertEquals(1.0, samples.last(), 1e-9)
    }
}
