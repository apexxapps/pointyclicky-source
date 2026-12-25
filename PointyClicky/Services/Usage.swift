// Android: services/Usage.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Anonymous usage counts for dash.pointyclicky.app (16 Nov 2026), as the
/// privacy page describes: a random install number made here (not the device's
/// ID, an Apple ID or anything about the player), whether this install has
/// PointyClicky+, the app's version, which controls are on (Direct Touch or the
/// trackpad, the open ping only), and which game was started. Sent when the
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
    @MainActor static func opened() { send(["kind": "open", "controls": ControlsSetting.isDirect ? "direct" : "trackpad"]) }

    /// A game started.
    @MainActor static func played(_ game: Game) { send(["kind": "play", "game": game.id]) }

    @MainActor private static func send(_ fields: [String: Any]) {
        #if DEBUG
        return
        #else
        var body = fields
        body["install"] = install
        body["plus"] = Plus.shared.entitled
        body["version"] = AppLinks.version
        Task { _ = try? await Server.post("v1/ping", body) }
        #endif
    }
}
