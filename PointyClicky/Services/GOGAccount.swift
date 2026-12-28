// Android: services/GOGAccount.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation
import Security

/// The player's GOG account, connected once in Setup (or on Add): then the
/// games they own on GOG install from their library with a tap, and a game
/// bought while the GOG screen is open installs on its own.
///
/// The route is the one Heroic, Playnite and lgogdownloader use: GOG Galaxy's
/// own client id, signed in on GOG's own page (GOGSignIn, GOGSignInController: we never see the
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
    /// The languages GOG has each game in, with what each downloads, by game id, once GOG has
    /// said (measure): one or none, no choice.
    private var offered: [String: [(language: GameLanguage, bytes: Int64)]] = [:]
    /// The language chosen for one game not yet installed, by game id (this run): that
    /// game's alone, over Setup's preferred language (`preferred`).
    private var chosen: [String: GameLanguage] = [:]
    @ObservationIgnored private var measuring: [String: Task<Void, Never>] = [:]
    private var fake = false
    /// The tokens are a file's, for this run (`-gog-token-file`): never kept, never refreshed.
    @ObservationIgnored private var borrowed = false

    var connected: Bool { tokens != nil || fake }

    private init() {
        tokens = Self.keychain.read().flatMap { try? JSONDecoder().decode(Tokens.self, from: $0) }
        username = UserDefaults.standard.string(forKey: Self.nameKey)
        owned = Set(UserDefaults.standard.array(forKey: Self.ownedKey) as? [Int] ?? [])
        if tokens == nil { username = nil; owned = [] }
        #if DEBUG
        // `-gog-fake`: connected as "guybrush" with a made-up library, for screenshots.
        if DevArgs.has("-gog-fake") {
            fake = true; username = "guybrush"; fillFake()
        }
        // `-gog-token-file <path>`: signed in for this run with a GOG token reply kept in a file on
        // the Mac (the simulator reads it), for a real install without the sign-in page. Never
        // written to the Keychain, never refreshed from here (GOG's refresh uses the token up: the
        // file's keeper refreshes it), so a stale one is simply not signed in.
        if let file = DevArgs.paths("-gog-token-file").first, let data = try? Data(contentsOf: file),
           let reply = try? JSONDecoder().decode(TokenReply.self, from: data),
           let written = try? file.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate {
            let t = reply.tokens(now: written)
            if t.expires > Date().addingTimeInterval(300) { tokens = t; borrowed = true }
        }
        #endif
    }
    /// The account's name as GOG gives it (AppLog takes it out of every line it keeps).
    nonisolated static let nameKey = "gogUsername"
    private static let ownedKey = "gogOwned"

    #if DEBUG
    /// The made-up library (the feed may land after launch, so it's filled again on refresh).
    /// `-gog-own <game>` adds one, to see the GOG screen find a purchase; `-gog-owns a,b,c` is the whole library:
    /// each a game (the product the list sells) or a GOG product id (`1207658699`: an account that
    /// holds only Simon the Sorcerer's delisted original).
    private func fillFake() {
        let games = DevArgs.value("-gog-owns")?.split(separator: ",").map(String.init) ?? ["monkey", "monkey2", "tentacle", "ft", "simon1", "samnmax"]
        var all = Set(games.compactMap { Int($0) ?? Catalog.game($0)?.gogID })
        if let extra = DevArgs.value("-gog-own").flatMap(Catalog.game)?.gogID { all.insert(extra) }
        own(all)
    }
    #endif

    // MARK: Connecting

    /// The code from GOG's sign-in page, swapped for tokens; then who it is and what they own.
    /// False when GOG said no at any step (GOGFlow says so).
    func connect(code: String) async -> Bool {
        #if DEBUG
        if let stand = GOGStandIn.now {              // nothing is asked of GOG
            try? await Task.sleep(for: .seconds(3))
            if stand.accepts { fake = true; username = "guybrush"; fillFake(); lost = false }
            return stand.accepts
        }
        #endif
        guard let reply: TokenReply = try? await get(Self.tokenURL(code: code), auth: false) else { return false }
        keep(reply.tokens())
        lost = false
        await refresh()
        return connected        // GOG can turn the new tokens down at once (freshTokens): that's no sign-in
    }

    func disconnect() {
        tokens = nil; username = nil; owned = []; files = [:]; downloads = [:]; offered = [:]; chosen = [:]; fake = false; lost = false
        Self.keychain.delete()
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
            own(Set(o.owned))
            UserDefaults.standard.set(o.owned, forKey: Self.ownedKey)
        }
    }

    // MARK: Games

    /// Asks GOG about one game directly. The owned-games list lags a minute
    /// or two behind a purchase (the studio's MI2 test, 10 Nov 2026); a product's own
    /// details answer for an account as soon as it owns it, and with nothing that
    /// reads before (an empty list, 29 Nov 2026). Each of the game's products is
    /// asked, in the list's order, until one is owned.
    func checkOwnership(of game: Game) async {
        guard connected, held(game) == nil else { return }
        struct Details: Decodable { let title: String? }
        for product in game.gogProducts {
            if let _: Details = try? await get(URL(string: "https://embed.gog.com/account/gameDetails/\(product.id).json")!) {
                own(owned.union([product.id]))
                return
            }
        }
    }

    /// The one rule for "which GOG product does this account hold for this game": the first of
    /// the game's products (Game.gogProducts: the one the list sells, then `gog_also`) that it
    /// owns, a closed one (GOGProduct.closed: nothing of it installs) only when no other is owned
    /// (Sanitarium Enhanced, which brings the Legacy original as its own product). Everything that
    /// asks whether a game is owned, or what to install it from, asks here.
    nonisolated static func held(_ products: [GOGProduct], owned: Set<Int>) -> GOGProduct? {
        let mine = products.filter { owned.contains($0.id) }
        return mine.first { !$0.closed } ?? mine.first
    }
    func held(_ game: Game) -> GOGProduct? { Self.held(game.gogProducts, owned: owned) }

    /// The product a question about this game is asked of: the one held, or, for a game
    /// not owned, the one the list sells (what a purchase would bring).
    func product(of game: Game) -> GOGProduct? { held(game) ?? game.gogProducts.first }

    func owns(_ game: Game) -> Bool { held(game) != nil }

    /// What the account owns, set here alone once it is running: a game whose held product
    /// changed (the other edition bought, or gone) is measured again, since its languages and
    /// size were another product's.
    private func own(_ ids: Set<Int>) {
        let before = owned
        guard ids != before else { return }
        owned = ids
        for game in Catalog.all where game.gogProducts.count > 1 && Self.held(game.gogProducts, owned: before) != held(game) {
            offered[game.id] = nil; downloads[game.id] = nil
        }
    }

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
        guard let from = product(of: game) else { return nil }
        if let known = files[from.id] { return known }
        guard let product = await product(from.id) else { return nil }
        // A game whose usual GOG download is the wrong one (it has its own
        // store_how) never installs from GOG's installers by default: only
        // from what its gog_files names (GOGProduct.closed).
        let p = from.closed ? nil : Self.choose(product, wants: from.files)
        files[from.id] = .some(p)
        return p
    }

    /// GOG's answer about a product, asked once and kept for the run.
    private func product(_ id: Int) async -> Product? {
        if let known = products[id] { return known }
        guard let product: Product = try? await get(Self.productURL(id), auth: connected && !fake) else { return nil }
        products[id] = product
        return product
    }
    @ObservationIgnored private var products: [Int: Product] = [:]

    // MARK: Languages (docs/LANGUAGES.md)

    /// The languages GOG has this game in, where there is a choice (two or
    /// more, English first); empty until GOG has said (measure), and for a
    /// game GOG has in one language or as one copy that holds them all.
    func languages(_ game: Game) -> [GameLanguage] {
        let all = offered[game.id]?.map(\.language) ?? []
        return all.count > 1 ? all : []
    }

    /// The languages GOG's shop lists this game in (its product's own list, which may name
    /// languages the copy we play hasn't: Monkey Island 2's Special Edition), in the table's
    /// order: nil until asked (`list`), and for a game that isn't on GOG.
    func listed(_ game: Game) -> [GameLanguage]? { listings[game.id] }
    private var listings: [String: [GameLanguage]] = [:]

    /// Asks GOG's public product answer which languages it lists the game in, once a run
    /// (asked again next time if GOG doesn't answer). No sign-in needed.
    func list(_ game: Game) async {
        guard listings[game.id] == nil, let from = product(of: game), let answer = await product(from.id) else { return }
        listings[game.id] = GameLanguage.ordered((answer.languages ?? [:]).keys.compactMap { GameLanguage.gog($0)?.code })
    }

    /// Setup's "Game language" (GameLanguage.preferred keeps it), as the screens
    /// watch it: the language a game comes in from GOG where GOG has that game in it, English
    /// where it hasn't, and the one a copy that holds it plays in. Only the setting's own choice writes it.
    var preferred: GameLanguage {
        get { access(keyPath: \.preferred); return GameLanguage.preferred }
        set {
            withMutation(keyPath: \.preferred) { GameLanguage.preferred = newValue }
            for id in offered.keys { Catalog.game(id).map(size) }      // other copies, other sizes
        }
    }

    /// What a game not yet installed comes in from GOG, and how its row says it (the GOG
    /// sheet's label, the game page's button): the one rule, for every install.
    struct Coming: Equatable {
        /// The language it will install in.
        let language: GameLanguage
        /// GOG has it as several copies: the language is a choice for this game.
        let choice: Bool
        /// The preferred language, when it isn't English, none was chosen for this game and
        /// GOG hasn't the game in it: said, so English is never a surprise.
        let lacks: GameLanguage?
    }

    /// The rule: the language chosen for this game where GOG has it; else the preferred
    /// language where GOG has the game in it; else English. `offered` is what GOG has it in,
    /// where there is a choice (`languages`): empty for one copy.
    nonisolated static func coming(offered: [GameLanguage], chosen: GameLanguage?, preferred: GameLanguage) -> Coming {
        if let chosen { return Coming(language: offered.contains(chosen) ? chosen : .english, choice: !offered.isEmpty, lacks: nil) }
        let language = offered.isEmpty ? GameLanguage.english : GameLanguage.first(among: offered, preferred: preferred)
        return Coming(language: language, choice: !offered.isEmpty, lacks: preferred != .english && language != preferred ? preferred : nil)
    }

    /// What this game would come in, once GOG has said which languages it has it in
    /// (measure); nil until then: nothing is claimed that GOG hasn't said.
    func coming(_ game: Game) -> Coming? {
        offered[game.id] == nil ? nil : Self.coming(offered: languages(game), chosen: chosen[game.id], preferred: preferred)
    }

    /// The language this game would install in (`coming`'s rule; English until GOG has answered).
    func language(for game: Game) -> GameLanguage {
        Self.coming(offered: languages(game), chosen: chosen[game.id], preferred: preferred).language
    }

    /// The player's choice for one game: that game's alone, never the preferred language.
    func choose(_ language: GameLanguage, for game: Game) {
        chosen[game.id] = language
        size(game)                             // another copy, another size
    }

    #if DEBUG
    /// `-gog-test`: the choice it made for a game, taken back.
    func forgetChoice(for game: Game) { chosen[game.id] = nil; size(game) }
    #endif

    /// What installing this game from GOG downloads, in bytes: nil until GOG
    /// has said (measure). The one GOG size the app shows (Game.downloadBytes).
    func downloadBytes(_ game: Game) -> Int64? { downloads[game.id] }

    /// Asks GOG what installing this game downloads, the way `install` would
    /// fetch it, in each language GOG has it in: the kept files' compressed bytes
    /// (GOGContent's plans), else the installer's. Kept for the run once GOG has
    /// answered (asked again next time if it hasn't); an install that takes the
    /// other route says its own (`measured`). Asked once at a time: whoever asks
    /// meanwhile waits for the same answer (an install must know the languages).
    func measure(_ game: Game) async {
        guard product(of: game) != nil, offered[game.id] == nil else { return }
        if let running = measuring[game.id] { return await running.value }
        let task = Task { await ask(game) }
        measuring[game.id] = task
        await task.value
        measuring[game.id] = nil
    }

    private func ask(_ game: Game) async {
        // Each language GOG has the game in, and its size: the kept files' plans, one a language;
        // where the build is one language only, GOG's installers, which may still come in several (Myst's do).
        var all: [(language: GameLanguage, bytes: Int64)] = []
        // Asked of the product the account holds (`product(of:)`): another edition has other downloads.
        guard let from = product(of: game) else { return }
        var installers: Product?
        if !from.closed { installers = await product(from.id) }
        func fromInstallers(_ languages: [GameLanguage]) -> [(language: GameLanguage, bytes: Int64)] {
            guard let installers else { return [] }
            return languages.compactMap { l in Self.choose(installers, wants: from.files, language: l).map { (l, $0.bytes) } }
        }
        if GOGContent.suits(game, from), let plans = try? await GOGContent.plans(for: game, from: from), plans[0].download > 0 {
            all = plans.map { ($0.language, $0.download) }
            if plans.count == 1, plans[0].languages.isEmpty, let installers {
                all += fromInstallers(Self.languages(installers, wants: from.files).filter { $0 != .english })
            }
        } else if let installers {
            let languages = Self.languages(installers, wants: from.files)
            all = fromInstallers(languages.isEmpty ? [.english] : languages)
        }
        guard !all.isEmpty, product(of: game) == from else { return }   // GOG hasn't answered, or the answer is another product's: asked again next time
        offered[game.id] = all
        size(game)
    }

    /// The size of the copy that would install: the chosen language's (or the preferred one's, or English's).
    private func size(_ game: Game) {
        let l = language(for: game)
        if let bytes = offered[game.id]?.first(where: { $0.language == l })?.bytes ?? offered[game.id]?.first?.bytes, bytes > 0 { downloads[game.id] = bytes }
    }

    /// The route an install took knows its download exactly: that's the size from now on.
    func measured(_ game: Game, bytes: Int64) { if bytes > 0 { downloads[game.id] = bytes } }

    /// Whether this game can come straight from GOG: nil until asked.
    func installable(_ game: Game) -> Bool? {
        guard let from = product(of: game), let known = files[from.id] else { return nil }
        return known != nil
    }

    /// This game can come straight from GOG: connected, owned, and not known to
    /// lack a file we can open (still unasked counts, so an owned game shows
    /// Install at once; one with no usable file says so when tapped). The game
    /// page's Install from GOG and the GOG upgrade (Upgrades) both ask this.
    func canInstall(_ game: Game) -> Bool { connected && owns(game) && installable(game) != false }

    /// The game's page shows Install from GOG, not the shop's button, for every game the account
    /// owns, even once GOG is known to have no download of it we can open (a tap says so,
    /// `install`'s own words): the shop's button would sell the player a game they own (Marco's
    /// Kyrandia 2 and 3, 23 Dec 2026: Install turned into Buy after a tap).
    func offersInstall(_ game: Game) -> Bool { connected && owns(game) }

    /// GOG's product with its downloads, as much of it as we read.
    struct Product: Decodable {
        struct File: Decodable { let downlink: URL; let size: Int64? }
        struct Installer: Decodable { let os: String; let language: String; let files: [File]; let total_size: Int64? }
        struct Bonus: Decodable { let name: String; let files: [File]; let total_size: Int64?; var type: String? = nil }
        struct Downloads: Decodable { let installers: [Installer]?; let bonus_content: [Bonus]? }
        let downloads: Downloads?
        /// The languages GOG's shop lists the game in, by GOG's code ("de": "Deutsch").
        var languages: [String: String]? = nil
    }

    /// The game list's `gog_files`, in order: "mac", "linux" and "windows"
    /// are GOG's installers (English first), anything else a goodie by its
    /// exact name (Broken Sword's original game, Simon's legacy version).
    /// Absent: Mac, then Linux, then Windows, the first GOG has.
    /// The Mac and Linux installers are one file; a Windows one may be a
    /// setup .exe and .bin parts, all fetched.
    nonisolated static let installers = ["mac", "linux", "windows"]

    /// `language`: the installer in that language where GOG has one, else English, else the first.
    nonisolated static func choose(_ product: Product, wants: [String], language: GameLanguage = .english) -> Pick? {
        let d = product.downloads
        for want in wants.isEmpty ? installers : wants {
            if installers.contains(want) {
                let all = usable(d?.installers ?? [], os: want)
                if let i = all.first(where: { language.among([$0.language]) }) ?? all.first(where: { GameLanguage.english.among([$0.language]) }) ?? all.first {
                    let bytes = i.files.reduce(Int64(0)) { $0 + ($1.size ?? 0) }
                    let name = (want == "mac" ? Downloads.Kind.pkg : want == "linux" ? .linux : .windows).label
                    return Pick(downlink: i.files[0].downlink, bytes: bytes > 0 ? bytes : i.total_size ?? 0, name: name,
                                parts: i.files.dropFirst().map(\.downlink))
                }
            } else if let b = d?.bonus_content?.first(where: { $0.name.caseInsensitiveCompare(want) == .orderedSame }), b.files.count == 1 {
                return Pick(downlink: b.files[0].downlink, bytes: b.files[0].size ?? b.total_size ?? 0, name: b.name)
            }
        }
        return nil
    }

    /// GOG's installers for one system that the importer opens (a Mac or Linux one is one file).
    nonisolated private static func usable(_ all: [Product.Installer], os: String) -> [Product.Installer] {
        all.filter { $0.os == os && !$0.files.isEmpty && (os == "windows" || $0.files.count == 1) }
    }

    /// The languages of the installers `choose` picks among: those of the first
    /// system in `wants` GOG has any for. Empty for one language, and for a goodie
    /// (a named file is what it is).
    nonisolated static func languages(_ product: Product, wants: [String]) -> [GameLanguage] {
        for want in wants.isEmpty ? installers : wants {
            guard installers.contains(want) else {
                if product.downloads?.bonus_content?.contains(where: { $0.name.caseInsensitiveCompare(want) == .orderedSame && $0.files.count == 1 }) == true { return [] }
                continue
            }
            let all = usable(product.downloads?.installers ?? [], os: want)
            guard !all.isEmpty else { continue }
            let found = GameLanguage.ordered(all.compactMap { GameLanguage.gog($0.language)?.code })
            return found.count > 1 && found.contains(.english) ? found : []
        }
        return []
    }

    /// GOG has an installer of this game in this language (GOGContent asks, when its build is in one language only).
    func hasInstaller(_ game: Game, in language: GameLanguage) async -> Bool {
        guard let from = product(of: game), let product = await product(from.id) else { return false }
        return Self.languages(product, wants: from.files).contains(language)
    }

    /// Kinds of file the importer can't open: GOG's link to one of these is never followed.
    /// (Its .pkg, .exe with .bin parts, .sh and .zip all open.)
    nonisolated static func opensHere(_ url: URL) -> Bool {
        !["dmg", "deb", "tar", "gz", "rar", "7z"].contains(url.pathExtension.lowercased())
    }

    enum Outcome { case installed, noFile, failed }

    // MARK: The manual (1.9.0; docs/DESIGN.md, "The game's manual")

    /// GOG's manual of a game, among its goodies (`bonus_content` of type "manuals", one file): the one
    /// whose name says the game's language, else one naming no other language, else the first.
    nonisolated static func manual(_ product: Product, language: GameLanguage = .english) -> Product.Bonus? {
        let all = (product.downloads?.bonus_content ?? []).filter { $0.type?.lowercased() == "manuals" && $0.files.count == 1 }
        func says(_ b: Product.Bonus, _ l: GameLanguage) -> Bool {
            let n = b.name.lowercased()
            return n.contains(l.name.lowercased()) || n.contains(l.scummvm.lowercased())
        }
        let others = GameLanguage.all.filter { $0 != .english }
        return all.first { language != .english && says($0, language) } ?? all.first { b in !others.contains { says(b, $0) } } ?? all.first
    }

    /// Games whose manual is on its way from GOG (`fetchManual`).
    @ObservationIgnored private var fetchingManual: Set<String> = []

    /// A copy on the phone without its manual (one installed before 1.9.0, whose PDFs the trim threw
    /// away, or from an installer without it), owned on GOG where GOG has the manual: fetched quietly
    /// (24 Dec 2026: no offer, no words), as every GOG file is (the Downloader: carried on,
    /// checked, a fresh link when refused), and filed as the game's Manual.pdf (`fileManual`). Nothing
    /// to fetch (not connected, not owned, no manual at GOG) or a failure: nothing is said; it's
    /// asked again next time, except that GOG having none is believed for a week (`noManual`), not
    /// asked at every page open. Whether it's there now.
    func fetchManual(_ game: Game) async -> Bool {
        guard connected, owns(game), !fetchingManual.contains(game.id), !Self.noManual(game.id),
              let from = product(of: game) else { return false }
        fetchingManual.insert(game.id)
        defer { fetchingManual.remove(game.id) }
        guard let product = await product(from.id) else { return false }
        guard let bonus = Self.manual(product, language: language(for: game)), let file = bonus.files.first else {
            Self.markNoManual(game.id)
            return false
        }
        guard let link = await link(file.downlink) else { return false }
        let id = game.id + "~manual"
        guard let got = try? await Downloader.shared.download(fetch(id, file.downlink, link, room: { _ in 0 }), progress: { _, _ in })
        else { AppLog.note("manual: \(game.id) from GOG didn't come; asked again next time"); return false }
        let ok = Self.fileManual(got, into: Paths.game(for: game))
        try? FileManager.default.removeItem(at: got.deletingLastPathComponent())
        AppLog.note("manual: \(game.id) from GOG: \(ok ? "filed" : "no PDF in it")")
        if ok { Manuals.shared.didFile() }
        return ok
    }

    /// "No manual at GOG" for a game, believed this long before GOG is asked again.
    nonisolated static let noManualFor: TimeInterval = 7 * 24 * 3600
    nonisolated static let noManualKey = "gog.noManual."
    /// GOG said it has no manual of this game within the week (`noManualFor`).
    nonisolated static func noManual(_ gameID: String, now: Date = .now) -> Bool {
        guard let at = UserDefaults.standard.object(forKey: noManualKey + gameID) as? Date else { return false }
        return now.timeIntervalSince(at) < noManualFor && at <= now
    }
    nonisolated static func markNoManual(_ gameID: String, now: Date = .now) { UserDefaults.standard.set(now, forKey: noManualKey + gameID) }

    /// A manual as GOG hands it over (a PDF, or a zip holding one: `Trim.manual` picks) filed as
    /// `Manual.pdf` in the game's folder: written beside it first, then put in its place in one step,
    /// so a manual already there stays whole until the new one is. Whether it's there.
    nonisolated static func fileManual(_ file: URL, into folder: URL) -> Bool {
        let fm = FileManager.default, to = folder.appendingPathComponent(Trim.manualName)
        guard fm.fileExists(atPath: folder.path) else { return false }
        let passing = folder.appendingPathComponent(Trim.manualPassing)
        try? fm.removeItem(at: passing)
        defer { try? fm.removeItem(at: passing) }
        if Manual.isPDF(file) {
            guard (try? fm.copyItem(at: file, to: passing)) != nil else { return false }
        } else if let zip = try? ZipArchive(url: file) {
            let files = zip.entries.filter { !$0.isDirectory && !$0.isLink && !$0.name.hasPrefix("__MACOSX") }
            let sizes = Dictionary(files.map { ($0.name, Int64($0.uncompressedSize)) }, uniquingKeysWith: { a, _ in a })
            guard let pick = Trim.manual(in: files.map(\.name), sizes: sizes), let entry = files.first(where: { $0.name == pick }),
                  (try? zip.extract(entry, to: passing)) != nil else { return false }
        } else {
            return false
        }
        do {
            if fm.fileExists(atPath: to.path) { _ = try fm.replaceItemAt(to, withItemAt: passing) } else { try fm.moveItem(at: passing, to: to) }
        } catch { return false }
        Manual.reread(to)
        return true
    }

    /// Downloads and installs a game the player owns, with the same progress as
    /// a free game's download. Every way it can end is said here: a failure,
    /// and `.noFile` (GOG has nothing we can open for it), in one toast, unless
    /// the caller has its own next step (`quietIfNoFile`: GOGGuide falls back to
    /// watching Downloads).
    @discardableResult
    func install(_ game: Game, into library: Library, quietIfNoFile: Bool = false) async -> Outcome {
        guard Installs.shared.stage[game.id] == nil else { return .failed }   // already on its way
        Installs.shared.stage[game.id] = .downloading(0)
        Installer.begin(game.id)       // every way out below ends with Installer.finish (here, or in GOGContent / Installer.download)
        // Every question to GOG on the way is asked until the connection lets it through, for as
        // long as the player hasn't stopped it (Downloader.patiently): a blip is never "GOG has no download".
        return await Downloader.$installing.withValue(game.id) { await installing(game, into: library, quietIfNoFile: quietIfNoFile) }
    }

    private func installing(_ game: Game, into library: Library, quietIfNoFile: Bool) async -> Outcome {
        // The language to ask GOG for: the one chosen for this game, or Setup's preferred one
        // where GOG has the game in it (GOG says which it has: measure). English otherwise.
        if offered[game.id] == nil { await measure(game) }
        // A copy being replaced (an upgrade) keeps the language it's played in, unless another was just chosen.
        if chosen[game.id] == nil, library.isOnDevice(game) { chosen[game.id] = library.language(of: game) }
        let wanted = language(for: game)
        let outcome = await fetch(game, into: library, language: wanted)
        // A copy that isn't English is said, never silent (it may have come unasked: a purchase
        // installs itself in the preferred language): the language it's in, or that it isn't
        // the one asked for (GOG's build hadn't the files).
        if outcome == .installed, wanted != .english {
            let got = library.language(of: game)
            if got == wanted { Toast.say(LanguageWords.ready(game, in: got)) }
            else { Toast.say(LanguageWords.fellBack(game, wanted: wanted, got: got), good: false) }
        }
        if outcome == .noFile, !quietIfNoFile {
            Toast.say("GOG has no download of \(game.shortTitle) that PointyClicky can open. Bring the files instead.", good: false)
        }
        return outcome
    }

    /// The install itself. A split Windows installer's .bin parts come down
    /// first, each into its own Arrived folder ("<game>~part1" …), where the
    /// importer finds them when the setup .exe lands (after a relaunch too, if
    /// only the .exe was still to come: nothing asks for a missing part again).
    private func fetch(_ game: Game, into library: Library, language: GameLanguage) async -> Outcome {
        Installer.expect(InstallOrigin(route: .gog, language: language.code), for: game.id)     // Your version: this copy came from GOG
        #if DEBUG
        if fake { return await fakeInstall(game) }
        #endif
        // Carried on at the next launch if the app ends before this does (Installer.carryOn).
        Installer.record(game.id, Installer.Job(route: .gog, language: language.code))
        // Only the files the game plays, fetched one by one from GOG's content
        // system (GOGContent), when the game list says which and GOG's build has
        // them; otherwise, and for games whose files are a goodie, the installer.
        // All of it from the product the account holds (`product(of:)`), decided once for the install.
        guard let from = product(of: game) else { return Installer.finish(game.id, .quiet) ? .failed : .noFile }
        if GOGContent.suits(game, from) {
            switch await GOGContent.install(game, from: from, into: library, account: self, language: language) {
            case .installed: return .installed
            case .failed: return .failed
            case .unavailable(let why): AppLog.note("GOGContent: \(game.id): \(why); using GOG's installer instead")
            }
        }
        guard var pick = await pick(for: game) else { return Installer.finish(game.id, .quiet) ? .failed : .noFile }
        // Another language's installer, where GOG has one (the pick kept for the run is the English one).
        if language != .english, await hasInstaller(game, in: language), let product = await product(from.id),
           let other = Self.choose(product, wants: from.files, language: language) {
            pick = other
        } else if language != .english {
            Installer.expect(InstallOrigin(route: .gog, language: GameLanguage.english.code), for: game.id)   // GOG has no such installer: English
        }
        // The setup file's link first: GOG's Mac installer for some games is a disk image (.dmg),
        // which can't be opened here, so the next system's installer (Linux, then Windows) is
        // taken instead, in the same language, before anything comes down (Marco's Kyrandia 2
        // and 3, 23 Dec 2026). None left: GOG has no file we can open.
        var mainLink: Link?
        var tried: Set<String> = []
        while true {
            guard let l = await link(pick.downlink) else {
                Installer.finish(game.id, .failed(Installer.InstallError.notHandedOver(game.shortTitle))); return .failed
            }
            if Self.opensHere(l.downlink) { mainLink = l; break }
            tried.insert(pick.name)
            let rest = Self.installers.filter { os in
                !tried.contains((os == "mac" ? Downloads.Kind.pkg : os == "linux" ? .linux : .windows).label)
            }
            guard let product = await product(from.id),
                  let next = Self.choose(product, wants: rest, language: language), !tried.contains(next.name) else {
                files[from.id] = .some(nil)
                return Installer.finish(game.id, .quiet) ? .failed : .noFile
            }
            pick = next
        }
        guard let setupLink = mainLink else { return .failed }
        measured(game, bytes: pick.bytes)
        let bytes = pick.bytes          // the size, fixed for the closures below (pick is a var)
        let factor = Installer.unpackFactor(pick.name == "Mac installer" ? "pkg" : "exe")
        var fetched: Int64 = 0
        /// Room for a file with `before` bytes of the download already here: the rest still to
        /// come, and the unpack's share of the whole.
        func room(after before: Int64) -> @Sendable (Int64) -> Int64 {
            { size in max(0, bytes - before - size) + Int64(Double(bytes) * factor) }
        }
        for (n, part) in pick.parts.enumerated() {
            guard let link = await link(part), Self.opensHere(link.downlink) else {
                Installer.finish(game.id, .failed(Installer.InstallError.notHandedOver(game.shortTitle))); return .failed
            }
            let id = game.id, total = max(pick.bytes, 1), before = fetched
            do {
                // Each part carries on from what was kept of it, and a part that came whole before is handed straight back.
                let file = try await Downloader.shared.download(fetch(Downloader.partID(game.id, n + 1), part, link, room: room(after: before))) { written, _ in
                    Task { @MainActor in Installs.shared.downloading(id, Double(before + written) / Double(total)) }
                }
                fetched += Downloader.size(file)
            } catch {
                Installer.finish(game.id, .failed(error)); return .failed       // Installer.finish decides whether the parts are kept
            }
        }
        // The setup file's bar carries on from the parts (it doesn't start again at nothing);
        // Installer.download ends the install, as every download does.
        await Installer.download(game, fetch: fetch(game.id, pick.downlink, setupLink, room: room(after: fetched)),
                                 expected: pick.bytes, already: fetched, into: library)
        return library.isOnDevice(game) ? .installed : .failed
    }

    /// GOG's answer to a file's authorised link: the real link (signed, good for a day) and
    /// where its checksum file is (an installer's; a goodie's has none).
    struct Link: Decodable { let downlink: URL; let checksum: String? }

    /// The link for one of GOG's files, asked (patiently, during an install) until GOG answers.
    private func link(_ downlink: URL) async -> Link? { try? await get(downlink) }

    /// One of GOG's files as the Downloader fetches it: a fresh link whenever the old one is
    /// refused, and the whole file's md5 from GOG's checksum file where it has one.
    private func fetch(_ id: String, _ downlink: URL, _ link: Link, room: @escaping @Sendable (Int64) -> Int64) async -> Downloader.Fetch {
        var md5: String?
        if let c = link.checksum.flatMap(URL.init(string:)), let xml = try? await Downloader.shared.patiently(Downloader.game(of: id), {
            let (data, response) = try await URLSession.shared.data(from: c)
            return (response as? HTTPURLResponse)?.statusCode == 200 ? String(decoding: data, as: UTF8.self) : ""
        }) {
            md5 = Self.md5(fromChecksum: xml)
        }
        return Downloader.Fetch(id: id, url: link.downlink, renew: { [weak self] in await self?.link(downlink)?.downlink },
                                md5: md5, room: room)
    }

    /// The whole file's md5 in GOG's checksum file (`<file name=… md5="…" chunks=…>`).
    nonisolated static func md5(fromChecksum xml: String) -> String? {
        guard let file = xml.range(of: "<file[^>]*>", options: .regularExpression),
              let attr = xml[file].range(of: "md5=\"[0-9a-fA-F]{32}\"", options: .regularExpression) else { return nil }
        return String(xml[file][attr].dropFirst(5).dropLast()).lowercased()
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
        if let game = Downloader.installing { return try await Downloader.shared.patiently(game) { try await secureLinkOnce(url) } }
        return try await secureLinkOnce(url)
    }

    private func secureLinkOnce(_ url: URL) async throws -> Data {
        guard !fake, let t = try await freshTokens() else { throw signedOut }
        var req = URLRequest(url: url)
        req.timeoutInterval = 30
        req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
        var (data, response) = try await URLSession.shared.data(for: req)
        if (response as? HTTPURLResponse)?.statusCode == 401, let t = try await freshTokens(force: true) {
            req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
            (data, response) = try await URLSession.shared.data(for: req)
        }
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard code == 200 else { throw Downloader.DownloadError.status(code) }
        return data
    }

    /// A GET, signed with the access token (refreshed when it's due, and once
    /// more if GOG says it's stale), decoded.
    private func get<T: Decodable>(_ url: URL, auth: Bool = true) async throws -> T {
        // During an install, asked until the connection lets it through (Downloader.patiently).
        if let game = Downloader.installing { return try await Downloader.shared.patiently(game) { try await once(url, auth: auth) } }
        return try await once(url, auth: auth)
    }

    private func once<T: Decodable>(_ url: URL, auth: Bool) async throws -> T {
        var req = URLRequest(url: url)
        req.timeoutInterval = 30
        if auth {
            guard let t = try await freshTokens() else { throw signedOut }
            req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
        }
        var (data, response) = try await URLSession.shared.data(for: req)
        if auth, (response as? HTTPURLResponse)?.statusCode == 401, let t = try await freshTokens(force: true) {
            req.setValue("Bearer \(t.access)", forHTTPHeaderField: "Authorization")
            (data, response) = try await URLSession.shared.data(for: req)
        }
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard code == 200 else { throw Downloader.DownloadError.status(code) }
        return try JSONDecoder().decode(T.self, from: data)
    }

    /// No tokens to sign with: signed out (or a borrowed reply that's run out), which waiting
    /// won't change; or still signed in with a refresh that didn't get through, which it may.
    private var signedOut: URLError { URLError(tokens == nil || borrowed ? .userAuthenticationRequired : .cannotConnectToHost) }

    private var refreshing: Task<Tokens?, Never>?

    /// The tokens, refreshed a minute before they run out. A refused refresh
    /// token means GOG has signed the player out: disconnect and say so.
    private func freshTokens(force: Bool = false) async throws -> Tokens? {
        guard let t = tokens else { return nil }
        if !force, t.expires > Date().addingTimeInterval(60) { return t }
        if borrowed { return nil }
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
        if borrowed { return }
        if let data = try? JSONEncoder().encode(t) { Self.keychain.write(data) }
    }

    // MARK: The Keychain

    /// One item, this device only, readable after the first unlock (so a
    /// download iOS finishes in the background can still be filed).
    private static let keychain = KeychainItem(service: "app.apexx.pointyclicky.gog", account: "tokens")
}

extension Game {
    /// The game's GOG product id, from the game list's source: the one GOG sells (the shop's
    /// link and price). Ownership and installs ask `gogProducts` through GOGAccount.held.
    var gogID: Int? { if case .shop(_, _, let id) = source { return id }; return freeOnGOG }

    /// Every GOG product that gives this game, in the list's order: the one it sells, with the
    /// game's `gog_files` (and nothing to install where `store_how` says its installers are the
    /// wrong game and no goodie is named), then `gog_also`'s.
    var gogProducts: [GOGProduct] {
        (gogID.map { [GOGProduct(id: $0, files: gogFiles, closed: storeHow != nil && gogFiles.isEmpty)] } ?? []) + gogAlso
    }
}
