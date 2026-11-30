// Android: screens/PlusOffer.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// PointyClicky+ for someone who hasn't subscribed: what it is, the price and
/// renewal terms beside the button, Terms and Privacy (all App Review asks
/// for; Restore purchases is Setup's next card, beside what's been bought).
/// Setup shows this; the hint sheet's offer is `HintOffer`, below. If the App Store doesn't answer, it says so with a retry: the
/// subscription never vanishes.
struct PlusOffer: View {
    @Environment(\.theme) private var theme
    @Environment(\.openURL) private var openURL
    /// Debug screenshots: a price to show when StoreKit has none.
    var previewPrice: String? = nil

    var body: some View {
        let p = Plus.shared
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if let price = p.product?.displayPrice ?? previewPrice {
                PixelText("Unlimited NudgeAI: hints in the game's own tone, written live for exactly where you are in the game and what you're carrying, and Just Tell Me when you'd rather just know" + (CloudSaves.shared.available ? ". Your saves on every device through iCloud, too." : ".") + " Without it, \(PassWords.freeRule(FreePuzzles.shared.of)).",
                          color: theme.cream).fixedSize(horizontal: false, vertical: true)
                PixelButton("Subscribe · \(price) a month", icon: "bulb", style: .primary, fullWidth: true) {
                    Task { await p.buy() }
                }
                PixelText(PassWords.renewal + " Your games and saves are yours either way.",
                          face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            } else {
                PixelText(PassWords.plusNotLoaded, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Try again", icon: "clock", style: .secondary, fullWidth: true) { Task { await p.refresh() } }
            }
            PixelHStack(spacing: Space.gap) {
                PixelButton("Terms", style: .ghost) { openURL(AppLinks.page("terms")) }
                PixelButton("Privacy", style: .ghost) { openURL(AppLinks.page("privacy")) }
            }
        }
    }
}

/// The hint sheet's offer (docs/GAME-PASS.md; redesigned 29 Nov 2026: less
/// prose, nothing said twice, no scrolling): two ways to unlimited hints, of equal
/// weight, side by side as the game is played. This game's Hint Pass at the App
/// Store's own price, and PointyClicky+. A pass the store doesn't give (a new book
/// whose product isn't approved yet) simply isn't offered: PointyClicky+ stands
/// alone. A purchase that fails or waits says so above the two (`trouble`,
/// which the sheet shows in the headline's place), and they keep their words. Under them the subscription's renewal terms, as short as
/// App Review allows; Terms, Privacy and Restore purchases are `HintOfferLinks`,
/// which the sheet puts in its footer beside the way out.
struct HintOffer: View {
    @Environment(\.theme) private var theme
    let game: Game
    /// Debug screenshots: PointyClicky+'s price when StoreKit has none.
    var previewPrice: String? = nil
    /// Called after a purchase that unlocked hints here.
    var unlocked: () -> Void = {}

    /// How the last try at this game's pass or at PointyClicky+ ended, if there's something to say: the words, and whether it's only waiting.
    static func trouble(_ game: Game) -> (words: String, waiting: Bool)? {
        guard let t = Plus.shared.trouble, t.what == .plus || t.what == .pass(game.id) else { return nil }
        guard t.how == .pending else { return (PassWords.failed, false) }
        return (t.what == .plus ? PassWords.plusPending : PassWords.pending, true)
    }

    var body: some View {
        let p = Plus.shared
        let plusPrice = p.product?.displayPrice ?? previewPrice
        PixelVStack(alignment: .leading, spacing: Space.row) {
            PixelHStack(alignment: .top, spacing: Space.header) {
                // The pass, once the App Store has given it (its price is the store's).
                if let price = p.passPrice(game.id) {
                    OfferCard(label: PassWords.passLabel(price), what: PassWords.passWhat(game.shortTitle), how: PassWords.passHow, button: PassWords.getPass) {
                        Task { if await p.buyPass(game.id) == .yes { unlocked() } }
                    }
                }
                if let plusPrice {
                    OfferCard(label: PassWords.plusLabel(plusPrice), what: PassWords.plusWhat, how: PassWords.plusHow, button: PassWords.getPlus) {
                        Task { if await p.buy() == .yes { unlocked() } }
                    }
                } else {
                    OfferCard(label: PassWords.plusName, what: PassWords.plusNotLoaded, how: nil, button: "Try again", icon: "clock") { Task { await p.refresh() } }
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            if plusPrice != nil {
                PixelText(PassWords.renewal, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            }
        }
        // The pass's product, asked of the App Store as the offer comes up.
        .task { await p.loadPass(game.id) }
    }
}

/// Terms, Privacy and Restore purchases for the hint sheet's offer: in the
/// sheet's footer, always in view before a purchase (App Review 3.1.2).
struct HintOfferLinks: View {
    @Environment(\.openURL) private var openURL
    let game: Game
    var unlocked: () -> Void = {}
    var body: some View {
        PixelHStack(spacing: Space.gap) {
            PixelButton("Terms", style: .ghost) { openURL(AppLinks.page("terms")) }
            PixelButton("Privacy", style: .ghost) { openURL(AppLinks.page("privacy")) }
            PixelButton(PassWords.restore, style: .ghost) {
                Task { await Plus.shared.restore(); if Plus.shared.unlimited(in: game.id) { unlocked() } }
            }
        }
    }
}

/// The Hint Pass's words, said in one place (the hint sheet, the offer, the game's page, Setup):
/// all through the copy editor (29 Nov 2026). A pass is for ONE game, and it is NudgeAI's hints
/// in that game, never the game itself: no line here may say more.
enum PassWords {
    /// What the player calls it.
    static let name = "Hint Pass"

    /// The hint sheet's title bar: what's left in this game.
    static func left(_ n: Int) -> String {
        switch n {
        case ...0: "No free puzzles left in this game"
        case 1: "1 free puzzle left in this game"
        default: "\(n) free puzzles left in this game"
        }
    }
    /// The small button beside it: the offer, with free puzzles still left.
    static let unlock = "Unlock hints"

    /// "three", for the offer's words.
    static func spelled(_ n: Int) -> String {
        let f = NumberFormatter(); f.numberStyle = .spellOut
        return f.string(from: n as NSNumber) ?? "\(n)"
    }

    /// The offer's headline, and the title bar's line with it: this game's free puzzles used, or
    /// (asked for with some left) what's left.
    static let headline = "NEVER GET STUCK AGAIN."
    static func used(_ of: Int) -> String { of == 1 ? "You've used your free puzzle in this game." : "You've used your \(spelled(of)) free puzzles in this game." }
    static func stillLeft(_ n: Int) -> String { n == 1 ? "You have one free puzzle left in this game." : "You have \(spelled(n)) free puzzles left in this game." }

    /// The pass's card: its name and the store's price, what it gives, how it's paid for, its button.
    static func passLabel(_ price: String) -> String { "\(name.uppercased()) · \(price)" }
    static func passWhat(_ game: String) -> String { "Unlimited hints in \(game)." }
    static let passHow = "Pay once. Yours to keep."
    static let getPass = "Get \(name)"
    /// PointyClicky+'s card, the same four.
    static let plusName = "POINTYCLICKY+"
    static func plusLabel(_ price: String) -> String { "\(plusName) · \(price)/month" }
    static let plusWhat = "Unlimited hints in every game."
    static let plusHow = "Monthly subscription. Cancel anytime."
    static let getPlus = "Get PointyClicky+"
    static let plusNotLoaded = "PointyClicky+ couldn't be loaded from the App Store just now."
    /// In the headline's place: a purchase that failed, or one that is waiting (Ask to Buy, a slow card).
    static let failed = "That purchase didn't go through. Try again."
    static let pending = "Waiting for approval. Your \(name) unlocks then."
    static let plusPending = "Waiting for approval. PointyClicky+ starts then."
    /// The button that asks the App Store for what this Apple Account has bought (the offer, Setup,
    /// a rung that couldn't confirm a purchase), and the sentence that sends the player to it.
    static let restore = "Restore purchases"
    static let tryRestore = "Try \(restore)."
    /// On a rung: the phone holds it, and the server didn't take it (a refund it has heard of, a receipt it couldn't read).
    static let plusUnconfirmed = "Couldn't confirm your PointyClicky+ subscription. \(tryRestore)"
    static let passUnconfirmed = "Couldn't confirm your \(name) for this game. \(tryRestore)"
    /// The subscription's renewal terms, said once: under the offer's two cards and under Setup's
    /// Subscribe button (each says monthly beside it; Apple's own cancel steps say "tap your name",
    /// in every iOS we run on). As short as they can be said (29 Nov 2026: no 24-hour clause).
    static let renewal = "PointyClicky+ renews automatically until you cancel in Settings › your name › Subscriptions."
    /// The third way, as it always was.
    static let walkthrough = "Or read the free walkthrough on pointyclicky.app"
    /// "three puzzles in each game are free", for Setup's words about PointyClicky+.
    static func freeRule(_ of: Int) -> String { of == 1 ? "one puzzle in each game is free" : "\(spelled(of)) puzzles in each game are free" }
    /// Setup's list: one game's pass; nothing bought; what Restore purchases found.
    static func held(_ game: String) -> String { "\(game) \(name)" }
    static let nothingBought = "Nothing yet. PointyClicky+ and any \(name) bought with this Apple Account will show here."
    static let restored = "Restored from your Apple Account."
    static let nothingToRestore = "Nothing to restore on this Apple Account."
}
