// Twin: TheEnd.swift
package app.apexx.pointyclicky.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.Palette
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.models.Completion
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.LocalLibrary
import kotlinx.coroutines.delay
import java.time.Instant

/** THE END (10 Dec 2026; docs/ipad/wireframes frames 26 and 27): a completed game's gold
 *  stamp across the foot of its box, wherever the box shows, the page's Completed line, and the
 *  card that celebrates a finish. Completion itself is the player's record (Completion). */
object EndWords {
    const val STAMP = "THE END"
    const val HEADING = "ADVENTURE COMPLETED"
    const val PLAY_AGAIN = "Play again"
    const val BACK = "Back to your collection"
    fun completed(d: Instant) = "Completed · ${Format.day(d)}"
    fun playedFinished(d: Instant) = "played · finished ${Format.day(d)}"
    fun finished(d: Instant) = "Finished ${Format.day(d)}"
    fun again(first: Instant) = "Finished again · first finished ${Format.day(first)}"
    /** A box's spoken label gets this after the game's name. */
    const val SPOKEN = ", completed"
    fun stampLabel(d: Instant) = "The end. Completed ${Format.day(d)}."
    const val STAMP_HINT = "Opens the completion card."
}

/** The gold THE END stamp (10 Dec 2026): one fixed pixel design, printed flat on the box
 *  like an old box's sticker, in the gold star's own colours (not the button yellow): a navy
 *  one-pixel outline, a gold body lit along its top and left and shaded along its bottom and right,
 *  the words in the app's small face at its native shape, two small glints. Drawn once by
 *  tools/art.py (mark-the-end, with the star's palette, STAR_PAL), so it is never stretched or
 *  squeezed; it scales only in whole pixels with the box's own scale (`unit`). On a 56-wide box it
 *  is 44 wide (79%), centred, 4 above the foot; a row's half-size box (28 wide) can't hold the line
 *  at one pixel, so there the same words stack (mark-the-end-small, 22 wide). `twinkle`: now and
 *  then the glints flare for a moment (the celebration and the card the stamp opens; never in a
 *  scrolling list), still with motion off. */
@Composable
fun EndStamp(modifier: Modifier = Modifier, small: Boolean = false, unit: Float = 1f, twinkle: Boolean = false) {
    val still = reduceMotion()
    var flared by remember { mutableStateOf(false) }
    LaunchedEffect(twinkle && !still) {
        if (!twinkle || still) { flared = false; return@LaunchedEffect }
        while (true) {      // view-only: the glints' own clock, gone with the stamp
            delay(EndStamp.EVERY_MS)
            flared = true
            delay(EndStamp.FLASH_MS)
            flared = false
        }
    }
    PixelImage("mark-the-end" + (if (small) "-small" else "") + (if (flared) "-twinkle" else ""), modifier, scale = unit)
}

object EndStamp {
    /** From the box's foot to the stamp's, in stamp pixels. */
    fun foot(small: Boolean): Float = if (small) 2f else 4f
    /** How long between twinkles, and how long one lasts. */
    const val EVERY_MS = 7000L
    const val FLASH_MS = 140L
}

/** Puts the stamp on a completed game's box (the one way every screen does it). `small`: a row's
 *  half-size box (28×39); `scale`: the box's own scale (UI pixels per image pixel), so the stamp's too. */
@Composable
fun EndStamped(game: Game, small: Boolean = false, scale: Float = 1f, box: @Composable () -> Unit) {
    val library = LocalLibrary.current
    Box(contentAlignment = Alignment.BottomCenter) {
        box()
        if (library.isCompleted(game)) EndStamp(Modifier.pad(Edges.Bottom, EndStamp.foot(small) * scale), small, scale)
    }
}

/** The page's line over the progress bar: ★ Completed · the first date. */
@Composable
fun CompletedLine(game: Game, modifier: Modifier = Modifier) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val first = library.completedOn(game) ?: return
    PixelHStack(modifier.semantics(mergeDescendants = true) {}, alignment = Alignment.CenterVertically, spacing = Space.gap) {
        PixelImage("mark-star-small")
        PixelText(EndWords.completed(first), face = PixelFace.Small, color = theme.gold)
    }
}

/** The card for a finish (frame 27). `Finished`: right after play reaches the walkthrough's end flag (Completion), over the shelf
 *  (RootView), the stamp landing on the box unless motion is off, one button on to the game's page.
 *  `Look`: the same card, still, opened by the stamp on the game's page, a dialog titled THE END, with its ✕. */
sealed interface TheEndMode {
    data class Finished(val finish: Completion.Finish) : TheEndMode
    data object Look : TheEndMode
}

@Composable
fun TheEndCard(game: Game, mode: TheEndMode, done: () -> Unit) {
    val still = reduceMotion()
    // One stamp-down, a beat after the card is up; still with motion off.
    val landing = remember { Animatable(if (mode is TheEndMode.Finished && !(mode.finish.again) && !still) 0f else 1f) }
    LaunchedEffect(Unit) { if (landing.value < 1f) landing.animateTo(1f, tween(LAND_MS, delayMillis = LAND_DELAY_MS, easing = EaseIn)) }
    when (mode) {
        is TheEndMode.Finished -> {
            BackHandler { done() }
            Box(Modifier.fillMaxSize().background(Palette.edgeDark)
                .clickable(remember { MutableInteractionSource() }, null) {}) {
                Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).pad(Edges.Vertical, Space.dialogMargin),
                        contentAlignment = Alignment.TopCenter) {
                        Words(game, mode, landing.value)
                    }
                    PixelButton(EndWords.BACK, Modifier.pad(Edges.Bottom, Space.dialogMargin), trailing = "chevron-right",
                        style = PixelButtonStyle.Primary, caps = true, action = done)
                }
            }
        }
        // A box you opened: its title bar says THE END and carries the ✕; the card's own words inside.
        TheEndMode.Look -> Overlay {
            PixelDialog(EndWords.STAMP, close = done) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { Words(game, mode, 1f) }
            }
        }
    }
}

/** How long the stamp takes to land, and the beat before it. */
private const val LAND_MS = 220
private const val LAND_DELAY_MS = 500
/** How far the stamp falls from, as a multiple of its size. */
private const val DROP = 1.8f

@Composable
private fun Words(game: Game, mode: TheEndMode, landed: Float) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val finish = (mode as? TheEndMode.Finished)?.finish
    val record = library.completion(game)
    val look = mode == TheEndMode.Look
    // The box on the card: twice its size; the look's, its own.
    val boxScale = if (look) 1f else 2f
    val (main, sub) = game.titleParts
    val played = if (look) (record?.played ?: library.playTime(game)) else library.playTime(game)
    val day = finish?.at ?: record?.first ?: Instant.now()
    val stamped = look || finish?.again == true || landed >= 1f
    val spoken = listOfNotNull(EndWords.HEADING, game.title,
        if (played > 0) Format.duration(played) + " " + EndWords.playedFinished(day) else EndWords.finished(day),
        if (finish?.again == true) record?.first?.let(EndWords::again) else null).joinToString(", ")
    PixelVStack(Modifier.pad(Edges.Horizontal, Space.screen).clearAndSetSemantics { contentDescription = spoken }, spacing = Space.screen) {
        PixelText(EndWords.HEADING, face = PixelFace.Small, color = theme.muted)
        Box(Modifier.pixelShadow(depth = Space.tight), contentAlignment = Alignment.BottomCenter) {
            PixelImage(game.cover, scale = boxScale)
            val s = 1f + (DROP - 1f) * (1f - landed)
            EndStamp(Modifier.pad(Edges.Bottom, EndStamp.foot(false) * boxScale)
                .graphicsLayer { scaleX = s; scaleY = s; alpha = landed }, unit = boxScale, twinkle = stamped)
        }
        PixelVStack(spacing = Space.tight) {
            PixelText(main.uppercase(), face = PixelFace.Display, scale = if (look) 1f else 2f, align = TextAlign.Center)
            if (sub != null) PixelText(sub, face = PixelFace.Small, color = theme.muted, align = TextAlign.Center)
        }
        if (played > 0) {
            PixelVStack(spacing = Space.tight) {
                PixelText(Format.duration(played).uppercase(), face = PixelFace.Display, scale = if (look) 1f else 2f, color = theme.gold)
                PixelText(EndWords.playedFinished(day), face = PixelFace.Small, color = theme.muted)
            }
        } else {
            PixelText(EndWords.finished(day), face = PixelFace.Small, color = theme.muted)
        }
        if (finish?.again == true) record?.first?.let {
            PixelText(EndWords.again(it), face = PixelFace.Small, color = theme.gold, align = TextAlign.Center)
        }
    }
}

/** The page's stamp: opens the completion card (TheEndCard's Look), spoken as the stamp. */
@Composable
fun Modifier.opensTheEnd(game: Game, open: (() -> Unit)?): Modifier {
    val first = LocalLibrary.current.completedOn(game)
    if (open == null || first == null) return this
    return clickable(onClickLabel = EndWords.STAMP_HINT, role = Role.Button) { open() }
        .semantics { contentDescription = EndWords.stampLabel(first) }
}

/** Start again's confirm: the game from the top, every save kept, where you are kept as a moment
 *  (Library.startNewGame). The page's Start a new game, every Play again and Rewind's very beginning
 *  (the page's and play's) ask it. `close`: the
 *  dialog goes (Not now, or before the deed); the deed is the dialog's own (startNewGame, then `play`). */
@Composable
fun StartAgainDialog(game: Game, close: () -> Unit, play: (Game, Int?) -> Unit) {
    val library = LocalLibrary.current
    ConfirmDialog("Start again?",
        if (library.savesInOwnMenu(game)) "${game.shortTitle} starts from the top. Every save you have is kept, in the game's own menu."
        else "${game.shortTitle} starts from the top. Every save you have is kept, and where you are now stays here as a kept moment to come back to.",
        keep = "Not now", deed = "Start again", icon = "play", cancel = close) { close(); library.startNewGame(game); play(game, null) }
}
