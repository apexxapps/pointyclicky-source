// Twin: HintPassMarks.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.screens.PassWords
import app.apexx.pointyclicky.services.Plus
import kotlinx.coroutines.delay

/** The gold ticket: a game's Hint Pass, held (1.5.1: "something to show which hint passes
 *  are bought"). The gold star's family (tools/art.py), drawn at its size, never scaled. It shows
 *  in three places, one rule (Plus.holdsPass, which updates as a pass is bought, restored or
 *  refunded): the hint sheet's title bar, a cover in My Games (`PassTicketCorner`) and the game's
 *  page (`Yours`, still). The moment of buying one is `Yours`, sparkling. */
@Composable
fun GoldTicket() {
    Box(Modifier.semantics { contentDescription = PassWords.YOURS }) { PixelImage("mark-ticket") }
}

/** A cover in My Games whose game's pass is held: the gold ticket on its bottom-left corner, a
 *  pixel over the edge (the bottom-right is the cover's badge, the top EXPERIMENTAL's). */
@Composable
fun PassTicketCorner(game: String, cover: @Composable () -> Unit) {
    Box(contentAlignment = Alignment.BottomStart) {
        cover()
        if (Plus.holdsPass(game)) Box(Modifier.offset(-ui(Space.line), ui(Space.line))) { GoldTicket() }
    }
}

/** "It's yours", drawn once: the words that say so (the gold ticket before them for a pass). On a
 *  purchase's moment, its offer card (OfferCard's `yours`), two sparkles twinkle at their corners
 *  (Remove animations: the words alone). On the game's page (`PassHeld`) it stands still, with
 *  what the pass means under the words (`what`). */
@Composable
fun Yours(words: String, ticket: Boolean, what: String? = null, still: Boolean = false) {
    val theme = LocalTheme.current
    val quiet = still || reduceMotion()
    val said = if (what == null) words else "$words. $what"
    Box(Modifier.clearAndSetSemantics { contentDescription = said }) {
        PixelHStack(alignment = if (what == null) Alignment.CenterVertically else Alignment.Top, spacing = Space.gap) {
            if (ticket) GoldTicket()
            PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
                PixelText(words.uppercase(), face = PixelFace.Small, color = theme.amber)
                if (what != null) PixelText(what, face = PixelFace.Small, color = theme.muted)
            }
        }
        if (!quiet) {
            Box(Modifier.align(Alignment.TopStart).offset(-ui(Space.header), -ui(Space.header))) { Sparkle(0) }
            Box(Modifier.align(Alignment.BottomEnd).offset(ui(Space.header), ui(Space.header))) { Sparkle(SPARKLE_BEAT * 2) }
        }
    }
}

/** A twinkle's beat, in milliseconds. */
private const val SPARKLE_BEAT = 110L
private val SPARKLE_FRAMES = listOf(0, 1, 2, 1, 0)
private const val SPARKLE_TWINKLES = 3

/** A twinkle in three frames (tools/art.py, mark-sparkle-0…2): small, big, medium, big, small,
 *  then a rest, a few times over, in stepped beats like the READY TO PLAY! flash. */
@Composable
fun Sparkle(delayMs: Long) {
    var frame by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        repeat(SPARKLE_TWINKLES) {
            for (f in SPARKLE_FRAMES) { frame = f; delay(SPARKLE_BEAT) }
            frame = null
            delay(SPARKLE_BEAT * 2)
        }
    }
    val f = frame
    Box(Modifier.alpha(if (f == null) 0f else 1f)) { PixelImage("mark-sparkle-${f ?: 0}") }
}
