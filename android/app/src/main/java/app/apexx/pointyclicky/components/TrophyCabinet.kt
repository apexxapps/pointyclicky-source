// Twin: TrophyCabinet.swift
package app.apexx.pointyclicky.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.services.Installer
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalPx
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
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Assets
import app.apexx.pointyclicky.services.Feed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/** Library › THE END (15 Dec 2026, signed off in docs/wireframes/the-end, round 7: "a
 *  collection of memories rather than a record of completed games"): every game the player has
 *  finished, each one frame of film holding a still from its ending (FilmFrame), newest first
 *  completion first, two to a row on a phone and more as the width allows. At its head the trophy
 *  case (TrophyCase: the trophies by metal, the one held large with the count in its cup; Simon,
 *  18 Dec 2026, docs/wireframes/the-end/carousel1.html, round 4), kept compact: the frames are the
 *  reward. Nothing for games not finished (no empty places: a collection that grows, not a
 *  checklist), but before the first finish: the game closest to its ending (or a free classic to
 *  start) and one empty frame, the first ending's place. A finish is the player's for good
 *  (Completion): a game uninstalled, its saves deleted or started again keeps its frame. A frame
 *  opens its record (FilmRecord). `play`: the zero card's CONTINUE or PLAY.
 *
 *  The frame just added from THE END's reveal (Library.cabinetArrival) settles into its place. */
@Composable
fun TrophyCabinet(games: List<Game>, open: (Game) -> Unit, play: (Game, Int?) -> Unit) {
    val px = LocalPx.current
    // The count in the case; in development builds `-trophy-count <n>` shows any (two digits' room).
    val shown = DevArgs.value("-trophy-count")?.toIntOrNull() ?: games.size
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val n = TrophyCabinet.perRow(constraints.maxWidth / px)
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.screen) {
            // The case only with its trophies (a bundle file: never missing, but a case without them can't stand).
            if (Trophy.tiers.isNotEmpty()) TrophyCase(shown)
            if (shown == 0) {
                FirstTrophyCard(play)
                CabinetRow(n, listOf { FirstEndingFrame() })
            } else {
                PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = TrophyCabinet.GAP) {
                    for (row in games.chunked(n)) CabinetRow(n, row.map { game -> { CabinetFrame(game, open) } })
                }
            }
        }
    }
}

/** One row of `n` places, the first taken by `frames`: every frame one width, wherever it stands. */
@Composable
private fun CabinetRow(n: Int, frames: List<@Composable () -> Unit>) {
    PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = TrophyCabinet.GAP) {
        for (frame in frames) Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { frame() }
        repeat(n - frames.size) { Box(Modifier.weight(1f)) }
    }
}

object TrophyCabinet {
    /** The least gap between two frames, across and down: each frame an object of its own. */
    const val GAP = Space.screen
    /** How big the frame just added starts, before it shrinks into its place. */
    const val ARRIVING_SCALE = 1.8f

    /** How many frames stand in one row `width` UI pixels wide. */
    fun perRow(width: Float): Int = maxOf(1, ((width + GAP) / (FilmFrame.width(FilmFrame.SMALL) + GAP)).toInt())
}

/** One frame in the cabinet: a tap opens its record; the frame just added shown big a moment, then
 *  shrinking into its place. */
@Composable
private fun CabinetFrame(game: Game, open: (Game) -> Unit) {
    val library = LocalLibrary.current
    val still = reduceMotion()
    val arriving = library.cabinetArrival == game.id
    val scale = remember(game.id) { Animatable(if (arriving && !still) TrophyCabinet.ARRIVING_SCALE else 1f) }
    LaunchedEffect(arriving) {
        if (!arriving) return@LaunchedEffect
        if (still) { library.cabinetArrival = null; return@LaunchedEffect }
        scale.snapTo(TrophyCabinet.ARRIVING_SCALE)
        delay(ARRIVE_BEAT_MS)
        scale.animateTo(1f, spring(dampingRatio = ARRIVE_DAMPING, stiffness = Spring.StiffnessMediumLow))
        library.cabinetArrival = null
    }
    val first = library.completedOn(game)
    Box(Modifier.zIndex(if (scale.value > 1f) 1f else 0f)
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable { open(game) }
        .clearAndSetSemantics { contentDescription = first?.let { EndWords.frameLabel(game, it) } ?: game.title }) {
        FilmFrame(game, FilmFrame.SMALL)
    }
}

/** The beat before the frame just added settles, and its spring's give (iOS: `.spring(duration: 0.6, bounce: 0.2)`). */
private const val ARRIVE_BEAT_MS = 250L
private const val ARRIVE_DAMPING = 0.8f

/** THE END's trophies by metal (18 Dec 2026: his five, recoloured from his art, Art/trophy-<metal>):
 *  wood at 1, bronze at 5, silver at 10, gold at 25, platinum at 50 (tools/art.py's TROPHY_TIERS). The
 *  one held is the last whose milestone the count has reached; each cup has the box the count is centred
 *  in, in numerals of the metal's own outline (Art/trophies.json and mark-numeral-<metal>-*, written by
 *  tools/art.py with the pictures); each has its clear grey shape (trophy-<metal>-grey) for a trophy still to come. */
object Trophy {
    data class Tier(val from: Int, val metal: String, val box: Pair<Float, Float>) {
        val image: String get() = "trophy-$metal"
        val grey: String get() = "trophy-$metal-grey"
    }
    /** Every cup's box for the count, and every trophy's size, in image pixels. */
    const val BOX = 12f
    const val WIDTH = 64f
    const val HEIGHT = 48f
    /** Empty only if the bundle's file were missing: THE END then shows no case (TrophyCabinet). */
    val tiers: List<Tier> by lazy {
        runCatching {
            val a = JSONArray(Assets.text("Art/trophies.json") ?: "[]")
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i); val b = o.getJSONArray("box")
                Tier(o.getInt("from"), o.getString("metal"), b.getDouble(0).toFloat() to b.getDouble(1).toFloat())
            }
        }.getOrDefault(emptyList())
    }
    /** Which trophy `count` finishes hold (its place in `tiers`); null before the first. */
    fun held(count: Int): Int? = tiers.indexOfLast { it.from <= count }.takeIf { it >= 0 }
    /** The trophy a finish just won: the highest whose milestone the count crossed, from `before` (not
     *  reached) to `after` (reached). Usually the one it lands on; one count can pass two milestones when
     *  a finish found in hindsight (another save's journal) arrives with it. */
    fun won(before: Int, after: Int): Tier? = tiers.lastOrNull { before < it.from && it.from <= after }
}

/** One trophy, one pixel a pixel at `scale`, in its metal or its grey shape, with the count in its cup
 *  (the tens small, one digit large, centred in its box) when it's the one held. */
@Composable
fun TrophyCup(tier: Trophy.Tier, modifier: Modifier = Modifier, count: Int? = null, grey: Boolean = false, scale: Float = 1f) {
    Box(modifier.clearAndSetSemantics {}) {
        PixelImage(if (grey) tier.grey else tier.image, scale = scale)
        if (count != null) {
            val digits = count.toString()
            Box(Modifier.offset(ui(tier.box.first * scale), ui(tier.box.second * scale)).pixels(Trophy.BOX * scale, Trophy.BOX * scale),
                contentAlignment = Alignment.Center) {
                PixelHStack(spacing = Space.line * scale) {
                    for (d in digits) PixelImage("mark-numeral-${tier.metal}-${if (digits.length == 1) "large" else "small"}-$d", scale = scale)
                }
            }
        }
    }
}

/** THE END's case (18 Dec 2026; docs/wireframes/the-end/carousel1.html, round 4): the trophies in a
 *  row on a slide's mount, the one in front large in the middle, the others smaller (`SIDE`) and faded
 *  either side, each with its milestone under it: passed ones in their metal, ones still to come their grey
 *  shape. It opens on the one held, with the count in its cup; swipe, tap a side trophy or the arrows to
 *  step. Under the row the dots, the trophy's name and its line. Before the first finish: the wood trophy
 *  grey and still, and the first trophy's words. One adjustable element for TalkBack (iOS's
 *  `accessibilityAdjustableAction`: Compose's progress range with `setProgress`), spoken as its name and line. */
@Composable
fun TrophyCase(count: Int) {
    val theme = LocalTheme.current; val px = LocalPx.current
    val tiers = Trophy.tiers
    val held = Trophy.held(count) ?: 0
    /** The trophy in front; null, the one held. */
    var shown by rememberSaveable { mutableStateOf<Int?>(null) }
    val at = shown ?: held
    // Before the first finish there's nothing to step through yet.
    val first = count == 0
    fun go(i: Int) {
        if (first) return
        val to = i.coerceIn(0, tiers.size - 1)
        shown = if (to == held) null else to
    }
    // Dev: `-trophy-show <n>`: the case stepped to the trophy won at n (its milestone), for screenshots.
    LaunchedEffect(Unit) {
        DevArgs.value("-trophy-show")?.toIntOrNull()?.let { n -> tiers.indexOfFirst { it.from == n }.takeIf { it >= 0 }?.let(::go) }
    }
    val name = if (first) EndWords.FIRST_TROPHY else EndWords.trophyName(tiers[at])
    val line = when {
        first -> EndWords.FIRST_LINE
        at == held -> EndWords.held(count, tiers.getOrNull(at + 1))
        count >= tiers[at].from -> EndWords.earned(tiers[at])
        else -> EndWords.toCome(tiers[at])
    }
    val spoken = name.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } + ". " + line
    val swipe = px * TrophyCase.SWIPE
    // The swipe's handler outlives a composition: it steps from where the case is now.
    val stepBy by rememberUpdatedState<(Int) -> Unit> { d -> go(at + d) }
    PixelVStack(Modifier.fillMaxWidth().filmMount().pad(Edges.Vertical, Space.panel)
        .pointerInput(first) {
            if (first) return@pointerInput
            var dx = 0f; var dy = 0f
            detectDragGestures(onDragStart = { dx = 0f; dy = 0f }, onDragEnd = {
                if (abs(dx) > abs(dy) && abs(dx) >= swipe) stepBy(if (dx < 0) 1 else -1)
            }) { change, drag -> change.consume(); dx += drag.x; dy += drag.y }
        }
        .clearAndSetSemantics {
            contentDescription = spoken
            if (!first) {
                progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..(tiers.size - 1).toFloat(), maxOf(tiers.size - 2, 0))
                setProgress { v -> go(v.roundToInt()); true }
            }
        },
        spacing = Space.gap) {
        CaseStrip(tiers, at, held, count, first, ::go)
        PixelHStack(spacing = Space.gap) {
            for (i in tiers.indices) Box(Modifier.pixels(TrophyCase.DOT, TrophyCase.DOT).background(if (i == at) theme.gold else theme.dim))
        }
        PixelVStack(Modifier.pad(Edges.Horizontal, Space.screen), spacing = Space.line) {
            PixelText(name, face = PixelFace.Small, color = theme.muted)
            PixelText(line, face = PixelFace.Small, color = theme.gold, align = TextAlign.Center)
        }
    }
}

object TrophyCase {
    /** A side trophy's size (the wireframe's ≈0.42, at a whole number of screen pixels) and its fade. */
    const val SIDE = 0.5f
    const val FADE = 0.7f
    /** From one trophy's middle to the next, in UI pixels. */
    const val PITCH = 52f
    /** A dot's size, in UI pixels. */
    const val DOT = 3f
    /** How far a swipe goes before it steps, in UI pixels (iOS's 20 points: 10 of its 2-point pixels). */
    const val SWIPE = 10f
}

/** The trophies in their row, the one in front in the middle; the arrows at the ends. The row is wider
 *  than the case: it lies over one slot's room, so it never widens the column it's in. */
@Composable
private fun CaseStrip(tiers: List<Trophy.Tier>, at: Int, held: Int, count: Int, first: Boolean, go: (Int) -> Unit) {
    val theme = LocalTheme.current; val px = LocalPx.current
    val shift by animateFloatAsState(px * TrophyCase.PITCH * ((tiers.size - 1) / 2f - at), CASE_SPRING, label = "case")
    Box(Modifier.fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
        PixelHStack(Modifier.wrapContentWidth(unbounded = true).offset { IntOffset(shift.roundToInt(), 0) }, spacing = 0f) {
            for (i in tiers.indices) CaseSlot(tiers[i], front = i == at, held = i == held, count, first) { go(i) }
        }
        if (!first) {
            PixelHStack(Modifier.fillMaxWidth(), spacing = 0f) {
                CaseArrow("chevron-left", at > 0) { go(at - 1) }
                PixelSpacer()
                CaseArrow("chevron-right", at < tiers.size - 1) { go(at + 1) }
            }
        }
    }
}

/** The case's step (iOS: `.spring(duration: 0.35, bounce: 0.3)`). */
private val CASE_SPRING = spring<Float>(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)

@Composable
private fun CaseSlot(tier: Trophy.Tier, front: Boolean, held: Boolean, count: Int, first: Boolean, tap: () -> Unit) {
    val theme = LocalTheme.current
    val scale by animateFloatAsState(if (front) 1f else TrophyCase.SIDE, CASE_SPRING, label = "slot")
    PixelVStack(Modifier.pixels(width = TrophyCase.PITCH).alpha(if (front) 1f else TrophyCase.FADE)
        .then(if (!front && !first) Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = tap) else Modifier),
        spacing = Space.tight) {
        Box(Modifier.pixels(Trophy.WIDTH * scale, Trophy.HEIGHT * scale), contentAlignment = Alignment.Center) {
            TrophyCup(tier, Modifier.wrapContentSize(unbounded = true).graphicsLayer { scaleX = scale; scaleY = scale },
                count = if (held && !first) count else null, grey = count < tier.from)
        }
        PixelText("${tier.from}", Modifier.alpha(if (front) 0f else 1f), face = PixelFace.Small, color = theme.muted)
    }
}

/** An arrow at the strip's end. Not an element of its own: the case is one adjustable element, and
 *  TalkBack steps it by swiping up and down. */
@Composable
private fun CaseArrow(icon: String, enabled: Boolean, action: () -> Unit) {
    val theme = LocalTheme.current
    Box(Modifier.then(if (enabled) Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = action) else Modifier)
        .pad(Space.screen)) {
        PixelIcon(icon, color = if (enabled) theme.muted else theme.dim)
    }
}

/** Before the first finish, under the case (18 Dec 2026, the wireframe's D and E): the game in play
 *  closest to its ending (the furthest along of the started ones: its box, name, chapter, bar and
 *  percentage, CONTINUE), or with nothing started a free classic to start (the first of Installer.freeOffer
 *  not finished: PLAY, which brings it in first if it isn't here, as Home's pick does). No time to go: it isn't measured. */
@Composable
fun FirstTrophyCard(play: (Game, Int?) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    // The started game furthest along whose playthrough hasn't reached its ending; in development builds
    // `-trophy-start` shows the free classic instead, as if nothing were started.
    val closest = if (DevArgs.has("-trophy-start")) null
        else library.games.filter { library.started(it) && !library.playthroughFinished(it) }.maxByOrNull { library.progress(it) }
    val offer = Installer.freeOffer.mapNotNull(Catalog::game)
    val free = offer.firstOrNull { !library.isCompleted(it) } ?: offer.firstOrNull()
    if (closest != null) {
        FirstCard(closest, EndWords.CLOSEST, lines = {
            SaveStoryLines(library.continueSave(closest), compact = true)
            ProgressLine(closest, ProgressStyle.Slim)
        }) { ContinueButton(closest, play) }
    } else if (free != null) {
        FirstCard(free, EndWords.START_HERE, lines = {
            PixelText(if (free.hours.isEmpty()) EndWords.FREE_WITH else "${EndWords.FREE_WITH} · ${free.hours}", face = PixelFace.Small, color = theme.muted)
            PixelText(EndWords.ONE_ENDING_AWAY, face = PixelFace.Small, color = theme.muted)
        }) { ContinueButton(free, play, bringIn = { Installer.pick(free, library) }) }
    }
}

/** The card: the box (it opens the game's page), the kicker, the name, the lines, the button. */
@Composable
private fun FirstCard(game: Game, kicker: String, lines: @Composable () -> Unit, button: @Composable () -> Unit) {
    val theme = LocalTheme.current
    val openRoute = LocalOpenRoute.current
    Box(Modifier.fillMaxWidth().pixelShadow(depth = Space.line)) {
        PixelHStack(Modifier.pixelCard(), alignment = Alignment.Top, spacing = Space.panel) {
            Box(Modifier.clickable { openRoute("game:${game.id}") }) {   // no words of its own, as iOS's NavigationLink round the cover
                Box(Modifier.pixelShadow(depth = Space.line)) { CoverFill(game.smallCover, null) }
            }
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.gap) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
                    PixelText(kicker, face = PixelFace.Small, color = theme.muted)
                    PixelText(game.shortTitle, color = theme.cream, maxLines = 1)
                    lines()
                }
                button()
            }
        }
    }
}

/** The first ending's place, before there is one (the wireframe's D and E): one frame of film, empty and
 *  quiet, the size of every frame in the cabinet. */
@Composable
fun FirstEndingFrame() {
    val theme = LocalTheme.current
    Box(Modifier.alpha(FIRST_ENDING_FADE).pixels(width = FilmFrame.width(FilmFrame.SMALL)).filmMount().pad(FilmFrame.MOUNT)
        .clearAndSetSemantics { contentDescription = EndWords.FIRST_ENDING }) {
        FilmStrip(FilmFrame.SMALL) {
            Box(Modifier.fillMaxSize().background(Palette.filmBase), contentAlignment = Alignment.Center) {
                PixelText(EndWords.FIRST_ENDING, face = PixelFace.Small, color = theme.dim, align = TextAlign.Center)
            }
        }
    }
}

/** How far the first ending's place is faded: a place, not a frame. */
private const val FIRST_ENDING_FADE = 0.6f

/** One finished game as a frame of film: an almost-black slide mount with a light edge, the film (its
 *  sprocket holes along the top and bottom, kept dark) holding the ending's still at the game's own
 *  sharp scale (`scale` UI pixels to an image pixel: the game picture's zoom, not the UI's), the
 *  game's name in cream and the day it was first finished in gold under it. A game whose still isn't
 *  chosen yet shows the film unexposed. `develop`: the picture's develop (the reveal), 0 dark, 1 as it
 *  is; `shimmer`: the reveal's band of gold light across the picture, 0…1 of its width, null when none. */
@Composable
fun FilmFrame(game: Game, scale: Float, develop: Float = 1f, shimmer: Float? = null) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    PixelVStack(Modifier.pixels(width = FilmFrame.width(scale)).filmMount().pad(Edges.Horizontal, FilmFrame.MOUNT).pad(Edges.Top, FilmFrame.MOUNT),
        spacing = 0f) {
        FilmStrip(scale) { FilmPicture(game, scale, develop, shimmer) }
        PixelVStack(Modifier.pad(Edges.Vertical, Space.line), spacing = 0f) {
            // Two lines' room for every name, so the frames in a row stand level; a one-line name in its middle (iOS's ZStack).
            Box(contentAlignment = Alignment.Center) {
                PixelText("\n", Modifier.alpha(0f).clearAndSetSemantics {}, face = PixelFace.Small)
                PixelText(game.shortTitle, face = PixelFace.Small, color = theme.cream, align = TextAlign.Center, maxLines = 2)
            }
            library.completedOn(game)?.let { PixelText(Format.day(it), face = PixelFace.Small, color = Palette.amber) }
        }
    }
}

object FilmFrame {
    /** The cabinet's frames: an image pixel half a UI pixel (two to a row on a phone); the reveal and a frame opened: one. */
    const val SMALL = 0.5f
    const val LARGE = 1f
    /** Every still's size in image pixels (tools/endframe.py: all the full screen's 16:10). */
    const val STILL_WIDTH = 160f
    const val STILL_HEIGHT = 100f
    /** The mount round the film, and the film's edge round the picture, in UI pixels. */
    const val MOUNT = Space.tight
    const val EDGE = Space.line * 2
    /** A row of sprocket holes: its height, and each hole's size and pitch, in UI pixels. */
    const val HOLES = 6f
    const val HOLE_W = 4f
    const val HOLE_H = 2f
    const val PITCH = 8f

    fun stillWidth(scale: Float) = STILL_WIDTH * scale
    /** A frame's width at a scale, in UI pixels. */
    fun width(scale: Float): Float = STILL_WIDTH * scale + 2 * (EDGE + MOUNT)

    /** The game's still as the feed names it (content-hashed); in development builds also by its plain
     *  name (endframe-<id>, dropped into the covers folder before the feed carries it). */
    fun stillName(game: Game): String? {
        game.endFrame?.let { if (Feed.image(it) != null) return it }
        if (app.apexx.pointyclicky.BuildConfig.DEBUG && Feed.image("endframe-${game.id}") != null) return "endframe-${game.id}"
        return null
    }
}

/** The still (or, until one is chosen, the film's own dark), developing and lit. */
@Composable
private fun FilmPicture(game: Game, scale: Float, develop: Float, shimmer: Float?) {
    val theme = LocalTheme.current; val px = LocalPx.current
    val still = FilmFrame.stillName(game)
    Box(Modifier.pixels(FilmFrame.STILL_WIDTH * scale, FilmFrame.STILL_HEIGHT * scale).clipToBounds()
        .graphicsLayer { if (develop < 1f) renderEffect = developEffect(develop) }
        .drawWithContent {
            drawContent()
            // The reveal's band of gold light: amber, cream, amber, each `tight` wide, crossing once.
            val s = shimmer ?: return@drawWithContent
            val band = px * Space.tight
            var x = s * size.width - band * 1.5f
            for (c in listOf(Palette.amber, Palette.cream, Palette.amber)) {
                drawRect(c, Offset(x, 0f), Size(band, size.height), blendMode = BlendMode.Plus)
                x += band
            }
        }, contentAlignment = Alignment.Center) {
        if (still != null) PixelImage(still, scale = scale)
        else {
            // No still chosen yet: the film unexposed, never the box (it read as a missing picture),
            // with a quiet word so it doesn't read as a picture that failed to load.
            Box(Modifier.fillMaxSize().background(Palette.filmBase), contentAlignment = Alignment.Center) {
                PixelText(EndWords.AWAITING_FRAME.uppercase(), face = PixelFace.Small, color = theme.dim)
            }
        }
    }
}

/** SwiftUI's `.brightness(d - 1).saturation(d)` as one colour matrix: grey by `1 - d`, then darker by it. */
private fun developEffect(d: Float): androidx.compose.ui.graphics.RenderEffect {
    val m = android.graphics.ColorMatrix().apply { setSaturation(d) }
    val shift = android.graphics.ColorMatrix(floatArrayOf(
        1f, 0f, 0f, 0f, (d - 1f) * 255f,
        0f, 1f, 0f, 0f, (d - 1f) * 255f,
        0f, 0f, 1f, 0f, (d - 1f) * 255f,
        0f, 0f, 0f, 1f, 0f))
    m.postConcat(shift)
    return RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(m)).asComposeRenderEffect()
}

/** The film itself, the one way it is drawn (a finished game's frame and the first ending's empty place):
 *  a row of sprocket holes, the picture (`content`, one still's size at `scale`), the holes again, inside
 *  the film's dark edge. */
@Composable
private fun FilmStrip(scale: Float, content: @Composable () -> Unit) {
    PixelVStack(Modifier.background(Palette.filmBase).pad(Edges.Horizontal, FilmFrame.EDGE), spacing = 0f) {
        Sprockets(FilmFrame.stillWidth(scale))
        Box(Modifier.pixels(FilmFrame.STILL_WIDTH * scale, FilmFrame.STILL_HEIGHT * scale).clipToBounds()) { content() }
        Sprockets(FilmFrame.stillWidth(scale))
    }
}

/** A slide's mount, the one way it is drawn (a frame's and the trophy's header): the mount's dark,
 *  its light top and left edges one pixel wide, its shadow. */
@Composable
fun Modifier.filmMount(): Modifier {
    val px = LocalPx.current
    return pixelShadow(depth = Space.line).background(Palette.filmMount).drawWithContent {
        drawContent()
        drawRect(Palette.filmEdge, Offset.Zero, Size(size.width, px))
        drawRect(Palette.filmEdge, Offset.Zero, Size(px, size.height))
    }
}

/** A row of sprocket holes across the film. */
@Composable
private fun Sprockets(width: Float) {
    val px = LocalPx.current
    Canvas(Modifier.pixels(width, FilmFrame.HOLES).clearAndSetSemantics {}) {
        val w = FilmFrame.HOLE_W * px; val h = FilmFrame.HOLE_H * px; val step = FilmFrame.PITCH * px
        var x = (step - w) / 2
        val y = (size.height - h) / 2
        while (x + w <= size.width + 0.5f) {
            drawRect(Palette.filmHole, Offset(x, y), Size(w, h))
            x += step
        }
    }
}

/** Something drawn over the shelf that leaves the tray in sight is up (a frame's record): the tray
 *  is hidden from TalkBack meanwhile, as iOS's `.isModal` hides it from VoiceOver (Twin's mapping: what
 *  a sheet covers is read no more). Counted, so two never clear each other. */
object OverShelf { var count by mutableIntStateOf(0) }

/** A frame opened from the cabinet (Simon's reviewer, 16 Dec 2026: "let the collectible itself be the
 *  window"): no dialog round it, the frame large on the dark, the game's record under it (the day first
 *  finished, the time it took), then Share (the frame as a picture: ShareCard) and its page. Closed by
 *  its ✕ or a tap on the dark, as every box is (STYLE.md, "One close"), and by system Back. */
@Composable
fun FilmRecord(game: Game, close: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val openRoute = LocalOpenRoute.current
    BackHandler { close() }
    DisposableEffect(Unit) { OverShelf.count++; onDispose { OverShelf.count-- } }
    Box(Modifier.fillMaxSize().background(Palette.edgeDark).clickable(remember { MutableInteractionSource() }, null) { close() },
        contentAlignment = Alignment.Center) {
        Box(Modifier.safeDrawingPadding()) {
            PixelVStack(Modifier.clickable(remember { MutableInteractionSource() }, null) {}, spacing = Space.screen) {
                FilmFrame(game, FilmFrame.LARGE)
                PixelVStack(Modifier.pixels(width = FilmFrame.width(FilmFrame.LARGE)), spacing = Space.tight) {
                    library.completedOn(game)?.let { RecordRow(EndWords.FINISHED_LABEL, Format.day(it)) }
                    val played = library.playedToFinish(game)
                    if (played > 0) RecordRow(EndWords.PLAYED_LABEL, Format.duration(played))
                }
                PixelHStack(spacing = Space.gap) {
                    ShareFrameButton(game)
                    PixelButton(EndWords.GAME_PAGE, trailing = "chevron-right", style = PixelButtonStyle.Primary) {
                        close()
                        openRoute("game:${game.id}")
                    }
                }
            }
            Box(Modifier.align(Alignment.TopEnd).offset(y = -ui(Space.dialogMargin * 2))) { CloseButton(outside = false, action = close) }
        }
    }
}

@Composable
private fun RecordRow(label: String, value: String) {
    val theme = LocalTheme.current
    PixelHStack(Modifier.fillMaxWidth()) {
        PixelText(label, Modifier.weight(1f), face = PixelFace.Small, color = theme.muted)
        PixelText(value, face = PixelFace.Small, color = Palette.amber)
    }
}

/** Share a game's frame (16 Dec 2026): ShareCard as a picture with a line saying where it's
 *  from, through the phone's share sheet (Android's own: Twin's mapping, `ShareLink` → the system's
 *  chooser). On the reveal, beside its way on, and on a frame opened. The card is drawn where it
 *  takes no room and shows nowhere (recorded into a layer, never drawn), and made a picture when pressed. */
@Composable
fun ShareFrameButton(game: Game) {
    val context = LocalContext.current
    val layer = rememberGraphicsLayer()
    Box {
        // The card, laid out at its own size but taking none here and never drawn: only recorded.
        Box(Modifier
            .layout { m, _ -> val p = m.measure(Constraints()); layout(0, 0) { p.place(0, 0) } }
            .drawWithContent { layer.record { this@drawWithContent.drawContent() } }
            .clearAndSetSemantics {}) { ShareCard(game) }
        PixelButton(EndWords.SHARE, icon = "share", style = PixelButtonStyle.Secondary, caps = true) {
            AppWork.launch("share a frame") {
                val png = withContext(Dispatchers.IO) { File(context.cacheDir, "share").apply { mkdirs() }.resolve("the-end-${game.id}.png") }
                val bitmap = layer.toImageBitmap().asAndroidBitmap()
                withContext(Dispatchers.IO) { png.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".share", png)
                val send = Intent(Intent.ACTION_SEND).setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_TEXT, EndWords.shareMessage(game.title))
                    .putExtra(Intent.EXTRA_TITLE, game.title)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, game.title))
            }
        }
    }
    // Dev: `-share-card`: the picture it would send, in the dev mailbox's share-card.png.
    LaunchedEffect(Unit) {
        if (!DevArgs.has("-share-card")) return@LaunchedEffect
        delay(SHARE_CARD_WAIT_MS)      // view-only: the layer is recorded by the first frames
        val bitmap = layer.toImageBitmap().asAndroidBitmap()
        withContext(Dispatchers.IO) { File(Paths.documents, "share-card.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
}

/** `-share-card`'s wait for the card's first recording. */
private const val SHARE_CARD_WAIT_MS = 1500L

/** A frame as a picture to share (16 Dec 2026: "free marketing"): THE END over the game's frame
 *  (its name and the day it was finished on the mount) on the dark, the logo and the site's name at its
 *  foot, so a shared ending always says where it came from. */
@Composable
fun ShareCard(game: Game) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.background(Palette.edgeDark).pad(Space.dialogMargin), spacing = Space.screen) {
        PixelText(EndWords.STAMP, face = PixelFace.Display, scale = 2f, color = theme.gold)
        FilmFrame(game, FilmFrame.LARGE)
        PixelImage("brand-logo-wide")
        PixelText(EndWords.SITE, face = PixelFace.Small, color = theme.cream)
    }
}
