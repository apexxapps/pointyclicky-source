// Twin: FramedPlay.swift (PlayButton, PlayButtons, PlayKey, ActionsRow: the phone's; the framed chrome is a big screen's, DECISIONS.md Q1), RevealRow.swift (PlayChrome.swift's SaveThumb is in SaveCard.kt)
package app.apexx.pointyclicky.components

import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelRoundRect
import app.apexx.pointyclicky.design.PlayRules
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pixels
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.NotchedRect
import app.apexx.pointyclicky.design.Palette
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.uiScanlines
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.design.pixelOutline
import app.apexx.pointyclicky.services.Sfx

// The chrome drawn over a running game: play's keys. Everything here is at the app's pixel, which
// is the VGA game's own, so a key beside Guybrush is drawn at his pixel.

/** One of play's buttons: what it shows, what it's called, what it does (FramedPlay.swift's
 *  PlayButton). */
class PlayButton(
    val icon: String,
    val label: String,
    /** Lit in the game's accent while what it opens is open. */
    val active: Boolean = false,
    /** Said out loud, when it's more than the label. */
    val spoken: String? = null,
    val action: () -> Unit,
)

/** Play's buttons, as PlayView.playButtons lists them once (FramedPlay.swift's PlayButtons). */
class PlayButtons(
    val menu: PlayButton,
    /** The cog: the in-game Settings (InGameSettings), in the Controls button's old place. */
    val settings: PlayButton,
    val type: PlayButton,
    val actions: PlayButton,
    val hint: PlayButton?,
    /** Fight mode, in the games that fight on the keypad (Fight.GAMES): beside Type in Actions. */
    val fight: PlayButton?,
    /** The actions' tray: Quicksave, Quickload, Skip, where the game has them. */
    val tray: List<PlayButton>,
) {
    /** The Actions row as it opens: the tray, Type, and Fight where the game has it. */
    val row: List<PlayButton> get() = tray + type + listOfNotNull(fight)
}

/** A play button as the wireframe draws it (FramedPlay.swift's PlayKey): a raised key, its icon, its
 *  name under it, or at its left (`nameLeading`: a phone's Actions column), or none (`named` false: a
 *  phone's corners; 13 Dec 2026), its name still spoken. The key and its name are one button
 *  (one tap path, touched as `Space.panel` more all round, which takes no room in the layout: Twin's
 *  mapping); only the key goes down. `marked`: UI over the picture (`uiScanlines`); not in the
 *  Actions row, whose bubble marks it. */
/** A finger is playing the game (PlayView, from TouchLayer's `playing`): the play keys take no touch
 *  meanwhile, so a second finger is the game's, never a key's (iOS's `.allowsHitTesting(!fingerDown)`
 *  on the HUD; 25 Dec 2026). Compose gives a pointer to the first thing that takes it, so a key
 *  takes nothing while it's held, and the touch reaches the TouchLayer under it. */
val LocalHudHeld = compositionLocalOf { false }

@Composable
fun PlayKey(button: PlayButton, modifier: Modifier = Modifier, named: Boolean = true, nameLeading: Boolean = false, marked: Boolean = true) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val held = LocalHudHeld.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    KeyFeel(pressed)
    val key = @Composable {
        PixelKeyFace(pressed, fill = if (button.active) theme.amber else theme.raised, shadow = theme.edgeDark) {
            Box(Modifier.pixels(Wide.playKey, Wide.playKey), contentAlignment = Alignment.Center) {
                PixelIcon(button.icon, color = if (button.active) theme.ink else theme.cream)
            }
        }
    }
    val name = @Composable {
        Box(Modifier.pixels(height = Wide.playLabel), contentAlignment = if (nameLeading) Alignment.CenterStart else Alignment.TopCenter) {
            PixelText(button.label, face = PixelFace.Small, color = theme.cream, maxLines = 1, softWrap = false)
        }
    }
    Box(
        modifier
            .uiScanlines(marked)
            .layout { m, c ->
                val t = (Space.panel * px).roundToInt()
                val p = m.measure(c)
                layout(p.width - t - t, p.height - t - t) { p.place(-t, -t) }
            }
            // No touch of its own while a finger plays the game (LocalHudHeld): with nothing to take it here,
            // a second finger goes on to the play screen's TouchLayer, the game's.
            .then(if (held) Modifier else Modifier.clickable(source, null, role = Role.Button) { Sfx.play(Sfx.Tap); button.action() })
            .clearAndSetSemantics { contentDescription = button.spoken ?: button.label; role = Role.Button }
            .padding(ui(Space.panel)),
    ) {
        if (named && nameLeading) PixelHStack(spacing = Space.gap) { name(); key() }
        else PixelVStack(spacing = Space.row) { key(); if (named) name() }
    }
}

/** The Actions row (PlayRules G8; FramedPlay.swift's ActionsRow), a phone's: its play buttons down
 *  from the Actions key where the column clears its Hint key (`downBeside`, PlayRules.actionsDown),
 *  else running left from it, level with it; on a flat bubble that wraps them and Actions, PAD round
 *  them; every key named (under it across, all on one pitch, the widest name and `actionsGap`; at
 *  its left down, PAD apart). `pictureHeight`: the picture's, in device pixels, that the corner keys
 *  stand within. Drawn behind the Actions key, its place Actions' own (a stand-in the
 *  key's size): give it the Actions key's top right corner (`anchor`), and it takes no room of its
 *  own. `open` 0 to 1 slides each key out from under Actions as the bubble grows, the row fading
 *  with it; touched and spoken only once open. */
@Composable
fun ActionsRow(keys: List<PlayButton>, under: PlayButton, open: Float, pictureHeight: Float, modifier: Modifier = Modifier) {
    val px = LocalPx.current; val theme = LocalTheme.current
    // From the Actions key's top to the Hint key's: the picture less the corners' margins and a key.
    val room = pictureHeight / px - 2 * Space.hud - (Wide.playKey + Space.line)
    val down = PlayRules.actionsDown(keys.size + 1, room)
    val gap = px * (if (down) PlayRules.pad else PlayRules.actionsGap)
    val pad = px * PlayRules.pad
    Layout(
        content = {
            // The row is UI over the picture, marked once (STYLE.md, "Scanlines"): by its bubble, which wraps
            // every key and grows with them, and only while it shows; its keys mark nothing.
            Box(Modifier.uiScanlines(open > 0f).drawBehind { pixelFill(PixelRoundRect.path(size, PlayRules.actionsCorner, px), theme.edgeDark.copy(alpha = PlayRules.actionsShade)) })
            // Actions' stand-in, unnamed as its corner key is; the keys named, under them across, at their left down.
            if (down) Box(Modifier.alpha(0f).clearAndSetSemantics {}) { PlayKey(under, named = false, marked = false) }
            for (k in keys) PlayKey(k, nameLeading = down, marked = false)
            if (!down) Box(Modifier.alpha(0f).clearAndSetSemantics {}) { PlayKey(under, named = false, marked = false) }
        },
        modifier = modifier
            .alpha(open)
            // Untouched and unspoken until open (iOS's allowsHitTesting and accessibilityHidden): every
            // touch on the way out or back is taken before the keys see it.
            .then(if (open < 1f) Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
            } else Modifier),
    ) { measurables, _ ->
        val places = measurables.drop(1).map { it.measure(Constraints()) }
        val sizes = places.map { IntSize(it.width, it.height) }
        val w: Float; val h: Float
        if (down) {
            w = (sizes.maxOfOrNull { it.width } ?: 0) + 2 * pad
            h = sizes.sumOf { it.height } + gap * maxOf(sizes.size - 1, 0) + 2 * pad
        } else {
            val last = sizes.last()
            val slot = sizes.dropLast(1).maxOfOrNull { it.width }?.toFloat() ?: last.width.toFloat()
            val n = sizes.size - 1
            w = n * (slot + gap) + slot / 2 + last.width / 2f + 2 * pad
            h = (sizes.maxOfOrNull { it.height } ?: 0) + 2 * pad
        }
        val width = w.roundToInt(); val height = h.roundToInt()
        // Where each key goes, and the bubble round them all.
        val at = ArrayList<IntOffset>()
        val bubble: IntRect
        if (down) {
            val right = width - pad; val home = pad
            var y = home; var foot = home; var wide = 0f
            for (sz in sizes) {
                val top = home + (y - home) * open
                foot = maxOf(foot, top + sz.height); wide = maxOf(wide, sz.width.toFloat())
                at += IntOffset((right - sz.width).roundToInt(), top.roundToInt())
                y += sz.height + gap
            }
            val first = sizes.firstOrNull()?.width?.toFloat() ?: 0f
            val lead = right - first - (wide - first) * open
            bubble = IntRect((lead - pad).roundToInt(), 0, width, (foot + pad).roundToInt())
        } else {
            val last = sizes.last()
            val home = width - pad - last.width / 2f       // Actions' centre
            val slot = sizes.dropLast(1).maxOfOrNull { it.width }?.toFloat() ?: last.width.toFloat()
            val pitch = slot + gap; val n = sizes.size - 1
            var left = home - last.width / 2f
            for ((i, sz) in sizes.withIndex()) {
                val centre = home - (n - i) * pitch * open
                left = minOf(left, centre - (if (i == n) sz.width.toFloat() else slot) / 2)
                at += IntOffset((centre - sz.width / 2f).roundToInt(), pad.roundToInt())
            }
            bubble = IntRect((left - pad).roundToInt(), 0, width, height)
        }
        val shell = measurables[0].measure(Constraints.fixed(bubble.width, bubble.height))
        layout(width, height) {
            shell.place(bubble.left, bubble.top)
            places.forEachIndexed { i, p -> p.place(at[i]) }
        }
    }
}

/** Anchors what it's put on by its top right corner to the top right of the place it's given, moved
 *  by (`dx`, `dy`) app pixels, and takes no room: the Actions row behind its key (iOS's
 *  `.background(alignment: .topTrailing)` with `.fixedSize()` and an offset). */
@Composable
fun Modifier.hangFromTopEnd(dx: Float, dy: Float): Modifier {
    val px = LocalPx.current
    return layout { m, _ ->
    val p = m.measure(Constraints())
        layout(0, 0) { p.place((-p.width + dx * px).roundToInt(), (dy * px).roundToInt()) }
    }
}

/** One closed step of a step-by-step reveal (the hint sheet's rungs, 13 Nov 2026): its
 *  numbered name and one small line on what it gives. The whole row is the button. Only the next
 *  step can be opened; the ones after it sit quieter, flat and dim, until they're reached. */
@Composable
fun RevealRow(label: String, caption: String, reachable: Boolean, spoken: String? = null, open: () -> Unit) {
    val theme = LocalTheme.current
    PixelKey(
        Modifier.fillMaxWidth().semantics { contentDescription = spoken ?: caption },
        fill = if (reachable) theme.raised else theme.panel,
        light = if (reachable) null else theme.raised, dark = if (reachable) null else theme.raised,
        shadow = if (reachable) theme.edgeDark else null, fullWidth = true, enabled = reachable,
        onClick = { Sfx.play(Sfx.Tap); open() },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = ui(Space.header), vertical = ui(Space.row)),
            Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(ui(Space.tight))) {
                PixelText(label, face = PixelFace.Small, color = if (reachable) theme.amber else theme.dim)
                PixelText(caption, face = PixelFace.Small, color = if (reachable) theme.muted else theme.dim)
            }
            PixelIcon("plus", color = if (reachable) theme.amber else theme.dim)
        }
    }
}

/** The game's picture is sized in device pixels, not the app's (PixelScale.fill: as big as the
 *  screen allows, whatever the game's resolution). The one place play sizes by the device. */
@Composable
fun Modifier.devicePixels(width: Float, height: Float): Modifier =
    with(LocalDensity.current) { size(width.toDp(), height.toDp()) }
