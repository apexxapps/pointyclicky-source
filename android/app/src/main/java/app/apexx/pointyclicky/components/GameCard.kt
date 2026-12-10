// Twin: GameCard.swift, CoverFill.swift, Logo.swift, VersionNotes.swift (GoldStar, QualityMark;
// the version notes themselves come with the game's page)
package app.apexx.pointyclicky.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.Fill
import app.apexx.pointyclicky.design.FillingFromBottom
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelColumns
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameSource
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.screens.PassWords
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.Ratings
import app.apexx.pointyclicky.services.StorePrices

/** A game box on the shelf: cover art with a title underneath. `wall`: the Hall of Fame, only
 *  whether it's in the library, nothing else. `scores`: All games, what it's rated, in a line
 *  under its name (ScoreLine). */
@Composable
fun GameCard(game: Game, wall: Boolean = false, scores: Boolean = false) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    // A game arriving for the first time fills its cover as it comes in, on the Library's shelf only.
    val fill = if (!wall && Installs.isArriving(game, library)) Installs.stage[game.id]?.bar else null
    // What the corner of the box says. Downloading beats everything; then what's on this device;
    // then how to get it; "Own it?" for a game no shop sells. The wall says less, unless the game is
    // completed: its THE END stamp sits there instead.
    val unsold = game.source is GameSource.Unavailable
    val ownIt = "Own it?" to theme.dim
    val label: Pair<String, androidx.compose.ui.graphics.Color>? = if (wall) {
        when {
            library.isCompleted(game) -> null   // THE END takes the box's foot (the stamp says more)
            library.isOnDevice(game) -> "In library" to theme.amber
            game.isFree -> "Free" to theme.green
            unsold -> ownIt
            else -> null
        }
    } else {
        val stage = Installs.stage[game.id]
        val price = (game.source as? GameSource.Shop)?.let { StorePrices.price(game) }
        when {
            stage != null -> stage.badge to theme.cyan
            library.isOnDevice(game) -> null   // the library is the collection: art and name; progress lives on Home
            game.isFree || Extras.offers(game) -> "Download" to theme.amber
            price != null -> price to theme.magenta
            unsold -> ownIt
            else -> null
        }
    }
    // The players' average for this game, where the server has one to show (Ratings).
    val players = if (scores) Ratings.players[game.id] else null
    val spoken = game.title + (if (game.experimental) ", experimental" else "") + (if (library.isCompleted(game)) EndWords.SPOKEN else "") + (if (library.isOnDevice(game)) ", in your library" else "") +
        (if (!wall && Plus.holdsPass(game.id)) ", " + PassWords.YOURS else "") +
        (Installs.stage[game.id]?.let { ", " + it.caption() } ?: "") + (if (scores) spokenScores(game.critic, players?.avg) else "")
    Column(Modifier.pixels(width = WIDTH_PIXELS).clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(ui(Space.row))) {
        Box(contentAlignment = Alignment.TopCenter) {
            Box(contentAlignment = Alignment.BottomEnd) {
                // Coming in: greyscale, filling with colour as it comes (CoverFill; 14 Nov 2026).
                // My Games: the gold ticket while the game's Hint Pass is held (the wall says less).
                val cover = @Composable { Box(Modifier.pixelShadow(depth = 2f)) { EndStamped(game) { CoverFill(game.cover, fill) } } }
                if (wall) cover() else PassTicketCorner(game.id, cover)
                if (label != null) PixelBadge(label.first, Modifier.offset(ui(1f), ui(1f)), color = label.second)
            }
            // One line, centred across the top: the word is a little wider than the box.
            if (game.experimental) ExperimentalBadge(Modifier.wrapContentWidth(unbounded = true).offset(y = -ui(1f)))
        }
        // The same small face everywhere a box has a name under it.
        PixelText(game.shortTitle, face = PixelFace.Small, color = theme.cream, maxLines = 2, minLines = 2)
        // Under the name, never on the box: its corner is the badge's and its top EXPERIMENTAL's.
        if (scores) ScoreLine(game.critic, players?.avg)
    }
}

/** The score line, as TalkBack says it after the game's name. */
fun spokenScores(critic: Int?, players: Double?): String =
    (critic?.let { ", critics ${Ratings.percent(it)}" } ?: "") + (players?.let { ", players ${Ratings.average(it)} out of 5" } ?: "")

/** A cover's width in pixels. */
const val WIDTH_PIXELS = 56f
const val HEIGHT_PIXELS = 78f
/** From an edge to the words beside a box set `pad` in from it, `pad` clear of it (SceneWithBox). */
fun besideBox(pad: Float): Float = pad + WIDTH_PIXELS + pad

/** The wall of boxes (Add's Hall of Fame and All games): three covers across, each one the way
 *  to its game's page (`open`: Compose has no NavigationLink). Laid out here once.
 *  `scores`: All games, each box's scores under its name. */
@Composable
fun GameWall(games: List<Game>, scores: Boolean = false, open: (Game) -> Unit) {
    PixelColumns(count = 3, spacing = Space.header, rowSpacing = Space.panel,
        items = games.map { g -> { Box(Modifier.clickable { open(g) }) { GameCard(g, wall = true, scores = scores) } } })
}

/** A game's cover while it comes in (14 Nov 2026): greyscale, filling with colour from the
 *  bottom up, in whole rows of the cover's own pixels. With no fill it is the plain cover. */
@Composable
fun CoverFill(name: String, fill: Double?) {
    val img = Feed.image(name)
    if (fill != null && img != null) {
        FillingFromBottom(Fill.lit(img.height, fill), base = { PixelImage(name, grey = true) }, lit = { PixelImage(name) })
    } else PixelImage(name)
}

/** The brand: a hand-drawn wordmark, stacked for the boot screen, one line for the top of
 *  the shelf. Never resampled: one UI pixel per image pixel. */
@Composable
fun Logo(wide: Boolean = false) = PixelImage(if (wide) "brand-logo-wide" else "brand-logo")

/** The gold star, in its three sizes (tools/art.py, 13 Nov 2026): drawn on the pixel grid,
 *  never scaled. Full colour, the same gold in every theme. */
@Composable
fun GoldStar(size: GoldStar.Size) {
    Box(Modifier.semantics { contentDescription = GoldStar.meaning }) { PixelImage("mark-star-${size.raw}") }
}

object GoldStar {
    enum class Size(val raw: String) { Small("small"), Regular("regular"), Big("big") }
    /** What it means, wherever it stands: its label, and the words beside it on a game's page. */
    const val meaning = "The best there is"
}

/** The mark of a copy in place: the gold star when it's the best there is, else a tick. */
@Composable
fun QualityMark(best: Boolean) {
    val theme = LocalTheme.current
    Box(Modifier.semantics { contentDescription = if (best) GoldStar.meaning else "In place" }) {
        if (best) GoldStar(GoldStar.Size.Regular) else PixelIcon("check", color = theme.amber)
    }
}
