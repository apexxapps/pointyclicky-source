// Twin: PointerSurface.swift (EngineMouse has no twin: the hosted engine here hears nothing but what we send)
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.services.AppLog
import android.graphics.PointF
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.play.Trackpad.Pt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** What a real mouse over the picture does to the game, as pure rules (JUnit: PointerSurfaceTest).
 *  The game's cursor goes where the pointer is; the left and right buttons are the game's, one at a
 *  time (as iOS's), each half sent as it happens; off the picture the game's cursor goes, so there's
 *  never two. `minHold`: the least a click holds the button down, in ms (ScummVMEngine.tapHold): a
 *  quick click on a real mouse can be shorter than a game polls. */
class MouseRules(private val width: Int, private val height: Int, private val minHold: Long) {
    sealed class Act {
        data class Hover(val at: Pt) : Act()
        data class Press(val button: PointerButton, val at: Pt) : Act()
        /** Let go, `after` ms from now. */
        data class Release(val button: PointerButton, val at: Pt, val after: Long) : Act()
        /** The game's cursor hidden (the pointer is off the picture) or back. */
        data class Away(val away: Boolean) : Act()
    }

    private class Held(val button: PointerButton, val since: Long, val byKey: Boolean)
    private var held: Held? = null
    /** Every button has been up since the last press: only then does one go down again. */
    private var armed = true
    /** The pointer is over the picture (the last word on it: a finger's touch takes it back). */
    var over = false; private set
    /** The game's cursor is hidden for the pointer's being elsewhere. */
    var away = false; private set
    /** Where the pointer last was over the picture, in game pixels. */
    var at = Pt(width / 2f, height / 2f); private set
    /** The button the mouse is holding down. */
    val holding: PointerButton? get() = held?.button

    /** A point in the picture (`w` × `h` on screen), in the game's pixels, never past its edges. */
    fun game(p: Pt, w: Float, h: Float): Pt =
        if (w <= 0 || h <= 0) at
        else Pt((p.x / w * width).coerceIn(0f, width - 1f), (p.y / h * height).coerceIn(0f, height - 1f))

    /** The mouse moved, or a button did: where it is, whether that's over the picture, and which
     *  buttons are down. `fresh`: the first button of a press has just gone down. */
    fun event(p: Pt, inside: Boolean, left: Boolean, right: Boolean, fresh: Boolean, now: Long): List<Act> = buildList {
        val any = left || right
        if (fresh || !any) armed = true
        val h = held
        if (h != null) {
            at = p; add(Act.Hover(p))                        // a drag
            if (!h.byKey && !(if (h.button == PointerButton.Right) right else left)) { letGo(now); if (any) armed = false }
        }
        if (held == null) when {
            inside -> {
                over = true
                if (h == null) { at = p; add(Act.Hover(p)) }
                show(true)
                if (any && armed) press(if (right) PointerButton.Right else PointerButton.Left, now, byKey = false)
            }
            over || h != null -> { over = false; show(false) }
        }
    }

    /** Back, sent by a mouse: how some phones say its right button (true: it was the game's). */
    fun back(down: Boolean, now: Long): List<Act>? {
        val h = held
        if (!down) return if (h?.byKey == true) buildList { letGo(now) } else if (h != null || over) emptyList() else null
        if (h != null) return emptyList()                    // the same click, already heard as a button
        return if (over) buildList { press(PointerButton.Right, now, byKey = true) } else null
    }

    /** The mouse stops playing (a menu opens, the app leaves the front, play ends): nothing stays
     *  held, and the game's cursor goes with the pointer. */
    fun leave(now: Long): List<Act> = buildList {
        letGo(now)
        if (over) { over = false; show(false) }
    }

    /** A finger takes over: nothing stays held, and the game's cursor is back for it. */
    fun finger(now: Long): List<Act> = buildList {
        letGo(now)
        over = false; show(true)
    }

    private fun MutableList<Act>.press(b: PointerButton, now: Long, byKey: Boolean) {
        held = Held(b, now, byKey); armed = false
        add(Act.Press(b, at))
    }
    private fun MutableList<Act>.letGo(now: Long) {
        val h = held ?: return
        held = null; armed = false
        add(Act.Release(h.button, at, maxOf(0, minHold - (now - h.since))))
    }
    private fun MutableList<Act>.show(shown: Boolean) {
        if (away == !shown) return
        away = !shown; add(Act.Away(away))
    }
}

/** The mouse of one play screen: the rules above, told what the Activity and the picture hear, and
 *  their answers sent to the game. The one writer of whether the game's cursor is kept off the screen
 *  (a mouse off the picture; a fight, where every touch is the keypad's); otherwise it shows or not
 *  as the game has it (pt_cursor.h). */
class PlayMouse(private val engine: GameEngine, val minHold: Long) {
    private val rules = MouseRules(engine.nativeWidth, engine.nativeHeight, minHold)
    /** The trackpad, whose cursor is the same one: a finger carries on from where the mouse left it. */
    var pad: Trackpad? = null
    /** The game's cursor, in game pixels: the trackpad's (a finger's and a mouse's alike), mid-picture
     *  before the trackpad is up. Direct Touch moves the same one (DirectPad). */
    var cursor: Pt
        get() = pad?.cursor ?: Pt(engine.nativeWidth / 2f, engine.nativeHeight / 2f)
        set(v) { pad?.restore(v) }
    /** The touch now being delivered comes from a mouse or a trackpad, whatever tool it names itself
     *  (a trackpad's two-finger scroll is a finger's touch to Android). Set before the screen hears it. */
    var speaking = false; private set
    /** A button is held: a drag out of the picture shows no arrow till it lets go, the game's cursor
     *  still the only one (as an iPad's pointer keeps its look through a drag). */
    var holding by mutableStateOf(false); private set
    var fighting = false; set(on) { field = on; hide() }
    /** A quick click's button, still to be let go (`minHold`): till then the pointer's moves wait, so
     *  the click ends where it was made and the cursor goes on from there, never back to it. */
    private var letGo: (() -> Unit)? = null
    private var letGoSoon: Job? = null

    fun hears(e: MotionEvent) { speaking = e.isFromSource(InputDevice.SOURCE_MOUSE) }

    /** Back from a mouse, over the picture, is its right button: true when it was taken. Not over it,
     *  it's Android's Back, which never leaves the game either (PlayView's BackHandler). */
    fun back(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_BACK || !e.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount > 0) return rules.over
        return rules.back(e.action == KeyEvent.ACTION_DOWN, now())?.let { act(it); true } ?: false
    }

    fun event(p: Pt, w: Float, h: Float, inside: Boolean, left: Boolean, right: Boolean, fresh: Boolean) =
        act(rules.event(rules.game(p, w, h), inside, left, right, fresh, now()))
    fun leave() = act(rules.leave(now()))

    /** `mouse:in:160/100:left` (`-steps-live`; dev only, DevArgs is empty in a release): the pointer over
     *  the picture there, left held; with no button named, none is held; `out`: beside the picture. What
     *  PointerSurface tells for a real one (iOS's PlayMouse.step). */
    fun step(line: String) {
        val p = line.split(":")
        val v = p.getOrNull(2)?.split("/")?.mapNotNull { it.toFloatOrNull() } ?: emptyList()
        if (v.size != 2) { AppLog.note("pointer", "mouse step: ? $line"); return }
        val b = p.getOrNull(3) ?: ""
        act(rules.event(Pt(v[0], v[1]), p[1] == "in", b == "left", b == "right", fresh = b.isNotEmpty() && rules.holding == null, now()))
    }
    fun finger() = act(rules.finger(now()))

    private fun now() = android.os.SystemClock.uptimeMillis()

    /** `-pointer-log`. */
    private fun log(what: () -> String) { if (DevArgs.has("-pointer-log")) AppLog.note("pointer", what()) }

    /** The button held now (MouseRules.holding): a drag that names no button keeps it. */
    val button: PointerButton? get() = rules.holding

    /** The game in play: whether its cursor is kept off the screen, said once whatever was said
     *  before (the bridge forgets each session's hiding as it ends: pt::cursorSessionEnded). */
    fun boot() = hide()

    private fun hide() = engine.setCursorHidden(fighting || rules.away)

    private fun act(acts: List<MouseRules.Act>) {
        for (a in acts) {
            log { a.toString() }
            when (a) {
                is MouseRules.Act.Hover -> { pad?.restore(a.at); if (letGo == null) engine.hover(a.at.f) }
                is MouseRules.Act.Press -> {
                    letGo?.let { letGoSoon?.cancel(); it() }          // the click before, first
                    holding = true; engine.press(a.button, true, a.at.f)
                }
                is MouseRules.Act.Release -> {
                    holding = false
                    val up: () -> Unit = {
                        letGo = null
                        log { "let go at ${a.at}, the cursor on to ${pad?.cursor}" }
                        engine.press(a.button, false, a.at.f)
                        pad?.cursor?.let { if (it != a.at) engine.hover(it.f) }
                    }
                    letGo = up
                    if (a.after == 0L) up() else letGoSoon = AppWork.launch("a mouse button's release") { delay(a.after); up() }
                }
                is MouseRules.Act.Away -> hide()
            }
        }
    }

    private val Pt.f: PointF get() = PointF(x, y)
}

/** A real pointer over the game (a player's own mouse or trackpad, Bluetooth or USB): the game's own
 *  cursor goes where it is, its left and right buttons are the game's (21 Dec 2026: "if we're
 *  going to support it, let's support it properly"). The same two-button mouse as the on-screen
 *  trackpad (TouchLayer), held in the hand; Android's arrow is hidden over the picture, so there's one
 *  cursor, the game's. Lies over the picture alone, inside the TouchLayer (Compose gives an event to
 *  one sibling only), and takes only the mouse: a finger goes on to the trackpad round it. The wheel
 *  does nothing, as on an iPad. There only while a mouse may play: a menu, a panel or the type box
 *  opening takes it away, and with it whatever was held. */
@Composable
fun PointerSurface(mouse: PlayMouse, modifier: Modifier = Modifier) {
    DisposableEffect(mouse) { onDispose { mouse.leave() } }
    Box(modifier.pointerHoverIcon(noArrow()).pointerInput(mouse) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val c = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                event.changes.forEach { it.consume() }
                if (event.type == PointerEventType.Scroll) continue
                val inside = event.type != PointerEventType.Exit &&
                    c.position.x >= 0 && c.position.y >= 0 && c.position.x < size.width && c.position.y < size.height
                // A drag that names no button is still the one it began with; a press, the left (iOS's `told`).
                val silent = c.pressed && event.buttons == PointerButtons()
                val was = mouse.button
                val right = c.pressed && (event.buttons.isSecondaryPressed || silent && was == PointerButton.Right)
                val left = c.pressed && (event.buttons.isPrimaryPressed || silent && was != PointerButton.Right)
                mouse.event(Pt(c.position.x, c.position.y), size.width.toFloat(), size.height.toFloat(), inside, left, right,
                    fresh = c.pressed && !c.previousPressed)
            }
        }
    })
}

/** No arrow: the game's own cursor is the pointer. */
@Composable
internal fun noArrow(): PointerIcon {
    val context = LocalContext.current
    return remember(context) { PointerIcon(android.view.PointerIcon.getSystemIcon(context, android.view.PointerIcon.TYPE_NULL)) }
}
