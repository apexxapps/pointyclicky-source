// Android: components/GameCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game box on the shelf: cover art with a title underneath.
struct GameCard: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    var wall = false             // the Hall of Fame: only whether it's in the library, nothing else
    var scores = false           // All games: what it's rated, in a line under its name (ScoreLine)

    var body: some View {
        VStack(alignment: .leading, spacing: px * Space.row) {
            ZStack(alignment: .bottomTrailing) {
                // Coming in: greyscale, filling with colour as it comes (CoverFill; 14 Nov 2026).
                CoverFill(name: game.cover, fill: fill)
                    .pixelShadow(depth: 2)
                    // My Games: the gold ticket while the game's Hint Pass is held (the wall says less).
                    .if(!wall) { $0.passTicket(game.id) }
                badge
            }
            // One line, centred across the top: the word is a little wider than the box.
            .overlay(alignment: .top) {
                if game.experimental { ExperimentalBadge().fixedSize().offset(y: -px) }
            }
            // The same small face everywhere a box has a name under it.
            PixelText(game.shortTitle, face: .small, color: theme.cream)
                .lineLimit(2, reservesSpace: true)
                .multilineTextAlignment(.leading)
            // Under the name, never on the box: its corner is the badge's and its top EXPERIMENTAL's.
            if scores { ScoreLine(critic: game.critic, players: players?.avg) }
        }
        .frame(width: GameCard.widthPixels * px)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(game.title + (game.experimental ? ", experimental" : "") + (library.isOnDevice(game) ? ", in your library" : "")
                            + (!wall && Plus.shared.holdsPass(game.id) ? ", " + PassWords.yours : "")
                            + (Installs.shared.stage[game.id].map { ", " + $0.caption() } ?? "")
                            + (scores ? Self.spoken(critic: game.critic, players: players?.avg) : ""))
    }

    /// The players' average for this game, where the server has one to show (Ratings).
    private var players: Ratings.Players? { Ratings.shared.players[game.id] }

    /// The score line, as VoiceOver says it after the game's name.
    static func spoken(critic: Int?, players: Double?) -> String {
        (critic.map { ", critics \(Ratings.percent($0))" } ?? "") + (players.map { ", players \(Ratings.average($0)) out of 5" } ?? "")
    }

    /// A game arriving for the first time fills its cover as it comes in,
    /// on the Library's shelf only (the wall says just whether it's in).
    private var fill: Double? {
        guard !wall, Installs.shared.isArriving(game, library) else { return nil }
        return Installs.shared.stage[game.id]?.bar
    }

    /// A cover's width in pixels.
    static let widthPixels: CGFloat = 56

    /// What the corner of the box says. Downloading beats everything; then
    /// what's on this device; then how to get it (the collection, free, the
    /// store); "Own it?" for a game no shop sells. The wall says less: you have
    /// it, it costs nothing, or bring your own copy (buyable is the quiet default).
    private var label: (text: String, color: Color)? {
        let ownIt = (text: "Own it?", color: theme.dim)
        let unsold: Bool = { if case .unavailable = game.source { return true }; return false }()
        if wall {
            if library.isOnDevice(game) { return ("In library", theme.amber) }
            if game.isFree { return ("Free", theme.green) }
            return unsold ? ownIt : nil
        }
        // The stage's own percentage, as its caption says it (Installs.Stage.badge).
        if let s = Installs.shared.stage[game.id] { return (s.badge, theme.cyan) }
        if library.isOnDevice(game) { return nil }   // the library is the collection: art and name; progress lives on Home
        if game.isFree || Extras.shared.offers(game) { return ("Download", theme.amber) }
        if case .shop = game.source, let price = StorePrices.shared.price(for: game) { return (price, theme.magenta) }
        return unsold ? ownIt : nil
    }

    @ViewBuilder
    private var badge: some View {
        if let label { PixelBadge(text: label.text, color: label.color).offset(x: px, y: px) }
    }

}

/// The wall of boxes (Add's Hall of Fame and All games): three covers across, each one the way
/// to its game's page. Laid out here once.
struct GameWall: View {
    let games: [Game]
    /// All games: each box's scores under its name.
    var scores = false

    var body: some View {
        PixelColumns(count: 3, spacing: Space.header, rowSpacing: Space.panel) {
            ForEach(games) { game in
                NavigationLink(value: game) { GameCard(game: game, wall: true, scores: scores) }
            }
        }
    }
}
