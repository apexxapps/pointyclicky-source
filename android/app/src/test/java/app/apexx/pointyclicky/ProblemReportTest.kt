// Twin: SaveSyncTest.swift's section 15 (a problem report's scrubbing, AppLog's ring, what's sent), case for case.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.services.ProblemReport
import app.apexx.pointyclicky.services.Scrub
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProblemReportTest {
    private val base: File = Files.createTempDirectory("applog").toFile()
    @After fun gone() { base.deleteRecursively() }

    private val secrets = listOf(Scrub.Secret("guybrush_t", "[gog name]"), Scrub.Secret("Simon's iPhone", "[device]"),
        Scrub.Secret("look at poster", "[typed]"), Scrub.Secret("go", "[typed]"))
    private fun scrubbed(line: String) = Scrub.text(line, secrets)

    @Test fun nothingThePlayerIsTypedOrSignedInWithLeavesThePhone() {
        assertEquals("an email goes", "Reply to [email] now", scrubbed("Reply to simon.s+pc@example.co.uk now"))
        assertEquals("the GOG name goes, any case", "GOG: signed in as [gog name] ([gog name])", scrubbed("GOG: signed in as Guybrush_T (guybrush_t)"))
        assertEquals("the device's name goes", "sync: [device] up 2", scrubbed("sync: Simon's iPhone up 2"))
        assertEquals("typed words go; a word too short to mean anything stays", "type box: [typed], then go", scrubbed("type box: look at poster, then go"))
        assertEquals("a link keeps its host and path, never its query", "GET https://cdn.gog.com/secure/kyra3/setup.exe?[…] failed",
            scrubbed("GET https://cdn.gog.com/secure/kyra3/setup.exe?token=abc&expires=9 failed"))
        assertEquals("a bearer token goes", "Bearer [token] y", scrubbed("Bearer eyJhbGciOi.x y"))
        assertEquals("a key=value secret goes", "refresh_token=[…] ok", scrubbed("refresh_token=r1x2 ok"))
        assertEquals("a long mixed-case run goes", "got [token] here", scrubbed("got aB3dE5fG7hJ9kL1mN3pQ5rS7tU9vW1xY3z here"))
        val kept = "GOGContent: kyra3: setup_the_legend_of_kyrandia_3_german.exe ae76899289ff9fd2a1ed439434389464; using GOG's installer instead"
        assertEquals("a file name, an md5 and a game's words stay", kept, scrubbed(kept))
        assertEquals("this phone's folders go (iOS)", "Paths: ~/Library/x moved",
            scrubbed("Paths: /private/var/mobile/Containers/Data/Application/0F8FAD5B-D9CB-469F-A165-70867728950E/Library/x moved"))
        assertEquals("a Mac user's folder goes", "at /Users/[me]/Desktop/f", scrubbed("at /Users/someone/Desktop/f"))
        // Android's own folders: the app's private folder and its external one.
        assertEquals("this phone's folders go (Android)", "Paths: ~/files/Games moved", scrubbed("Paths: /data/user/0/app.apexx.pointyclicky/files/Games moved"))
        assertEquals("~/files/x", scrubbed("/data/data/app.apexx.pointyclicky/files/x"))
        assertEquals("~/files/Documents", scrubbed("/storage/emulated/0/Android/data/app.apexx.pointyclicky/files/Documents"))
    }

    @Test fun theRingKeepsTheNewestInItsWindowAndComesBackFromDisk() {
        val file = File(base, "applog/log.txt")
        val ring = AppLog(file); val t0 = 1_800_000_000_000L
        ring.add("old: a day and more ago", now = t0)
        for (i in 0 until AppLog.KEEP + 20) ring.add("line: $i", now = t0 + AppLog.WINDOW_MS + 60_000 + i * 1000L)
        ring.add("type: key 65", now = t0 + AppLog.WINDOW_MS + 600_000)
        val kept = ring.current(now = t0 + AppLog.WINDOW_MS + 700_000)
        assertEquals("the ring keeps the newest ${AppLog.KEEP}", AppLog.KEEP, kept.size)
        assertTrue(kept.last().endsWith("line: ${AppLog.KEEP + 19}"))
        assertFalse("none past its window, nothing typed key by key", kept.any { it.contains("old:") || it.contains("type:") })
        val reread = AppLog(file).current(now = t0 + AppLog.WINDOW_MS + 700_000)
        assertEquals("the ring comes back from disk as it was", kept, reread)
    }

    @Test fun whatsSentStaysUnderTheCapNewestKept() {
        val head = listOf("PointyClicky 1.8.4 (1)", "Android 16 (API 36) · Google Pixel 10a · en-GB", "GOG: not connected")
        val long = ProblemReport.sent((0 until 2000).map { "line $it " + "x".repeat(80) }, head)
        assertTrue("under the cap", long.toByteArray().size <= ProblemReport.MAX_BYTES)
        assertTrue("the newest lines kept", ProblemReport.sent((0 until 2000).map { "line $it " }, head).endsWith("line 1999 "))
        assertTrue("the facts first", long.startsWith(head.joinToString("\n") + "\n\n"))
    }
}
