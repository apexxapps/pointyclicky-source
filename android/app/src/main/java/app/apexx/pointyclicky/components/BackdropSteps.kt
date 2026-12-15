// Twin: BackdropSteps.swift
package app.apexx.pointyclicky.components

import androidx.compose.runtime.Composable
import app.apexx.pointyclicky.models.BackdropSetting

/** Behind the game's steps (BackdropSetting), Black to Glow: one control in two places, Setup's
 *  While you play card and the in-game Settings, where the change shows round the running game as
 *  you tap (Simon, 6 and 13 Dec 2026). Its title is its place's to draw (`BackdropWords.TITLE`). */
@Composable
fun BackdropSteps() {
    PixelSteps(BackdropWords.BLACK, BackdropWords.GLOW, BackdropSetting.glow, label = BackdropWords.TITLE) { BackdropSetting.glow = it }
}

/** The words (through the copy editor, 6 Dec 2026). */
object BackdropWords {
    const val TITLE = "Behind the game"
    const val BLACK = "Black"
    const val GLOW = "Glow"
}
