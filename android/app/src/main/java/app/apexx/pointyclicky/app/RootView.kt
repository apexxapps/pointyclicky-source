// Twin: RootView.swift
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.components.TheEndCard
import app.apexx.pointyclicky.components.ManualReader
import app.apexx.pointyclicky.services.Manuals
import app.apexx.pointyclicky.components.TheEndMode
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.apexx.pointyclicky.components.AppTab
import app.apexx.pointyclicky.components.PixelNavigation
import app.apexx.pointyclicky.components.PixelTabBar
import app.apexx.pointyclicky.components.PixelToast
import app.apexx.pointyclicky.components.OverlayRoom
import app.apexx.pointyclicky.components.VerticalEdge
import app.apexx.pointyclicky.components.ScreenTitle
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelGrid
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.hints.Shelves
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.HoldAction
import app.apexx.pointyclicky.play.ControlsGuide
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.Toast
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.SquashedAudio
import app.apexx.pointyclicky.components.LocalOpenRoute
import app.apexx.pointyclicky.components.MT32OfferDialog
import app.apexx.pointyclicky.screens.AddGamesView
import app.apexx.pointyclicky.screens.CrashAskCard
import app.apexx.pointyclicky.services.CrashCatch
import app.apexx.pointyclicky.screens.GOGFlow
import app.apexx.pointyclicky.screens.GOGSignIn
import app.apexx.pointyclicky.screens.GameDetailView
import app.apexx.pointyclicky.screens.LicencesView
import app.apexx.pointyclicky.screens.ReviewSheet
import app.apexx.pointyclicky.screens.SettingsView
import app.apexx.pointyclicky.services.MT32Harvest
import app.apexx.pointyclicky.services.Ratings
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.screens.HomeView
import app.apexx.pointyclicky.screens.LibraryView
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Sfx
import app.apexx.pointyclicky.services.Usage
import app.apexx.pointyclicky.services.Noticeboard
import app.apexx.pointyclicky.play.EngineFactory
import app.apexx.pointyclicky.play.PlayHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The tab a file handed to the app asks for (one-shot: RootView clears it once it's there). */
object HandedOver { var uri by mutableStateOf<android.net.Uri?>(null) }

/** Tabs, navigation, the play screen and the toast. Everything hangs off here.
 *
 *  The pushed pages (a game's, Setup, Licences) are a stack of route names kept across a
 *  recreation (Twin's mapping: where you are is `rememberSaveable`); each page is keyed by its
 *  route, so its state is its own. Back pops it (the platform's Back, as iOS's back swipe). */
/** The launch's work is the process's, not an activity's (RootView's first effect): whether it
 *  has begun, and what the dev flags asked to be opened once it is ready. */
private object Launch {
    var started = false
    /** The launch's own "came to the front" has been said: a return to the front after it is a return. */
    var fronted = false
    var jump by mutableStateOf<DevLaunch.Jump?>(null)
    /** Direct Touch's one-time card still to show (TouchIntro), read once the launch has settled. */
    var touchIntro by mutableStateOf<String?>(null)
    /** The crash catch's ask still to make (CrashCatch.pending), read once the launch has settled. */
    var crashAsk by mutableStateOf<Pair<CrashCatch.Marker, Game>?>(null)
}

/** `-again`'s once (DEBUG; RootView.swift's againDone). */
private var againDone = false

@Composable
fun RootView(launchPending: Boolean, consumed: () -> Unit) {
    val library = Library.shared
    val theme = app.apexx.pointyclicky.design.Theme.app
    var tab by rememberSaveable { mutableStateOf(AppTab.Home.raw) }
    val path = rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf<String>() }
    val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // Popping a page forgets its state; a page pushed again later starts fresh, as iOS's does.
    fun pop() { if (path.isEmpty()) return; pages.removeState("${path.lastIndex}:${path.last()}"); path.removeAt(path.lastIndex) }
    fun clearPath() { path.forEachIndexed { i, r -> pages.removeState("$i:$r") }; path.clear() }
    var serverRefresh by androidx.compose.runtime.remember { mutableStateOf<Job?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    /** A game is in play over the shelf: the shelf's sheets wait for it. */
    var playing by androidx.compose.runtime.remember { mutableStateOf(false) }
    /** Unpacking yields to a game being played (Installer.yieldTo; RootView.swift's
     *  onChange(of: playing)). Set here, not in an effect: the shelf stops drawing under the
     *  play Activity, so an effect could wait for the return. */
    fun setPlaying(now: Boolean) { playing = now; Installer.yieldTo(now) }

    // A zip or a disc image (.iso) handed to the app (MainActivity.handOver) lands on Add, as iOS's onOpenURL does.
    LaunchedEffect(HandedOver.uri) {
        val uri = HandedOver.uri ?: return@LaunchedEffect
        HandedOver.uri = null
        tab = AppTab.Add.raw; clearPath()
        AppWork.launch("import a handed-over file") { Installer.importItem(uri, library) }
    }

    fun open(game: Game) { path.add("game:${game.id}") }
    fun start(game: Game, slot: Int?) {
        if (!EngineFactory.canPlay(game)) { Toast.say("${game.title} isn't on this device", good = false); return }
        // Never from files that are coming in (13 Nov 2026).
        Installs.stage[game.id]?.let { stage ->
            Sfx.play(Sfx.Error)
            Toast.say("${game.shortTitle} is still ${if (stage.isDownloading) "downloading" else "being set up"}.", good = false)
            return
        }
        HoldAction.settle(game.id, library.lastPlayed(game), standard = ControlsGuide.flippedByDefaultKnown(game.id))   // before this start counts as played
        library.touch(game)
        Usage.played(game)
        // A copy whose sound the old ScummVM Tools squashed plays silent: said, never silent (SquashedAudio).
        if (SquashedAudio.found(Paths.game(game), game.id)) Toast.say(SquashedAudio.words(game), good = false)
        val before = library.percent(game)
        // The play screen is its own landscape Activity (Twin's mapping R2).
        val activity = context as? android.app.Activity ?: return
        setPlaying(true)
        PlayHost.present(activity, game, slot) { fromTop ->
            setPlaying(false)
            AppWork.launch("saves after play") {
                library.refreshSaves()
                // Rewind's very beginning, confirmed in play: once the screen has gone, the game from the top.
                if (fromTop) { start(game, null); return@launch }
                // DEBUG (DevArgs is empty in a release): `-again <seconds>`: Continue the same game once more, that
                // long after leaving it (Leave then Continue at once, while the last session may still be winding down).
                val again = DevArgs.value("-again")?.toDoubleOrNull()
                if (again != null && !againDone) {
                    againDone = true
                    kotlinx.coroutines.delay((again * 1000).toLong())
                    start(game, library.newestSlot(game))
                    return@launch
                }
                // Real progress just made: the moment for the review ask, a beat later, if the shelf is quiet.
                ReviewAsk.played(before, library.percent(game)) { !playing && Toast.message == null && MT32Harvest.offer == null && library.celebration == null }
            }
        }
    }

    /** What the server holds besides the feed, asked at launch and on every return to the front:
     *  walkthroughs and room maps (then every save is scored again), and the extras password. */
    fun refreshServer() {
        if (serverRefresh != null) return
        serverRefresh = AppWork.launch("server refresh") {
            coroutineScope {
                launch { Shelves.sync() }
                launch { Extras.refresh() }
                launch { GOGAccount.refresh() }        // a connected GOG account's library
            }
            library.rescore()
            AppWork.launch("manuals") { Manuals.sync(library) }     // installed games' manuals from our collection; nothing waits
            serverRefresh = null
            Shot.reach(Shot.Mark.Server)
        }
    }

    /** The app is at the front: at launch (once the feed is in) and on every return. */
    fun cameToFront() {
        ReviewAsk.noteSession()
        Usage.opened()                           // counted once a day per install (the server keeps one row)
        Noticeboard.cameBack()                   // back after a long time away: a new session, the next card may show
        Noticeboard.refresh()                    // the studio's word and the store's newest (docs/NOTICES.md)
        refreshServer()
    }

    // The feed first: everything about games comes from it. Once a PROCESS, on the app's own scope
    // (Twin's mapping: a scene's launch work). Android may recreate this activity while the work
    // runs (the app's own language applied a moment after the start, a fold, night mode), which
    // cancels an effect; and a guard kept in saved state came back "done" in a new process that
    // had done none of it. Either way the launch's rescan, save refresh and dev flags never ran
    // (1 launch in 4 on a busy emulator, 29 Nov 2026).
    LaunchedEffect(Unit) {
        if (Launch.started) return@LaunchedEffect
        Launch.started = true
        AppWork.launch("launch") {
            Feed.sync()
            AppWork.launch("ratings") { Ratings.load() }     // the players' ratings, once a launch; nothing waits for them
            cameToFront()
            Launch.fronted = true
            app.apexx.pointyclicky.services.Downloader.fileArrived()   // a first launch's arrived files waited for the game list
            val arrived = library.rescan()
            library.refreshSaves()
            library.rescore()
            library.identifyCopies()
            // Dev launch options (DevLaunch): it does the work; the screen it asks for is opened below,
            // by whichever RootView is up by then.
            if (launchPending) {
                val jump = DevLaunch.run(library)
                if (jump.play == null) Launch.jump = jump
                else AppWork.launch("dev play") {
                    library.refreshSaves()           // `-resume` needs the save list first
                    delay(300)
                    Launch.jump = jump
                }
                consumed()
            }
            Launch.touchIntro = app.apexx.pointyclicky.models.TouchIntro.due
            Launch.crashAsk = CrashCatch.pending()
            AppWork.launch("crash catch outbox") { CrashCatch.flush(library) }   // a crash catch's saves still to send
            Shot.reach(Shot.Mark.Launched)
            // MT-32 files in games' folders: once after this update, and in games no install brought.
            app.apexx.pointyclicky.services.MT32Harvest.launch(found = arrived.isNotEmpty())
        }
    }
    // What the dev flags asked for, opened here once the launch's work has it ready.
    LaunchedEffect(Launch.jump) {
        val jump = Launch.jump ?: return@LaunchedEffect
        jump.tab?.let { tab = it.raw }
        jump.route?.let { path.add(it) }
        jump.game?.let { open(it) }
        // `-rewind-page` (with `-game <id>`): that game's Rewind page over its page.
        if (DevArgs.has("-rewind-page")) jump.game?.let { path.add("rewind:${it.id}") }
        // `-slot <n>` (with `-resume`): that save, as Rewind from a game's page starts it.
        jump.manual?.let { ManualReader.open(it) }
        jump.play?.let { (game, resume) -> start(game, if (resume) DevArgs.value("-slot")?.toIntOrNull() ?: library.newestSlot(game) else null) }
        Launch.jump = null
    }
    // Back to the front: the server may have changed things meanwhile; saves copied in too.
    // (A resume before the launch's work has said so itself is the launch's own.)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { Noticeboard.leftApp() }     // a long time away is a new session
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!Launch.fronted) return@LifecycleEventEffect
        cameToFront()
        if (!playing) AppWork.launch("saves on return") { library.refreshSaves() }   // and saves copied in meanwhile
        AppWork.launch("crash catch outbox") { CrashCatch.flush(library) }               // a crash catch's saves still to send
    }
    // Every message gets its own clock, so it clears whichever pane is up.
    LaunchedEffect(Toast.message) {
        if (Toast.message == null) return@LaunchedEffect
        // Dev: `-toast-stays` keeps a toast up until the next one (Twin's stops: three seconds is shorter than a capture of two phones).
        if (DevArgs.has("-toast-stays")) return@LaunchedEffect
        delay(3000)
        Toast.clear()
    }
    BackHandler(enabled = path.isNotEmpty()) { Sfx.play(Sfx.Back); pop() }

    CompositionLocalProvider(LocalLibrary provides library, LocalOpenRoute provides { r: String -> path.add(r) },
        app.apexx.pointyclicky.components.LocalPlay provides ::start) {
        PixelGrid {
            val bottom = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toFloat() }
            // The system keyboard is up (All games' search): the tab bar steps aside and the
            // shelf ends at the keyboard's top (Twin's mapping: a bar that steps aside for the keyboard).
            val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            key(Feed.revision) {      // a new feed redraws every screen from it
                // Hidden from TalkBack while GOG's sign-in covers it.
                Box(Modifier.fillMaxSize().background(theme.ink).then(if (GOGSignIn.stage != GOGSignIn.Stage.Idle) Modifier.clearAndSetSemantics {} else Modifier)) {
                    app.apexx.pointyclicky.design.PixelVStack(Modifier.fillMaxSize(), spacing = 0f) {
                        Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding().then(if (path.isEmpty() && !typing) Modifier else Modifier.navigationBarsPadding()).imePadding()) {
                            val top = path.lastOrNull()
                            // The shelf, hidden from TalkBack while a page covers it.
                            Box(if (top != null) Modifier.clearAndSetSemantics {} else Modifier) {
                                when (AppTab.of(tab) ?: AppTab.Home) {
                                    AppTab.Home -> HomeView({ tab = it.raw }, ::start, ::open) { path.add("setup") }
                                    AppTab.Library -> LibraryView({ tab = it.raw }, ::start, ::open)
                                    AppTab.Add -> AddGamesView(::open)
                                }
                            }
                            // A page under the one on top keeps its state (its scroll, what's open), as a
                            // NavigationStack keeps the pages beneath alive: each page's saveable state is held by
                            // its place in the stack and dropped when it is popped (a game's page after its Rewind page).
                            if (top != null) {
                                val place = "${path.lastIndex}:$top"
                                key(place) { pages.SaveableStateProvider(place) { Page(top, ::start) { pop() } } }
                            }
                            Toast.message?.let { m ->
                                OverlayRoom(VerticalEdge.Bottom) {
                                    PixelToast(m, icon = if (Toast.good) "check" else "close", color = if (Toast.good) theme.amber else theme.red)
                                }
                            }
                        }
                        // The shelf's own (iOS: a safe-area inset on the root): a page pushed over it
                        // covers the whole screen, as iOS's stack does.
                        if (path.isEmpty() && !typing) Box(if (app.apexx.pointyclicky.components.OverShelf.count > 0) Modifier.clearAndSetSemantics {} else Modifier) {
                            PixelTabBar(AppTab.of(tab) ?: AppTab.Home, { tab = it.raw; clearPath() }, bottomInset = bottom)
                        }
                    }
                    // THE END: a finish just made, revealed once over the shelf as the play screen goes
                    // (TheEndCard), with Share and the way to the collection.
                    val finish = library.celebration
                    val finished = finish?.let { Catalog.game(it.gameID) }
                    if (finish != null && finished != null && !playing) {
                        // Its way on: Library › THE END, where the finish's frame settles into its place.
                        TheEndCard(finished, TheEndMode.Finished(finish)) {
                            library.showInCollection()
                            clearPath()
                            tab = AppTab.Library.raw
                        }
                    }
                    // The review sheet: the automatic ask, or Setup's Rate and "Something wrong?" rows.
                    ReviewAsk.mode?.let { if (!playing && library.celebration == null) ReviewSheet(it) }
                    // MT-32 files a game came with: offered on the shelf, never over an install or its toast.
                    MT32Harvest.offer?.let { offer -> if (Toast.message == null && Installs.stage.isEmpty()) MT32OfferDialog(offer) }
                    // Direct Touch's card, once, as the app opens: on the shelf, never over a game or another box.
                    Launch.touchIntro?.let { which ->
                        if (!playing && library.celebration == null && ReviewAsk.mode == null && MT32Harvest.offer == null)
                            app.apexx.pointyclicky.components.TouchIntroCard(which) { Launch.touchIntro = null }
                    }
                    // The crash catch's ask (CrashAskCard): on Home alone, never over a game, a page or another box.
                    Launch.crashAsk?.let { (marker, game) ->
                        if (AppTab.of(tab) == AppTab.Home && path.isEmpty() && !playing && Launch.touchIntro == null && library.celebration == null &&
                            ReviewAsk.mode == null && MT32Harvest.offer == null)
                            CrashAskCard(marker, game) { Launch.crashAsk = null }
                    }
                }
            }
            // GOG's sign-in, whichever screen started it: GOG's page, Connecting…, or that it didn't work.
            // Out here, clear of the screens a new feed draws again.
            GOGFlow()
        }
    }
}

/** A page pushed onto the shelf: a game's page, Setup (at a card for "setup:<focus>": MT-32 sound, a
 *  notice's section) or Licences,
 *  under the pixel back bar. */
@Composable
private fun Page(route: String, play: (Game, Int?) -> Unit, back: () -> Unit) {
    // A game's Rewind page carries its own way back in its heading (the game's name), no back bar.
    if (route.startsWith("rewind:")) {
        Catalog.game(route.removePrefix("rewind:"))?.let { app.apexx.pointyclicky.components.RewindPage(it, back, play) }
        return
    }
    PixelNavigation("", back) {
        Box(Modifier.fillMaxWidth().weight(1f).background(LocalTheme.current.ink)) {
            when {
                route.startsWith("game:") -> Catalog.game(route.removePrefix("game:"))?.let { GameDetailView(it, play) }
                route == "licences" -> LicencesView()
                else -> SettingsView(focus = route.takeIf { it.startsWith("setup:") }?.removePrefix("setup:"), back = back)
            }
        }
    }
}
