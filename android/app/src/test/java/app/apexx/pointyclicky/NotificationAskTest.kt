// Twin's quiet-transfer rule (the README's background-download row). No Swift twin: iOS asks no
// permission for a download (its background session shows nothing).
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.services.Downloader
import app.apexx.pointyclicky.services.NotificationAsk
import app.apexx.pointyclicky.services.Prefs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Android 1.9.1: Fate of Atlantis, added from the player's files, opened; its manual came in
 *  quietly behind it, and as every transfer asked for the notification permission, Android's
 *  prompt came up over the game. The permission is for a game the player asked for, coming in. */
class NotificationAskTest {
    private var asked = 0
    private var playing = false
    private lateinit var resuming: suspend (Downloader.Fetch, (Long, Long) -> Unit) -> File

    @Before fun phone() {
        Prefs.start(FakePrefs(), FakePrefs())
        NotificationAsk.sdk = 34
        NotificationAsk.inPlay = { playing }
        NotificationAsk.ask = { asked++ }
        resuming = Downloader.resuming
        Downloader.resuming = { _, _ -> File.createTempFile("twin", ".pdf").apply { deleteOnExit() } }
    }

    @After fun back() {
        Downloader.resuming = resuming
        NotificationAsk.ask = null
        NotificationAsk.inPlay = { false }
    }

    /** A manual from our collection or GOG's (Manuals, GOGAccount.fetchManual): a quiet transfer,
     *  which makes no game "downloading", so no job and no ask. On the old Downloader.run this fails. */
    @Test fun aQuietTransferNeverAsks() = runBlocking {
        Downloader.download(Downloader.Fetch("atlantis~collection", "u", md5InETag = true)) { _, _ -> }
        Downloader.download(Downloader.Fetch("atlantis~manual", "u")) { _, _ -> }
        assertTrue("no game is coming in", Installs.downloading.isEmpty())
        assertEquals("never asked", 0, asked)
    }

    @Test fun aGameComingInAsksOnce() {
        NotificationAsk.gameComingIn()
        NotificationAsk.gameComingIn()
        assertEquals(1, asked)
    }

    @Test fun neverOverAGameInPlayAndTheNextGameAsks() {
        playing = true
        NotificationAsk.gameComingIn()
        assertEquals("not over the game", 0, asked)
        playing = false
        NotificationAsk.gameComingIn()
        assertEquals("the next game coming in asks", 1, asked)
    }

    @Test fun neverBelow34() {
        NotificationAsk.sdk = 33
        NotificationAsk.gameComingIn()
        assertEquals("no job, no notification, no ask", 0, asked)
    }
}
