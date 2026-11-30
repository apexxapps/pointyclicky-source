// Twin: GameRatings.swift
package app.apexx.pointyclicky.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.ScoreLine
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.components.StarPicker
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelRule
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.services.Ratings
import app.apexx.pointyclicky.services.Sfx

/** A game's page: what it is rated, and the player's own stars (Ratings). The critics' score with
 *  where it comes from; the players' average once the server has one to show; and five stars to
 *  give or change, for any game on the list, played here or not. Until there is a players'
 *  average the stars ask the player to be among the first: never an average from two votes. */
@Composable
fun GameRatings(game: Game) {
    val theme = LocalTheme.current
    val mine = Ratings.mine[game.id] ?: 0
    val players = Ratings.players[game.id]
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(RatingWords.TITLE)
        PixelVStack(Modifier.fillMaxWidth().pixelPanel(fill = theme.panel).pad(Space.panel), alignment = Alignment.Start, spacing = Space.panel) {
            game.critic?.let { critic ->
                Score(RatingWords.CRITICS, RatingWords.CRITICS_NOTE) { PixelText(Ratings.percent(critic), color = theme.cream) }
            }
            if (players != null) Score(RatingWords.PLAYERS, RatingWords.playersNote(players.n)) { ScoreLine(critic = null, players = players.avg) }
            PixelRule()
            PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
                PixelText(if (mine > 0) RatingWords.YOURS else if (players == null) RatingWords.FIRST else RatingWords.PROMPT, color = theme.cream)
                StarPicker(mine) { n ->
                    Sfx.play(Sfx.Pickup)
                    Ratings.rate(game, n)
                }
                if (mine > 0) PixelText(RatingWords.THANKS, face = PixelFace.Small, color = theme.muted)
            }
        }
    }
    // Dev: `-rate <1-5>` gives the game that many stars, as a tap on the page would.
    LaunchedEffect(Unit) { DevArgs.value("-rate")?.toIntOrNull()?.let { Ratings.rate(game, it) } }
}

/** One score: its name and the number on a line, and under them what the number is. */
@Composable
private fun Score(name: String, note: String, value: @Composable () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, alignment = Alignment.Start, spacing = Space.tight) {
        PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
            PixelText(name, color = theme.muted)
            PixelSpacer()
            value()
        }
        PixelText(note, face = PixelFace.Small, color = theme.muted)
    }
}

/** The words (through the copy editor on iOS, 29 Nov 2026: GameRatings.swift's, word for word). */
private object RatingWords {
    const val TITLE = "Ratings"
    const val CRITICS = "Critics"
    const val CRITICS_NOTE = "The average of press reviews, from MobyGames."
    const val PLAYERS = "Players"
    fun playersNote(n: Int) = "Out of 5, from $n PointyClicky players."
    const val FIRST = "Be among the first to rate it."
    const val PROMPT = "Give it your stars."
    const val YOURS = "Your rating"
    const val THANKS = "Thanks. Tap a star to change it."
}
