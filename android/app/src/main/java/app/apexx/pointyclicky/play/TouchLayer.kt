// Twin: TouchLayer.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.app.AppWork
import android.graphics.PointF
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
        if (!moved && travelled > 2 * scale) { moved = true; began = true }     // two game pixels: pointing, not a tap
        if (moved && !coatOpen) {
            cursor = clamp(Pt(cursor.x + dx / scale, cursor.y + dy / scale))
            return if (began) Moved.StartedPointing else Moved.Pointer
        }
        return if (began) Moved.StartedPointing else Moved.No
    }

    /** 0.4 s after the touch began: still and nothing held, so a button goes down (the right one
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
        val lift = Lift(moved, fingers, start, last, now - startedAt < 300, Pt(cursor.x, cursor.y), cursorAtStart, down)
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

    companion object { const val HOLD_MS = 400L }
}

/** The trackpad over the whole play screen, glow and all (14 Nov 2026): it moves the
 *  pointer by how far a finger slides, never by where it lands. `scale`: device pixels per game
 *  pixel. `onTouch`: first contact (the HUD folds its tray away). `mouse`: a player's own mouse or
 *  trackpad, which plays over the picture alone (`surface`: PointerSurface) and does nothing beside it. */
@Composable
fun TouchLayer(engine: GameEngine, scale: Float, mouse: PlayMouse, modifier: Modifier = Modifier, onTouch: () -> Unit = {},
               surface: @Composable BoxScope.() -> Unit) {
    val pad = remember(engine) { Trackpad(engine.nativeWidth, engine.nativeHeight).also { mouse.pad = it } }
    pad.scale = scale
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    // Haptics (Twin's mapping R12): a click a key's tap, a held button a firmer one, and while
    // pointing a tick each time the cursor crosses onto something the game names.
    fun feel(c: Int) { view.performHapticFeedback(c) }
    LaunchedEffect(engine) { engine.hover(pad.cursor.f) }      // mid-picture: sent before the engine runs, so dropped, as on iOS (held: docs/revamp/held.md)

    Box(modifier.fillMaxSize().pointerHoverIcon(if (mouse.holding) noArrow() else PointerIcon.Default).pointerInput(engine) {
        awaitPointerEventScope {
            var hold: Job? = null
            var hover: Job? = null
            var primary: PointerId? = null
            while (true) {
                val event = awaitPointerEvent()
                val downs = event.changes.filter { it.pressed }
                event.changes.forEach { it.consume() }
                // A mouse's: PointerSurface's over the picture; beside it only the tray folds. Never
                // the finger's: a mouse nudged while a finger steers isn't its lift.
                if (mouse.speaking) { if (event.type == PointerEventType.Press) onTouch(); continue }
                if (!pad.tracking) {
                    val first = downs.firstOrNull() ?: continue
                    mouse.finger()
                    primary = first.id
                    pad.begin(Trackpad.Pt(first.position.x, first.position.y), System.currentTimeMillis())
                    onTouch()
                    // Grim's coat only (to keep the pointer still while it's open): no other game is asked as a finger lands.
                    if (engine.hasCoat) scope.launch { pad.coatOpen = engine.touchState() and TouchState.COAT != 0 }   // view-only: the pad's own coat flag
                    hold = scope.launch {      // view-only: the gesture's hold, held and cancelled by the gesture
                        delay(Trackpad.HOLD_MS)
                        pad.holdDue()?.let { b -> engine.press(b, true, pad.cursor.f); feel(HapticFeedbackConstants.LONG_PRESS) }
                    }
                }
                pad.count(downs.size)
                if (downs.isEmpty()) {
                    hold?.cancel(); hover?.cancel()
                    val lift = pad.end(System.currentTimeMillis())
                    val width = size.width.toFloat()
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
                    primary = null
                    continue
                }
                // The first finger steers; if it lifts, whichever is left takes over.
                val finger = downs.firstOrNull { it.id == primary } ?: downs.first()
                if (finger.id != primary) { primary = finger.id; pad.handOver(Trackpad.Pt(finger.position.x, finger.position.y)); continue }
                when (pad.move(Trackpad.Pt(finger.position.x, finger.position.y))) {
                    Trackpad.Moved.StartedPointing -> {
                        if (pad.down == null) hold?.cancel()
                        if (!pad.coatOpen) engine.hover(pad.cursor.f)
                        hover?.cancel()
                        // While the cursor moves, read the game's sentence line a few times a
                        // second; a tick whenever it lands on a new thing.
                        if (engine.supportsState) hover = scope.launch {    // view-only: the hover tick, held and cancelled by the gesture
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
                    Trackpad.Moved.Pointer -> engine.hover(pad.cursor.f)
                    Trackpad.Moved.No -> {}
                }
            }
        }
    }, content = surface)
}

private val Trackpad.Pt.f: PointF get() = PointF(x, y)
