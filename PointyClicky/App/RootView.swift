// Android: app/RootView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The pages pushed onto the shelf's stack besides a game's own page; `setupAt`, Setup opened at
/// one section (a game's page: MT-32 sound; a notice's `setup` button); `rewind`, a game's
/// moments as their own page (RewindPage).
enum Route: Hashable { case setup, licences, setupAt(SettingsView.Focus), rewind(String) }

/// Pushes a page onto the shelf's stack, for a button that opens one (Rewind on a game's page), or
/// a game's own page (a frame's record in THE END's cabinet). A struct, not a bare closure, so the
/// environment doesn't treat every update as a change.
struct PushRoute {
    let push: (Route) -> Void
    let page: (Game) -> Void
    func callAsFunction(_ route: Route) { push(route) }
    func callAsFunction(_ game: Game) { page(game) }
}

extension EnvironmentValues {
    @Entry var pushRoute = PushRoute(push: { _ in }, page: { _ in })
}

extension View {
    /// What every screen reads from the environment: the shelf and the
    /// play screen (presented outside this hierarchy) both get it here.
    func appEnvironment(_ library: Library) -> some View {
        environment(library)
    }
}

/// A nearly square phone screen's shelves (the closed Duo's cover; docs/ipad/wireframes, frame 24):
/// the strip down its side that held the status bar given back, so the cards and the tab bar take
/// the full width (SquatShelves), and the status bar hidden, so the logo centres on the whole screen
/// (SquatStatusBar, on the root). Left alone everywhere else (the iPhone keeps its status bar; an
/// iPad's header hides its own, WideHeader).
/// A big screen's shelves too (an opened iPhone Duo's inner screen keeps an 84 pt strip down its
/// right side, where an iPad has none): the panes take the width, as the wide layout is drawn for.
/// Every page, the root's and each one pushed over it (RootView.shelves).
private struct SquatShelves: ViewModifier {
    let fullWidth: Bool
    func body(content: Content) -> some View {
        if fullWidth { content.ignoresSafeArea(.container, edges: .horizontal) } else { content }
    }
}

private struct SquatStatusBar: ViewModifier {
    let squat: Bool
    func body(content: Content) -> some View {
        if squat { content.statusBarHidden(true) } else { content }
    }
}

/// Tabs, navigation, the play sheet and the toast. Everything hangs off here.
struct RootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @Environment(Library.self) private var library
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
    /// The window is a nearly square phone screen's (PixelScale.isSquat).
    @State private var squat = false
    /// The window is a big screen's (PixelScale.isBig): its shelves take the full width too.
    @State private var big = false
    /// The window has the wide layouts (the header in place of the tab bar): Setup is its fourth tab there.
    @State private var wide = false
    /// Setup is the tab showing (the wide layouts: it switches in place like Home, Library and Add).
    @State private var setupTab = false
    /// Direct Touch's one-time card still to show (TouchIntro), read once the launch has settled.
    @State private var touchIntro: String?
    /// The crash catch's ask still to make (CrashCatch.pending), read once the launch has settled.
    @State private var crashAsk: (marker: CrashCatch.Marker, game: Game)?
    @Environment(\.displayScale) private var displayScale

    /// The system keyboard is over the screen: its end frame overlaps the screen by more than a
    /// bar's worth (a hardware keyboard's shortcut strip doesn't lift the tray; nor does an empty frame).
    private static func keyboardUp(_ note: Notification) -> Bool {
        guard let end = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect,
              let screen = (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.screen.bounds else { return false }
        return end.intersection(screen).height > keyboardFloor
    }
    /// Taller than the shortcut strip a hardware keyboard leaves (about 55 pt), shorter than any keyboard.
    private static let keyboardFloor: CGFloat = 120

    var body: some View {
        GeometryReader { geo in
            NavigationStack(path: $path) {
                content
                    .id(Feed.shared.revision)      // a new feed redraws every screen from it
                    // The stack paints the system's black over anything behind it; ours goes on top.
                    .background(theme.ink.ignoresSafeArea())
                    .overlay { OverlayRoom(edge: .bottom) { toast }.allowsHitTesting(false) }
                    .safeAreaInset(edge: .bottom, spacing: 0) {
                        if !typing {
                            WideOr(wide: EmptyView()) {
                                PixelTabBar(selection: $tab, bottomInset: geo.safeAreaInsets.bottom)
                                    // Right down to the glass: the boxes fill the home-indicator zone.
                                    .padding(.bottom, -geo.safeAreaInsets.bottom)
                            }
                        }
                    }
                    .modifier(wideHeader)
                    // Typing is the keyboard's frame on the screen, not its notifications: the closed iPhone
                    // Duo's cover says "keyboard shows" around play on its side with no keyboard there, and
                    // the tab bar stayed hidden behind it (23 Dec 2026).
                    .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { note in
                        typing = Self.keyboardUp(note)
                    }
                    .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in typing = false }
                    #if DEBUG
                    // Developer › Notices: a sample loaded, back to Home to see it.
                    .onReceive(NotificationCenter.default.publisher(for: DevNotices.home)) { _ in
                        path = NavigationPath(); setupTab = false; tab = .home
                    }
                    #endif
                    .navigationDestination(for: Route.self) { route in
                        switch route {
                        case .setup: SettingsView().pixelNavigation(title: "", tabLike: true).modifier(wideHeader).modifier(shelves)
                        case .setupAt(let focus): SettingsView(focus: focus).pixelNavigation(title: "").modifier(wideHeader).modifier(shelves)
                        case .licences: LicencesView().pixelNavigation(title: "").modifier(wideHeader).modifier(shelves)
                        case .rewind(let id):
                            if let game = Catalog.game(id) { RewindPage(game: game, play: start).modifier(wideHeader).modifier(shelves) }
                        }
                    }
                    .navigationDestination(for: Game.self) { game in
                        GameDetailView(game: game, play: start)
                            .pixelNavigation(title: "", back: tab == .add ? AddGamesView.title : tab.title)
                            .modifier(wideHeader)
                            .modifier(shelves)
                    }
                    .toolbar(.hidden, for: .navigationBar)
                    // A nearly square phone screen (the closed Duo's cover) or a big screen: the shelves
                    // take its full width; the cover's status bar hidden (PixelScale.isSquat; SquatShelves, above).
                    .modifier(shelves)
                    // Back past Setup (a swipe, Back, a tab): it's no longer in the stack.
                    .onChange(of: path.count) { _, depth in
                        if let d = setupDepth, depth < d { setupDepth = nil }
                    }
                    .onChange(of: geo.size, initial: true) {
                        let whole = CGSize(width: geo.size.width + geo.safeAreaInsets.leading + geo.safeAreaInsets.trailing,
                                           height: geo.size.height + geo.safeAreaInsets.top + geo.safeAreaInsets.bottom)
                        squat = PixelScale.isSquat(whole)
                        big = PixelScale.isBig(whole)
                        wide = Layout(width: whole.width / PixelScale.forScreen(whole, displayScale: displayScale)) != .compact
                    }
                    // Any way to another tab (a link on Home, an opened file) leaves the Setup tab.
                    .onChange(of: tab) { _, _ in setupTab = false }
                    // Setup kept across a fold or an unfold of the Duo: the tab on the wide layouts, pushed on a phone.
                    .onChange(of: wide) { _, now in
                        if now, let d = setupDepth, path.count == d { path = NavigationPath(); setupDepth = nil; setupTab = true }
                        if !now, setupTab { setupTab = false; push(.setup) }
                    }
            }

            .environment(\.pushRoute, PushRoute(push: { push($0) }, page: { path.append($0) }))
            .tint(theme.amber)
            .background(theme.ink)
        }
        // THE END: a finish just made, revealed once over the shelf as the play screen goes
        // (TheEndCard), with Share and the way to the collection.
        .overlay {
            if let finish = library.celebration, !playing, let game = Catalog.game(finish.gameID) {
                // Its way on: Library › THE END, where the finish's frame settles into its place.
                TheEndCard(game: game, mode: .finished(finish)) {
                    library.showInCollection()
                    path = NavigationPath()
                    tab = .library
                }
                .transition(.opacity)
            }
        }
        // The review sheet: the automatic ask, or Setup's Rate and "Something wrong?" rows. Never over a game.
        .overlay {
            if let mode = ReviewAsk.shared.mode, !playing, library.celebration == nil { ReviewSheet(mode: mode) }
        }
        // MT-32 files a game came with: offered on the shelf, never over a game, an install or its toast.
        .overlay {
            if let offer = MT32Harvest.shared.offer, !playing, Toast.shared.message == nil, Installs.shared.stage.isEmpty {
                MT32OfferDialog(offer: offer)
            }
        }
        // Direct Touch's card, once, as the app opens: on the shelf, never over a game or another box.
        .overlay {
            if let which = touchIntro, !playing, library.celebration == nil, ReviewAsk.shared.mode == nil, MT32Harvest.shared.offer == nil {
                TouchIntroCard(which: which) { touchIntro = nil }
            }
        }
        // The crash catch's ask (CrashAskCard): on Home alone, never over a game, a page or another box.
        .overlay {
            if let ask = crashAsk, tab == .home, path.isEmpty, !setupTab, !playing, touchIntro == nil, library.celebration == nil,
               ReviewAsk.shared.mode == nil, MT32Harvest.shared.offer == nil {
                CrashAskCard(marker: ask.marker, game: ask.game) { crashAsk = nil }
            }
        }
        // GOG's sign-in, whichever screen started it: Connecting…, or that it didn't work.
        // Out here, clear of the screens a new feed draws again.
        .overlay { GOGFlow() }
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
        // The screen's corner, from UIKit's public concentric corners (the tab bar's glass curve).
        .background(ScreenCornerProbe().ignoresSafeArea().allowsHitTesting(false))
        .background(WindowWatcher())     // the Duo's fold and the window's size, watched from the window (Fold, Orientation)
        .preferredColorScheme(.dark)
        .modifier(SquatStatusBar(squat: squat))
        .persistentSystemOverlays(playing ? .hidden : .automatic)
        // In play, a swipe in from an edge (home, Control Centre, notifications) needs a second
        // swipe: the whole screen is the game's, and a slide that starts at an edge is a slide in
        // the game, not a way out (Kevin's report, 24 Dec 2026). Outside play, the system's way.
        .defersSystemGestures(on: playing ? .all : [])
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
            touchIntro = TouchIntro.due
            crashAsk = CrashCatch.pending()
            Task { await CrashCatch.flush(library: library) }   // a crash catch's saves still to send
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
                Task { await CrashCatch.flush(library: library) }        // a crash catch's saves still to send
            }
            if phase == .background { Noticeboard.shared.leftApp() }     // a long time away is a new session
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
    /// its saves and Start a new game, a ready game's Play now, Rewind's very beginning in play, `-play`).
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
        HoldAction.settle(game.id, lastPlayed: library.lastPlayed(game), standard: ControlsGuide.flippedByDefaultKnown(game.id))   // before this start counts as played
        library.touch(game)
        Usage.played(game)
        // A copy whose sound the old ScummVM Tools squashed plays silent: said, never silent (SquashedAudio).
        if SquashedAudio.found(in: Paths.game(for: game), gameID: game.id) { Toast.say(SquashedAudio.words(game), good: false) }
        let before = library.percent(for: game)
        // The indicator belongs to the shelf until the play screen has fully
        // arrived, so it would flash along one edge mid-rotation: hide it first.
        playing = true
        // Rewind's very beginning, confirmed in play: once the screen has gone, the game from the top.
        let again = Flag()
        Orientation.present(
            PlayView(game: game, slot: slot, copy: library.copy(of: game),
                     language: library.language(of: game), startLanguage: library.startLanguage(of: game),
                     startAgain: { again.on = true })
                .appEnvironment(library)
                .pixelGrid(play: true),
            onDismissed: {
                playing = false
                Task {
                    await library.refreshSaves()
                    if again.on { start(game); return }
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
                        !playing && Toast.shared.message == nil && MT32Harvest.shared.offer == nil && library.celebration == nil
                    }
                }
            }
        )
    }


    /// The app is at the front: at launch (once the feed is in) and on every
    /// return. Everything that happens on both goes here, once.
    private func cameToFront() {
        // The app's settings allow landscape (play needs it), so a phone held
        // sideways can open the shelf sideways: on a phone the shelf is portrait.
        if !playing { Orientation.lock(Orientation.menus) }
        ReviewAsk.shared.noteSession()
        Usage.opened()                           // counted once a day per install (the server keeps one row)
        #if DEBUG
        DevNotices.launch(library)               // dev: `-board-sample <n>`
        #endif
        Noticeboard.shared.cameBack()            // back after a long time away: a new session, the next card may show
        Noticeboard.shared.refresh()             // the studio's word and the store's newest (docs/NOTICES.md)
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
            Task { await Manuals.shared.sync(library) }     // installed games' manuals from our collection; nothing waits
            serverRefresh = nil
            #if DEBUG
            Shot.reach(.server)
            #endif
        }
    }

    /// The wide layout's header in place of the tab bar, over every page (docs/ipad/PLAN.md); a
    /// tab pressed there goes back to its screen.
    private var wideHeader: WideHeaderInset {
        WideHeaderInset(tab: Binding(get: { tab }, set: { tab = $0; setupTab = false; path = NavigationPath() }),
                        inSetup: inSetup) {
            openSetup()
        }
    }
    /// Every page's width on a squat or big screen (SquatShelves): the root's and each page pushed over it.
    private var shelves: SquatShelves { SquatShelves(fullWidth: squat || big) }
    /// On an iPad Setup is the header's fourth tab (7 Dec 2026; switching in place since
    /// 14 Dec, like the other three): its gear lit, no Back. Lit while Setup is the tab showing, or,
    /// on a phone, while its pushed page (or a page opened from it, Licences) is in the stack.
    private var inSetup: Bool { setupTab || (setupDepth.map { path.count >= $0 } ?? false) }
    /// The stack's depth with Setup on top when it was pushed; nil when Setup isn't in the stack.
    @State private var setupDepth: Int?

    /// Every page pushed onto the stack by a route comes through here (value links push
    /// Licences and MT-32 themselves); Setup goes to openSetup, a tab where the layout is wide.
    private func push(_ route: Route) {
        if route == .setup { openSetup(); return }
        path.append(route)
    }

    /// Setup, however it's asked for (the header's gear, Home's cog, `-setup`): the tab, in place,
    /// on the wide layouts; pushed over the shelf on a phone (its gear and Back).
    private func openSetup() {
        if wide {
            path = NavigationPath(); setupDepth = nil; setupTab = true
        } else if !inSetup {
            path.append(Route.setup); setupDepth = path.count
        }
    }

    /// Dev launch options (DevLaunch): it does the work; the screen it asks for is opened here.
    private func applyLaunchArguments() {
        let jump = DevLaunch.run(library: library)
        if let t = jump.tab { tab = t }
        #if DEBUG
        if DevArgs.has("-review") { ReviewAsk.shared.mode = .ask }          // the sheet, without the gates
        // `-crash-ask <game>`: the crash catch's ask for that game's newest save (`-crash-ask-send`: Send pressed).
        if let g = DevArgs.value("-crash-ask").flatMap(Catalog.game) { CrashCatch.fake(g, library: library) }
        // Setup's "Something wrong?" (`-report-game <id>`: as if opened from that game's page)
        if DevArgs.has("-report") { ReviewAsk.shared.tell(about: DevArgs.value("-report-game").flatMap(Catalog.game)) }
        #endif
        if let r = jump.route { push(r) }
        if let g = jump.game { path.append(g) }
        #if DEBUG
        // `-rewind-page` (with `-game <id>`): that game's Rewind page over its page.
        if DevArgs.has("-rewind-page"), let g = jump.game { path.append(Route.rewind(g.id)) }
        #endif
        if let manual = jump.manual { ManualReader.open(manual) }
        if let (game, resume) = jump.play {
            Task {
                await library.refreshSaves()           // `-resume` needs the save list first
                try? await Task.sleep(for: .milliseconds(300))
                // `-slot <n>` (with `-resume`): that save, as Rewind from a game's page starts it.
                start(game, slot: resume ? DevArgs.value("-slot").flatMap { Int($0) } ?? library.newestSlot(for: game) : nil)
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        if setupTab && wide {
            SettingsView().pixelNavigation(title: "", tabLike: true)
        } else {
            tabContent
        }
    }

    @ViewBuilder
    private var tabContent: some View {
        switch tab {
        case .home: HomeView(tab: $tab, play: start) { push(.setup) }
        case .library: LibraryView(tab: $tab, play: start)
        case .add: AddGamesView(play: start)
        }
    }

    @ViewBuilder
    private var toast: some View {
        if let message = Toast.shared.message {
            PixelToast(message: message, icon: Toast.shared.good ? "check" : "close", color: Toast.shared.good ? theme.amber : theme.red)
                .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }
}

/// A yes the play screen gives back to whoever presented it (Rewind's very beginning, confirmed).
private final class Flag { var on = false }

