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
    /// The iPad's catalogue (docs/ipad/wireframes): the game shown in the panel beside,
    /// outlined in amber with its title amber; and the Library's bar under each box.
    var chosen = false
    var progress = false
    @Environment(\.layout) private var layout

    var body: some View {
        VStack(alignment: .leading, spacing: px * Space.row) {
            cover
            if layout == .compact {
                // The same small face everywhere a box has a name under it.
                PixelText(game.shortTitle, face: .small, color: theme.cream)
                    .lineLimit(2, reservesSpace: true)
                    .multilineTextAlignment(.leading)
            } else {
                if progress { bar }
                // The iPad has room for the full title (7 Dec 2026); a finished game wears the star.
                PixelHStack(alignment: .lastTextBaseline, spacing: Space.tight) {
                    PixelText(game.title, face: .small, color: chosen ? theme.amber : theme.cream)
                        .lineLimit(Wide.coverLines)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                    if progress, library.percent(for: game) >= 100 { GoldStar(size: .small) }
                }
            }
            // Under the name, never on the box: its corner is the badge's and its top EXPERIMENTAL's.
            if scores { ScoreLine(critic: game.critic, players: players?.avg) }
        }
        .frame(width: GameCard.widthPixels * px)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(game.title + (game.experimental ? ", experimental" : "") + (library.isCompleted(game) ? EndWords.spoken : "") + (library.isOnDevice(game) ? ", in your library" : "")
                            + (!wall && Plus.shared.holdsPass(game.id) ? ", " + PassWords.yours : "")
                            + (Installs.shared.stage[game.id].map { ", " + $0.caption() } ?? "")
                            + (scores ? Self.spoken(critic: game.critic, players: players?.avg) : ""))
    }

    /// The Library's bar, the box's width, right under it so every row's bars line up;
    /// a game with none keeps its room, so the titles line up too.
    @ViewBuilder private var bar: some View {
        if ProgressLine.shows(game, in: library) {
            PixelProgressBar(progress: library.progress(for: game), height: Wide.shelfBar)
        } else {
            PixelProgressBar(progress: 0, height: Wide.shelfBar).hidden()
        }
    }

    private var cover: some View {
            ZStack(alignment: .bottomTrailing) {
                // Coming in: greyscale, filling with colour as it comes (CoverFill; 14 Nov 2026).
                CoverFill(name: game.cover, fill: fill)
                    .endStamp(game)
                    .pixelShadow(depth: 2)
                    // My Games: the gold ticket while the game's Hint Pass is held (the wall says less).
                    .if(!wall) { $0.passTicket(game.id) }
                badge
            }
            // One line, centred across the top: the word is a little wider than the box.
            .overlay(alignment: .top) {
                if game.experimental { ExperimentalBadge().fixedSize().offset(y: -px) }
            }
            // The chosen box: an amber outline a pixel clear of it.
            .chosenOutline(theme.amber, on: chosen)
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

    /// A cover's width and height in pixels.
    static let widthPixels: CGFloat = 56
    static let heightPixels: CGFloat = 78
    /// From an edge to the words beside a box set `pad` in from it, `pad` clear of it (SceneWithBox).
    static func besideBox(pad: CGFloat) -> CGFloat { pad + widthPixels + pad }

    /// What the corner of the box says. Downloading beats everything; then
    /// what's on this device; then how to get it (the collection, free, the
    /// store); "Own it?" for a game no shop sells. The wall says less: you have
    /// it, it costs nothing, or bring your own copy (buyable is the quiet default), unless the
    /// game is completed: its THE END stamp sits there instead.
    private var label: (text: String, color: Color)? {
        let ownIt = (text: "Own it?", color: theme.dim)
        let unsold: Bool = { if case .unavailable = game.source { return true }; return false }()
        if wall {
            if library.isCompleted(game) { return nil }   // THE END takes the box's foot (the stamp says more)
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
/// On an iPad (docs/ipad/wireframes) as many across as the width holds (four beside the
/// details, five upright), each box choosing its game (CoverLink); the Library's shelf too.
struct GameWall: View {
    @Environment(\.layout) private var layout
    @Environment(\.gameChoice) private var choice
    let games: [Game]
    /// All games: each box's scores under its name.
    var scores = false
    /// The Library's shelf (the iPad's): your games, each with its bar.
    var shelf = false

    var body: some View {
        if layout == .compact {
            PixelColumns(count: 3, spacing: Space.header, rowSpacing: Space.panel) {
                ForEach(games) { game in
                    NavigationLink(value: game) { GameCard(game: game, wall: true, scores: scores) }
                }
            }
        } else {
            PixelColumns(minimum: GameCard.widthPixels, spacing: Wide.coverGap, rowSpacing: Wide.coverRows) {
                ForEach(games) { game in
                    CoverLink(game: game) {
                        GameCard(game: game, wall: !shelf, scores: scores,
                                 chosen: layout == .wide && choice?.chosen == game.id, progress: shelf)
                    }
                }
            }
            // The catalogue's place, kept by its boxes as the iPad turns (BrowseSplit).
            .scrollTargetLayout()
        }
    }
}

/// The badges under a game's name on its page, iPhone and iPad alike: experimental, the
/// play time, what the copy here has (or Voice before it's here), and Hints where there's a
/// book (a Master Walkthrough behind the hint button; with the game's Hint Pass held, the line
/// under the box says so).
struct GameBadges: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    let onDevice: Bool
    var body: some View {
        PixelFlowRow(spacing: px * Space.tight) {
            if game.experimental { ExperimentalBadge() }
            if !game.hours.isEmpty { PixelBadge(text: game.hours, color: theme.raised, ink: theme.cream) }
            if onDevice {
                ForEach(library.features(of: game), id: \.self) { f in
                    PixelBadge(text: f.rawValue, color: theme.cyanDark, ink: theme.cream)
                }
            } else if game.hasVoice { PixelBadge(text: "Voice", color: theme.raised, ink: theme.cream) }
            if HintBook.exists(for: game.id) { PixelBadge(text: "Hints", color: theme.cyan) }
        }
    }
}

extension Game {
    /// "LucasArts, 1991": under a game's name on its page, a sentence's comma. A card's
    /// caption (FirstAdventure) writes "LucasArts · 1991", the middle dot of a caption's
    /// parts, as the slim cards' "1h 2m · 13h ago": both signed off, each its place's own.
    var madeBy: String { "\(developer), \(String(year))" }
}
