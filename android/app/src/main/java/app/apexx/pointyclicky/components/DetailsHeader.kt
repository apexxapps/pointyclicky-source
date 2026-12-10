// Twin: Catalogue.swift (DetailsHeader alone: the catalogue and its split are the iPad's, DECISIONS.md Q1)
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.Feed

/** The top of a game's page (frame 21): the recurring pattern, the scene with the box over its
 *  foot, the main title and its subtitle apart beside the box, then the maker and year (in play,
 *  where you are) and the badges. The scene is the save's picture where there is one, else the
 *  game's own (the site's header scenes); with neither, the box and the words side by side.
 *  `badges`: the page's own (GameBadges); `openEnd`: the page's, its THE END stamp opens the completion card. */
@Composable
fun DetailsHeader(game: Game, inPlay: Boolean, openEnd: (() -> Unit)? = null, badges: @Composable () -> Unit) {
    val library = LocalLibrary.current
    val save = library.continueSave(game)
    // The save's picture, else the game's scene (Library.scene).
    val picture = remember(game.id, save?.slot, save?.date) { library.scene(game) }
    // The box's height below the scene's foot (the page's).
    val below = HEIGHT_PIXELS - Wide.pageBoxOver
    if (picture != null) {
        SceneWithBox(Wide.cardGap, below, scene = {
            SceneImage(picture.first.asAndroidBitmap(), room = if (picture.second) game.room else 1f, banner = Wide.detailsScene)
        }, box = { DetailsBox(game, openEnd) }, words = { DetailsWords(game, inPlay, badges) })
    } else {
        PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = Wide.cardGap) {
            DetailsBox(game, openEnd)
            Box(Modifier.weight(1f)) { DetailsWords(game, inPlay, badges) }
        }
    }
}

@Composable
private fun DetailsBox(game: Game, openEnd: (() -> Unit)?) {
    // The game's page: its THE END stamp opens the completion card (TheEndCard).
    Box(Modifier.opensTheEnd(game, openEnd)) {
        PassTicketCorner(game.id) { Box(Modifier.pixelShadow(depth = 2f)) { EndStamped(game) { PixelImage(game.cover) } } }
    }
}

@Composable
private fun DetailsWords(game: Game, inPlay: Boolean, badges: @Composable () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val (main, sub) = game.titleParts
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.panel) {
        PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
            PixelText(main.uppercase(), face = PixelFace.Display, color = theme.cream, maxLines = 2)
            if (sub != null) PixelText(sub, color = theme.cream)
        }
        // The maker and year, the badges; in play, where you are in place of the maker (a game
        // whose saves don't say, its own menu's, keeps the maker).
        val save = library.continueSave(game)
        val place = inPlay && save?.story?.placeLine != null
        PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
            if (!place) PixelText("${game.developer}, ${game.year}", face = PixelFace.Small, color = theme.muted)
            badges()
            if (place) SaveStoryLines(save, showsLine = false)
        }
    }
}
