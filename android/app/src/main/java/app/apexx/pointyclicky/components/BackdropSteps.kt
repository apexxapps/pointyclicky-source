// Twin: BackdropSteps.swift
package app.apexx.pointyclicky.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.BackdropSetting

/** Behind the game's steps (BackdropSetting), Black to Glow: one control in two places, Setup's
 *  While you play card and the pause menu, where the change shows behind the menu as you tap
 *  (6 Dec 2026). `titled`: the pause menu's, the title beside the steps (PlayView centres
 *  the line); Setup's card titles it itself (WhileYouPlay). */
@Composable
fun BackdropSteps(modifier: Modifier = Modifier, titled: Boolean = true) {
    val theme = LocalTheme.current
    if (titled) {
        PixelHStack(modifier, spacing = Space.header) {
            PixelText(BackdropWords.TITLE, face = PixelFace.Small, color = theme.muted)
            Steps()
        }
    } else Steps()
}

@Composable
private fun Steps() {
    PixelSteps(BackdropWords.BLACK, BackdropWords.GLOW, BackdropSetting.STEPS, BackdropSetting.glow, label = BackdropWords.TITLE) { BackdropSetting.glow = it }
}

/** The words (through the copy editor, 6 Dec 2026). */
object BackdropWords {
    const val TITLE = "Behind the game"
    const val BLACK = "Black"
    const val GLOW = "Glow"
}
