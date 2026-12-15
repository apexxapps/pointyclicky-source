// Twin: FightPad.swift
package app.apexx.pointyclicky.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.IntOffset
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.PIXEL_STEPS_TOP
import app.apexx.pointyclicky.services.Prefs
import kotlinx.coroutines.launch

/** Fist fights (13 Dec 2026; wireframe 40). Last Crusade and Fate of Atlantis fight on the
 *  numeric keypad: the left column steps back, the middle blocks, the right punches; the top row is
 *  high, the middle the body, the bottom low (the game swaps the sides when Indy is on the right;
 *  the keys never move). A Fight key beside Type in their Actions turns fight mode on and off. */
object Fight {
    /** The games that fight on the keypad (ScummVM ids). */
    val GAMES = setOf("indy3", "atlantis")
    /** The keypad, top row first. */
    val KEYS = listOf(7, 8, 9, 4, 5, 6, 1, 2, 3)
    /** What a key sends: ScummVM's keypad keycode (KEYCODE_KP0 is 256) and its digit, which both
     *  games read (Fate of Atlantis remaps the digits itself). */
    fun keycode(k: Int) = 256 + k
    fun ascii(k: Int) = '0'.code + k
    /** Over the game, how strongly the keys show while fight mode is on, by the player's level
     *  (FightKeysLevel, OFF ■■■ FULL beside the game): OFF hides them (the flash still answers a tap). */
    val LEVELS = listOf(0f, 0.1f, 0.18f, 0.3f, 0.5f)
    const val LEVEL_KEY = "fightKeysLevel"
    const val LEVEL_STANDARD = 2
    /** The player's level, remembered for every fight. In `prefs.xml` (moves to a new phone, as
     *  iOS's backup carries the `@AppStorage` key), watched through a snapshot counter, as
     *  BackdropSetting.glow (Twin's mapping: SharedPreferences tells no composable it changed). */
    var level: Int
        get() = seen.let { (Prefs.int(LEVEL_KEY) ?: LEVEL_STANDARD).coerceIn(0, PIXEL_STEPS_TOP) }
        set(v) { Prefs.set(LEVEL_KEY, v); seen++ }
    private var seen by mutableIntStateOf(0)
    /** The keys' strength over the game at the player's level. */
    val faint: Float get() = LEVELS[level.coerceIn(0, LEVELS.size - 1)]
    /** A tapped key's flash over that: a light confirmation, gone in `FLASH_FADE` milliseconds. */
    const val FLASH = 0.45f
    const val FLASH_FADE = 350
    // The words (through the copy editor with the wireframe's, 13 Dec 2026).
    const val WORD = "Fight"
    const val LEVEL_WORD = "Fight keys"
    /** What TalkBack says for the keys; Settings › Controls explains them (content/controls.json, "fight"). */
    const val KEYS_LABEL = "Hold a square to fight"
}

/** The nine keys of the keypad as play keys, one component: over the game's picture they show
 *  faintly, ethereal, while fight mode is on (`solid` false; the Adventure Deck's solid keys are a
 *  big screen's). A tap pushes its key down and gives it a light flash and a haptic tick, not in your
 *  face; holding a key holds it in the game; sliding to another lets the first go. The whole surface
 *  takes the touch, and the touch's place says which key. */
@Composable
fun FightPad(modifier: Modifier = Modifier, solid: Boolean = false, faint: Float = Fight.LEVELS[Fight.LEVEL_STANDARD], press: (key: Int, down: Boolean) -> Unit) {
    val theme = LocalTheme.current
    val view = LocalView.current
    val density = LocalDensity.current
    var held by remember { mutableStateOf<Int?>(null) }
    // The key flashing, and how brightly (Fight.FLASH, fading to 0).
    var flashed by remember { mutableStateOf<Int?>(null) }
    val glow = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()   // view-only: the flash's fade, this view's own drawing
    val send by rememberUpdatedState(press)
    BoxWithConstraints(
        modifier
            .clearAndSetSemantics { contentDescription = Fight.KEYS_LABEL }
            .pointerInput(Unit) {
                val w = size.width / 3f; val h = size.height / 3f
                fun at(p: Offset) = Fight.KEYS[(p.y / h).toInt().coerceIn(0, 2) * 3 + (p.x / w).toInt().coerceIn(0, 2)]
                fun take(k: Int) {
                    if (k == held) return
                    held?.let { send(it, false) }
                    held = k
                    send(k, true)
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    flashed = k
                    scope.launch { glow.snapTo(Fight.FLASH); glow.animateTo(0f, tween(Fight.FLASH_FADE, easing = EaseOut)) }
                }
                awaitEachGesture {
                    val first = awaitFirstDown()
                    try {
                        take(at(first.position)); first.consume()
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == first.id } ?: break
                            if (!c.pressed) break
                            take(at(c.position)); c.consume()
                        }
                    } finally {
                        // Let go (or the pad gone mid-hold): the key comes up in the game too.
                        held?.let { send(it, false) }
                        held = null
                    }
                }
            },
    ) {
        val w = constraints.maxWidth / 3; val h = constraints.maxHeight / 3
        val cell = with(density) { Modifier.size(w.toDp(), h.toDp()) }
        for ((i, k) in Fight.KEYS.withIndex()) {
            Box(cell.offset { IntOffset((i % 3) * w, (i / 3) * h) }.padding(ui(Space.row))) {
                PixelKeyFace(held == k, Modifier.fillMaxSize().alpha(if (solid) 1f else faint), fill = theme.raised, shadow = theme.edgeDark, fills = true) {
                    PixelIcon("pad-$k", color = theme.cream)
                }
                // The flash: the key's face in the game's accent, light and brief.
                PixelKeyFace(held == k, Modifier.fillMaxSize().alpha(if (flashed == k) glow.value else 0f), fill = theme.amber, fills = true) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {}
                }
            }
        }
    }
}

/** Fight mode's level beside the game (13 Dec 2026): how strongly the nine keys show, in the
 *  column between Actions and Hint, the stepped control standing upright (OFF ■■■ FULL), to turn down
 *  or up mid-fight. Remembered for every fight. */
@Composable
fun FightKeysLevel(modifier: Modifier = Modifier) {
    Box(modifier) {
        PixelSteps(SoundWords.OFF, SoundWords.FULL, Fight.level, label = Fight.LEVEL_WORD, upright = true) { Fight.level = it }
    }
}
