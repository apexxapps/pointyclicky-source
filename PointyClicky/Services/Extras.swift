// Android: services/Extras.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// Extra downloads the server can grant to a device. The app knows nothing
/// about them: a password goes to the server, and if the server accepts it,
/// the server says what the buttons say and which games they offer. The
/// password is kept so downloads can present it; the server checks it on
/// every request.
@MainActor @Observable
final class Extras {
    static let shared = Extras()

    struct Grant: Codable, Equatable {
        var button: String
        var status: String
        var games: [String: Int64]
        /// Which master each game's download is now (grant.json's `masters`):
        /// a copy installed from an older one, or a lesser edition, is offered
        /// the new one (Upgrades.offer). Absent in grants from before.
        var masters: [String: Master]? = nil
    }

    /// One game's master in the private collection: its edition (an id from
    /// the game's `versions`) and a version that changes whenever the zip is replaced.
    struct Master: Codable, Equatable {
        var edition: String
        var version: String
    }

    private(set) var grant: Grant?
    private var password: String
    private let passwordKey = "extrasPassword", grantKey = "extrasGrant"

    var unlocked: Bool { grant != nil }

    init() {
        password = UserDefaults.standard.string(forKey: passwordKey) ?? ""
        // Earlier builds kept the password under another name; refresh() asks the server with it.
        if password.isEmpty, let old = UserDefaults.standard.string(forKey: "privateCollectionCode") {
            password = old
            UserDefaults.standard.removeObject(forKey: "privateCollectionCode")
        }
        if let data = UserDefaults.standard.data(forKey: grantKey) { grant = try? JSONDecoder().decode(Grant.self, from: data) }
    }

    enum Answer { case yes, no, busy, offline }

    /// Asks the server. Yes keeps the password and what the server granted.
    func unlock(_ entered: String) async -> Answer {
        let answer = await ask(entered)
        if case .yes(let g) = answer { password = entered; keep(g); return .yes }
        if case .no = answer { return .no }
        if case .busy = answer { return .busy }
        return .offline
    }

    /// On launch: the server may have changed what's granted, or the password.
    func refresh() async {
        guard !password.isEmpty else { return }
        switch await ask(password) {
        case .yes(let g): keep(g)       // also saves a carried-over password under the new name
        case .no: lock()
        default: break      // offline or busy: keep what we had
        }
    }

    func lock() {
        password = ""; grant = nil
        UserDefaults.standard.removeObject(forKey: passwordKey)
        UserDefaults.standard.removeObject(forKey: grantKey)
    }

    func offers(_ game: Game) -> Bool { grant?.games[game.id] != nil }

    /// The master the private collection serves for this game now, if the grant says.
    func master(for game: Game) -> Master? { offers(game) ? grant?.masters?[game.id] : nil }

    /// The private collection's addresses and its code, built here only: a
    /// game's download, the MT-32 files.
    func url(_ path: String) -> URL { AppLinks.server.appendingPathComponent("v1/private/\(path)") }
    func url(for game: Game) -> URL { url(game.id) }
    var headers: [String: String] { ["X-PC-Code": password] }
    func request(_ path: String) -> URLRequest {
        var req = URLRequest(url: url(path))
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        return req
    }

    private enum Reply { case yes(Grant), no, busy, offline }

    private func ask(_ entered: String) async -> Reply {
        var req = URLRequest(url: AppLinks.server.appendingPathComponent("v1/unlock"))
        req.httpMethod = "POST"
        req.setValue(entered.trimmingCharacters(in: .whitespacesAndNewlines), forHTTPHeaderField: "X-PC-Code")
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let status = (response as? HTTPURLResponse)?.statusCode else { return .offline }
        if status == 200, let g = try? JSONDecoder().decode(Grant.self, from: data) { return .yes(g) }
        if status == 429 { return .busy }
        if status == 404 { return .no }
        return .offline
    }

    private func keep(_ g: Grant) {
        grant = g
        UserDefaults.standard.set(password, forKey: passwordKey)
        if let data = try? JSONEncoder().encode(g) { UserDefaults.standard.set(data, forKey: grantKey) }
    }
}

extension Game {
    /// The one size of a game the app shows, by the way it comes, and only
    /// ever one we've measured (13 Nov 2026): GOG's own count of what
    /// installing it downloads (GOGAccount.measure; nothing until GOG has
    /// answered), the private collection's file (the grant), a free game's
    /// hosted file. Files you bring are measured where they're found
    /// (Downloads.Candidate); a game on the phone by its folder
    /// (Library.sizeOnDevice). The game list's `size` is an estimate and is
    /// never shown. The size line under a button (SizeLine), the caption
    /// under an install's bar (InstallBar), the GOG sheet and the tick-lists'
    /// total and space check all read it.
    @MainActor func downloadBytes(route: InstallOrigin.Route) -> Int64? {
        switch route {
        case .gog: return GOGAccount.shared.downloadBytes(self)
        case .privateCollection: return Extras.shared.grant?.games[id]
        case .free: if case .freeware(_, let bytes) = source, bytes > 0 { return bytes }; return nil
        case .files: return nil
        }
    }
}
