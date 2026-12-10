// Android: screens/GameRatings.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game's page: what it is rated, and the player's own stars (Ratings).
/// The critics' score with where it comes from; the players' average once the
/// server has one to show; and five stars to give or change, for any game on
/// the list, played here or not. Until there is a players' average the stars
/// ask the player to be among the first: never an average from two votes.
/// On an iPad (docs/ipad/wireframes) the scores are one plain line, "93% critics · ★ 4.6
/// players (212)", with Rate it beside them bringing up the stars.
struct GameRatings: View {
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout
    let game: Game
    private var ratings: Ratings { Ratings.shared }
    /// The iPad's stars, up once Rate it is pressed (or once you've rated it).
    @State private var rating = false

    var body: some View {
        Group { if layout == .compact { panel } else { plain } }
            // Dev: `-rate <1-5>` gives the game that many stars, as a tap on the page would.
            .onAppear { if let n = DevArgs.value("-rate").flatMap({ Int($0) }) { ratings.rate(game, stars: n) } }
    }

    private var plain: some View {
        let mine = ratings.mine[game.id] ?? 0
        let players = ratings.players[game.id]
        return PixelVStack(alignment: .leading, spacing: Space.screen) {
            SectionHeader(title: Self.title)
            PixelHStack(spacing: Space.panel) {
                // On one line where it fits, the critics over the players where it doesn't.
                ViewThatFits(in: .horizontal) {
                    PixelHStack(spacing: 0) { critics; if game.critic != nil, players != nil { dot }; playersLine(players) }
                    PixelVStack(alignment: .leading, spacing: Space.tight) { critics; playersLine(players) }
                }
                PixelSpacer()
                if !rating && mine == 0 {
                    PixelButton(Self.rateIt, style: .secondary) { rating = true }
                }
            }
            if rating || mine > 0 { yourStars(mine: mine, players: players) }
        }
    }

    @ViewBuilder private var critics: some View {
        if let critic = game.critic {
            PixelHStack(spacing: 0) {
                PixelText(Ratings.percent(critic), color: theme.amber)
                PixelText(" " + Self.criticsWord, color: theme.cream)
            }
            .fixedSize()
        }
    }
    private var dot: some View { PixelText(" · ", color: theme.muted).fixedSize() }
    @ViewBuilder private func playersLine(_ players: Ratings.Players?) -> some View {
        if let players {
            PixelHStack(spacing: Space.tight) {
                PixelImage("mark-star-small")
                PixelText(Ratings.average(players.avg), color: theme.amber)
                PixelText(Self.playersWord(players.n), color: theme.cream)
            }
            .fixedSize()
        }
    }

    private var panel: some View {
        let mine = ratings.mine[game.id] ?? 0
        let players = ratings.players[game.id]
        return PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: Self.title)
            PixelVStack(alignment: .leading, spacing: Space.panel) {
                if let critic = game.critic {
                    score(Self.critics, note: Self.criticsNote) { PixelText(Ratings.percent(critic), color: theme.cream) }
                }
                if let players {
                    score(Self.players, note: Self.playersNote(players.n)) {
                        ScoreLine(critic: nil, players: players.avg)
                    }
                }
                PixelRule()
                yourStars(mine: mine, players: players)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .pad(Space.panel)
            .pixelPanel(fill: theme.panel)
        }
    }

    /// Your stars, on every screen: the prompt (or yours, once given), the five stars, the thanks.
    private func yourStars(mine: Int, players: Ratings.Players?) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            PixelText(mine > 0 ? Self.yours : players == nil ? Self.first : Self.prompt, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
            StarPicker(stars: mine) { n in
                Sfx.play(.pickup)
                ratings.rate(game, stars: n)
            }
            if mine > 0 {
                PixelText(Self.thanks, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// One score: its name and the number on a line, and under them what the number is.
    private func score(_ name: String, note: String, @ViewBuilder value: () -> some View) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            PixelHStack(spacing: Space.gap) {
                PixelText(name, color: theme.muted)
                PixelSpacer()
                value()
            }
            PixelText(note, face: .small, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }

    // The words (through the copy editor, 29 Nov 2026).
    static let title = "Ratings"
    static let critics = "Critics"
    static let criticsNote = "The average of press reviews, from MobyGames."
    static let players = "Players"
    static func playersNote(_ n: Int) -> String { "Out of 5, from \(n) PointyClicky players." }
    static let first = "Be among the first to rate it."
    static let prompt = "Give it your stars."
    static let yours = "Your rating"
    static let thanks = "Thanks. Tap a star to change it."
    // The iPad's line (docs/ipad/wireframes).
    static let criticsWord = "critics"
    static func playersWord(_ n: Int) -> String { "players (\(n))" }
    static let rateIt = "Rate it"
}
