// Android: services/Usage.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Anonymous usage counts for dash.pointyclicky.app (16 Nov 2026), as the
/// privacy page describes: a random install number made here (not the device's
/// ID, an Apple ID or anything about the player), whether this install has
/// PointyClicky+, the app's version, which controls are on (Direct Touch or the
/// trackpad, the open ping only), whether the App Store gave PointyClicky+ when asked (`store`:
/// ok, empty or error, the open ping only, left out when the store is slow to answer: the server's alarm for a store that has stopped selling,
/// server/api/src/storehealth.ts), and which game was started. Sent when the
/// app opens and when a game starts, at most once a day each (the server keeps
/// one row per install, day and game). Fire-and-forget: a failed ping is dropped,
/// and nothing waits for it. Off in DEBUG builds, so testing doesn't count.
enum Usage {
    static let key = "usageInstall"

    /// This install's number, made once. A reinstall makes a new one.
    static var install: String {
        if let id = UserDefaults.standard.string(forKey: key) { return id }
        let id = UUID().uuidString
        UserDefaults.standard.set(id, forKey: key)
        return id
    }

    /// The app opened (or came back to the front).
    /// It waits a moment for the App Store's answer first (one row a day is kept, so the first ping
    /// should carry it), never longer (Plus.storeAnswer's limit): then it goes without `store`.
    @MainActor static func opened() {
        let controls = ControlsSetting.isDirect ? "direct" : "trackpad"
        Task { @MainActor in
            var fields: [String: Any] = ["kind": "open", "controls": controls]
            if let store = await Plus.shared.storeAnswer() { fields["store"] = store.rawValue }
            send(fields)
        }
    }

    /// A game started.
    @MainActor static func played(_ game: Game) { send(["kind": "play", "game": game.id]) }

    @MainActor private static func send(_ fields: [String: Any]) {
        #if DEBUG
        AppLog.note("usage: %@ (not sent from a dev build)", fields.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: " "))
        #else
        var body = fields
        body["install"] = install
        body["plus"] = Plus.shared.entitled
        body["version"] = AppLinks.version
        Task { _ = try? await Server.post("v1/ping", body) }
        #endif
    }
}
