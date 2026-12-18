// Twin: LibraryView.swift, AddGamesView.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.components.EndStamped
import app.apexx.pointyclicky.components.EndWords
import app.apexx.pointyclicky.components.FilmRecord
import app.apexx.pointyclicky.components.Trophy
import app.apexx.pointyclicky.components.TrophyCabinet
import app.apexx.pointyclicky.components.TrophyMoment
import app.apexx.pointyclicky.app.PlatformWords
import app.apexx.pointyclicky.app.AppWork
import androidx.compose.foundation.clickable
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import app.apexx.pointyclicky.components.GoldStar
import app.apexx.pointyclicky.components.MT32Ask
import app.apexx.pointyclicky.components.MT32SetupLink
import app.apexx.pointyclicky.components.QualityChecklist
import app.apexx.pointyclicky.components.QualityMark
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.models.standing
import app.apexx.pointyclicky.services.FolderCheck
import app.apexx.pointyclicky.services.GOGAccount
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.AppTab
import app.apexx.pointyclicky.components.BlinkCursor
import app.apexx.pointyclicky.components.GameCard
import app.apexx.pointyclicky.components.GameWall
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelTabs
import app.apexx.pointyclicky.components.ScreenTitle
import app.apexx.pointyclicky.components.WIDTH_PIXELS
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelColumns
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelGap
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.Perfection
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.components.dragDropsKeyboard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A pane of the shelf: its title, its content, a screen's margin round it, scrolling (`scroll`:
 *  the pane's own, or the screen's where it moves the pane itself). */
@Composable
fun Pane(scroll: ScrollState = rememberScrollState(), modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box {
        PixelVStack(modifier.fillMaxWidth().verticalScroll(scroll).pad(Edges.Horizontal, Space.screen).pad(Edges.Top, Space.screen),
            alignment = Alignment.Start, spacing = Space.screen) {
            content()
            PixelGap(Space.screen)
        }
    }
}

/** Your games: the ones on this device. Three tabs: MY GAMES, the shelf; THE END, the games you've
 *  finished, a frame of film each (TrophyCabinet; 15 Dec 2026); and PERFECTION, how close the
 *  collection is to the best version of everything (PerfectionView; 13 Nov 2026). Only
 *  PERFECTION keeps a score on its tab. */
@Composable
fun LibraryView(setTab: (AppTab) -> Unit, play: (Game, Int?) -> Unit, open: (Game) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    // Dev: `-the-end` and `-perfection` open on that tab (with `-tab library`); `-film-record <game>`
    // (with `-the-end`): that frame opened, for screenshots.
    val devRecord = DevArgs.value("-film-record")?.let(Catalog::game)
    var pane by rememberSaveable { mutableStateOf(when {
        DevArgs.has("-perfection") -> "perfection"
        DevArgs.has("-the-end") || devRecord != null || library.cabinetArrival != null -> "theEnd"
        else -> "shelf"
    }) }
    /** A frame opened in THE END (FilmRecord), over the whole screen. */
    var record by rememberSaveable { mutableStateOf(devRecord?.id) }
    // A frame just added from THE END's reveal: its tab, where it settles in.
    LaunchedEffect(library.cabinetArrival) { if (library.cabinetArrival != null) pane = "theEnd" }
    // Games arriving for the first time (14 Nov 2026): on the shelf from the moment the
    // download starts, their covers filling as they come in, first, as the newest things here.
    val arriving = Installs.arriving(library)
    val installed = library.games.filter { !Installs.isArriving(it, library) }
    Box(Modifier.fillMaxSize()) {
    Pane {
        PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
            ScreenTitle("Library")
            if (installed.isNotEmpty()) {
                // "5 games · 1.2 GB on this phone": the collection and what it costs in space.
                val n = installed.size
                val size = Format.bytes(installed.sumOf { library.sizeOnDevice(it) })
                PixelText("$n ${if (n == 1) "game" else "games"} · $size on this phone", face = PixelFace.Small, color = theme.muted)
            }
        }
        val perfection = Perfection(library)
        PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
            // The tab row: THE END's word, PERFECTION's with its score from its model.
            PixelTabs(listOf("shelf" to "My games", "theEnd" to EndWords.TAB, "perfection" to perfection.tabLabel), pane, { pane = it },
                star = if (perfection.earned) "perfection" else null)
            if (pane == "perfection") PerfectionView(perfection, open)
            else if (pane == "theEnd") TrophyCabinet(library.finishedGames, { record = it.id }, play)
            else if (library.games.isEmpty() && arriving.isEmpty()) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.screen) {
                    PixelText("Nothing here yet. Add a game you own, or pick one from the Hall of Fame.", color = theme.muted)
                    PixelButton("Add a game", icon = "plus", style = PixelButtonStyle.Primary, fullWidth = true) { setTab(AppTab.Add) }
                }
            } else {
                // Tapping one coming in opens its page, where its InstallBar shows.
                PixelColumns(minimum = WIDTH_PIXELS, spacing = Space.screen, rowSpacing = Space.screen,
                    items = (arriving + installed).map { g -> { Box(Modifier.clickable { open(g) }) { GameCard(g) } } })
            }
        }
    }
    record?.let(Catalog::game)?.let { FilmRecord(it) { record = null } }
    // Dev: `-trophy-up <n>`: the new trophy's moment for the finish that made n (TrophyMoment), for screenshots.
    var trophyUp by remember { mutableStateOf(DevArgs.value("-trophy-up")?.toIntOrNull()?.let { Trophy.won(it - 1, it) }) }
    trophyUp?.let { TrophyMoment(it) { trophyUp = null } }
    }
}

/** Library › PERFECTION (13 Nov 2026): how close your games are to the best version of
 *  each: beside each game's cover its checklist, the ways there as buttons under its lines. The
 *  scoreboard (or once earned, the achievement), To do, The best there is, then quietly the games
 *  we can't judge. A helper, never a nag: no badge, no pop-up, only this tab. */
@Composable
fun PerfectionView(perfection: Perfection, open: (Game) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.screen) {
        if (library.games.isEmpty()) PixelText("Add a game and this shows whether it's the best version there is.", color = theme.muted)
        else if (perfection.judged > 0) {
            if (perfection.earned) {
                // The player's score, not the page's heading: "You've achieved" above it.
                PixelVStack(Modifier.fillMaxWidth().clearAndSetSemantics {
                    contentDescription = "You've achieved, The best there is, Perfection, ${perfection.earnedLine}"
                }, spacing = Space.header) {
                    PixelText("YOU'VE ACHIEVED", face = PixelFace.Small, color = theme.muted)
                    GoldStar(GoldStar.Size.Big)
                    PixelText("PERFECTION", face = PixelFace.Display, color = theme.gold)
                    PixelText(perfection.earnedLine, color = theme.cream, align = TextAlign.Center)
                }
            } else PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) {
                PixelText(perfection.scoreLine, color = theme.cream)
                if (perfection.mt32Short) MT32SetupLink(MT32Ask.Gold)
            }
        }
        if (perfection.toDo.isNotEmpty()) PerfectionSection("To do") { perfection.toDo.forEach { PerfectionRow(perfection, it, false, open) } }
        if (perfection.best.isNotEmpty()) PerfectionSection(GoldStar.meaning) { perfection.best.forEach { PerfectionRow(perfection, it, true, open) } }
        if (perfection.notChecked.isNotEmpty()) PerfectionSection("Not checked") {
            PixelText("PointyClicky can't tell which version these are, so they don't count.", face = PixelFace.Small, color = theme.muted)
            perfection.notChecked.forEach { g ->
                PixelHStack(Modifier.fillMaxWidth().clickable { open(g) }, spacing = Space.gap) {
                    EndStamped(g, small = true) { PixelImage(g.smallCover) }
                    PixelText(g.shortTitle, face = PixelFace.Small, color = theme.muted)
                }
            }
        }
    }
}

@Composable
private fun PerfectionSection(title: String, content: @Composable () -> Unit) {
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(title)
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) { content() }
    }
}

/** Small cover on the left; beside it the name, the checklist under it, and the mark. The cover
 *  and the name open the game's page. */
@Composable
private fun PerfectionRow(perfection: Perfection, game: Game, best: Boolean, open: (Game) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    PixelHStack(Modifier.fillMaxWidth().pixelPanel(fill = theme.panel).pad(Space.row), alignment = Alignment.Top, spacing = Space.gap) {
        Box(Modifier.clickable { open(game) }) { Box(Modifier.pixelShadow(depth = 1f)) { EndStamped(game, small = true) { PixelImage(game.smallCover) } } }
        PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.row) {
            PixelHStack(Modifier.fillMaxWidth().clickable { open(game) }, alignment = Alignment.Top, spacing = Space.gap) {
                PixelText(game.shortTitle, Modifier.weight(1f), face = PixelFace.Small, color = theme.cream, maxLines = 2)
                if (best) QualityMark(true)   // the corner is the star's alone
            }
            QualityChecklist(game, perfection.standings[game.id] ?: library.standing(game), compact = true)
        }
    }
}

/** Add: Games (every game we play behind one filter, All · Hall of Fame · Free · Your GOG, the Hall
 *  of Fame's wall first (Free first for a player with no games yet): AllGamesView; Simon, 28 Nov and 5 Dec 2026), then Got the files? (Check a
 *  folder: files of any kind, from anywhere). "All Games is game-led, Got the files? is file-led"
 *  (5 Dec 2026): the player's GOG games are listed only under Your GOG. The wall of box art
 *  is the pitch. Each card says where to get the game. */
@Composable
fun AddGamesView(open: (Game) -> Unit) {
    val theme = LocalTheme.current
    // Dev: `-files` opens on Got the files? (and `-import` lands here).
    // `-check-folder <path>` is Check a folder with that folder picked (a relative path is inside
    // the app's own folder, Paths.appSupport, where Twin's fixtures land).
    val checkFolder = DevArgs.value("-check-folder")
    var pane by rememberSaveable { mutableStateOf(
        if (DevArgs.has("-files") || DevArgs.has("-import") || checkFolder != null) "files" else "games") }
    val scope = rememberCoroutineScope()
    var showing by remember { mutableStateOf<List<Uri>?>(checkFolder?.let { p ->
        listOf(Uri.fromFile(if (p.startsWith("/")) java.io.File(p) else java.io.File(app.apexx.pointyclicky.models.Paths.appSupport, p)))
    }) }
    var pickedFolder by remember { mutableStateOf(checkFolder != null) }
    var signingIn by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) { pickedFolder = false; showing = uris } }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) { pickedFolder = true; showing = listOf(uri) } }
    // The pane's scroll is this screen's: Games scrolls back to its search.
    val scroll = rememberScrollState()
    // Dev: `-foot` shows the pane's foot (the wall's last boxes and its way to ask).
    LaunchedEffect(Unit) { if (DevArgs.has("-foot")) { delay(1000); scroll.scrollTo(scroll.maxValue) } }
    Box(Modifier.fillMaxSize()) {
    // Games' search: dragging the list puts the keyboard away.
    Pane(scroll, Modifier.dragDropsKeyboard()) {
        ScreenTitle("Add a game")
        PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
            PixelTabs(listOf("games" to "Games", "files" to "Got the files?"), pane, { pane = it })
            if (pane == "games") {
                // Every game we play, once the list is in.
                if (Catalog.isEmpty) Fetching("the games")
                else AllGamesView(open, toTop = { scope.launch { scroll.scrollTo(0) } }, connectGOG = { signingIn = true })   // view-only: this pane's own scroll
            } else {
                // Files of a game the player owns, of any kind and from anywhere: a folder, a zip, an
                // offline installer (GOG's too), a disc image, a Steam folder, a whole ScummVM
                // collection. Nothing is looked at until the button is pressed. GOG's own library is
                // under Games › Your GOG (5 Dec 2026).
                PixelVStack(alignment = Alignment.Start, spacing = Space.screen) {
                    PixelText(FILES_LINE, color = theme.muted)
                    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                        // Twin's mapping (fileImporter takes a folder or files at once): Android's
                        // pickers take one or the other, so a folder from Check a folder, and files
                        // (a zip, an installer, a CD's loose files) from "I have the files" under it,
                        // both iOS's own words (android/DECISIONS.md, 27 Nov 2026).
                        PixelButton("Check a folder", icon = "folder", style = PixelButtonStyle.Primary, fullWidth = true, big = true) { folderPicker.launch(null) }
                        PixelButton("I have the files", icon = "folder", style = PixelButtonStyle.Ghost, fullWidth = true) { picker.launch(FolderCheck.pickable) }
                        PixelText(PlatformWords.CHECK_A_FOLDER_NOTE, face = PixelFace.Small, color = theme.muted)
                    }
                }
            }
        }
    }
    showing?.let { picked -> FoundList(picked, folder = pickedFolder) { showing = null } }
    if (signingIn) GOGFlow { signingIn = false }
    }
}

/** Got the files?'s line (through the copy editor on iOS, 5 Dec 2026: AddGamesView.swift's `filesLine`). */
private const val FILES_LINE = "Pick a game's files, on a disc, in a folder or in an installer. PointyClicky works out which one it is."

/** Before the game list has arrived (seconds after a first launch), or when it can't be reached. */
@Composable
private fun Fetching(what: String) {
    val theme = LocalTheme.current
    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
        if (Feed.unreachable) {
            PixelText("Couldn't reach PointyClicky to fetch $what. Check your connection and try again.", color = theme.muted)
            PixelButton("Try again", icon = "download", style = PixelButtonStyle.Secondary, fullWidth = true) { AppWork.launch("feed sync") { Feed.sync() } }
        } else PixelHStack(spacing = Space.gap) { BlinkCursor(); PixelText("Fetching $what…", color = theme.muted) }
    }
}

