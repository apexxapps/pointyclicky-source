// Android: screens/LibraryView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UIKit
import SwiftUI

/// Your games: the ones on this device. Three tabs: MY GAMES, the shelf; THE END,
/// the games you've finished, a frame of film each (TrophyCabinet; 15 Dec 2026); and
/// PERFECTION, how close the collection is to the best version of everything
/// (PerfectionView; 13 Nov 2026). Only PERFECTION keeps a score on its tab.
struct LibraryView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @Environment(\.layout) private var layout
    @Binding var tab: AppTab
    var play: (Game, Int?) -> Void = { _, _ in }
    @State private var pane = Pane.shelf
    /// A frame opened in THE END (FilmRecord), over the whole screen.
    @State private var record: Game?
    #if DEBUG
    @State private var trophyUp: Trophy.Tier?
    #endif
    /// The iPad's: the game in the panel, and the box at the top of the shelf (kept as it turns).
    @State private var chosen: String?
    @State private var top: String?

    enum Pane: Hashable { case shelf, theEnd, perfection }

    /// Games arriving for the first time (14 Nov 2026): on the shelf
    /// from the moment the download starts, their covers filling as they come
    /// in (GameCard), first, as the newest things here.
    private var arriving: [Game] { Installs.shared.arriving(library) }
    /// What's in: the shelf after them, and all the count and size are of.
    private var installed: [Game] { library.games.filter { !Installs.shared.isArriving($0, library) } }

    /// "5 games · 1.2 GB on this iPhone": the collection and what it costs in
    /// space. Only games that are in: one still coming in isn't counted yet.
    private var storageLine: String { countLine + " on this \(UIDevice.current.model)" }
    /// "5 games · 1.2 GB" (the iPad's heading carries it as the wireframe does).
    private var countLine: String {
        let n = installed.count
        let size = Format.bytes(installed.reduce(0) { $0 + library.sizeOnDevice($1) })
        return "\(n) \(n == 1 ? "game" : "games") · \(size)"
    }

    /// The tab row, the same on every width: THE END's word, PERFECTION's with its score from its model.
    private func tabs(_ perfection: Perfection) -> some View {
        PixelTabs(items: [(Pane.shelf, "My games"),
                          (Pane.theEnd, EndWords.tab),
                          (Pane.perfection, perfection.tabLabel)],
                  selection: $pane, star: perfection.earned ? Pane.perfection : nil)
    }

    var body: some View {
        Group { if layout == .compact { phone } else { iPad } }
            .overlay { if let game = record { FilmRecord(game: game) { record = nil } } }
            #if DEBUG
            // `-trophy-up <n>`: the new trophy's moment for the finish that made n (TrophyMoment), for screenshots.
            .overlay { if let tier = trophyUp { TrophyMoment(tier: tier) { trophyUp = nil } } }
            .onAppear { trophyUp = DevArgs.value("-trophy-up").flatMap(Int.init).flatMap { Trophy.won(from: $0 - 1, to: $0) } }
            #endif
            // Dev: `-the-end` and `-perfection` open on that tab (with `-tab library`).
            .onAppear {
                if DevArgs.has("-the-end") { pane = .theEnd }
                if DevArgs.has("-perfection") { pane = .perfection }
                if library.cabinetArrival != nil { pane = .theEnd }
                // `-film-record <game>` (with `-the-end`): that frame opened, for screenshots.
                if let g = DevArgs.value("-film-record").flatMap(Catalog.game) { pane = .theEnd; record = g }
            }
            // A frame just added from THE END's reveal: its tab, where it settles in.
            .onChange(of: library.cabinetArrival) { _, id in if id != nil { pane = .theEnd } }
    }

    /// The iPad's Library (docs/ipad/wireframes, frame 3): the shelf four across (five
    /// upright), each box with its bar, and the chosen game's details beside it.
    private var iPad: some View {
        let perfection = Perfection(library)
        let finished = library.finishedGames
        let shown = arriving + installed
        // The panel always shows a game in the list in front of you (Simon's review, 9 Dec 2026):
        // the one chosen, else the one in play, else the first; each tab's list is its own.
        let list = switch pane {
        case .shelf: shown
        case .theEnd: finished
        case .perfection: perfection.toDo + perfection.best + perfection.notChecked
        }
        let inPanel = [chosen.flatMap(Catalog.game), library.nowPlaying].compactMap { $0 }
            .first { g in list.contains { $0.id == g.id } } ?? list.first
        return BrowseSplit(chosen: inPanel, choose: { chosen = $0.id }) {
            ScrollView {
                PixelVStack(alignment: .leading, spacing: Space.screen) {
                    SectionHeader(title: "Library", accent: true, note: installed.isEmpty ? nil : countLine)
                    tabs(perfection)
                    switch pane {
                    case .shelf:
                        if shown.isEmpty { shelf } else { GameWall(games: shown, shelf: true) }
                    case .theEnd: TrophyCabinet(games: finished, open: $record, play: play)
                    case .perfection: PerfectionView(perfection: perfection)
                    }
                    PixelSpacer(Space.screen)
                }
                .pad(.leading, Space.screen)
                .pad(.trailing, layout.catalogueTrailing(chosen: inPanel))
                .pad(.top, Space.screen)
            }
            .scrollPosition(id: $top, anchor: .top)
        } panel: { game in
            GameDetailView(game: game, play: play, panel: true)
        }
        .onAppear { DevArgs.catalogue(chosen: &chosen, top: &top) }
    }

    private var phone: some View {
        ScrollView {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    ScreenTitle("Library")
                    if !installed.isEmpty {
                        PixelText(storageLine, face: .small, color: theme.muted)
                    }
                }
                let perfection = Perfection(library)
                let finished = library.finishedGames
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    tabs(perfection)
                    switch pane {
                    case .shelf: shelf
                    case .theEnd: TrophyCabinet(games: finished, open: $record, play: play)
                    case .perfection: PerfectionView(perfection: perfection)
                    }
                }
                PixelSpacer(Space.screen)
            }
            .pad(.horizontal, Space.screen)
            .pad(.top, Space.screen)
        }
    }

    /// MY GAMES: the shelf, games coming in first.
    @ViewBuilder private var shelf: some View {
        if library.games.isEmpty && arriving.isEmpty {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                PixelText("Nothing here yet. Add a game you own, or pick one from the Hall of Fame.", color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Add a game", icon: "plus", style: .primary, fullWidth: true) { tab = .add }
            }
        } else {
            PixelColumns(minimum: GameCard.widthPixels, spacing: Space.screen, rowSpacing: Space.screen) {
                // Tapping one coming in opens its page, where its InstallBar shows; it can't
                // be played until it's in (RootView.start refuses it).
                ForEach(arriving + installed) { game in
                    NavigationLink(value: game) { GameCard(game: game) }
                }
            }
        }
    }
}
