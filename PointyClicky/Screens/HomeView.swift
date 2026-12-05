// Android: screens/HomeView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Open the app: the game you're in the middle of, one button to carry on,
/// and the others you've started, each with its own button. Nothing else.
struct HomeView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @Binding var tab: AppTab
    var play: (Game, Int?) -> Void      // the game and the save to continue from
    var openSettings: () -> Void = {}
    /// The free-game pick, held from the moment it's offered until the player is done with it.
    @State private var welcome: [Game] = []
    /// A game with a better copy on offer, shown here once (Upgrades.forHome).
    @State private var upgrade: Game?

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
        return "\(masters)|\(GOGAccount.shared.connected):\(gog)|\(copies)"
    }

    var body: some View {
        ScrollView {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                header
                // A better copy of a game here (Upgrades): said once on Home, and on its page until taken.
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
                // A new player picks a free game (nothing downloads without a tap); getting it
                // shows the steps every game goes through, so it doubles as the demo.
                if !welcome.isEmpty {
                    FreeGamesCard(games: welcome,
                                  play: { game in welcome = []; play(game, nil) },
                                  bringMore: { welcome = []; tab = .add })
                }
                if let game = library.nowPlaying {
                    ContinueCard(game: game, play: play)
                        .id(game.id)
                } else if welcome.isEmpty {
                    // Honest about what has been played: nothing yet.
                    EmptyCard(title: "NOTHING ON THE GO",
                              message: emptyMessage,
                              button: library.games.isEmpty ? "Add a game" : "Open the library") {
                        tab = library.games.isEmpty ? .add : .library
                    }
                }
                // Each game coming in that Home doesn't already show, with its bar
                // (14 Nov 2026): a first install, or an upgrade to a game not in play.
                let shown = Set(([library.nowPlaying].compactMap { $0 } + library.inProgress + welcome).map(\.id))
                let coming = Installs.shared.stage.keys.sorted().compactMap(Catalog.game).filter { !shown.contains($0.id) }
                if !coming.isEmpty {
                    PixelVStack(alignment: .leading, spacing: Space.header) {
                        SectionHeader(title: coming.count == 1 ? "On its way" : "On their way")
                        ForEach(coming) { ComingInRow(game: $0).id($0.id) }
                    }
                }
                let more = library.inProgress
                if !more.isEmpty {
                    PixelVStack(alignment: .leading, spacing: Space.header) {
                        SectionHeader(title: "Also in play")
                        ForEach(more) { game in
                            ContinueCard(game: game, compact: true, play: play)
                                .id(game.id)
                        }
                    }
                }
                PixelSpacer(Space.screen)
            }
            .pad(.horizontal, Space.screen)
            .pad(.top, Space.screen)
        }
        // A first launch reaches Home before the game list arrives: ask again each time the feed lands.
        .task(id: Feed.shared.revision) {
            if welcome.isEmpty, !Catalog.isEmpty { welcome = Installer.welcomeOffer(library) }
            #if DEBUG
            if !welcome.isEmpty { Shot.reach(.welcome) }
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
        // Once a pick has been made and a game is being played, the welcome card has done its job:
        // the normal Continue card takes over (never the same game twice on Home).
        .onChange(of: library.nowPlaying?.id) { _, playing in
            if playing != nil, Installer.welcomeOver { welcome = [] }
        }
    }

    /// The wordmark up top, then the title like the other screens.
    private var header: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            // The stacked wordmark, one pixel per pixel like everything else
            // (the wide one is 220 pixels and a phone is ~200 across), with
            // the Settings tab poking out of the glass beside it.
            ZStack(alignment: .trailing) {
                Logo().frame(maxWidth: .infinity)
                EdgeTab(icon: "gear") { openSettings() }
            }
            ScreenTitle("Playing now")
        }
    }
}

/// The magic moment: the box, how far you are, how long you've been at it,
/// CONTINUE. The compact one is the same card as a row for the games further
/// down the list, with an amber chevron standing in for the button.
struct ContinueCard: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    var compact = false
    let play: (Game, Int?) -> Void

    var body: some View {
        if compact { row } else { card }
    }

    private var card: some View {
        // The details and CONTINUE a step further apart than the card's inside (13 Nov 2026).
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            PixelHStack(alignment: .top, spacing: Space.panel) {
                NavigationLink(value: game) {
                    PixelImage(game.cover, scale: 1).pixelShadow(depth: 2)
                }
                PixelVStack(alignment: .leading, spacing: Space.row) {
                    PixelText(game.title.uppercased(), face: .display, color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                    ProgressLine(game: game, style: .big)
                    // Where the save Continue loads left you, and what you'd done by then.
                    SaveStoryLines(save: library.continueSave(for: game), showsLine: false)
                    PlayStats(game: game)
                    UntrackedNote(game: game)
                }
            }
            ContinueButton(game: game, play: play)
        }
        .pixelCard()
        .overlay(alignment: .top) { PixelRule(game.accentColor).pad(.horizontal, Space.line) }
        .pixelShadow(depth: 2)
    }

    /// While the game is coming in (an upgrade), the install's bar under the
    /// row stands in for the chevron, as it does for the card's CONTINUE.
    private var row: some View {
        let comingIn = Installs.shared.stage[game.id] != nil
        return HomeRow(game: game) {
            ProgressLine(game: game, style: .bar)
            SaveStoryLines(save: library.continueSave(for: game), compact: true)
            PlayStats(game: game)
            UntrackedNote(game: game)
        } trailing: {
            PixelSpacer(Space.gap)
            if !comingIn {
                PixelButton("", icon: "chevron-right", style: .secondary) { play(game, library.newestSlot(for: game)) }
                    .accessibilityLabel("Play \(game.title)")
            }
        } under: {
            InstallBar(game: game)
        }
    }

}

/// One of Home's game rows, the frame both kinds share: the small cover
/// (tapping it opens the game's page; `fill` while it comes in, CoverFill), the
/// title in the small face on up to two lines with the row's `lines` under it,
/// `trailing` at the right, and `under` beneath the whole row.
struct HomeRow<Lines: View, Trailing: View, Under: View>: View {
    @Environment(\.theme) private var theme
    let game: Game
    var fill: Double? = nil
    @ViewBuilder var lines: Lines
    @ViewBuilder var trailing: Trailing
    @ViewBuilder var under: Under

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            PixelHStack(spacing: Space.panel) {
                NavigationLink(value: game) { CoverFill(name: game.smallCover, fill: fill).pixelShadow(depth: 1) }
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelText(game.title, face: .small, color: theme.cream)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                    lines
                }
                trailing
            }
            under
        }
        .pad(Space.panel)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pixelPanel(fill: theme.panel)
    }
}

/// A game coming in, on Home: Home's row, its cover filling as it comes
/// (a first install only) and its InstallBar under the title, where the
/// other rows' lines are.
struct ComingInRow: View {
    @Environment(Library.self) private var library
    let game: Game

    var body: some View {
        let fill = Installs.shared.isArriving(game, library) ? Installs.shared.stage[game.id]?.bar : nil
        HomeRow(game: game, fill: fill) { InstallBar(game: game) } trailing: { EmptyView() } under: { EmptyView() }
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

/// A brand-new player's first choice: pick one of the free classics to
/// get started, or say no thanks. Getting it shows each step a game goes
/// through (download, unpack, recognise), the same as a game bought on GOG,
/// so the first minute is a demo of the app. Then it says the others are
/// free any time in All games, and how to bring more.
struct FreeGamesCard: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let games: [Game]
    let play: (Game) -> Void
    let bringMore: () -> Void
    @State private var picked: Game?

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.panel) {
            if let game = picked {
                let ready = library.isOnDevice(game) && Installs.shared.stage[game.id] == nil
                PixelText(ready ? "READY TO PLAY" : "ON ITS WAY", face: .display, color: theme.cream)
                PixelHStack(alignment: .top, spacing: Space.panel) {
                    PixelImage(game.cover, scale: 1).pixelShadow(depth: 2)
                    PixelVStack(alignment: .leading, spacing: Space.row) {
                        PixelText(game.title, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                        if Installs.shared.stage[game.id] != nil {
                            InstallBar(game: game)
                            PixelText("This is how every game you bring arrives.", face: .small, color: theme.muted)
                                .fixedSize(horizontal: false, vertical: true)
                        } else if ready, let others = Self.othersLine(games.filter { $0.id != game.id }) {
                            PixelText(others, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
                if ready {
                    PixelButton("Play it", icon: "play", style: .primary, fullWidth: true) { play(game) }
                    PixelButton("Got more games? Here's how", icon: "chevron-right", style: .ghost, fullWidth: true, action: bringMore)
                }
            } else {
                PixelText("PICK ONE TO GET STARTED", face: .display, color: theme.cream)
                PixelText(Self.pickLine(games.count), color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                // The same tiles as the Library and the Hall of Fame, side by side in the middle.
                PixelHStack(alignment: .top, spacing: Space.screen) {
                    ForEach(games) { game in
                        Button {
                            Installer.endWelcome()
                            picked = game
                            Task { await Installer.download(game, into: library) }
                        } label: {
                            GameCard(game: game, wall: true)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Get \(game.title), free")
                    }
                }
                .frame(maxWidth: .infinity)
                PixelButton("No thanks, I've got my own games", style: .ghost, fullWidth: true) {
                    Installer.endWelcome(); bringMore()
                }
            }
        }
        .pixelCard(raised: true)
    }

    // The words (through the copy editor, 4 Dec 2026).
    private static let counted = ["No classics", "One classic", "Two classics", "Three classics", "Four classics", "Five classics"]
    static func pickLine(_ count: Int) -> String {
        "\(counted[min(count, counted.count - 1)]), free from their makers. Tap one and it's yours."
    }
    /// The free games not picked, said once the picked one is ready.
    static func othersLine(_ others: [Game]) -> String? {
        switch others.count {
        case 0: return nil
        case 1: return "\(others[0].title) is free too. It's in All games, under Add, whenever you want it."
        default:
            let names = others.dropLast().map(\.title).joined(separator: ", ") + " and " + others.last!.title
            return "\(names) are free too. They're in All games, under Add, whenever you want them."
        }
    }
}
