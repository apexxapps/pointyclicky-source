// Twin: WhileYouPlay.swift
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

/** Setup's While you play card: the settings' rows (SettingRows) as the in-game Settings have them,
 *  Music, Speech and Effects (SoundRows), Behind the game (BackdropSteps), Scanlines (ScanlinesSteps)
 *  Subtitles (SubtitlesSteps) and Control style (ControlsSteps, Direct Touch | Trackpad, on the in-game Settings'
 *  Controls tab), each part with its note across; the column rule (SettingColumn):
 *  every name beside its control, or, where any row doesn't fit, every name above. */
@Composable
fun WhileYouPlay(modifier: Modifier = Modifier) {
    val theme = LocalTheme.current
    PixelVStack(modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(WhileYouPlayWords.CARD_TITLE)
        SettingColumn(stackedGap = Space.header, probe = { Rows(stacked = false, notes = false) }) { Rows(stacked = it) }
    }
}

/** The rows, for the arrangement SettingColumn picks; `notes` false: the rows alone (what it measures). */
@Composable
private fun Rows(stacked: Boolean, notes: Boolean = true) {
    val theme = LocalTheme.current
    @Composable fun note(text: String) { if (notes) PixelText(text, face = PixelFace.Small, color = theme.muted) }
    SoundRows(large = true, stacked = stacked)
    note(WhileYouPlayWords.SOUND_NOTE)
    SettingRow(BackdropWords.TITLE, large = true, stacked = stacked) { BackdropSteps() }
    note(WhileYouPlayWords.BACKDROP_NOTE)
    SettingRow(ScanlinesWords.TITLE, large = true, stacked = stacked) { ScanlinesSteps() }
    note(WhileYouPlayWords.SCANLINES_NOTE)
    SettingRow(SubtitlesWords.TITLE, large = true, stacked = stacked) { SubtitlesSteps() }
    note(WhileYouPlayWords.SUBTITLES_NOTE)
    SettingRow(ControlsWords.TITLE, large = true, stacked = stacked) { ControlsSteps() }
    note(WhileYouPlayWords.CONTROLS_NOTE)
}

/** The words (through the copy editor, 6, 13 and 14 Dec 2026). */
object WhileYouPlayWords {
    const val CARD_TITLE = "While you play"
    const val SOUND_NOTE = "Music, speech and effects are the same in every game. In a game, the cog's Settings change them as you listen."
    const val BACKDROP_NOTE = "While you play, the space around the game glows in the scene's own colours. Set how much, from plain black to the full glow."
    const val SCANLINES_NOTE = "Game draws a faint dark line along each row of the game's pixels, like an old monitor. The picture's edges darken a little too. Everywhere adds the same lines to the app, but not the dark edges. Off shows everything plain."
    val CONTROLS_NOTE = (listOf(ControlsWords.DIRECT to ControlsWords.DIRECT_WAYS, ControlsWords.TRACKPAD to ControlsWords.TRACKPAD_WAYS)
        .map { (w, l) -> "$w: ${l.take(1).lowercase() + l.drop(1)}" } + HoldActionWords.SETUP_NOTE).joinToString(" ")
    const val SUBTITLES_NOTE = "Off hides them only while Speech is on in a game with voices. In a game without voices, the words are the dialogue, so they stay."
}
