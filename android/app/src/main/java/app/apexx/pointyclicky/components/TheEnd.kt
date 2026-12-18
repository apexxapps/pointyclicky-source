// Twin: TheEnd.swift
package app.apexx.pointyclicky.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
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
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Completion
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** THE END (10 Dec 2026; docs/ipad/wireframes frames 26 and 27): a completed game's gold
 *  stamp across the foot of its box, wherever the box shows, the page's Completed line, the reveal
 *  that greets a finish and the card the stamp opens. Completion itself is the player's record (Completion). */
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
    /** Library's THE END tab (TrophyCabinet). Just its word, no score (15 Dec 2026: "the out of
     *  is irrelevant, this stuff stays with you no matter what is in your library"). */
    const val TAB = "The end"
    /** The trophies by metal (TrophyCase, TrophyMoment; 18 Dec 2026; the copy editor's, 18 Dec
     *  2026): a trophy's name, and the line under it: the one held, one passed, one still to come. */
    fun trophyName(tier: Trophy.Tier) = "${tier.metal.uppercase()} TROPHY"
    fun held(n: Int, next: Trophy.Tier?) = next?.let { "$n finished · ${it.from - n} more for ${it.metal}" } ?: "$n finished · the whole set"
    fun earned(tier: Trophy.Tier) = "Earned at ${tier.from}"
    fun toCome(tier: Trophy.Tier) = "Finish ${tier.from} adventures to win it"
    /** The case with nothing finished yet, the card under it (the game closest to its ending, or a free
     *  classic to start) and its one empty frame. */
    const val FIRST_TROPHY = "YOUR FIRST TROPHY"
    const val FIRST_LINE = "Every adventure deserves an ending"
    const val CLOSEST = "CLOSEST TO THE END"
    const val START_HERE = "START HERE"
    const val FREE_WITH = "Free with PointyClicky"
    const val ONE_ENDING_AWAY = "Your first trophy is one ending away"
    const val FIRST_ENDING = "Your first ending"
    /** A new trophy's moment (TrophyMoment): its line, by its milestone, and what TalkBack says. */
    fun won(tier: Trophy.Tier) = when (tier.from) {
        1 -> "Your first adventure, finished"
        5 -> "Five adventures finished"
        10 -> "Ten adventures finished"
        25 -> "Twenty-five adventures finished"
        50 -> "Fifty adventures, the whole set"
        else -> "${tier.from} adventures finished"
    }
    fun newTrophy(tier: Trophy.Tier) = "New trophy: ${tier.metal.replaceFirstChar { it.uppercase() }}. ${won(tier)}"
    /** The reveal's way on, beside Share (TheEndCard), and a frame's record's (FilmRecord). */
    const val SEE_COLLECTION = "See your collection"
    const val GAME_PAGE = "Game page"
    /** The frame with no still yet (FilmFrame), and sharing a frame (FilmRecord, ShareCard). */
    const val AWAITING_FRAME = "Frame on its way"
    const val SHARE = "Share"
    fun shareMessage(title: String) = "I finished $title. This is its ending, from my PointyClicky collection. $SITE"
    const val SITE = AppLinks.HOST
    const val FINISHED_LABEL = "Finished"
    const val PLAYED_LABEL = "Played"
    /** A frame of film (the cabinet's and the reveal's), as TalkBack says it. */
    fun frameLabel(game: Game, d: Instant) = "${game.title}. Completed ${Format.day(d)}."
}

/** The gold THE END stamp (10 Dec 2026): one fixed pixel design, printed flat on the box
 *  like an old box's sticker, in the gold star's own colours (not the button yellow): a navy
 *  one-pixel outline, a gold body lit along its top and left and shaded along its bottom and right,
 *  the words in the app's small face at its native shape, two small glints. Drawn once by
 *  tools/art.py (mark-the-end, with the star's palette, STAR_PAL), so it is never stretched or
 *  squeezed; it scales only in whole pixels with the box's own scale (`unit`). On a 56-wide box it
 *  is 44 wide (79%), centred, 4 above the foot; a row's half-size box (28 wide) can't hold the line
 *  at one pixel, so there the same words stack (mark-the-end-small, 22 wide). `twinkle`: now and
 *  then the glints flare for a moment (the card the page's stamp opens; never in a scrolling list),
 *  still with motion off. */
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

/** THE END's two moments. `Finished`: right after play reaches the walkthrough's end flag
 *  (Completion), over the shelf (RootView), the reveal: the ending's frame developing on the dark,
 *  then Share and the way to the collection (Library › THE END), by a new trophy's moment
 *  (TrophyMoment) when the finish crossed a milestone. `Look`: the card the stamp on the
 *  game's page opens (frame 27), a dialog titled THE END with its ✕: the box, the time it took, the
 *  day first finished. */
sealed interface TheEndMode {
    data class Finished(val finish: Completion.Finish) : TheEndMode
    data object Look : TheEndMode
}

@Composable
fun TheEndCard(game: Game, mode: TheEndMode, done: () -> Unit) {
    when (mode) {
        is TheEndMode.Finished -> {
            // A finish that won a trophy: its own moment after the reveal, then the collection (TrophyMoment).
            var trophy by remember { mutableStateOf<Trophy.Tier?>(null) }
            Crossfade(trophy, animationSpec = tween(TROPHY_FADE_MS), label = "trophy") { won ->
                if (won != null) TrophyMoment(won, done) else Reveal(game, mode.finish, done) { trophy = it }
            }
        }
        // A box you opened: its title bar says THE END and carries the ✕; the card's own words inside.
        TheEndMode.Look -> Overlay {
            PixelDialog(EndWords.STAMP, close = done) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { Words(game) }
            }
        }
    }
}

/** THE END's reveal (15 Dec 2026): the ending's frame develops out of the dark, a gold shimmer
 *  crosses it once with a chime, then Share and See your collection. Only here, on a finish. With motion
 *  off the frame is simply there, with its chime and its buttons. System Back is the way on (the card is
 *  seen once: Back leaving it with the collection unopened would show it never again). */
@Composable
private fun Reveal(game: Game, finish: Completion.Finish, done: () -> Unit, won: (Trophy.Tier) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val still = reduceMotion()
    val develop = remember { Animatable(if (still) 1f else 0f) }
    var shimmer by remember { mutableStateOf<Float?>(null) }
    val ready = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (still) { Sfx.play(Sfx.Chime); return@LaunchedEffect }
        delay(REVEAL_DARK_MS)
        launch { develop.animateTo(1f, tween(DEVELOP_MS, easing = EaseOut)) }     // view-only: the reveal's own clock
        delay(DEVELOPED_MS)
        Sfx.play(Sfx.Chime)
        val band = Animatable(0f)
        launch { snapshotFlow { band.value }.collect { shimmer = it } }    // view-only: the band follows its clock
        band.animateTo(1f, tween(SHIMMER_MS, easing = LinearEasing))
        delay(SHIMMER_TAIL_MS)
        shimmer = null
        ready.animateTo(1f, tween(READY_MS, easing = EaseOut))
    }
    // A milestone crossed since the finish began (1, 5, 10, 25, 50; the highest if two): the new
    // trophy's moment before the collection. A replay crosses none, unless a finish found in hindsight came with it.
    fun onward() { Trophy.won(finish.before, library.finishedGames.size)?.let(won) ?: done() }
    BackHandler { if (ready.value >= 1f) onward() }
    Box(Modifier.fillMaxSize().background(Palette.edgeDark).clickable(remember { MutableInteractionSource() }, null) {}
        .semantics { isTraversalGroup = true }) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val tall = maxHeight
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                // In the middle of the screen when it fits, as a card's moment should be.
                Column(Modifier.fillMaxWidth().heightIn(min = tall).pad(Edges.Vertical, Space.dialogMargin),
                    Arrangement.spacedBy(ui(Space.screen), Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    PixelText(EndWords.STAMP, face = PixelFace.Display, scale = 2f, color = theme.gold)
                    Box(Modifier.clearAndSetSemantics { contentDescription = EndWords.frameLabel(game, finish.at) }) {
                        FilmFrame(game, FilmFrame.LARGE, develop.value, shimmer)
                    }
                    if (finish.again) library.completion(game)?.first?.let {
                        PixelText(EndWords.again(it), face = PixelFace.Small, color = theme.gold, align = TextAlign.Center)
                    }
                    // Under the frame (Simon's reviewer, 16 Dec 2026): Share, the moment it's most worth
                    // sharing, and the way to the collection. Nothing to claim (16 Dec 2026: "don't
                    // they simply earn it?"): the finish was kept the moment the game ended.
                    // Side by side where they fit inside the screen's margin; else one above the other
                    // (the closed Duo's narrow cover: proof, 16 Dec 2026). Never near an edge.
                    val on = ready.value >= 1f
                    val buttons: @Composable () -> Unit = {
                        ShareFrameButton(game)
                        PixelButton(if (finish.again) EndWords.BACK else EndWords.SEE_COLLECTION, trailing = "chevron-right",
                            style = PixelButtonStyle.Primary, caps = true, enabled = on) { onward() }
                    }
                    val beside: @Composable () -> Unit = { PixelHStack(spacing = Space.gap) { buttons() } }
                    FirstThatFits(Modifier.pad(Edges.Horizontal, Space.screen).alpha(ready.value)
                        .then(if (on) Modifier else Modifier.clearAndSetSemantics {}),
                        probe = beside, first = beside, then = { PixelVStack(spacing = Space.gap) { buttons() } })
                }
            }
        }
    }
}

/** The reveal's clock: dark a moment, developing, the shimmer's crossing and its tail, the buttons coming up. */
private const val REVEAL_DARK_MS = 500L
private const val DEVELOP_MS = 1200
private const val DEVELOPED_MS = 1300L
private const val SHIMMER_MS = 600
private const val SHIMMER_TAIL_MS = 50L
private const val READY_MS = 300
/** The reveal giving way to a new trophy's moment (iOS: `.easeInOut(duration: 0.4)`). */
private const val TROPHY_FADE_MS = 400

/** The look's card: the box at its own size with its stamp twinkling, the name, the time it took and
 *  the day first finished. */
@Composable
private fun Words(game: Game) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val (main, sub) = game.titleParts
    val played = library.playedToFinish(game)
    val day = library.completion(game)?.first ?: Instant.now()
    val spoken = listOfNotNull(EndWords.HEADING, game.title,
        if (played > 0) Format.duration(played) + " " + EndWords.playedFinished(day) else EndWords.finished(day)).joinToString(", ")
    PixelVStack(Modifier.pad(Edges.Horizontal, Space.screen).clearAndSetSemantics { contentDescription = spoken }, spacing = Space.screen) {
        PixelText(EndWords.HEADING, face = PixelFace.Small, color = theme.muted)
        Box(Modifier.pixelShadow(depth = Space.tight), contentAlignment = Alignment.BottomCenter) {
            PixelImage(game.cover)
            EndStamp(Modifier.pad(Edges.Bottom, EndStamp.foot(false)), twinkle = true)
        }
        PixelVStack(spacing = Space.tight) {
            PixelText(main.uppercase(), face = PixelFace.Display, align = TextAlign.Center)
            if (sub != null) PixelText(sub, face = PixelFace.Small, color = theme.muted, align = TextAlign.Center)
        }
        if (played > 0) {
            PixelVStack(spacing = Space.tight) {
                PixelText(Format.duration(played).uppercase(), face = PixelFace.Display, color = theme.gold)
                PixelText(EndWords.playedFinished(day), face = PixelFace.Small, color = theme.muted)
            }
        } else {
            PixelText(EndWords.finished(day), face = PixelFace.Small, color = theme.muted)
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
