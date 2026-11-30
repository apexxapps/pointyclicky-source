// Android: components/Stars.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Five stars to give, gold up to the one chosen: the review sheet's and a
/// game's page's (Ratings). The one drawing of stars you tap.
struct StarPicker: View {
    let stars: Int                      // how many are lit; 0 for none yet
    let choose: (Int) -> Void

    var body: some View {
        PixelHStack(spacing: Space.gap) {
            ForEach(1...5, id: \.self) { n in
                PixelImage(n <= stars ? "mark-star-regular" : "mark-star-unlit")
                    .touchable()
                    .onTapGesture { choose(n) }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(n == 1 ? "1 star" : "\(n) stars")
                    .accessibilityAddTraits(n == stars ? [.isButton, .isSelected] : .isButton)
            }
        }
    }
}

/// What a game is rated, in one small line: the critics' score, then the
/// small gold star and the players' average once there is one to show.
/// Under a box's name on All games (the box keeps its corner for the badge
/// and its top for EXPERIMENTAL, so the numbers sit under it), and nothing at
/// all for a game with neither number.
struct ScoreLine: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    /// The line is as tall as the small star (9×9) with or without one, so a row of boxes keeps one baseline.
    private static let height: CGFloat = 9
    let critic: Int?
    let players: Double?

    var body: some View {
        PixelHStack(spacing: Space.gap) {
            if let critic { PixelText(Ratings.percent(critic), face: .small, color: theme.muted) }
            if let players {
                PixelHStack(spacing: Space.line) {
                    PixelImage("mark-star-small")
                    PixelText(Ratings.average(players), face: .small, color: theme.cream)
                }
            }
        }
        .frame(height: px * Self.height)
    }
}
