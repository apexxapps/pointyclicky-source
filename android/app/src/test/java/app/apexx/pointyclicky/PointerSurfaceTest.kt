// Twin: PointerSurface.swift's rules (a mouse of the player's own over the picture), case by case
package app.apexx.pointyclicky

import app.apexx.pointyclicky.play.MouseRules
import app.apexx.pointyclicky.play.MouseRules.Act
import app.apexx.pointyclicky.play.PointerButton.Left
import app.apexx.pointyclicky.play.PointerButton.Right
import app.apexx.pointyclicky.play.Trackpad.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PointerSurfaceTest {
    private fun rules(hold: Long = 60) = MouseRules(320, 200, hold)
    private val a = Pt(10f, 20f)
    private val b = Pt(30f, 40f)

    private fun MouseRules.hover(p: Pt, now: Long = 0) = event(p, inside = true, left = false, right = false, fresh = false, now = now)
    private fun MouseRules.out(p: Pt, now: Long = 0) = event(p, inside = false, left = false, right = false, fresh = false, now = now)
    private fun MouseRules.down(p: Pt, left: Boolean = true, right: Boolean = false, now: Long = 0) = event(p, true, left, right, fresh = true, now = now)
    private fun MouseRules.drag(p: Pt, inside: Boolean = true, left: Boolean = true, right: Boolean = false, now: Long = 0) = event(p, inside, left, right, fresh = false, now = now)

    /** The Pixel 10a's picture, 1728 × 1080: a VGA game's and an SVGA game's own pixels, corners and all. */
    @Test fun theCursorIsExactlyAtThePointer() {
        val r = rules()
        assertEquals(Pt(160f, 100f), r.game(Pt(864f, 540f), 1728f, 1080f))
        assertEquals(Pt(0f, 0f), r.game(Pt(0f, 0f), 1728f, 1080f))
        assertEquals(Pt(319f, 199f), r.game(Pt(1728f, 1080f), 1728f, 1080f))
        assertEquals(Pt(320f, 240f), MouseRules(640, 480, 60).game(Pt(720f, 540f), 1440f, 1080f))
    }
    @Test fun offThePictureItStaysOnItsEdge() {
        assertEquals(Pt(0f, 199f), rules().game(Pt(-400f, 5000f), 1728f, 1080f))
        assertEquals(Pt(160f, 100f), rules().game(Pt(5f, 5f), 0f, 0f))        // not laid out yet: where it was
    }

    @Test fun movingWithNoButtonHovers() {
        val r = rules()
        assertEquals(listOf(Act.Hover(a)), r.hover(a))
        assertEquals(listOf(Act.Hover(b)), r.hover(b))
    }

    @Test fun offThePictureTheGamesCursorGoesAndComesBack() {
        val r = rules(); r.hover(a)
        assertEquals(listOf(Act.Away(true)), r.out(b))
        assertEquals(emptyList<Act>(), r.out(a))
        assertEquals(listOf(Act.Hover(b), Act.Away(false)), r.hover(b))
    }
    /** A mouse never over the picture hides nothing: the cursor is still the finger's. */
    @Test fun aMouseThatNeverCameInHidesNothing() {
        val r = rules()
        assertEquals(emptyList<Act>(), r.out(a))
        assertEquals(emptyList<Act>(), r.leave(0))
    }

    @Test fun eachButtonGoesDownAndUpOnItsOwn() {
        for ((left, button) in listOf(true to Left, false to Right)) {
            val r = rules(); r.hover(a)
            assertEquals(listOf(Act.Hover(a), Act.Press(button, a)), r.down(a, left = left, right = !left, now = 100))
            assertEquals(listOf(Act.Hover(b)), r.drag(b, left = left, right = !left, now = 150))
            assertEquals(listOf(Act.Hover(b), Act.Release(button, b, 0)), r.hover(b, now = 400))
        }
    }
    /** A click shorter than a game polls is held on to `minHold`. */
    @Test fun aQuickClickIsHeldLongEnough() {
        val r = rules(100); r.down(a, now = 0)
        assertEquals(Act.Release(Left, a, 70), r.hover(a, now = 30).last())
    }

    @Test fun aDragOutOfThePictureKeepsTheButtonThenHidesTheCursor() {
        val r = rules(); r.down(a)
        assertEquals(listOf(Act.Hover(Pt(0f, 20f))), r.drag(Pt(0f, 20f), inside = false, now = 80))
        assertEquals(listOf(Act.Hover(Pt(0f, 20f)), Act.Release(Left, Pt(0f, 20f), 0), Act.Away(true)), r.out(Pt(0f, 20f), now = 90))
    }

    /** One button at a time (iOS's): a second is never pressed, not even as the first lets go. */
    @Test fun aSecondButtonWaitsForAllToBeUp() {
        val r = rules(); r.down(a)
        assertEquals(listOf(Act.Hover(a)), r.drag(a, right = true, now = 100))
        assertEquals(listOf(Act.Hover(a), Act.Release(Left, a, 0)), r.drag(a, left = false, right = true, now = 200))
        assertEquals(listOf(Act.Hover(b)), r.drag(b, left = false, right = true, now = 300))
        r.hover(b, 400)
        assertEquals(Act.Press(Right, b), r.down(b, left = false, right = true, now = 500).last())
    }

    /** A menu opens, or the app leaves the front, mid-press: let go once, and the button still down
     *  on the mouse presses nothing when play comes back under it. */
    @Test fun leavingLetsGoAndNothingSticks() {
        val r = rules(); r.down(a, now = 0)
        assertEquals(listOf(Act.Release(Left, a, 0), Act.Away(true)), r.leave(100))
        assertEquals(emptyList<Act>(), r.leave(110))
        assertEquals(listOf(Act.Hover(b), Act.Away(false)), r.drag(b, now = 200))
        assertEquals(listOf(Act.Hover(b)), r.hover(b, 300))
        assertEquals(Act.Press(Left, b), r.down(b, now = 400).last())
    }

    @Test fun aFingerTakesOverWithTheCursorBack() {
        val r = rules(); r.hover(a); r.out(a)
        assertEquals(listOf(Act.Away(false)), r.finger(0))
        val held = rules(); held.down(a, now = 0)
        assertEquals(listOf(Act.Release(Left, a, 0)), held.finger(100))
        assertEquals(emptyList<Act>(), held.finger(110))
    }

    /** Some phones say a mouse's right button as Back, with or without the button itself. */
    @Test fun backFromAMouseOverThePictureIsTheRightButton() {
        val r = rules(); r.hover(a)
        assertEquals(listOf(Act.Press(Right, a)), r.back(true, 0))
        assertEquals(listOf(Act.Hover(b)), r.hover(b, 50))                      // moving doesn't let go of it
        assertEquals(listOf(Act.Release(Right, b, 0)), r.back(false, 90))
    }
    @Test fun aRightClickHeardTwiceIsOneClick() {
        val key = rules(); key.hover(a); key.back(true, 0)
        assertEquals(listOf(Act.Hover(a)), key.down(a, left = false, right = true, now = 5))
        assertEquals(listOf(Act.Release(Right, a, 0)), key.back(false, 100))
        assertEquals(listOf(Act.Hover(a)), key.drag(a, left = false, right = true, now = 101))
        val button = rules(); button.hover(a); button.down(a, left = false, right = true, now = 0)
        assertEquals(emptyList<Act>(), button.back(true, 5))
        assertEquals(Act.Release(Right, a, 0), button.hover(a, 100).last())
        assertEquals(emptyList<Act>(), button.back(false, 101))
    }
    /** Not over the picture it stays Android's Back (PlayView's: a menu, never out of the game). */
    @Test fun backFromAMouseElsewhereIsAndroids() {
        val r = rules(); assertNull(r.back(true, 0))
        r.hover(a); r.out(a); assertNull(r.back(true, 0)); assertNull(r.back(false, 10))
    }
}
