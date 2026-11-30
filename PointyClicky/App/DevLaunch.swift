// Android: app/DevLaunch.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Launch options for development and the screenshot tooling, all in one
/// place (`-tab add`, `-game sky`, `-play monkey2 -resume`, `-sync-test`, …).
/// Empty in release builds (see DevArgs). It does what can be done here and
/// says which screen to open; RootView opens it.
@MainActor
enum DevLaunch {
    struct Jump {
        var tab: AppTab?
        var route: Route?                     // a page onto the shelf's stack
        var game: Game?                       // a game's page
        var play: (game: Game, resume: Bool)?
    }

    static func run(library: Library) -> Jump {
        var jump = Jump()
        if DevArgs.has("-dump-themes") { Theme.dumpAll() }
        if DevArgs.has("-setup") { jump.route = .setup }
        if DevArgs.has("-mt32") { jump.route = .mt32 }     // Setup, open at MT-32 sound
        if DevArgs.has("-licences") { jump.route = .licences }
        // `-attest-check` proves this install to the hint server (no hint is asked, nothing spent).
        if DevArgs.has("-attest-check") { Task { await NudgeAI.checkProof() } }
        #if DEBUG
        // `-sync-test` runs the save sync's cases on scratch folders and writes sync-test.txt.
        if DevArgs.has("-sync-test") { SaveSyncTest.run() }
        // `-matcher-test` (and `-sync-test`) runs the hint matcher's shared cases and writes matcher-test.txt.
        if DevArgs.has("-sync-test") || DevArgs.has("-matcher-test") { MatcherTest.run() }
        // `-mt32-add <path>[|<path>…]` (paths, or inside Documents: files, folders, zips) goes
        // through Setup's Add MT-32 files as if picked in Files; `-mt32-remove control|pcm` empties
        // a box. What was kept goes in mt32-test.txt.
        if let arg = DevArgs.value("-mt32-add") {
            let urls = DevArgs.paths("-mt32-add")
            Task {
                let outcome = await MT32.shared.add(urls)
                let m = MT32.shared
                let kept = (try? FileManager.default.contentsOfDirectory(atPath: MT32.folder.path).sorted()) ?? []
                let line = "\(arg): \(outcome) -> control \(m.control?.name ?? "-") pcm \(m.pcm?.name ?? "-") ready \(m.ready) kept \(kept)\n"
                let out = Paths.documents.appendingPathComponent("mt32-test.txt")
                let old = (try? String(contentsOf: out, encoding: .utf8)) ?? ""
                try? (old + line).write(to: out, atomically: true, encoding: .utf8)
            }
        }
        // `-unlock <code>`: the seven taps and the code, for testing the private collection (a local server).
        // `-mt32-download` then presses MT-32 sound's private-collection button (mt32-test.txt says how it went).
        if let code = DevArgs.value("-unlock") {
            Task {
                let unlocked = await Extras.shared.unlock(code)
                guard DevArgs.has("-mt32-download") else { return }
                try? await Task.sleep(for: .seconds(3))       // long enough to see the button
                let outcome = await MT32.shared.downloadFromPrivateCollection()
                let m = MT32.shared
                let line = "unlock \(unlocked) download: \(outcome) -> control \(m.control?.name ?? "-") pcm \(m.pcm?.name ?? "-") ready \(m.ready)\n"
                let out = Paths.documents.appendingPathComponent("mt32-test.txt")
                try? (((try? String(contentsOf: out, encoding: .utf8)) ?? "") + line).write(to: out, atomically: true, encoding: .utf8)
            }
        }
        if let s = DevArgs.value("-mt32-remove") { MT32.shared.remove(s == "pcm" ? .pcm : .control) }
        // `-mt32-fake -mt32-plant <game>[:mt32]` puts stand-in ROMs (MT32.Fake) in an installed
        // game's folder and forgets what the harvest swept and was told, so this launch's look
        // offers them: the CM-32L pair under other names in a subfolder, or with `:mt32` the
        // MT-32 pair at the top under ScummVM's names (the game then plays its own).
        // `-mt32-keep` presses the offer's keep button once it's up, `-mt32-notnow` its Not now.
        if let arg = DevArgs.value("-mt32-plant") {
            let parts = arg.split(separator: ":").map(String.init)
            if let g = Catalog.game(parts[0]) {
                let mt32 = parts.count > 1 && parts[1] == "mt32"
                let into = mt32 ? Paths.game(for: g) : Paths.game(for: g).appendingPathComponent("Roland")
                try? FileManager.default.createDirectory(at: into, withIntermediateDirectories: true)
                let files: [(MT32.Fake, String)] = mt32 ? [(.mt32Control, "MT32_CONTROL.ROM"), (.mt32PCM, "MT32_PCM.ROM")]
                                                        : [(.cm32lControl, "cm32l ctrl 1.02.bin"), (.cm32lPCM, "cm32l pcm.bin")]
                for (fake, name) in files { try? fake.data.write(to: into.appendingPathComponent(name)) }
                MT32Harvest.forget()
            }
        }
        if DevArgs.has("-mt32-keep") || DevArgs.has("-mt32-notnow") {
            Task {
                for _ in 0..<30 {
                    try? await Task.sleep(for: .seconds(1))
                    guard MT32Harvest.shared.offer != nil else { continue }
                    try? await Task.sleep(for: .seconds(2))       // long enough to see it
                    if DevArgs.has("-mt32-notnow") { MT32Harvest.shared.notNow() } else { await MT32Harvest.shared.keep() }
                    return
                }
            }
        }
        // `-mt32-use` presses Setup's "Use them for every game" once the games' line is up.
        if DevArgs.has("-mt32-use") {
            Task {
                for _ in 0..<30 {
                    try? await Task.sleep(for: .seconds(1))
                    guard MT32Harvest.shared.inGames != nil else { continue }
                    try? await Task.sleep(for: .seconds(3))       // long enough to see it
                    await MT32Harvest.shared.useInGames()
                    return
                }
            }
        }
        // `-gog-test` runs the GOG account's checks that need no sign-in and writes gog-test.txt.
        if DevArgs.has("-gog-test") { GOGAccountTest.run() }
        // `-reset <game>` / `-undo-reset <game>` press those buttons on launch.
        if let g = DevArgs.value("-reset").flatMap(Catalog.game) { library.resetProgress(g) }
        if let g = DevArgs.value("-undo-reset").flatMap(Catalog.game) { library.undoReset(g) }
        // `-fresh-install` presses Setup's Reset to a fresh install.
        if DevArgs.has("-fresh-install") { Task { await library.resetToFreshInstall() } }
        // `-new-game <game>` presses the page's Start a new game and its confirm.
        if let g = DevArgs.value("-new-game").flatMap(Catalog.game) { library.startNewGame(g); jump.play = (g, false) }
        // `-download <game>` presses a free game's Free download.
        if let g = DevArgs.value("-download").flatMap(Catalog.game) { Task { await Installer.download(g, into: library) } }
        // `-stop-after N`: press stop on every install under way after N seconds (Installs.stop).
        if let secs = DevArgs.value("-stop-after").flatMap(Double.init) {
            Task { try? await Task.sleep(for: .seconds(secs)); for id in Installs.shared.stage.keys { Installs.shared.stop(id) } }
        }
        // `-hint-context <game>` writes what the model would see at the very start of a new game.
        if let book = (DevArgs.value("-hint-context").flatMap { HintBook.load(for: $0) }) {
            let m = HintMatcher(book: book, recorder: Recorder(game: book.game, reading: Journal()))
            let out = "=== HINT\n" + NudgeAI.context(m, for: .hint) + "\n=== GUIDE\n" + NudgeAI.context(m, for: .next)
            try? out.write(to: Paths.documents.appendingPathComponent("hint-context.txt"), atomically: true, encoding: .utf8)
        }
        if let price = DevArgs.value("-plus-preview") { Plus.previewPrice = price }
        if DevArgs.has("-home-upgrades") { Upgrades.forgetShownOnHome() }
        // `-bring-back <game>` presses "Bring back your … saves" (and its confirm).
        if let g = DevArgs.value("-bring-back").flatMap(Catalog.game) {
            OldSaves.bringBack(g, current: library.edition(of: g)?.name ?? "newer copy")
            Task { await library.refreshSaves() }
        }
        // `-upgrade <game>` presses the page's upgrade button once the server has answered
        // (the private collection's grant, the GOG library): the upgrade proof, with `-server` local.
        if let g = DevArgs.value("-upgrade").flatMap(Catalog.game) {
            Task {
                for _ in 0..<30 {
                    try? await Task.sleep(for: .seconds(1))
                    if let offer = Upgrades.offer(for: g, in: library) {
                        NSLog("upgrade: %@ offered %@ (saves carry: %d)", g.id, offer.to.id, offer.savesCarry ? 1 : 0)
                        await Upgrades.start(offer, for: g, in: library)
                        NSLog("upgrade: %@ now %@", g.id, library.edition(of: g)?.id ?? "?")
                        return
                    }
                }
                NSLog("upgrade: %@ has no upgrade on offer", g.id)
            }
        }
        // `-detect <folder>` (in Documents): what ScummVM's detection says about each folder
        // in it, as the library keeps it (Your version), into Documents/detect.json.
        if let p = DevArgs.value("-detect") {
            let root = Paths.documents.appendingPathComponent(p)
            Task.detached {
                let dirs = ((try? FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? []).sorted { $0.path < $1.path }
                let found = ScummVMDetection.detect(dirs)
                let out = Dictionary(uniqueKeysWithValues: zip(dirs.map(\.lastPathComponent), found))
                let enc = JSONEncoder(); enc.outputFormatting = [.prettyPrinted, .sortedKeys]
                try? enc.encode(out).write(to: Paths.documents.appendingPathComponent("detect.json"))
            }
        }
        // `-import <path>` checks that file or folder (in Documents, or absolute) and adds
        // every game it recognises, as Check a folder does with everything ticked (the sign-off's way in).
        if let p = DevArgs.value("-import") { jump.tab = .add; Task { await FolderCheck.importAll(p, into: library) } }
        #endif
        if let t = DevArgs.value("-tab").flatMap(AppTab.init(rawValue:)) { jump.tab = t }
        if let p = DevArgs.value("-watch-downloads") { Downloads.shared.grantPath(p) }     // a stand-in Downloads
        jump.game = DevArgs.value("-game").flatMap(Catalog.game)
        if let game = DevArgs.value("-play").flatMap(Catalog.game) { jump.play = (game, DevArgs.has("-resume")) }
        return jump
    }
}
