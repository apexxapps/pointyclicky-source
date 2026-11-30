// Android: screens/PlusOffer.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// PointyClicky+ for someone who hasn't subscribed: what it is, the price and
/// renewal terms beside the button, Restore, Terms and Privacy (all App
/// Review asks for). Setup and the hint sheet both show this one view.
/// If the App Store doesn't answer, it says so with a retry: the
/// subscription never vanishes.
struct PlusOffer: View {
    @Environment(\.theme) private var theme
    @Environment(\.openURL) private var openURL
    /// Debug screenshots: a price to show when StoreKit has none.
    var previewPrice: String? = nil
    /// Called after a purchase or restore that unlocked Plus.
    var unlocked: () -> Void = {}
    /// What the offer says above the button, and the button's word (the hint
    /// screen's offer is shorter than Setup's).
    var pitch: String? = nil
    var buy = "Subscribe"

    var body: some View {
        let p = Plus.shared
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if let price = p.product?.displayPrice ?? previewPrice {
                PixelText(pitch ?? ("Unlimited NudgeAI: hints in the game's own tone, written live for exactly where you are in the game and what you're carrying, and Just Tell Me when you'd rather just know" + (CloudSaves.shared.available ? ". Your saves on every device through iCloud, too." : ".") + " Without it, \(freeWeek)."),
                          color: theme.cream).fixedSize(horizontal: false, vertical: true)
                PixelButton("\(buy) · \(price) a month", icon: "bulb", style: .primary, fullWidth: true) {
                    Task { if await p.buy() { unlocked() } }
                }
                PixelText("Renews automatically each month unless cancelled at least 24 hours before the period ends. Cancel anytime in Settings › Apple ID › Subscriptions. Your games and saves are yours either way.",
                          face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            } else {
                PixelText("PointyClicky+ couldn't be loaded from the App Store just now.", color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Try again", icon: "clock", style: .secondary, fullWidth: true) { Task { await p.refresh() } }
            }
            PixelHStack(spacing: Space.gap) {
                PixelButton("Restore purchases", style: .ghost) { Task { await p.restore(); if p.active { unlocked() } } }
                PixelButton("Terms", style: .ghost) { openURL(AppLinks.page("terms")) }
                PixelButton("Privacy", style: .ghost) { openURL(AppLinks.page("privacy")) }
            }
        }
    }

    /// "three puzzles a week are free": the server's count (FreeWeek), spelled as the hint sheet spells it.
    private var freeWeek: String {
        let n = FreeWeek.shared.of
        return n == 1 ? "one puzzle a week is free" : "\(HintSheet.spelled(n)) puzzles a week are free"
    }
}
