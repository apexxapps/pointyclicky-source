// Twin: SaveSyncTest.swift part 14 (`-sync-test`), case for case: a save cut short (SaveFiles.cutShort)
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveSlot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.GZIPOutputStream

/** Empty, or a gzip stream that stops before its end or fails its check, is never opened; a whole one,
 *  or an uncompressed one, is. A King's Quest VII autosave was cut at 64 KiB, four of the engine's
 *  16 KiB blocks (28 Dec 2026). */
class CutShortTest {
    private val base = createTempDirectory()
    private val saves = File(base, "Saves").apply { mkdirs() }
    @After fun clean() { base.deleteRecursively() }

    private fun createTempDirectory(): File = kotlin.io.path.createTempDirectory("cut").toFile()

    private val gz: ByteArray = run {
        var seed = 7u
        val bytes = ByteArray(300_000) { seed = seed * 1_103_515_245u + 12_345u; ((seed shr 16).toInt() and 0x3f).toByte() }
        ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(bytes) } }.toByteArray()
    }

    private fun put(slot: Int, data: ByteArray, age: Long): File =
        File(saves, "kq7.%03d".format(slot)).apply { writeBytes(data); setLastModified(System.currentTimeMillis() - age * 1000) }

    private fun slot(n: Int, age: Long) = SaveSlot(n, "kq7", SaveFiles.AUTO_NAME, Instant.now().minusSeconds(age), 0.0, 0.0, null)

    @Test fun theRule() {
        val badCRC = gz.copyOf().also { it[it.size - 6] = (it[it.size - 6].toInt() xor 0xff).toByte() }
        assertTrue("cut short: a whole save is whole", gz.size > 65_536 && !SaveFiles.cutShort(gz))
        assertTrue("cut short: one cut at 64 KiB, or missing its last bytes, is cut short",
            SaveFiles.cutShort(gz.copyOf(65_536)) && SaveFiles.cutShort(gz.copyOf(gz.size - 4)) && SaveFiles.cutShort(gz.copyOf(12)))
        assertTrue("cut short: a wrong check is cut short", SaveFiles.cutShort(badCRC))
        assertTrue("cut short: an empty file is, an uncompressed save never is",
            SaveFiles.cutShort(ByteArray(0)) && !SaveFiles.cutShort("SCUMM save".toByteArray()))
    }

    @Test fun continuePassesItOver() {
        val whole1 = put(1, gz, 300); val cut2 = put(2, gz.copyOf(65_536), 100)
        val files = SaveFiles.files("kq7", saves)
        val newestFirst = listOf(slot(2, 100), slot(5, 200), slot(1, 300))    // slot 5's file not there yet
        assertEquals("cut short: Continue passes it over for the newest that opens, by when each was written",
            listOf(5, 1), SaveFiles.openable(newestFirst, files).map { it.slot })
        assertTrue("cut short: judged by the file", SaveFiles.cutShort(cut2) && !SaveFiles.cutShort(whole1))
        put(2, gz, 50)
        assertFalse("cut short: a whole save written over it is judged again", SaveFiles.cutShort(cut2))
    }

    @Test fun anEnginesUnfinishedFileIsNoSave() {
        put(3, gz, 10).renameTo(File(saves, "kq7.003.tmp"))
        assertEquals("cut short: an engine's unfinished file (.tmp) is no save", null, SaveFiles.files("kq7", saves)[3])
    }

    @Test fun byTheFileAndTheShelvesJudgement() {
        put(1, gz, 30); val empty4 = put(4, ByteArray(0), 10); val plain6 = put(6, ByteArray(200_000) { 0x41 }, 10)
        assertTrue("cut short: by the file, an empty one is, an uncompressed one never is (its first bytes decide)",
            SaveFiles.cutShort(empty4) && !SaveFiles.cutShort(plain6))
        assertEquals("cut short: the shelves' judgement, a game's slots cut short",
            setOf(4), SaveFiles.cutShortSlots(SaveFiles.files("kq7", saves)))
    }
}
