// Android: screens/LibraryView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UniformTypeIdentifiers
import SwiftUI

/// Add: the Hall of Fame wall, then Got the files? (My GOG library, Check a
/// folder: 10 Nov 2026). The wall of box art is the pitch: "oh yeah,
/// Simon the Sorcerer 2!" Each card says where to get the game (GOG, or a
/// download from us for the free ones). However the files arrive,
/// PointyClicky works out which game they are.
struct AddGamesView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @State private var pane = Pane.hallOfFame
    @State private var picking = false
    @State private var showing: [URL]?
    @State private var gogStep: GOGStep?
    private var gog: GOGAccount { GOGAccount.shared }


    enum Pane: Hashable { case hallOfFame, files }

    var body: some View {
        ScrollView {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                ScreenTitle("Add a game")
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelTabs(items: [(Pane.hallOfFame, "Hall of Fame"), (Pane.files, "Got the files?")], selection: $pane)
                    switch pane {
                    case .hallOfFame: hallOfFame
                    case .files: files
                    }
                }
                PixelSpacer(Space.screen)
            }
            .pad(.horizontal, Space.screen)
            .pad(.top, Space.screen)
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: FolderCheck.pickable, allowsMultipleSelection: true) { result in
            if case .success(let urls) = result, !urls.isEmpty { showing = urls }
        }
        .overlay { if let picked = showing { FoundList(picked: picked) { showing = nil } } }
        .overlay { if let gogStep { GOGFlow(step: gogStep) { self.gogStep = nil } } }
        .onAppear {
            // Dev: `-files` opens on the second tab (and `-import`, handled by the root, lands here);
            // `-check-folder <path>` is Check a folder with that folder picked (a relative path is
            // inside the app's own folder, Paths.appSupport, where Twin's fixtures land).
            if DevArgs.has("-files") || DevArgs.has("-import") { pane = .files }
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
                PixelText("A folder, a zip or a GOG installer, from Files.", face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// The line under the tab (13 Nov 2026).
    private let wallLine = "The classics PointyClicky was built for. Pick one to start."

    /// The wall. Three covers across, the Hall of Fame's own order.
    private var hallOfFame: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if Catalog.hallOfFame.isEmpty {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    if Feed.shared.unreachable {
                        PixelText("Couldn't reach PointyClicky to fetch the Hall of Fame. Check your connection and try again.", color: theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                        PixelButton("Try again", icon: "download", style: .secondary, fullWidth: true) { Task { await Feed.shared.sync() } }
                    } else {
                        PixelHStack(spacing: Space.gap) { BlinkCursor(); PixelText("Fetching the Hall of Fame…", color: theme.muted) }
                    }
                }
            } else {
                PixelText(wallLine, color: theme.muted)
            }
            PixelColumns(count: 3, spacing: Space.header, rowSpacing: Space.panel) {
                ForEach(Catalog.hallOfFame) { game in
                    NavigationLink(value: game) { GameCard(game: game, wall: true) }
                }
            }
        }
    }
}
