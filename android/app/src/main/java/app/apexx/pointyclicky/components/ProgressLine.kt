// Twin: ProgressLine.swift, SaveCard.swift (SaveStoryLines; SaveCard itself comes with the game's page)
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.hints.Progress
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.SaveSlot

enum class ProgressStyle { Small, Big, Bar }

/** How far through a game the player is: the bar and "N% complete" from the first moment in a
 *  tracked game (Library.percent): Home's card (`Big`), the game's page, and Home's compact rows
 *  (`Bar`, the bar and its percentage). */
@Composable
fun ProgressLine(game: Game, style: ProgressStyle = ProgressStyle.Small) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val pct = library.percent(game)
    // From the first moment in a game we track, 0% included (15 Nov 2026).
    if (!(pct > 0 || (Progress.tracked(game.id) && library.started(game)))) return
    if (style == ProgressStyle.Bar) {
        PixelHStack(spacing = Space.gap) {
            PixelProgressBar(library.progress(game), Modifier.weight(1f))
            PixelText("$pct%", face = PixelFace.Small, color = theme.muted, maxLines = 1, softWrap = false)
        }
    } else {
        Column {
            PixelProgressBar(library.progress(game), if (style == ProgressStyle.Small) Modifier.pad(Edges.Top, Space.tight) else Modifier)
        }
        PixelText("$pct% complete", face = if (style == ProgressStyle.Big) PixelFace.Ui else PixelFace.Small,
            color = if (style == ProgressStyle.Big) theme.cream else theme.muted)
    }
}

/** A game with neither a walkthrough nor a room map has nothing to measure progress against: said quietly. */
@Composable
fun UntrackedNote(game: Game) {
    if (!Progress.tracked(game.id)) PixelText("No progress tracking yet", face = PixelFace.Small, color = LocalTheme.current.dim)
}

/** How long you've played and when you last did, as two small stats (a label over its value)
 *  (13 Nov 2026). "Not started" for a game never played. */
@Composable
fun PlayStats(game: Game) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val whenPlayed = library.lastActive(game)
    if (whenPlayed == null) { PixelText("Not started", face = PixelFace.Small, color = theme.muted); return }
    val played = library.playTime(game)
    PixelHStack(alignment = Alignment.Top, spacing = Space.panel * 2) {
        if (played > 0) Stat("Played", Format.duration(played))
        Stat("Last played", Format.date(whenPlayed))
    }
}

@Composable
private fun Stat(label: String, value: String) {
    val theme = LocalTheme.current
    PixelVStack(alignment = Alignment.Start, spacing = Space.line) {
        PixelText(label.uppercase(), face = PixelFace.Small, color = theme.muted)
        PixelText(value, face = PixelFace.Ui, color = theme.amber)
    }
}

/** Home's Continue card, where room is short: where the save Continue loads left you, and its
 *  story line (`showsLine`: Home is a launcher, the place is enough; 12 Nov 2026). */
@Composable
fun SaveStoryLines(save: SaveSlot?, compact: Boolean = false, showsLine: Boolean = true) {
    val theme = LocalTheme.current
    val story = save?.story ?: return
    PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
        story.placeLine?.let { PixelText(it, face = PixelFace.Small, color = theme.cyan, maxLines = if (compact) 1 else Int.MAX_VALUE) }
        if (!compact && showsLine) story.line?.let { PixelText(it, color = theme.cream) }
    }
}
