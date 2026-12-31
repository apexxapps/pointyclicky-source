// Twin: HoldAskCard.swift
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
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.HoldAsk
import app.apexx.pointyclicky.play.ControlsGuide

/** The Left hold card (HoldAsk): once, as a game that plays best at Left hold opens at Right-click,
 *  over the paused game. A fixed card (OverlayKind.Card) with no ✕: it waits for its answer, Switch
 *  to Left hold or Keep Right-click, and either is final for that game (the switch stays in its
 *  Settings › Controls, HoldActionSteps). Back does nothing while it's up (PlayView): it waits. */
@Composable
fun HoldAskCard(game: Game, done: () -> Unit) {
    val theme = LocalTheme.current
    fun answer(left: Boolean) {
        HoldAsk.answer(game.id, left)
        done()
    }
    Overlay {
        PixelDialog(HoldAskWords.TITLE, width = Space.wideDialog, footer = {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelButton(HoldAskWords.SWITCH_BUTTON, style = PixelButtonStyle.Primary, fullWidth = true) { answer(left = true) }
                PixelButton(HoldAskWords.KEEP_BUTTON, style = PixelButtonStyle.Secondary, fullWidth = true) { answer(left = false) }
            }
        }) {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelText(HoldAskWords.line(game), color = theme.cream)
                PixelText(HoldAskWords.LATER, face = PixelFace.Small, color = theme.muted)
            }
        }
    }
}

/** The words (through the copy editor, 29 Dec 2026); the setting's names are HoldActionWords'. */
object HoldAskWords {
    const val TITLE = "Try ${HoldActionWords.LEFT}"
    val holds = mapOf(
        "comi" to "a hold opens the actions, and you slide to one",
        "throttle" to "a hold opens the actions, and you slide to one",
        "myst" to "a hold pulls levers and handles",
    )
    const val LATER = "You can change the ${HoldActionWords.TITLE} any time in this game's Settings › Controls."
    const val SWITCH_BUTTON = "Switch to ${HoldActionWords.LEFT}"
    const val KEEP_BUTTON = "Keep ${HoldActionWords.RIGHT}"

    /** The game's line: what a hold does there at Left hold, by its controls family (the feed's `flipped`). */
    fun line(game: Game): String =
        "${game.title} plays best with ${HoldActionWords.LEFT}" + (ControlsGuide.family(game.id)?.let { holds[it] }?.let { ": $it." } ?: ".")
}
