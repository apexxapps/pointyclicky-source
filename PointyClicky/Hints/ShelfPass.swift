// Android: hints/ShelfPass.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import DeviceCheck

/// The key to the shelf (from 1.5.1; docs/HINTS.md, "Locking the books"). The hint books, the
/// room maps and the game list are served only to a genuine copy of the app, so a copy built from
/// the published source gets none of them. Once a session the app proves itself to the server
/// with one request (POST /v1/shelf/token) and is given a token good for twelve hours, which
/// every shelf request carries (X-PC-Shelf, with X-PC-Version).
///
/// The proof is a hint's (AppProof, its `fallback` shared with NudgeAI.send): App Attest over the request's body (the
/// simulator's dev token in debug builds). When this phone can't attest, the same request goes
/// with what else shows it's ours: PointyClicky+'s transaction, a Hint Pass's, and a DeviceCheck
/// token Apple makes only for our team's apps on a real iPhone. So a paying player, or any real
/// copy, is never without its books. Without a token a shelf request is simply refused; the
/// shelves and the game list keep what they have, and ask again next time.
actor ShelfPass {
    static let shared = ShelfPass()

    private var token: String?
    private var expires = Date.distantPast
    private var asking: Task<(token: String, expires: Date)?, Never>?

    /// Headers for a shelf request (a book, a map, an index, the game list). Never throws.
    func headers() async -> [String: String] {
        let token = await current()
        #if DEBUG
        // Dev runs started without PC_DEV_TOKEN (tools/shoot.sh, Twin's flows) can't prove
        // anything: they ask as an app before 1.5.1 did, which the server lets in while
        // SHELF_MARK_FOR_OLD_APPS is on. Never in a release build.
        if token == nil, ProcessInfo.processInfo.environment["PC_DEV_TOKEN"] == nil { return [:] }
        #endif
        var h = ["X-PC-Version": AppLinks.version]
        if let token { h["X-PC-Shelf"] = token }
        return h
    }

    /// A shelf request carrying our token was refused (the server's key changed, or the
    /// phone's clock is out): the next one asks for a new token.
    func drop() { token = nil; expires = .distantPast }

    private func current() async -> String? {
        if let token, expires.timeIntervalSinceNow > 30 * 60 { return token }
        if let asking { return await asking.value?.token }      // the feed and both shelves ask at once
        let task = Task { await Self.ask() }
        asking = task
        let got = await task.value
        asking = nil
        if let got { token = got.token; expires = got.expires }
        return got?.token
    }

    /// One token from the server: App Attest first, then the fallbacks. Nil: none this time.
    nonisolated private static func ask() async -> (token: String, expires: Date)? {
        var body: [String: Any] = ["shelf": 1, "version": AppLinks.version, "at": Int(Date().timeIntervalSince1970)]
        var why = "shelf refused"                      // App Attest proved it, and the server said no
        #if DEBUG
        let forced = AppProof.forcedFallback            // dev: `-proof-fallback`
        if forced { why = "shelf forced" }
        #else
        let forced = false
        #endif
        if !forced, let payload = try? JSONSerialization.data(withJSONObject: body) {
            do {
                if let got = await send(payload, try await AppProof.shared.headers(for: payload)) { return got }
            } catch {
                why = "shelf \(AppProof.word(for: error))"
                AppLog.note("shelfpass: couldn't prove this phone (%@), trying the fallbacks", "\(error)")
            }
        }
        // The fallbacks, a hint's (AppProof.fallback): the subscription, a Hint Pass (the body names
        // its game), and DeviceCheck for a real copy that holds neither.
        let (headers, passGame) = await AppProof.fallback(why: why, passFor: nil)
        if let passGame { body["game"] = passGame }
        if DCDevice.current.isSupported, let dc = try? await DCDevice.current.generateToken() { body["dc"] = dc.base64EncodedString() }
        guard let payload = try? JSONSerialization.data(withJSONObject: body) else { return nil }
        return await send(payload, headers)
    }

    nonisolated private static func send(_ payload: Data, _ proof: [String: String]) async -> (token: String, expires: Date)? {
        var req = URLRequest(url: AppLinks.server.appendingPathComponent("v1/shelf/token"))
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        for (k, v) in proof { req.setValue(v, forHTTPHeaderField: k) }
        req.httpBody = payload
        req.timeoutInterval = 15
        guard let (data, response) = try? await URLSession.shared.data(for: req), let http = response as? HTTPURLResponse else { return nil }
        // The server refused our key: make a fresh one next time (as a hint does).
        if http.value(forHTTPHeaderField: "X-PC-Reattest") == "1" { await AppProof.shared.forget() }
        let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        guard http.statusCode == 200, let token = json["token"] as? String, let expires = json["expires"] as? Double else {
            AppLog.note("shelfpass: no token (%d)", http.statusCode)
            return nil
        }
        return (token, Date(timeIntervalSince1970: expires))
    }
}
