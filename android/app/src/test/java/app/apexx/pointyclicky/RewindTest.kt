// Twin: none (iOS has no XCTest target); Journal.swift, SaveStory.swift, SaveFiles.swift's seam rules
package app.apexx.pointyclicky

import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.hints.SaveStory
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveSlot
import app.apexx.pointyclicky.models.SkyIndex
import app.apexx.pointyclicky.services.Prefs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/** Save before rewind: the seam ("Before you went back") is a kept moment whose journal says
 *  `seam: true`, and only then; the JSON is iOS's (a save's journal reads on either phone). */
class RewindTest {
    private fun slot(n: Int, name: String, story: SaveStory?) =
        SaveSlot(n, "sky", name, Instant.ofEpochSecond(1_000), 0.0, 0.0, null, story)

    @Test fun aSeamsJournalSaysSoAndReadsBack() {
        val j = Journal(run = 12.0, seam = true)
        val o = j.encode()
        assertTrue(o.getBoolean("seam"))
        assertEquals(true, Journal.decode(JSONObject(o.toString())).seam)
    }

    @Test fun anOrdinaryJournalHasNoSeamKey() {
        val o = Journal(run = 12.0).encode()
        assertFalse(o.has("seam"))
        assertNull(Journal.decode(JSONObject("""{"run": 3}""")).seam)
    }

    @Test fun theSeamIsNamedApartFromItsKind() {
        val seam = slot(11, SaveFiles.SEAM_NAME, SaveStory(seam = true))
        val kept = slot(12, SaveFiles.KEPT_NAME, SaveStory())
        assertTrue(seam.isSeam)
        assertFalse(kept.isSeam)
        assertEquals(SaveFiles.Kind.Kept, seam.kind)
        assertEquals("Before you went back", SaveFiles.label(seam))
        assertEquals(SaveFiles.KEPT_NAME, SaveFiles.label(kept))
    }

    @Test fun theStoryCacheKeepsTheSeam() {
        val story = SaveStory(progress = 0.5, seam = true)
        assertEquals(true, SaveStory.decode(JSONObject(story.encode().toString())).seam)
        assertNull(SaveStory.decode(JSONObject(SaveStory(progress = 0.5).encode().toString())).seam)
    }

    // -sync-test 11: kept slots end at 98, one bound for handing them out and for reading them: a
    // copy kept in the last kept slot (an autosave's, carrying the engine's "Autosave") is a kept
    // moment, never taken back into the autosaves' rotation; 99 keeps its name's kind.
    @Test fun keptSlotsEndAt98() {
        Prefs.start(FakePrefs(), FakePrefs())
        SaveFiles.remember(120, "kept-bound-test")
        val bound = SaveFiles.keptSlots("kept-bound-test")
        assertEquals(SaveFiles.KEPT_TO, bound.last)
        assertEquals(SaveFiles.Kind.Kept, SaveFiles.kind(bound.last, SaveFiles.AUTO_NAME))
        assertEquals(SaveFiles.Kind.Auto, SaveFiles.kind(99, SaveFiles.AUTO_NAME))
        assertEquals(SaveFiles.KEPT_TO, SaveFiles.keptSlots("never-run-test").last)
    }

    // -sync-test 12: a seam is known by its journal or, when its journal never arrived, by its name.
    @Test fun aSeamIsKnownByItsNameWithoutItsJournal() {
        val named = slot(12, SaveFiles.SEAM_NAME, null)
        val own = slot(13, SaveFiles.KEPT_NAME, null)
        assertTrue(named.isSeam)
        assertFalse(own.isSeam)
        assertEquals(SaveFiles.SEAM_NAME, SaveFiles.label(named))
        // Only a kept moment can be a seam: a quicksave that says so isn't.
        assertFalse(slot(7, "Quicksave", SaveStory(seam = true)).isSeam)
    }

    // -sync-test 13: Steel Sky's own index of names (SkyIndex): a save the app copies takes its name
    // to the new slot, a move or a removal frees the old entry, every other entry stays as it was.
    @Test fun steelSkysIndexFollowsACopyAndAMove() {
        val base = java.nio.file.Files.createTempDirectory("sky-index").toFile()
        val before = runCatching { Paths.appSupport }.getOrNull()
        try {
            Paths.appSupport = base
            val sky = File(base, "sky"); val saves = File(sky, Paths.SAVES_FOLDER).apply { mkdirs() }
            val names = MutableList(SkyIndex.COUNT) { "" }; names[0] = "Autosave"; names[5] = "Quicksave"; names[12] = "Old seam"
            File(saves, SkyIndex.FILE).writeBytes(names.flatMap { it.toByteArray().toList() + 0.toByte() }.toByteArray())
            for (n in listOf(1, 6)) File(saves, "SKY-VM.%03d".format(n)).writeText("save $n")
            val copied = SaveFiles.carry(1, 11, "Saves/SKY-VM.001", sky, "sky", copy = true)
            val moved = SaveFiles.carry(6, 12, "Saves/SKY-VM.006", sky, "sky", copy = false)
            val after = SkyIndex.read(saves)
            assertTrue(copied && moved)
            assertEquals(SkyIndex.COUNT, after.size)
            assertEquals(listOf("Autosave", "", "Autosave", "Quicksave", "Old seam"), listOf(after[0], after[5], after[10], after[11], after[12]))
            assertTrue(after.withIndex().all { it.index in setOf(0, 10, 11, 12) || it.value.isEmpty() })
            // The index as it was is kept in History first, and a gzipped index (ScummVM's own) reads the same.
            assertTrue((File(File(base, "History"), "sky").list() ?: emptyArray()).any { it.endsWith("-" + SkyIndex.FILE) })
            val gz = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(File(saves, SkyIndex.FILE).readBytes()) } }
            File(saves, SkyIndex.FILE).writeBytes(gz.toByteArray())
            assertEquals(after, SkyIndex.read(saves))
        } finally {
            base.deleteRecursively()
            before?.let { Paths.appSupport = it }
        }
    }

    // The game list's `room`: the share of a save's picture that is the room (Game.room); 1 without it.
    @Test fun theRoomShareComesFromTheGameList() {
        assertEquals(0.72f, Game.decode(JSONObject("""{"id":"monkey","title":"M","room":0.72}""")).room, 0.0001f)
        assertEquals(1f, Game.decode(JSONObject("""{"id":"sky","title":"S"}""")).room, 0.0001f)
        assertEquals("scene-sky", Game.decode(JSONObject("""{"id":"sky","title":"S"}""")).scene)
    }
}
