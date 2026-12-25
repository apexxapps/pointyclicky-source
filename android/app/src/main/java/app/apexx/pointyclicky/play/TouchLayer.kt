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
import app.apexx.pointyclicky.models.ControlsSetting
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import app.apexx.pointyclicky.engine.TouchState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/** The screen is a trackpad and the game's own cursor is the pointer: a two-button mouse, the way
 *  these games were made to be played (decided 4 Nov 2026).
 *
 *    slide                     move the cursor
 *    tap / double tap          left click / double-click, at the cursor
 *    hold (still, 0.4 s)       left button held; slide on to drag, lift to let go
 *    two fingers: tap, double tap, hold    the same with the right button
 *
 *  Nothing else. Two exceptions: Grim's coat, while open, goes by where the finger lands, not
 *  where the pointer is; and while a line is being said and the player can't act, a one-finger tap
 *  skips the line, with the game's own skip-line input (GameEngine.touchState, docs/SKIPLINE.md).
 *  The rules are the pure `Trackpad` below (Twin's mapping R15, with its
 *  JUnit cases); this view only feeds it the fingers and does what it says. */
class Trackpad(val width: Int, val height: Int) {
    /** A point (game or device pixels): plain, so the rules run on the JVM's own (JUnit). */
    data class Pt(val x: Float, val y: Float)

    /** Device pixels per game pixel (PlayView's fill). */
    var scale = 1f
    var cursor = Pt(width / 2f, height / 2f); private set

    var tracking = false; private set
    var fingers = 0; private set
    private var travelled = 0f
    /** Past the tap threshold: this touch is pointing. */
    var moved = false; private set
    /** A held button. */
    var down: PointerButton? = null; private set
    /** Grim's coat is open: the pointer stays still (a tap goes by where it lands). */
    var coatOpen = false
    private var start: Pt? = null
    private var last: Pt? = null
    private var startedAt = 0L
    private var cursorAtStart = Pt(0f, 0f)

    /** The first finger lands (millis, any clock). */
    fun begin(at: Pt, now: Long) {
        tracking = true
        start = Pt(at.x, at.y); last = Pt(at.x, at.y)
        startedAt = now; cursorAtStart = Pt(cursor.x, cursor.y)
        fingers = 1; travelled = 0f; moved = false; down = null; coatOpen = false
    }

    /** How many fingers are down now: the most at once in this touch counts. */
    fun count(n: Int) { fingers = maxOf(fingers, n) }

    /** The steering finger changed (the first lifted): carry on from where this one is. */
    fun handOver(at: Pt) { last = Pt(at.x, at.y) }

    enum class Moved { No, StartedPointing, Pointer }

    /** The steering finger is at `p` (device pixels). Says whether the pointer moved (and so
     *  the engine must hear `cursor`) and whether pointing just began (the hover watch). */
    fun move(p: Pt): Moved {
        val l = last ?: run { last = Pt(p.x, p.y); return Moved.No }
        val dx = p.x - l.x; val dy = p.y - l.y
        last = Pt(p.x, p.y)
        travelled += hypot(dx, dy)
        var began = false
        if (!moved && travelled > TouchFeel.slop(scale)) { moved = true; began = true }     // pointing, not a tap
        if (moved && !coatOpen) {
            cursor = clamp(Pt(cursor.x + dx / scale, cursor.y + dy / scale))
            return if (began) Moved.StartedPointing else Moved.Pointer
        }
        return if (began) Moved.StartedPointing else Moved.No
    }

    /** TouchFeel.HOLD_MS after the touch began: still and nothing held, so a button goes down (the right one
     *  with two fingers). Null: no hold. */
    fun holdDue(): PointerButton? {
        if (!tracking || moved || down != null) return null
        val b = if (fingers >= 2) PointerButton.Right else PointerButton.Left
        down = b
        return b
    }

    /** A finger's touch as it lifts: did it move, with how many fingers, from where to where. */
    data class Lift(val moved: Boolean, val fingers: Int, val start: Pt?, val end: Pt?, val quick: Boolean,
                    val cursor: Pt, val cursorAtStart: Pt, val held: PointerButton?)

    /** The last finger lifts. */
    fun end(now: Long): Lift {
        val lift = Lift(moved, fingers, start, last, now - startedAt < TouchFeel.FLICK_MS, Pt(cursor.x, cursor.y), cursorAtStart, down)
        tracking = false; last = null; down = null; moved = false; fingers = 0; start = null
        return lift
    }

    /** The pointer goes back where it was (a flick wasn't pointing). */
    fun restore(p: Pt) { cursor = Pt(p.x, p.y) }

    fun clamp(p: Pt) = Pt(p.x.coerceIn(0f, width - 1f), p.y.coerceIn(0f, height - 1f))

    /** What a lift does, asked with the game's one look as the finger lifts (`look`: TouchState's
     *  bits). `viewWidth`: the trackpad's width in device pixels. */
    sealed class Action {
        data object Nothing : Action()
        /** The end of a hold or a drag. */
        data class Release(val button: PointerButton, val at: Pt) : Action()
        data class Click(val button: PointerButton, val at: Pt) : Action()
        /** A one-finger tap: GameEngine.tap with the look (a line being said is skipped, else the left button). */
        data class Tap(val at: Pt) : Action()
        /** Grim: a quick flick up while Manny holds something puts it away; the pointer goes back. */
        data class PutAway(val back: Pt) : Action()
        /** Grim's coat: a swipe up puts it back (the original's Esc). */
        data object CloseCoat : Action()
    }

    fun decide(g: Lift, look: Int, viewWidth: Float): Action {
        g.held?.let { return Action.Release(it, g.cursor) }
        if (look and TouchState.COAT != 0) return coatTap(g, viewWidth)
        if (g.moved && g.quick && g.fingers == 1 && isFlickUp(g) && look and TouchState.HOLDING != 0) return Action.PutAway(g.cursorAtStart)
        if (g.moved) return Action.Nothing                                   // just pointing
        return if (g.fingers >= 2) Action.Click(PointerButton.Right, g.cursor) else Action.Tap(g.cursor)
    }

    /** Mostly upward, and far enough to be meant (the coat's swipe uses the same test). */
    fun isFlickUp(g: Lift): Boolean {
        val s = g.start ?: return false; val l = g.end ?: return false
        return s.y - l.y > 20 * scale && abs(l.x - s.x) < s.y - l.y
    }

    /** Grim's coat: a swipe up puts the thing back; a tap is the left, middle or right of the
     *  screen, sent to the matching third of the picture; two fingers look (any place). */
    private fun coatTap(g: Lift, viewWidth: Float): Action {
        if (g.moved) return if (isFlickUp(g)) Action.CloseCoat else Action.Nothing
        val w = width.toFloat(); val mid = height / 2f
        if (g.fingers >= 2) return Action.Click(PointerButton.Right, Pt(w / 2, mid))
        val x = (g.start?.x ?: (viewWidth / 2)) / maxOf(viewWidth, 1f)
        val third = if (x < 1f / 3) w / 6 else if (x < 2f / 3) w / 2 else 5 * w / 6
        return Action.Click(PointerButton.Left, Pt(third, mid))
    }
}

/** How a touch is read, the trackpad's and Direct Touch's alike (TouchLayer, DirectTouch): the one
 *  home of their timings and distances. */
object TouchFeel {
    /** A still finger becomes a hold after this long, ms. */
    const val HOLD_MS = 400L
    /** How far a finger may wander and still be a tap, in the touch's units: two game pixels' travel. */
    fun slop(scale: Float) = 2 * scale
    /** A touch this quick, ms, can be a flick (Grim's put away). */
    const val FLICK_MS = 300L
    /** Direct Touch: a touch landing this soon after a tap, ms, and this near it, is the second of a
     *  pair (a double-click there, or a tap then hold). The reach is iOS's 30 points: 15 app pixels
     *  (`AGAIN_REACH`, times the device pixels in one), `AGAIN_REACH_POINTS` in the rules' own cases. */
    const val AGAIN_MS = 300L
    const val AGAIN_REACH = 15f
    const val AGAIN_REACH_POINTS = 30f
}

/** The trackpad over the whole play screen, glow and all (14 Nov 2026): it moves the
 *  pointer by how far a finger slides, never by where it lands. `scale`: device pixels per game
 *  pixel. `onTouch`: first contact (the HUD folds its tray away). `mouse`: a player's own mouse or
 *  trackpad, which plays over the picture alone (`surface`: PointerSurface) and does nothing beside it.
 *  `playing`: a finger is playing here, from its landing to the last lift (the HUD's keys take no other
 *  finger meanwhile, so a second finger is the game's, never a key's: 25 Dec 2026).
 *
 *  That is the trackpad, the standard. With Controls at Direct Touch (ControlsSetting; 25 Dec *  2026) and the `direct` hands with the `picture` (device pixels, in this layer's space), the fingers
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
               surface: @Composable BoxScope.() -> Unit) {
    val pad = remember(engine) { Trackpad(engine.nativeWidth, engine.nativeHeight).also { mouse.pad = it } }
    pad.scale = scale
    val reach = appToDevice(TouchFeel.AGAIN_REACH)
    // Direct Touch's hands know the picture and the speed before any finger (`-steps-live`'s touch: lines too).
    SideEffect { if (direct != null && picture != null) { direct.picture = picture; direct.scale = scale; direct.reach = reach } }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    // Haptics (Twin's mapping R12): a click a key's tap, a held button a firmer one, and while
    // pointing a tick each time the cursor crosses onto something the game names.
    fun feel(c: Int) { view.performHapticFeedback(c) }
    LaunchedEffect(engine) { engine.hover(pad.cursor.f) }      // mid-picture: sent before the engine runs, so dropped, as on iOS (held: docs/revamp/held.md)
    val hands = remember(engine) { Hands() }
    hands.playing = playing

    // While the cursor moves, read the game's sentence line a few times a second; a tick whenever it
    // lands on a new thing.
    fun watchHover() {
        hands.hover?.cancel()
        if (engine.supportsState) hands.hover = scope.launch {    // view-only: the hover tick, held and cancelled by the gesture
            var lastSentence = ""
            while (true) {
                delay(120)
                val s = engine.currentSentence()?.trim() ?: continue
                if (s != lastSentence) {
                    if (s.split(" ").size > 2) feel(HapticFeedbackConstants.CLOCK_TICK)   // "Walk to" alone is nothing
                    lastSentence = s
                }
            }
        }
    }

    /** The touch is over: every finger lifted (`cancelled` false), or the system took it (true:
     *  nothing is clicked, anything held is let go, Direct Touch's hands start clean). */
    fun finish(cancelled: Boolean, width: Float) {
        if (!pad.tracking) return                // a real mouse's click, or already over
        hands.hold?.cancel(); hands.hover?.cancel()
        hands.primary = null; hands.seen = emptySet()
        hands.playing(false)
        if (hands.direct) {                      // the rest of its lift is DirectPad's
            pad.end(System.currentTimeMillis())
            if (cancelled) direct?.cancel() else hands.directIDs.forEach { direct?.up(it) }
            hands.directIDs = emptySet(); hands.direct = false
            return
        }
        val lift = pad.end(System.currentTimeMillis())
        if (cancelled) { lift.held?.let { engine.press(it, false, lift.cursor.f) }; return }
        AppWork.launch("trackpad lift") {
            // Asked as the finger lifts, so the answer is about now (the coat may just have shut).
            val look = if (lift.held != null) 0 else engine.touchState()
            when (val a = pad.decide(lift, look, width)) {
                is Trackpad.Action.Release -> engine.press(a.button, false, a.at.f)
                is Trackpad.Action.Click -> { engine.click(a.button, a.at.f); feel(HapticFeedbackConstants.KEYBOARD_TAP) }
                is Trackpad.Action.Tap -> { engine.tap(a.at.f, look); feel(HapticFeedbackConstants.KEYBOARD_TAP) }   // a second tap soon after is the game's double-click
                is Trackpad.Action.PutAway -> { pad.restore(a.back); engine.hover(a.back.f); engine.grimPutAway() }
                Trackpad.Action.CloseCoat -> engine.skip()
                Trackpad.Action.Nothing -> {}
            }
        }
    }

    /** A Direct Touch begins: its hands told what the screen does for it. */
    fun startDirect(d: DirectPad, width: Float) {
        d.still = pad.coatOpen
        d.felt = { f -> feel(if (f == DirectFeel.Click) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.LONG_PRESS) }
        d.pointing = { watchHover() }
        d.coatTap = { at -> (pad.decide(Trackpad.Lift(false, 1, at, at, false, pad.cursor, pad.cursor, null), TouchState.COAT, width) as? Trackpad.Action.Click)
            ?.let { engine.click(it.button, it.at.f) } }
        // A slide with the coat open is the coat's swipe (up puts the thing back), and the flick that
        // puts Manny's thing away: the same in both ways to play.
        d.lifted = { t ->
            hands.hover?.cancel()
            if (t.dragged && engine.hasCoat) AppWork.launch("direct touch lift") {
                val look = engine.touchState()
                when (val a = pad.decide(Trackpad.Lift(true, 1, t.start, t.end, t.quick, pad.cursor, t.before, null), look, width)) {
                    is Trackpad.Action.PutAway -> { pad.restore(a.back); engine.hover(a.back.f); engine.grimPutAway() }
                    Trackpad.Action.CloseCoat -> engine.skip()
                    else -> {}
                }
            }
        }
    }

    DisposableLifecycle { hands.finish?.invoke(true) }     // the screen paused (a call, the shade, Recents): the touch is over

    Box(modifier.fillMaxSize().pointerHoverIcon(if (mouse.holding) noArrow() else PointerIcon.Default).pointerInput(engine) {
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
                    mouse.finger()
                    hands.primary = first.id
                    pad.begin(Trackpad.Pt(first.position.x, first.position.y), System.currentTimeMillis())
                    hands.playing(true)
                    onTouch()
                    // Grim's coat only (to keep the pointer still while it's open): no other game is asked as a finger lands.
                    if (engine.hasCoat) scope.launch { pad.coatOpen = engine.touchState() and TouchState.COAT != 0; direct?.still = pad.coatOpen }   // view-only: the pad's own coat flag
                    hands.direct = direct != null && picture != null && ControlsSetting.isDirect
                    if (hands.direct) { direct?.let { startDirect(it, width) }; hands.directIDs = emptySet() }
                    else hands.hold = scope.launch {      // view-only: the gesture's hold, held and cancelled by the gesture
                        delay(TouchFeel.HOLD_MS)
                        pad.holdDue()?.let { b -> engine.press(b, true, pad.cursor.f); feel(HapticFeedbackConstants.LONG_PRESS) }
                    }
                }
                pad.count(downs.size)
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
                when (pad.move(Trackpad.Pt(finger.position.x, finger.position.y))) {
                    Trackpad.Moved.StartedPointing -> {
                        if (pad.down == null) hands.hold?.cancel()
                        if (!pad.coatOpen) engine.hover(pad.cursor.f)
                        watchHover()
                    }
                    Trackpad.Moved.Pointer -> engine.hover(pad.cursor.f)
                    Trackpad.Moved.No -> {}
                }
            }
        }
    }, content = surface)
}

/** One play screen's touch as it goes, shared by the pointer loop and the screen's pause (which ends it). */
private class Hands {
    var hold: Job? = null
    var hover: Job? = null
    var primary: PointerId? = null
    /** The fingers in this touch's last change: a change with none of them is a new touch. */
    var seen: Set<PointerId> = emptySet()
    /** This touch is Direct Touch's (decided as it lands), and its fingers told to DirectPad. */
    var direct = false
    var directIDs: Set<PointerId> = emptySet()
    var playing: (Boolean) -> Unit = {}
    /** The loop's own end of a touch, for the screen's pause to call. */
    var finish: ((Boolean) -> Unit)? = null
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
