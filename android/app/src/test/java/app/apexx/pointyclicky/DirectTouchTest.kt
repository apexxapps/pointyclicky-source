// Twin: DirectTouch.swift's DirectTouchTest (`-sync-test` part 16), case for case, and the guide's one mapping
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.ControlsSetting
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.play.ControlsGuide
import app.apexx.pointyclicky.play.DirectLook
import app.apexx.pointyclicky.play.DirectPad
import app.apexx.pointyclicky.play.DirectTouch
import app.apexx.pointyclicky.play.DirectTouch.Act
import app.apexx.pointyclicky.play.PointerButton
import app.apexx.pointyclicky.play.TouchFeel
import app.apexx.pointyclicky.play.TouchHaptic
import app.apexx.pointyclicky.play.Trackpad.Pt
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DirectTouchTest {
    private val t0 = 1_800_000_000_000L
    private fun at(s: Double) = t0 + (s * 1000).toLong()
    private val a = Pt(100f, 100f); private val b = Pt(200f, 150f); private val far = Pt(160f, 100f)
    private fun r() = DirectTouch<String>(4f)
    private fun presses(acts: List<Act>) = acts.filter { it is Act.Click || it is Act.Press || it is Act.Release || it == Act.Tap }
    private val left = PointerButton.Left; private val right = PointerButton.Right

    @Test fun aTapClicksWhereItLands() {
        val r = r()
        val acts = r.down("1", a, at(0.0)) + r.up("1", at(0.1))
        assertEquals(listOf(Act.Point(a), Act.Tap), acts.take(2))
        assertEquals(listOf(Act.Tap), presses(acts))
    }

    @Test fun tapTapIsADoubleClickAtTheFirstTap() {
        val r = r()
        val acts = r.down("1", a, at(0.0)) + r.up("1", at(0.1))
        val second = r.down("2", Pt(104f, 102f), at(0.25)) + r.up("2", at(0.3))
        assertEquals(listOf(Act.Tap), presses(acts))
        assertEquals(Act.Point(a), second.first())
        assertEquals(listOf(Act.Press(left), Act.Release(left)), presses(second))
        // A double-click is felt as two light taps, no grab.
        assertEquals(listOf(Act.Feel(TouchHaptic.Click), Act.Feel(TouchHaptic.Click)), (acts + second).filterIsInstance<Act.Feel>())
    }

    @Test fun tapThenHoldDragsWithTheLeftHeld() {
        val r = r()
        r.down("1", a, at(0.0)); r.up("1", at(0.1))
        val acts = r.down("2", a, at(0.2))
        val dragTo = r.move("2", b, at(0.8)); val let1 = r.up("2", at(1.0))
        assertEquals(listOf(Act.Press(left)), presses(acts))
        assertEquals(listOf(Act.Feel(TouchHaptic.Grab), Act.Point(b)), dragTo)
        assertEquals(listOf(Act.Release(left)), presses(let1))
        assertEquals(null, r.holdAt)
        // A held button's feels: a light tap as it lands, a thunk as it drags, a tick as it lets go.
        assertTrue(acts.contains(Act.Feel(TouchHaptic.Click)) && let1.contains(Act.Feel(TouchHaptic.LetGo)))
    }

    @Test fun tapThenHoldHeldStillIsGrabbedFeltAndLetGo() {
        val r = r()
        r.down("1", a, at(0.0)); r.up("1", at(0.1))
        val still = r.down("2", a, at(0.2)) + r.holdDue(at(0.6)) + r.up("2", at(0.9))
        assertEquals(listOf(Act.Press(left), Act.Release(left)), presses(still))
        assertEquals(listOf(Act.Feel(TouchHaptic.Grab), Act.Feel(TouchHaptic.LetGo)),
            still.filter { it == Act.Feel(TouchHaptic.Grab) || it == Act.Feel(TouchHaptic.LetGo) })
    }

    @Test fun aSecondTouchFarAwayOrLateIsItsOwnTap() {
        var r = r()
        r.down("1", a, at(0.0)); r.up("1", at(0.1))
        val acts = r.down("2", Pt(300f, 300f), at(0.2)) + r.up("2", at(0.25))
        r = r()
        r.down("1", a, at(0.0)); r.up("1", at(0.1))
        val late = r.down("2", a, at(0.9)) + r.up("2", at(0.95))
        assertEquals(listOf(Act.Tap), presses(acts)); assertEquals(listOf(Act.Tap), presses(late))
    }

    @Test fun aHoldRightClicksAtTheFingerFelt() {
        val r = r()
        r.down("1", a, at(0.0))
        val due = r.holdAt
        val acts = r.holdDue(at(0.4))
        val after = r.move("1", b, at(0.6)) + r.up("1", at(0.7))
        assertEquals(at(0.0) + TouchFeel.HOLD_MS, due)
        assertEquals(listOf(Act.Point(a), Act.Click(right), Act.Feel(TouchHaptic.RightClick)), acts)
        assertTrue(presses(after).isEmpty())
        // A tap after a hold is a tap, not a tap-hold.
        assertEquals(listOf(Act.Tap), presses(r.down("2", a, at(0.8)) + r.up("2", at(0.85))))
    }

    @Test fun aSlideNudgesThePointerNothingPressed() {
        val r = r()
        r.down("1", a, at(0.0))
        val acts = r.move("1", Pt(102f, 100f), at(0.05))
        val started = r.move("1", far, at(0.1)); val more = r.move("1", Pt(170f, 110f), at(0.2))
        val noHold = r.holdAt == null && r.holdDue(at(1.0)).isEmpty()
        val lift = r.up("1", at(1.1))
        assertTrue("a slide inside the slop is still", acts.isEmpty())
        assertEquals("a slide nudges the pointer the whole way from the landing (the slop is caught up)", listOf(Act.Nudge(Pt(60f, 0f))), started)
        assertEquals(listOf(Act.Nudge(Pt(10f, 10f))), more)
        assertTrue("once a slide, no hold", noHold)
        assertTrue(presses(lift).isEmpty()); assertEquals(Act.Lifted(true), lift.last())
    }

    private fun sliding(): DirectTouch<String> { val d = r(); d.down("1", a, at(0.0)); d.move("1", far, at(0.1)); return d }

    @Test fun secondFingerTheSameSetAtThePointer() {
        var r = sliding()
        var acts = r.down("2", b, at(0.5)) + r.up("2", at(0.6))
        assertEquals("a tap is a left click at the pointer", listOf(Act.Click(left)), presses(acts))
        assertFalse(acts.any { it is Act.Point })
        val again = r.down("3", b, at(0.75)) + r.up("3", at(0.8))
        assertEquals("tap tap is a double-click", listOf(Act.Press(left), Act.Release(left)), presses(again))

        r = sliding()
        r.down("2", b, at(0.5)); r.up("2", at(0.6))
        acts = r.down("3", b, at(0.7))
        val slid = r.move("1", Pt(190f, 120f), at(1.0)); val released = r.up("3", at(1.5))
        assertEquals(listOf(Act.Press(left)), presses(acts))
        assertEquals(listOf(Act.Feel(TouchHaptic.Grab), Act.Nudge(Pt(30f, 20f))), slid)
        assertEquals(listOf(Act.Release(left)), presses(released))

        r = sliding()
        r.down("2", b, at(0.5))
        acts = r.holdDue(at(0.9)) + r.up("2", at(1.0))
        assertEquals("a hold is a right click at the pointer", listOf(Act.Click(right)), presses(acts))
        assertTrue(acts.contains(Act.Feel(TouchHaptic.RightClick)))

        r = sliding()
        r.down("2", b, at(0.5)); r.move("2", Pt(260f, 150f), at(0.6))
        acts = r.holdDue(at(0.9)) + r.up("2", at(1.0))
        assertTrue("one that moves clicks nothing", presses(acts).isEmpty())
    }

    @Test fun aFingerRestingThenASecondsTapIsALeftClickAtThePointer() {
        val r = r()
        r.down("1", a, at(0.0))
        val acts = r.down("2", b, at(0.25)) + r.up("2", at(0.35)) + r.up("1", at(0.45))
        assertEquals(listOf(Act.Click(left)), presses(acts))
        assertFalse(acts.contains(Act.Click(right)))
        assertEquals(Act.Lifted(false), acts.last())
    }

    // The two-finger tap (1.10.0): two fingers landing together and lifting soon, a right click at
    // the pointer as the first lifts, felt as a hold's; never a left click first, never the finger's place.
    private fun twoTap(r: DirectTouch<String>, firstUp: String = "1"): List<Act> =
        r.down("1", a, at(0.0)) + r.down("2", b, at(0.05)) + r.move("1", Pt(103f, 101f), at(0.1)) +
            r.up(firstUp, at(0.2)) + r.up(if (firstUp == "1") "2" else "1", at(0.23))

    @Test fun aTwoFingerTapIsOneRightClickAtThePointer() {
        val acts = twoTap(r())
        assertTrue("direct: a two-finger tap is one right click at the pointer, no left click first",
            presses(acts) == listOf(Act.Click(right)) && acts.contains(Act.Feel(TouchHaptic.RightClick)) && acts.none { it is Act.Point }
                && acts.last() == Act.Lifted(false))
        assertEquals("direct: a two-finger tap whose second finger lifts first is the same right click", listOf(Act.Click(right)), presses(twoTap(r(), firstUp = "2")))
        assertEquals("direct flipped: a two-finger tap is still a right click at the pointer", listOf(Act.Click(right)), presses(twoTap(flip())))
    }

    @Test fun aPairThatSpreadsIsThePinchsNoClick() {
        val r = r()
        r.down("1", a, at(0.0)); r.down("2", b, at(0.05))
        r.move("1", Pt(70f, 100f), at(0.1)); r.move("2", Pt(240f, 160f), at(0.12))
        val spreading = r.mayPinch
        val acts = r.up("1", at(0.2)) + r.up("2", at(0.22))
        assertTrue("direct: a pair that spreads is the pinch's, no click", spreading && presses(acts).isEmpty())
    }

    @Test fun aTwoFingerDoubleTapIsTwoRightClicks() {
        val r = r()
        val acts = twoTap(r)
        val again2 = r.down("3", a, at(0.28)) + r.down("4", b, at(0.3)) + r.up("3", at(0.36)) + r.up("4", at(0.38))
        assertTrue("direct: a two-finger double tap is two right clicks, inside the double-click time, no left",
            presses(acts) == listOf(Act.Click(right)) && presses(again2) == listOf(Act.Click(right)) && 360 - 200 < TouchFeel.AGAIN_MS)
    }

    private data class Held(val held: List<Act>, val slid: List<Act>, val firstUp: List<Act>, val lastUp: List<Act>)
    private fun twoHeld(r: DirectTouch<String>): Held {
        r.down("1", a, at(0.0)); r.down("2", b, at(0.05))
        val held = r.holdDue(at(0.45)); val pinch = r.mayPinch
        val slid = r.move("1", Pt(140f, 120f), at(0.6)) + r.move("2", Pt(240f, 170f), at(0.6))
        return Held(held + if (pinch) listOf(Act.Tap) else emptyList(), slid, r.up("1", at(0.8)), r.up("2", at(0.9)))
    }

    @Test fun aTwoFingerHoldIsTheRightButtonHeld() {
        var h = twoHeld(r())
        assertEquals("direct: a two-finger hold is the right button held at the pointer, a thunk", listOf(Act.Press(right), Act.Feel(TouchHaptic.Grab)), h.held)
        assertTrue("direct: sliding on with the right held moves the pointer (a right drag), no pinch, nothing let go",
            h.slid.contains(Act.Nudge(Pt(40f, 20f))) && presses(h.slid).isEmpty())
        assertTrue("direct: the right button is let go only as the last of the two lifts",
            presses(h.firstUp).isEmpty() && presses(h.lastUp) == listOf(Act.Release(right)) && h.lastUp.contains(Act.Feel(TouchHaptic.LetGo)))
        h = twoHeld(flip())
        assertTrue("direct flipped: a two-finger hold is still the right button held (two fingers never flip)",
            presses(h.held) == listOf(Act.Press(right)) && presses(h.lastUp) == listOf(Act.Release(right)))
        val r = r()
        r.down("1", a, at(0.0)); r.down("2", b, at(0.05)); r.holdDue(at(0.45))
        assertTrue("direct: a cancel lets the held right button go", r.cancel() == listOf(Act.Release(right)) && r.isIdle)
    }

    @Test fun precisionAndTwoFurtherFingers() {
        var r = sliding()
        r.down("2", b, at(0.5)); r.down("3", Pt(240f, 150f), at(0.55))
        var acts = r.holdDue(at(0.95)) + r.up("3", at(1.1)) + r.up("2", at(1.2))
        val steers = r.move("1", Pt(190f, 120f), at(1.3))
        assertTrue("direct: Precision, two further fingers held are the right held, let go as they lift, the slide steering on",
            presses(acts) == listOf(Act.Press(right), Act.Release(right)) && steers == listOf(Act.Nudge(Pt(30f, 20f))))
        r = sliding()
        acts = r.down("2", b, at(0.5)) + r.down("3", Pt(240f, 150f), at(0.55)) + r.up("3", at(0.65)) + r.up("2", at(0.68))
        val steersOn = r.move("1", Pt(190f, 120f), at(0.8))
        assertTrue("direct: Precision, two further fingers' tap is a right click at the pointer, the slide steers on",
            presses(acts) == listOf(Act.Click(right)) && steersOn == listOf(Act.Nudge(Pt(30f, 20f))))
        r = sliding()
        acts = r.down("2", b, at(0.5)) + r.up("2", at(0.6)) + r.down("3", b, at(1.0)) + r.holdDue(at(1.4)) + r.up("3", at(1.5))
        assertEquals("direct: Precision unchanged: the second finger's tap a left click, its hold a right click", listOf(Act.Click(left), Act.Click(right)), presses(acts))
    }

    // Where a tap lands (DirectPad.pixel): an iPhone's 320 x 200 picture, 2 points a pixel.
    private fun px(x: Float, y: Float) = DirectPad.pixel(Pt(x, y), 100f, 0f, 640f, 400f, 320f, 200f)
    private val edge = TouchFeel.EDGE

    @Test fun whereATapLands() {
        assertEquals("direct: a tap mid-picture is the pixel under it", Pt(160f, 101f), px(420f, 202f))
        assertTrue("direct: a tap near the bottom edge is on the last row (a room's south exit)",
            px(420f, 400 - edge + 1).y == 199f && px(420f, 399f).y == 199f)
        assertTrue("direct: a tap near the top or a side edge is on the outermost row or column",
            px(420f, edge - 1).y == 0f && px(100 + edge - 1, 200f).x == 0f && px(740 - edge + 1, 200f).x == 319f)
        assertEquals("direct: just inside the band's reach, a tap is still the pixel under it", (400 - edge - 2) / 2, px(420f, 400 - edge - 2).y)
        assertEquals("direct: a tap in the glow beside the picture is its edge", Pt(0f, 199f), px(50f, 500f))
    }

    @Test fun aCancelLetsAHeldButtonGo() {
        val r = r()
        r.down("1", a, at(0.0)); r.up("1", at(0.1)); r.down("2", a, at(0.2))
        assertEquals(listOf(Act.Release(left)), r.cancel())
        assertTrue(r.isIdle)
    }

    private fun sent(acts: List<Act>, look: DirectLook, talking: Boolean, coat: Boolean = false) = acts.mapNotNull {
        when {
            it == Act.Tap || it == Act.Click(left) -> look.left(DirectLook.Kind.Click, talking, coat)
            it == Act.Press(left) -> look.left(DirectLook.Kind.Press, talking, coat)
            it == Act.Release(left) -> look.left(DirectLook.Kind.Release, talking, coat)
            else -> null
        }
    }

    @Test fun midLineTapsSkipAndClickNothing() {
        val look = DirectLook()
        var r = r()
        var acts = r.down("1", a, at(0.0)) + r.up("1", at(0.1)) + r.down("2", a, at(0.2)) + r.up("2", at(0.25))
        assertEquals("mid-line, tap tap skips two lines", listOf(DirectLook.Send.SkipLine, DirectLook.Send.SkipLine, DirectLook.Send.Drop), sent(acts, look, talking = true))
        r = sliding()
        acts = r.down("2", b, at(0.5)) + r.up("2", at(0.6)) + r.down("3", b, at(0.7)) + r.up("3", at(0.75))
        assertEquals("the second finger's taps skip too", listOf(DirectLook.Send.SkipLine, DirectLook.Send.SkipLine, DirectLook.Send.Drop), sent(acts, look, talking = true))
        r = r()
        acts = r.down("1", a, at(0.0)) + r.up("1", at(0.1)) + r.down("2", a, at(0.2)) + r.up("2", at(0.25))
        assertEquals("not mid-line, the double-click", listOf(DirectLook.Send.Button, DirectLook.Send.Button, DirectLook.Send.Button), sent(acts, look, talking = false))
        r = r()
        r.down("1", a, at(0.0)); r.up("1", at(0.1))
        acts = r.down("2", a, at(0.2)) + r.cancel()
        assertEquals("a cancel after a pair's skip lets nothing go", listOf(DirectLook.Send.SkipLine, DirectLook.Send.Drop), sent(acts, look, talking = true))
    }

    @Test fun coatOpenTapTapIsTwoCoatTaps() {
        val look = DirectLook()
        val r = r(); r.pairs = false
        val acts = r.down("1", a, at(0.0)) + r.up("1", at(0.1)) + r.down("2", a, at(0.2)) + r.up("2", at(0.25))
        assertEquals(listOf(Act.Tap, Act.Tap), presses(acts))
        assertEquals(listOf(DirectLook.Send.Coat, DirectLook.Send.Coat), sent(acts, look, talking = false, coat = true))
    }

    @Test fun thePinchNeverTakesPrecision() {
        var r = sliding()
        r.down("2", b, at(0.5)); r.move("1", Pt(60f, 100f), at(0.6))
        assertFalse("no pinch while the second finger rests as the button", r.mayPinch)
        r.move("2", Pt(260f, 150f), at(0.7))
        assertFalse("no pinch after a slide, even when both move", r.mayPinch)
        r = r()
        r.down("1", a, at(0.0)); r.down("2", b, at(0.05)); r.move("1", Pt(60f, 100f), at(0.1))
        assertFalse("a resting second finger and one sliding is no pinch", r.mayPinch)
        r.move("2", Pt(240f, 160f), at(0.15))
        assertTrue("two fingers landing together and both moving may be a pinch", r.mayPinch)
        r = r()
        r.down("1", a, at(0.0)); r.down("2", b, at(0.05)); r.holdDue(at(0.5))
        r.move("1", Pt(60f, 100f), at(0.6)); r.move("2", Pt(240f, 160f), at(0.65))
        assertFalse("once the second finger has held (a right click), no pinch", r.mayPinch)
        // A real pinch out on a big screen (XB5732, 29 Dec 2026): the first finger is already spreading,
        // past a slop, before the second lands a frame or two later. Still a pinch; a slide then a finger is Precision.
        r = DirectTouch(1.7f)
        r.down("1", a, at(0.0)); r.move("1", Pt(96f, 100f), at(0.016))
        r.down("2", Pt(110f, 100f), at(0.04))
        r.move("1", Pt(70f, 100f), at(0.06)); r.move("2", Pt(150f, 100f), at(0.06))
        assertTrue("a pinch whose first finger spread before the second landed is a pinch", r.mayPinch)
        r = DirectTouch(1.7f)
        r.down("1", a, at(0.0)); r.move("1", far, at(0.1))
        r.down("2", b, at(0.1) + TouchFeel.TOGETHER_MS)
        r.move("1", Pt(60f, 100f), at(0.4)); r.move("2", Pt(260f, 150f), at(0.4))
        assertFalse("a slide, then a second finger later than together, is no pinch", r.mayPinch)
    }

    // Flipped (Hold action at Left hold): the first finger's hold and tap then hold swap; nothing else changes.

    private fun flip() = DirectTouch<String>(4f).apply { flipped = true }

    @Test fun flippedAHoldHoldsTheLeftButtonAtTheFinger() {
        val r = flip()
        r.down("1", a, at(0.0))
        val acts = r.holdDue(at(0.4))
        val drag = r.move("1", b, at(0.6)); val let1 = r.up("1", at(0.8))
        assertEquals("direct flipped: a hold holds the left button at the finger, a thunk", listOf(Act.Point(a), Act.Press(left), Act.Feel(TouchHaptic.Grab)), acts)
        assertTrue("direct flipped: slide on to drag, lift lets go with a tick",
            drag == listOf(Act.Point(b)) && presses(let1) == listOf(Act.Release(left)) && let1.contains(Act.Feel(TouchHaptic.LetGo)))
    }

    @Test fun flippedTapThenHoldRightClicksWhereTheTapWas() {
        val r = flip()
        r.down("1", a, at(0.0)); r.up("1", at(0.1))
        val acts = r.down("2", Pt(104f, 102f), at(0.2))
        val right = r.holdDue(at(0.6)); val after = r.move("2", b, at(0.7)) + r.up("2", at(0.8))
        assertTrue("direct flipped: tap then hold right-clicks where the tap was", presses(acts).isEmpty()
            && right == listOf(Act.Point(a), Act.Click(PointerButton.Right), Act.Feel(TouchHaptic.RightClick)) && presses(after).isEmpty())
    }

    @Test fun flippedTapAndTapTapUnchanged() {
        val r = flip()
        val acts = r.down("1", a, at(0.0)) + r.up("1", at(0.1))
        val second = r.down("2", Pt(104f, 102f), at(0.25)) + r.up("2", at(0.3))
        assertTrue("direct flipped: tap and tap tap unchanged", presses(acts) == listOf(Act.Tap) && acts.first() == Act.Point(a)
            && second.first() == Act.Point(a) && presses(second) == listOf(Act.Press(left), Act.Release(left)))
    }

    @Test fun flippedATapThenASlideOnlyPoints() {
        val r = flip()
        r.down("1", a, at(0.0)); r.up("1", at(0.1)); r.down("2", a, at(0.2))
        val acts = r.move("2", far, at(0.3)) + r.holdDue(at(0.7)) + r.up("2", at(0.8))
        assertTrue("direct flipped: a tap then a slide only points", presses(acts).isEmpty() && acts.any { it is Act.Nudge })
    }

    @Test fun flippedACancelLetsAHeldButtonGo() {
        val r = flip()
        r.down("1", a, at(0.0)); r.holdDue(at(0.4))
        assertTrue("direct flipped: a cancel lets a held button go", r.cancel() == listOf(Act.Release(left)) && r.isIdle)
    }

    @Test fun flippedTheSecondFingersHoldIsStillARightClick() {
        val r = flip()
        r.down("1", a, at(0.0)); r.move("1", far, at(0.1))
        val acts = r.down("2", b, at(0.5)) + r.holdDue(at(0.9)) + r.up("2", at(1.0))
        assertEquals("direct flipped: the second finger's hold is still a right click", listOf(Act.Click(PointerButton.Right)), presses(acts))
    }

    // The guide's one mapping (SaveSyncTest part 16's own cases) and the Controls pair.

    @Test fun theGuidesMappingSwapsTheIconAndTheMostParticularWords() {
        val words = ControlsGuide.DirectWords(icons = mapOf("g-two" to listOf("g-hold"), "g-hold" to listOf("g-tap", "g-hold")),
            words = listOf(listOf("Tap to act on what's under the pointer.", "Tap a thing to act on it."),
                listOf("Tap a thing with two fingers", "Hold a thing"), listOf("Tap with two fingers", "Touch and hold")),
            only = listOf("Tap to act on what's under the pointer."))
        val looked = words.row(ControlsGuide.Line(listOf("g-two"), action = "Look", detail = "Tap a thing with two fingers to look at it."), direct = true)
        val walked = words.row(ControlsGuide.Line(listOf("g-tap"), action = "Walk", detail = "Tap a place to walk there."), direct = true)
        assertEquals(listOf("g-hold"), looked.icons); assertEquals("Hold a thing to look at it.", looked.detail); assertEquals("Look", looked.action)
        assertEquals("a row true both ways is left as it is", listOf("g-tap"), walked.icons); assertEquals("Tap a place to walk there.", walked.detail)
        // The one grammar's swap reads on the trackpad too (hold to look); Direct Touch's own words stay Direct Touch's.
        val padLooked = words.row(ControlsGuide.Line(listOf("g-two"), action = "Look", detail = "Tap a thing with two fingers to look at it."), direct = false)
        assertEquals(listOf("g-hold"), padLooked.icons); assertEquals("Hold a thing to look at it.", padLooked.detail)
        val act = ControlsGuide.Line(listOf("g-tap"), action = "Act", detail = "Tap to act on what's under the pointer.")
        assertEquals(act.detail, words.row(act, direct = false).detail)
        assertEquals("Tap a thing to act on it.", words.row(act, direct = true).detail)
    }

    @Test fun theControlsPairDirectTouchFirstBothWays() {
        assertEquals(0, ControlsSetting.place(ControlsSetting.DIRECT))
        assertEquals(ControlsSetting.DIRECT, ControlsSetting.modeAt(0))
        assertEquals(ControlsSetting.TRACKPAD, ControlsSetting.modeAt(ControlsSetting.place(ControlsSetting.TRACKPAD)))
    }

    /** The checkout's own book (content/controls.json, what the feed carries): both ways every game's
     *  rows read through the one grammar's mapping (no two-finger icon left), Precision is Direct Touch's
     *  alone, under the first part's Advanced controls heading, and Tony reads its patched family
     *  (tony_verbs_stay_open.patch). */
    @Test fun theBookReadsForDirectTouch() {
        val book = JSONObject(File("../../content/controls.json").readText())
        val game = Game(id = "monkey", title = "Monkey Island")
        val pad = ControlsGuide.groups(game, book, direct = false)
        val touch = ControlsGuide.groups(game, book, direct = true)
        assertEquals(pad.size, touch.size)
        assertTrue("Precision under the first part's Advanced controls", touch[0].advanced.orEmpty().any { it.action == "Precision" }
            && touch[0].rows.none { it.action == "Precision" } && pad.all { it.advanced == null })
        assertTrue("no two-finger icon left, either way", (touch + pad).flatMap { it.rows }.none { "g-two" in it.icons })
        assertTrue("the trackpad reads the hold too", pad.flatMap { it.rows }.any { it.detail.startsWith("Hold a thing") })
        val tony = Game(id = "tony", title = "Tony Tough")
        val family = book.getJSONObject("patched").getString("tony")
        assertEquals(book.getJSONObject("families").getJSONArray(family).getJSONObject(0).getString("title"),
            ControlsGuide.groups(tony, book, direct = false)[0].title)
    }

    /** The checkout's book at Left hold (HoldAction): the coin's games and Myst start flipped (`flipped`,
     *  by family), and a flipped guide reads the feed's hold again for the coin, both ways to play. */
    @Test fun theBookReadsFlipped() {
        val book = JSONObject(File("../../content/controls.json").readText())
        assertEquals(true, ControlsGuide.flippedByDefaultKnown("comi", book))
        assertEquals(true, ControlsGuide.flippedByDefaultKnown("ft", book))
        assertEquals(false, ControlsGuide.flippedByDefaultKnown("monkey", book))
        assertEquals("a book from before `flipped` says nothing", null, ControlsGuide.flippedByDefaultKnown("comi", JSONObject("{\"families\":{}}")))
        val comi = Game(id = "comi", title = "The Curse of Monkey Island")
        for (direct in listOf(false, true)) {
            val rows = ControlsGuide.groups(comi, book, direct, flipped = true).flatMap { it.rows }
            val plain = ControlsGuide.groups(comi, book, direct, flipped = false).flatMap { it.rows }
            assertTrue("no two-finger icon left, flipped either way", rows.none { "g-two" in it.icons })
            assertTrue("flipped reads differently from Right-click (direct=$direct)", rows.map { it.icons to it.detail } != plain.map { it.icons to it.detail })
        }
    }
}
