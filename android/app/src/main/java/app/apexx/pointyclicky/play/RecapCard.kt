// Twin: RecapCard.swift
package app.apexx.pointyclicky.play

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.components.AnswerSource
import app.apexx.pointyclicky.components.BlinkCursor
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.hints.HintWords
import app.apexx.pointyclicky.models.Game

/** THE STORY SO FAR over the paused game (Recap): a few lines on what has happened and where you are,
 *  a button back into play, and, where the game has hints, one to them (whoever has just read
 *  where they are and still doesn't know what to do is who a hint is for). One NudgeAI has yet to
 *  write is offered first (`ask`), so the wait is the player's choice; then Thinking while the words
 *  come, as the hint screen says it, with Resume there throughout. A fixed card (the Overlay law).
 *
 *  `text`: the words, or null while NudgeAI is still writing them. `source`: what the words had
 *  behind it (SourceDots), once they're here. `ask`: not written yet, and the player hasn't asked
 *  for it: what asks; null once asked, or when it was asked for by the pause menu. `hint`: to the
 *  hint screen; null in a game without hints. */
@Composable
fun RecapCard(game: Game, text: String?, source: AnswerSource? = null, width: Float = Space.wideDialog,
              ask: (() -> Unit)? = null, hint: (() -> Unit)? = null, play: () -> Unit) {
    val theme = LocalTheme.current
    Overlay {
        PixelDialog(if (ask == null) RecapWords.TITLE else RecapWords.WELCOME, width = width, source = if (text == null) null else source,
            footer = { RecapButtons(text, ask, hint, play) }) {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.tight) {
                PixelText(game.title.uppercase(), face = PixelFace.Small, color = theme.amber)
                if (text != null) {
                    // What has happened, then where you are now: a gap between the two.
                    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.screen) {
                        for (part in text.split("\n\n")) PixelText(part, color = theme.cream)
                    }
                } else if (ask != null) {
                    PixelText(RecapWords.OFFER, color = theme.cream)
                } else {
                    PixelHStack(spacing = Space.gap) {
                        PixelText(HintWords.THINKING, color = theme.muted)
                        BlinkCursor()
                    }
                }
            }
        }
    }
}

/** One row, the main one first. Offered: yes is it, straight after the question it answers
 *  (19 Dec 2026). While it's written that one waits, plain, where it was, so a second tap
 *  never skips the recap. Told: back to the game. */
@Composable
private fun RecapButtons(text: String?, ask: (() -> Unit)?, hint: (() -> Unit)?, play: () -> Unit) {
    PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
        if (text == null) {
            PixelButton(RecapWords.TITLE, Modifier.weight(1f), icon = "scroll", style = if (ask == null) PixelButtonStyle.Secondary else PixelButtonStyle.Primary,
                fullWidth = true, enabled = ask != null) { ask?.invoke() }
            PixelButton(RecapWords.PLAY, Modifier.weight(1f), icon = "play", fullWidth = true) { play() }
        } else {
            PixelButton(RecapWords.PLAY, Modifier.weight(1f), icon = "play", style = PixelButtonStyle.Primary, fullWidth = true) { play() }
            if (hint != null) PixelButton(RecapWords.HINT, Modifier.weight(1f), icon = "bulb", fullWidth = true) { hint() }
        }
    }
}

/** The recap's words, one place. */
object RecapWords {
    const val TITLE = "The story so far"
    const val WELCOME = "Welcome back"          // the offer's title
    const val OFFER = "It's been a while. Want a reminder of where you'd got to?"
    const val PLAY = "Resume"
    const val HINT = "Get a hint"
    const val NOT_YET = "Your story has only just begun. It fills in as you play."
    const val UNREACHABLE = "We couldn't fetch your story just now. Check you're online, then try again."
}
