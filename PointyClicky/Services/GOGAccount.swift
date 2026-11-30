// Android: services/GOGAccount.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation
import Security

/// The player's GOG account, connected once in Setup (or on Add): then the
/// games they own on GOG install from their library with a tap, and a game
/// bought while the GOG screen is open installs on its own.
///
/// The route is the one Heroic, Playnite and lgogdownloader use: GOG Galaxy's
/// own client id, signed in on GOG's own page (GOGSignInPage / GOGSignInController: we never see the
/// password), the code it hands back swapped for tokens. Tokens live in the
/// Keychain on this device and nowhere else; nothing goes through our server.
/// Everything here is a way in, never the only one: when GOG has no Mac file
/// for a game, or says no, the GOG screen falls back to watching Downloads.
@MainActor @Observable
final class GOGAccount {
    static let shared = GOGAccount()

    // MARK: GOG's public endpoints (heroic-gogdl's constants, checked 10 Nov 2026)

    static let clientID = "46899977096215655"
    static let clientSecret = "9d85c43b1482497dbbce61f6e4aa173a433796eeae2ca8c5f6129f2dc4de46d9"
    static let redirect = "https://embed.gog.com/on_login_success?origin=client"
    private static var redirectEncoded: String {
        redirect.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-._~"))) ?? ""
    }
    /// GOG's own sign-in page, in the Galaxy client's layout.
    static var loginURL: URL {
        URL(string: "https://auth.gog.com/auth?client_id=\(clientID)&redirect_uri=\(redirectEncoded)&response_type=code&layout=client2")!
    }
    static func tokenURL(code: String) -> URL {
        URL(string: "https://auth.gog.com/token?client_id=\(clientID)&client_secret=\(clientSecret)&grant_type=authorization_code&code=\(code)&redirect_uri=\(redirectEncoded)")!
    }
    static func refreshURL(_ refreshToken: String) -> URL {
        URL(string: "https://auth.gog.com/token?client_id=\(clientID)&client_secret=\(clientSecret)&grant_type=refresh_token&refresh_token=\(refreshToken)")!
    }
    static let userURL = URL(string: "https://embed.gog.com/userData.json")!
    static let ownedURL = URL(string: "https://embed.gog.com/user/data/games")!
    static func productURL(_ id: Int) -> URL { URL(string: "https://api.gog.com/products/\(id)?expand=downloads")! }

    /// The code in GOG's redirect after a good sign-in
    /// (embed.gog.com/on_login_success?origin=client&code=…), or nil for any other page.
    static func code(from url: URL) -> String? {
        guard url.host == "embed.gog.com", url.path == "/on_login_success" else { return nil }
        return URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "code" }?.value
    }

    // MARK: State

    struct Tokens: Codable, Equatable {
        var access: String
        var refresh: String
        var expires: Date
        var userID: String?
    }

    /// GOG's answer to a token request.
    struct TokenReply: Decodable {
        let access_token: String
        let refresh_token: String
        let expires_in: Double
        let user_id: String?
        func tokens(now: Date = Date()) -> Tokens { Tokens(access: access_token, refresh: refresh_token, expires: now.addingTimeInterval(expires_in), userID: user_id) }
    }

    private var tokens: Tokens?
    private(set) var username: String?
    /// Product ids the player owns on GOG.
    private(set) var owned: Set<Int> = []
    /// GOG signed the player out (the refresh token was refused): Setup says so.
    private(set) var lost = false
    /// What each product offers, once asked: a file we can open, or nothing.
    private(set) var files: [Int: Pick?] = [:]
    /// What installing each game from GOG downloads, in bytes, by game id, once GOG has said (measure).
    private var downloads: [String: Int64] = [:]
    @ObservationIgnored private var measuring: Set<String> = []
    private var fake = false

    var connected: Bool { tokens != nil || fake }

    private init() {
        tokens = Keychain.read().flatMap { try? JSONDecoder().decode(Tokens.self, from: $0) }
        username = UserDefaults.standard.string(forKey: Self.nameKey)
        owned = Set(UserDefaults.standard.array(forKey: Self.ownedKey) as? [Int] ?? [])
        if tokens == nil { username = nil; owned = [] }
        #if DEBUG
        // `-gog-fake`: connected as "guybrush" with a made-up library, for screenshots.
        if DevArgs.has("-gog-fake") {
            fake = true; username = "guybrush"; fillFake()
        }
        #endif
    }
    private static let nameKey = "gogUsername", ownedKey = "gogOwned"

    #if DEBUG
    /// The made-up library (the feed may land after launch, so it's filled again on refresh).
    /// `-gog-own <game>` adds one, to see the GOG screen find a purchase.
    private func fillFake() {
        owned = Set(["monkey", "monkey2", "tentacle", "ft", "simon1", "samnmax"].compactMap { Catalog.game($0)?.gogID })
        if let extra = DevArgs.value("-gog-own").flatMap(Catalog.game)?.gogID { owned.insert(extra) }
    }
    #endif

    // MARK: Connecting

    /// The code from GOG's sign-in page, swapped for tokens; then who it is and what they own.
    func connect(code: String) async -> Bool {
        guard let reply: TokenReply = try? await get(Self.tokenURL(code: code), auth: false) else { return false }
        keep(reply.tokens())
        lost = false
        await refresh()
        return true
    }

    func disconnect() {
        tokens = nil; username = nil; owned = []; files = [:]; downloads = [:]; fake = false; lost = false
        Keychain.delete()
        UserDefaults.standard.removeObject(forKey: Self.nameKey)
        UserDefaults.standard.removeObject(forKey: Self.ownedKey)
    }

    /// Who, and what they own. At launch, back at the front, and every ten
    /// seconds while a GOG screen waits for a purchase.
    func refresh() async {
        #if DEBUG
        if fake { fillFake(); return }
        #endif
        guard connected else { return }
        struct User: Decodable { let username: String? }
        struct Owned: Decodable { let owned: [Int] }
        if let u: User = try? await get(Self.userURL), let name = u.username {
            username = name
            UserDefaults.standard.set(name, forKey: Self.nameKey)
        }
        if let o: Owned = try? await get(Self.ownedURL) {
            owned = Set(o.owned)
            UserDefaults.standard.set(o.owned, forKey: Self.ownedKey)
        }
    }

    // MARK: Games

    /// Asks GOG about one game directly. The owned-games list lags a minute
    /// or two behind a purchase (the studio's MI2 test, 10 Nov 2026); a game's own
    /// details answer for an account as soon as it owns it, and 404 before.
    func checkOwnership(of game: Game) async {
        guard connected, let id = game.gogID, !owned.contains(id) else { return }
        struct Details: Decodable { let title: String? }
        if let _: Details = try? await get(URL(string: "https://embed.gog.com/account/gameDetails/\(id).json")!) {
            owned.insert(id)
        }
    }

    func owns(_ game: Game) -> Bool { game.gogID.map(owned.contains) ?? false }

    /// The catalogue's games this account owns (a pack counts for every game in it).
    var ownedGames: [Game] { Catalog.all.filter(owns) }

    /// What to fetch for a game: an installer (Mac, Linux or Windows), or a
    /// goodie named in the game list. A big Windows installer comes in parts:
    /// the setup .exe and its .bin files, fetched together.
    struct Pick: Equatable {
        let downlink: URL      // GOG's authorised link, which answers with the real one
        let bytes: Int64       // all of it, parts included
        let name: String
        var parts: [URL] = []  // the .bin files' links, in order
    }

    /// The file this game installs from, or nil when GOG has none we can open.
    /// Asked once per product and remembered for the run.
    func pick(for game: Game) async -> Pick? {
        guard let id = game.gogID else { return nil }
        if let known = files[id] { return known }
        guard let product: Product = try? await get(Self.productURL(id), auth: connected && !fake) else { return nil }
        // A game whose usual GOG download is the wrong one (it has its own
        // store_how) never installs from GOG's installers by default: only
        // from what its gog_files names.
        let p = game.storeHow != nil && game.gogFiles.isEmpty ? nil : Self.choose(product, wants: game.gogFiles)
        files[id] = .some(p)
        return p
    }

    /// What installing this game from GOG downloads, in bytes: nil until GOG
    /// has said (measure). The one GOG size the app shows (Game.downloadBytes).
    func downloadBytes(_ game: Game) -> Int64? { downloads[game.id] }

    /// Asks GOG what installing this game downloads, the way `install` would
    /// fetch it: the kept files' compressed bytes (GOGContent's plan), else the
    /// installer's (pick). Kept for the run once GOG has answered (asked
    /// again next time if it hasn't); an install that takes the other route
    /// says its own (`measured`).
    func measure(_ game: Game) async {
        guard game.gogID != nil, downloads[game.id] == nil, !measuring.contains(game.id) else { return }
        measuring.insert(game.id)
        defer { measuring.remove(game.id) }
        if GOGContent.suits(game), let plan = try? await GOGContent.plan(for: game), plan.download > 0 {
            downloads[game.id] = plan.download
        } else if let p = await pick(for: game), p.bytes > 0 {
            downloads[game.id] = p.bytes
        }
    }

    /// The route an install took knows its download exactly: that's the size from now on.
    func measured(_ game: Game, bytes: Int64) { if bytes > 0 { downloads[game.id] = bytes } }

    /// Whether this game can come straight from GOG: nil until asked.
    func installable(_ game: Game) -> Bool? {
        guard let id = game.gogID, let known = files[id] else { return nil }
        return known != nil
    }

    /// This game can come straight from GOG: connected, owned, and not known to
    /// lack a file we can open (still unasked counts, so an owned game shows
    /// Install at once; one with no usable file says so when tapped). The game
    /// page's Install from GOG and the GOG upgrade (Upgrades) both ask this.
    func canInstall(_ game: Game) -> Bool { connected && owns(game) && installable(game) != false }

    /// The owned games that could come in from GOG now: not on the phone, and
    /// `canInstall`. Setup's "Your GOG games (N)" and the GOG sheet's tickable rows.
    func waiting(in library: Library) -> [Game] { ownedGames.filter { !library.isOnDevice($0) && canInstall($0) } }

    /// GOG's product with its downloads, as much of it as we read.
    struct Product: Decodable {
        struct File: Decodable { let downlink: URL; let size: Int64? }
        struct Installer: Decodable { let os: String; let language: String; let files: [File]; let total_size: Int64? }
        struct Bonus: Decodable { let name: String; let files: [File]; let total_size: Int64? }
        struct Downloads: Decodable { let installers: [Installer]?; let bonus_content: [Bonus]? }
        let downloads: Downloads?
    }

    /// The game list's `gog_files`, in order: "mac", "linux" and "windows"
    /// are GOG's installers (English first), anything else a goodie by its
    /// exact name (Broken Sword's original game, Simon's legacy version).
    /// Absent: Mac, then Linux, then Windows, the first GOG has.
    /// The Mac and Linux installers are one file; a Windows one may be a
    /// setup .exe and .bin parts, all fetched.
    nonisolated static let installers = ["mac", "linux", "windows"]

    nonisolated static func choose(_ product: Product, wants: [String]) -> Pick? {
        let d = product.downloads
        for want in wants.isEmpty ? installers : wants {
            if installers.contains(want) {
                let all = (d?.installers ?? []).filter { $0.os == want && !$0.files.isEmpty && (want == "windows" || $0.files.count == 1) }
                if let i = all.first(where: { $0.language == "en" }) ?? all.first {
                    let bytes = i.files.reduce(Int64(0)) { $0 + ($1.size ?? 0) }
                    let name = want == "mac" ? "Mac installer" : want == "linux" ? "Linux installer" : "Windows installer"
                    return Pick(downlink: i.files[0].downlink, bytes: bytes > 0 ? bytes : i.total_size ?? 0, name: name,
                                parts: i.files.dropFirst().map(\.downlink))
                }
            } else if let b = d?.bonus_content?.first(where: { $0.name.caseInsensitiveCompare(want) == .orderedSame }), b.files.count == 1 {
                return Pick(downlink: b.files[0].downlink, bytes: b.files[0].size ?? b.total_size ?? 0, name: b.name)
            }
        }
        return nil
    }

    /// Kinds of file the importer can't open: GOG's link to one of these is never followed.
    /// (Its .pkg, .exe with .bin parts, .sh and .zip all open.)
    nonisolated static func opensHere(_ url: URL) -> Bool {
        !["dmg", "deb", "tar", "gz", "rar", "7z"].contains(url.pathExtension.lowercased())
    }

    enum Outcome { case installed, noFile, failed }

    /// Downloads and installs a game the player owns, with the same progress as
    /// a free game's download. Every way it can end is said here: a failure,
    /// and `.noFile` (GOG has nothing we can open for it), in one toast, unless
    /// the caller has its own next step (`quietIfNoFile`: GOGGuide falls back to
    /// watching Downloads).
    @discardableResult
    func install(_ game: Game, into library: Library, quietIfNoFile: Bool = false) async -> Outcome {
        let outcome = await fetch(game, into: library)
        if outcome == .noFile, !quietIfNoFile {
            Toast.say("GOG has no download of \(game.shortTitle) that PointyClicky can open. Bring the files instead.", good: false)
        }
        return outcome
    }

    /// The install itself. A split Windows installer's .bin parts come down
    /// first, each into its own Arrived folder ("<game>~part1" …), where the
    /// importer finds them when the setup .exe lands (after a relaunch too, if
    /// only the .exe was still to come: nothing asks for a missing part again).
    private func fetch(_ game: Game, into library: Library) async -> Outcome {
        guard Installs.shared.stage[game.id] == nil else { return .failed }   // already on its way
        Installs.shared.stage[game.id] = .downloading(0)
        Installer.expect(InstallOrigin(route: .gog), for: game.id)     // Your version: this copy came from GOG
        #if DEBUG
        if fake { return await fakeInstall(game) }
        #endif
        Installer.begin(game.id)       // every way out below ends with Installer.finish (here, or in GOGContent / Installer.download)
        // Only the files the game plays, fetched one by one from GOG's content
        // system (GOGContent), when the game list says which and GOG's build has
        // them; otherwise, and for games whose files are a goodie, the installer.
        if GOGContent.suits(game) {
            switch await GOGContent.install(game, into: library, account: self) {
            case .installed: return .installed
            case .failed: return .failed
            case .unavailable(let why): NSLog("GOGContent: \(game.id): \(why); using GOG's installer instead")
            }
        }
        guard let pick = await pick(for: game) else { return Installer.finish(game.id, .quiet) ? .failed : .noFile }
        measured(game, bytes: pick.bytes)
        struct Link: Decodable { let downlink: URL }
        var fetched: Int64 = 0
        for (n, part) in pick.parts.enumerated() {
            guard let link: Link = try? await get(part), Self.opensHere(link.downlink) else {
                Installer.finish(game.id, .failed(Installer.Said("GOG didn't hand over \(game.shortTitle). Try again."))); return .failed
            }
            let id = game.id, total = max(pick.bytes, 1), before = fetched
            do {
                let file = try await Downloader.shared.download(link.downlink, gameID: Downloader.partID(game.id, n + 1)) { written, _ in
                    Task { @MainActor in Installs.shared.stage[id] = .downloading(Double(before + written) / Double(total)) }
                }
                fetched += (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init) ?? 0
            } catch {
                Installer.finish(game.id, .failed(error)); return .failed       // the parts that came down go with it (Downloader.clear)
            }
        }
        guard let link: Link = try? await get(pick.downlink) else {
            Installer.finish(game.id, .failed(Installer.Said("GOG didn't hand over \(game.shortTitle). Try again."))); return .failed
        }
        guard Self.opensHere(link.downlink) else {
            if let id = game.gogID { files[id] = .some(nil) }
            return Installer.finish(game.id, .quiet) ? .failed : .noFile
        }
        // The setup file's bar carries on from the parts (it doesn't start again at nothing);
        // Installer.download ends the install, as every download does.
        await Installer.download(game, from: link.downlink, expected: pick.bytes, already: fetched, into: library)
        return library.isOnDevice(game) ? .installed : .failed
    }

    /// Installing the ticked games one after another (the GOG sheet's Install).
    private(set) var installingAll = false

    /// The games the player ticked, one after another. A pack's installer (the
    /// fallback when its game's own files can't be fetched) brings every game in
    /// it, so each is checked again just before its turn (the `where`).
    func install(_ games: [Game], into library: Library) async {
        guard !installingAll else { return }
        installingAll = true
        defer { installingAll = false }
        for game in games where !library.isOnDevice(game) {
            if await pick(for: game) == nil { continue }
            await install(game, into: library)
        }
    }

    #if DEBUG
    /// `-gog-fake`: a download that climbs to 40% and stays there, for screenshots.
    private func fakeInstall(_ game: Game) async -> Outcome {
        guard await pick(for: game) != nil else { Installer.finish(game.id, .quiet); return .noFile }
        for step in 1...8 {
            try? await Task.sleep(for: .milliseconds(250))
            Installs.shared.stage[game.id] = .downloading(Double(step) * 0.05)
        }
        return .failed
    }
    #endif

    // MARK: Talking to GOG

    /// A content-system secure link (GOGContent): signed, as it is, refreshed once if stale.
    func secureLink(_ url: URL) async throws -> Data {
        guard !fake, let t = try await freshTokens() else { throw URLError(.userAuthenticationRequired) }
        var req = URLRequest(url: url)
        req.timeoutInterval = 30
        req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
        var (data, response) = try await URLSession.shared.data(for: req)
        if (response as? HTTPURLResponse)?.statusCode == 401, let t = try await freshTokens(force: true) {
            req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
            (data, response) = try await URLSession.shared.data(for: req)
        }
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return data
    }

    /// A GET, signed with the access token (refreshed when it's due, and once
    /// more if GOG says it's stale), decoded.
    private func get<T: Decodable>(_ url: URL, auth: Bool = true) async throws -> T {
        var req = URLRequest(url: url)
        req.timeoutInterval = 30
        if auth {
            guard let t = try await freshTokens() else { throw URLError(.userAuthenticationRequired) }
            req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
        }
        var (data, response) = try await URLSession.shared.data(for: req)
        if auth, (response as? HTTPURLResponse)?.statusCode == 401, let t = try await freshTokens(force: true) {
            req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
            (data, response) = try await URLSession.shared.data(for: req)
        }
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return try JSONDecoder().decode(T.self, from: data)
    }

    private var refreshing: Task<Tokens?, Never>?

    /// The tokens, refreshed a minute before they run out. A refused refresh
    /// token means GOG has signed the player out: disconnect and say so.
    private func freshTokens(force: Bool = false) async throws -> Tokens? {
        guard let t = tokens else { return nil }
        if !force, t.expires > Date().addingTimeInterval(60) { return t }
        if let running = refreshing { return await running.value }
        let task = Task<Tokens?, Never> {
            var req = URLRequest(url: Self.refreshURL(t.refresh))
            req.timeoutInterval = 30
            guard let (data, response) = try? await URLSession.shared.data(for: req) else { return nil }   // offline: try later
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            if status == 200, let reply = try? JSONDecoder().decode(TokenReply.self, from: data) {
                let next = reply.tokens()
                keep(next)
                return next
            }
            if [400, 401, 403].contains(status) { disconnect(); lost = true }   // refused (a 429 is just busy)
            return nil
        }
        refreshing = task
        defer { refreshing = nil }
        return await task.value
    }

    private func keep(_ t: Tokens) {
        tokens = t
        if let data = try? JSONEncoder().encode(t) { Keychain.write(data) }
    }

    // MARK: The Keychain

    /// One item, this device only, readable after the first unlock (so a
    /// download iOS finishes in the background can still be filed).
    enum Keychain {
        private static let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                                   kSecAttrService as String: "app.apexx.pointyclicky.gog",
                                                   kSecAttrAccount as String: "tokens"]
        static func read() -> Data? {
            var q = query
            q[kSecReturnData as String] = true
            q[kSecMatchLimit as String] = kSecMatchLimitOne
            var out: CFTypeRef?
            return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
        }
        static func write(_ data: Data) {
            let update: [String: Any] = [kSecValueData as String: data]
            if SecItemUpdate(query as CFDictionary, update as CFDictionary) == errSecItemNotFound {
                var add = query
                add[kSecValueData as String] = data
                add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
                SecItemAdd(add as CFDictionary, nil)
            }
        }
        static func delete() { SecItemDelete(query as CFDictionary) }
    }
}

extension Game {
    /// The game's GOG product id, from the game list's source.
    var gogID: Int? { if case .shop(_, _, let id) = source { return id }; return freeOnGOG }
}
