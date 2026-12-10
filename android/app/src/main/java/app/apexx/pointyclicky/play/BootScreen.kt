// Twin: BootScreen.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.components.EndStamped
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.Logo
import app.apexx.pointyclicky.components.PixelProgressBar
import app.apexx.pointyclicky.components.reduceMotion
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.models.Game
import kotlinx.coroutines.delay

/** The game's box, its title and a bar: the card a game starts behind (the bar filling) and
 *  leaves behind (the bar emptying as it shuts down). */
@Composable
fun TitleCard(game: Game, progress: Double) {
    val theme = LocalTheme.current
    PixelVStack(spacing = Space.panel) {
        Box(Modifier.pixelShadow(depth = 2f)) { EndStamped(game) { PixelImage(game.cover) } }   // the stamp wherever the box shows (THE END)
        PixelText(game.title.uppercase(), face = PixelFace.Display, color = theme.cream, align = TextAlign.Center)
        PixelProgressBar(progress, Modifier.pixels(width = TitleCard.BAR_WIDTH), color = theme.amber)
    }
}

object TitleCard {
    /** The card's bar, in UI pixels. */
    const val BAR_WIDTH = 120f
    /** The bar moves in ten notches, one a beat, filling as a game starts and emptying as it
     *  shuts down: one tempo for both cards. */
    const val NOTCHES = 10
    const val BEAT_MS = 55L
    /** Notch by notch from `from` to `to` (counted in notches, either way), a beat before each. */
    suspend fun run(from: Int, to: Int, progress: (Double) -> Unit) {
        val step = if (to >= from) 1 else -1
        var i = from
        while (true) {
            delay(BEAT_MS)
            progress(i.toDouble() / NOTCHES)
            if (i == to) break
            i += step
        }
    }
}

/** "PointyClicky presents…" then the title and a loading bar, held until the game itself is on
 *  screen. The logo starts upright for a phone still held portrait, then swings clockwise into
 *  landscape: the cue to turn the phone the same way. On Android the play Activity is already
 *  landscape as it opens (R2), so the logo swings only for a phone still held upright. */
@Composable
fun BootScreen(game: Game, portraitHeld: Boolean, done: () -> Unit) {
    val theme = LocalTheme.current
    val still = reduceMotion()
    var stage by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    val swingWanted = (portraitHeld || DevArgs.has("-swing")) && !still
    var swing by remember { mutableFloatStateOf(if (swingWanted) -90f else 0f) }
    // Dev: `-swing` forces the swing and slows it 4× so screenshots catch it.
    val slow = if (DevArgs.has("-swing")) 4f else 1f
    val angle by animateFloatAsState(swing, if (swing == 0f && swingWanted) spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow / slow) else tween(0), label = "swing")

    Box(Modifier.fillMaxSize().background(theme.ink), contentAlignment = Alignment.Center) {
        if (stage == 0) {
            PixelVStack(Modifier.graphicsLayer { rotationZ = angle }, spacing = Space.panel) {
                Logo()
                PixelText("presents", color = theme.muted)
            }
        } else {
            TitleCard(game, progress.toDouble())
        }
    }
    LaunchedEffect(Unit) {
        if (swingWanted) {
            // Time to read the logo, the swing itself, then a pause to settle in landscape, and a
            // breath before the title.
            delay((1100 * slow).toLong())
            swing = 0f
            delay((1700 * slow).toLong())
            delay(500)
        } else delay(1200)
        stage = 1
        TitleCard.run(1, TitleCard.NOTCHES) { progress = it.toFloat() }
        // The card closes once the full bar has been on screen a moment, and holds it.
        delay(400)          // view-only: the full bar held a beat on this card, then its own done()
        done()
    }
}
