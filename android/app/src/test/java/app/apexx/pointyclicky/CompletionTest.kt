// Twin: none (iOS has no XCTest target); Completion.swift's rules, Format.swift's day
package app.apexx.pointyclicky

import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.models.Completion
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** THE END: a saved journal proves the end flag only by what it kept itself (the live flag is
 *  matcher-cases.json's, in HintMatcherTest); 100% only while the playthrough has reached it; the
 *  player's record survives a write and a read. */
class CompletionTest {
    @Test fun aSavedJournalProvesOnlyWhatItKeptItself() {
        val room = HintBook.Condition(visitedRoom = 210)
        assertTrue(Completion.proved(room, Journal(visitedRooms = setOf(5, 210))))
        assertFalse(Completion.proved(room, Journal(visitedRooms = setOf(5))))
        // A live value (a variable, what's carried) or a `not` is never proved from a save.
        assertFalse(Completion.proved(HintBook.Condition(vars = mapOf("v15" to 1)), Journal()))
        assertFalse(Completion.proved(HintBook.Condition(visitedRoom = 210, not = listOf(HintBook.Condition(visitedRoom = 1))), Journal(visitedRooms = setOf(210))))
        assertFalse(Completion.proved(HintBook.Condition(), Journal()))
    }

    @Test fun ninetyNineAtMostUntilTheEnding() {
        assertEquals(0.99, Completion.shown(1.0, finished = false), 0.0)
        assertEquals(0.42, Completion.shown(0.42, finished = false), 0.0)
        assertEquals(1.0, Completion.shown(0.42, finished = true), 0.0)
    }

    @Test fun theRecordReadsBack() {
        val base = Files.createTempDirectory("completion").toFile()
        val before = runCatching { Paths.appSupport }.getOrNull()
        try {
            Paths.appSupport = base
            val first = Instant.ofEpochSecond(1_765_300_000)
            val again = first.plusSeconds(86_400)
            Completion.Store.save(mapOf("kyra1" to Completion.Record(first, listOf(first, again), played = 3600.0)))
            val back = Completion.Store.load()["kyra1"]!!
            assertEquals(first, back.first)
            assertEquals(listOf(first, again), back.finishes)
            assertEquals(3600.0, back.played!!, 0.0)
        } finally {
            base.deleteRecursively()
            before?.let { Paths.appSupport = it }
        }
    }

    @Test fun aDayInBritishOrder() {
        val d = LocalDate.of(2026, 12, 9).atStartOfDay(ZoneId.systemDefault()).plusHours(12).toInstant()
        assertEquals("9 Dec 2026", Format.day(d))
    }
}
