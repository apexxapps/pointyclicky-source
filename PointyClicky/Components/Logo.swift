// Android: components/GameCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The brand: a hand-drawn wordmark (magnifying glass, clicking hand),
/// stacked for the boot screen, one line for the top of the shelf. Never
/// resampled: one UI pixel per image pixel.
struct Logo: View {
    var wide = false

    var body: some View {
        PixelImage(wide ? "brand-logo-wide" : "brand-logo")
    }
}
