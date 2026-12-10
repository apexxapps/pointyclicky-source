// Twin: PlayChrome.swift (HUDButton; SaveThumb is in SaveCard.kt), RevealRow.swift, FramedPlay.swift (PlayButton, PlayButtons alone: the framed chrome is a big screen's, DECISIONS.md Q1)
package app.apexx.pointyclicky.components

import androidx.compose.ui.layout.layout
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
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.design.pixelOutline
import app.apexx.pointyclicky.services.Sfx

// The chrome drawn over a running game: the corner buttons. Everything here is at the app's pixel,
// which is the VGA game's own, so a button beside Guybrush is drawn at his pixel.

/** A corner button that belongs to the game, not to us: dark glass, a one-pixel edge in the
 *  game's own colour, an optional one-word label. Drawn small to keep off the picture; touched as
 *  a little more (`TOUCH`, iOS's 7 points round it), which takes no room in the layout. */
@Composable
fun HUDButton(icon: String, tint: Color, modifier: Modifier = Modifier, label: String? = null, active: Boolean = false,
              spoken: String? = null, action: () -> Unit) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = if (active) tint else Palette.black.copy(alpha = if (pressed) 0.7f else 0.45f)
    val edge = tint.copy(alpha = if (active) 1f else 0.55f)
    Box(
        modifier
            // The touch's margin takes no room (iOS's `contentShape` inset: Twin's mapping): the button
            // is laid out at its drawn size, so a tray's rows stand a row's space apart, as iOS's.
            .layout { m, c ->
                val t = (TOUCH * px).roundToInt()
                val p = m.measure(c)
                layout(p.width - t - t, p.height - t - t) { p.place(-t, -t) }
            }
            .clickable(source, null, role = Role.Button) { Sfx.play(Sfx.Tap); action() }
            .semantics { contentDescription = label ?: spoken ?: icon }
            .padding(ui(TOUCH)),
    ) {
        PixelVStack(Modifier.offset(y = if (pressed) ui(1f) else ui(0f)), spacing = Space.line) {
            Box(Modifier.drawBehind { val shape = NotchedRect.path(size, px); pixelFill(shape, fill); pixelOutline(shape, edge, px) }.padding(ui(Space.header))) {
                PixelIcon(icon, color = if (active) theme.ink else theme.cream)
            }
            if (label != null) GlassLabel(label)
        }
    }
}

/** A play button (PlayView.playButtons) worn as the phone's: its icon alone, lit as it says (or
 *  `active`: the blinking bulb's beat), spoken as it says. */
@Composable
fun HUDButton(button: PlayButton, tint: Color, modifier: Modifier = Modifier, active: Boolean? = null) =
    HUDButton(button.icon, tint, modifier, active = active ?: button.active, spoken = button.spoken ?: button.label, action = button.action)

/** One of play's buttons: what it shows, what it's called, what it does (FramedPlay.swift's
 *  PlayButton; the phone wears it as a HUDButton). */
class PlayButton(
    val icon: String,
    val label: String,
    /** Lit in the game's accent (the open tray's close). */
    val active: Boolean = false,
    /** Lit and blinking slowly, like a cursor (the bulb when you seem stuck; steady with motion off). */
    val blink: Boolean = false,
    /** Said out loud, when it's more than the label. */
    val spoken: String? = null,
    val action: () -> Unit,
)

/** Play's buttons, as PlayView.playButtons lists them once (FramedPlay.swift's PlayButtons). */
class PlayButtons(
    val menu: PlayButton,
    val controls: PlayButton?,
    val type: PlayButton,
    val actions: PlayButton,
    val hint: PlayButton?,
    /** The actions' tray: Quicksave, Quickload, Skip, where the game has them. */
    val tray: List<PlayButton>,
)
/** The touch's margin round a HUD button, in pixels (iOS's 7 points, at 2 points a pixel). */
private const val TOUCH = 3f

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
