// Android: components/MT32Panel.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The MT-32 files a game came with, offered for every game (MT32Harvest):
/// one line, "Not now" on the left, keeping them on the right. A tap outside
/// is "Not now". RootView shows it on the shelf only, never over a game.
struct MT32OfferDialog: View {
    @Environment(\.theme) private var theme
    let offer: MT32Harvest.Offer

    var body: some View {
        Overlay(dismiss: { Sfx.play(.tap); MT32Harvest.shared.notNow() }) {
            PixelDialog(title: "MT-32 sound", footer: AnyView(PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelButton(offer.keep, style: .primary, fullWidth: true) {
                    Task { await MT32Harvest.shared.keep() }
                }
                PixelButton("Not now", style: .secondary, fullWidth: true) { MT32Harvest.shared.notNow() }
            })) {
                PixelText(offer.message, color: theme.cream).fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}
