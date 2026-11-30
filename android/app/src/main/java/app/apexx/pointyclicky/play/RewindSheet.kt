// Twin: RewindSheet.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.app.AppWork
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.SaveCard
import app.apexx.pointyclicky.components.SaveThumb
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveSlot
import kotlinx.coroutines.launch

/** Rewind: the moments you can go back to, as a strip of the scenes themselves, oldest on the
 *  left, newest on the right (selected first). Quicksaves and kept moments only: autosaves stay
 *  behind the scenes, for Continue. */
@Composable
fun RewindSheet(game: Game, session: PlaySession, library: Library, onLoaded: () -> Unit = {}, close: () -> Unit) {
    val theme = LocalTheme.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // Oldest first, so the newest sits at the right, where the strip opens.
    val moments = library.moments(game).reversed()
    val chosen: SaveSlot? = moments.firstOrNull { it.slot == picked } ?: moments.lastOrNull()

    fun rewind(s: SaveSlot) = AppWork.launch("rewind") {
        busy = true; failed = false
        val ok = session.running { session.load(s.slot, library = library) }
        busy = false
        view.performHapticFeedback(if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
        if (ok) { onLoaded(); close() } else failed = true
    }

    Overlay(dismiss = close) {
        PixelDialog("Rewind", width = Space.wideDialog, footer = {
            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                if (chosen != null) PixelButton("Rewind to here", Modifier.weight(1f), icon = "clock", style = PixelButtonStyle.Primary,
                    fullWidth = true, enabled = !busy, label = "Rewind to here, load this save") { rewind(chosen) }
                PixelButton("Back to the game", Modifier.weight(1f), icon = "play", style = PixelButtonStyle.Secondary, fullWidth = true,
                    enabled = !busy, action = close)
            }
        }) {
            PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                if (moments.isEmpty()) {
                    PixelText("Nothing to rewind to yet. Quicksave, or Save this moment from the pause menu.", color = theme.muted)
                } else {
                    // The scenes, side by side; opens scrolled to the newest.
                    val strip = rememberScrollState()
                    LaunchedEffect(moments.size) { strip.scrollTo(strip.maxValue) }
                    PixelHStack(Modifier.horizontalScroll(strip), spacing = Space.row) {
                        for (s in moments) {
                            val on = s.slot == chosen?.slot
                            PixelVStack(Modifier.clickable(enabled = !busy) { picked = s.slot }
                                .semantics { contentDescription = "${SaveFiles.label(s.kind)}, ${Format.date(s.date)}" }
                                .pixelPanel(fill = if (on) theme.raised else theme.panel).pad(Space.tight),
                                alignment = Alignment.Start, spacing = Space.tight) {
                                SaveThumb(library.picture(s), icon = SaveFiles.icon(s.kind), accent = on, large = true)
                                PixelText(SaveFiles.tag(s.kind), face = PixelFace.Small, color = if (on) theme.amber else theme.muted)
                            }
                        }
                    }
                    // The chosen moment as its card: how far through, where, what you'd done by then, when.
                    chosen?.let { SaveCard(it, game.shortTitle, Modifier.pixelPanel(fill = theme.raised).pad(Space.row), headingIsGame = true) }
                }
                if (failed) PixelText("That save wouldn't open. Your saves are untouched.", face = PixelFace.Small, color = theme.red)
            }
        }
    }
}
