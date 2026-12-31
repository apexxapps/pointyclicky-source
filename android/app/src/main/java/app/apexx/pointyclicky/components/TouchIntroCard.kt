// Twin: TouchIntroCard.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.ControlsSetting
import app.apexx.pointyclicky.models.TouchIntro
import app.apexx.pointyclicky.play.ControlsGuide
import app.apexx.pointyclicky.play.ControlsGuideRow

/** Direct Touch's one-time card (TouchIntro; 25 Dec 2026), on the shelf as the app opens,
 *  never over a game (DESIGN.md: no tips over the game). A fixed card (OverlayKind.Card) with no
 *  ✕: it waits for its answer.
 *    new       "How to play": Direct Touch's gestures, two fingers (the right button) and the second finger (Precision) among them, each
 *              with its gesture icon (the guide's rows, ControlsGuideRow), and where the Trackpad is.
 *    existing  an invitation to the Trackpad's players: the same gestures, Try it | Keep the trackpad,
 *              and a line saying the Trackpad's own hold changed with 1.9.1 (TrackpadTouch: hold right-clicks).
 *  Either way it's shown once (TouchIntro.shown) and the choice stays in Settings. */
@Composable
fun TouchIntroCard(which: String, done: () -> Unit) {
    val theme = LocalTheme.current
    fun finish(mode: Int) {
        ControlsSetting.set(mode)
        TouchIntro.shown()
        done()
    }
    Overlay {
        if (which == TouchIntro.NEW) PixelDialog(TouchIntroWords.NEW_TITLE, footer = {
            PixelButton(TouchIntroWords.NEW_BUTTON, style = PixelButtonStyle.Primary, fullWidth = true) { finish(ControlsSetting.DIRECT) }
        }) {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelText(TouchIntroWords.NEW_INTRO, color = theme.cream)
                GestureList()
                PixelText(TouchIntroWords.NEW_TRACKPAD, face = PixelFace.Small, color = theme.muted)
            }
        } else PixelDialog(TouchIntroWords.INVITE_TITLE, footer = {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelButton(TouchIntroWords.TRY_BUTTON, style = PixelButtonStyle.Primary, fullWidth = true) { finish(ControlsSetting.DIRECT) }
                PixelButton(TouchIntroWords.KEEP_BUTTON, style = PixelButtonStyle.Secondary, fullWidth = true) { finish(ControlsSetting.TRACKPAD) }
            }
        }) {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelText(TouchIntroWords.INVITE_INTRO, color = theme.cream)
                GestureList()
                PixelText(TouchIntroWords.INVITE_TRACKPAD, face = PixelFace.Small, color = theme.cream)
                PixelText(TouchIntroWords.INVITE_LATER, face = PixelFace.Small, color = theme.muted)
            }
        }
    }
}

/** The three everyday gestures, then the advanced four under their own heading, so nobody thinks
 *  seven must be learnt before playing. The heading as the controls guide titles its groups. */
@Composable
private fun GestureList() {
    val theme = LocalTheme.current
    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
        PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
            for (r in TouchIntroWords.everyday) ControlsGuideRow(r)
        }
        PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
            PixelText(TouchIntroWords.ADVANCED_TITLE.uppercase(), face = PixelFace.Small, color = theme.amber)
            for (r in TouchIntroWords.advanced) ControlsGuideRow(r)
        }
    }
}

/** The words (through the copy editor, 25 Dec 2026). The gestures are Direct Touch's one set
 *  (DirectTouch); the second finger has no icon of its own yet, so it borrows two fingers', which the
 *  two-finger row has too. */
object TouchIntroWords {
    val everyday = listOf(
        ControlsGuide.Line(listOf("g-tap"), action = "Tap", detail = "Click where you touch."),
        ControlsGuide.Line(listOf("g-hold"), action = "Hold", detail = "Right-click where you touch."),
        ControlsGuide.Line(listOf("g-slide"), action = "Slide", detail = "Move the pointer without clicking."),
    )
    const val ADVANCED_TITLE = "Advanced controls"
    val advanced = listOf(
        ControlsGuide.Line(listOf("g-double"), action = "Double-tap", detail = "Double-click where you touch."),
        ControlsGuide.Line(listOf("g-tap", "g-hold"), action = "Tap, then hold", detail = "Hold the left button, or drag."),
        ControlsGuide.Line(listOf("g-two"), action = "Two fingers", detail = "Both at once are the right button, at the pointer: tap, double-tap or hold."),
        ControlsGuide.Line(listOf("g-two"), action = "Precision", detail = "Tap with a second finger to click at the pointer."),
    )
    const val NEW_TITLE = "How to play"
    const val NEW_INTRO = "Tap to interact. Slide to explore. That's Direct Touch."
    const val NEW_TRACKPAD = "The other is Trackpad, like a Mac's. Find it in Setup or a game's Settings."
    const val NEW_BUTTON = "Let's play"
    const val INVITE_TITLE = "Direct Touch"
    const val INVITE_INTRO = "A new way to play. Tap to interact with the game, or slide to explore with the pointer."
    const val INVITE_TRACKPAD = "The Trackpad changes too: hold now right-clicks, and tap, then hold keeps the button down."
    const val INVITE_LATER = "Switch between Direct Touch and Trackpad any time in Setup or a game's Settings."
    const val TRY_BUTTON = "Try Direct Touch"
    const val KEEP_BUTTON = "Keep the trackpad"
}
