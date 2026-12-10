// Twin: TouchLayer.swift's rules (the trackpad), case by case (Twin's mapping R15)
package app.apexx.pointyclicky

import app.apexx.pointyclicky.engine.TouchState
import app.apexx.pointyclicky.play.PointerButton
import app.apexx.pointyclicky.play.Trackpad
import app.apexx.pointyclicky.play.Trackpad.Action
import app.apexx.pointyclicky.play.Trackpad.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackpadTest {
    /** A 320×200 game drawn 5 device pixels a game pixel, on a 2400-wide screen. */
    private fun pad() = Trackpad(320, 200).apply { scale = 5f }
    private val wide = 2400f

    @Test fun startsMidPicture() = assertEquals(Pt(160f, 100f), pad().cursor)

    @Test fun aTapIsATapAtTheCursor() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        p.move(Pt(1004f, 500f))                         // under two game pixels (10 device): still a tap
        val a = p.decide(p.end(120), 0, wide)
        assertEquals(Action.Tap(Pt(160f, 100f)), a)     // GameEngine.tap: the left button, as no line is up
    }

    /** A line being said: a one-finger tap still goes to GameEngine.tap (which skips the line); two
     *  fingers stay the right button, and a slide stays pointing (TouchLayer.swift's lift). */
    @Test fun whileALineIsSaidOnlyAOneFingerTapSkips() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        assertEquals(Action.Tap(Pt(160f, 100f)), p.decide(p.end(120), TouchState.TALKING, wide))
        val q = pad(); q.begin(Pt(1000f, 500f), 0); q.count(2)
        assertEquals(Action.Click(PointerButton.Right, Pt(160f, 100f)), q.decide(q.end(120), TouchState.TALKING, wide))
        val r = pad(); r.begin(Pt(1000f, 500f), 0); r.move(Pt(1100f, 500f))
        assertEquals(Action.Nothing, r.decide(r.end(500), TouchState.TALKING, wide))
    }

    @Test fun aSlideMovesThePointerAndDoesntClick() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        assertEquals(Trackpad.Moved.No, p.move(Pt(1008f, 500f)))
        assertEquals(Trackpad.Moved.StartedPointing, p.move(Pt(1012f, 500f)))   // 12 > 10: pointing
        assertEquals(Trackpad.Moved.Pointer, p.move(Pt(1062f, 500f)))
        assertEquals(170.8f, p.cursor.x, 0.01f)      // by how far it slid once pointing: (4 + 50) / 5, as iOS
        assertEquals(Action.Nothing, p.decide(p.end(500), 0, wide))
    }

    @Test fun thePointerStaysOnThePicture() {
        val p = pad(); p.begin(Pt(0f, 0f), 0)
        p.move(Pt(-5000f, -5000f)); p.move(Pt(-10000f, -10000f))
        assertEquals(Pt(0f, 0f), p.cursor)
        p.end(10); p.begin(Pt(0f, 0f), 20)
        p.move(Pt(20000f, 20000f)); p.move(Pt(40000f, 40000f))
        assertEquals(Pt(319f, 199f), p.cursor)
    }

    @Test fun twoFingersClickRight() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.count(2)
        assertEquals(Action.Click(PointerButton.Right, Pt(160f, 100f)), p.decide(p.end(100), 0, wide))
    }

    @Test fun aStillHoldPressesAndTheLiftReleases() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        assertEquals(PointerButton.Left, p.holdDue())
        assertNull(p.holdDue())                                                 // once
        p.move(Pt(1100f, 500f))                                                // a drag
        val a = p.decide(p.end(900), 0, wide)
        assertTrue(a is Action.Release && a.button == PointerButton.Left)
    }

    @Test fun twoFingersHoldTheRightButton() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.count(2)
        assertEquals(PointerButton.Right, p.holdDue())
    }

    @Test fun noHoldOncePointing() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        p.move(Pt(1100f, 500f))
        assertNull(p.holdDue())
    }

    @Test fun grimAQuickFlickUpPutsAwayAndThePointerGoesBack() {
        val p = pad(); p.begin(Pt(1000f, 900f), 0)
        p.move(Pt(1000f, 880f)); p.move(Pt(1005f, 700f))                       // up 200 device px (> 20 game px)
        val a = p.decide(p.end(200), TouchState.HOLDING, wide)
        assertEquals(Action.PutAway(Pt(160f, 100f)), a)
    }

    @Test fun aSlowFlickIsPointing() {
        val p = pad(); p.begin(Pt(1000f, 900f), 0)
        p.move(Pt(1000f, 880f)); p.move(Pt(1005f, 700f))
        assertEquals(Action.Nothing, p.decide(p.end(800), TouchState.HOLDING, wide))
    }

    @Test fun grimsCoatGoesByThirdsAndTheFingerDoesntSteer() {
        for ((x, third) in listOf(100f to 320f / 6, 1200f to 160f, 2300f to 5 * 320f / 6)) {
            val p = pad(); p.begin(Pt(x, 500f), 0); p.coatOpen = true
            p.move(Pt(x + 2f, 500f))
            assertEquals(Action.Click(PointerButton.Left, Pt(third, 100f)), p.decide(p.end(100), TouchState.COAT, wide))
        }
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.coatOpen = true
        p.move(Pt(1000f, 600f)); p.move(Pt(1300f, 600f))
        assertEquals(Pt(160f, 100f), p.cursor)                                 // the pointer stays still
    }

    @Test fun grimsCoatTwoFingersLookAndASwipeUpClosesIt() {
        val p = pad(); p.begin(Pt(100f, 500f), 0); p.count(2)
        assertEquals(Action.Click(PointerButton.Right, Pt(160f, 100f)), p.decide(p.end(100), TouchState.COAT, wide))
        val q = pad(); q.begin(Pt(1000f, 900f), 0); q.coatOpen = true
        q.move(Pt(1000f, 880f)); q.move(Pt(1000f, 600f))
        assertEquals(Action.CloseCoat, q.decide(q.end(300), TouchState.COAT, wide))
    }
}
