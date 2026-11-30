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
                out.append("\(game.id) | \(id) | \(pick.map { "\($0.name)\($0.parts.isEmpty ? "" : " + \($0.parts.count) part(s)"), \(Format.bytes($0.bytes))" } ?? "NONE: nothing we open, falls back")")
            }
            await GOGContentTest.run(&out)
            let text = out.joined(separator: "\n") + "\n"
            try? text.write(to: Paths.documents.appendingPathComponent("gog-test.txt"), atomically: true, encoding: .utf8)
        }
    }
}
#endif
