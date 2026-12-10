// Twin: PixelButton.swift
package app.apexx.pointyclicky.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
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
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.lifted
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.services.Sfx

enum class PixelButtonStyle {
    Primary,    // amber: the one thing to do on this screen
    Download,   // green: getting a game from us
    Secondary,  // raised panel
    Ghost,      // text only, no chrome
    Danger,     // red: the deed, only inside a ConfirmDialog
    Destructive, // muted red: the door to something that can't be undone (Reset progress, Remove game, Start over)
}

/** Room round a button's label, in pixels: a word, a big call to action, and an icon alone
 *  (square, so it reads as a key). */
private object ButtonPad { const val H = 6f; const val V = 4f; const val BIG_H = 8f; const val BIG_V = 7f; const val ICON = 4f }

/** A chunky bevelled button. It physically presses down one pixel. */
@Composable
fun PixelButton(
    title: String, modifier: Modifier = Modifier, icon: String? = null, trailing: String? = null, star: Boolean = false,
    detail: String? = null, style: PixelButtonStyle = PixelButtonStyle.Secondary, fullWidth: Boolean = false,
    big: Boolean = false, caps: Boolean = false, enabled: Boolean = true, label: String? = null, action: () -> Unit,
) {
    val theme = LocalTheme.current
    val fill = when (style) {
        PixelButtonStyle.Primary -> theme.amber; PixelButtonStyle.Download -> theme.green; PixelButtonStyle.Secondary -> theme.raised
        PixelButtonStyle.Ghost -> null; PixelButtonStyle.Danger -> theme.red; PixelButtonStyle.Destructive -> Palette.redMuted
    }
    val ink = when (style) {
        PixelButtonStyle.Primary, PixelButtonStyle.Download -> theme.ink; PixelButtonStyle.Secondary -> theme.cream
        PixelButtonStyle.Ghost -> theme.muted; PixelButtonStyle.Danger -> theme.cream; PixelButtonStyle.Destructive -> Palette.redLight
    }
    val light = when (style) {
        PixelButtonStyle.Primary -> theme.amber.lifted(0.5f)   // follows a game's own accent
        PixelButtonStyle.Download -> Palette.greenLight; PixelButtonStyle.Danger -> Palette.redLight
        PixelButtonStyle.Destructive -> Palette.redMutedLight; else -> theme.edgeLight
    }
    val dark = when (style) {
        PixelButtonStyle.Primary -> theme.amberDark; PixelButtonStyle.Download -> Palette.greenDark; PixelButtonStyle.Danger -> Palette.redDark
        else -> theme.edgeDark
    }
    val padH = if (title.isEmpty()) ButtonPad.ICON else if (big) ButtonPad.BIG_H else ButtonPad.H
    val padV = if (big) ButtonPad.BIG_V else ButtonPad.V
    PixelKey(
        modifier = modifier.semantics { label?.let { contentDescription = it } },   // its words are its name (iOS), else its label
        fill = fill, light = light, dark = dark, shadow = if (fill != null) dark else null, fullWidth = fullWidth, enabled = enabled,
        onClick = {
            Sfx.play(if (style == PixelButtonStyle.Primary || style == PixelButtonStyle.Download) Sfx.Confirm else Sfx.Tap)
            action()
        },
    ) {
        Row(
            Modifier.then(if (fullWidth) Modifier.fillMaxWidth() else Modifier).padding(horizontal = ui(padH), vertical = ui(padV)),
            Arrangement.spacedBy(ui(Space.gap), Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) {
            if (icon != null) PixelIcon(icon, color = ink)
            if (title.isNotEmpty()) PixelText(if (big || caps) title.uppercase() else title, face = if (big) PixelFace.Display else PixelFace.Ui, color = ink, maxLines = 1, softWrap = false)
            if (trailing != null) PixelIcon(trailing, color = ink)
            if (star) GoldStar(GoldStar.Size.Small)
            if (detail != null) {
                Spacer(Modifier.weight(1f).widthIn(min = ui(Space.gap)))
                PixelText(detail, face = PixelFace.Small, color = ink)
            }
        }
    }
}

/** The one press (STYLE.md: "it physically presses down one pixel"): a bevelled key that goes
 *  down a pixel onto its shadow, with the key feel (`keyFeel`: a firm tick down, a soft one up).
 *  PixelButton and RevealRow wear it; the tap's sound is the action's. No `fill`: no chrome, as a
 *  ghost button; no `shadow`: a key lying flat. `margin`: clear pixels round the key that are
 *  still its touch (the type box's caps, a pixel inside their cells). */
@Composable
fun PixelKey(
    modifier: Modifier = Modifier, fill: Color? = null, light: Color? = null, dark: Color? = null, shadow: Color? = null,
    fullWidth: Boolean = false, enabled: Boolean = true, margin: Float = 0f, onClick: () -> Unit, content: @Composable () -> Unit,
) {
    val px = LocalPx.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    KeyFeel(pressed)
    Box(
        modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(ui(margin))
            .drawBehind { if (shadow != null) pixelFill(NotchedRect.path(Size(size.width, size.height - px), px, Offset(0f, px)), shadow) }
            .padding(bottom = ui(1f)),   // room for the shadow
    ) {
        Box(
            Modifier.then(if (fullWidth) Modifier.fillMaxWidth() else Modifier).offset(y = if (pressed) ui(1f) else ui(0f))
                .then(if (fill != null) Modifier.pixelPanel(fill, light, dark, pressed) else Modifier),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** The one feel of a press, worn by every key: a firm tick as it goes down, a soft one as it comes
 *  back up (Twin's mapping: `sensoryFeedback` → the platform's keyboard constants, which follow
 *  the phone's touch-feedback setting as iOS's do). */
@Composable
fun KeyFeel(pressed: Boolean) {
    val view = LocalView.current
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(pressed) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        view.performHapticFeedback(if (pressed) HapticFeedbackConstants.KEYBOARD_PRESS else HapticFeedbackConstants.KEYBOARD_RELEASE)
    }
}

/** A tick as a choice changes (iOS's `.sensoryFeedback(.selection, trigger:)`). */
@Composable
fun SelectionFeel(trigger: Any?) {
    val view = LocalView.current
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(trigger) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}

