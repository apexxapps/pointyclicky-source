// Twin: DirectTouch.swift
package app.apexx.pointyclicky.play

import android.graphics.PointF
import android.os.SystemClock
import app.apexx.pointyclicky.engine.TouchState
import app.apexx.pointyclicky.play.Trackpad.Pt
import app.apexx.pointyclicky.services.AppLog
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.hypot

/** Direct Touch (25 Dec 2026), the standard way to play for a new player, beside the trackpad
 *  (ControlsSetting): the game's pointer goes where a finger taps, and a slide still moves it the
 *  trackpad's way. One set for every game (flipped in a few: below), the trackpad's grammar (TrackpadTouch) at the finger:
 *
 *    tap                       a left click AT the finger (the pointer goes there; near the picture's
 *                              edge, on it: DirectPad.pixel)
 *    tap tap                   a double-click there
 *    tap, then touch and hold  the left button held there: slide on to drag, lift to let go (the
 *                              first tap's click is sent as it lifts, never kept back to wait for a second)
 *    hold (still)              a right click at the finger, felt
 *    slide                     the pointer moved from where it is, nothing pressed (the trackpad's
 *                              slide); once a slide, no hold for the rest of that touch; lifting does nothing
 *    a second finger, while the first stays down: the same at the POINTER: tap a left click, tap tap a
 *    double-click, tap then hold the left held, hold a right click
 *    two fingers together      the right button at the pointer (TwoTap): tap a right click, double tap
 *                              two, hold the right held till they lift; never flipped. After a slide
 *                              (Precision) the sliding finger is no part of it: two further fingers are
 *
 *  Flipped (the game's Hold action at Left hold: the feed's default where the held button is the game's
 *  main verb, or the player's choice), the first finger's hold and tap then hold swap: a hold is the left button held at
 *  the finger (slide on to drag, lift to let go), a tap then hold a right click where the tap was, a tap
 *  tap still the double-click (its second click sent as it lifts), and a tap then a slide only points.
 *  The second finger's set is the same either way, and so is Grim's coat while it's open.
 *
 *  No pinch on a phone (iOS's play layouts' pinch is big screens only; `mayPinch` is kept with its
 *  cases for when it comes: never once a second finger is the button, or two hold the right). A tap's
 *  click, a pair's press and the second finger's click all go by the game's look as they're sent
 *  (DirectLook): mid-line the game's skip, with Grim's coat open its third of the screen. While the
 *  coat is open (`pairs` off) no touch is the second of a pair.
 *
 *  Pure rules, in the touch's own units (device pixels on Android): TouchLayer gives them each
 *  finger's down, move and up and the hold's moment (`holdAt`), DirectPad does what they answer. The
 *  timings and the slop are the trackpad's (TouchFeel), and so are the feels (TouchHaptic: a held button's thunk
 *  comes once it is clearly held, still or dragging, never on a double-click's second tap). JUnit:
 *  DirectTouchTest, iOS's cases one for one. */
class DirectTouch<ID>(
    /** How far a finger may wander and still be still (TouchFeel.SLOP, in the touch's units). */
    var slop: Float,
    /** How near a second touch must land to a tap to be its pair (TouchFeel.againReach); set between touches. */
    var reach: Float = TouchFeel.AGAIN_REACH_POINTS,
    /** Two fingers wandering or spreading past this are no two-finger tap (TwoTap; TouchFeel.SPREAD); set between touches. */
    var spread: Float = TouchFeel.SPREAD,
) {
    sealed class Act {
        /** The pointer to this place (the touch's units). */
        data class Point(val at: Pt) : Act()
        /** The pointer moved by this much, from wherever it is. */
        data class Nudge(val by: Pt) : Act()
        /** One finger's tap, at the pointer: a left click, or mid-line the game's skip (DirectLook). */
        data object Tap : Act()
        data class Click(val button: PointerButton) : Act()
        data class Press(val button: PointerButton) : Act()
        data class Release(val button: PointerButton) : Act()
        data class Feel(val feel: TouchHaptic) : Act()
        /** Every finger is up; `dragged`: one finger alone slid (Grim's flick reads it). */
        data class Lifted(val dragged: Boolean) : Act()
    }

    /** A touch soon after a tap may be the second of a pair (off while Grim's coat is open: each tap
     *  there is a coat tap of its own); set between touches. */
    var pairs = true
    /** The game's Hold action is Left hold (HoldAction); set between touches. */
    var flipped = false

    private enum class Phase {
        Idle,
        /** One finger down, still, before the hold. */
        Pending,
        /** The first finger is the pointer's: it moved, or a second finger landed beside it. */
        Pointer,
        /** Tap, then touch and hold: the left button held, following the finger. */
        Held,
        /** This touch has done its one thing (the hold's right click): the rest of it does nothing. */
        Spent,
    }
    private class Finger(val start: Pt, var last: Pt)

    private var phase = Phase.Idle
    private val fingers = LinkedHashMap<ID, Finger>()
    private var primary: ID? = null
    private var most = 0
    private var dragged = false
    private var lastTap: Pair<Pt, Long>? = null
    // The second finger while the first is the pointer's: the button, at the pointer.
    private var button: ID? = null
    private var buttonMoved = false
    private var buttonSpent = false
    private var buttonHeld = false
    private var lastButtonTap: Long? = null
    /** The second finger landed while the first was resting, or with it (`TouchFeel.TOGETHER_MS`):
     *  the two may yet be a pinch (`mayPinch`). */
    private var pinchable = false
    /** When this touch's first finger landed. */
    private var landed = 0L
    /** The held left button has been felt grabbing (held still, or dragged), so its let go is felt too. */
    private var grabbed = false
    /** Flipped: this touch landed as the second of a pair (`Pending`, where the tap was), so its hold
     *  is a right click there and a quick lift the double-click's second click. */
    private var paired: Pt? = null
    /** Two fingers, the right button (TwoTap): this touch's fingers, all but Precision's sliding one. */
    private var two = TwoTap<ID>(spread)
    /** Two fingers held: the right button is down. */
    private var rightHeld = false

    /** When the hold falls due (null: none can now): TouchLayer calls `holdDue` then. */
    var holdAt: Long? = null; private set

    val isIdle: Boolean get() = phase == Phase.Idle

    /** Two fingers that may still become the play layouts' pinch: the second landed while the first was
     *  resting, or with it (within `TouchFeel.TOGETHER_MS`, however far the first had already spread: a
     *  pinch's fingers move as they land, past a tap's slop), not after a slide (that's Precision); it is
     *  no button yet (no hold, no held left), and both have moved off where they landed. A finger resting
     *  while the other slides is the button, never half a pinch. */
    val mayPinch: Boolean get() {
        if (!pinchable || buttonSpent || buttonHeld || rightHeld) return false
        val fp = primary?.let { fingers[it] } ?: return false
        val fb = button?.let { fingers[it] } ?: return false
        return distance(fp.start, fp.last) > slop && distance(fb.start, fb.last) > slop
    }

    fun down(id: ID, at: Pt, now: Long): List<Act> {
        if (fingers.isEmpty()) return first(id, at, now)
        fingers[id] = Finger(at, at); most = maxOf(most, fingers.size)
        val resting = phase == Phase.Pending
        val together = now - landed < TouchFeel.TOGETHER_MS
        // After a slide (Precision), the sliding finger is no part of a two-finger tap: the others are.
        if (dragged && !together && button == null) two = TwoTap(spread)
        two.land(id, at, now)
        if (two.live) holdAt = now + TouchFeel.HOLD_MS       // the pair's hold, from the second's landing
        if (resting) { phase = Phase.Pointer; holdAt = null }     // a finger resting is the pointer's now
        if (phase != Phase.Pointer || button != null) return emptyList()   // a third finger, or after a hold: nothing
        button = id; buttonMoved = false; buttonSpent = false; pinchable = resting || together
        // Tap, then at once touch and hold: the left held at the pointer (a quick lift: the double-click).
        val t = lastButtonTap
        if (pairs && t != null && now - t < TouchFeel.AGAIN_MS) {
            buttonHeld = true; lastButtonTap = null; pinchable = false; grabbed = false
            holdAt = now + TouchFeel.HOLD_MS     // the grab's feel, if it stays
            return listOf(Act.Press(PointerButton.Left), Act.Feel(TouchHaptic.Click))
        }
        holdAt = now + TouchFeel.HOLD_MS
        return emptyList()
    }

    private fun first(id: ID, p: Pt, now: Long): List<Act> {
        fingers.clear(); fingers[id] = Finger(p, p); primary = id; landed = now
        two = TwoTap(spread); two.land(id, p, now)
        most = 1; dragged = false
        button = null; buttonHeld = false; lastButtonTap = null; pinchable = false; grabbed = false; paired = null
        val t = lastTap
        if (pairs && t != null && now - t.second < TouchFeel.AGAIN_MS && distance(p, t.first) < reach) {
            if (flipped) {
                // Flipped: nothing pressed yet; the hold (a right click) or the lift (the double-click) says which.
                phase = Phase.Pending; holdAt = now + TouchFeel.HOLD_MS; lastTap = null; paired = t.first
                return emptyList()
            }
            // Tap, then at once touch and hold: the left button held, where the tap was. A quick lift
            // lets go at once: the game's double-click, its second click never kept back.
            phase = Phase.Held; holdAt = now + TouchFeel.HOLD_MS; lastTap = null   // the grab's feel, if it stays
            return listOf(Act.Point(t.first), Act.Press(PointerButton.Left), Act.Feel(TouchHaptic.Click))
        }
        phase = Phase.Pending; holdAt = now + TouchFeel.HOLD_MS
        return emptyList()
    }

    fun move(id: ID, to: Pt, now: Long): List<Act> {
        val f = fingers[id] ?: return emptyList()
        val step = Pt(to.x - f.last.x, to.y - f.last.y)
        val travel = Pt(to.x - f.start.x, to.y - f.start.y)
        f.last = to
        two.move(id, to)
        return when (phase) {
            Phase.Pending -> {
                if (distance(f.start, to) <= slop) emptyList()
                // The whole way from the landing: nothing inside the slop is lost.
                else { phase = Phase.Pointer; dragged = true; holdAt = null; listOf(Act.Nudge(travel)) }
            }
            Phase.Pointer -> {
                if (id == primary) {
                    if (!dragged) {
                        if (distance(f.start, to) <= slop) emptyList() else { dragged = true; grab() + listOf(Act.Nudge(travel)) }
                    } else grab() + listOf(Act.Nudge(step))      // the second finger's held button, dragged: its thunk
                } else {
                    if (id == button && !buttonMoved && distance(f.start, to) > slop) {
                        buttonMoved = true
                        if (!buttonHeld && !two.live) holdAt = null
                    }
                    emptyList()
                }
            }
            Phase.Held -> if (id == primary) (if (distance(f.start, to) > slop) grab() else emptyList()) + listOf(Act.Point(to)) else emptyList()
            Phase.Spent, Phase.Idle -> emptyList()
        }
    }

    fun up(id: ID, now: Long): List<Act> {
        val f = fingers.remove(id) ?: return emptyList()
        val acts = ArrayList<Act>()
        val precision = primary?.let { !two.has(it) } ?: false
        when (two.lift(id, now)) {
            TwoTap.Said.Tap -> if (phase == Phase.Pointer && !buttonHeld && !buttonSpent) {
                // A two-finger tap: a right click at the pointer, as the first of the two lifts. With
                // Precision's finger still sliding the pointer, it steers on; otherwise the touch is done.
                acts += listOf(Act.Click(PointerButton.Right), Act.Feel(TouchHaptic.RightClick))
                holdAt = null; lastButtonTap = null
                if (precision) { buttonSpent = true; if (id == button) button = null } else { phase = Phase.Spent; button = null }
                if (fingers.isEmpty()) acts += finish()
                return acts
            }
            TwoTap.Said.LetGo -> if (rightHeld) {
                // The held pair's last finger: the right button let go.
                rightHeld = false
                acts += listOf(Act.Release(PointerButton.Right), Act.Feel(TouchHaptic.LetGo))
                if (id == button) button = null
                if (fingers.isEmpty()) acts += finish()
                return acts
            }
            TwoTap.Said.None -> {}
        }
        when (phase) {
            Phase.Pending -> {
                val at = paired
                if (at != null) {
                    // Flipped, a pair's quick lift: the double-click's second click, where the first was.
                    acts += listOf(Act.Point(at), Act.Press(PointerButton.Left), Act.Release(PointerButton.Left), Act.Feel(TouchHaptic.Click))
                } else {
                    // A tap: a click where it landed.
                    acts += listOf(Act.Point(f.start), Act.Tap, Act.Feel(TouchHaptic.Click))
                    lastTap = f.start to now
                }
                phase = Phase.Idle
            }
            Phase.Pointer -> {
                if (id == button) acts += buttonLifted(now)
                else if (id == primary) {
                    // The pointer's finger lifted: the button's steers on (a held button stays held till the last lifts).
                    primary = button ?: fingers.keys.firstOrNull()
                    if (button != null) { button = null; if (!buttonHeld) holdAt = null }
                }
            }
            Phase.Held -> {
                if (fingers.isEmpty()) { acts += letGo(); lastTap = null }
                else if (id == primary) primary = fingers.keys.firstOrNull()
            }
            Phase.Spent, Phase.Idle -> {}
        }
        if (fingers.isEmpty()) acts += finish()
        return acts
    }

    /** The hold's moment (`holdAt`): whatever is still and down then is held. */
    fun holdDue(now: Long): List<Act> {
        val due = holdAt ?: return emptyList()
        if (now < due - 10) return emptyList()
        holdAt = null
        return when (phase) {
            Phase.Pending -> {
                val at = paired ?: primary?.let { fingers[it]?.start } ?: Pt(0f, 0f)
                lastTap = null
                if (flipped && paired == null) {
                    // Flipped, held still: the left button held where it is, following the finger.
                    phase = Phase.Held; grabbed = true
                    listOf(Act.Point(at), Act.Press(PointerButton.Left), Act.Feel(TouchHaptic.Grab))
                } else {
                    // Held still (flipped: a tap then hold): a right click there, and nothing more from this touch.
                    phase = Phase.Spent
                    listOf(Act.Point(at), Act.Click(PointerButton.Right), Act.Feel(TouchHaptic.RightClick))
                }
            }
            Phase.Pointer -> {
                if (buttonHeld) grab()
                else if (two.holdDue(now)) {
                    // Two fingers held still: the right button held at the pointer till they lift (never flipped).
                    rightHeld = true; buttonSpent = true; lastButtonTap = null
                    listOf(Act.Press(PointerButton.Right), Act.Feel(TouchHaptic.Grab))
                }
                else if (button == null || buttonMoved || buttonSpent) emptyList()
                else { buttonSpent = true; lastButtonTap = null; two.spoil(); listOf(Act.Click(PointerButton.Right), Act.Feel(TouchHaptic.RightClick)) }
            }
            Phase.Held -> grab()
            Phase.Spent, Phase.Idle -> emptyList()
        }
    }

    /** Everything let go (the system took the touch, play stopped): nothing stays held. */
    fun cancel(): List<Act> {
        val acts = ArrayList<Act>()
        if (phase == Phase.Held || buttonHeld) acts += Act.Release(PointerButton.Left)
        if (rightHeld) { acts += Act.Release(PointerButton.Right); rightHeld = false }
        phase = Phase.Idle; fingers.clear(); primary = null; button = null; buttonHeld = false; pinchable = false; grabbed = false
        holdAt = null; lastTap = null; lastButtonTap = null; paired = null; two = TwoTap(spread)
        return acts
    }

    /** The second finger has lifted: its tap, or the end of its held button. */
    private fun buttonLifted(now: Long): List<Act> {
        button = null; holdAt = null; pinchable = false
        if (buttonHeld) { buttonHeld = false; return letGo() }
        if (buttonMoved || buttonSpent) return emptyList()
        lastButtonTap = now
        return listOf(Act.Click(PointerButton.Left), Act.Feel(TouchHaptic.Click))
    }

    private fun finish(): List<Act> {
        val acts = ArrayList<Act>()
        if (buttonHeld) { acts += letGo(); buttonHeld = false }
        if (rightHeld) { acts += listOf(Act.Release(PointerButton.Right), Act.Feel(TouchHaptic.LetGo)); rightHeld = false }
        val alone = dragged && most == 1
        phase = Phase.Idle; primary = null; button = null; holdAt = null; paired = null
        acts += Act.Lifted(alone)
        return acts
    }

    /** The held left button, felt as it grabs (once: held still, or dragged; with the second finger
     *  held, the first's slide); nothing while no button is held. */
    private fun grab(): List<Act> {
        if (!(phase == Phase.Held || buttonHeld) || grabbed) return emptyList()
        grabbed = true
        return listOf(Act.Feel(TouchHaptic.Grab))
    }

    /** The held left button let go: a faint tick only if its grab was felt (a quick double-click's isn't). */
    private fun letGo(): List<Act> {
        val felt = grabbed
        grabbed = false
        return if (felt) listOf(Act.Release(PointerButton.Left), Act.Feel(TouchHaptic.LetGo)) else listOf(Act.Release(PointerButton.Left))
    }

    private fun distance(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)
}

/** Direct Touch's left button as the game's look has it when it's sent, the trackpad's tap rule
 *  (GameEngine.tap) for every left click and press: mid-line (TALKING) the game's skip-line input,
 *  with Grim's coat open (COAT) a coat tap; otherwise the button itself. A press it took for a skip
 *  or a coat tap takes its release with it, so a quick tap tap to skip two lines never picks a
 *  dialogue choice with a real click (docs/SKIPLINE.md). Pure, for DirectTouchTest. */
class DirectLook {
    enum class Kind { Click, Press, Release }
    enum class Send { Button, SkipLine, Coat, Drop }
    private var took = false

    fun left(kind: Kind, talking: Boolean, coat: Boolean): Send = when (kind) {
        Kind.Release -> (if (took) Send.Drop else Send.Button).also { took = false }
        Kind.Click, Kind.Press -> {
            val send = if (coat) Send.Coat else if (talking) Send.SkipLine else Send.Button
            if (kind == Kind.Press) took = send != Send.Button
            send
        }
    }
}

/** Direct Touch's hands on the game: the rules' answers sent to it, in the order they came. A left
 *  click or press waits on the game's look (DirectLook: mid-line it's a skip), so every answer goes
 *  through one chain (Twin's mapping: a queue of jobs, each joining the one before), and a press
 *  never lands inside the click before it (ScummVMEngine.tapHold). Lives with the session (PlaySession). */
class DirectPad(private val engine: GameEngine, private val mouse: PlayMouse) {
    private val rules = DirectTouch<Any>(TouchFeel.SLOP)
    private val look = DirectLook()
    /** The picture, in the touch's device pixels: a place there is a place in the game. */
    var picture = android.graphics.RectF()
    /** Device pixels per game pixel the pointer moves for a slide (the trackpad's speed). */
    var scale = 1f
    /** How near a second touch lands to a tap to be its pair, device pixels (TouchFeel.AGAIN_REACH app pixels). */
    var reach = TouchFeel.AGAIN_REACH_POINTS
    /** TouchFeel's points as device pixels (TouchLayer sets them): the slop, the two-finger spread, the edge band. */
    var slop = TouchFeel.SLOP
    var spread = TouchFeel.SPREAD
    var edge = TouchFeel.EDGE
    /** The play screen's: a haptic (TouchLayer's, TouchHaptic), Grim's coat taps. */
    var felt: (TouchHaptic) -> Unit = {}
    /** One finger's tap while Grim's coat is open, where it landed (it goes by the screen's thirds, not the pointer). */
    var coatTap: (Pt) -> Unit = {}
    /** The pointer stays still (Grim's coat is open). */
    var still = false
    /** The game's Hold action is Left hold (HoldAction), as TouchLayer read it when this touch landed. */
    var flipped = false
    /** Every finger is up: how the touch went (Grim's flick reads it). */
    var lifted: (Touch) -> Unit = {}
    data class Touch(
        /** One finger alone slid. */
        val dragged: Boolean = false,
        /** The first finger's start and end, in device pixels; quick enough for a flick (TouchFeel.FLICK_MS). */
        val start: Pt, val end: Pt, val quick: Boolean = false,
        /** Where the pointer was as it began. */
        val before: Pt,
    )
    /** This touch so far (the first finger's), and its first finger. */
    private var touch = Touch(start = Pt(0f, 0f), end = Pt(0f, 0f), before = Pt(0f, 0f))
    private var first: Any? = null
    private var began = 0L

    /** Its own scope, as a process-wide object keeps (Twin's mapping): the session's hands, not a view's,
     *  and a hold re-timed at every finger's change needs no "cancelled" line in the log each time. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate +
        CoroutineExceptionHandler { _, e -> AppLog.error("touch", "direct touch failed", e) })
    private var chain: Job? = null
    private var holdJob: Job? = null
    /** When the last click went down: a press waits till it is let go. */
    private var clickedAt = 0L
    private var pressedAt = 0L
    /** When the pointer last jumped to a finger: a button waits a frame or two after it, so the game
     *  has seen the pointer there first (Tony opens its verbs only over a thing it has named). */
    private var pointedAt = 0L

    private fun now() = SystemClock.uptimeMillis()

    /** A new touch: the screen's measures; no pairs, and no flip, while the coat is open. */
    private fun fresh() {
        if (rules.isIdle) { rules.slop = slop; rules.spread = spread; rules.reach = reach; rules.pairs = !still; rules.flipped = flipped && !still }
    }

    /** The two fingers may still be a pinch (DirectTouch.mayPinch). */
    val mayPinch: Boolean get() = rules.mayPinch

    fun down(id: Any, at: Pt) {
        if (rules.isIdle) { first = id; began = now(); touch = Touch(start = at, end = at, before = mouse.cursor) }
        fresh(); run(rules.down(id, at, now()))
    }
    fun move(id: Any, to: Pt) {
        if (id == first) touch = touch.copy(end = to)
        run(rules.move(id, to, now()))
    }
    fun up(id: Any) {
        touch = touch.copy(quick = now() - began < TouchFeel.FLICK_MS)
        run(rules.up(id, now()))
    }
    fun cancel() = run(rules.cancel())

    /** A place in device pixels, as a game pixel (DirectPad.pixel). */
    fun game(p: Pt): Pt {
        if (picture.width() <= 0 || picture.height() <= 0) return mouse.cursor
        return pixel(p, picture.left, picture.top, picture.width(), picture.height(), engine.nativeWidth.toFloat(), engine.nativeHeight.toFloat(), edge)
    }

    private fun run(acts: List<DirectTouch.Act>) {
        schedule()
        if (acts.isEmpty()) return
        val before = chain; val t = touch       // this touch as it is now: the next may begin before these are done
        chain = scope.launch {
            before?.join()
            for (a in acts) act(a, t)
        }
    }

    /** The hold's moment, as the rules have it now. */
    private fun schedule() {
        holdJob?.cancel()
        val due = rules.holdAt ?: return
        holdJob = scope.launch {
            delay(maxOf(0L, due - now()))
            run(rules.holdDue(now()))
        }
    }

    /** A left click or press, by the game's look now (DirectLook): true to send the button itself;
     *  otherwise the skip or the coat tap is done here. */
    private suspend fun looked(kind: DirectLook.Kind, t: Touch): Boolean {
        val state = engine.touchState()
        when (look.left(kind, talking = state and TouchState.TALKING != 0, coat = state and TouchState.COAT != 0)) {
            DirectLook.Send.Button -> return true
            DirectLook.Send.SkipLine -> { clickedAt = now(); engine.skipLine() }
            DirectLook.Send.Coat -> coatTap(t.start)
            DirectLook.Send.Drop -> {}
        }
        return false
    }

    private suspend fun settled() {
        val wait = SETTLE_MS - (now() - pointedAt)
        if (wait > 0) delay(wait)
    }

    private suspend fun act(a: DirectTouch.Act, t: Touch) {
        val hold = mouse.minHold
        when (a) {
            is DirectTouch.Act.Point -> {
                if (still) return
                mouse.cursor = game(a.at); engine.hover(mouse.cursor.f); pointedAt = now()
            }
            is DirectTouch.Act.Nudge -> {
                if (still) return
                val c = mouse.cursor
                mouse.cursor = Pt((c.x + a.by.x / scale).coerceIn(0f, engine.nativeWidth - 1f), (c.y + a.by.y / scale).coerceIn(0f, engine.nativeHeight - 1f))
                engine.hover(mouse.cursor.f)
            }
            DirectTouch.Act.Tap -> leftClick(t)
            is DirectTouch.Act.Click -> {
                if (a.button == PointerButton.Left) { leftClick(t); return }
                settled()
                clickedAt = now()
                engine.click(a.button, mouse.cursor.f)
            }
            is DirectTouch.Act.Press -> {
                // Never inside the click before (its own release would let this go too soon).
                val wait = hold + 10 - (now() - clickedAt)
                if (wait > 0) delay(wait)
                settled()
                if (a.button == PointerButton.Left && !looked(DirectLook.Kind.Press, t)) return
                pressedAt = now()
                engine.press(a.button, true, mouse.cursor.f)
            }
            is DirectTouch.Act.Release -> {
                if (a.button == PointerButton.Left && look.left(DirectLook.Kind.Release, talking = false, coat = false) == DirectLook.Send.Drop) return   // its press was a skip or a coat tap
                // A quick tap-and-hold's lift is the game's second click: held long enough to be seen.
                val wait = hold - (now() - pressedAt)
                if (wait > 0) delay(wait)
                engine.press(a.button, false, mouse.cursor.f)
            }
            is DirectTouch.Act.Feel -> felt(a.feel)
            is DirectTouch.Act.Lifted -> lifted(t.copy(dragged = a.dragged))
        }
    }

    private suspend fun leftClick(t: Touch) {
        settled()
        if (!looked(DirectLook.Kind.Click, t)) return
        clickedAt = now()
        engine.click(PointerButton.Left, mouse.cursor.f)
    }

    /** `touch:down:<id>:<x>/<y>`, `touch:move:<id>:<x>/<y>`, `touch:up:<id>`, `touch:cancel`
     *  (`-steps-live`; dev only, DevArgs is empty in a release): a finger as TouchLayer tells it, `x`/`y`
     *  in game pixels (placed on the picture), for watching what reaches the game with `-pointer-log`.
     *  `touch:wait:<ms>` pauses. */
    suspend fun step(line: String) {
        val p = line.split(":")
        if (p.size < 2) return
        fun at(): Pt? {
            if (p.size <= 3) return null
            val v = p[3].split("/").mapNotNull { it.toFloatOrNull() }
            if (v.size != 2 || picture.width() <= 0) return null
            return Pt(picture.left + v[0] / engine.nativeWidth * picture.width(), picture.top + v[1] / engine.nativeHeight * picture.height())
        }
        val id = p.getOrElse(2) { "" }
        when (p[1]) {
            "down" -> at()?.let { down(id, it) }
            "move" -> at()?.let { move(id, it) }
            "up" -> up(id)
            "cancel" -> cancel()
            "wait" -> delay(p.getOrNull(2)?.toLongOrNull() ?: 100)
            else -> AppLog.note("touch", "touch step: ? $line")
        }
    }

    companion object {
        const val SETTLE_MS = 60L

        /** A place, as a game pixel of a picture `w` x `h` big drawn at (`left`, `top`) `width` x `height`:
         *  never past the picture (a tap in the glow beside it is its edge), and a tap within `edge` of an
         *  edge is ON it, the outermost row or column (Simon's law, 29 Dec 2026): a room's exit is often
         *  its very last row (a Sierra room's south edge: King's Quest VI's catacombs), a pixel or two of
         *  the screen at its very edge, where no fingertip lands exactly. The trackpad's pointer gets
         *  there by sliding past it. Plain numbers, so JUnit runs iOS's cases (RectF is the phone's). */
        fun pixel(p: Pt, left: Float, top: Float, width: Float, height: Float, w: Float, h: Float, edge: Float = TouchFeel.EDGE): Pt {
            fun axis(v: Float, lo: Float, length: Float, pixels: Float): Float {
                if (v - lo < edge) return 0f
                if (lo + length - v < edge) return pixels - 1
                return ((v - lo) / length * pixels).coerceIn(0f, pixels - 1)
            }
            return Pt(axis(p.x, left, width, w), axis(p.y, top, height, h))
        }
    }
}

private val Pt.f: PointF get() = PointF(x, y)
