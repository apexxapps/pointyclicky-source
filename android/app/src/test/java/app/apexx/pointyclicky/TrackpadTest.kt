// Twin: TouchLayer.swift's rules (the trackpad), case by case (Twin's mapping R15), and its TrackpadTouchTest
package app.apexx.pointyclicky

import app.apexx.pointyclicky.engine.TouchState
import app.apexx.pointyclicky.play.PointerButton
import app.apexx.pointyclicky.play.TouchFeel
import app.apexx.pointyclicky.play.TouchHaptic
import app.apexx.pointyclicky.play.Trackpad
import app.apexx.pointyclicky.play.Trackpad.Action
import app.apexx.pointyclicky.play.Trackpad.Pt
import app.apexx.pointyclicky.play.TrackpadTouch
import app.apexx.pointyclicky.play.TrackpadTouch.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val lift = p.end(120)
        assertEquals(listOf(Act.Tap, Act.Feel(TouchHaptic.Click)), lift.acts)
        assertEquals(Action.Tap(Pt(160f, 100f)), p.decide(lift, 0, wide))     // GameEngine.tap: the left button, as no line is up
    }

    /** A line being said: a one-finger tap still goes to GameEngine.tap (which skips the line); two
     *  fingers do nothing, and a slide stays pointing (TouchLayer.swift's lift). */
    @Test fun whileALineIsSaidOnlyAOneFingerTapSkips() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        assertEquals(Action.Tap(Pt(160f, 100f)), p.decide(p.end(120), TouchState.TALKING, wide))
        val q = pad(); q.begin(Pt(1000f, 500f), 0); q.count(2)
        val two = q.end(120)
        assertFalse(two.goesOn)
        assertEquals(Action.Nothing, q.decide(two, TouchState.TALKING, wide))
        val r = pad(); r.begin(Pt(1000f, 500f), 0); r.move(Pt(1100f, 500f))
        assertEquals(Action.Nothing, r.decide(r.end(500), TouchState.TALKING, wide))
    }

    @Test fun aSlideMovesThePointerAndDoesntClick() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        assertEquals(Trackpad.Step(Trackpad.Moved.No), p.move(Pt(1008f, 500f)))
        assertEquals(Trackpad.Step(Trackpad.Moved.StartedPointing), p.move(Pt(1012f, 500f)))   // 12 > 10: pointing
        assertEquals(Trackpad.Step(Trackpad.Moved.Pointer), p.move(Pt(1062f, 500f)))
        assertEquals(170.8f, p.cursor.x, 0.01f)      // by how far it slid once pointing: (4 + 50) / 5, as iOS
        val lift = p.end(500)
        assertTrue(lift.acts.isEmpty())
        assertEquals(Action.Nothing, p.decide(lift, 0, wide))
    }

    @Test fun thePointerStaysOnThePicture() {
        val p = pad(); p.begin(Pt(0f, 0f), 0)
        p.move(Pt(-5000f, -5000f)); p.move(Pt(-10000f, -10000f))
        assertEquals(Pt(0f, 0f), p.cursor)
        p.end(10); p.begin(Pt(0f, 0f), 2000)
        p.move(Pt(20000f, 20000f)); p.move(Pt(40000f, 40000f))
        assertEquals(Pt(319f, 199f), p.cursor)
    }

    @Test fun twoFingersClickNothing() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.count(2)
        assertTrue(p.holdDue(400).isEmpty())
        val lift = p.end(500)
        assertTrue(lift.acts.isEmpty())
        assertEquals(Action.Nothing, p.decide(lift, 0, wide))
    }

    @Test fun aStillHoldRightClicksAndTheTouchThenOnlyPoints() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0)
        assertEquals(listOf(Act.RightClick, Act.Feel(TouchHaptic.RightClick)), p.holdDue(400))
        assertTrue(p.holdDue(500).isEmpty())                                   // once
        assertTrue(p.move(Pt(1100f, 500f)).acts.isEmpty())
        val lift = p.end(900)
        assertTrue(lift.acts.isEmpty())
        assertEquals(Action.Nothing, p.decide(lift, 0, wide))
    }

    @Test fun tapThenHoldDragsAndTheLiftLetsGo() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.end(100)
        p.begin(Pt(1000f, 500f), 200)
        assertEquals(listOf(Act.Press, Act.Feel(TouchHaptic.Grab)), p.holdDue(600))
        assertTrue(p.move(Pt(1100f, 500f)).acts.isEmpty())                     // a drag, already held
        val lift = p.end(1200)
        assertEquals(listOf(Act.Release, Act.Feel(TouchHaptic.LetGo)), lift.acts)
        assertFalse(lift.goesOn)
    }

    @Test fun tapThenASlideAtOnceGrabsAsPointingBegins() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.end(100)
        p.begin(Pt(1000f, 500f), 200)
        assertEquals(listOf(Act.Press, Act.Feel(TouchHaptic.Grab)), p.move(Pt(1100f, 500f)).acts)
        assertEquals(listOf(Act.Release, Act.Feel(TouchHaptic.LetGo)), p.end(500).acts)
    }

    @Test fun aCancelLetsAHeldButtonGoAndClicksNothing() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.end(100)
        p.begin(Pt(1000f, 500f), 200); p.holdDue(600)
        assertEquals(listOf(Act.Release), p.end(700, cancelled = true).acts)
        val q = pad(); q.begin(Pt(1000f, 500f), 0)
        assertTrue(q.end(100, cancelled = true).acts.isEmpty())
    }

    @Test fun directTouchsTouchesAreNotTheButtons() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0, trackpad = false)
        assertTrue(p.holdDue(400).isEmpty())
        assertTrue(p.end(500).acts.isEmpty())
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

    /** From 1.9.1 two fingers no longer look in the coat (a hold does, as a right click); a swipe up closes it. */
    @Test fun grimsCoatTwoFingersDoNothingAHoldLooksAndASwipeUpClosesIt() {
        val p = pad(); p.begin(Pt(100f, 500f), 0); p.count(2)
        assertEquals(Action.Nothing, p.decide(p.end(100), TouchState.COAT, wide))
        val h = pad(); h.begin(Pt(100f, 500f), 0); h.coatOpen = true
        assertEquals(listOf(Act.RightClick, Act.Feel(TouchHaptic.RightClick)), h.holdDue(400))
        val q = pad(); q.begin(Pt(1000f, 900f), 0); q.coatOpen = true
        q.move(Pt(1000f, 880f)); q.move(Pt(1000f, 600f))
        assertEquals(Action.CloseCoat, q.decide(q.end(300), TouchState.COAT, wide))
    }

    @Test fun coatOpenATapThenHoldIsAHold() {
        val p = pad(); p.begin(Pt(1000f, 500f), 0); p.coatOpen = true; p.end(100)
        p.begin(Pt(1000f, 500f), 200)                                          // the last touch found the coat open: no pair
        assertEquals(listOf(Act.RightClick, Act.Feel(TouchHaptic.RightClick)), p.holdDue(600))
    }

    // TrackpadTouchTest (TouchLayer.swift, `-sync-test`), case for case: the one grammar at the pointer.

    private val t0 = 1_800_000_000_000L
    private fun at(s: Double) = t0 + (s * 1000).toLong()
    private val a = Pt(100f, 100f)
    private fun buttons(acts: List<Act>) = acts.filter { it !is Act.Feel }
    private fun felt(acts: List<Act>) = acts.filterIsInstance<Act.Feel>().map { it.haptic }

    @Test fun aTapClicksFeltLight() {
        val r = TrackpadTouch()
        val acts = r.down(a, at(0.0)) + r.up(at(0.1))
        assertEquals(listOf(Act.Tap), buttons(acts)); assertEquals(listOf(TouchHaptic.Click), felt(acts))
    }

    @Test fun tapTapIsTwoTapsTwoLightFeels() {
        val r = TrackpadTouch()
        val acts = r.down(a, at(0.0)) + r.up(at(0.1)) + r.down(Pt(104f, 98f), at(0.25)) + r.up(at(0.3))
        assertEquals(listOf(Act.Tap, Act.Tap), buttons(acts)); assertEquals(listOf(TouchHaptic.Click, TouchHaptic.Click), felt(acts))
    }

    @Test fun aHoldRightClicksFeltFirmerAndThenOnlyPoints() {
        val r = TrackpadTouch()
        r.down(a, at(0.0))
        val due = r.holdAt
        val acts = r.holdDue(at(0.4))
        val after = r.slid() + r.up(at(0.9))
        assertEquals(at(0.0) + TouchFeel.HOLD_MS, due)
        assertEquals(listOf(Act.RightClick, Act.Feel(TouchHaptic.RightClick)), acts)
        assertTrue("after a hold's right click the touch only points", after.isEmpty())
        assertFalse("a hold is never the left button held", acts.contains(Act.Press))
    }

    @Test fun tapThenHoldHoldsTheLeftAThunkAsItGrabsATickAsItLetsGo() {
        val r = TrackpadTouch()
        r.down(a, at(0.0)); r.up(at(0.1))
        r.down(a, at(0.2))
        val acts = r.holdDue(at(0.6))
        val slid = r.slid(); val lift = r.up(at(1.2))
        assertEquals(listOf(Act.Press, Act.Feel(TouchHaptic.Grab)), acts)
        assertTrue(slid.isEmpty()); assertEquals(listOf(Act.Release, Act.Feel(TouchHaptic.LetGo)), lift)
    }

    @Test fun tapThenASlideAtOnceIsADrag() {
        val r = TrackpadTouch()
        r.down(a, at(0.0)); r.up(at(0.1))
        r.down(a, at(0.2))
        assertEquals(listOf(Act.Press, Act.Release), buttons(r.slid() + r.up(at(0.5))))
    }

    @Test fun aHoldLateOrFarFromTheTapIsARightClick() {
        var r = TrackpadTouch()
        r.down(a, at(0.0)); r.up(at(0.1))
        val late = r.down(a, at(0.9)) + r.holdDue(at(1.3))
        r = TrackpadTouch()
        r.down(a, at(0.0)); r.up(at(0.1))
        val far = r.down(Pt(300f, 300f), at(0.2)) + r.holdDue(at(0.6))
        assertEquals(listOf(Act.RightClick), buttons(late)); assertEquals(listOf(Act.RightClick), buttons(far))
    }

    @Test fun aSlideClicksNothingAndNeverHolds() {
        val r = TrackpadTouch()
        r.down(a, at(0.0))
        assertTrue((r.slid() + r.holdDue(at(1.0)) + r.up(at(1.1))).isEmpty())
    }

    @Test fun noTwoFingerRightClick() {
        val r = TrackpadTouch()
        r.down(a, at(0.0))
        assertTrue((r.second() + r.holdDue(at(0.5)) + r.up(at(0.6))).isEmpty())
    }

    @Test fun aCancelLetsAHeldButtonGo() {
        val r = TrackpadTouch()
        r.down(a, at(0.0)); r.up(at(0.1)); r.down(a, at(0.2)); r.holdDue(at(0.6))
        assertEquals(listOf(Act.Release), r.cancel()); assertTrue(r.up(at(1.0)).isEmpty())
    }

    @Test fun coatOpenATapThenHoldIsAHoldNoPair() {
        val r = TrackpadTouch(); r.pairs = false
        r.down(a, at(0.0)); r.up(at(0.1)); r.down(a, at(0.2))
        assertEquals(listOf(Act.RightClick), buttons(r.holdDue(at(0.6))))
    }
}
