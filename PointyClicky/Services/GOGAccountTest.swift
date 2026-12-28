// Android: the JUnit GOGTest.kt (android/app/src/test/java/app/apexx/pointyclicky/), the offline cases
#if DEBUG
import Foundation

/// `-gog-test`: the GOG account's checks that need no sign-in, written to
/// Documents/gog-test.txt. The redirect's code, the token URLs, a token
/// reply, and for every game in the catalogue the file GOG's public product
/// API would have us install (or none: Windows only).
@MainActor
enum GOGAccountTest {
    static func run() {
        Task {
            var out: [String] = []
            func check(_ ok: Bool, _ what: String) { out.append("\(ok ? "PASS" : "FAIL") \(what)") }

            let good = URL(string: "https://embed.gog.com/on_login_success?origin=client&code=abc123")!
            check(GOGAccount.code(from: good) == "abc123", "code taken from GOG's redirect")
            check(GOGAccount.code(from: URL(string: "https://auth.gog.com/login?code=nope")!) == nil, "no code taken from any other page")
            check(GOGAccount.code(from: URL(string: "https://embed.gog.com/on_login_success?origin=client")!) == nil, "no code when GOG gives none")
            // Downloads carried on (docs/DOWNLOADS.md): GOG's checksum file, a .part's whole pieces, the piece spans.
            let xml = "<file name=\"setup.exe\" available=\"1\" md5=\"AE76899289FF9FD2A1ED439434389464\" chunks=\"2\">\n<chunk id=\"0\" from=\"0\" to=\"9\" method=\"md5\">1b8ef8bf99c35c449dd3b9d05c6083a7</chunk></file>"
            check(GOGAccount.md5(fromChecksum: xml) == "ae76899289ff9fd2a1ed439434389464", "the whole file's md5 from GOG's checksum file")
            check(GOGAccount.md5(fromChecksum: "<html>not found</html>") == nil, "no md5 from a page that isn't one")
            check(GOGContent.whole(35, raw: [10, 20, 30]) == (2, 30) && GOGContent.whole(9, raw: [10, 20]) == (0, 0), "a half-written .part counts only whole pieces")
            let total: Int64 = 3 * Downloader.pieceSize + 5
            check(Downloader.pieceCount(total) == 4 && Downloader.span(3, total: total) == (3 * Downloader.pieceSize, 5), "a file's pieces cover it once, the last one short")
            let login = GOGAccount.loginURL.absoluteString
            check(login.hasPrefix("https://auth.gog.com/auth?client_id=46899977096215655&redirect_uri=https%3A%2F%2Fembed.gog.com%2Fon_login_success%3Forigin%3Dclient&response_type=code&layout=client2"), "login URL")
            let token = GOGAccount.tokenURL(code: "abc123").absoluteString
            check(token.contains("grant_type=authorization_code&code=abc123&redirect_uri=https%3A%2F%2Fembed.gog.com%2Fon_login_success%3Forigin%3Dclient"), "token URL")
            check(GOGAccount.refreshURL("r1").absoluteString.hasSuffix("grant_type=refresh_token&refresh_token=r1"), "refresh URL")
            let reply = #"{"expires_in":3600,"scope":"","token_type":"bearer","access_token":"a","user_id":"4","refresh_token":"r","session_id":"s"}"#
            if let r = try? JSONDecoder().decode(GOGAccount.TokenReply.self, from: Data(reply.utf8)) {
                let t = r.tokens(now: Date(timeIntervalSince1970: 0))
                check(t.access == "a" && t.refresh == "r" && t.expires == Date(timeIntervalSince1970: 3600) && t.userID == "4", "token reply read")
            } else { check(false, "token reply read") }
            check(["setup_game.exe", "setup_game-1.bin", "game.sh", "game.pkg"].allSatisfy { GOGAccount.opensHere(URL(string: "https://cdn.gog.com/x/\($0)?t=1")!) }
                  && !GOGAccount.opensHere(URL(string: "https://cdn.gog.com/x/game.dmg?t=1")!), "GOG's .pkg, .exe, .bin and .sh are followed, a .dmg isn't")

            // The language a game comes in (docs/LANGUAGES.md): Setup's preferred language where GOG
            // has the game in it, English otherwise and said so; a choice for one game is that game's alone.
            let en = GameLanguage.english, de = GameLanguage.of("de")!, fr = GameLanguage.of("fr")!, pl = GameLanguage.of("pl")!
            typealias Coming = GOGAccount.Coming
            func coming(_ offered: [GameLanguage], _ chosen: GameLanguage?, _ preferred: GameLanguage) -> Coming {
                GOGAccount.coming(offered: offered, chosen: chosen, preferred: preferred)
            }
            check(coming([en, de, fr], nil, en) == Coming(language: en, choice: true, lacks: nil), "language: English preferred, a game GOG has in three: English, a choice, nothing to add")
            check(coming([en, de, fr], nil, de) == Coming(language: de, choice: true, lacks: nil), "language: German preferred, GOG has the game in it: German")
            check(coming([en, de, fr], nil, pl) == Coming(language: en, choice: true, lacks: pl), "language: Polish preferred, GOG hasn't the game in it: English, and says Polish is missing")
            check(coming([], nil, de) == Coming(language: en, choice: false, lacks: de), "language: German preferred, a game GOG has as one copy: English, no choice, and says so")
            check(coming([], nil, en) == Coming(language: en, choice: false, lacks: nil), "language: English preferred, one copy: English, plainly")
            check(coming([en, de, fr], fr, de) == Coming(language: fr, choice: true, lacks: nil), "language: French chosen for one game over German preferred: French, nothing claimed missing")
            check(coming([en, de], en, de) == Coming(language: en, choice: true, lacks: nil), "language: English chosen for one game over German preferred: English by choice, not for want of German")
            check(coming([en, de], fr, de) == Coming(language: en, choice: true, lacks: nil), "language: a choice GOG hasn't for the game: English")
            // The preference itself: the device's language until set (English where the table hasn't
            // it: 26 Dec 2026), and set by nothing but itself.
            let device = GameLanguage.device
            check(device(["de-DE"]) == de && device(["fr-CA", "en-GB"]) == fr && device(["cs-CZ"]).code == "cs" && device(["pt-BR"]).code == "br",
                  "language: a device in a language the table has starts the preference there")
            check(device(["en-GB"]) == en && device(["ja-JP", "de-DE"]) == en && device(["pt-PT"]) == en && device(["br-FR"]) == en && device([]) == en,
                  "language: any other device starts it at English (the first language only; Portugal's Portuguese and Breton aren't Brazil's)")
            let defaults = UserDefaults.standard, had = defaults.string(forKey: "gameLanguage"), gog = GOGAccount.shared
            defaults.removeObject(forKey: "gameLanguage")
            let start = device(Locale.preferredLanguages)
            check(GameLanguage.preferred == start && gog.preferred == start, "language: the preferred language starts at the device's (\(start.code))")
            if let game = Catalog.game("samnmax") {
                gog.choose(de, for: game)
                check(GameLanguage.preferred == start && defaults.string(forKey: "gameLanguage") == nil, "language: choosing German for one game leaves the preferred language alone")
                gog.preferred = fr
                check(GameLanguage.preferred == fr && gog.preferred == fr && defaults.string(forKey: "gameLanguage") == "fr", "language: Setup's choice sets it")
                check(gog.language(for: game) == .english, "language: a game GOG hasn't answered for is English, whatever is chosen or preferred")
                check(gog.coming(game) == nil, "language: and its line says nothing until GOG has answered")
                gog.forgetChoice(for: game)
            } else { check(false, "language: samnmax is in the catalogue") }
            if let had { defaults.set(had, forKey: "gameLanguage") } else { defaults.removeObject(forKey: "gameLanguage") }
            // The language a copy here plays in (Library.language): the game's own choice, else the
            // preferred one where the copy holds it, else the copy's own, else English (Steel Sky, 26 Dec 2026).
            func plays(chosen: GameLanguage? = nil, holds: [GameLanguage] = [], preferred: GameLanguage, asked: GameLanguage? = nil, own: GameLanguage? = nil) -> GameLanguage {
                Library.language(chosen: chosen, holds: holds, preferred: preferred, asked: asked, own: own)
            }
            check(plays(holds: [en, de, fr], preferred: de, own: en) == de, "language: Deutsch preferred, a copy that holds it plays in it (Steel Sky)")
            check(plays(chosen: fr, holds: [en, de, fr], preferred: de, own: en) == fr, "language: the game's own choice stands over the preferred language")
            check(plays(holds: [en, fr], preferred: de, own: en) == en && plays(preferred: de, own: fr) == fr && plays(preferred: de) == en,
                  "language: a copy without it plays in its own language, else English")
            check(plays(holds: [en, de], preferred: de, asked: en) == de && plays(preferred: de, asked: en, own: en) == en,
                  "language: the English asked of GOG isn't a choice: a copy that holds the preferred one plays in it")

            // Why a copy here can't be played in the preferred language (LanguageLack), from GOG's answers alone.
            typealias Lack = LanguageLack
            func lack(_ preferred: GameLanguage, playable: Bool = false, onGOG: Bool = true, copies: [GameLanguage]?, listed: [GameLanguage]?) -> Lack? {
                Lack.of(preferred: preferred, playable: playable, onGOG: onGOG, copies: copies, listed: listed)
            }
            check(lack(en, copies: [], listed: [en]) == nil && lack(de, playable: true, copies: [], listed: [en]) == nil,
                  "language: nothing said with English preferred, or a copy that plays the preferred language")
            check(lack(de, onGOG: false, copies: nil, listed: nil) == .notOnGOG, "language: a game not on GOG says so (DreamWeb)")
            check(lack(de, copies: [en, de, fr], listed: [en, de, fr]) == .gogHasCopy, "language: GOG has a German copy of its own (Sam & Max)")
            check(lack(de, copies: [], listed: [en, de, fr]) == .notTheVersionWePlay, "language: GOG lists German, but the one copy we play hasn't it (Monkey Island 2)")
            check(lack(de, copies: [], listed: [en]) == .englishOnlyOnGOG && lack(pl, copies: [], listed: [en, de]) == .notOnGOGInIt,
                  "language: GOG English only (Loom); GOG with others but not Polish")
            check(lack(de, copies: nil, listed: [en, de]) == .copyOnly && lack(de, copies: [], listed: nil) == .copyOnly,
                  "language: until GOG has said both, nothing is claimed of it")

            check(LanguageWords.coming(coming([], nil, de)) == "English · no Deutsch copy" && LanguageWords.coming(coming([en, de], nil, de)) == "Deutsch",
                  "language: a game's line names the language, and the preferred one GOG lacks")

            // The best edition, and so the star, never follows a copy's language (28 Nov 2026):
            // no edition in the game list is told by it, and the same edition in German is the same edition.
            let byLanguage = Catalog.all.filter { $0.versions?.editions.contains { $0.match.keys.contains("language") } == true }.map(\.id)
            check(byLanguage.isEmpty, "perfection: no edition in the game list is told by its language\(byLanguage.isEmpty ? "" : ": " + byLanguage.joined(separator: ", "))")
            func copy(_ extra: String, _ language: String, _ description: String) -> DetectedCopy {
                DetectedCopy(["engine": "scumm", "extra": extra, "platform": "pc", "language": language, "description": description])
            }
            func edition(_ id: String, _ c: DetectedCopy) -> GameEdition? { Catalog.game(id)?.versions?.edition(of: c) }
            // As ScummVM named GOG's copies on 28 Nov 2026 (docs/LANGUAGES.md, Proved).
            check(edition("samnmax", copy("CD", "de", "Sam & Max Hit the Road (CD/German)"))?.best == true
                  && edition("samnmax", copy("CD", "de", "x")) == edition("samnmax", copy("CD", "en", "x")), "perfection: Sam & Max's German CD copy is the best edition, as the English one is")
            check(edition("atlantis", copy("Floppy", "de", "Indiana Jones and the Fate of Atlantis (Floppy/DOS/German)"))?.best == false
                  && edition("atlantis", copy("Floppy", "en", "x"))?.best == false, "perfection: Fate of Atlantis on floppy isn't the best edition, in German or in English")
            check(edition("atlantis", copy("CD", "en", "x"))?.best == true && edition("atlantis", copy("CD", "de", "x"))?.best == true,
                  "perfection: Fate of Atlantis on CD is, in any language")

            await editions(check) { out.append($0) }

            // Every catalogue game against GOG's public product API.
            out.append("")
            out.append("game | gog id | file")
            var cache: [Int: GOGAccount.Product] = [:]
            for game in Catalog.all {
                guard let id = game.gogID else { out.append("\(game.id) | - | not on GOG"); continue }
                if cache[id] == nil, let (data, _) = try? await URLSession.shared.data(from: GOGAccount.productURL(id)) {
                    cache[id] = try? JSONDecoder().decode(GOGAccount.Product.self, from: data)
                }
                guard let product = cache[id] else { out.append("\(game.id) | \(id) | GOG didn't answer"); continue }
                let pick = await GOGAccount.shared.pick(for: game)
                // The goodies the game list names (content/details*.json gog_files), found by name.
                let goodie = ["sword1": "original Broken Sword game (English, Mac)", "simon1": "Legacy version (OSX)",
                              "simon2": "Legacy version (OSX)", "t7g": "Legacy Version (All systems)"][game.id]
                if let goodie {
                    check(GOGAccount.choose(product, wants: [goodie])?.name == goodie, "\(game.id): the goodie \"\(goodie)\" is found")
                }
                // The file is the held product's, where the account holds another than the one on sale.
                let asked = GOGAccount.shared.product(of: game)?.id ?? id
                out.append("\(game.id) | \(asked) | \(pick.map { "\($0.name)\($0.parts.isEmpty ? "" : " + \($0.parts.count) part(s)"), \(Format.bytes($0.bytes))" } ?? "NONE: nothing we open, falls back")")
            }
            await GOGContentTest.run(&out)
            let text = out.joined(separator: "\n") + "\n"
            try? text.write(to: Paths.documents.appendingPathComponent("gog-test.txt"), atomically: true, encoding: .utf8)
        }
    }

    /// A game on GOG as more than one product (`gog_also`; docs/DESIGN.md, "A game as two GOG
    /// products"): owning any is owning the game, and the product held is the one asked. The rule
    /// itself, the list's three, and, launched as an account that holds only the other edition
    /// (`-gog-fake -gog-owns 1207658699,1207658700,1207658999`), what the screens are told.
    private static func editions(_ check: (Bool, String) -> Void, say: (String) -> Void) async {
        let sold = GOGProduct(id: 1, files: ["Legacy version (OSX)"]), old = GOGProduct(id: 2), closed = GOGProduct(id: 3, closed: true)
        func held(_ p: [GOGProduct], _ owned: Set<Int>) -> Int? { GOGAccount.held(p, owned: owned)?.id }
        check(held([sold, old], []) == nil && held([sold, old], [9]) == nil, "editions: owning neither product is not owning the game")
        check(held([sold, old], [2]) == 2, "editions: owning only the second product is owning the game, held as that one")
        check(held([sold, old], [1]) == 1 && held([sold, old], [1, 2]) == 1 && held([old, sold], [1, 2]) == 2, "editions: owning both, the list's first is the one held")
        check(held([], [1]) == nil, "editions: a game with no GOG product is never owned there")
        check(held([closed, old], [2, 3]) == 2 && held([closed, old], [3]) == 3, "editions: a closed product is held only when no other is owned")
        if let simon = Catalog.game("simon1") {
            check(!GOGContent.suits(simon, sold) && GOGContent.suits(simon, old) && !GOGContent.suits(simon, closed),
                  "editions: a product whose game is a goodie stays on the installer route, one with its own game is fetched by its files, a closed one neither")
        }
        let json = #"{"id":"simon1","title":"Simon","source":{"kind":"shop","store":"GOG","url":"https://www.gog.com/game/x","gog":2134529414},"gog_files":["Legacy version (OSX)"],"gog_also":[{"id":1207658699},{"id":7,"gog_files":["windows"]}]}"#
        if let g = try? JSONDecoder().decode(Game.self, from: Data(json.utf8)) {
            check(g.gogProducts == [GOGProduct(id: 2134529414, files: ["Legacy version (OSX)"]), GOGProduct(id: 1207658699), GOGProduct(id: 7, files: ["windows"])],
                  "editions: the list's `gog_also` read, after the product it sells, each with its own gog_files and never the game's")
            let back = (try? JSONEncoder().encode(g)).flatMap { try? JSONDecoder().decode(Game.self, from: $0) }
            check(back?.gogProducts == g.gogProducts, "editions: and kept through the cached game list")
        } else { check(false, "editions: a game with gog_also reads") }
        let bad = #"{"id":"x","title":"X","source":{"kind":"shop","store":"GOG","url":"https://www.gog.com/game/x","gog":5},"gog_also":"nonsense"}"#
        check((try? JSONDecoder().decode(Game.self, from: Data(bad.utf8)))?.gogProducts == [GOGProduct(id: 5)], "editions: a gog_also that doesn't read costs the game nothing")
        // The list as it is: the three delisted originals, and no product named twice.
        let also = ["simon1": [1207658699], "simon2": [1207658700], "t7g": [1207658999]]
        for (id, ids) in also.sorted(by: { $0.key < $1.key }) {
            check(Catalog.game(id)?.gogAlso.map(\.id) == ids, "editions: \(id) also counts GOG's \(ids.map(String.init).joined(separator: ", "))")
        }
        let twice = Catalog.all.filter { Set($0.gogProducts.map(\.id)).count != $0.gogProducts.count }.map(\.id)
        check(twice.isEmpty, "editions: no game names a GOG product twice\(twice.isEmpty ? "" : ": " + twice.joined(separator: ", "))")
        check(Catalog.game("t7g").map { $0.gogProducts.first?.closed == false && $0.gogProducts.last?.closed == false } == true
              && Catalog.game("sword1")?.gogProducts.count == 1, "editions: The 7th Guest's two products both install; a game with one product has one")

        // Sanitarium: Enhanced's own installer is the remake (closed); the package brings the Legacy original.
        if let asylum = Catalog.game("asylum") {
            check(asylum.gogProducts.map(\.id) == [1904413710, 1207658811] && asylum.gogProducts.first?.closed == true && asylum.gogProducts.last?.closed == false
                  && GOGAccount.held(asylum.gogProducts, owned: [1904413710, 1207658811])?.id == 1207658811,
                  "editions: Sanitarium installs only the Legacy original, never Enhanced's remake")
        }

        // As the screens see it, for an account that holds only the other edition.
        let gog = GOGAccount.shared
        let others = Catalog.all.filter { g in gog.held(g).map { $0.id != g.gogID } == true }
        if others.isEmpty {
            say("editions: the account's view not run (launch with -gog-fake -gog-owns 1207658699,1207658700,1207658999)")
        }
        for game in others {
            guard let from = gog.held(game) else { continue }
            check(gog.owns(game) && gog.ownedGames.contains { $0.id == game.id }, "editions: \(game.id) is owned, by \(from.id) alone, and is in Your GOG")
            check(gog.canInstall(game) && gog.offersInstall(game), "editions: \(game.id): the page offers Install from GOG, not the shop")
            _ = await gog.pick(for: game)
            await gog.measure(game)
            check(gog.installable(game) == true && gog.canInstall(game), "editions: \(game.id): GOG has a download of \(from.id) we open, so it can be ticked")
            let bytes = gog.downloadBytes(game) ?? 0
            let plan = try? await GOGContent.plan(for: game, from: from)
            check(bytes > 0 && bytes == plan?.download, "editions: \(game.id): its size is that product's kept files (\(Format.bytes(bytes)))")
            say("editions: \(game.id) from \(from.id): \(Format.bytes(bytes)), languages \(gog.languages(game).map(\.code).joined(separator: " "))")
        }
    }
}
#endif
