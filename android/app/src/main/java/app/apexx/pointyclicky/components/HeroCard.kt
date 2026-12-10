// Twin: HeroCard.swift (HeroCard, SoftShade, PlayingTile; SceneImage is SceneImage.kt), Dashboard.swift (CoverShelf alone:
// the dashboard's arrangement is the iPad's, and Android is phones only, DECISIONS.md Q1)
package app.apexx.pointyclicky.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelGap
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelRule
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.Sfx
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Playing now on Home (docs/ipad/wireframes, Home; the iPhone's frame 23): the recurring pattern,
 *  the save's scene with the box over its foot. Over the scene, on a shade behind the words only,
 *  the full title and where you are; under it, beside the box, the bar and how long you've played;
 *  CONTINUE at the card's foot. With neither a picture of the place nor the game's own scene
 *  (`picture` null), the box beside the same words. `picture`: the save's or the game's own scene
 *  (Library.scene; the first launch's pick: the scene); `fromSave`, the picture is a save's: its
 *  verb bar is left off (Game.room). */
@Composable
fun HeroCard(game: Game, picture: ImageBitmap?, play: (Game, Int?) -> Unit, open: (Game) -> Unit, fromSave: Boolean = false, again: (() -> Unit)? = null) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    // From the card's inside edge to the words beside the box (SceneWithBox's, at this pad).
    val besideBox = besideBox(Space.panel)
    // The full title (two lines if it needs them) and the place.
    @Composable fun Words(modifier: Modifier = Modifier) =
        PixelVStack(modifier, alignment = Alignment.Start, spacing = Space.tight) {
            PixelText(game.title.uppercase(), face = PixelFace.Display, color = theme.cream)
            SaveStoryLines(library.continueSave(game), showsLine = false)
        }
    // The bar, the untracked note, how long you've played.
    @Composable fun Stats() =
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
            ProgressLine(game, ProgressStyle.Slim)
            UntrackedNote(game)
            PlayStats(game, PlayStatsForm.Played)
        }
    // The box (over the scene's foot, or beside the words); it opens the game's page.
    @Composable fun TheBox() =
        Box(Modifier.clickable { open(game) }) { Box(Modifier.pixelShadow(depth = 2f)) { EndStamped(game) { PixelImage(game.cover) } } }
    Box(Modifier.pixelShadow(depth = 2f)) {
        PixelVStack(Modifier.pixelCard(), alignment = Alignment.Start, spacing = 0f) {
            if (picture != null) {
                SceneWithBox(Space.panel, Wide.boxOverhang, scene = {
                    SceneImage(picture.asAndroidBitmap(), room = if (fromSave) game.room else 1f)
                    // The words over the scene: on their own shade, beside the box.
                    Box(Modifier.align(Alignment.BottomStart).pad(Edges.Leading, besideBox - Space.tight)
                        .pad(Edges.Trailing, Space.panel).pad(Edges.Bottom, Space.header)) {
                        Words(Modifier.softShade().pad(Space.tight))
                    }
                }, box = { TheBox() }, words = { Stats() })
            } else {
                PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = Space.panel) {
                    TheBox()
                    PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.header) { Words(); Stats() }
                }
            }
            PixelGap(Space.screen + Space.panel)
            ContinueButton(game, play, again)
        }
        PixelRule(game.accentColor, Modifier.pad(Edges.Horizontal, Space.line))
    }
}

/** A one-pixel line round a picture, centred on its edge (SwiftUI's `Rectangle().stroke(lineWidth: px)`
 *  over a clipped view: half of it outside), drawn over the content. */
fun Modifier.frameLine(color: androidx.compose.ui.graphics.Color, px: Float): Modifier = drawWithContent {
    drawContent()
    val h = px / 2
    drawRect(color, Offset(-h, -h), Size(size.width + px, px))
    drawRect(color, Offset(-h, size.height - h), Size(size.width + px, px))
    drawRect(color, Offset(-h, -h), Size(px, size.height + px))
    drawRect(color, Offset(size.width - h, -h), Size(px, size.height + px))
}

/** The shade behind words over a picture: dark in the middle, its edge fading out in whole-pixel
 *  steps (no blur: the pixel's soft edge), local to the words it sits behind. */
@Composable
fun Modifier.softShade(): Modifier {
    val px = LocalPx.current; val theme = LocalTheme.current
    return drawBehind {
        // Each step's darkness; stacked, the middle reaches ~0.75, the edge a whisper (7 Dec 2026).
        for (i in 0 until SHADE_STEPS) {
            val out = px * SHADE_REACH * i
            drawRect(theme.shroud(SHADE_STEP), Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out))
        }
    }
}
private const val SHADE_STEP = 0.2
private const val SHADE_STEPS = 6
/** How far each step reaches past the one inside it, in pixels. */
private const val SHADE_REACH = 3f

/** Also in play (the wireframe's slim card): the half-size box, the short title, where you are in
 *  cyan, the slim bar, "1h 2m · 13h ago", an amber chevron that carries on. The box opens the
 *  game's page. As tall as it is let be, its words centred. */
@Composable
fun PlayingTile(game: Game, play: (Game, Int?) -> Unit, open: (Game) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    Box(Modifier.fillMaxWidth().pixelShadow(depth = 2f)) {
        PixelHStack(Modifier.fillMaxWidth().heightIn(min = ui(Wide.card)).pixelPanel(fill = theme.panel).pad(Wide.cardGap), spacing = Wide.cardGap) {
            Box(Modifier.clickable { open(game) }) {   // no words of its own, as iOS's NavigationLink round the cover
                Box(Modifier.pixelShadow(depth = 2f)) { EndStamped(game, small = true) { CoverFill(game.smallCover, null) } }
            }
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.row) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
                    PixelText(game.shortTitle, color = theme.cream, maxLines = 1)
                    SaveStoryLines(library.continueSave(game), compact = true)
                }
                ProgressLine(game, ProgressStyle.Slim)
                PlayStats(game, PlayStatsForm.Inline)
                UntrackedNote(game)
                InstallBar(game)
            }
            if (Installs.stage[game.id] == null) {
                Box(Modifier.clickable { Sfx.play(Sfx.Tap); play(game, library.newestSlot(game)) }
                    .semantics { role = Role.Button; contentDescription = "Play ${game.title}" }) {
                    PixelIcon("chevron-right", color = theme.amber)
                }
            }
        }
    }
}

/** Your collection: every box in one row that scrolls sideways, running to the screen's edge so
 *  the next box peeks. Each opens its game's page. */
@Composable
fun CoverShelf(games: List<Game>, open: (Game) -> Unit) {
    PixelHStack(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).pad(Edges.Horizontal, Space.screen).pad(Edges.Bottom, Space.tight),
        alignment = Alignment.Top, spacing = Wide.gutter) {
        for (game in games) {
            Box(Modifier.clickable { open(game) }.semantics(mergeDescendants = true) { contentDescription = game.title }) {
                Box(Modifier.pixelShadow(depth = 2f)) { EndStamped(game) { PixelImage(game.cover) } }
            }
        }
    }
}

/** BackLink's other way (PixelNavigation.swift's ForwardLink): a quiet link onward, its word and a
 *  chevron after it ("I already have games ›" on a phone's first launch). */
@Composable
fun ForwardLink(title: String, action: () -> Unit) {
    val theme = LocalTheme.current
    Box(Modifier.clickable { Sfx.play(Sfx.Tap); action() }.semantics(mergeDescendants = true) { role = Role.Button }.pad(Edges.Vertical, Space.tight)) {
        PixelHStack(spacing = Space.tight) {
            PixelText(title, color = theme.cream, maxLines = 1)
            PixelIcon("chevron-right", color = theme.amber)
        }
    }
}
