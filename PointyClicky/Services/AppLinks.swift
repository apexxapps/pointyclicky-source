// Android: services/AppLinks.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The one place the app's own addresses live, so the domain can't drift.
enum AppLinks {
    static let host = "pointyclicky.app"
    static let site = "https://\(host)"
    /// Our server, api.pointyclicky.app (the Worker in server/api): hints, the feed,
    /// covers, App Attest, the usage pings, feedback and the private collection. It
    /// holds the one Anthropic key; the app carries no secret. 1.4.4 and earlier call
    /// it hints.pointyclicky.app, kept as a second address of the same Worker.
    /// `-server <url>` points a debug run at a local Worker.
    nonisolated static let server: URL = {
        if let u = (DevArgs.value("-server").flatMap { URL(string: $0) }) { return u }
        return URL(string: "https://api.\(host)")!
    }()
    static let supportMail = "support@\(host)"
    /// The app's App Store id (live since 1.0.0): Setup's Rate row opens its review page.
    static let appStoreID = "6830908100"
    static let writeReview = URL(string: "https://apps.apple.com/app/id\(appStoreID)?action=write-review")!
    /// A page on the site, by path ("whatsnew", "support", "privacy", "terms").
    static func page(_ path: String) -> URL { URL(string: "\(site)/\(path)/")! }

    static var version: String { Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0" }
    static var build: String { Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "0" }
    /// The version a note to us carries (the review note, a problem report): a Debug build says so.
    static var versionSaid: String {
        #if DEBUG
        return "\(version)-xcode"
        #else
        return version
        #endif
    }
}

/// Every JSON POST to our server (App Attest, the review note, the usage
/// pings): one shape, so a header the server comes to want is added once.
enum Server {
    /// A public list read from our server (the players' ratings): its body and HTTP status.
    nonisolated static func get(_ path: String, timeout: TimeInterval = 10) async throws -> (Data, Int) {
        var req = URLRequest(url: AppLinks.server.appendingPathComponent(path))
        req.timeoutInterval = timeout
        let (data, response) = try await URLSession.shared.data(for: req)
        return (data, (response as? HTTPURLResponse)?.statusCode ?? 0)
    }

    /// The reply's body and HTTP status. Throws only when nothing came back.
    nonisolated static func post(_ path: String, _ body: [String: Any], timeout: TimeInterval = 10) async throws -> (Data, Int) {
        var req = URLRequest(url: AppLinks.server.appendingPathComponent(path))
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: body)
        req.timeoutInterval = timeout   // a weak network fails fast, not after a minute
        let (data, response) = try await URLSession.shared.data(for: req)
        return (data, (response as? HTTPURLResponse)?.statusCode ?? 0)
    }
}
