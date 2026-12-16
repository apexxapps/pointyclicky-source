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
 *  completion first, two to a row on a phone and more as the width allows. At its head one gold
 *  trophy with the count on it. Nothing for games not finished (no empty places: a collection that
 *  grows, not a checklist). A finish is the player's for good (Completion): a game uninstalled, its
 *  saves deleted or started again keeps its frame. A frame opens its record (FilmRecord).
 *
 *  The frame just added from THE END's reveal (Library.cabinetArrival) settles into its place. */
@Composable
fun TrophyCabinet(games: List<Game>, open: (Game) -> Unit) {
    val theme = LocalTheme.current; val px = LocalPx.current
    if (games.isEmpty()) {
        PixelText(EndWords.EMPTY, color = theme.muted)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val n = TrophyCabinet.perRow(constraints.maxWidth / px)
        val rows = games.chunked(n)
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.screen) {
            CabinetHeader(games.size)
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = TrophyCabinet.GAP) {
                for (row in rows) {
                    PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = TrophyCabinet.GAP) {
                        for (game in row) Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { CabinetFrame(game, open) }
                        repeat(n - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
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

/** The count, on the trophy, and what it counts under it: one centred piece, a small monument to the
 *  collection (Simon's review, 15 Dec 2026), on a slide's mount, as every frame is (filmMount). */
@Composable
private fun CabinetHeader(count: Int) {
    val theme = LocalTheme.current
    // The count on the trophy; in development builds `-trophy-count <n>` shows any (two digits' room).
    val shown = DevArgs.value("-trophy-count")?.toIntOrNull() ?: count
    val tier = Trophy.tier(shown)
    PixelVStack(Modifier.fillMaxWidth().filmMount().pad(Edges.Vertical, Space.panel)
        .clearAndSetSemantics { contentDescription = "$shown " + EndWords.collected(shown) },
        spacing = Space.tight) {
        Box {
            PixelImage(tier.image)
            // The count centred in the cup's box, in the trophies' own numerals (tools/art.py), one
            // pixel a pixel: one digit large, the tens small.
            val digits = shown.toString()
            Box(Modifier.offset(ui(tier.box.first), ui(tier.box.second)).pixels(Trophy.BOX, Trophy.BOX), contentAlignment = Alignment.Center) {
                PixelHStack(spacing = Space.line) {
                    for (d in digits) PixelImage("mark-numeral-${if (digits.length == 1) "large" else "small"}-$d")
                }
            }
        }
        PixelText(EndWords.collected(shown).uppercase(), face = PixelFace.Small, color = theme.muted)
    }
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

/** THE END's trophy grows with the collection (16 Dec 2026: five of his own, Art/trophy-*):
 *  the last whose milestone the count has reached (tools/art.py's TROPHY_TIERS), with the box in its
 *  cup the count is centred in (Art/trophies.json, written by tools/art.py with the pictures). */
object Trophy {
    data class Tier(val from: Int, val image: String, val box: Pair<Float, Float>)
    /** Every cup's box for the count, in UI pixels. */
    const val BOX = 12f
    val tiers: List<Tier> by lazy {
        runCatching {
            val a = JSONArray(Assets.text("Art/trophies.json") ?: "[]")
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i); val b = o.getJSONArray("box")
                Tier(o.getInt("from"), o.getString("image"), b.getDouble(0).toFloat() to b.getDouble(1).toFloat())
            }
        }.getOrDefault(emptyList())
    }
    fun tier(count: Int): Tier = tiers.lastOrNull { it.from <= count } ?: tiers.firstOrNull() ?: Tier(1, "trophy-classic", 0f to 0f)
}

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
        PixelVStack(Modifier.background(Palette.filmBase).pad(Edges.Horizontal, FilmFrame.EDGE), spacing = 0f) {
            Sprockets(FilmFrame.stillWidth(scale))
            FilmPicture(game, scale, develop, shimmer)
            Sprockets(FilmFrame.stillWidth(scale))
        }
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
