// Android: screens/HomeView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Open the app: the game you're in the middle of, one button to carry on,
/// the others you've started, each with its own button, and your collection.
/// One design on every screen (docs/ipad/PLAN.md, "Two siblings"): Playing now as the
/// save's scene with the box over its foot (HeroCard), Also in play as slim cards
/// (PlayingTile), Your collection as a shelf of boxes (CoverShelf); a first launch is
/// FirstAdventure. The iPhone stacks them under its big logo (frame 23); the iPad arranges
/// them as its dashboard under the header (frames 1 and 4).
struct HomeView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @Binding var tab: AppTab
    var play: (Game, Int?) -> Void      // the game and the save to continue from
    var openSettings: () -> Void = {}
    /// The free-game pick, held from the moment it's offered until the player is done with it.
    @State private var welcome: [Game] = []
    /// The one picked from it, coming in (the iPhone's card and the iPad's FirstAdventure share it).
    @State private var picked: Game?
    /// A game with a better copy on offer, shown here once (Upgrades.forHome).
    @State private var upgrade: Game?
    /// Play again asked on the card (a playthrough that has reached its ending): its confirm.
    @State private var startAgain: Game?
    /// A notice's `more` sheet, open over Home, and the card it came from (docs/NOTICES.md).
    @State private var noticeSheet: (sheet: BoardSheet, card: NoticeCard)?
    /// Playing now's card's width, for a wide column's notice (NoticeSlot).
    @State private var cardWidth: CGFloat = 0
    @Environment(\.pushRoute) private var pushRoute
    @Environment(\.openURL) private var openURL
    @Environment(\.bigScreen) private var bigScreen

    /// What the empty card says: the one game there, or how to start.
    private var emptyMessage: String {
        if library.games.isEmpty { return "Your library is empty. Bring a game you own, or grab a free classic." }
        if library.games.count == 1 { return "\(library.games[0].title) is in your library, ready to play." }
        return "Pick a game from your library and it will be waiting here."
    }

    /// What an upgrade depends on: the grant's masters, the GOG library (what it owns
    /// lands after launch), which copies are here.
    private var upgradeInputs: String {
        let masters = Extras.shared.grant?.masters?.map { "\($0.key)=\($0.value.version)" }.sorted().joined(separator: ",") ?? ""
        let copies = library.games.map { "\($0.id):\(library.edition(of: $0)?.id ?? "?")" }.joined(separator: ",")
        let gog = GOGAccount.shared.ownedGames.map(\.id).joined(separator: ",")
        let missing = library.missingParts.map { "\($0.key)=\($0.value)" }.sorted().joined(separator: ",")
        return "\(masters)|\(GOGAccount.shared.connected):\(gog)|\(copies)|\(missing)"
    }

    @Environment(\.layout) private var layout
    @Environment(\.screen) private var screen

    var body: some View {
        ScrollView { Group {
            let compact = layout == .compact
            if compact || !welcome.isEmpty {
                // A phone under its header; on a big screen a first launch's welcome is the whole of
                // Home (frames 14 to 16). The welcome is written once, so its type is in the body once.
                PixelVStack(alignment: .leading, spacing: Space.screen) {
                    if compact { header.pad(.horizontal, Space.screen) }
                    if !welcome.isEmpty {
                        firstAdventure.pad(.horizontal, Space.screen)
                    } else {
                        phone
                    }
                    if compact { PixelSpacer(Space.screen) }
                }
                // The closed Duo's cover hides its status bar, so nothing sits over the logo: a little
                // more above it, matching the room under it (22 Dec 2026: "squashed at the top").
                .pad(.top, PixelScale.isSquat(screen.size) ? Space.screen * 2 : Space.screen)
                .pad(.bottom, compact ? 0 : Space.screen)
            } else {
                iPad
            }
        } }
        .overlay {
            if let game = startAgain {
                StartAgainDialog(game: game, close: { startAgain = nil }, play: play)
            }
        }
        .overlay {
            if let open = noticeSheet {
                NoticeSheet(sheet: open.sheet, press: { press($0, on: open.card) }, close: { noticeSheet = nil })
            }
        }
        // Dev `-home-end`: Home opens scrolled to its foot (the iPad's shelf, the phone's first launch, for
        // screenshots). Only the first offset: content shorter than the screen still starts at the top.
        .defaultScrollAnchor(DevArgs.has("-home-end") ? .bottom : .top, for: .initialOffset)
        // A first launch reaches Home before the game list arrives: ask again each time the feed lands.
        .task(id: Feed.shared.revision) {
            if welcome.isEmpty, !Catalog.isEmpty { welcome = Installer.welcomeOffer(library) }
            #if DEBUG
            if !welcome.isEmpty { Shot.reach(.welcome) }
            // Dev `-welcome-pick <game>`: that free game picked, as if tapped, once the launch has settled
            // (a used library's game in play arriving after it would end the welcome).
            // A new feed redraws Home, so once picked it is shown picked again.
            if picked == nil, let id = DevArgs.value("-welcome-pick"), let game = welcome.first(where: { $0.id == id }) {
                if Installs.shared.stage[id] != nil || library.isOnDevice(game) { picked = game; return }
                try? await Task.sleep(for: .seconds(4))
                if picked == nil, !welcome.isEmpty { pick(game) }
            }
            #endif
        }
        // The private collection's grant, the GOG library and each copy's edition arrive after
        // launch: look again whenever one lands, and show at most one, once.
        .task(id: upgradeInputs) {
            if upgrade == nil { upgrade = Upgrades.forHome(library)?.game }
            #if DEBUG
            if upgrade != nil { Shot.reach(.upgrade) }
            #endif
        }
        // Once a pick has been made and a game is being played, the welcome has done its job:
        // the normal Continue card takes over (never the same game twice on Home).
        .onChange(of: library.nowPlaying?.id) { _, playing in
            if playing != nil, Installer.welcomeOver { welcome = [] }
        }
    }

    // MARK: The iPad's Home (docs/ipad/wireframes, Home): the same sections, arranged

    /// Playing now and Also in play (Dashboard), then Your collection, a shelf the
    /// width of the screen. The wordmark and Setup are the header's (WideHeader).
    private var iPad: some View {
        PixelVStack(alignment: .leading, spacing: Wide.shelfGap) {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                // Playing now's card's width, on its edges (docs/NOTICES.md, "Where the card goes").
                notice
                Dashboard(items: library.inProgress) {
                    playingNow
                } hero: {
                    primary
                } sideHeading: {
                    SectionHeader(title: "Also in play")
                } card: { game in
                    PlayingTile(game: game, play: play).id(game.id)
                }
                coming
            }
            .pad(.horizontal, Space.screen)
            collection
        }
        .pad(.vertical, Space.screen)
    }

    // MARK: The iPhone's Home (frame 23): the same sections in one column

    /// Under the big logo: Playing now, then what's coming in, Also in play and Your
    /// collection, each under its heading; the shelf runs to the screen's edges.
    private var phone: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                notice
                PixelVStack(alignment: .leading, spacing: Space.header) { playingNow; primary }
                coming
                if !library.inProgress.isEmpty {
                    PixelVStack(alignment: .leading, spacing: Space.header) {
                        SectionHeader(title: "Also in play")
                        PixelVStack(spacing: Wide.cardGap) {
                            // As many as the iPad shows upright; the rest are in the Library.
                            ForEach(library.inProgress.prefix(Wide.uprightCards)) { PlayingTile(game: $0, play: play).id($0.id) }
                        }
                    }
                }
            }
            .pad(.horizontal, Space.screen)
            collection
        }
    }

    /// The first launch, on every screen (FirstAdventure).
    private var firstAdventure: some View {
        FirstAdventure(games: welcome, picked: picked, pick: pick,
                       play: { game in welcome = []; play(game, nil) },
                       bringMore: { welcome = []; tab = .add })
    }

    // MARK: The sections

    /// Playing now's heading, with when it was last played.
    private var playingNow: some View {
        SectionHeader(title: "Playing now", accent: true,
                      note: library.nowPlaying.flatMap(library.lastActive).map(Format.date))
    }

    /// Your collection: every box on a shelf that scrolls sideways, the Library at its end.
    @ViewBuilder private var collection: some View {
        if !library.games.isEmpty {
            let n = library.games.count
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                // The phone has room for the count alone.
                SectionHeader(title: "Your collection", action: { tab = .library },
                              actionTitle: layout == .compact ? "\(n) · Library ›" : "\(n) \(n == 1 ? "game" : "games") · Library ›",
                              actionAccent: true)
                    .pad(.horizontal, Space.screen)
                CoverShelf(games: library.games)
            }
        }
    }

    /// The board's card for Home now (the update first, then the studio's word: Noticeboard). Never
    /// at a first launch before the free games are on the shelf (docs/NOTICES.md).
    private var boardCard: NoticeCard? {
        guard welcome.isEmpty, !library.games.isEmpty else { return nil }
        return Noticeboard.shared.card(noticePhone)
    }

    /// Home's one notice, above Playing now: the board's card, else a better copy of a game here.
    @ViewBuilder private var notice: some View {
        if let card = boardCard {
            NoticeSlot(card: card, width: cardWidth, press: { press($0, on: card) },
                       whole: { press(BoardButton(label: BoardText(""), action: .more(card.whole)), on: card) },
                       shown: devShown(card))
        } else {
            upgradeNotice
        }
    }

    /// A DEBUG build's: the card drawn, logged, and `-board-press` taken.
    private func devShown(_ card: NoticeCard) -> (() async -> Void)? {
        #if DEBUG
        return {
            AppLog.note("notices: on Home: %@", card.logName); Shot.reach(.notice)
            await devPress(card)
        }
        #else
        return nil
        #endif
    }

    /// What a notice's `to` is asked of (NoticePhone): this phone, as it knows itself.
    private var noticePhone: NoticePhone {
        NoticePhone(library: library, device: Fold.shared.hinged ? "duo" : bigScreen ? "ipad" : "phone")
    }

    /// A notice's button: answered (or put off) on the board, then done (docs/NOTICES.md, "Actions").
    private func press(_ button: BoardButton, on card: NoticeCard) {
        Noticeboard.shared.press(button, on: card)
        if case .more(let sheet) = button.action { noticeSheet = (sheet, card); return }
        noticeSheet = nil
        switch button.action {
        case .close, .snooze, .more, .unknown: break
        case .update: Noticeboard.openStore()
        case .add: tab = .add
        case .review: ReviewAsk.shared.mode = .rate
        case .tell: ReviewAsk.shared.tell()
        case .whatsNew: openURL(AppLinks.page("whatsnew"))
        case .url(let url): openURL(url)
        case .walkthrough(let id): openURL(AppLinks.page("walkthroughs/\(id)"))
        case .gog(let id): if let url = Catalog.game(id).flatMap(Noticeboard.gogLink) { openURL(url) }
        case .game(let id): if let game = Catalog.game(id) { pushRoute(game) }
        case .play(let id): if let game = Catalog.game(id) { play(game, library.newestSlot(for: game)) }
        case .setup(let focus): if let focus { pushRoute(.setupAt(focus)) } else { openSettings() }
        }
    }

    #if DEBUG
    /// The steps of `-board-press` still to take, across the cards they reach (a press can bring the next).
    @State private var devSteps: [String]? = nil
    /// Dev `-board-press <steps>`: the card's buttons pressed, as if tapped, a couple of seconds apart:
    /// `1` or `2` a card's button, `x` its ✕, `w` its words (the whole notice's sheet), `s1`/`s2` a
    /// sheet's button, `sx` the sheet's ✕, and `n` (after an answer) a new session a few seconds later, as if the app had opened afresh.
    private func devPress(_ card: NoticeCard) async {
        if devSteps == nil { devSteps = DevArgs.value("-board-press")?.split(separator: ",").map(String.init) ?? [] }
        while let step = devSteps?.first {
            try? await Task.sleep(for: .seconds(2))
            if Task.isCancelled { return }
            devSteps?.removeFirst()
            AppLog.note("notices: dev press %@", step)
            let sheet = step.hasPrefix("s"), key = sheet ? String(step.dropFirst()) : step
            if sheet, key == "x" { noticeSheet = nil; continue }
            if !sheet, key == "x" { press(BoardButton(label: BoardText("✕"), action: .close), on: card); devNewSession(); return }
            if !sheet, key == "w" { press(BoardButton(label: BoardText(""), action: .more(card.whole)), on: card); continue }
            let buttons = sheet ? (noticeSheet?.sheet.buttons ?? []) : card.buttons
            guard let n = Int(key), buttons.indices.contains(n - 1) else { continue }
            press(buttons[n - 1], on: noticeSheet?.card ?? card)
            if case .more = buttons[n - 1].action { continue }
            devNewSession()
            return
        }
    }

    /// `n` next in `-board-press`: a new session (Noticeboard.newSession) a few seconds on, outliving
    /// the card that was answered (no card shows until then).
    private func devNewSession() {
        guard devSteps?.first == "n" else { return }
        devSteps?.removeFirst()
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(3))
            AppLog.note("notices: dev new session")
            Noticeboard.shared.newSession()
        }
    }
    #endif

    /// A better copy of a game here (Upgrades): said once on Home, and on its page until taken.
    @ViewBuilder private var upgradeNotice: some View {
        if let up = upgrade, let offer = Upgrades.offer(for: up, in: library), Installs.shared.stage[up.id] == nil {
            UpgradeNotice(offer: offer, game: up, library: library, title: "A better copy of \(up.shortTitle)",
                          dismiss: { Upgrades.shownOnHome(up, in: library); upgrade = nil }) {
                Upgrades.shownOnHome(up, in: library)
                upgrade = nil
                Task { await Upgrades.start(offer, for: up, in: library) }
            }
            // Seen once it has stayed on screen a moment: Home doesn't say it again.
            .task(id: up.id) {
                try? await Task.sleep(for: .seconds(4))
                if !Task.isCancelled { Upgrades.shownOnHome(up, in: library) }
            }
        }
    }

    /// The game in play, or the empty card, its width measured for a wide column's notice.
    private var primary: some View {
        primaryCard
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { cardWidth = $0 }
    }

    /// The game in play, or the empty card. (A new player's free-game pick is FirstAdventure.)
    @ViewBuilder private var primaryCard: some View {
        if let game = library.nowPlaying {
            // The save's picture, else the game's own scene; with neither, the box beside the words.
            let scene = library.scene(of: game)
            HeroCard(game: game, picture: scene?.picture, fromSave: scene?.fromSave ?? false, play: play) { startAgain = game }
                .id(game.id)
        } else {
            // Honest about what has been played: nothing yet.
            EmptyCard(title: "NOTHING ON THE GO",
                      message: emptyMessage,
                      button: library.games.isEmpty ? "Add a game" : "Open the library") {
                tab = library.games.isEmpty ? .add : .library
            }
        }
    }

    /// A free game picked from the welcome: the offer is used up, and it starts coming in.
    private func pick(_ game: Game) {
        picked = game
        Installer.pick(game, into: library)
    }

    /// Each game coming in that Home doesn't already show, with its bar
    /// (14 Nov 2026): a first install, or an upgrade to a game not in play.
    @ViewBuilder private var coming: some View {
        let shown = Set(([library.nowPlaying].compactMap { $0 } + library.inProgress + welcome).map(\.id))
        let coming = Installs.shared.stage.keys.sorted().compactMap(Catalog.game).filter { !shown.contains($0.id) }
        if !coming.isEmpty {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                SectionHeader(title: coming.count == 1 ? "On its way" : "On their way")
                ForEach(coming) { ComingInRow(game: $0).id($0.id) }
            }
        }
    }

    /// The iPhone edition's own: the big stacked wordmark, one pixel per pixel like
    /// everything else (the wide one is 220 pixels and a phone is ~200 across), with the
    /// Setup tab poking out of the glass beside it.
    private var header: some View {
        ZStack(alignment: .trailing) {
            Logo().frame(maxWidth: .infinity)
            EdgeTab(icon: "gear", label: SettingsView.title, pip: Noticeboard.shared.behind != nil) { openSettings() }
        }
    }
}

/// A game coming in, on Home: the small cover (it opens the game's page), filling as it comes
/// (a first install only, CoverFill), the title in the small face on up to two lines and its
/// InstallBar under it.
struct ComingInRow: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game

    var body: some View {
        let fill = Installs.shared.isArriving(game, library) ? Installs.shared.stage[game.id]?.bar : nil
        PixelHStack(spacing: Space.panel) {
            NavigationLink(value: game) { CoverFill(name: game.smallCover, fill: fill).endStamp(game, small: true).pixelShadow(depth: 1) }
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                PixelText(game.title, face: .small, color: theme.cream)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                InstallBar(game: game)
            }
        }
        .pixelCard()
    }
}

struct EmptyCard: View {
    @Environment(\.theme) private var theme
    let title: String
    let message: String
    let button: String
    let action: () -> Void

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.panel) {
            PixelText(title, face: .display, color: theme.cream)
            PixelText(message, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            PixelButton(button, style: .primary, fullWidth: true, action: action)
        }
        .pixelCard(raised: true)
    }
}
