// Android: screens/AllGamesView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Add › Games (28 Nov 2026): every game PointyClicky plays, A to
/// Z or top rated first (Ratings; 29 Nov 2026), as the Hall of Fame's
/// wall of boxes with each one's scores under its name, how many there are and a
/// search. Players said "add more games" when the app already played three
/// times what the Hall of Fame shows. A search also finds the games we don't
/// play yet (ScummVM's list, AskList), each with a vote to add it (Roadmap);
/// one that finds nothing anywhere is kept as a missed search. A filter over
/// the wall (4 Dec 2026): All (the only one with the search and the sort), Hall of Fame
/// (Simon's 21 in their own order, the pitch, as Add opens: a filter rather than a tab, second
/// in the row, 5 Dec 2026), Free (the games we give away,
/// Installer.freeOffer; where Add opens for a player with no games yet, "start here",/// 16 Dec 2026) or Your GOG (the ones in the player's GOG library: the
/// only list of them, 5 Dec 2026; not connected, it offers the connection;
/// none of ours, it points to the Hall of Fame filter).
///
/// On an iPad (docs/ipad/wireframes) the search stands under the filters whichever is picked,
/// and typing in it searches All; the Hall of Fame is its wall alone.
struct AllGamesView: View {
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout
    @Environment(Library.self) private var library
    @State private var query = ""
    /// The wall's order: A to Z as it opens, or top rated first (Ratings.topRated).
    @State private var topRated = false
    @State private var filter = Filter.hallOfFame
    @FocusState private var searching: Bool
    /// Brings the search field back into view (the pane's scroll is Add's).
    let toTop: () -> Void
    /// Opens GOG's sign-in (Add's GOG flow).
    let connectGOG: () -> Void
    /// Told the games the wall shows now, as it changes (an iPad's panel keeps to them).
    var showing: ([String]) -> Void = { _ in }
    private var gog: GOGAccount { GOGAccount.shared }
    private var roadmap: Roadmap { Roadmap.shared }
    private var ratings: Ratings { Ratings.shared }

    /// The most games-to-ask-for one search lists: keep typing to narrow it (as the site's search).
    private static let mostAsks = 12

    var body: some View {
        let shelf = Self.filtered(GameSearch.shelfOrder(Catalog.all), by: filter, gog: gog)
        let all = topRated && filter == .all ? ratings.topRated(shelf) : shelf
        let words = GameSearch.words(query)
        let shown = words.isEmpty ? all : all.filter { GameSearch.matches(GameSearch.name(of: $0), words) }
        let asks = AskList.find(words)
        let typed = query.trimmingCharacters(in: .whitespaces)
        PixelVStack(alignment: .leading, spacing: layout == .compact ? Space.header : Space.screen) {
            PixelFilter(items: [(Filter.all, Self.allWord), (Filter.hallOfFame, Self.toWallWord), (Filter.free, Self.freeWord), (Filter.gog, Self.gogWord)], selection: $filter)
            if layout != .compact { search }
            if filter == .hallOfFame {
                if layout == .compact { hallOfFame } else { GameWall(games: Catalog.hallOfFame) }
            } else {
                wall(shelf: shelf, all: all, shown: shown, asks: asks, typed: typed)
            }
        }
        .onChange(of: query) { _, now in if layout != .compact, !now.isEmpty, filter != .all { filter = .all } }
        .onChange(of: Self.onWall(filter: filter, shelf: shelf, shown: shown), initial: true) { _, ids in showing(ids) }
        // Nothing anywhere, still showing a moment and a half later: a missed search (as the site's).
        // Only on the whole wall: a filtered one shows less than we play.
        .task(id: typed) {
            guard filter == .all, shown.isEmpty, asks.isEmpty else { return }
            try? await Task.sleep(for: .seconds(1.5))
            if !Task.isCancelled { roadmap.missed(typed) }
        }
        // The players' ratings, asked for again as the wall opens (never waited for: the boxes are already there).
        .task { await ratings.load() }
        .onAppear {
            // A player with no games yet opens on Free: where to start (16 Dec 2026).
            if library.games.isEmpty { filter = .free }
            // Dev: `-find <words>` types a search; `-typing` raises the keyboard; `-ask` presses the first game's Ask;
            // `-top-rated` opens the wall top rated first; `-all-games` opens on All.
            if DevArgs.has("-top-rated") { topRated = true }
            if DevArgs.has("-all-games") { filter = .all }
            // `-filter hof|all|free|gog` opens the wall filtered.
            if let f = DevArgs.value("-filter") { filter = ["hof": .hallOfFame, "free": .free, "gog": .gog][f] ?? .all }
            if let find = DevArgs.value("-find"), query.isEmpty { query = find }
            if DevArgs.has("-typing") { searching = true }
            if DevArgs.has("-ask"), let first = AskList.find(GameSearch.words(query)).first { ask(first) }
        }
    }

    /// The Hall of Fame: Simon's 21, three covers across, in its own order.
    private var hallOfFame: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelText(Self.wallLine, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
            GameWall(games: Catalog.hallOfFame)
        }
    }

    /// All, Free and Your GOG: the count and the wall. Only All has the search and the sort
    /// (5 Dec 2026): the others are short enough to see at a glance, A to Z.
    @ViewBuilder
    private func wall(shelf: [Game], all: [Game], shown: [Game], asks: [Askable], typed: String) -> some View {
        PixelText(Self.countLine(all.count, filter: filter, topRated: topRated, starter: library.games.isEmpty), color: theme.muted)
            .fixedSize(horizontal: false, vertical: true)
        if filter == .gog, !gog.connected {
            PixelButton(GOGFlow.connectWord, icon: "external", style: .primary, fullWidth: true) { connectGOG() }
        } else if filter == .gog, shelf.isEmpty {
            PixelButton(Self.toWallWord, icon: "chevron-right", style: .secondary, fullWidth: true) { filter = .hallOfFame }
        } else if filter != .all {
            GameWall(games: shelf, scores: true)
        } else {
            if layout == .compact { search }
            // The other order, named by what a press gives.
            PixelButton(topRated ? Self.sortAZ : Self.sortTop, style: .ghost, fullWidth: true) { topRated.toggle() }
            if shown.isEmpty, !typed.isEmpty {
                PixelText(Self.nothing(typed), color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
            }
            GameWall(games: shown, scores: true)
            if !typed.isEmpty {
                if !asks.isEmpty {
                    askList(asks)
                } else if shown.isEmpty, typed.count >= Roadmap.shortest {
                    PixelText(Self.cantAdd, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            } else {
                foot   // the way to a game not on the list
            }
        }
    }

    private var search: some View {
        PixelTextField(text: $query, onSubmit: { searching = false }, prompt: Self.prompt, focus: $searching, search: true)
    }

    /// The games on the wall, by id: the Hall of Fame's, the search's on All, the filter's otherwise.
    private static func onWall(filter: Filter, shelf: [Game], shown: [Game]) -> [String] {
        switch filter {
        case .hallOfFame: Catalog.hallOfFame.map(\.id)
        case .all: shown.map(\.id)
        case .free, .gog: shelf.map(\.id)
        }
    }

    /// What the wall shows.
    enum Filter: Hashable { case hallOfFame, all, free, gog }

    /// The shelf, filtered: Free is the games we give away; Your GOG is the
    /// games the connected GOG account owns (none while not connected).
    static func filtered(_ shelf: [Game], by filter: Filter, gog: GOGAccount) -> [Game] {
        switch filter {
        case .hallOfFame: Catalog.hallOfFame
        case .all: shelf
        case .free: shelf.filter { Installer.freeOffer.contains($0.id) }
        case .gog: gog.connected ? shelf.filter(gog.owns) : []
        }
    }

    // The words (through the copy editor, 28 Nov 2026; the filter's, 4 and 5 Dec 2026).
    /// `starter`: the player has no games yet, so Free is where to start.
    static func countLine(_ count: Int, filter: Filter = .all, topRated: Bool = false, starter: Bool = false) -> String {
        switch filter {
        case .hallOfFame: wallLine
        case .all:
            "PointyClicky plays \(count) games. Here's every one, \(topRated ? "top rated first" : "A to Z")."
        case .free where starter:
            count == 1 ? "No games yet, so start here. This game is free, and it downloads in one tap."
                : "No games yet, so start here. These \(count) games are free, and each downloads in one tap."
        case .free:
            count == 1 ? "1 game is free. It downloads here in one tap." : "\(count) games are free. Each one downloads here in one tap."
        case .gog:
            if !GOGAccount.shared.connected { "Connect your GOG account to see which of your games you can play in PointyClicky." }
            else if count == 0 { "None of your GOG games are supported just yet. Find a new adventure in the Hall of Fame." }
            else if count == 1 { "You own 1 game you can play in PointyClicky." }
            else { "You own \(count) games you can play in PointyClicky." }
        }
    }
    static let allWord = "All"
    static let freeWord = "Free"
    static let gogWord = "Your GOG"
    static let toWallWord = "Hall of Fame"
    /// The Hall of Fame's line (13 Nov 2026).
    static let wallLine = "The classics PointyClicky was built for. Pick one to start."
    // The sort's two names (through the copy editor, 29 Nov 2026).
    static let sortTop = "Sort top rated first"
    static let sortAZ = "Sort A to Z"
    static let prompt = "Find a game"
    static func nothing(_ typed: String) -> String { "Nothing we play matches “\(typed)”." }
    static let askHeading = "Other matches"
    static let askLine = "We don't play these yet. Ask for one and that's a vote. We add the games with the most votes first."
    static let cantAdd = "It isn't on ScummVM's list either, so we can't add it."
    static let askButton = "Ask us to add it"
    static let askedWord = "Asked"
    static func thanks(_ title: String) -> String { "Thanks. That's a vote for \(title)." }
    static let failed = "Couldn't send your vote. Check your connection and try again."
    static let footLine = "Can't find a game? Search for it. If we don't play it yet, ask us to add it."

    /// The games we don't play that match the search, each with its vote.
    private func askList(_ asks: [Askable]) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            // An iPad: the games we don't play set apart from the wall by a heading (Simon's review,
            // 9 Dec 2026; the copy editor's words: the line under it says what they are).
            if layout != .compact { SectionHeader(title: Self.askHeading).pad(.top, Space.screen) }
            PixelText(Self.askLine, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
            ForEach(asks.prefix(Self.mostAsks)) { game in
                PixelVStack(alignment: .leading, spacing: Space.row) {
                    PixelText(game.title, color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                    if roadmap.asked.contains(game.id) {
                        PixelHStack(spacing: Space.gap) { PixelIcon("check", color: theme.amber); PixelText(Self.askedWord, color: theme.muted) }
                    } else {
                        PixelButton(Self.askButton, icon: "plus", style: .secondary) { ask(game) }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .pad(Space.panel)
                .pixelPanel(fill: theme.panel)
            }
        }
    }

    /// The foot of the wall: the way to a game that isn't on it.
    private var foot: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelText(Self.footLine, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
            PixelButton(Self.prompt, style: .secondary, fullWidth: true) { toTop(); searching = true }
        }
        .pad(.top, Space.header)
    }

    /// One vote, said once: the row turns to Asked and the toast says thanks.
    private func ask(_ game: Askable) {
        Task {
            if await roadmap.ask(game) { Toast.say(Self.thanks(game.title)) }
            else { Sfx.play(.error); Toast.say(Self.failed, good: false) }
        }
    }
}
