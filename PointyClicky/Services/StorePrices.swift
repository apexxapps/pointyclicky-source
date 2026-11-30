// Android: services/StorePrices.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// Live shop prices, so the app never carries a number that goes stale.
/// GOG's public price endpoint is asked by product id, in the currency of
/// the player's region, and the answer is kept for a day. Offline, or for a
/// game without an id, there is simply no price shown.
@MainActor @Observable
final class StorePrices {
    static let shared = StorePrices()

    private struct Cached: Codable { let text: String; let at: Date }
    private var cache: [Int: Cached] = [:]
    private var inFlight: Set<Int> = []
    private let key = "storePrices"

    init() {
        if let data = UserDefaults.standard.data(forKey: key), let c = try? JSONDecoder().decode([Int: Cached].self, from: data) { cache = c }
    }

    /// "£4.75", or nil until GOG has answered.
    func price(for game: Game) -> String? {
        guard case .shop(_, _, let id?) = game.source else { return nil }
        return cache[id]?.text
    }

    /// Asks GOG if the cached price is older than a day.
    func refresh(_ game: Game) async {
        guard case .shop(_, _, let id?) = game.source, !inFlight.contains(id) else { return }
        if let c = cache[id], Date.now.timeIntervalSince(c.at) < 86_400 { return }
        inFlight.insert(id); defer { inFlight.remove(id) }
        let region = Locale.current.region?.identifier ?? "GB"
        guard let url = URL(string: "https://api.gog.com/products/\(id)/prices?countryCode=\(region)") else { return }
        var req = URLRequest(url: url); req.timeoutInterval = 10
        req.setValue("PointyClicky", forHTTPHeaderField: "User-Agent")
        guard let (data, _) = try? await URLSession.shared.data(for: req), let text = Self.parse(data) else { return }
        cache[id] = Cached(text: text, at: .now)
        if let d = try? JSONEncoder().encode(cache) { UserDefaults.standard.set(d, forKey: key) }
    }

    /// {"_embedded":{"prices":[{"currency":{"code":"GBP"},"finalPrice":"475 GBP"}, ...]}}
    nonisolated static func parse(_ data: Data) -> String? {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let prices = (root["_embedded"] as? [String: Any])?["prices"] as? [[String: Any]], !prices.isEmpty else { return nil }
        let want = Locale.current.currency?.identifier
        let pick = prices.first { (($0["currency"] as? [String: Any])?["code"] as? String) == want } ?? prices[0]
        guard let final = pick["finalPrice"] as? String else { return nil }
        let parts = final.split(separator: " ")
        guard parts.count == 2, let minor = Int(parts[0]) else { return nil }
        let code = String(parts[1])
        let f = NumberFormatter(); f.numberStyle = .currency; f.currencyCode = code
        f.locale = Locale.current
        return f.string(from: NSNumber(value: Double(minor) / 100)) ?? "\(Double(minor) / 100) \(code)"
    }
}
