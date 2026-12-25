// Twin: Library.swift's onTheGrid and SquashedAudio.swift (iOS proves both by eye: a save's picture on
// a game page, Jon's Curse of Monkey Island).
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.services.SquashedAudio
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SavePicturesTest {
    private val base: File = Files.createTempDirectory("pictures").toFile()
    @After fun gone() { base.deleteRecursively() }

    @Test fun aHighResolutionPictureIsCutByAWholeNumberToVGAWidth() {
        assertEquals("a VGA game's stays", 1, Library.gridFactor(320))
        assertEquals("an engine's half-size thumbnail stays", 1, Library.gridFactor(160))
        assertEquals("Grim's 640 halves", 2, Library.gridFactor(640))
        assertEquals("a picture a little wider than VGA halves", 2, Library.gridFactor(321))
        assertEquals("three times VGA", 3, Library.gridFactor(960))
    }

    @Test fun theCutAveragesEachBlock() {
        val black = 0xFF000000.toInt(); val white = 0xFFFFFFFF.toInt()
        // 4×2: a black and white checker on the left half, white on the right.
        val pixels = intArrayOf(black, white, white, white, white, black, white, white)
        val out = Library.gridPixels(pixels, 4, 2, 2)
        assertEquals(2, out.size)
        assertEquals("a checker averages to its grey", 0xFF808080.toInt(), out[0])
        assertEquals("white stays white", white, out[1])
        assertArrayEquals("leftover edge pixels dropped", intArrayOf(black), Library.gridPixels(intArrayOf(black, black, white, black, black, white), 3, 2, 2))
    }

    private fun folder(name: String, vararg files: Pair<String, String>): File {
        val f = File(base, name)
        for ((path, text) in files) File(f, path).apply { parentFile!!.mkdirs(); writeText(text) }
        return f
    }

    @Test fun aCopyWhoseSoundTheOldToolsSquashedIsFound() {
        assertTrue("CMI's bundle rewritten (LB23)", SquashedAudio.found(folder("comi", "RESOURCE/VOXDISK1.BUN" to "LB23...."), "comi"))
        assertFalse("CMI's own bundle (LB83)", SquashedAudio.found(folder("comi2", "resource/voxdisk1.bun" to "LB83...."), "comi"))
        assertTrue("The Dig's", SquashedAudio.found(folder("dig", "DIGVOICE.BUN" to "LB23"), "dig"))
        assertTrue("Full Throttle's MONSTER.SOU replaced", SquashedAudio.found(folder("ft", "MONSTER.SOG" to "x"), "ft"))
        assertFalse("Full Throttle's own", SquashedAudio.found(folder("ft2", "MONSTER.SOU" to "x"), "ft"))
        assertFalse("another game is never asked", SquashedAudio.found(folder("mi2", "MONSTER.SOG" to "x"), "monkey2"))
        assertFalse("two folders down isn't looked in", SquashedAudio.found(folder("comi3", "a/b/voxdisk1.bun" to "LB23"), "comi"))
    }
}
