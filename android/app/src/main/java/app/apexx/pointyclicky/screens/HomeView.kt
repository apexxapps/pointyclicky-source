// Twin: HomeView.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.components.UpgradeNotice
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Upgrades
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.app.Shot
import app.apexx.pointyclicky.components.AppTab
import app.apexx.pointyclicky.components.ContinueButton
import app.apexx.pointyclicky.components.CoverFill
import app.apexx.pointyclicky.components.EdgeTab
import app.apexx.pointyclicky.components.GameCard
import app.apexx.pointyclicky.components.InstallBar
import app.apexx.pointyclicky.components.Logo
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PlayStats
import app.apexx.pointyclicky.components.ProgressLine
import app.apexx.pointyclicky.components.ProgressStyle
import app.apexx.pointyclicky.components.SaveStoryLines
import app.apexx.pointyclicky.components.ScreenTitle
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.components.UntrackedNote
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelRule
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.Installer

/** Open the app: the game you're in the middle of, one button to carry on, and the others you've
 *  started, each with its own button. Nothing else.
 *  (The better-copy notice, Upgrades.forHome, comes with the upgrades' port.) */
@Composable
fun HomeView(setTab: (AppTab) -> Unit, play: (Game, Int?) -> Unit, open: (Game) -> Unit, openSettings: () -> Unit) {
    val library = LocalLibrary.current
    /** The free-game pick, held from the moment it's offered until the player is done with it. */
    var welcome by rememberSaveable { mutableStateOf(listOf<String>()) }
    val welcomeGames = welcome.mapNotNull(Catalog::game)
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
    }
    // Once a pick has been made and a game is being played, the welcome card has done its job.
    val playing = library.nowPlaying?.id
    LaunchedEffect(playing) { if (playing != null && Installer.welcomeOver) welcome = emptyList() }

    /** A game with a better copy on offer, shown here once (Upgrades.forHome). */
    var upgrade by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // What an upgrade depends on: the grant's masters, the GOG library, which copies are here.
    // Look again whenever one lands, and show at most one, once.
    val upgradeInputs = (Extras.grant?.masters?.map { "${it.key}=${it.value.version}" }?.sorted()?.joinToString(",") ?: "") + "|" +
        "${GOGAccount.connected}:${GOGAccount.ownedGames.joinToString(",") { it.id }}|" +
        library.games.joinToString(",") { "${it.id}:${library.edition(it)?.id ?: "?"}" }
    LaunchedEffect(upgradeInputs) {
        if (upgrade == null) upgrade = Upgrades.forHome(library)?.first?.id
        if (upgrade != null) Shot.reach(Shot.Mark.Upgrade)
    }

    val scroll = rememberScrollState()
    Box {
        PixelVStack(Modifier.fillMaxWidth().verticalScroll(scroll).pad(Edges.Horizontal, Space.screen).pad(Edges.Top, Space.screen),
            alignment = Alignment.Start, spacing = Space.screen) {
            // The wordmark up top, then the title like the other screens. The stacked wordmark, one
            // pixel per pixel, with the Settings tab poking out of the glass beside it.
            PixelVStack(alignment = Alignment.Start, spacing = Space.screen) {
                Box(Modifier.fillMaxWidth()) {
                    Box(Modifier.align(Alignment.Center)) { Logo() }
                    EdgeTab("gear", Modifier.align(Alignment.CenterEnd)) { openSettings() }
                }
                ScreenTitle("Playing now")
            }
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
            // A new player picks a free game (nothing downloads without a tap).
            if (welcomeGames.isNotEmpty()) {
                FreeGamesCard(welcomeGames, play = { welcome = emptyList(); play(it, null) }, bringMore = { welcome = emptyList(); setTab(AppTab.Add) })
            }
            val now = library.nowPlaying
            if (now != null) key(now.id) { ContinueCard(now, play = play, open = open) }
            else if (welcomeGames.isEmpty()) {
                // Honest about what has been played: nothing yet.
                EmptyCard("NOTHING ON THE GO", emptyMessage, if (games.isEmpty()) "Add a game" else "Open the library") {
                    setTab(if (games.isEmpty()) AppTab.Add else AppTab.Library)
                }
            }
            // Each game coming in that Home doesn't already show, with its bar (14 Nov 2026).
            val shown = (listOfNotNull(now) + library.inProgress + welcomeGames).map { it.id }.toSet()
            val coming = Installs.stage.keys.sorted().mapNotNull(Catalog::game).filter { it.id !in shown }
            if (coming.isNotEmpty()) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                    SectionHeader(if (coming.size == 1) "On its way" else "On their way")
                    coming.forEach { key(it.id) { ComingInRow(it, open) } }
                }
            }
            val more = library.inProgress
            if (more.isNotEmpty()) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                    SectionHeader("Also in play")
                    more.forEach { g -> key(g.id) { ContinueCard(g, compact = true, play = play, open = open) } }
                }
            }
            PixelSpacerFixed()
        }
    }
}

/** The pane's foot: a screen's margin below the last card (iOS's PixelSpacer in a scroll view). */
@Composable private fun PixelSpacerFixed() = app.apexx.pointyclicky.design.PixelGap(Space.screen)

/** The magic moment: the box, how far you are, how long you've been at it, CONTINUE. The compact
 *  one is the same card as a row for the games further down the list, with an amber chevron
 *  standing in for the button. */
@Composable
fun ContinueCard(game: Game, compact: Boolean = false, play: (Game, Int?) -> Unit, open: (Game) -> Unit) {
    val library = LocalLibrary.current; val theme = LocalTheme.current
    if (compact) {
        // While the game is coming in (an upgrade), the install's bar under the row stands in for the chevron.
        val comingIn = Installs.stage[game.id] != null
        HomeRow(game, open = open, lines = {
            ProgressLine(game, ProgressStyle.Bar)
            SaveStoryLines(library.continueSave(game), compact = true)
            PlayStats(game)
            UntrackedNote(game)
        }, trailing = {
            app.apexx.pointyclicky.design.PixelGap(Space.gap)   // iOS's PixelSpacer(Space.gap): a gap more before the chevron
            if (!comingIn) PixelButton("", icon = "chevron-right", style = PixelButtonStyle.Secondary, label = "Play ${game.title}") { play(game, library.newestSlot(game)) }
        }, under = { InstallBar(game) })
        return
    }
    // The details and CONTINUE a step further apart than the card's inside (13 Nov 2026).
    Box(Modifier.pixelShadow(depth = 2f)) {
        PixelVStack(Modifier.pixelCard(), alignment = Alignment.Start, spacing = Space.screen) {
            PixelHStack(alignment = Alignment.Top, spacing = Space.panel) {
                Box(Modifier.clickable { open(game) }) {   // no words of its own, as iOS's NavigationLink round the cover
                    Box(Modifier.pixelShadow(depth = 2f)) { PixelImage(game.cover) }
                }
                PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
                    PixelText(game.title.uppercase(), face = PixelFace.Display, color = theme.cream)
                    ProgressLine(game, ProgressStyle.Big)
                    // Where the save Continue loads left you, and what you'd done by then.
                    SaveStoryLines(library.continueSave(game), showsLine = false)
                    PlayStats(game)
                    UntrackedNote(game)
                }
            }
            ContinueButton(game, play)
        }
        PixelRule(game.accentColor, Modifier.pad(Edges.Horizontal, Space.line))
    }
}

/** One of Home's game rows, the frame both kinds share: the small cover (tapping it opens the
 *  game's page; `fill` while it comes in, CoverFill), the title in the small face on up to two
 *  lines with the row's `lines` under it, `trailing` at the right, and `under` beneath the whole row. */
@Composable
fun HomeRow(
    game: Game, fill: Double? = null, open: (Game) -> Unit,
    lines: @Composable () -> Unit, trailing: @Composable () -> Unit = {}, under: @Composable () -> Unit = {},
) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.fillMaxWidth().pixelPanel(fill = theme.panel).pad(Space.panel), alignment = Alignment.Start, spacing = Space.row) {
        PixelHStack(Modifier.fillMaxWidth(), spacing = Space.panel) {
            Box(Modifier.clickable { open(game) }) {   // no words of its own, as iOS's NavigationLink round the cover
                Box(Modifier.pixelShadow(depth = 1f)) { CoverFill(game.smallCover, fill) }
            }
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.tight) {
                PixelText(game.title, face = PixelFace.Small, color = theme.cream, maxLines = 2)
                lines()
            }
            trailing()
        }
        under()
    }
}

/** A game coming in, on Home: Home's row, its cover filling as it comes (a first install only)
 *  and its InstallBar under the title, where the other rows' lines are. */
@Composable
fun ComingInRow(game: Game, open: (Game) -> Unit) {
    val library = LocalLibrary.current
    val fill = if (Installs.isArriving(game, library)) Installs.stage[game.id]?.bar else null
    HomeRow(game, fill, open, lines = { InstallBar(game) })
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

/** A brand-new player's first choice: pick one of the free classics to get started, or say no
 *  thanks. Getting it shows each step a game goes through (download, unpack, recognise), so the
 *  first minute is a demo of the app. Then it says the others are free any time in All games
 *  (Lure of the Temptress, the third since 4 Dec 2026, isn't on the Hall of Fame wall). */
@Composable
fun FreeGamesCard(games: List<Game>, play: (Game) -> Unit, bringMore: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    var pickedID by rememberSaveable { mutableStateOf<String?>(null) }
    val picked = pickedID?.let(Catalog::game)
    val scope = rememberCoroutineScope()
    PixelVStack(Modifier.pixelShadow(depth = 2f).pixelCard(), alignment = Alignment.Start, spacing = Space.panel) {
        if (picked != null) {
            val ready = library.isOnDevice(picked) && Installs.stage[picked.id] == null
            PixelText(if (ready) "READY TO PLAY" else "ON ITS WAY", face = PixelFace.Display, color = theme.cream)
            PixelHStack(alignment = Alignment.Top, spacing = Space.panel) {
                Box(Modifier.pixelShadow(depth = 2f)) { PixelImage(picked.cover) }
                PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
                    PixelText(picked.title, color = theme.cream)
                    val others = freeOthersLine(games.filter { it.id != picked.id })
                    if (Installs.stage[picked.id] != null) {
                        InstallBar(picked)
                        PixelText("This is how every game you bring arrives.", face = PixelFace.Small, color = theme.muted)
                    } else if (ready && others != null) {
                        PixelText(others, face = PixelFace.Small, color = theme.muted)
                    }
                }
            }
            if (ready) {
                PixelButton("Play it", icon = "play", style = PixelButtonStyle.Primary, fullWidth = true) { play(picked) }
                PixelButton("Got more games? Here's how", icon = "chevron-right", style = PixelButtonStyle.Ghost, fullWidth = true, action = bringMore)
            }
        } else {
            PixelText("PICK ONE TO GET STARTED", face = PixelFace.Display, color = theme.cream)
            PixelText(freePickLine(games.size), color = theme.muted)
            // The same tiles as the Library and the Hall of Fame, side by side in the middle.
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PixelHStack(alignment = Alignment.Top, spacing = Space.screen) {
                    for (game in games) {
                        Box(Modifier.clickable {
                            Installer.endWelcome()
                            pickedID = game.id
                            AppWork.launch("download") { Installer.download(game, library) }
                        }.semantics(mergeDescendants = true) { contentDescription = "Get ${game.title}, free" }) { GameCard(game, wall = true) }
                    }
                }
            }
            PixelButton("No thanks, I've got my own games", style = PixelButtonStyle.Ghost, fullWidth = true) { Installer.endWelcome(); bringMore() }
        }
    }
}

// The words (through the copy editor, 4 Dec 2026).
private val countedClassics = listOf("No classics", "One classic", "Two classics", "Three classics", "Four classics", "Five classics")
fun freePickLine(count: Int): String =
    "${countedClassics[minOf(count, countedClassics.size - 1)]}, free from their makers. Tap one and it's yours."
/** The free games not picked, said once the picked one is ready. */
fun freeOthersLine(others: List<Game>): String? = when (others.size) {
    0 -> null
    1 -> "${others[0].title} is free too. It's in All games, under Add, whenever you want it."
    else -> others.dropLast(1).joinToString(", ") { it.title } + " and " + others.last().title +
        " are free too. They're in All games, under Add, whenever you want them."
}
