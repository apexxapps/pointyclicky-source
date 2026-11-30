// Android: services/Plus.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import StoreKit
import UIKit

/// PointyClicky+: £2.99 a month for unlimited NudgeAI, hints written live for
/// exactly where you are (everyone gets three puzzles a week free: FreeWeek),
/// and iCloud saves on every device.
/// StoreKit 2: the App Store holds the truth; we read it, and send its signed
/// transaction with each hint so the server can check it for itself.
///
/// Fails CLOSED in App Store builds: if the product doesn't load, the model's
/// hints stay locked and Setup still shows PointyClicky+ (with a retry). Amya
/// was rejected under 2.3 for the opposite: its paywall vanished when the
/// product didn't load, so the reviewer "couldn't locate" the subscription.
/// Debug and TestFlight builds fail open, so testing never needs a purchase.
@MainActor @Observable
final class Plus {
    static let shared = Plus()
    static let productID = "app.apexx.pointyclicky.plus.monthly"

    private(set) var product: Product?
    #if DEBUG
    /// Dev: `-plus-preview £2.99` shows the offer as if the App Store had answered
    /// (for the App Review screenshot: a simulator outside Xcode has no store).
    static var previewPrice: String?
    #endif
    private(set) var active = false
    private(set) var renews: Date?
    /// The App Store's signed transaction (JWS), sent as X-PC-Transaction.
    private(set) var receipt: String?
    private(set) var busy = false

    /// The model's hints are for subscribers. Beta builds: only once it's on sale.
    var locked: Bool {
        #if DEBUG
        if DevArgs.has("-plus-on") { return false }   // dev: see what a subscriber sees
        if DevArgs.has("-plus-off") || Self.testingFree { return true }   // dev: and someone without it (the free week)
        #endif
        return Self.isBeta ? (product != nil && !active) : !active
    }

    #if DEBUG
    /// Xcode builds: Setup's "Test as a free player" switch. The app acts as if
    /// there's no subscription and doesn't send one to the hint server, so the
    /// server counts this phone's free week for real.
    static var testingFree: Bool {
        get { UserDefaults.standard.bool(forKey: "dev.testingFree") }
        set { UserDefaults.standard.set(newValue, forKey: "dev.testingFree") }
    }
    #endif

    /// Has what PointyClicky+ gives (NudgeAI, iCloud saves): the one test for both.
    var entitled: Bool { !locked }

    /// Run from Xcode.
    static let isDebug: Bool = {
        #if DEBUG
        return true
        #else
        return false
        #endif
    }()

    /// A debug build, or TestFlight: StoreKit's own answer (the app's
    /// AppTransaction environment is the sandbox), asked once at launch in
    /// `refresh()` (14 Nov 2026: replaces the deprecated receipt-file check).
    /// Until StoreKit answers, a release build counts as the App Store's.
    private(set) static var isBeta: Bool = {
        #if DEBUG
        return true
        #else
        return false
        #endif
    }()

    /// Where this build came from, once per launch.
    private static func checkEnvironment() async {
        #if !DEBUG
        guard let result = try? await AppTransaction.shared else { return }
        let transaction: AppTransaction
        switch result {
        case .verified(let t), .unverified(let t, _): transaction = t
        }
        isBeta = transaction.environment == .sandbox
        #endif
    }
    private static var checkedEnvironment = false

    private var updates: Task<Void, Never>?

    private init() {
        // Renewals, refunds and purchases made elsewhere (another device, Ask to Buy) arrive here.
        updates = Task { [weak self] in
            for await result in Transaction.updates {
                if case .verified(let t) = result { await t.finish() }
                await self?.refresh()
            }
        }
        Task { await refresh() }
    }

    func refresh() async {
        if !Self.checkedEnvironment { Self.checkedEnvironment = true; await Self.checkEnvironment() }
        if product == nil { product = try? await Product.products(for: [Self.productID]).first }
        var latest: (Transaction, String)?
        for await result in Transaction.currentEntitlements {
            guard case .verified(let t) = result, t.productID == Self.productID, t.revocationDate == nil else { continue }
            if latest.map({ ($0.0.expirationDate ?? .distantPast) < (t.expirationDate ?? .distantPast) }) ?? true {
                latest = (t, result.jwsRepresentation)
            }
        }
        active = latest.map { ($0.0.expirationDate ?? .distantFuture) > .now } ?? false
        renews = latest?.0.expirationDate
        receipt = latest?.1
        #if DEBUG
        // Dev: `-plus-jws <file>` sends that transaction instead (a simulator
        // launched by simctl has no StoreKit test store). With -proof-fallback
        // this drives NudgeAI's subscription path; the server takes an
        // Xcode-environment one only alongside the dev token.
        if let path = DevArgs.value("-plus-jws"), let jws = try? String(contentsOfFile: path, encoding: .utf8) {
            receipt = jws.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        #endif
    }

    /// Returns whether the player is now subscribed.
    @discardableResult
    func buy() async -> Bool {
        guard let product, !busy else { return false }
        busy = true; defer { busy = false }
        do {
            if case .success(let result) = try await product.purchase(), case .verified(let t) = result { await t.finish() }
        } catch { NSLog("plus: purchase failed %@", "\(error)") }
        await refresh()
        return active
    }

    /// Restore Purchases: asks the App Store to resend this Apple ID's purchases.
    func restore() async {
        busy = true; defer { busy = false }
        try? await AppStore.sync()
        await refresh()
    }

    /// The App Store's own sheet for changing or cancelling.
    func manage() async {
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        try? await AppStore.showManageSubscriptions(in: scene)
        await refresh()
    }
}
