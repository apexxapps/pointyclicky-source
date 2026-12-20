// Twin: HomeView.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.components.StartAgainDialog
import app.apexx.pointyclicky.components.EndStamped
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.Shot
import app.apexx.pointyclicky.components.AppTab
import app.apexx.pointyclicky.components.ContinueButton
import app.apexx.pointyclicky.components.CoverFill
import app.apexx.pointyclicky.components.CoverShelf
import app.apexx.pointyclicky.components.EdgeTab
import app.apexx.pointyclicky.components.FirstAdventure
import app.apexx.pointyclicky.components.HeroCard
import app.apexx.pointyclicky.components.InstallBar
import app.apexx.pointyclicky.components.Logo
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PlayStats
import app.apexx.pointyclicky.components.PlayingTile
import app.apexx.pointyclicky.components.ProgressLine
import app.apexx.pointyclicky.components.ProgressStyle
import app.apexx.pointyclicky.components.SaveStoryLines
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.components.UntrackedNote
import app.apexx.pointyclicky.components.UpgradeNotice
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelGap
import app.apexx.pointyclicky.design.PixelHStack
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
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Upgrades
import kotlinx.coroutines.delay

/** Open the app: the game you're in the middle of, one button to carry on, the others you've
 *  started, each with its own button, and your collection. One design (docs/ipad/PLAN.md, "Two
 *  siblings"): Playing now as the save's scene with the box over its foot (HeroCard), Also in play
 *  as slim cards (PlayingTile), Your collection as a shelf of boxes (CoverShelf); a first launch
 *  is FirstAdventure. The phone stacks them under its big logo (frame 23). */
@Composable
fun HomeView(setTab: (AppTab) -> Unit, play: (Game, Int?) -> Unit, open: (Game) -> Unit, openSettings: () -> Unit) {
    val library = LocalLibrary.current
    /** The free-game pick, held from the moment it's offered until the player is done with it. */
    var welcome by rememberSaveable { mutableStateOf(listOf<String>()) }
    val welcomeGames = welcome.mapNotNull(Catalog::game)
    /** The one picked from it, coming in. */
    var pickedID by rememberSaveable { mutableStateOf<String?>(null) }
    val picked = pickedID?.let(Catalog::game)
    /** A free game picked from the welcome: the offer is used up, and it starts coming in. */
    fun pick(game: Game) {
        pickedID = game.id
        Installer.pick(game, library)
    }
    // What the empty card says: the one game there, or how to start.
    val games = library.games
    val emptyMessage = when {
        games.isEmpty() -> "Your library is empty. Bring a game you own, or grab a free classic."
        games.size == 1 -> "${games[0].title} is in your library, ready to play."
        else -> "Pick a game from your library and it will be waiting here."
    }
    // A first launch reaches Home before the game list arrives: ask again each time the feed lands.
    LaunchedEffect(Feed.revision) {
        if (welcome.isEmpty() && !Catalog.isEmpty) welcome = Installer.welcomeOffer(library).map { it.id }
        if (welcome.isNotEmpty()) Shot.reach(Shot.Mark.Welcome)
        // Dev `-welcome-pick <game>`: that free game picked, as if tapped, once the launch has settled
        // (a used library's game in play arriving after it would end the welcome).
        val id = DevArgs.value("-welcome-pick")
        val game = id?.takeIf { it in welcome }?.let(Catalog::game)
        if (pickedID == null && game != null) {
            if (Installs.stage[game.id] != null || library.isOnDevice(game)) { pickedID = game.id; return@LaunchedEffect }
            delay(4000)
            if (pickedID == null && welcome.isNotEmpty()) pick(game)
        }
    }
    // Once a pick has been made and a game is being played, the welcome has done its job: the
    // normal Continue card takes over (never the same game twice on Home).
    val playing = library.nowPlaying?.id
    LaunchedEffect(playing) { if (playing != null && Installer.welcomeOver) welcome = emptyList() }

    /** A game with a better copy on offer, shown here once (Upgrades.forHome). */
    var upgrade by rememberSaveable { mutableStateOf<String?>(null) }
    // What an upgrade depends on: the grant's masters, the GOG library, which copies are here.
    // Look again whenever one lands, and show at most one, once.
    val upgradeInputs = (Extras.grant?.masters?.map { "${it.key}=${it.value.version}" }?.sorted()?.joinToString(",") ?: "") + "|" +
        "${GOGAccount.connected}:${GOGAccount.ownedGames.joinToString(",") { it.id }}|" +
        library.games.joinToString(",") { "${it.id}:${library.edition(it)?.id ?: "?"}" } + "|" +
        library.missingParts.map { "${it.key}=${it.value}" }.sorted().joinToString(",")
    LaunchedEffect(upgradeInputs) {
        if (upgrade == null) upgrade = Upgrades.forHome(library)?.first?.id
        if (upgrade != null) Shot.reach(Shot.Mark.Upgrade)
    }

    /** Play again asked on the card (a playthrough that has reached its ending): its confirm. */
    var startAgain by rememberSaveable { mutableStateOf<String?>(null) }

    val scroll = rememberScrollState()
    // `-home-end`: Home opened at the foot, as iOS's `.defaultScrollAnchor(.bottom, for: .initialOffset)`.
    // Once, at the first layout with something below the fold (the initial offset only).
    if (DevArgs.has("-home-end")) {
        val ended = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
        LaunchedEffect(scroll.maxValue) { if (!ended.value && scroll.maxValue > 0) { scroll.scrollTo(scroll.maxValue); ended.value = true } }
    }
    Box(Modifier.fillMaxSize()) {
    PixelVStack(Modifier.fillMaxWidth().verticalScroll(scroll).pad(Edges.Top, Space.screen), alignment = Alignment.Start, spacing = Space.screen) {
        // The phone edition's own: the big stacked wordmark, one pixel per pixel, with the
        // Setup tab poking out of the glass beside it.
        Box(Modifier.fillMaxWidth().pad(Edges.Horizontal, Space.screen)) {
            Box(Modifier.align(Alignment.Center)) { Logo() }
            EdgeTab("gear", SetupWords.TITLE, Modifier.align(Alignment.CenterEnd)) { openSettings() }
        }
        if (welcomeGames.isNotEmpty()) {
            Box(Modifier.pad(Edges.Horizontal, Space.screen)) {
                FirstAdventure(welcomeGames, picked, ::pick, play = { welcome = emptyList(); play(it, null) },
                    bringMore = { welcome = emptyList(); setTab(AppTab.Add) }, open = open)
            }
        } else {
            // Playing now, then what's coming in, Also in play and Your collection, each under its
            // heading; the shelf runs to the screen's edges.
            PixelVStack(Modifier.fillMaxWidth().pad(Edges.Horizontal, Space.screen), alignment = Alignment.Start, spacing = Space.screen) {
                // A better copy of a game here (Upgrades): said once on Home, and on its page until taken.
                val up = upgrade?.let(Catalog::game)
                val offer = up?.let { Upgrades.offer(it, library) }
                if (up != null && offer != null && Installs.stage[up.id] == null) {
                    UpgradeNotice(offer, up, "A better copy of ${up.shortTitle}", dismiss = { Upgrades.shownOnHome(up, library); upgrade = null }) {
                        Upgrades.shownOnHome(up, library)
                        upgrade = null
                        AppWork.launch("upgrade") { Upgrades.start(offer, up, library) }
                    }
                    // Seen once it has stayed on screen a moment: Home doesn't say it again.
                    LaunchedEffect(up.id) { delay(4000); Upgrades.shownOnHome(up, library) }
                }
                val now = library.nowPlaying
                PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                    // Playing now's heading, with when it was last played.
                    SectionHeader("Playing now", accent = true, note = now?.let(library::lastActive)?.let(Format::date))
                    if (now != null) key(now.id) { PlayingNow(now, play, open) { startAgain = now.id } }
                    else {
                        // Honest about what has been played: nothing yet.
                        EmptyCard("NOTHING ON THE GO", emptyMessage, if (games.isEmpty()) "Add a game" else "Open the library") {
                            setTab(if (games.isEmpty()) AppTab.Add else AppTab.Library)
                        }
                    }
                }
                // Each game coming in that Home doesn't already show, with its bar (14 Nov 2026).
                val shown = (listOfNotNull(now) + library.inProgress + welcomeGames).map { it.id }.toSet()
                val coming = Installs.stage.keys.sorted().mapNotNull(Catalog::game).filter { it.id !in shown }
                if (coming.isNotEmpty()) {
                    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                        SectionHeader(if (coming.size == 1) "On its way" else "On their way")
                        coming.forEach { key(it.id) { ComingInRow(it, open) } }
                    }
                }
                val more = library.inProgress
                if (more.isNotEmpty()) {
                    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                        SectionHeader("Also in play")
                        // As many as fit a phone's column; the rest are in the Library.
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Wide.cardGap) {
                            more.take(Wide.uprightCards).forEach { g -> key(g.id) { PlayingTile(g, play, open) } }
                        }
                    }
                }
            }
            // Your collection: every box on a shelf that scrolls sideways, the Library at its end.
            if (games.isNotEmpty()) {
                PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.screen) {
                    // The phone has room for the count alone.
                    Box(Modifier.pad(Edges.Horizontal, Space.screen)) {
                        SectionHeader("Your collection", action = { setTab(AppTab.Library) }, actionTitle = "${games.size} · Library ›", actionAccent = true)
                    }
                    CoverShelf(games, open)
                }
            }
        }
        PixelGap(Space.screen)
    }
    startAgain?.let(Catalog::game)?.let { game ->
        StartAgainDialog(game, close = { startAgain = null }, play = play)
    }
    }
}

/** Playing now (HeroCard): the save's picture, else the game's own scene; with neither, the box
 *  beside the words. */
@Composable
private fun PlayingNow(game: Game, play: (Game, Int?) -> Unit, open: (Game) -> Unit, again: () -> Unit) {
    val library = LocalLibrary.current
    val save = library.continueSave(game)
    val scene = remember(game.id, save?.slot, save?.date) { library.scene(game) }
    HeroCard(game, scene?.first, play, open, fromSave = scene?.second ?: false, again = again)
}

/** A game coming in, on Home: the small cover (it opens the game's page), filling as it comes (a
 *  first install only, CoverFill), the title in the small face on up to two lines and its
 *  InstallBar under it. */
@Composable
fun ComingInRow(game: Game, open: (Game) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val fill = if (Installs.isArriving(game, library)) Installs.stage[game.id]?.bar else null
    PixelHStack(Modifier.pixelCard(), spacing = Space.panel) {
        Box(Modifier.clickable { open(game) }) {   // no words of its own, as iOS's NavigationLink round the cover
            Box(Modifier.pixelShadow(depth = 1f)) { EndStamped(game, small = true) { CoverFill(game.smallCover, fill) } }
        }
        PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.tight) {
            PixelText(game.title, face = PixelFace.Small, color = theme.cream, maxLines = 2)
            InstallBar(game)
        }
    }
}

@Composable
fun EmptyCard(title: String, message: String, button: String, action: () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.pixelShadow(depth = 2f).pixelCard(), alignment = Alignment.Start, spacing = Space.panel) {
        PixelText(title, face = PixelFace.Display, color = theme.cream)
        PixelText(message, color = theme.muted)
        PixelButton(button, style = PixelButtonStyle.Primary, fullWidth = true, action = action)
    }
}

