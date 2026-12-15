// Twin: RewindSheet.swift
package app.apexx.pointyclicky.play

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.CloseButton
import app.apexx.pointyclicky.components.smallOnBarCentre
import app.apexx.pointyclicky.design.uiScanlines
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.components.RewindBoard
import app.apexx.pointyclicky.components.RewindWords
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.services.Sfx

private const val WONT_OPEN = "That save wouldn't open. Your saves are untouched."

// no twin: the upright dialog's own board (RewindSheet.swift `upstairs`: its save-a-moment and rewind Tasks), big screens only (DECISIONS.md, 10 Dec 2026)
// no twin: the same dialog's rewind Task

/** Rewind in play: the board (RewindBoard) as a sheet over the paused game, as tall as its content,
 *  NOW the game's frame as it paused (`now`); purple, as everything in a game. On a phone (always
 *  on its side in play) the card stands beside the picture. Before it loads a moment, where you are
 *  is saved as a kept moment (the seam, PlaySession.keepPlace); a game that won't save then (a
 *  cutscene) isn't rewound. Its ✕ goes `back` to the pause menu (docs/ipad/wireframes, frame 22).
 *  The very beginning (`startAgain`, where there is a save to come back from): where you are is
 *  autosaved first, so the place Start a new game keeps is this one, then Start again's confirm. */
@Composable
fun RewindSheet(
    game: Game, session: PlaySession, library: Library, onLoaded: () -> Unit = {}, now: Bitmap? = null,
    saveMoment: (suspend () -> Unit)? = null, back: () -> Unit = {},
    /** Where you are is saved: ask Start again's confirm (PlayView). null, no very beginning. */
    startAgain: (() -> Unit)? = null, close: () -> Unit,
) {
    val theme = LocalTheme.current
    val view = LocalView.current
    var busy by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<String?>(null) }
    // Oldest first, so the newest sits at the right, where the strip opens.
    val moments = library.moments(game).reversed()

    // Where you are saved first (never lost to a rewind), then the moment loaded.
    fun rewind(slot: Int) = AppWork.launch("rewind") {
        busy = true; refused = null
        val result = session.rewind(slot, library)
        busy = false
        val ok = result is PlaySession.RewindResult.Rewound
        view.performHapticFeedback(if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
        when (result) {
            is PlaySession.RewindResult.Rewound -> { onLoaded(); close() }
            PlaySession.RewindResult.NotCalm -> refused = RewindWords.CANT_KEEP
            PlaySession.RewindResult.NoRoom -> refused = RewindWords.NO_ROOM
            PlaySession.RewindResult.SceneHolds -> refused = RewindWords.SCENE_HOLDS
            PlaySession.RewindResult.Failed -> refused = WONT_OPEN
        }
    }

    // The very beginning: where you are saved first, as an autosave (the newest save, which Start a new
    // game keeps as a kept moment: Library.startNewGame), then the confirm asked.
    fun keepForStart(ask: () -> Unit) = AppWork.launch("save before the very beginning") {
        busy = true; refused = null
        val result = session.running { session.save(SaveFiles.Kind.Auto, wait = 10.0, library = library) }
        busy = false
        if (result is PlaySession.SaveResult.Saved) ask()
        else { view.performHapticFeedback(HapticFeedbackConstants.REJECT); refused = RewindWords.CANT_START_AGAIN }
    }

    // Nothing leaves the sheet while a rewind is under way: its answer lands here.
    fun leave() { if (!busy) back() }

    Overlay {
        // As tall as its content, scrolling inside the panel's margin once that is taller (PanelScroll).
        Box(Modifier.uiScanlines().pixelCard(pad = Wide.panelPad, raised = true).verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopStart) {
            RewindBoard(moments, now = now ?: library.continueSave(game)?.let { library.picture(it) }, busy = busy,
                saveMoment = saveMoment?.let { save -> { AppWork.launch("keep a moment") { save() } } },
                refused = refused, beside = true,
                beginning = startAgain?.let { ask -> { keepForStart(ask) } },
                trailing = {
                    PixelText(RewindWords.count(moments.size), Modifier.smallOnBarCentre(), face = PixelFace.Small, color = theme.muted, softWrap = false)
                    CloseButton(enabled = !busy) { leave() }
                },
            ) { s -> rewind(s.slot) }
        }
    }
}
