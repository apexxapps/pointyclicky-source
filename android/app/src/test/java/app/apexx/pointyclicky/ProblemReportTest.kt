// Twin: SaveSyncTest.swift's section 15 (a problem report's scrubbing, AppLog's ring, what's sent), case for case.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.services.CaseFile
import app.apexx.pointyclicky.services.CrashCatch
import app.apexx.pointyclicky.services.Diagnostics
import app.apexx.pointyclicky.services.LastSession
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
        val long = ProblemReport.sent((0 until 2000).map { "line $it " + "x".repeat(80) }, head, emptyList(), emptyList())
        assertTrue("under the cap", long.toByteArray().size <= ProblemReport.MAX_BYTES)
        assertTrue("the newest lines kept", ProblemReport.sent((0 until 2000).map { "line $it " }, head, emptyList(), emptyList()).endsWith("line 1999 "))
        assertTrue("the facts first", long.startsWith(head.joinToString("\n") + "\n\n"))
    }

    // Twin: SaveSyncTest.swift's section 15b (a report's diagnostics), with Android's own readers
    // (ApplicationExitInfo's tombstone and ANR trace) where iOS reads MetricKit's JSON.

    @Test fun theSameLineAgainIsCountedNotKept() {
        val again = AppLog(File(base, "applog/again.txt")); val t0 = 1_800_000_000_000L
        for (i in 0 until 5) again.add("hints: room=1", now = t0 + i * 1000L)
        val pending = again.current(now = t0 + 10_000).map { it.drop(20) }
        again.add("hints: room=2", now = t0 + 6000)
        val said = again.current(now = t0 + 10_000).map { it.drop(20) }
        assertEquals(listOf("hints: room=1", AppLog.repeatsLine(4)), pending)
        assertEquals(listOf("hints: room=1", AppLog.repeatsLine(4), "hints: room=2"), said)
    }

    /** A protobuf written by hand, for the tombstone reader's cases. */
    private class Pb {
        val out = java.io.ByteArrayOutputStream()
        private fun varint(v: Long) { var x = v; while (true) { if (x and 0x7f.inv().toLong() == 0L) { out.write(x.toInt()); return }; out.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 } }
        fun int(field: Int, v: Long) = apply { varint((field shl 3).toLong()); varint(v) }
        fun bytes(field: Int, b: ByteArray) = apply { varint(((field shl 3) or 2).toLong()); varint(b.size.toLong()); out.write(b) }
        fun str(field: Int, s: String) = bytes(field, s.toByteArray())
        fun msg(field: Int, m: Pb) = bytes(field, m.out.toByteArray())
    }

    @Test fun aNativeCrashsTombstoneSaysItsSignalAbortAndTheCrashingThreadsFrames() {
        fun frame(pc: Long, file: String, fn: String = "") = Pb().int(1, pc).str(6, file).let { if (fn.isNotEmpty()) it.str(4, fn).int(5, 12) else it }
        val crashing = Pb().int(1, 4242).str(2, "ScummVM").msg(4, frame(0x1a2b, "/data/app/x/lib/arm64/libscummvm.so", "Sci::Kernel::call"))
            .msg(4, frame(0xff, "/apex/com.android.runtime/lib64/bionic/libc.so"))
        val other = Pb().int(1, 1).str(2, "main").msg(4, frame(0x10, "/system/lib64/libart.so"))
        val tomb = Pb().int(6, 4242).msg(10, Pb().int(1, 11).str(2, "SIGSEGV").str(4, "SEGV_MAPERR").int(8, 1).int(9, 0x10))
            .str(14, "").msg(15, Pb().str(1, "null pointer dereference"))
            .msg(16, Pb().int(1, 1).msg(2, other)).msg(16, Pb().int(1, 4242).msg(2, crashing))
        val said = Diagnostics.tombstone(tomb.out.toByteArray())
        assertEquals("tombstone: SIGSEGV (11) SEGV_MAPERR, fault address 0x10; cause: null pointer dereference", said[0])
        assertEquals(listOf("  thread 4242 \"ScummVM\":", "  0 libscummvm.so +0x1a2b (Sci::Kernel::call+12)", "  1 libc.so +0xff"), said.drop(1))
        val aborted = Diagnostics.tombstone(Pb().int(6, 7).msg(10, Pb().int(1, 6).str(2, "SIGABRT")).str(14, "Out of memory").out.toByteArray())
        assertEquals(listOf("tombstone: SIGABRT (6); abort: Out of memory"), aborted)
        assertEquals("a broken tombstone says what it can", "tombstone:", Diagnostics.tombstone(byteArrayOf(0x0a, 0x7f))[0])
    }

    /** A real tombstone, recorded on the Android 17 emulator (`-exits` wrote it): the engine thread sent SIGSEGV
     *  while Lure played. Its memory maps and open files are left out of the sample (fields 17 and 19, and the
     *  other threads); every field the reader reads is as Android wrote it. */
    @Test fun aRecordedAndroid17TombstoneSaysTheEngineThreadsFrames() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("tombstone-android17-engine-sigsegv.pb")!!.use { it.readBytes() }
        val said = Diagnostics.tombstone(bytes)
        assertEquals("tombstone: SIGSEGV (11) SI_USER", said[0])
        assertEquals("  thread 7941 \"ScummVM\":", said[1])
        assertEquals("  0 libc.so +0xe0408 (nanosleep+8)", said[2])
        assertEquals("  2 base.apk!libscummvm.so +0x1158578 (Lure::Game::execute()+1176)", said[4])
        assertTrue(said.any { it.contains("(scummvm_main+6068)") })
        assertEquals("the top 20 frames, after the head and the thread", 22, said.size)
        assertTrue("nothing of the phone's paths", said.none { it.contains("/data/") })
    }

    @Test fun anAnrSaysTheMainThreadsTop() {
        val trace = "----- pid 1 -----\n\"Signal Catcher\" daemon\n  native: #00 pc 1 libc.so\n\n\"main\" prio=5 tid=1 Blocked\n  | group=\"main\"\n" +
            "  at app.apexx.pointyclicky.models.Library.save(Library.kt:12)\n  - waiting to lock <0x1> held by thread 22\n  at android.os.Handler.dispatch(Handler.java:1)\n\n\"other\"\n  at x\n"
        assertEquals(listOf("ANR, main thread: \"main\" prio=5 tid=1 Blocked", "  at app.apexx.pointyclicky.models.Library.save(Library.kt:12)",
            "  - waiting to lock <0x1> held by thread 22", "  at android.os.Handler.dispatch(Handler.java:1)"), Diagnostics.anrMain(trace))
        assertEquals(emptyList<String>(), Diagnostics.anrMain("no threads here"))
    }

    @Test fun aRunThatEndedInPlayIsSaidWithItsGameSaveControlsWhereAndAndroidsReason() {
        val began = 1_798_277_400_000L     // 2026-12-26 09:30:00 UTC
        val m = LastSession.Marker("kq7", 2, "Direct Touch", began)
        assertEquals("the last run ended without leaving cleanly while playing kq7 (restoring save 2, Direct Touch); the app was in front; the game began 2026-12-26 09:30:00 UTC; Android says: low memory (Android's low-memory killer)",
            LastSession.ended(m, Diagnostics.reasonName(android.app.ApplicationExitInfo.REASON_LOW_MEMORY)))
        assertTrue(LastSession.ended(m.copy(game = "monkey2", slot = null, controls = "Trackpad", away = began + 60_000), null)
            .contains("a new game, Trackpad); the app was away (in the background since 2026-12-26 09:31:00 UTC); the game began"))
        assertEquals("the marker comes back as written", m, LastSession.Marker.of(m.json()))
    }

    @Test fun aLoadStillMarkedAsksUnlessTheLastRunEndedAwayOrTheMarkerIsStale() {
        val began = 1_798_277_400_000L     // 2026-12-26 09:30:00 UTC
        val run = LastSession.Marker("kq7", 2, "Direct Touch", began)
        val load = CrashCatch.Marker(game = "kq7", slot = 2, file = "kq7.002", how = CrashCatch.How.Continue, began = began)
        assertTrue("a run that ended in front asks", CrashCatch.asks(load, run, began + 60_000))
        assertTrue("and so does one with no session marker", CrashCatch.asks(load, null, began + 60_000))
        assertFalse("a run that ended away never does (Android ended it in the background)", CrashCatch.asks(load, run.copy(away = began + 3_000), began + 60_000))
        assertFalse("nor a marker older than a week", CrashCatch.asks(load, null, began + CrashCatch.FRESH_MS + 1))
        assertEquals("the marker comes back as written", load, CrashCatch.Marker.of(load.json()))
    }

    /** SaveSyncTest's two settle cases, step by step (held, running time): which quarter-second reading ends it. */
    private fun settles(heldAsItTook: Boolean, vararg steps: Pair<Boolean, Long>): Int? {
        val s = CrashCatch.Settling(heldAsItTook)
        return steps.indexOfFirst { s.done(it.first, it.second) }.takeIf { it >= 0 }
    }

    @Test fun aLoadThatTookClearsOnceHeldByThePlayerOrRunItsSettle() {
        assertEquals("THE STORY SO FAR at once", 0, settles(false, true to 0L, true to 0L))
        assertEquals("a pause later", 1, settles(false, false to 1_000L, true to 0L))
        assertEquals("run its settle", 1, settles(false, false to 2_000L, false to CrashCatch.SETTLE_MS))
    }

    @Test fun aHoldAlreadyThereAsTheLoadTookWaitsForTheGameToRunFirst() {
        assertEquals(null, settles(true, true to 0L, true to 0L, true to 0L))
        assertEquals(2, settles(true, true to 0L, false to 1_000L, true to 0L))
    }

    @Test fun theCaseFileSaysItsPicksPlainlyAndSendsEachFileOnce() {
        val game = app.apexx.pointyclicky.models.Game(id = "sky", title = "Beneath a Steel Sky")
        fun file(name: String, size: Int) = ProblemReport.File(name, data = ByteArray(size), size = size)
        val index = file("games/sky/Saves/SKY-VM.SAV", 100)
        val at = java.time.Instant.ofEpochSecond(1_798_277_400)
        fun save(id: String, rank: Int, slot: Int) = CaseFile.Entry(id, CaseFile.Kind.Save, game, "SKY-VM.00$slot", at,
            listOf(file("games/sky/Saves/SKY-VM.00$slot", 1000), index), rank = rank, slot = slot)
        val log = CaseFile.Entry("f9", CaseFile.Kind.AppLog, null, "the app's log", at, emptyList(), logSize = 2048)
        val p = CaseFile.Picked("t", "Saves for the crash.", listOf(save("f1", 0, 1), save("f2", 1, 2), log))
        assertEquals("Steel Sky's index of names goes once with every save", listOf("games/sky/Saves/SKY-VM.001", "games/sky/Saves/SKY-VM.SAV", "games/sky/Saves/SKY-VM.002"), p.files.map { it.name })
        assertEquals("the newest saves said as such, and the app's log when it isn't going anyway",
            listOf("Your 2 newest Beneath a Steel Sky saves", CaseFile.Words.APP_LOG), CaseFile.lines(p, withLog = false))
        assertEquals("with the log ticked it isn't named again", listOf("Your 2 newest Beneath a Steel Sky saves"), CaseFile.lines(p, withLog = true))
        assertEquals("one save not the newest is dated", true,
            CaseFile.lines(CaseFile.Picked("t", "", listOf(save("f2", 1, 2))), withLog = true)[0].startsWith("A Beneath a Steel Sky save from "))
        assertEquals("what it adds, the log only when it isn't going anyway", "4 KB in all", CaseFile.total(p, withLog = false))
    }

    @Test fun theEndsKeepTheNewestNoneTwiceNonePastTheWindow() {
        val ends = Diagnostics.Ends(File(base, "applog/ends.json"))
        val now = System.currentTimeMillis()
        for (i in 0 until Diagnostics.Ends.KEEP + 3) ends.add(listOf("end $i"), now - 60_000 + i * 1000L)
        ends.add(listOf("end 10"), now - 1000)
        ends.add(listOf("too old"), now - Diagnostics.Ends.WINDOW_MS - 1000)
        val lines = ends.lines(now)
        assertEquals(Diagnostics.Ends.KEEP, lines.size)
        assertTrue(lines.last().endsWith(" end 10"))
        assertFalse(lines.any { it.contains("too old") })
        val head = listOf("PointyClicky 1.9.1 (1)")
        val long = ProblemReport.sent((0 until 3000).map { "line $it " + "x".repeat(80) }, head, listOf("Memory: device 8.0 GB"), lines)
        assertTrue("the head and the ends always go whole, the log gets what's left, under the cap",
            long.toByteArray().size <= ProblemReport.MAX_BYTES && long.contains("== ${ProblemReport.Section.DEVICE} ==\nMemory: ") &&
                lines.all { long.contains(it) } && long.contains("== ${ProblemReport.Section.LOG} ==") && long.endsWith("line 2999 " + "x".repeat(80)))
        assertTrue("with no ends known, it says so", ProblemReport.sent(emptyList(), head, emptyList(), emptyList())
            .contains("== ${ProblemReport.Section.ENDS} ==\n${ProblemReport.Section.NO_ENDS}"))
    }
}
