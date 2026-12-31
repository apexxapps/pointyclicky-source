// Twin: SaveSyncTest.swift (picture settle)
package app.apexx.pointyclicky

import app.apexx.pointyclicky.play.PictureSettle
import org.junit.Assert.assertEquals
import org.junit.Test

/** A picture coming in after a load, reading by reading: the reading it settles at (PlaySession.PictureSettle). */
class PictureSettleTest {
    private fun settles(readings: List<Double?>): Int? {
        val s = PictureSettle()
        return readings.indexOfFirst { s.settled(it) }.takeIf { it >= 0 }
    }

    @Test fun aRoomFadingInFromBlackSettlesOnceLitAndNoBrighter() {
        assertEquals("Queen's fade, 29 Dec 2026", 6, settles(listOf(0.0, 0.0, 0.05, 0.14, 0.26, 0.31, 0.31)))
        assertEquals(null, settles(listOf(0.0, 0.0, 0.0, 0.0)))
    }

    @Test fun aLitPictureSettlesAtItsSecondReadingAMovingOneToo() {
        assertEquals(1, settles(listOf(0.4, 0.4)))
        assertEquals(1, settles(listOf(0.4, 0.39)))
        assertEquals(1, settles(listOf(0.4, 0.405)))
        assertEquals("no picture waits on nothing", 0, settles(listOf(null)))
    }
}
