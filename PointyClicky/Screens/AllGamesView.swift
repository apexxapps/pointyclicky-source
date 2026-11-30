// Android: screens/AllGamesView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Add › All games (28 Nov 2026): every game PointyClicky plays, A to
/// Z or top rated first (Ratings; 29 Nov 2026), as the Hall of Fame's
/// wall of boxes with each one's scores under its name, how many there are and a
/// search. Players said "add more games" when the app already played three
/// times what the Hall of Fame shows. A search also finds the games we don't
/// play yet (ScummVM's list, AskList), each with a vote to add it (Roadmap);
/// one that finds nothing anywhere is kept as a missed search.
struct AllGamesView: View {
    @Environment(\.theme) private var theme
    @State private var query = ""
    /// The wall's order: A to Z as it opens, or top rated first (Ratings.topRated).
    @State private var topRated = false
    @FocusState private var searching: Bool
    /// Brings the search field back into view (the pane's scroll is Add's).
    let toTop: () -> Void
    private var roadmap: Roadmap { Roadmap.shared }
    private var ratings: Ratings { Ratings.shared }

    /// The most games-to-ask-for one search lists: keep typing to narrow it (as the site's search).
    private static let mostAsks = 12

    var body: some View {
        let shelf = GameSearch.shelfOrder(Catalog.all)
        let all = topRated ? ratings.topRated(shelf) : shelf
        let words = GameSearch.words(query)
        let shown = words.isEmpty ? all : all.filter { GameSearch.matches(GameSearch.name(of: $0), words) }
        let asks = AskList.find(words)
        let typed = query.trimmingCharacters(in: .whitespaces)
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelText(Self.countLine(all.count, topRated: topRated), color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
            PixelTextField(text: $query, onSubmit: { searching = false }, prompt: Self.prompt, focus: $searching)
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
                foot
            }
        }
        // Nothing anywhere, still showing a moment and a half later: a missed search (as the site's).
        .task(id: typed) {
            guard shown.isEmpty, asks.isEmpty else { return }
            try? await Task.sleep(for: .seconds(1.5))
            if !Task.isCancelled { roadmap.missed(typed) }
        }
        // The players' ratings, asked for again as the wall opens (never waited for: the boxes are already there).
        .task { await ratings.load() }
        .onAppear {
            // Dev: `-find <words>` types a search; `-typing` raises the keyboard; `-ask` presses the first game's Ask;
            // `-top-rated` opens the wall top rated first.
            if DevArgs.has("-top-rated") { topRated = true }
            if let find = DevArgs.value("-find"), query.isEmpty { query = find }
            if DevArgs.has("-typing") { searching = true }
            if DevArgs.has("-ask"), let first = AskList.find(GameSearch.words(query)).first { ask(first) }
        }
    }

    // The words (through the copy editor, 28 Nov 2026).
    static func countLine(_ count: Int, topRated: Bool = false) -> String {
        "PointyClicky plays \(count) games. Here's every one, \(topRated ? "top rated first" : "A to Z")."
    }
    // The sort's two names (through the copy editor, 29 Nov 2026).
    static let sortTop = "Sort top rated first"
    static let sortAZ = "Sort A to Z"
    static let prompt = "Find a game"
    static func nothing(_ typed: String) -> String { "Nothing we play matches “\(typed)”." }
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
