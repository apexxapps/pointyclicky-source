// Android: app/RootView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The pages pushed onto the shelf's stack besides a game's own page.
enum Route: Hashable { case setup, licences, mt32 }

extension View {
    /// What every screen reads from the environment: the shelf and the
    /// play screen (presented outside this hierarchy) both get it here.
    func appEnvironment(_ library: Library, _ settings: Settings) -> some View {
        environment(library).environment(settings)
    }
}

/// Tabs, navigation, the play sheet and the toast. Everything hangs off here.
struct RootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @Environment(Library.self) private var library
    @Environment(Settings.self) private var settings
    @Environment(\.theme) private var theme
    @State private var tab = AppTab.home
    @State private var playing = false      // hides the shelf's home indicator while play is presented
    @State private var path = NavigationPath()
    @State private var serverRefresh: Task<Void, Never>?
    /// The start-up below runs once: leaving a game brings the shelf back, which would run it again.
    @State private var started = false
    /// The system keyboard is up (All games' search): the tray steps aside, or the
    /// keyboard would lift it over the list.
    @State private var typing = false

    var body: some View {
        GeometryReader { geo in
            NavigationStack(path: $path) {
                content
                    .id(Feed.shared.revision)      // a new feed redraws every screen from it
                    // The stack paints the system's black over anything behind it; ours goes on top.
                    .background(theme.ink.ignoresSafeArea())
                    .overlay(alignment: .bottom) { toast }
                    .safeAreaInset(edge: .bottom, spacing: 0) {
                        if !typing {
                            PixelTabBar(selection: $tab, bottomInset: geo.safeAreaInsets.bottom)
                                // Right down to the glass: the boxes fill the home-indicator zone.
                                .padding(.bottom, -geo.safeAreaInsets.bottom)
                        }
                    }
                    .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in typing = true }
                    .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in typing = false }
                    .navigationDestination(for: Route.self) { route in
                        switch route {
                        case .setup: SettingsView().pixelNavigation(title: "")
                        case .mt32: SettingsView(focus: .mt32).pixelNavigation(title: "")
                        case .licences: LicencesView().pixelNavigation(title: "")
                        }
                    }
                    .navigationDestination(for: Game.self) { game in
                        GameDetailView(game: game, play: start)
                            .pixelNavigation(title: "")
                    }
                    .toolbar(.hidden, for: .navigationBar)
            }
            .tint(theme.amber)
            .background(theme.ink)
        }
        // The review sheet: the automatic ask, or Setup's Rate and "Something wrong?" rows. Never over a game.
        .overlay {
            if let mode = ReviewAsk.shared.mode, !playing { ReviewSheet(mode: mode) }
        }
        // MT-32 files a game came with: offered on the shelf, never over a game, an install or its toast.
        .overlay {
            if let offer = MT32Harvest.shared.offer, !playing, Toast.shared.message == nil, Installs.shared.stage.isEmpty {
                MT32OfferDialog(offer: offer)
            }
        }
        .pixelGrid()
        .animation(.easeOut(duration: 0.2), value: Toast.shared.message)
        // Every message gets its own clock, so it clears whichever pane is up.
        // In a game, nothing (14 Nov 2026: "leave the game alone"): a
        // toast that comes due mid-game, a download's "ready" say, waits under
        // the play screen and its clock starts once the shelf is back.
        .task(id: "\(Toast.shared.message ?? "")|\(playing)") {
            guard Toast.shared.message != nil, !playing else { return }
            // Dev: `-toast-stays` keeps a toast up until the next one (Twin's stops: three seconds is shorter than a capture of two phones).
            if DevArgs.has("-toast-stays") { return }
            try? await Task.sleep(for: .seconds(3))
            Toast.shared.clear()
        }
        .background(theme.ink.ignoresSafeArea())
        .preferredColorScheme(.dark)
        .persistentSystemOverlays(playing ? .hidden : .automatic)
        // The feed first: everything about games (names, covers, what files
        // identify them) comes from it, so recognising games, Steel Sky's
        // first unpack and dev shortcuts all wait for it.
        .task {
            guard !started else { return }
            started = true
            // Portrait before the feed's wait, not after it (cameToFront locks it too).
            if !playing { Orientation.lock(Orientation.menus) }
            await Feed.shared.sync()
            Task { await Ratings.shared.load() }     // the players' ratings, once a launch; nothing waits for them
            cameToFront()
            Downloader.shared.fileArrived()     // a first launch's arrived files waited for the game list
            let arrived = library.rescan()
            await library.refreshSaves()
            library.rescore()
            // Which copy each game is (Your version): asked once for games installed
            // before the library kept it, before anything can start a game.
            await library.identifyCopies()
            applyLaunchArguments()
            #if DEBUG
            Shot.reach(.launched)
            #endif
            // MT-32 files in games' folders: once after this update, and in games no install brought.
            MT32Harvest.shared.launch(found: !arrived.isEmpty)
        }
        // Unpacking yields to a game being played (Installer.yield).
        .onChange(of: playing) { _, now in Installer.yield(now) }
        // Back to the front: the server may have changed the extras password meanwhile.
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                cameToFront()
                CloudSaves.shared.sync(library)          // saves made on another device meanwhile
                if !playing { Task { await library.refreshSaves() } }   // and saves copied in from Files or a computer
            }
        }
        // "Open in PointyClicky": a zip or a disc image (.iso) handed over by Safari, Files, Mail
        // or AirDrop is imported there and then. Opened in place, the original stays where it is; a copy
        // iOS made in Documents/Inbox goes once its games are in (Paths: Documents stays empty).
        .onOpenURL { url in
            tab = .add
            Task {
                let found = await Installer.importItem(at: url, into: library)
                if !found.isEmpty { Paths.removeFromInbox(url) }
            }
        }
    }

    /// Only a game whose files are here can start; otherwise say so. Every way
    /// to play comes through here (Home's card and rows, the page's Continue,
    /// its saves and Start a new game, a ready game's Play now, `-play`).
    /// The play screen is presented as a landscape-only controller (see
    /// Orientation). `slot` is the save to load as the game boots (Continue,
    /// or a chosen save); nil plays from the top with the game's own intro.
    #if DEBUG
    @MainActor private static var againDone = false
    #endif

    private func start(_ game: Game, slot: Int? = nil) {
        guard EngineFactory.canPlay(game) else { Toast.say("\(game.title) isn't on this device", good: false); return }
        // Never from files that are coming in: a first install, or an upgrade about
        // to replace the copy here (13 Nov 2026). The screens show the
        // install's bar where a play control would be (InstallBar); this is the net.
        if let stage = Installs.shared.stage[game.id] {
            Sfx.play(.error)
            Toast.say("\(game.shortTitle) is still \(stage.isDownloading ? "downloading" : "being set up").", good: false)
            return
        }
        library.touch(game)
        Usage.played(game)
        let before = library.percent(for: game)
        // The indicator belongs to the shelf until the play screen has fully
        // arrived, so it would flash along one edge mid-rotation: hide it first.
        playing = true
        Orientation.present(
            PlayView(game: game, slot: slot, copy: library.copy(of: game),
                     language: library.language(of: game), startLanguage: library.startLanguage(of: game))
                .appEnvironment(library, settings)
                .pixelGrid(),
            onDismissed: {
                playing = false
                Task {
                    await library.refreshSaves()
                    #if DEBUG
                    // `-again <seconds>`: Continue the same game once more, that long after leaving it
                    // (Leave then Continue at once, while the last session may still be winding down).
                    if let secs = DevArgs.value("-again").flatMap(Double.init), !Self.againDone {
                        Self.againDone = true
                        try? await Task.sleep(for: .seconds(secs))
                        start(game, slot: library.newestSlot(for: game))
                        return
                    }
                    #endif
                    // Real progress just made: the moment for the review ask, a beat later, if the shelf is quiet.
                    ReviewAsk.shared.played(from: before, to: library.percent(for: game)) {
                        !playing && Toast.shared.message == nil && MT32Harvest.shared.offer == nil
                    }
                }
            }
        )
    }


    /// The app is at the front: at launch (once the feed is in) and on every
    /// return. Everything that happens on both goes here, once.
    private func cameToFront() {
        // The app's settings allow landscape (play needs it), so a phone held
        // sideways can open the shelf sideways: the shelf is portrait.
        if !playing { Orientation.lock(Orientation.menus) }
        ReviewAsk.shared.noteSession()
        Usage.opened()                           // counted once a day per install (the server keeps one row)
        refreshServer()
    }

    /// What the server holds besides the feed, asked at launch and on every
    /// return to the front: walkthroughs and room maps (then every save is
    /// scored again), and the extras password. One at a time.
    private func refreshServer() {
        guard serverRefresh == nil else { return }
        serverRefresh = Task {
            async let shelves: Void = Shelves.sync()
            async let extras: Void = Extras.shared.refresh()
            async let gog: Void = GOGAccount.shared.refresh()        // a connected GOG account's library
            _ = await (shelves, extras, gog)
            library.rescore()
            serverRefresh = nil
            #if DEBUG
            Shot.reach(.server)
            #endif
        }
    }

    /// Dev launch options (DevLaunch): it does the work; the screen it asks for is opened here.
    private func applyLaunchArguments() {
        let jump = DevLaunch.run(library: library)
        if let t = jump.tab { tab = t }
        #if DEBUG
        if DevArgs.has("-review") { ReviewAsk.shared.mode = .ask }          // the sheet, without the gates
        if DevArgs.has("-review-tell") { ReviewAsk.shared.mode = .tell }
        #endif
        if let r = jump.route { path.append(r) }
        if let g = jump.game { path.append(g) }
        if let (game, resume) = jump.play {
            Task {
                await library.refreshSaves()           // `-resume` needs the save list first
                try? await Task.sleep(for: .milliseconds(300))
                start(game, slot: resume ? library.newestSlot(for: game) : nil)
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch tab {
        case .home: HomeView(tab: $tab, play: start) { path.append(Route.setup) }
        case .library: LibraryView(tab: $tab)
        case .add: AddGamesView()
        }
    }

    @ViewBuilder
    private var toast: some View {
        if let message = Toast.shared.message {
            PixelToast(message: message, icon: Toast.shared.good ? "check" : "close", color: Toast.shared.good ? theme.amber : theme.red)
                .pad(.bottom, Space.screen)
                .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }
}
