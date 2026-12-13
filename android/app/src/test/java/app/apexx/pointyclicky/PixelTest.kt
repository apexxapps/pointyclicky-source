// The pure rules the screens stand on, case for case with the iOS app's (Pixel.swift,
// SaveFiles.swift, Format.swift, Fill.swift).
package app.apexx.pointyclicky

import app.apexx.pointyclicky.design.Fill
import app.apexx.pointyclicky.design.PixelScale
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.SaveFiles
import org.junit.Assert.assertEquals
import org.junit.Test

class PixelTest {
    private fun px(w: Float, h: Float, scale: Float) = PixelScale.forScreen(PixelScale.Size2(w, h), scale)

    @Test fun theUiPixel() {
        // The Pixel 10a, in device pixels (Android passes a scale of 1): 1080 / 200 = 5.4 → 5.
        assertEquals(5f, px(1080f, 2424f, 1f))
        // The same in landscape: whichever way it is held.
        assertEquals(5f, px(2424f, 1080f, 1f))
        // The iPhone 17 Pro (402 × 874 pt at 3x): 2.01 → 6 device pixels → 2 pt.
        assertEquals(2f, px(402f, 874f, 3f))
        // A whole number that would waste more than a fifth of the screen fits exactly instead.
        // (200×100 in 700×280: the fit is 2.8, the whole 2 wastes too much.)
        assertEquals(2.8f, PixelScale.zoom(PixelScale.Size2(200f, 100f), PixelScale.Size2(700f, 280f), 1f), 0.0001f)
        // Play's picture drawn sharp (PixelScale.sharp): the whole-pixel zoom under the fit, a whole one as it is.
        assertEquals(5f, PixelScale.sharp(PixelScale.fill(PixelScale.vga, PixelScale.Size2(2424f, 1080f)), 1f), 0.0001f)   // a Pixel 10a's 5.4 drawn at 5
        assertEquals(5f, PixelScale.sharp(5f, 1f), 0.0001f)
        assertEquals(1f, PixelScale.sharp(0.6f, 1f), 0.0001f)                                                              // never under one
        assertEquals(1.5f, PixelScale.sharp(1.9f, 2f), 0.0001f)
    }

    @Test fun theSlotLaw() {
        assertEquals(SaveFiles.Kind.Auto, SaveFiles.kind(3, ""))
        assertEquals(SaveFiles.Kind.Quick, SaveFiles.kind(7, ""))
        assertEquals(SaveFiles.Kind.Kept, SaveFiles.kind(12, ""))
        // A kept slot is a kept moment whatever its name.
        assertEquals(SaveFiles.Kind.Kept, SaveFiles.kind(12, "Autosave"))
        // 99, where the old quicksave sat, goes by its name.
        assertEquals(SaveFiles.Kind.Quick, SaveFiles.kind(99, "Quicksave · Woodtick"))
        assertEquals(SaveFiles.Kind.Auto, SaveFiles.kind(0, ""))
        assertEquals(SaveFiles.Kind.Kept, SaveFiles.kind(2, "By the bridge"))
        assertEquals(5, SaveFiles.slot("Saves/monkey2.s05"))
        assertEquals(6, SaveFiles.slot("Saves/tlj-006.tlj"))
        assertEquals(null, SaveFiles.slot("Journal/j05.json"))
        assertEquals("Saves/sky-vm.011", SaveFiles.renamed("Saves/sky-vm.003", 11))
        assertEquals("Saves/grim12.gsv", SaveFiles.renamed("Saves/grim06.gsv", 12))
        assertEquals("Journal/j06.json", SaveFiles.journal(6))
    }

    @Test fun theWords() {
        assertEquals(35, Format.percent(0.346))
        assertEquals("2h 14m", Format.duration(2 * 3600 + 14 * 60 + 5.0))
        assertEquals("6m", Format.duration(6 * 60.0))
        assertEquals("5.47 GB", Format.bytes(5_470_000_000))
        assertEquals("12.4 MB", Format.bytes(12_400_000))
    }

    @Test fun theFill() {
        assertEquals(0, Fill.lit(10, 0.0))
        assertEquals(1, Fill.lit(10, 0.01))
        assertEquals(4, Fill.lit(10, 0.45))
        assertEquals(10, Fill.lit(10, 1.5))
    }
}
