// Android: components/GameCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game's cover while it comes in (14 Nov 2026): greyscale, filling
/// with colour from the bottom up, in whole rows of the cover's own pixels.
/// The fill is the install's whole journey (Installs.Stage.bar: downloading,
/// unpacking, recognising), so it only ever rises. With no fill it is the
/// plain cover, in full colour. Anything started shows its first row
/// (Fill.lit). The one cover that fills: the Library's box (GameCard) and
/// Home's row for a game coming in use it.
struct CoverFill: View {
    let name: String
    /// 0…1, or nil once the game is in.
    var fill: Double?

    var body: some View {
        if let fill, let ui = Feed.image(named: name) {
            PixelImage(name)
                .grayscale(1)
                .fillingFromBottom(rows: Fill.lit(of: Int(ui.size.height), fill: fill)) { PixelImage(name) }
                .accessibilityHidden(true)
        } else {
            PixelImage(name)
        }
    }
}
