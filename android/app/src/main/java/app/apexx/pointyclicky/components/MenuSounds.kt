// Twin: MenuSounds.swift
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
import app.apexx.pointyclicky.services.Sfx

/** Setup's Sounds card: Menu sounds (Sfx.KEY) on or off, with its note. Two players found the
 *  clicks too loud and no way to turn them off (12 Dec 2026). A game's own sound never goes
 *  through Sfx, so it stays. */
@Composable
fun MenuSounds(modifier: Modifier = Modifier) {
    val theme = LocalTheme.current
    PixelVStack(modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(MenuSoundsWords.CARD_TITLE)
        PixelHStack(spacing = Space.row) {
            PixelCheckbox(Sfx.enabled, { Sfx.enabled = it })
            PixelText(MenuSoundsWords.WORD, color = theme.cream)
        }
        PixelText(MenuSoundsWords.NOTE, face = PixelFace.Small, color = theme.muted)
    }
}

/** The words (through the copy editor, 12 Dec 2026). */
object MenuSoundsWords {
    const val CARD_TITLE = "Sounds"
    const val WORD = "Menu sounds"
    const val NOTE = "Off silences only the app's clicks and blips. A game's own sound, music and voices stay as they are."
}
