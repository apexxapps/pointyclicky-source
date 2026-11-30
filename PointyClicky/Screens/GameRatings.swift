// Android: screens/GameRatings.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game's page: what it is rated, and the player's own stars (Ratings).
/// The critics' score with where it comes from; the players' average once the
/// server has one to show; and five stars to give or change, for any game on
/// the list, played here or not. Until there is a players' average the stars
/// ask the player to be among the first: never an average from two votes.
struct GameRatings: View {
    @Environment(\.theme) private var theme
    let game: Game
    private var ratings: Ratings { Ratings.shared }

    var body: some View {
        let mine = ratings.mine[game.id] ?? 0
        let players = ratings.players[game.id]
        PixelVStack(alignment: .leading, spacing: Space.header) {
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
            .frame(maxWidth: .infinity, alignment: .leading)
            .pad(Space.panel)
            .pixelPanel(fill: theme.panel)
        }
        // Dev: `-rate <1-5>` gives the game that many stars, as a tap on the page would.
        .onAppear { if let n = DevArgs.value("-rate").flatMap({ Int($0) }) { ratings.rate(game, stars: n) } }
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
}
