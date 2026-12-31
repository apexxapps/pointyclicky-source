// Twin: TouchLayer.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.app.AppWork
import android.graphics.PointF
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import android.graphics.RectF
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.apexx.pointyclicky.design.appToDevice
import app.apexx.pointyclicky.design.pointsToDevice
import app.apexx.pointyclicky.models.ControlsSetting
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.engine.TouchState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/** The screen is a trackpad and the game's own cursor is the pointer: a two-button mouse, the way
 *  these games were made to be played (decided 4 Nov 2026). Its buttons are the one grammar both ways
 *  to play share (TrackpadTouch; 25 Dec 2026, 1.9.1; two fingers the right button again from 1.10.0, TwoTap):
 *
 *    slide                     move the cursor
 *    tap / tap tap             left click / double-click, at the cursor
 *    hold (still, 0.4 s)       right click, at the cursor
 *    tap, then touch and hold  left button held; slide on to drag, lift to let go
 *    two fingers together      the right button: tap, double tap, hold (TwoTap, never flipped)
 *
 *  One choice per game, the Hold action (HoldAction): at Left hold the hold and the tap then hold
 *  swap; the feed's default where the held button is the game's main verb (the coin, a lever).
 *
 *  Nothing else. Two exceptions: Grim's coat, while open, goes by where the finger lands, not
 *  where the pointer is; and while a line is being said and the player can't act, a one-finger tap
 *  skips the line, with the game's own skip-line input (GameEngine.touchState, docs/SKIPLINE.md).
 *  The rules are the pure `Trackpad` below and its buttons, `TrackpadTouch` (Twin's mapping R15, with
 *  their JUnit cases); this view only feeds them the fingers and does what they say. */
class Trackpad(val width: Int, val height: Int) {
    /** A point (game or device pixels): plain, so the rules run on the JVM's own (JUnit). */
    data class Pt(val x: Float, val y: Float)

    /** Device pixels per game pixel (PlayView's fill). */
    var scale = 1f
    /** How far a finger may wander and still be a tap, device pixels: TouchFeel.SLOP points (TouchLayer
     *  sets it from the screen's density; the rules' own cases keep the points). */
    var slop = TouchFeel.SLOP
    var cursor = Pt(width / 2f, height / 2f); private set

    var tracking = false; private set
    var fingers = 0; private set
    private var travelled = 0f
    /** Past the tap threshold: this touch is pointing. */
    var moved = false; private set
    /** The buttons: what a tap, a hold and a tap then hold do (the one grammar's rules). */
    val buttons = TrackpadTouch()
    /** This touch is the trackpad's (not Direct Touch's): its buttons hear it. */
    private var buttonsOn = false
    /** Grim's coat is open: the pointer stays still (a tap goes by where it lands). */
    var coatOpen = false
    private var start: Pt? = null
    private var last: Pt? = null
    private var startedAt = 0L
    private var cursorAtStart = Pt(0f, 0f)
    /** The travel inside the slop, kept so the pointer catches up past it (nothing inside the slop is lost). */
    private var heldX = 0f
    private var heldY = 0f

    /** The first finger lands (millis, any clock); `trackpad`: the buttons hear this touch (false:
     *  it's Direct Touch's, which has its own); `flipped`: the game's Hold action is Left hold (HoldAction). */
    fun begin(at: Pt, now: Long, trackpad: Boolean = true, flipped: Boolean = false): List<TrackpadTouch.Act> {
        // No touch is the second of a pair while Grim's coat is open: each tap there is a coat tap
        // (as the last touch found it: this one's look comes after it lands).
        buttons.pairs = !coatOpen
        buttons.flipped = flipped && !coatOpen   // the coat's hold always looks
        tracking = true
        start = Pt(at.x, at.y); last = Pt(at.x, at.y)
        startedAt = now; cursorAtStart = Pt(cursor.x, cursor.y)
        fingers = 1; travelled = 0f; moved = false; coatOpen = false; heldX = 0f; heldY = 0f
        buttonsOn = trackpad
        return if (trackpad) buttons.down(at, now) else emptyList()
    }

    /** How many fingers are down now: the most at once in this touch counts. A second finger makes
     *  this touch no one-finger button (a held one stays held; two together are TwoTap's). */
    fun count(n: Int): List<TrackpadTouch.Act> {
        val acts = if (buttonsOn && n >= 2 && fingers < 2) buttons.second() else emptyList()
        fingers = maxOf(fingers, n)
        return acts
    }

    /** The steering finger changed (the first lifted): carry on from where this one is. */
    fun handOver(at: Pt) { last = Pt(at.x, at.y) }

    enum class Moved { No, StartedPointing, Pointer }
    /** A move's answer: whether the pointer moved, and what the buttons said as pointing began. */
    data class Step(val moved: Moved, val acts: List<TrackpadTouch.Act> = emptyList())

    /** The steering finger is at `p` (device pixels). Says whether the pointer moved (and so
     *  the engine must hear `cursor`) and whether pointing just began; as it begins, a tap then a
     *  slide is a drag from where the pointer is (the buttons' `slid`), and the pointer catches up
     *  the whole way from the landing (the travel inside the slop is kept, never lost). */
    fun move(p: Pt): Step {
        val l = last ?: run { last = Pt(p.x, p.y); return Step(Moved.No) }
        val dx = p.x - l.x; val dy = p.y - l.y
        last = Pt(p.x, p.y)
        travelled += hypot(dx, dy)
        var acts = emptyList<TrackpadTouch.Act>()
        var began = false
        if (!moved) { heldX += dx; heldY += dy }        // inside the slop: kept, so the pointer catches up past it
        if (!moved && travelled > slop) {               // pointing, not a tap
            moved = true; began = true
            heldX -= dx; heldY -= dy                    // this step is added below
            if (buttonsOn) acts = buttons.slid()
        }
        if (moved && !coatOpen) {
            cursor = clamp(Pt(cursor.x + (dx + heldX) / scale, cursor.y + (dy + heldY) / scale))
            heldX = 0f; heldY = 0f
            return Step(if (began) Moved.StartedPointing else Moved.Pointer, acts)
        }
        return Step(if (began) Moved.StartedPointing else Moved.No, acts)
    }

    /** TouchFeel.HOLD_MS after the touch began: the buttons' hold (a right click, or after a tap the left held). */
    fun holdDue(now: Long): List<TrackpadTouch.Act> = if (tracking && buttonsOn) buttons.holdDue(now) else emptyList()

    /** A finger's touch as it lifts: did it move, with how many fingers, from where to where, and
     *  what its buttons answered (`acts`: sent at once; a tap waits for the lift's look: `decide`). */
    data class Lift(val moved: Boolean, val fingers: Int, val start: Pt?, val end: Pt?, val quick: Boolean,
                    val cursor: Pt, val cursorAtStart: Pt, val acts: List<TrackpadTouch.Act>) {
        val tapped: Boolean get() = TrackpadTouch.Act.Tap in acts
        /** A hold's right click, a drag let go, two fingers' tap: nothing more. A tap, or a slide
         *  (the coat's swipe, Grim's flick), goes on to the game's look. */
        val goesOn: Boolean get() = TrackpadTouch.Act.Release !in acts && (tapped || moved)
    }

    /** The last finger lifts (`cancelled`: the system took the touch: nothing is clicked, a held button is let go). */
    fun end(now: Long, cancelled: Boolean = false): Lift {
        val acts = if (!buttonsOn) emptyList() else if (cancelled) buttons.cancel() else buttons.up(now)
        val lift = Lift(moved, fingers, start, last, now - startedAt < TouchFeel.FLICK_MS, Pt(cursor.x, cursor.y), cursorAtStart, acts)
        tracking = false; last = null; moved = false; fingers = 0; start = null; buttonsOn = false
        return lift
    }

    /** The pointer goes back where it was (a flick wasn't pointing). */
    fun restore(p: Pt) { cursor = Pt(p.x, p.y) }

    fun clamp(p: Pt) = Pt(p.x.coerceIn(0f, width - 1f), p.y.coerceIn(0f, height - 1f))

    /** What a lift does, asked with the game's one look as the finger lifts (`look`: TouchState's
     *  bits). `viewWidth`: the trackpad's width in device pixels. */
    sealed class Action {
        data object Nothing : Action()
        /** Grim's coat: a tap's third of the screen. */
        data class Click(val button: PointerButton, val at: Pt) : Action()
        /** A one-finger tap: GameEngine.tap with the look (a line being said is skipped, else the left button). */
        data class Tap(val at: Pt) : Action()
        /** Grim: a quick flick up while Manny holds something puts it away; the pointer goes back. */
        data class PutAway(val back: Pt) : Action()
        /** Grim's coat: a swipe up puts it back (the original's Esc). */
        data object CloseCoat : Action()
    }

    fun decide(g: Lift, look: Int, viewWidth: Float): Action {
        if (!g.goesOn) return Action.Nothing
        if (look and TouchState.COAT != 0) return coatTap(g, viewWidth)
        if (g.moved && g.quick && g.fingers == 1 && isFlickUp(g) && look and TouchState.HOLDING != 0) return Action.PutAway(g.cursorAtStart)
        if (!g.tapped) return Action.Nothing                                 // just pointing
        return Action.Tap(g.cursor)
    }

    /** Mostly upward, and far enough to be meant (the coat's swipe uses the same test). */
    fun isFlickUp(g: Lift): Boolean {
        val s = g.start ?: return false; val l = g.end ?: return false
        return s.y - l.y > 20 * scale && abs(l.x - s.x) < s.y - l.y
    }

    /** Grim's coat: a swipe up puts the thing back; a tap is the left, middle or right of the
     *  screen, sent to the matching third of the picture. A hold looks (E, any place), as a right
     *  click does everywhere (the buttons' own). */
    private fun coatTap(g: Lift, viewWidth: Float): Action {
        if (g.moved) return if (isFlickUp(g)) Action.CloseCoat else Action.Nothing
        val w = width.toFloat(); val mid = height / 2f
        val x = (g.start?.x ?: (viewWidth / 2)) / maxOf(viewWidth, 1f)
        val third = if (x < 1f / 3) w / 6 else if (x < 2f / 3) w / 2 else 5 * w / 6
        return Action.Click(PointerButton.Left, Pt(third, mid))
    }
}

/** The trackpad's buttons (TouchLayer), at the pointer wherever the finger is: the one grammar both
 *  ways to play share (25 Dec 2026, 1.9.1; Direct Touch's the same at the finger: DirectTouch).
 *
 *    tap                       a left click (sent by the game's look as it lifts: mid-line a skip)
 *    tap tap                   a double-click (the game's own, from two clicks close together)
 *    hold (still)              a right click, felt; the rest of the touch only points
 *    tap, then touch and hold  the left button held (held still, or sliding at once: a drag), let go on the lift
 *
 *  Flipped (the game's Hold action at Left hold: the feed's default where the held button is the game's
 *  main verb, the coin's games and Myst's levers, or the player's choice), the hold and the tap then hold swap: a hold is the
 *  left button held (slide on to drag, lift to let go), a tap then hold the right click, and a tap
 *  then a slide only points. The rest is the same, and Grim's coat, while open, is never flipped (its hold looks).
 *
 *  Two fingers tapping together are the right click at the pointer, at either Hold action (TwoTap; to
 *  1.9.0 and again from 1.10.0); otherwise a second finger is no button. The slide is TouchLayer's own.
 *  Pure, in the touch's own units (device pixels; millis): JUnit TrackpadTest runs iOS's
 *  TrackpadTouchTest case for case. */
class TrackpadTouch(
    /** How near a second touch must land to a tap to be its pair (TouchFeel.AGAIN_REACH); set between touches. */
    var reach: Float = TouchFeel.AGAIN_REACH_POINTS,
) {
    sealed class Act {
        data object Tap : Act()
        data object RightClick : Act()
        data object Press : Act()
        data object Release : Act()
        data object RightPress : Act()
        data object RightRelease : Act()
        data class Feel(val haptic: TouchHaptic) : Act()
    }

    /** A touch soon after a tap may be the second of a pair (off while Grim's coat is open: each tap
     *  there is a coat tap of its own); set between touches. */
    var pairs = true
    /** The game's Hold action is Left hold (HoldAction): a hold is the left button held, a tap then hold the
     *  right click; set between touches. */
    var flipped = false
    /** When the hold falls due (null: none can now): TouchLayer calls `holdDue` then. */
    var holdAt: Long? = null; private set
    private var lastTap: Pair<Trackpad.Pt, Long>? = null
    private var start = Trackpad.Pt(0f, 0f)
    /** This touch landed soon after a tap and near it: a tap then hold, or the double-click's second tap. */
    private var pair = false
    private var moved = false
    private var two = false
    private var holding = false
    private var spent = false
    /** Two fingers held (TwoTap): the right button is down. */
    private var rightHolding = false

    fun down(at: Trackpad.Pt, now: Long): List<Act> {
        start = at; moved = false; two = false; holding = false; spent = false
        val t = lastTap
        pair = pairs && t != null && now - t.second < TouchFeel.AGAIN_MS && hypot(at.x - t.first.x, at.y - t.first.y) < reach
        lastTap = null
        holdAt = now + TouchFeel.HOLD_MS
        return emptyList()
    }

    /** A second finger is down: this touch is no button (a held one stays held). */
    fun second(): List<Act> {
        two = true
        if (!holding) holdAt = null
        return emptyList()
    }

    /** The steering finger has moved past the slop: pointing, or after a tap the drag's start. */
    fun slid(): List<Act> {
        if (moved) return emptyList()
        moved = true
        if (!holding) holdAt = null
        if (!pair || flipped || two || holding || spent) return emptyList()   // flipped, a tap then a slide only points
        return grab()
    }

    /** The hold's moment (`holdAt`): a still finger right-clicks, or after a tap takes the left button
     *  (flipped, the other way round). */
    fun holdDue(now: Long): List<Act> {
        val due = holdAt ?: return emptyList()
        if (now < due - 10) return emptyList()
        holdAt = null
        if (moved || two || holding || spent) return emptyList()
        if (pair != flipped) return grab()
        spent = true
        return listOf(Act.RightClick, Act.Feel(TouchHaptic.RightClick))
    }

    /** Every finger is up. */
    fun up(now: Long): List<Act> {
        holdAt = null
        if (holding) { holding = false; return listOf(Act.Release, Act.Feel(TouchHaptic.LetGo)) }
        if (rightHolding) return twoLetGo()
        if (moved || two || spent) return emptyList()
        if (!pair) lastTap = start to now            // a double-click's second tap starts no pair of its own
        return listOf(Act.Tap, Act.Feel(TouchHaptic.Click))
    }

    /** Two fingers tapped together (TwoTap): a right click at the pointer, felt as a hold's is, and
     *  nothing more from this touch; none while a button is held or the touch has done its thing. */
    fun twoTap(): List<Act> {
        holdAt = null
        if (holding || spent) return emptyList()
        spent = true
        return listOf(Act.RightClick, Act.Feel(TouchHaptic.RightClick))
    }

    /** Two fingers held still (TwoTap): the right button held, a thunk as it grabs, till they lift. */
    fun twoHold(): List<Act> {
        holdAt = null
        if (holding || spent) return emptyList()
        spent = true; rightHolding = true
        return listOf(Act.RightPress, Act.Feel(TouchHaptic.Grab))
    }

    /** The held pair has lifted: the right button let go, with a tick. */
    fun twoLetGo(): List<Act> {
        if (!rightHolding) return emptyList()
        rightHolding = false
        return listOf(Act.RightRelease, Act.Feel(TouchHaptic.LetGo))
    }

    /** The system took the touch, or a pinch did: nothing is clicked, a held button is let go. */
    fun cancel(): List<Act> {
        val acts = (if (holding) listOf(Act.Release) else emptyList()) + (if (rightHolding) listOf(Act.RightRelease) else emptyList())
        holding = false; rightHolding = false; holdAt = null; lastTap = null; pair = false; spent = true
        return acts
    }

    private fun grab(): List<Act> {
        holding = true; holdAt = null
        return listOf(Act.Press, Act.Feel(TouchHaptic.Grab))
    }
}

/** Two fingers, the right button (29 Dec 2026, 1.10.0: back, and whole, mirroring one finger, in
 *  both ways to play and at both Hold actions, never flipped): two fingers landing together
 *  (`TouchFeel.TOGETHER_MS`), neither wandering, nor their span spreading or closing, past `spread`
 *  (iOS's Wide.pinchThreshold, TouchFeel.SPREAD points: a spread is the pinch's, where there is one), are
 *
 *    a tap          lifted within `TouchFeel.HOLD_MS` of the second landing: a right click at the pointer,
 *                   said as the first of them lifts, so no one finger's tap ever waits for it
 *    a double tap   two such taps: two right clicks, the game's double-click
 *    a hold         still at `TouchFeel.HOLD_MS`: the right button held at the pointer, let go as the last
 *                   of the two lifts (sliding on drags with it, the pointer moving as it does for a slide)
 *
 *  A third finger before the hold, a wander or a spread and it's none. Pure, in the touch's own units
 *  (device pixels; millis): TouchLayer feeds it the trackpad's fingers, DirectTouch its own (all but
 *  Precision's sliding finger, which is never one of them). JUnit: TrackpadTest, iOS's cases. */
class TwoTap<ID>(private val spread: Float = TouchFeel.SPREAD) {
    enum class Said { None, Tap, LetGo }
    private val starts = LinkedHashMap<ID, Trackpad.Pt>()
    private val lasts = LinkedHashMap<ID, Trackpad.Pt>()
    private var firstAt = 0L
    private var secondAt = 0L
    private var span0 = 0f
    /** Two fingers landed together and nothing has spoilt it yet: a tap or a hold to come. */
    var live = false; private set
    /** The hold came: the right button is held. */
    var held = false; private set
    /** The fingers it has seen land and not yet lift. */
    val down: Set<ID> get() = lasts.keys.toSet()
    /** Where its two fingers landed. */
    val places: List<Trackpad.Pt> get() = starts.values.toList()
    /** This finger is one it watches (Precision's sliding finger isn't). */
    fun has(id: ID): Boolean = id in starts
    /** When the hold falls due (null: none can now): the caller calls `holdDue` then. */
    val holdAt: Long? get() = if (live && starts.size == 2) secondAt + TouchFeel.HOLD_MS else null

    fun land(id: ID, at: Trackpad.Pt, now: Long) {
        when (starts.size) {
            0 -> firstAt = now
            1 -> {
                secondAt = now
                live = lasts.size == 1 && now - firstAt < TouchFeel.TOGETHER_MS
                starts.values.first().let { a -> span0 = hypot(a.x - at.x, a.y - at.y) }
            }
            else -> live = false      // a third finger
        }
        starts[id] = at; lasts[id] = at
    }

    fun move(id: ID, to: Trackpad.Pt) {
        val s = starts[id] ?: return
        if (id !in lasts) return
        lasts[id] = to
        if (!live) return
        val ps = lasts.values.toList()
        val span = if (ps.size == 2) hypot(ps[0].x - ps[1].x, ps[0].y - ps[1].y) else span0
        if (hypot(to.x - s.x, to.y - s.y) > spread || abs(span - span0) > spread) live = false
    }

    /** The hold's moment (`holdAt`): true if the two are now the right button held. */
    fun holdDue(now: Long): Boolean {
        val due = holdAt ?: return false
        if (now < due - 10) return false
        live = false; held = true
        return true
    }

    /** A finger has lifted: `Tap` the first lift of a two-finger tap, `LetGo` the last of a held pair. */
    fun lift(id: ID, now: Long): Said {
        if (lasts.remove(id) == null) return Said.None
        if (held) { if (lasts.isNotEmpty()) return Said.None; held = false; return Said.LetGo }
        val said = if (live && now - secondAt < TouchFeel.HOLD_MS) Said.Tap else Said.None
        live = false
        return said
    }

    /** The touch is something else now (a hold's right click): no two-finger tap or hold. A right
     *  button already held stays held (its let go is the lift's, or the cancel's). */
    fun spoil() { live = false }
}

/** What a finger feels for each button: one mapping, the trackpad's and Direct Touch's (25 Dec *  2026): a click a light tap (a double-click is two), a right click firmer, a held button a thunk as
 *  it grabs and a faint tick as it lets go. Android's own: View.performHapticFeedback with the
 *  platform's constants, never raw vibration, so the phone's touch-feedback setting holds (Twin's
 *  mapping; android/DECISIONS.md, "The one grammar's feels"). */
enum class TouchHaptic(val constant: Int) {
    Click(HapticFeedbackConstants.KEYBOARD_TAP),
    RightClick(HapticFeedbackConstants.LONG_PRESS),
    Grab(HapticFeedbackConstants.GESTURE_START),
    LetGo(HapticFeedbackConstants.GESTURE_END),
}

/** How a touch is read, the trackpad's and Direct Touch's alike (TouchLayer, DirectTouch): the one
 *  home of their timings and distances. */
object TouchFeel {
    /** A still finger becomes a hold after this long, ms. */
    const val HOLD_MS = 400L
    /** How far a finger may wander and still be a tap, in iOS's points (a dp each on Android:
     *  TouchLayer turns it into device pixels), the same in every game and on every device (30 Dec
     *  2026: it was two game pixels' travel, under 2 points in a 640 x 480 game, so a finger's wobble
     *  could turn a tap into a slide). Past it the pointer catches up the whole way. */
    const val SLOP = 10f
    /** A touch this quick, ms, can be a flick (Grim's put away). */
    const val FLICK_MS = 300L
    /** A touch landing this soon after a tap, ms, and this near it, is the second of a pair (a
     *  double-click, or a tap then hold: Direct Touch's and, from 1.9.1, the trackpad's). The reach is iOS's 30 points: 15 app pixels
     *  (`AGAIN_REACH`, times the device pixels in one), `AGAIN_REACH_POINTS` in the rules' own cases. */
    const val AGAIN_MS = 300L
    const val AGAIN_REACH = 15f
    const val AGAIN_REACH_POINTS = 30f
    /** A second finger landing this soon after the first, ms, landed with it (two fingers put down at
     *  once: the right button, TwoTap, both ways; in Direct Touch a pinch may follow, DirectTouch.mayPinch);
     *  later, after a slide, it's Precision's. */
    const val TOGETHER_MS = 150L
    /** Two fingers wandering or spreading past this, points (iOS's Wide.pinchThreshold, a dp each here),
     *  are no two-finger tap (TwoTap). */
    const val SPREAD = 36f
    /** Direct Touch: a tap this near the picture's edge, points (a dp each here), is on its outermost
     *  pixel (DirectPad.pixel). */
    const val EDGE = 10f
}

/** The trackpad over the whole play screen, glow and all (14 Nov 2026): it moves the
 *  pointer by how far a finger slides, never by where it lands. `scale`: device pixels per game
 *  pixel. `onTouch`: first contact (the HUD folds its tray away). `mouse`: a player's own mouse or
 *  trackpad, which plays over the picture alone (`surface`: PointerSurface) and does nothing beside it.
 *  `playing`: a finger is playing here, from its landing to the last lift (the HUD's keys take no other
 *  finger meanwhile, so a second finger is the game's, never a key's: 25 Dec 2026).
 *
 *  That is the trackpad. With Controls at Direct Touch (ControlsSetting; 25 Dec *  2026) and the `direct` hands with the `picture` (device pixels, in this layer's space), the fingers
 *  go to DirectTouch instead: a tap clicks where it lands, a slide moves the pointer as the slide here
 *  does. Grim's coat and its flick are the same in both. The choice is made as a touch lands: a change
 *  mid-touch waits for the next.
 *
 *  A touch the system takes without an end (a swipe the system takes, a call, the shade) ends here
 *  anyway, clicking nothing and letting go of anything held: Compose's cancel (a release with no
 *  MotionEvent of its own, or ACTION_CANCEL), a change whose fingers are all new, or the screen pausing. */
@Composable
fun TouchLayer(engine: GameEngine, scale: Float, mouse: PlayMouse, modifier: Modifier = Modifier, onTouch: () -> Unit = {},
               playing: (Boolean) -> Unit = {}, direct: DirectPad? = null, picture: RectF? = null,
               /** The game's Hold action is Left hold (HoldAction), read as each touch lands: a change waits for the next. */
               flipped: () -> Boolean = { false },
               /** What the fingers did, told to a surface that draws them (the casting deck's DeckSurface). */
               contact: (TouchContact) -> Unit = {},
               surface: @Composable BoxScope.() -> Unit) {
    val pad = remember(engine) { Trackpad(engine.nativeWidth, engine.nativeHeight).also { mouse.pad = it } }
    pad.scale = scale
    val reach = appToDevice(TouchFeel.AGAIN_REACH)
    pad.buttons.reach = reach
    // iOS's points as device pixels (a dp each): the tap's slop, the two-finger spread, the edge band.
    val slop = pointsToDevice(TouchFeel.SLOP)
    val spread = pointsToDevice(TouchFeel.SPREAD)
    val edge = pointsToDevice(TouchFeel.EDGE)
    val beside = pointsToDevice(STEP_BESIDE)
    pad.slop = slop
    // Direct Touch's hands know the picture and the speed before any finger (`-steps-live`'s touch: lines too).
    SideEffect {
        if (direct != null && picture != null) {
            direct.picture = picture; direct.scale = scale; direct.reach = reach
            direct.slop = slop; direct.spread = spread; direct.edge = edge
        }
    }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    // Haptics (Twin's mapping R12): each button its own feel (TouchHaptic), and nothing while the
    // pointer only moves (30 Dec 2026: no hover tick; a drag is felt as it grabs and lets go).
    fun felt(h: TouchHaptic) { view.performHapticFeedback(h.constant) }
    LaunchedEffect(engine) { engine.hover(pad.cursor.f) }      // mid-picture: sent before the engine runs, so dropped, as on iOS (held: docs/revamp/held.md)
    val hands = remember(engine) { Hands() }
    hands.playing = playing

    /** What the buttons answered, sent to the game at the pointer (a tap waits for the lift's look: `finish`). */
    fun apply(acts: List<TrackpadTouch.Act>) {
        for (a in acts) when (a) {
            TrackpadTouch.Act.Press -> { engine.press(PointerButton.Left, true, pad.cursor.f); contact(TouchContact.Down) }
            TrackpadTouch.Act.Release -> { engine.press(PointerButton.Left, false, pad.cursor.f); contact(TouchContact.Up) }
            TrackpadTouch.Act.RightPress -> { engine.press(PointerButton.Right, true, pad.cursor.f); contact(TouchContact.Down) }
            TrackpadTouch.Act.RightRelease -> { engine.press(PointerButton.Right, false, pad.cursor.f); contact(TouchContact.Up) }
            TrackpadTouch.Act.RightClick -> { engine.click(PointerButton.Right, pad.cursor.f); contact(TouchContact.Click(hands.fingers)) }
            TrackpadTouch.Act.Tap -> {}
            is TrackpadTouch.Act.Feel -> felt(a.haptic)
        }
    }

    /** The trackpad's fingers as they are now, for the two-finger tap (TwoTap): each new one landed,
     *  each known one moved, each gone lifted; the first lift of a two-finger tap is its right click. */
    fun twoWatch(active: List<Pair<Any, Trackpad.Pt>>) {
        val two = hands.two
        val now = System.currentTimeMillis()
        for ((id, p) in active) if (id in two.down) two.move(id, p) else two.land(id, p, now)
        for (id in two.down - active.map { it.first }.toSet()) when (two.lift(id, now)) {
            TwoTap.Said.Tap -> apply(pad.buttons.twoTap())
            TwoTap.Said.LetGo -> apply(pad.buttons.twoLetGo())
            TwoTap.Said.None -> {}
        }
        // Two together: their hold's moment, once.
        val due = two.holdAt
        if (due != null && hands.twoHold == null) hands.twoHold = scope.launch {    // view-only: the pair's hold, held and cancelled by the gesture
            delay(maxOf(0L, due - System.currentTimeMillis()))
            if (pad.tracking && two === hands.two && two.holdDue(System.currentTimeMillis())) apply(pad.buttons.twoHold())
        }
    }

    /** The touch is over: every finger lifted (`cancelled` false), or the system took it (true:
     *  nothing is clicked, anything held is let go, Direct Touch's hands start clean). */
    fun finish(cancelled: Boolean, width: Float) {
        if (!pad.tracking) return                // a real mouse's click, or already over
        hands.hold?.cancel(); hands.twoHold?.cancel(); hands.twoHold = null
        hands.primary = null; hands.seen = emptySet()
        hands.playing(false)
        if (hands.direct) {                      // the rest of its lift is DirectPad's
            pad.end(System.currentTimeMillis())
            if (cancelled) direct?.cancel() else hands.directIDs.forEach { direct?.up(it) }
            hands.directIDs = emptySet(); hands.direct = false
            return
        }
        if (!cancelled) twoWatch(emptyList())    // both lifted at once: the two-finger tap's lift
        val places = hands.fingers
        hands.fingers = emptyList()
        contact(TouchContact.Lifted)
        val lift = pad.end(System.currentTimeMillis(), cancelled)
        apply(lift.acts)                         // the end of a hold or a drag, let go
        if (cancelled || !lift.goesOn) return
        AppWork.launch("trackpad lift") {
            // Asked as the finger lifts, so the answer is about now (the coat may just have shut).
            val look = engine.touchState()
            when (val a = pad.decide(lift, look, width)) {
                is Trackpad.Action.Click -> { engine.click(a.button, a.at.f); contact(TouchContact.Click(places)) }
                is Trackpad.Action.Tap -> { engine.tap(a.at.f, look); contact(TouchContact.Click(places)) }      // a second tap soon after is the game's double-click
                is Trackpad.Action.PutAway -> { pad.restore(a.back); engine.hover(a.back.f); engine.grimPutAway() }
                Trackpad.Action.CloseCoat -> engine.skip()
                Trackpad.Action.Nothing -> {}
            }
        }
    }

    /** A Direct Touch begins: its hands told what the screen does for it. */
    fun startDirect(d: DirectPad, width: Float) {
        d.still = pad.coatOpen; d.flipped = flipped()
        d.felt = { felt(it) }
        d.coatTap = { at -> (pad.decide(Trackpad.Lift(false, 1, at, at, false, pad.cursor, pad.cursor, listOf(TrackpadTouch.Act.Tap)), TouchState.COAT, width) as? Trackpad.Action.Click)
            ?.let { engine.click(it.button, it.at.f) } }
        // A slide with the coat open is the coat's swipe (up puts the thing back), and the flick that
        // puts Manny's thing away: the same in both ways to play.
        d.lifted = { t ->
            if (t.dragged && engine.hasCoat) AppWork.launch("direct touch lift") {
                val look = engine.touchState()
                when (val a = pad.decide(Trackpad.Lift(true, 1, t.start, t.end, t.quick, pad.cursor, t.before, emptyList()), look, width)) {
                    is Trackpad.Action.PutAway -> { pad.restore(a.back); engine.hover(a.back.f); engine.grimPutAway() }
                    Trackpad.Action.CloseCoat -> engine.skip()
                    else -> {}
                }
            }
        }
    }

    /** A touch lands (its first finger, at `at`): everything about the last one forgotten, and the
     *  trackpad's hold, or Direct Touch's hands, ready. */
    fun land(at: Trackpad.Pt, width: Float) {
        mouse.finger()
        hands.direct = direct != null && picture != null && ControlsSetting.isDirect
        hands.two = TwoTap(spread); hands.twoHold?.cancel(); hands.twoHold = null
        apply(pad.begin(at, System.currentTimeMillis(), trackpad = !hands.direct, flipped = flipped()))
        hands.playing(true)
        onTouch()
        // Grim's coat only (to keep the pointer still while it's open): no other game is asked as a finger lands.
        if (engine.hasCoat) scope.launch { pad.coatOpen = engine.touchState() and TouchState.COAT != 0; direct?.still = pad.coatOpen }   // view-only: the pad's own coat flag
        if (hands.direct) { direct?.let { startDirect(it, width) }; hands.directIDs = emptySet() }
        else hands.hold = scope.launch {      // view-only: the gesture's hold, held and cancelled by the gesture
            delay(TouchFeel.HOLD_MS)
            apply(pad.holdDue(System.currentTimeMillis()))
        }
    }

    /** The trackpad's steering finger is now at `p`: past the slop it's pointing (or, a tap before,
     *  dragging), and the pointer follows. */
    fun slide(p: Trackpad.Pt) {
        val step = pad.move(p)
        apply(step.acts)                         // a tap then a slide: the drag begins where the pointer is
        when (step.moved) {
            Trackpad.Moved.StartedPointing -> if (!pad.coatOpen) engine.hover(pad.cursor.f)
            Trackpad.Moved.Pointer -> engine.hover(pad.cursor.f)
            Trackpad.Moved.No -> {}
        }
    }

    /** `-steps-live`'s `pad:` lines (PlayView, dev only): fingers on the trackpad, through the same
     *  landing, slide and lift as a real one (all but the loop's reading of the fingers), for watching
     *  what reaches the game with `-pointer-log`. `pad:down`, `pad:move:<dx>/<dy>` (device pixels, in
     *  steps of a few), `pad:second` (a second finger lands beside it), `pad:up` (every finger lifts),
     *  `pad:cancel`; `pad:wait:<ms>` (PlayView) pauses between them. */
    fun step(line: String) {
        val p = line.split(":")
        if (p.size < 2) return
        val (w, h) = hands.size
        when {
            p[1] == "down" && !pad.tracking -> {
                val mid = Trackpad.Pt(w / 2, h / 2)
                land(mid, w); pad.count(1)
                if (!hands.direct) twoWatch(listOf("pad1" to mid))
            }
            p[1] == "second" && pad.tracking && !hands.direct -> {
                // A second finger lands beside the first (60 points off): with `pad:up` soon after, the two-finger tap.
                val l = hands.stepAt ?: Trackpad.Pt(w / 2, h / 2)
                apply(pad.count(2))
                twoWatch(listOf("pad1" to l, "pad2" to Trackpad.Pt(l.x + beside, l.y)))
                return
            }
            p[1] == "move" && pad.tracking && !hands.direct -> {
                val v = p.getOrNull(2).orEmpty().split("/").mapNotNull { it.toFloatOrNull() }
                if (v.size != 2) return
                val from = hands.stepAt ?: Trackpad.Pt(w / 2, h / 2)
                val n = maxOf(1, (maxOf(abs(v[0]), abs(v[1])) / 4).toInt())
                for (i in 1..n) slide(Trackpad.Pt(from.x + v[0] * i / n, from.y + v[1] * i / n))
                hands.stepAt = Trackpad.Pt(from.x + v[0], from.y + v[1])
                return
            }
            p[1] == "up" -> finish(false, w)
            p[1] == "cancel" -> finish(true, w)
            else -> AppLog.note("pad step: ? $line")
        }
        hands.stepAt = null
    }
    DisposableEffect(engine) {
        if (DevArgs.has("-steps-live")) PadSteps.take = { line -> scope.launch { step(line) } }   // view-only: this screen's own finger
        onDispose { PadSteps.take = null }
    }

    DisposableLifecycle { hands.finish?.invoke(true) }     // the screen paused (a call, the shade, Recents): the touch is over

    Box(modifier.fillMaxSize().onSizeChanged { hands.size = it.width.toFloat() to it.height.toFloat() }
        .pointerHoverIcon(if (mouse.holding) noArrow() else PointerIcon.Default).pointerInput(engine) {
        awaitPointerEventScope {
            hands.finish = { cancelled -> finish(cancelled, size.width.toFloat()) }
            while (true) {
                val event = awaitPointerEvent()
                val downs = event.changes.filter { it.pressed }
                event.changes.forEach { it.consume() }
                // A mouse's: PointerSurface's over the picture; beside it only the tray folds. Never
                // the finger's: a mouse nudged while a finger steers isn't its lift.
                if (mouse.speaking) { if (event.type == PointerEventType.Press) onTouch(); continue }
                val width = size.width.toFloat()
                if (pad.tracking) {
                    // Every finger is up (Compose's own cancel has no MotionEvent), or these are all new:
                    // the last touch ended without its lift (the system took it).
                    if (downs.isEmpty()) {
                        val m = event.motionEvent
                        finish(cancelled = m == null || m.actionMasked == MotionEvent.ACTION_CANCEL, width)
                        continue
                    }
                    if (hands.seen.isNotEmpty() && event.changes.none { it.id in hands.seen }) finish(cancelled = true, width)
                }
                hands.seen = event.changes.map { it.id }.toSet()
                if (!pad.tracking) {
                    val first = downs.firstOrNull() ?: continue
                    hands.primary = first.id
                    land(Trackpad.Pt(first.position.x, first.position.y), width)
                }
                apply(pad.count(downs.size))
                hands.fingers = downs.map { Offset(it.position.x, it.position.y) }
                contact(TouchContact.Fingers(hands.fingers))
                if (!hands.direct) twoWatch(downs.map { it.id to Trackpad.Pt(it.position.x, it.position.y) })
                if (hands.direct) {
                    // The fingers to DirectPad, as each lands, moves and lifts.
                    val d = direct ?: continue
                    d.still = pad.coatOpen
                    val now = downs.map { it.id }.toSet()
                    for (id in hands.directIDs - now) d.up(id)
                    for (c in downs) {
                        val at = Trackpad.Pt(c.position.x, c.position.y)
                        if (c.id in hands.directIDs) { if (c.position != c.previousPosition) d.move(c.id, at) } else d.down(c.id, at)
                    }
                    hands.directIDs = now
                    continue
                }
                // The first finger steers; if it lifts, whichever is left takes over.
                val finger = downs.firstOrNull { it.id == hands.primary } ?: downs.first()
                if (finger.id != hands.primary) { hands.primary = finger.id; pad.handOver(Trackpad.Pt(finger.position.x, finger.position.y)); continue }
                slide(Trackpad.Pt(finger.position.x, finger.position.y))
            }
        }
    }, content = surface)
}

/** `pad:second`'s finger lands this far beside the first, points (iOS's 60). */
private const val STEP_BESIDE = 60f

/** `-steps-live`'s `pad:` lines, from PlayView to the play screen's TouchLayer (dev only: set only
 *  with the flag, which a release never has). */
object PadSteps {
    @Volatile var take: ((String) -> Unit)? = null
}

/** One play screen's touch as it goes, shared by the pointer loop and the screen's pause (which ends it). */
private class Hands {
    var hold: Job? = null
    /** The trackpad's fingers, watched for the two-finger tap (Direct Touch watches its own), and its hold. */
    var two = TwoTap<Any>()
    var twoHold: Job? = null
    var primary: PointerId? = null
    /** The fingers in this touch's last change: a change with none of them is a new touch. */
    var seen: Set<PointerId> = emptySet()
    /** This touch is Direct Touch's (decided as it lands), and its fingers told to DirectPad. */
    var direct = false
    var directIDs: Set<PointerId> = emptySet()
    var playing: (Boolean) -> Unit = {}
    /** The layer's size, device pixels (a `pad:` step's finger lands in its middle). */
    var size = 0f to 0f
    /** Where a `pad:` step's finger is, between its moves. */
    var stepAt: Trackpad.Pt? = null
    /** The loop's own end of a touch, for the screen's pause to call. */
    var finish: ((Boolean) -> Unit)? = null
    /** The fingers down now, in the layer's space (what `contact` tells). */
    var fingers: List<Offset> = emptyList()
}

/** What the fingers did, told to a surface that draws them (TouchLayer's `contact`; iOS's TouchContact):
 *  where they are, their lift, a click with where it was (either button), and a button held or let go. */
sealed class TouchContact {
    class Fingers(val all: List<Offset>) : TouchContact()
    object Lifted : TouchContact()
    class Click(val places: List<Offset>) : TouchContact()
    object Down : TouchContact()
    object Up : TouchContact()
}

/** Calls `paused` as the screen's lifecycle pauses (iOS's willResignActive). */
@Composable
private fun DisposableLifecycle(paused: () -> Unit) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val latest by rememberUpdatedState(paused)
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) latest() }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
}

private val Trackpad.Pt.f: PointF get() = PointF(x, y)
