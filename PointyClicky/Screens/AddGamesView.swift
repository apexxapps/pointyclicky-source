// Android: screens/LibraryView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UniformTypeIdentifiers
import SwiftUI

/// Add: Games (every game we play behind one filter, Hall of Fame · All · Free ·
/// Your GOG, the Hall of Fame's wall first (Free first for a player with no games yet): AllGamesView; Simon, 28 Nov and
/// 5 Dec 2026; the Hall of Fame a filter rather than a tab, 5 Dec 2026), then Got the files? (Check a folder: files of any kind, from
/// anywhere). "All Games is game-led, Got the files? is file-led" (5 Dec/// 2026): the player's GOG games are listed only under Your GOG. The wall of box art is the
/// pitch: "oh yeah, Simon the Sorcerer 2!" Each card says where to get the
/// game (GOG, or a download from us for the free ones). However the files
/// arrive, PointyClicky works out which game they are.
struct AddGamesView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @State private var pane = Pane.games
    @State private var picking = false
    @State private var showing: [URL]?
    @State private var signingIn = false
    @Environment(\.layout) private var layout
    var play: (Game, Int?) -> Void = { _, _ in }
    /// The iPad's: the game in the panel, and the box at the top of the wall (kept as it turns).
    @State private var chosen: String?
    @State private var top: String?
    /// The games on Games' wall now (AllGamesView tells): the panel keeps to them.
    @State private var onWall: [String]?

    enum Pane: Hashable { case games, files }
    /// The screen's name (and, on an iPad, the way back to it from a game: RootView).
    static let title = "Add a game"
    /// The top of the pane, for Games to scroll back to its search.
    private static let top = "top", foot = "foot"

    var body: some View {
        Group {
            if layout == .compact { phone } else { iPad }
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: FolderCheck.pickable, allowsMultipleSelection: true) { result in
            if case .success(let urls) = result, !urls.isEmpty { showing = urls }
        }
        .overlay { if let picked = showing { FoundList(picked: picked) { showing = nil } } }
        .overlay { if signingIn { GOGFlow { signingIn = false } } }
        .onAppear {
            // Dev: `-files` opens on Got the files? (and `-import`, handled by the root, lands here);
            // `-check-folder <path>` is Check a folder with that folder picked (a relative path is
            // inside the app's own folder, Paths.appSupport, where Twin's fixtures land).
            if DevArgs.has("-files") || DevArgs.has("-import") { pane = .files }
            if let p = DevArgs.value("-check-folder") {
                pane = .files
                showing = [p.hasPrefix("/") ? URL(fileURLWithPath: p, isDirectory: true) : Paths.appSupport.appendingPathComponent(p, isDirectory: true)]
            }
            DevArgs.catalogue(chosen: &chosen, top: &top)
        }
    }

    /// The iPad's Add (docs/ipad/wireframes, frames 2 and 4): the catalogue, four across beside
    /// the chosen game's details on its side, five across upright.
    private var iPad: some View {
        BrowseSplit(chosen: inPanel, choose: { chosen = $0.id }) {
            ScrollViewReader { scroll in
                ScrollView {
                    PixelVStack(alignment: .leading, spacing: Space.screen) {
                        SectionHeader(title: Self.title, accent: true).id(Self.top)
                        PixelTabs(items: [(Pane.games, "Games"), (Pane.files, "Got the files?")], selection: $pane)
                        switch pane {
                        case .games: games { scroll.scrollTo(Self.top, anchor: .top) }
                        case .files: files
                        }
                        PixelSpacer(Space.screen)
                    }
                    .pad(.leading, Space.screen)
                    .pad(.trailing, layout == .wide ? 0 : Space.screen)
                    .pad(.top, Space.screen)
                }
                .scrollDismissesKeyboard(.immediately)
                .scrollPosition(id: $top, anchor: .top)
            }
        } panel: { game in
            GameDetailView(game: game, play: play, panel: true)
        }
    }

    /// The game in the panel: always one on the wall in front of you, updated as the filter or the
    /// search changes it (Simon's review, 9 Dec 2026): the one chosen if it's there, else the
    /// wall's first; none when the wall is empty. Got the files? keeps the last.
    private var inPanel: Game? {
        let picked = chosen.flatMap(Catalog.game) ?? Catalog.hallOfFame.first
        guard pane == .games, let onWall else { return picked }
        if let picked, onWall.contains(picked.id) { return picked }
        return onWall.first.flatMap(Catalog.game)
    }

    private var phone: some View {
        ScrollViewReader { scroll in
            ScrollView {
                PixelVStack(alignment: .leading, spacing: Space.screen) {
                    ScreenTitle(Self.title).id(Self.top)
                    PixelVStack(alignment: .leading, spacing: Space.header) {
                        PixelTabs(items: [(Pane.games, "Games"), (Pane.files, "Got the files?")], selection: $pane)
                        switch pane {
                        case .games: games { scroll.scrollTo(Self.top, anchor: .top) }
                        case .files: files
                        }
                    }
                    PixelSpacer(Space.screen).id(Self.foot)
                }
                .pad(.horizontal, Space.screen)
                .pad(.top, Space.screen)
            }
            // Games' search: dragging the list puts the keyboard away.
            .scrollDismissesKeyboard(.immediately)
            // Dev: `-foot` shows the pane's foot (the wall's last boxes and its way to ask).
            .task { if DevArgs.has("-foot") { try? await Task.sleep(for: .seconds(1)); scroll.scrollTo(Self.foot, anchor: .bottom) } }
        }
    }

    /// Files of a game the player owns, of any kind and from anywhere: a folder,
    /// a zip, an offline installer (GOG's too), a disc image, a Steam folder, a
    /// whole ScummVM collection. Nothing is looked at until the button is pressed.
    /// GOG's own library is under Games › Your GOG (5 Dec 2026).
    private var files: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            PixelText(Self.filesLine, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelButton("Check a folder", icon: "folder", style: .primary, fullWidth: true, big: true) { picking = true }
                PixelText(Self.filesCaption, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    // The words (through the copy editor, 5 Dec 2026).
    static let filesLine = "Pick a game's files, on a disc, in a folder or in an installer. PointyClicky works out which one it is."
    static let filesCaption = "A folder, a zip, a disc image or an offline installer, from the Files app. Steam folders and whole ScummVM collections work too."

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
    private func games(toTop: @escaping () -> Void) -> some View {
        if Catalog.isEmpty { fetching("the games") } else {
            AllGamesView(toTop: toTop, connectGOG: { signingIn = true }, showing: { onWall = $0 })
        }
    }
}
