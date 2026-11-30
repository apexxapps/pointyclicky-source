// Android: screens/LibraryView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UIKit
import SwiftUI

/// Your games: the ones on this device. Two tabs (13 Nov 2026): MY
/// GAMES, the shelf, and PERFECTION, how close the collection is to the best
/// version of everything (PerfectionView), its score on the tab.
struct LibraryView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @Binding var tab: AppTab
    @State private var pane = Pane.shelf

    enum Pane: Hashable { case shelf, perfection }

    /// Games arriving for the first time (14 Nov 2026): on the shelf
    /// from the moment the download starts, their covers filling as they come
    /// in (GameCard), first, as the newest things here.
    private var arriving: [Game] { Installs.shared.arriving(library) }
    /// What's in: the shelf after them, and all the count and size are of.
    private var installed: [Game] { library.games.filter { !Installs.shared.isArriving($0, library) } }

    /// "5 games · 1.2 GB on this iPhone": the collection and what it costs in
    /// space. Only games that are in: one still coming in isn't counted yet.
    private var storageLine: String {
        let n = installed.count
        let size = Format.bytes(installed.reduce(0) { $0 + library.sizeOnDevice($1) })
        return "\(n) \(n == 1 ? "game" : "games") · \(size) on this \(UIDevice.current.model)"
    }

    var body: some View {
        ScrollView {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    ScreenTitle("Library")
                    if !installed.isEmpty {
                        PixelText(storageLine, face: .small, color: theme.muted)
                    }
                }
                let perfection = Perfection(library)
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelTabs(items: [(Pane.shelf, "My games"), (Pane.perfection, perfection.tabLabel)], selection: $pane,
                              star: perfection.earned ? Pane.perfection : nil)
                    switch pane {
                    case .shelf: shelf
                    case .perfection: PerfectionView(perfection: perfection)
                    }
                }
                PixelSpacer(Space.screen)
            }
            .pad(.horizontal, Space.screen)
            .pad(.top, Space.screen)
        }
        .onAppear {
            // Dev: `-perfection` opens on the second tab (with `-tab library`).
            if DevArgs.has("-perfection") { pane = .perfection }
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
