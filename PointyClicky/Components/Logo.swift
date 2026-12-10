// Android: components/GameCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The brand: a hand-drawn wordmark (magnifying glass, clicking hand),
/// stacked for the boot screen, one line for the top of the shelf. Never
/// resampled: one UI pixel per image pixel.
struct Logo: View {
    @Environment(\.px) private var px
    @Environment(\.displayScale) private var displayScale
    var wide = false
    /// The iPad header's: drawn at this many device pixels per image pixel instead,
    /// still crisp, smaller than one UI pixel each (Wide.logoWide).
    var devicePixels: CGFloat? = nil

    /// The wide wordmark laid out as the word alone: the hand (its bottom 10 of 51 rows)
    /// hangs below without taking room, so a row centres the word (7 Dec 2026).
    var wordOnly = false
    private static let wideHand: CGFloat = 10

    var body: some View {
        let points = devicePixels.map { $0 / displayScale } ?? px      // one picture pixel, in points
        PixelImage(wide ? "brand-logo-wide" : "brand-logo", scale: devicePixels.map { $0 / (px * displayScale) } ?? 1)
            .padding(.bottom, wide && wordOnly ? -Self.wideHand * points : 0)
    }
}
