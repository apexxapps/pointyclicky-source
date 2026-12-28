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
        if let asylum = Catalog.game("asylum") {
            // Sanitarium (Legacy)'s Windows build, 1.0 SVM, as GOG's public manifests list it (27 Dec 2026):
            // the game under Data/, beside GOG's own ScummVM, which goes.
            let legacy = ["Data/SNTRM.DAT", "Data/RES.000", "Data/res.002", "Data/SCN.006", "Data/vids.cap", "Data/Vids/mov000.smk", "Data/Music/MUS.005",
                          "ScummVM/scummvm.exe", "ScummVM/SDL2.dll", "app/sanitarium.ini", "readme.txt", "manual.pdf"]
            let (k, root) = Trim.kept(legacy, for: asylum)
            check(root == "Data/" && Set(k) == Set(legacy.prefix(7)), "Sanitarium (Legacy) keeps the game under Data/, never GOG's ScummVM")
        }
        if let dott = Catalog.game("tentacle") {
            // GOG's Mac installer: the app bundle, everything ScummVM reads packed in tenta.cle.
            let mac = ["Contents/MacOS/Dott", "Contents/MacOS/libfmod.dylib", "Contents/Info.plist", "Contents/Resources/tenta.cle",
                       "Contents/Resources/Assets.car", "Contents/Resources/controllerdef.txt", "Contents/Resources/goggame-1456922969.info"]
            check(Trim.kept(mac, for: dott).keep == ["Contents/Resources/tenta.cle"], "Day of the Tentacle Remastered keeps tenta.cle alone")
            check(Set(Trim.kept(["TENTACLE.000", "TENTACLE.001", "MONSTER.SOU", "INSTALL.EXE", "readme.txt"], for: dott).keep) == ["TENTACLE.000", "TENTACLE.001", "MONSTER.SOU"],
                  "the CD Day of the Tentacle keeps its three files")
        }
        // The game's manual: the one PDF kept, beside the game as Manual.pdf (Trim.manual).
        check(Trim.manual(in: ["Manual.pdf", "PROTECT.PDF", "readme.pdf"], sizes: ["Manual.pdf": 2_000_000, "PROTECT.PDF": 9_000_000]) == "Manual.pdf",
              "manual: the PDF named as one, never the copy-protection sheet")
        check(Trim.manual(in: ["docs/a.pdf", "docs/b.pdf", "Licence.pdf"], sizes: ["docs/a.pdf": 10, "docs/b.pdf": 20, "Licence.pdf": 99]) == "docs/b.pdf",
              "manual: else the largest PDF, never a licence")
        check(Trim.manual(in: ["readme.pdf", "EULA.pdf", "game.dat"]) == nil, "manual: none among readmes and licences")
        if let lure = Catalog.game("lure") {
            let k = Trim.kept(["Disk1.vga", "Lure.exe", "Manual.pdf", "PROTECT.PDF", "README"], for: lure).keep
            check(k.contains("Manual.pdf") && !k.contains("PROTECT.PDF"), "Lure keeps its manual, not its copy-protection sheet")
            // On disk: a folder's manual under another name lands beside the game as Manual.pdf.
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("manual-trim-test")
            try? FileManager.default.removeItem(at: dir)
            try? FileManager.default.createDirectory(at: dir.appendingPathComponent("Extras"), withIntermediateDirectories: true)
            for (name, bytes) in [("Disk1.vga", 10), ("Extras/Lure_Manual_EN.pdf", 30), ("Extras/readme.pdf", 50)] {
                try? Data(count: bytes).write(to: dir.appendingPathComponent(name))
            }
            // GOG's own name (Monkey Island's depot: manual.pdf), only its case apart, stays.
            let lower = dir.deletingLastPathComponent().appendingPathComponent("manual-trim-case")
            try? FileManager.default.removeItem(at: lower)
            try? FileManager.default.createDirectory(at: lower, withIntermediateDirectories: true)
            for (name, bytes) in [("Disk1.vga", 10), ("manual.pdf", 30)] { try? Data(count: bytes).write(to: lower.appendingPathComponent(name)) }
            Trim.trim(lower, for: lure)
            check(FileManager.default.fileExists(atPath: lower.appendingPathComponent("Manual.pdf").path) && (try? FileManager.default.contentsOfDirectory(atPath: lower.path))?.sorted() == ["Disk1.vga", "Manual.pdf"],
                  "a manual named in another case is kept as Manual.pdf, not lost")
            try? FileManager.default.removeItem(at: lower)
            Trim.trim(dir, for: lure)
            let fm = FileManager.default
            check(fm.fileExists(atPath: dir.appendingPathComponent("Manual.pdf").path) && !fm.fileExists(atPath: dir.appendingPathComponent("Extras/readme.pdf").path),
                  "an import's manual is kept beside the game as Manual.pdf")
            try? fm.removeItem(at: dir)
        }
        // GOG's manual among a product's goodies (GOGAccount.manual), from a stand-in for GOG's answer
        // (api.gog.com/products/<id>?expand=downloads), and filed from a PDF or a zip (fileManual).
        do {
            let json = """
            {"downloads": {"installers": [], "bonus_content": [
              {"name": "soundtrack", "type": "audio", "total_size": 9, "files": [{"downlink": "https://api.gog.com/x/1", "size": 9}]},
              {"name": "manual (French)", "type": "manuals", "total_size": 5, "files": [{"downlink": "https://api.gog.com/x/2", "size": 5}]},
              {"name": "Special Edition manual", "type": "manuals", "total_size": 7, "files": [{"downlink": "https://api.gog.com/x/3", "size": 7}]}]}}
            """
            let product = try? JSONDecoder().decode(GOGAccount.Product.self, from: Data(json.utf8))
            let fr = GameLanguage.all.first { $0.code == "fr" } ?? .english
            check(product.flatMap { GOGAccount.manual($0) }?.name == "Special Edition manual", "GOG's manual: a goodie of type manuals, the English one")
            check(product.flatMap { GOGAccount.manual($0, language: fr) }?.name == "manual (French)", "GOG's manual: the game's language where GOG names it")
            let none = try? JSONDecoder().decode(GOGAccount.Product.self, from: Data(#"{"downloads": {"bonus_content": [{"name": "art", "type": "artworks", "files": []}]}}"#.utf8))
            check(none.flatMap { GOGAccount.manual($0) } == nil, "GOG's manual: none when GOG lists none")

            let fm = FileManager.default, root = fm.temporaryDirectory.appendingPathComponent("manual-gog-test")
            try? fm.removeItem(at: root)
            let game = root.appendingPathComponent("Game")
            try? fm.createDirectory(at: game, withIntermediateDirectories: true)
            let pdf = Data("%PDF-1.4 stand-in".utf8)
            let loose = root.appendingPathComponent("manual-download")
            try? pdf.write(to: loose)
            check(GOGAccount.fileManual(loose, into: game) && (try? Data(contentsOf: game.appendingPathComponent("Manual.pdf"))) == pdf,
                  "GOG's manual as a PDF: filed as Manual.pdf")
            try? Data("%PDF-1.4 an older manual".utf8).write(to: game.appendingPathComponent("Manual.pdf"))   // replaced in one step, below
            // A stored zip by hand: a readme and the manual, in a folder.
            func le16(_ v: Int) -> [UInt8] { [UInt8(v & 0xFF), UInt8(v >> 8 & 0xFF)] }
            func le32(_ v: Int) -> [UInt8] { le16(v & 0xFFFF) + le16(v >> 16) }
            var body: [UInt8] = [], directory: [UInt8] = []
            let members: [(String, [UInt8])] = [("Docs/readme.pdf", Array("%PDF readme, longer than the manual".utf8)), ("Docs/Manual_EN.pdf", Array(pdf))]
            for (name, bytes) in members {
                let n = Array(name.utf8), at = body.count
                body += le32(0x04034b50) + le16(20) + le16(0) + le16(0) + le32(0) + le32(0) + le32(bytes.count) + le32(bytes.count) + le16(n.count) + le16(0) + n + bytes
                directory += le32(0x02014b50) + le16(20) + le16(20) + le16(0) + le16(0) + le32(0) + le32(0) + le32(bytes.count) + le32(bytes.count)
                    + le16(n.count) + le16(0) + le16(0) + le16(0) + le16(0) + le32(0) + le32(at) + n
            }
            let zip = body + directory + le32(0x06054b50) + le16(0) + le16(0) + le16(members.count) + le16(members.count) + le32(directory.count) + le32(body.count) + le16(0)
            let zipped = root.appendingPathComponent("manual-zip")
            try? Data(zip).write(to: zipped)
            check(GOGAccount.fileManual(zipped, into: game) && (try? Data(contentsOf: game.appendingPathComponent("Manual.pdf"))) == pdf
                  && (try? fm.contentsOfDirectory(atPath: game.path)) == ["Manual.pdf"],
                  "GOG's manual in a zip: its manual PDF filed as Manual.pdf over the older one, the readme left, nothing passing")
            try? fm.removeItem(at: root)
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
        check(Installer.installerChoice(macLegacy, language: .of("de")!) == ["deutch/simon_the_sorcerer_2_deDE_classic_19763.pkg"]
              && Installer.installerChoice(macLegacy, language: .of("fr")!) == ["french/simon_the_sorcerer_frFR_classic_19763.pkg"],
              "asked for German or French, it opens that one")
        check(Installer.installerChoice(macLegacy, language: .of("it")!) == ["english/simon_the_sorcerer_enUS_classic_19763.pkg"],
              "asked for a language it hasn't, it opens the English one")
        check(Installer.installerChoice(["setup_simon_the_sorcerer_classic_(19666).exe"]) == ["setup_simon_the_sorcerer_classic_(19666).exe"], "a zip around a setup .exe opens it")
        check(Installer.installerChoice(["setup_x.exe", "setup_x-2.bin", "setup_x-1.bin"]) == ["setup_x.exe", "setup_x-1.bin", "setup_x-2.bin"], "with its .bin parts, in order")
        check(Installer.installerChoice(["GAMEPC", "SIMON.GME", "INSTALL.EXE"]) == nil && Installer.installerChoice(["readme.txt"]) == nil,
              "a zip of a game's own files is unpacked as it is")

        // File names to games (Downloads.guess): content/guess-cases.json, in -sync-test (MatcherTest).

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
        // Larry 6's RESOURCE.AUD, the size that asked an Android phone for 256 MB at once (64 MiB pieces).
        let size: Int64 = 508_000_001, cut = GOGContent.ranges(of: size, at: 1000)
        check(cut.count == 61 && cut.first?.lowerBound == 1000 && cut.last?.upperBound == 1000 + size - 1
              && cut.allSatisfy { $0.count <= 8 << 20 } && zip(cut, cut.dropFirst()).allSatisfy { $0.upperBound + 1 == $1.lowerBound }
              && GOGContent.ranges(of: 0, at: 1000).isEmpty && GOGContent.ranges(of: 8 << 20, at: 0) == [0...(8 << 20) - 1],
              "a generation 1 file's pieces: 8 MiB at most, the whole file once, in order")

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

        languages(check)

        // The plans: what a signed-in install would fetch. Under a game GOG has in several
        // languages, each other language's own plan (docs/LANGUAGES.md's table is this, read off).
        out.append("")
        out.append("game | build | files kept | on the phone | download | languages")
        // Each game from each of its GOG products that suits (the one the list sells, then `gog_also`'s).
        let pairs = Catalog.all.flatMap { g in g.gogProducts.filter { GOGContent.suits(g, $0) }.map { (g, $0) } }
        for (game, product) in pairs {
            let also = product.id != game.gogID
            let row = also ? "\(game.id) (also: \(product.id))" : game.id
            do {
                let p = try await GOGContent.plan(for: game, from: product)
                let from = p.productID == product.id ? "" : " | from \(p.productID) in pack \(product.id) | root \"\(p.root)\""
                out.append("\(row) | gen\(p.generation) \(p.os) | \(p.files.count) | \(Format.bytes(p.bytes)) | \(Format.bytes(p.download)) | \(p.languages.isEmpty ? "one copy" : p.languages.map(\.code).joined(separator: " "))\(from)")
                check(p.language == .english, "\(row): asked for nothing, the plan is English")
                if also { await other(game, product, p, check) { out.append($0) } }
                // Each language on offer has a plan of its own, in that language, that still holds the game.
                let plans = (try? await GOGContent.plans(for: game, from: product)) ?? []
                for q in plans.dropFirst() {
                    out.append("  \(q.language.code) | gen\(q.generation) \(q.os) | \(q.files.count) | \(Format.bytes(q.bytes)) | \(Format.bytes(q.download))")
                    check(q.productID == p.productID && q.os == p.os && q.files != p.files && GOGContent.holdsSignature(q, game),
                          "\(row) in \(q.language.name): its own files from the same build")
                }
                let same = p.languages.filter { l in l != .english && !plans.contains { $0.language == l } }
                if !same.isEmpty { out.append("  \(same.map(\.code).joined(separator: " ")) | the same game files as English: not a choice") }
                // A language the build hasn't: the English plan, to the byte.
                if let missing = GameLanguage.all.first(where: { $0 != .english && !p.languages.contains($0) }), ["monkey", "samnmax", "sky"].contains(game.id) {
                    let q = try? await GOGContent.plan(for: game, from: product, language: missing)
                    check(q?.language == .english && q?.files == p.files, "\(game.id) in \(missing.name), which GOG hasn't: the English plan")
                }
                if p.productID != product.id {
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
                    let paths = Set(p.files.map { $0.path.lowercased() }), pdfs = paths.filter { $0.hasSuffix(".pdf") }
                    check(p.generation == 2 && paths.subtracting(pdfs) == ["monkey1.pak", "audio/musicoriginal.xwb", "audio/sfxoriginal.xwb", "audio/speech.xwb", "audio/speech.info"]
                          && pdfs.count <= 1, "Monkey Island 1: the five files ScummVM opens, and its manual (\(pdfs.sorted().joined(separator: ", ")))")
                }
                if game.id == "monkey2" {
                    check(p.generation == 1 && p.files.count == 6 && p.files.allSatisfy { $0.md5 != nil }, "Monkey Island 2: generation 1, six files, each with its md5")
                }
            } catch {
                out.append("\(row) | \(error.localizedDescription): the installer instead")
                // A second product is in the list because its own build was seen to hold the game.
                if also { check(false, "\(row): a plan from its own build (\(error.localizedDescription))") }
            }
        }
    }

    /// A game's plan from another GOG product than the one the list sells (`gog_also`: Simon the
    /// Sorcerer's delisted original): that product's own build, the game's files and nothing
    /// else, and the requests an install of it would make (shown without a sign-in: only the
    /// secure link's answer needs the account to own it).
    private static func other(_ game: Game, _ product: GOGProduct, _ p: GOGContent.Plan, _ check: (Bool, String) -> Void, say: (String) -> Void) async {
        let row = "\(game.id) (also: \(product.id))"
        let names = Set(p.files.map { $0.path.dropFirst(p.root.count).lowercased() })
        check(p.productID == product.id && product.id != game.gogID, "\(row): the plan is from that product's own build")
        check(GOGContent.holdsSignature(p, game) && game.signatureFiles.allSatisfy { names.contains($0.lowercased()) },
              "\(row): the kept files hold the game (\(game.signatureFiles.joined(separator: ", ")) at the root)")
        let (kept, _) = Trim.kept(p.files.map(\.path), for: game)
        check(Set(kept) == Set(p.files.map(\.path)) && !names.contains { $0.hasSuffix(".exe") || $0.hasPrefix("dosbox") || $0.hasPrefix("goggame-") },
              "\(row): only what the keep list names, none of GOG's own programs")
        check(p.download > 0 && p.bytes >= p.download / 2, "\(row): a size to show (\(Format.bytes(p.download)) to download, \(Format.bytes(p.bytes)) on the phone)")
        let link = GOGContent.secureLinkURL(p.productID, generation: p.generation, os: p.os, timestamp: p.timestamp).absoluteString
        check(p.generation == 2 ? link == "https://content-system.gog.com/products/\(product.id)/secure_link?_version=2&generation=2&path=/"
                                : link == "https://content-system.gog.com/products/\(product.id)/secure_link?_version=2&type=depot&path=/\(p.os)/\(p.timestamp)/",
              "\(row): the secure link is asked of that product")
        say("  asks (signed in) \(link)")
        if let chunk = p.files.first?.chunks.first {
            // GOG's own CDN shape (the fastly case above), with stand-ins where the secure link's answer goes.
            let cdn = GOGContent.Endpoint(name: "shape", format: "{base_url}/token=nva={expires_at}~dirs={dirs}~token={token}{path}",
                                          parameters: ["base_url": "https://gog-cdn-fastly.gog.com", "expires_at": "WHEN", "dirs": "4", "token": "TOKEN",
                                                       "path": "/content-system/v2/store/\(product.id)"], priority: 0, fallbackOnly: false)
            let piece = cdn.url(appending: GOGContent.galaxyPath(chunk.compressedMd5))?.absoluteString ?? ""
            check(piece == "https://gog-cdn-fastly.gog.com/token=nva=WHEN~dirs=4~token=TOKEN/content-system/v2/store/\(product.id)/\(GOGContent.galaxyPath(chunk.compressedMd5))",
                  "\(row): a piece's address forms under that product's store")
            say("  then each piece, as \(piece) (\(p.files[0].path), the first of \(p.files[0].chunks.count))")
        }
        // GOG's installers of it, the other route (where the build's files can't be had).
        if let (data, _) = try? await URLSession.shared.data(from: GOGAccount.productURL(product.id)),
           let answer = try? JSONDecoder().decode(GOGAccount.Product.self, from: data) {
            let pick = GOGAccount.choose(answer, wants: product.files)
            check(pick != nil, "\(row): and GOG has an installer of it we open (\(pick.map { "\($0.name), \(Format.bytes($0.bytes))" } ?? "none"))")
        } else { check(false, "\(row): GOG answered about its installers") }
    }

    /// The language choice's pure pieces: which depots and installers a language picks, English when it's missing.
    private static func languages(_ check: (Bool, String) -> Void) {
        let en = GameLanguage.english, de = GameLanguage.of("de")!, fr = GameLanguage.of("fr")!, pl = GameLanguage.of("pl")!
        check(GameLanguage.gog("de-DE") == de && GameLanguage.gog("German") == de && GameLanguage.gog("en-US") == en && GameLanguage.gog("English") == en
              && GameLanguage.gog("*") == nil && GameLanguage.gog("Neutral") == nil && GameLanguage.gog("jp") == nil, "GOG's words for a language, both generations'")
        check(GameLanguage.of("gb") == en && GameLanguage.of("us") == en && GameLanguage.of("DE") == de && GameLanguage.of("") == nil && GameLanguage.of("xx") == nil,
              "ScummVM's codes; its two Englishes are English")
        // Depots as GOG lists them: Sam & Max's (a copy a language, each twice), Steel Sky's (one copy for all), Inherit the Earth's Mac build.
        let samnmax = [["en-US"], ["de-DE"], ["fr-FR"], ["it-IT"], ["es-ES"], ["en-US"], ["de-DE"], ["fr-FR"], ["it-IT"], ["es-ES"]]
        let sky = [["de-DE", "it-IT", "pt-BR", "en-US", "sv-SE", "fr-FR", "es-ES"], ["*"]]
        let ite = [["en-US"], ["de-DE"], ["de-DE", "en-US"]]
        check(GOGContent.languages(ofDepots: samnmax).map(\.code) == ["en", "de", "fr", "it", "es"], "a copy a language: each is on offer, English first")
        check(GOGContent.languages(ofDepots: sky).isEmpty, "one copy for every language: no choice before the download")
        check(GOGContent.languages(ofDepots: ite).map(\.code) == ["en", "de"], "a depot two languages share doesn't hide the choice")
        check(GOGContent.languages(ofDepots: [["en-US"], ["en-US"]]).isEmpty && GOGContent.languages(ofDepots: [["Neutral"], ["English"]]).isEmpty
              && GOGContent.languages(ofDepots: []).isEmpty, "English only, in either generation's words: no choice")
        check(GOGContent.languages(ofDepots: [["*"], ["en-US"], ["pl-PL"], ["ja-JP"]]).map(\.code) == ["en", "pl"], "a language we don't offer isn't offered")
        func picked(_ depots: [[String]], _ l: GameLanguage) -> [Int] {
            let use = GOGContent.language(l, ofDepots: depots)
            return depots.indices.filter { GOGContent.speaks(depots[$0], use) }
        }
        check(picked(samnmax, de) == [1, 6] && picked(samnmax, en) == [0, 5], "German picks the German depots, English the English")
        check(picked(samnmax, pl) == [0, 5] && GOGContent.language(pl, ofDepots: samnmax) == en, "a language GOG hasn't picks the English depots")
        check(picked(sky, de) == [0, 1] && picked(sky, en) == [0, 1], "one copy for all: the same depots whatever is asked")
        check(picked(ite, de) == [1, 2] && picked(ite, en) == [0, 2], "a shared depot comes with either language")
        check(picked([["*"], ["en-US"], ["pl-PL"]], pl) == [0, 2], "the depot for every language comes with each")

        // Installers, as GOG's product API lists them.
        let json = #"{"downloads":{"installers":[{"os":"windows","language":"en","files":[{"downlink":"https://x/en","size":10}],"total_size":10},{"os":"windows","language":"de","files":[{"downlink":"https://x/de","size":11}],"total_size":11},{"os":"windows","language":"jp","files":[{"downlink":"https://x/jp","size":12}],"total_size":12},{"os":"mac","language":"en","files":[{"downlink":"https://x/mac","size":9}],"total_size":9}],"bonus_content":[{"name":"Legacy version (OSX)","files":[{"downlink":"https://x/legacy","size":5}],"total_size":5}]}}"#
        if let p = try? JSONDecoder().decode(GOGAccount.Product.self, from: Data(json.utf8)) {
            check(GOGAccount.choose(p, wants: ["windows"])?.downlink.absoluteString == "https://x/en", "installers: English when nothing is asked")
            check(GOGAccount.choose(p, wants: ["windows"], language: de)?.downlink.absoluteString == "https://x/de", "installers: the German one when asked")
            check(GOGAccount.choose(p, wants: ["windows"], language: fr)?.downlink.absoluteString == "https://x/en", "installers: English when GOG has none in the language")
            check(GOGAccount.languages(p, wants: ["windows"]).map(\.code) == ["en", "de"], "installers: the languages on offer are the system's that would be fetched")
            check(GOGAccount.languages(p, wants: []).isEmpty && GOGAccount.choose(p, wants: [], language: de)?.downlink.absoluteString == "https://x/mac",
                  "installers: the Mac one comes first and is English only, so no choice")
            check(GOGAccount.languages(p, wants: ["Legacy version (OSX)"]).isEmpty && GOGAccount.choose(p, wants: ["Legacy version (OSX)"], language: de)?.name == "Legacy version (OSX)",
                  "a goodie is what it is: no choice")
        } else { check(false, "installers read") }

        // What a copy can be played in, from ScummVM's answers (Library.identifyCopies).
        let skyCopy = DetectedCopy(["game": "sky", "options": "lang_English (GB) lang_German lang_French lang_English (US) lang_Swedish lang_Italian lang_Portuguese (Brazil) lang_Spanish"])
        check(GameLanguage.playable([skyCopy]) == ["gb", "de", "fr", "sv", "it", "br", "es"], "Steel Sky's one answer lists its languages, in ScummVM's codes, English once")
        let kyra = ["en", "fr", "de"].map { DetectedCopy(["game": "kyra2", "language": $0, "options": "lang_" + GameLanguage.of($0)!.scummvm]) }
        check(GameLanguage.playable(kyra) == ["en", "fr", "de"] && GameLanguage.ordered(GameLanguage.playable(kyra)).map(\.code) == ["en", "de", "fr"], "three answers for one CD, a language each")
        check(GameLanguage.readable("erz\u{84}hlst, drau\u{E1}en, \u{9A}ber") == "erzählst, drau\u{E1}en, Über" && GameLanguage.readable("plain") == "plain",
              "a DOS game's accented letters are read; the rest is left as it came")
        let mi = DetectedCopy(["game": "monkey", "language": "en", "options": "sndNoSpeech lang_English plat_pc"])
        check(GameLanguage.playable([mi]) == ["en"] && GameLanguage.playable([DetectedCopy(["game": "x"])]).isEmpty, "one language, or none said: no choice")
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
