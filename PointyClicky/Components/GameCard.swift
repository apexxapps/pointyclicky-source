// Android: components/GameCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game box on the shelf: cover art with a title underneath.
struct GameCard: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    var wall = false             // the Hall of Fame: only whether it's in the library, nothing else

    var body: some View {
        VStack(alignment: .leading, spacing: px * Space.row) {
            ZStack(alignment: .bottomTrailing) {
                // Coming in: greyscale, filling with colour as it comes (CoverFill; 14 Nov 2026).
                CoverFill(name: game.cover, fill: fill)
                    .pixelShadow(depth: 2)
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
        }
        .frame(width: GameCard.widthPixels * px)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(game.title + (game.experimental ? ", experimental" : "") + (library.isOnDevice(game) ? ", in your library" : "")
                            + (Installs.shared.stage[game.id].map { ", " + $0.caption() } ?? ""))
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
