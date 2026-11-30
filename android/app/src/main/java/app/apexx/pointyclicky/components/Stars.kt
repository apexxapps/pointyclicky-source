// Twin: Stars.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.services.Ratings

/** Five stars to give, gold up to the one chosen: the review sheet's and a game's page's
 *  (Ratings). The one drawing of stars you tap. `stars`: how many are lit; 0 for none yet. */
@Composable
fun StarPicker(stars: Int, choose: (Int) -> Unit) {
    PixelHStack(spacing = Space.gap) {
        for (n in 1..5) {
            val spoken = if (n == 1) "1 star" else "$n stars"
            Box(Modifier.clickable { choose(n) }.clearAndSetSemantics {
                contentDescription = spoken; role = Role.Button; selected = n == stars; onClick { choose(n); true }
            }) { PixelImage(if (n <= stars) "mark-star-regular" else "mark-star-unlit") }
        }
    }
}

/** What a game is rated, in one small line: the critics' score, then the small gold star and the
 *  players' average once there is one to show. Under a box's name on All games (the box keeps its
 *  corner for the badge and its top for EXPERIMENTAL, so the numbers sit under it), and nothing at
 *  all for a game with neither number. */
@Composable
fun ScoreLine(critic: Int?, players: Double?) {
    val theme = LocalTheme.current
    PixelHStack(Modifier.pixels(height = SCORE_LINE_HEIGHT), spacing = Space.gap) {
        if (critic != null) PixelText(Ratings.percent(critic), face = PixelFace.Small, color = theme.muted)
        if (players != null) {
            PixelHStack(spacing = Space.line) {
                PixelImage("mark-star-small")
                PixelText(Ratings.average(players), face = PixelFace.Small, color = theme.cream)
            }
        }
    }
}

/** The line is as tall as the small star (9×9) with or without one, so a row of boxes keeps one baseline. */
private const val SCORE_LINE_HEIGHT = 9f
