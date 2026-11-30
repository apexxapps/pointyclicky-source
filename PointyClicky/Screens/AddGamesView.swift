// Android: screens/LibraryView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UniformTypeIdentifiers
import SwiftUI

/// Add: the Hall of Fame wall, All games (every game we play, A to Z, with a
/// search: AllGamesView; 28 Nov 2026), then Got the files? (My GOG
/// library, Check a folder: 10 Nov 2026). The wall of box art is the
/// pitch: "oh yeah, Simon the Sorcerer 2!" Each card says where to get the
/// game (GOG, or a download from us for the free ones). However the files
/// arrive, PointyClicky works out which game they are.
struct AddGamesView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @State private var pane = Pane.hallOfFame
    @State private var picking = false
    @State private var showing: [URL]?
    @State private var gogStep: GOGStep?
    private var gog: GOGAccount { GOGAccount.shared }


    enum Pane: Hashable { case hallOfFame, allGames, files }
    /// The top of the pane, for All games to scroll back to its search.
    private static let top = "top", foot = "foot"

    var body: some View {
        ScrollViewReader { scroll in
            ScrollView {
                PixelVStack(alignment: .leading, spacing: Space.screen) {
                    ScreenTitle("Add a game").id(Self.top)
                    PixelVStack(alignment: .leading, spacing: Space.header) {
                        PixelTabs(items: [(Pane.hallOfFame, "Hall of Fame"), (Pane.allGames, "All games"), (Pane.files, "Got the files?")], selection: $pane)
                        switch pane {
                        case .hallOfFame: hallOfFame
                        case .allGames: allGames { scroll.scrollTo(Self.top, anchor: .top) }
                        case .files: files
                        }
                    }
                    PixelSpacer(Space.screen).id(Self.foot)
                }
                .pad(.horizontal, Space.screen)
                .pad(.top, Space.screen)
            }
            // All games' search: dragging the list puts the keyboard away.
            .scrollDismissesKeyboard(.immediately)
            // Dev: `-foot` shows the pane's foot (All games' last boxes and its way to ask).
            .task { if DevArgs.has("-foot") { try? await Task.sleep(for: .seconds(1)); scroll.scrollTo(Self.foot, anchor: .bottom) } }
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: FolderCheck.pickable, allowsMultipleSelection: true) { result in
            if case .success(let urls) = result, !urls.isEmpty { showing = urls }
        }
        .overlay { if let picked = showing { FoundList(picked: picked) { showing = nil } } }
        .overlay { if let gogStep { GOGFlow(step: gogStep) { self.gogStep = nil } } }
        .onAppear {
            // Dev: `-files` opens on Got the files? (and `-import`, handled by the root, lands here);
            // `-check-folder <path>` is Check a folder with that folder picked (a relative path is
            // inside the app's own folder, Paths.appSupport, where Twin's fixtures land).
            if DevArgs.has("-files") || DevArgs.has("-import") { pane = .files }
            // `-all-games` opens on All games (`-find <words>` types a search there, `-typing` raises its keyboard, `-ask` presses its first Ask,
            // `-top-rated` sorts it top rated first).
            if DevArgs.has("-all-games") { pane = .allGames }
            if let p = DevArgs.value("-check-folder") {
                pane = .files
                showing = [p.hasPrefix("/") ? URL(fileURLWithPath: p, isDirectory: true) : Paths.appSupport.appendingPathComponent(p, isDirectory: true)]
            }
            if DevArgs.has("-gog-check") { pane = .files; gogStep = .library }   // presses My GOG library
        }
    }

    /// Two ways in for games the player owns (the third, download, is on a
    /// free game's page): GOG, and a folder or files picked in Files. Nothing
    /// is looked at until a button is pressed.
    private var files: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            PixelText("Already own the game? Two ways in.", color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
            PixelVStack(alignment: .leading, spacing: Space.header) {
                if gog.connected {
                    PixelButton("My GOG library", icon: "download", style: .primary, fullWidth: true, big: true) { gogStep = .library }
                    PixelText("The games you own on GOG\(gog.username.map { " (\($0))" } ?? ""). Tick the ones you want and they install.", face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                } else {
                    PixelButton("Connect to GOG", icon: "external", style: .primary, fullWidth: true, big: true) { gogStep = .signIn }
                    PixelText("Then the games you own on GOG install from here, no downloading by hand. You sign in on GOG's own page.", face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelButton("Check a folder", icon: "folder", style: .secondary, fullWidth: true, big: true) { picking = true }
                PixelText("A folder, a zip, a GOG installer or a disc image, from Files.", face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// The line under the tab (13 Nov 2026).
    private let wallLine = "The classics PointyClicky was built for. Pick one to start."

    /// Before the game list has arrived (seconds after a first launch), or when it can't be reached.
    private func fetching(_ what: String) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if Feed.shared.unreachable {
                PixelText("Couldn't reach PointyClicky to fetch \(what). Check your connection and try again.", color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Try again", icon: "download", style: .secondary, fullWidth: true) { Task { await Feed.shared.sync() } }
            } else {
                PixelHStack(spacing: Space.gap) { BlinkCursor(); PixelText("Fetching \(what)…", color: theme.muted) }
            }
        }
    }

    /// Every game we play, once the list is in.
    @ViewBuilder
    private func allGames(toTop: @escaping () -> Void) -> some View {
        if Catalog.isEmpty { fetching("the games") } else { AllGamesView(toTop: toTop) }
    }

    /// The wall. Three covers across, the Hall of Fame's own order.
    private var hallOfFame: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if Catalog.hallOfFame.isEmpty {
                fetching("the Hall of Fame")
            } else {
                PixelText(wallLine, color: theme.muted)
            }
            GameWall(games: Catalog.hallOfFame)
        }
    }
}
