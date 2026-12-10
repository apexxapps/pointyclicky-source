// Twin: FirstAdventure.swift (FirstAdventure, SceneCrop, WelcomeWords; the phone's layout: Android is phones only, DECISIONS.md Q1)
package app.apexx.pointyclicky.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelGap
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.Installer
import kotlin.math.max
import kotlin.math.roundToInt

/** A brand-new player's first choice, in words (FirstAdventure draws it): pick one of the free
 *  classics to get started, or say they already have games. Getting it shows each step a game goes
 *  through (download, unpack, recognise), the same as a game bought on GOG, so the first minute is a
 *  demo of the app. Then it says the others are free any time in All games, and how to bring more. */
object WelcomeWords {
    // Through the copy editor, 4 Dec 2026; the heading and I already have games, 8 Dec 2026;
    // Get game (9 Dec 2026: it replaced Download on every screen).
    const val heading = "Your first adventure"
    const val get = "Get game"
    const val mine = "I already have games"
    const val howToBring = "Got more games? Here's how"
    private val counted = listOf("No classics", "One classic", "Two classics", "Three classics", "Four classics", "Five classics")
    fun pickLine(count: Int): String =
        "${counted[minOf(count, counted.size - 1)]}, free from their makers. Tap one and it's yours."
    /** The free games not picked, said once the picked one is ready. */
    fun othersLine(others: List<Game>): String? = when (others.size) {
        0 -> null
        1 -> "${others[0].title} is free too. It's in All games, under Add, whenever you want it."
        else -> others.dropLast(1).joinToString(", ") { it.title } + " and " + others.last().title +
            " are free too. They're in All games, under Add, whenever you want them."
    }
}

/** A new player's first launch (docs/ipad/wireframes, frame 20; its words WelcomeWords). Before a
 *  pick, YOUR FIRST ADVENTURE, the line under it with "I already have games ›" right under it (the
 *  column scrolls), and each free game a card, one under another, the whole of which gets it. After
 *  it, the game as Home's hero (HeroCard, its scene; its bar where PLAY will be) and ALSO FREE under it. */
@Composable
fun FirstAdventure(games: List<Game>, picked: Game?, pick: (Game) -> Unit, play: (Game) -> Unit, bringMore: () -> Unit, open: (Game) -> Unit) {
    // Never wider than a game's page; the scenes are drawn at the one pixel and never stretch.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.pixels(maxWidth = Wide.page)) {
            if (picked != null) OnItsWay(picked, games, play, bringMore, open) else Choose(games, pick, bringMore)
        }
    }
}

@Composable
private fun Choose(games: List<Game>, pick: (Game) -> Unit, bringMore: () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Wide.gutter) {
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
            SectionHeader(WelcomeWords.heading, accent = true)
            PixelText(WelcomeWords.pickLine(games.size), color = theme.muted)
            // A phone's column scrolls: the way past the free games is right here (frame 20).
            PixelHStack(Modifier.fillMaxWidth()) {
                PixelSpacer()
                ForwardLink(WelcomeWords.mine) { Installer.endWelcome(); bringMore() }
            }
        }
        PixelVStack(Modifier.fillMaxWidth(), spacing = Wide.cardGap) { games.forEach { WelcomeCard(it, pick) } }
    }
}

/** One free game: its scene with the box over the scene's foot and FREE in its corner; beside the
 *  box its title, maker and year, its hook and GET GAME. All of it a button. */
@Composable
private fun WelcomeCard(game: Game, pick: (Game) -> Unit) {
    val theme = LocalTheme.current
    val below = Wide.welcomeBoxBelowPhone
    Box(Modifier.fillMaxWidth().pixelShadow(depth = 2f)
        .clickable { pick(game) }.clearAndSetSemantics { role = Role.Button; contentDescription = "Get ${game.title}, free" }) {
        PixelVStack(Modifier.fillMaxWidth().pixelPanel(fill = theme.raised).pad(Space.header), alignment = Alignment.Start, spacing = 0f) {
            // A phone's card (iOS's `compact`, which takes the `wide` arrangement): the title and the maker
            // beside the box, then the hook and GET GAME across the card.
            SceneWithBox(Space.panel, below, least = Space.tight, scene = {
                SceneCrop(game.scene, Wide.welcomeScenePhone)
                PixelBadge("Free", Modifier.align(Alignment.TopEnd).pad(Space.gap), color = theme.green)
            }, box = {
                Box(Modifier.pixelShadow(depth = 2f)) { EndStamped(game) { PixelImage(game.cover) } }
            }, words = {
                PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                    PixelText(game.title.uppercase(), face = PixelFace.Display, color = theme.cream)
                    PixelText("${game.developer} · ${game.year}", face = PixelFace.Small, color = theme.muted)
                }
            })
            game.hook?.let { PixelText(it, Modifier.pad(Edges.Top, Space.panel), color = theme.cream) }
            PixelGap(Space.panel)
            // The card says it (the button's words aren't read twice: the card's semantics hold them).
            PixelButton(WelcomeWords.get, trailing = "chevron-right", style = PixelButtonStyle.Primary, fullWidth = true, big = true) { pick(game) }
        }
    }
}

/** Picked (frame 15): the game as Home's hero, its scene; ALSO FREE under it; how to bring more. */
@Composable
private fun OnItsWay(game: Game, games: List<Game>, play: (Game) -> Unit, bringMore: () -> Unit, open: (Game) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val ready = library.isOnDevice(game) && Installs.stage[game.id] == null
    val others = games.filter { it.id != game.id }
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.screen) {
        SectionHeader(if (ready) "Ready to play" else "On its way", accent = true)
        Feed.image(game.scene)?.let { scene -> HeroCard(game, scene, play = { g, _ -> play(g) }, open = open) }
        if (others.isNotEmpty()) {
            SectionHeader("Also free")
            Box(Modifier.fillMaxWidth()) {
                PixelVStack(Modifier.pixelCard(pad = Wide.panelPad, raised = true), alignment = Alignment.Start, spacing = Space.screen) {
                    PixelHStack(alignment = Alignment.Top, spacing = Wide.gutter) {
                        others.forEach { g -> Box(Modifier.clickable { open(g) }) { GameCard(g, wall = true) } }
                    }
                    WelcomeWords.othersLine(others)?.let { PixelText(it, face = PixelFace.Small, color = theme.muted) }
                }
            }
        }
        PixelButton(WelcomeWords.howToBring, trailing = "chevron-right", style = PixelButtonStyle.Secondary, fullWidth = true, action = bringMore)
    }
}

/** A bundled scene (`scene-<id>`) at the one pixel, cropped to the width it's given and `height`
 *  pixels, a little below its middle (where the wireframe crops it). */
@Composable
fun SceneCrop(name: String, height: Float) {
    val theme = LocalTheme.current; val px = LocalPx.current
    val image = Feed.image(name)
    val spare = max(0, (image?.height ?: 0) - height.roundToInt())
    // How far down the crop sits: the share of the spare height above it.
    val lift = (spare * SCENE_FALL).roundToInt().toFloat()
    Box(Modifier.fillMaxWidth().pixels(height = height).frameLine(theme.edgeDark, px)) {
        Box(Modifier.fillMaxWidth().pixels(height = height).drawBehind { drawRect(theme.ink) }.clipToBounds(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.wrapContentSize(Alignment.TopCenter, unbounded = true).offset(y = -ui(lift))) { PixelImage(name) }
        }
    }
}
private const val SCENE_FALL = 0.6f
