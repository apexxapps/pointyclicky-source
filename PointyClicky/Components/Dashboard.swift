// Android: components/HeroCard.kt (CoverShelf alone; the dashboard is the iPad's) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The iPad Home's arrangement (docs/ipad/wireframes, Home): a hero and the cards
/// that follow it. On its side (Layout.wide) the cards stand in a column beside the
/// hero, as many as reach its foot, sharing its height so the last one is level with
/// it; the rest are in the Library. Upright (regular), the hero full width and up to
/// four cards in two columns under it. The headings sit outside, over their columns.
struct Dashboard<Item: Identifiable, Hero: View, HeroHeading: View, SideHeading: View, Card: View>: View {
    @Environment(\.px) private var px
    @Environment(\.layout) private var layout
    let items: [Item]
    @ViewBuilder let heroHeading: HeroHeading
    @ViewBuilder let hero: Hero
    @ViewBuilder let sideHeading: SideHeading
    @ViewBuilder let card: (Item) -> Card
    /// The hero's height and a card's, in points, measured.
    @State private var heroHeight: CGFloat = 0
    @State private var cardHeight: CGFloat = 0

    /// How many cards fit beside the hero.
    private var room: Int {
        guard cardHeight > 0 else { return 1 }
        let gap = px * Wide.cardGap
        // A card a gap's width over is let in, the hero stretching that little to meet it.
        return max(1, Int((heroHeight + 2 * gap) / (cardHeight + gap)))
    }
    /// How many cards stand beside the hero.
    private var beside: Int { min(items.count, room) }
    /// The cards stretch to end level with the hero only when there are enough to fill the
    /// column; fewer keep their own height at its top (one game alone isn't a tall empty box).
    private var fills: Bool { items.count >= room }

    var body: some View {
        if layout == .wide, !items.isEmpty {
            PixelHStack(alignment: .top, spacing: Wide.gutter) {
                    column(heroHeading) {
                        hero.onGeometryChange(for: CGFloat.self) { $0.size.height } action: { heroHeight = $0 }
                    }
                    column(sideHeading) {
                        // Enough cards share the hero's height, so the last one's foot is level with it.
                        PixelVStack(spacing: Wide.cardGap) {
                            ForEach(items.prefix(beside)) { item in
                                card(item).frame(maxHeight: fills ? .infinity : nil)
                            }
                            if !fills { Spacer(minLength: 0) }
                        }
                        // A card's own height, measured unstretched, decides how many stand here.
                        .background(alignment: .top) {
                            card(items[0]).fixedSize(horizontal: false, vertical: true).hidden()
                                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
                        }
                    }
                    .pixels(width: Wide.column)
            }
            .fixedSize(horizontal: false, vertical: true)
        } else {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                column(heroHeading) { hero }
                if !items.isEmpty {
                    column(sideHeading) {
                        PixelColumns(count: 2, spacing: Wide.cardGap, rowSpacing: Wide.cardGap) {
                            ForEach(items.prefix(Wide.uprightCards)) { card($0) }
                        }
                    }
                }
            }
        }
    }

    private func column<H: View, C: View>(_ heading: H, @ViewBuilder content: () -> C) -> some View {
        // A heading a step clear of what it heads (the wireframe's room; 7 Dec 2026).
        PixelVStack(alignment: .leading, spacing: Space.screen) { heading; content() }
    }
}

/// Your collection on Home: every box in one row that scrolls sideways,
/// running to the screen's edge so the next box peeks. Each opens its game's page.
struct CoverShelf: View {
    let games: [Game]

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            PixelHStack(alignment: .top, spacing: Wide.gutter) {
                ForEach(games) { game in
                    NavigationLink(value: game) { PixelImage(game.cover).endStamp(game).pixelShadow(depth: 2) }
                        .buttonStyle(.plain)
                        .accessibilityLabel(game.title)
                }
            }
            .pad(.horizontal, Space.screen)
            .pad(.bottom, Space.tight)      // room for the boxes' shadows
        }
    }
}
