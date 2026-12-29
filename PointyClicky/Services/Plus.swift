// Android: services/Plus.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import StoreKit
import UIKit

/// What NudgeAI sells (docs/GAME-PASS.md). PointyClicky+: £2.99 a month for
/// unlimited NudgeAI in every game, hints written live for exactly where you
/// are, and iCloud saves on every device. A game's Hint Pass (from 1.5.0):
/// bought once, unlimited NudgeAI in that one game, for good. Everyone gets
/// three puzzles free in each game (FreePuzzles).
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
    /// What the App Store last answered when asked for PointyClicky+ (nil: not yet asked). `empty`: it
    /// gave no product, as for the six days of 22-28 Dec 2026, when the Paid Apps Agreement had lapsed
    /// and nothing could be bought. The open ping says it (Usage), so the server sees a dark store.
    private(set) var store: StoreAnswer?
    enum StoreAnswer: String { case ok, empty, error }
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

    // MARK: Hint Passes

    /// A game's Hint Pass on the App Store: the one rule from a game's id to its product's
    /// (the server's `passProduct`, tools/passes/products.py). No list of ids is kept anywhere.
    private static let passPrefix = "app.apexx.pointyclicky.pass."
    static func passID(_ game: String) -> String { passPrefix + game }
    static func passGame(_ productID: String) -> String? {
        productID.hasPrefix(passPrefix) ? String(productID.dropFirst(passPrefix.count)) : nil
    }

    /// The games whose Hint Pass this Apple Account holds: each one's signed transaction (JWS), sent as X-PC-Pass.
    private(set) var passes: [String: String] = [:]
    /// The App Store's product for a game's pass, once asked for: the price is the store's, never ours.
    private(set) var passProducts: [String: Product] = [:]
    /// The games whose pass the App Store has answered for (found, not found or failed): the offer waits for this.
    private(set) var passAsked: Set<String> = []
    /// What can be bought: PointyClicky+, or one game's Hint Pass.
    enum Buying: Hashable { case plus, pass(String) }
    /// How the last try at buying something ended, for the offer to say (nil: nothing to say).
    /// Emptied when the next purchase starts, and when what was being bought is held after all
    /// (a waiting one approved: `refresh`).
    private(set) var trouble: (what: Buying, how: Bought)?

    func holdsPass(_ game: String) -> Bool {
        #if DEBUG
        if Self.testingFree { return false }                                   // dev: "Test as a free player" holds nothing
        if (DevArgs.value("-pass-held") ?? "").split(separator: ",").contains(Substring(game)) { return true }   // dev: as if bought
        if devBought.contains(.pass(game)) { return true }                     // dev: bought by `-pass-buys`
        #endif
        return passes[game] != nil
    }

    /// The games whose pass is held, for Setup's list (dev: `-pass-held`'s too, so a simulator can show the list).
    var heldPasses: [String] {
        var games = Set(passes.keys)
        #if DEBUG
        games.formUnion((DevArgs.value("-pass-held") ?? "").split(separator: ",").map(String.init))
        games.formUnion(devBought.compactMap { if case .pass(let game) = $0 { game } else { nil } })
        if Self.testingFree { games = [] }
        #endif
        return games.sorted()
    }

    /// Unlimited NudgeAI in this game: PointyClicky+, or the game's own pass.
    func unlimited(in game: String) -> Bool { entitled || holdsPass(game) }

    /// The pass's price as the App Store words it for this storefront (nil: the store hasn't given the product).
    func passPrice(_ game: String) -> String? {
        #if DEBUG
        if let preview = DevArgs.value("-pass-preview") { return preview }   // dev: a simulator outside Xcode has no store
        if DevArgs.has("-pass-none") { return nil }   // dev: as if the store gave no pass for this game (the sandbox gives a live one its price)
        #endif
        return passProducts[game]?.displayPrice
    }

    /// Whether the store has answered for this game's pass, so the offer can draw its cards once, not twice.
    func passAnswered(_ game: String) -> Bool {
        #if DEBUG
        if DevArgs.value("-pass-preview") != nil || DevArgs.has("-pass-none") { return true }
        #endif
        return passAsked.contains(game)
    }

    /// Ask the App Store for a game's pass (once: a product doesn't change while the app runs).
    func loadPass(_ game: String) async {
        guard passProducts[game] == nil else { return }
        defer { passAsked.insert(game) }
        #if DEBUG
        if DevArgs.has("-store-empty") { return }   // dev: as if the App Store gave nothing (loadPlus)
        #endif
        do {
            if let found = try await Product.products(for: [Self.passID(game)]).first { passProducts[game] = found }
            else { AppLog.note("plus: the App Store has no pass for %@", game) }
        } catch { AppLog.note("plus: pass for %@ didn't load: %@", game, "\(error)") }
    }

    enum Bought { case yes, cancelled, pending, failed }

    /// Buy PointyClicky+, or a game's Hint Pass: the one routine for both (`purchase`).
    /// `pending`: Ask to Buy, or a payment the bank is still thinking about; it arrives
    /// through `Transaction.updates` when it's approved, the app running or not.
    @discardableResult func buy() async -> Bought { await purchase(.plus) }
    @discardableResult func buyPass(_ game: String) async -> Bought { await purchase(.pass(game)) }

    private func holds(_ what: Buying) -> Bool {
        #if DEBUG
        if devBought.contains(what) { return true }
        #endif
        return switch what {
        case .plus: active
        case .pass(let game): holdsPass(game)
        }
    }

    /// One purchase at a time. How it ended is what the App Store holds afterwards, not what
    /// the purchase sheet said; a failed or waiting one is kept in `trouble` for the offer.
    private func purchase(_ what: Buying) async -> Bought {
        guard !busy else { return .cancelled }
        busy = true; defer { busy = false }
        trouble = nil
        let how = await ask(for: what)
        await refresh()
        let ended: Bought = holds(what) ? .yes : how == .yes ? .failed : how
        if ended == .failed || ended == .pending { trouble = (what, ended) }
        return ended
    }

    /// The App Store's own purchase sheet, and what it answered.
    private func ask(for what: Buying) async -> Bought {
        #if DEBUG
        // Dev: the purchase failing (`-pass-fail` a pass's, `-plus-fail` PointyClicky+'s), or left
        // waiting for approval (`-pass-wait`, `-plus-wait`: a simulator started by simctl has no
        // store to leave one waiting, and Android's emulator has none at all; twin/flows/hint-pass.yaml).
        if DevArgs.has(what == .plus ? "-plus-fail" : "-pass-fail") { return .failed }
        if DevArgs.has(what == .plus ? "-plus-wait" : "-pass-wait") { return .pending }
        // And going through (`-pass-buys`, `-plus-buys`): held from then on, as a real one is, so the
        // offer's moment, the sheet's ticket and the library's can be seen without a store.
        if DevArgs.has(what == .plus ? "-plus-buys" : "-pass-buys") { devBought.insert(what); return .yes }
        #endif
        if case .pass(let game) = what { await loadPass(game) }
        let found: Product? = switch what {
        case .plus: product
        case .pass(let game): passProducts[game]
        }
        guard let found else { return .failed }
        do {
            switch try await found.purchase() {
            case .success(.verified(let t)): await t.finish(); return .yes
            case .success(.unverified): return .failed
            case .pending: return .pending
            case .userCancelled: return .cancelled
            @unknown default: return .failed
            }
        } catch { AppLog.note("plus: purchase failed %@", "\(error)"); return .failed }
    }

    /// The model's hints are for subscribers. Beta builds: only once it's on sale.
    var locked: Bool {
        #if DEBUG
        if DevArgs.has("-plus-on") || devBought.contains(.plus) { return false }   // dev: see what a subscriber sees
        if DevArgs.has("-plus-off") || Self.testingFree { return true }   // dev: and someone without it (the free puzzles)
        #endif
        return Self.isBeta ? (product != nil && !active) : !active
    }

    #if DEBUG
    /// Dev: what `-pass-buys` / `-plus-buys` bought this launch (`ask`).
    private var devBought: Set<Buying> = []

    /// Xcode builds: Setup's "Test as a free player" switch. The app acts as if
    /// there's no subscription and doesn't send one to the hint server, so the
    /// server counts this phone's free puzzles for real.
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
        // Renewals, refunds and purchases made elsewhere or finished later (another device, Ask to
        // Buy, a pass paid for after the app was closed) arrive here, for PointyClicky+ and passes alike.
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
        if product == nil { await loadPlus() }
        var latest: (Transaction, String)?
        var held: [String: String] = [:]
        for await result in Transaction.currentEntitlements {
            guard case .verified(let t) = result, t.revocationDate == nil else { continue }
            // A game's Hint Pass: a refunded one is no longer among the entitlements, and so no longer sent.
            if let game = Self.passGame(t.productID) { held[game] = result.jwsRepresentation; continue }
            guard t.productID == Self.productID else { continue }
            if latest.map({ ($0.0.expirationDate ?? .distantPast) < (t.expirationDate ?? .distantPast) }) ?? true {
                latest = (t, result.jwsRepresentation)
            }
        }
        active = latest.map { ($0.0.expirationDate ?? .distantFuture) > .now } ?? false
        renews = latest?.0.expirationDate
        receipt = latest?.1
        passes = held
        #if DEBUG
        // Dev: `-pass-jws <game>=<file>` holds that game's pass with the transaction in the file (as
        // `-plus-jws` below: a simulator launched by simctl has no StoreKit test store). The server
        // takes an Xcode-environment one only beside the dev token.
        if let pair = DevArgs.value("-pass-jws")?.split(separator: "=", maxSplits: 1), pair.count == 2,
           let jws = try? String(contentsOfFile: String(pair[1]), encoding: .utf8) {
            passes[String(pair[0])] = jws.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        #endif
        #if DEBUG
        // Dev: `-plus-jws <file>` sends that transaction instead (a simulator
        // launched by simctl has no StoreKit test store). With -proof-fallback
        // this drives NudgeAI's subscription path; the server takes an
        // Xcode-environment one only alongside the dev token.
        if let path = DevArgs.value("-plus-jws"), let jws = try? String(contentsOfFile: path, encoding: .utf8) {
            receipt = jws.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        #endif
        if let t = trouble, holds(t.what) { trouble = nil }   // it arrived after all
    }

    /// Ask the App Store for PointyClicky+, and keep what it answered (`store`). One ask at a time:
    /// a second caller (launch's refresh and the open ping both ask) waits for the one in flight.
    private func loadPlus() async {
        if let plusAsk { return await plusAsk.value }
        let ask = Task { await askPlus() }
        plusAsk = ask
        await ask.value
        plusAsk = nil
    }
    private var plusAsk: Task<Void, Never>?

    private func askPlus() async {
        #if DEBUG
        // Dev: `-store-empty`, as if the App Store gave no products at all (PointyClicky+ and every
        // pass), as it did while the Paid Apps Agreement had lapsed: the offers' "Nothing came back" card.
        if DevArgs.has("-store-empty") { store = .empty; return }
        #endif
        do {
            product = try await Product.products(for: [Self.productID]).first
            store = product == nil ? .empty : .ok
            if product == nil { AppLog.note("plus: the App Store gave no PointyClicky+") }
        } catch {
            store = .error
            AppLog.note("plus: PointyClicky+ didn't load: %@", "\(error)")
        }
    }

    /// For the open ping: what the App Store answers for PointyClicky+ now (asked again if it gave
    /// nothing before, so a store that comes back says so; the ask already in flight at launch is
    /// shared, never a second). Nil if it hasn't answered within `limit`: the ping goes without it.
    func storeAnswer(within limit: Duration = .seconds(3)) async -> StoreAnswer? {
        #if DEBUG
        if let store { return store }   // dev: no second ask (a simulator without a store asks for a sign-in)
        #endif
        guard product == nil else { return store }
        let answered = await withCheckedContinuation { (done: CheckedContinuation<Bool, Never>) in
            let first = First(done)
            Task { await loadPlus(); first.say(true) }
            Task { try? await Task.sleep(for: limit); first.say(false) }
        }
        return answered ? store : nil
    }

    /// Whichever says first is heard; the other is ignored.
    private final class First {
        private var done: CheckedContinuation<Bool, Never>?
        init(_ done: CheckedContinuation<Bool, Never>) { self.done = done }
        func say(_ answer: Bool) { done?.resume(returning: answer); done = nil }
    }

    /// An offer's Try again: PointyClicky+ asked for again, and this game's pass with it.
    func retry(pass game: String? = nil) async {
        await refresh()
        if let game { await loadPass(game) }
    }

    /// Restore purchases: asks the App Store to resend this Apple Account's purchases
    /// (PointyClicky+ and every Hint Pass). Returns whether anything is held afterwards.
    @discardableResult
    func restore() async -> Bool {
        guard !busy else { return active || !passes.isEmpty }
        busy = true; defer { busy = false }
        try? await AppStore.sync()
        await refresh()
        return active || !passes.isEmpty
    }

    /// The App Store's own sheet for changing or cancelling.
    func manage() async {
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        try? await AppStore.showManageSubscriptions(in: scene)
        await refresh()
    }
}
