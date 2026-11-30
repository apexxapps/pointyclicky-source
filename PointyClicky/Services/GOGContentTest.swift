// Android: the JUnit GOGTest.kt (android/app/src/test/java/app/apexx/pointyclicky/), the offline cases
#if DEBUG
import Foundation
import Compression
import CryptoKit

/// `-gog-test`, part two: GOG's content system without a sign-in. The pure
/// pieces (store paths, secure-link URLs, a chunk checked and inflated), a
/// real file reassembled from GOG's public chunks (a dependency's, the only
/// chunks GOG serves without a sign-in) and checked against its md5, and the
/// plans for the games with keep lists, from GOG's public manifests.
enum GOGContentTest {
    static func run(_ out: inout [String]) async {
        func check(_ ok: Bool, _ what: String) { out.append("\(ok ? "PASS" : "FAIL") \(what)") }
        out.append("")
        out.append("GOG content system")

        // The trim's patterns and junk rule.
        check(Trim.matches("Audio/Speech.XWB", "audio/speech.xwb") && !Trim.matches("x/audio/speech.xwb", "audio/speech.xwb"), "keep: any case, from the root")
        check(Trim.matches("a.dat", "*.dat") && !Trim.matches("de/a.dat", "*.dat") && Trim.matches("de/a.dat", "**/*.dat") && Trim.matches("a.dat", "**/*.dat"), "keep: * within a folder, ** across (or none)")
        check(Trim.matches("queen.1c", "queen.1|queen.1c"), "keep: a|b")
        check(Trim.isJunk("__MACOSX/x/._a") && Trim.isJunk("setup.exe") && Trim.isJunk("goggame-1.info") && Trim.isJunk("DOSBOX/dosbox.exe")
              && !Trim.isJunk("Grim/gfupd101.exe") && !Trim.isJunk("game.exe") && !Trim.isJunk("stripped.txt"), "junk, and the programs engines read")
        check(Trim.root(of: ["Simon_data/De/GAMEPC", "Simon_data/GAMEPC"], anchor: "gamepc") == "Simon_data/", "the root is the anchor's shallowest folder")
        if let mi = Catalog.game("monkey") {
            let k = Trim.kept(["Monkey1.pak", "MISE.exe", "audio/Speech.xwb", "audio/SFXNew.xwb", "audio/speech.info", "__redist/x.cab", "goggame-1207666253.info"], for: mi).keep
            check(Set(k) == ["Monkey1.pak", "audio/Speech.xwb", "audio/speech.info"], "Monkey Island SE keeps only what ScummVM opens")
            check(Trim.kept(["MONKEY.000", "MONKEY.001", "Track1.ogg", "setup.exe"], for: mi).keep == ["MONKEY.000", "MONKEY.001", "Track1.ogg"], "the CD Monkey Island isn't held to the SE's list")
        }
        if let dott = Catalog.game("tentacle") {
            // GOG's Mac installer: the app bundle, everything ScummVM reads packed in tenta.cle.
            let mac = ["Contents/MacOS/Dott", "Contents/MacOS/libfmod.dylib", "Contents/Info.plist", "Contents/Resources/tenta.cle",
                       "Contents/Resources/Assets.car", "Contents/Resources/controllerdef.txt", "Contents/Resources/goggame-1456922969.info"]
            check(Trim.kept(mac, for: dott).keep == ["Contents/Resources/tenta.cle"], "Day of the Tentacle Remastered keeps tenta.cle alone")
            check(Set(Trim.kept(["TENTACLE.000", "TENTACLE.001", "MONSTER.SOU", "INSTALL.EXE", "readme.txt"], for: dott).keep) == ["TENTACLE.000", "TENTACLE.001", "MONSTER.SOU"],
                  "the CD Day of the Tentacle keeps its three files")
        }
        // A pack in tenta.cle's layout: the classic game, then art ScummVM never reads. Cut after the game.
        do {
            func le(_ v: Int) -> [UInt8] { (0..<4).map { UInt8(truncatingIfNeeded: v >> (8 * $0)) } }
            let names = Array("classic/en/tentacle.000\0costumes/ben.dxt\0".utf8), data = 36 + 40 + names.count
            var head = Array("KAPL".utf8) + le(1) + le(36) + le(36) + le(76) + le(data) + le(0) + le(40) + [0, 0, 0, 0]
            head += le(0) + le(0) + le(1_500_000) + le(1_500_000) + le(0)                     // classic/en/tentacle.000
            head += le(1_500_000) + le(24) + le(500_000) + le(500_000) + le(0)                // costumes/ben.dxt
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("tenta.cle")
            try? (Data(head + names) + Data(count: 2_000_000)).write(to: url)
            let saved = Trim.Pack.cut(url, layout: .dott)
            let size = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.intValue ?? 0
            check(saved == 500_000 && size == data + 1_500_000 && Trim.Pack.cut(url, layout: .dott) == 0,
                  "tenta.cle is cut after the last entry ScummVM reads, once")
            try? FileManager.default.removeItem(at: url)
        }

        // A zip around installers (Simon's legacy goodies): the English one opens, nothing else does.
        // (Folder entries never reach it: the importer passes files only.)
        let macLegacy = ["english/simon_the_sorcerer_enUS_classic_19763.pkg", "english/simon_the_sorcerer_enUS_classic_19763.pkg.xml",
                         "deutch/simon_the_sorcerer_2_deDE_classic_19763.pkg", "deutch/simon_the_sorcerer_2_deDE_classic_19763.pkg.xml",
                         "french/simon_the_sorcerer_frFR_classic_19763.pkg"]
        check(Installer.installerChoice(macLegacy) == ["english/simon_the_sorcerer_enUS_classic_19763.pkg"], "a zip of Mac installers opens the English one")
        check(Installer.installerChoice(["setup_simon_the_sorcerer_classic_(19666).exe"]) == ["setup_simon_the_sorcerer_classic_(19666).exe"], "a zip around a setup .exe opens it")
        check(Installer.installerChoice(["setup_x.exe", "setup_x-2.bin", "setup_x-1.bin"]) == ["setup_x.exe", "setup_x-1.bin", "setup_x-2.bin"], "with its .bin parts, in order")
        check(Installer.installerChoice(["GAMEPC", "SIMON.GME", "INSTALL.EXE"]) == nil && Installer.installerChoice(["readme.txt"]) == nil,
              "a zip of a game's own files is unpacked as it is")

        // File names to games: sequels decided by their numbers, versions ignored.
        let guesses: [(String, String)] = [
            ("Simon the Sorcerer II (CD Windows).zip", "simon2"), ("Simon the Sorcerer 1 (CD Windows).zip", "simon1"),
            ("simon_the_sorcerer_2_setup.exe", "simon2"), ("setup_monkey_island2_se_2.0.0.10.exe", "monkey2"),
            ("setup_the_secret_of_monkey_islandtm_special_edition_1.0_(18587).exe", "monkey"),
            ("day_of_the_tentacle_remastered_enUS_1_4__b__41078.pkg", "tentacle"), ("Discworld 2 (CD DOS).zip", "dw2"),
            ("Discworld 1 (CD DOS v2).zip", "dw"), ("Broken Sword 2 The Smoking Mirror (CD Windows).zip", "sword2"),
            ("Broken Sword 1 The Shadow of the Templar (CD Windows).zip", "sword1"),
        ]
        for (file, id) in guesses where Catalog.game(id) != nil {
            let got = await Downloads.guess(file)?.id
            check(got == id, "\(file) is \(id)\(got == id ? "" : " (got \(got ?? "nothing"))")")
        }

        check(GOGContent.galaxyPath("7d03a91a301adb15477c7870b84fbdcf") == "7d/03/7d03a91a301adb15477c7870b84fbdcf", "store path aa/bb/hash")
        check(GOGContent.normal("\\audio\\Speech.xwb") == "audio/Speech.xwb" && GOGContent.normal("/monkey2.pak") == "monkey2.pak", "paths: either slash, none leading")
        let fastly = GOGContent.Endpoint(name: "fastly", format: "{base_url}/token=nva={expires_at}~dirs={dirs}~token={token}{path}",
                                         parameters: ["base_url": "https://gog-cdn-fastly.gog.com", "expires_at": "1700000000", "dirs": "4",
                                                      "token": "abc", "path": "/content-system/v2/store/1207666253"],
                                         priority: 1, fallbackOnly: true)
        check(fastly.url(appending: "a8/a8/a8a81f")?.absoluteString
              == "https://gog-cdn-fastly.gog.com/token=nva=1700000000~dirs=4~token=abc/content-system/v2/store/1207666253/a8/a8/a8a81f",
              "chunk URL: the chunk goes inside path, then every hole is filled")
        let reply = #"{"urls":[{"endpoint_name":"fastly","url_format":"{base_url}{path}","parameters":{"base_url":"https://a","path":"/x"},"priority":1,"fallback_only":true},{"endpoint_name":"gcore","url_format":"{base_url}{path}?t={token}","parameters":{"base_url":"https://b","path":"/x","token":7},"priority":10,"fallback_only":false}]}"#
        let eps = GOGContent.endpoints(from: Data(reply.utf8))
        check(eps.map(\.name) == ["gcore", "fastly"] && eps.first?.url(appending: "c")?.absoluteString == "https://b/x/c?t=7",
              "secure link read: best CDN first, numbers filled as text")
        check(GOGContent.secureLinkURL(1207666253, generation: 2, os: "windows", timestamp: "").absoluteString
              == "https://content-system.gog.com/products/1207666253/secure_link?_version=2&generation=2&path=/", "gen 2 secure link")
        check(GOGContent.secureLinkURL(1425039730, generation: 1, os: "windows", timestamp: "32971092").absoluteString
              == "https://content-system.gog.com/products/1425039730/secure_link?_version=2&type=depot&path=/windows/32971092/", "gen 1 secure link")

        // A pack's games, as GOG's catalogue links them.
        let pack = ["_links": ["includesGames": [["href": "https://api.gog.com/v2/games/1207661413?locale=en-US"], ["href": "https://api.gog.com/v2/games/1207661423"]]]]
        check(GOGContent.included(fromGame: pack) == [1207661413, 1207661423] && GOGContent.included(fromGame: ["_links": [:]]).isEmpty,
              "a pack's games read from its links, none for a game")

        // A made-up chunk: zlib with its header, as GOG stores them.
        let plain = Data((0..<200_000).map { UInt8(($0 * 7) % 251) })
        let body = zlib(plain)
        let chunk = GOGContent.Chunk(md5: GOGContent.md5(plain), size: Int64(plain.count), compressedMd5: GOGContent.md5(body), compressedSize: Int64(body.count))
        check((try? GOGContent.open(body, chunk)) == plain, "a chunk checked, inflated, checked again")
        var bad = body; bad[bad.count / 2] ^= 0xFF
        check((try? GOGContent.open(bad, chunk)) == nil, "a damaged chunk is refused")
        let wrong = GOGContent.Chunk(md5: String(repeating: "0", count: 32), size: chunk.size, compressedMd5: chunk.compressedMd5, compressedSize: chunk.compressedSize)
        check((try? GOGContent.open(body, wrong)) == nil, "a chunk that inflates to the wrong thing is refused")

        // A real file from GOG's public chunks, reassembled and checked.
        do {
            let repo = try GOGContent.json(try await get(URL(string: "https://content-system.gog.com/dependencies/repository?generation=2")!))
            let link = URL(string: repo["repository_manifest"] as? String ?? "")!
            let deps = (try GOGContent.json(try await get(link))["depots"] as? [[String: Any]]) ?? []
            let small = deps.sorted { (($0["compressedSize"] as? NSNumber)?.int64Value ?? 0) < (($1["compressedSize"] as? NSNumber)?.int64Value ?? 0) }
            var tried = false
            for d in small.prefix(5) {
                guard let hash = d["manifest"] as? String else { continue }
                let m = try GOGContent.json(try await get(URL(string: "https://gog-cdn-fastly.gog.com/content-system/v2/dependencies/meta/\(GOGContent.galaxyPath(hash))")!))
                guard let file = GOGContent.files(fromDepot: m).filter({ !$0.chunks.isEmpty && $0.md5 != nil }).max(by: { $0.chunks.count < $1.chunks.count }) else { continue }
                let store = GOGContent.Endpoint(name: "open", format: "https://gog-cdn-fastly.gog.com/content-system/v2/dependencies/store{path}",
                                                parameters: [:], priority: 0, fallbackOnly: false)
                var hasher = Insecure.MD5(), bytes = 0
                for c in file.chunks {
                    let raw = try GOGContent.open(try await get(store.url(appending: GOGContent.galaxyPath(c.compressedMd5))!), c)
                    hasher.update(data: raw); bytes += raw.count
                }
                let sum = hasher.finalize().map { String(format: "%02x", $0) }.joined()
                check(sum == file.md5 && Int64(bytes) == file.size,
                      "GOG's own \(file.path) (\(file.chunks.count) chunk(s), \(Format.bytes(file.size))) reassembled, md5 matches")
                tried = true
                break
            }
            if !tried { check(false, "a public file to reassemble") }
        } catch { check(false, "a public file reassembled: \(error.localizedDescription)") }

        // The plans: what a signed-in install would fetch.
        out.append("")
        out.append("game | build | files kept | on the phone | download")
        for game in Catalog.all where GOGContent.suits(game) {
            do {
                let p = try await GOGContent.plan(for: game)
                let from = p.productID == game.gogID ? "" : " | from \(p.productID) in pack \(game.gogID ?? 0) | root \"\(p.root)\""
                out.append("\(game.id) | gen\(p.generation) \(p.os) | \(p.files.count) | \(Format.bytes(p.bytes)) | \(Format.bytes(p.download))\(from)")
                if p.productID != game.gogID {
                    check(GOGContent.names(game, p.productID) || GOGContent.holdsSignature(p, game), "\(game.id): the pack's game chosen is its own")
                }
                if game.id == "sq1sci" {
                    // The 1991 VGA remake sits in vga\ of Space Quest I's own build, beside the AGI original and ScummVM.
                    let names = Set(p.files.map { $0.path.lowercased() })
                    check(p.productID == 1207661413 && p.root.lowercased() == "vga/" && p.files.allSatisfy { $0.path.hasPrefix(p.root) }
                          && names.isSuperset(of: ["vga/resource.map", "vga/sq1rs.bat", "vga/resource.000"]) && !names.contains { $0.hasSuffix(".exe") },
                          "Space Quest I: the VGA remake from vga\\ of SQ1's own build, nothing else")
                }
                if game.id == "monkey" {
                    check(p.generation == 2 && Set(p.files.map { $0.path.lowercased() }) == ["monkey1.pak", "audio/musicoriginal.xwb", "audio/sfxoriginal.xwb", "audio/speech.xwb", "audio/speech.info"],
                          "Monkey Island 1: the five files ScummVM opens, nothing else")
                }
                if game.id == "monkey2" {
                    check(p.generation == 1 && p.files.count == 6 && p.files.allSatisfy { $0.md5 != nil }, "Monkey Island 2: generation 1, six files, each with its md5")
                }
            } catch {
                out.append("\(game.id) | \(error.localizedDescription): the installer instead")
            }
        }
    }

    private static func get(_ url: URL) async throws -> Data {
        let (data, response) = try await URLSession.shared.data(from: url)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw GOGContent.Problem.http((response as? HTTPURLResponse)?.statusCode ?? 0) }
        return data
    }

    /// zlib with its header and Adler-32 trailer (Apple's encoder writes raw deflate).
    private static func zlib(_ d: Data) -> Data {
        let cap = d.count + 1024
        let dst = UnsafeMutablePointer<UInt8>.allocate(capacity: cap)
        defer { dst.deallocate() }
        let n = d.withUnsafeBytes { compression_encode_buffer(dst, cap, $0.bindMemory(to: UInt8.self).baseAddress!, d.count, nil, COMPRESSION_ZLIB) }
        var a: UInt32 = 1, b: UInt32 = 0
        for byte in d { a = (a + UInt32(byte)) % 65521; b = (b + a) % 65521 }
        let adler = (b << 16) | a
        return Data([0x78, 0x9C]) + Data(bytes: dst, count: n) + Data([UInt8(adler >> 24), UInt8((adler >> 16) & 0xFF), UInt8((adler >> 8) & 0xFF), UInt8(adler & 0xFF)])
    }
}
#endif
