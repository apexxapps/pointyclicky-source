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

/** `Slim`: the slim cards' and HeroCard's bar, thinner (PROGRESS_SLIM), with its percentage. */
enum class ProgressStyle { Bar, Slim }
const val PROGRESS_SLIM = 5f

/** Whether a game has a bar: from the first moment in a game we track, 0% included: no bar read
 *  as no tracking (15 Nov 2026). */
fun progressShows(game: Game, library: app.apexx.pointyclicky.models.Library): Boolean =
    library.percent(game) > 0 || (Progress.tracked(game.id) && library.started(game))

/** How far through a game the player is: the bar and its percentage from the first moment in a
 *  tracked game (Library.percent): a game's page and the pause menu (`Bar`), and HeroCard and the
 *  slim cards (`Slim`). */
@Composable
fun ProgressLine(game: Game, style: ProgressStyle) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val pct = library.percent(game)
    if (!progressShows(game, library)) return
    // The percentage beside every bar (15 Nov 2026).
    PixelHStack(spacing = Space.gap) {
        PixelProgressBar(library.progress(game), Modifier.weight(1f), height = if (style == ProgressStyle.Slim) PROGRESS_SLIM else PROGRESS_STANDARD)
        PixelText("$pct%", face = PixelFace.Small, color = theme.muted, maxLines = 1, softWrap = false)
    }
}

/** A game with neither a walkthrough nor a room map has nothing to measure progress against: said quietly. */
@Composable
fun UntrackedNote(game: Game) {
    if (!Progress.tracked(game.id)) PixelText("No progress tracking yet", face = PixelFace.Small, color = LocalTheme.current.dim)
}

/** How long you've played and when you last did, on every screen's one line each: `Inline`, the
 *  slim cards' "1h 2m · 13h ago" (played in amber); `Sentence`, a game's details, "4h 6m played ·
 *  last 13h ago"; `Played`, the hero's "3h 42m played" (when it was last played is Playing now's
 *  heading's note), nothing until there is a time. "Not started" for a game never played
 *  (Library.started). A game with saves but no play record (back after Remove game) is dated by its
 *  newest save, and the played time shows only once it is known (13 Nov 2026). */
enum class PlayStatsForm { Inline, Sentence, Played }

@Composable
fun PlayStats(game: Game, form: PlayStatsForm) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val played = library.playTime(game)
    if (form == PlayStatsForm.Played) {
        if (played > 0) PixelText("${Format.duration(played)} played", face = PixelFace.Small, color = theme.muted)
        return
    }
    val whenPlayed = library.lastActive(game)
    if (whenPlayed == null) { PixelText("Not started", face = PixelFace.Small, color = theme.muted); return }
    if (form == PlayStatsForm.Sentence) {
        PixelHStack(spacing = 0f) {
            if (played > 0) {
                PixelText(Format.duration(played), face = PixelFace.Small, color = theme.amber)
                PixelText(" played · ", face = PixelFace.Small, color = theme.muted)
            }
            PixelText("last ", face = PixelFace.Small, color = theme.muted)
            PixelText(Format.date(whenPlayed), face = PixelFace.Small, color = theme.amber)
        }
    } else {
        PixelHStack(spacing = 0f) {
            if (played > 0) PixelText(Format.duration(played) + " · ", face = PixelFace.Small, color = theme.amber)
            PixelText(Format.date(whenPlayed), face = PixelFace.Small, color = theme.muted)
        }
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
