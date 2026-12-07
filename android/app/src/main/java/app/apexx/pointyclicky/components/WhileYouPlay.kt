// Twin: WhileYouPlay.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.SubtitlesSetting

/** Setup's While you play card: Behind the game (BackdropSteps) and Subtitles (SubtitlesBox), each
 *  with its note. The pause menu shows the two controls without the card (PlayView). */
@Composable
fun WhileYouPlay(modifier: Modifier = Modifier) {
    val theme = LocalTheme.current
    PixelVStack(modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(WhileYouPlayWords.CARD_TITLE)
        PixelText(BackdropWords.TITLE, color = theme.cream)
        BackdropSteps(titled = false)
        PixelText(WhileYouPlayWords.BACKDROP_NOTE, face = PixelFace.Small, color = theme.muted)
        SubtitlesBox(large = true)
        PixelText(WhileYouPlayWords.SUBTITLES_NOTE, face = PixelFace.Small, color = theme.muted)
    }
}

/** Subtitles' tickbox (SubtitlesSetting): in Setup's While you play card, and in the pause menu's
 *  last line, apart from Behind the game, where the game has speech; `apply` tells the running
 *  game at once. */
@Composable
fun SubtitlesBox(large: Boolean = false, apply: (Boolean) -> Unit = {}) {
    val theme = LocalTheme.current
    PixelHStack(spacing = Space.row) {
        PixelCheckbox(SubtitlesSetting.on, { SubtitlesSetting.on = it; apply(it) })
        PixelText(WhileYouPlayWords.SUBTITLES, face = if (large) PixelFace.Ui else PixelFace.Small, color = if (large) theme.cream else theme.muted)
    }
}

/** The words (through the copy editor, 6 Dec 2026). */
object WhileYouPlayWords {
    const val CARD_TITLE = "While you play"
    const val BACKDROP_NOTE = "While you play, the space around the game glows in the scene's own colours. Set how much, from plain black to the full glow."
    const val SUBTITLES = "Subtitles"
    const val SUBTITLES_NOTE = "Off hides them only in games with voices. In a game without voices, the words are the dialogue, so they stay."
}
