// Android: FoldersTest.kt (android/app/src/test/java/app/apexx/pointyclicky/): part 6, "One folder is one game", case for case, and part 7, the list's savesNote; the sync's own parts have no twin (android/DECISIONS.md, Q2)
#if DEBUG
import Foundation
import zlib

/// `-sync-test`: two pretend devices and a pretend iCloud, in scratch folders,
/// through the cases that matter. Writes Documents/sync-test.txt.
enum SaveSyncTest {
    @MainActor static func run() {
        let fm = FileManager.default
        let base = fm.temporaryDirectory.appendingPathComponent("sync-test-\(UUID().uuidString)")
        let a = base.appendingPathComponent("A"), b = base.appendingPathComponent("B"), cloud = base.appendingPathComponent("cloud")
        let trashA = base.appendingPathComponent("trashA"), trashB = base.appendingPathComponent("trashB")
        var ma: [String: String] = [:], mb: [String: String] = [:]
        var log: [String] = [], failures = 0
        func write(_ root: URL, _ path: String, _ text: String, age: TimeInterval) {
            let u = root.appendingPathComponent(path)
            try? fm.createDirectory(at: u.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? text.write(to: u, atomically: true, encoding: .utf8)
            try? fm.setAttributes([.modificationDate: Date.now.addingTimeInterval(-age)], ofItemAtPath: u.path)
        }
        func read(_ root: URL, _ path: String) -> String? { try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8) }
        func check(_ what: String, _ ok: Bool) { log.append("\(ok ? "PASS" : "FAIL") \(what)"); if !ok { failures += 1 } }
        func syncA() -> SaveSync.Report { SaveSync.sync(local: a, cloud: cloud, manifest: &ma, trash: trashA, coordinated: false, gameID: "monkey2") }
        func syncB() -> SaveSync.Report { SaveSync.sync(local: b, cloud: cloud, manifest: &mb, trash: trashB, coordinated: false, gameID: "monkey2") }

        // 1. A saves; B gets it.
        write(a, "Saves/monkey2.s01", "A1", age: 100); write(a, "Journal/j01.json", "jA1", age: 100)
        write(a, "Journal/live.json", "live", age: 100); write(a, "Saves/edition.txt", "ed", age: 100)
        check("A uploads its save and journal", syncA().up == 2)
        _ = syncB()
        check("B receives the save", read(b, "Saves/monkey2.s01") == "A1")
        check("B receives its journal", read(b, "Journal/j01.json") == "jA1")
        check("the live journal and edition stamp stay home", read(b, "Journal/live.json") == nil && read(b, "Saves/edition.txt") == nil)

        // 2. B saves over slot 1; A gets the newer one.
        write(b, "Saves/monkey2.s01", "B1", age: 50)
        _ = syncB(); _ = syncA()
        check("a change on one device reaches the other", read(a, "Saves/monkey2.s01") == "B1")

        // 3. Both save slot 2 without syncing between: both kept.
        write(a, "Saves/monkey2.s02", "A2", age: 40); write(a, "Journal/j02.json", "jA2", age: 40); write(a, "Saves/monkey2-2.png", "pA2", age: 40)
        _ = syncA()
        write(b, "Saves/monkey2.s02", "B2", age: 30); write(b, "Journal/j02.json", "jB2", age: 30); write(b, "Saves/monkey2-2.png", "pB2", age: 30)
        _ = syncB()   // B didn't have slot 2 before, cloud does: B changed, cloud changed, no manifest: conflict
        let movedTo = SaveFiles.keptSlots(for: "monkey2").first { read(b, "Saves/monkey2.s\(String(format: "%02d", $0))") == "A2" }
        check("the newer save keeps slot 2", read(b, "Saves/monkey2.s02") == "B2")
        check("the other is kept in a free slot", movedTo != nil && movedTo != 2)
        check("and its journal went with it", movedTo.map { read(b, String(format: "Journal/j%02d.json", $0)) == "jA2" } ?? false)
        check("and its picture went with it", movedTo.map { read(b, "Saves/monkey2-\($0).png") == "pA2" } ?? false)
        check("the slot keeps the newer save's picture", read(b, "Saves/monkey2-2.png") == "pB2" && read(cloud, "Saves/monkey2-2.png") == "pB2")
        _ = syncB(); _ = syncA()
        check("both copies reach A", read(a, "Saves/monkey2.s02") == "B2" && movedTo.map { read(a, "Saves/monkey2.s\(String(format: "%02d", $0))") == "A2" } ?? false)
        check("with their pictures", read(a, "Saves/monkey2-2.png") == "pB2" && movedTo.map { read(a, "Saves/monkey2-\($0).png") == "pA2" } ?? false)

        // 3b. The local newer this time (A saves slot 3 after B): the older comes down to a free slot, picture and all.
        write(b, "Saves/monkey2.s03", "B3", age: 25); write(b, "Saves/monkey2-3.png", "pB3", age: 25)
        _ = syncB()
        write(a, "Saves/monkey2.s03", "A3", age: 20); write(a, "Saves/monkey2-3.png", "pA3", age: 20)
        _ = syncA()
        let movedA = SaveFiles.keptSlots(for: "monkey2").first { read(a, "Saves/monkey2.s\(String(format: "%02d", $0))") == "B3" }
        check("local newer: it keeps the slot and its picture", read(a, "Saves/monkey2.s03") == "A3" && read(a, "Saves/monkey2-3.png") == "pA3" && read(cloud, "Saves/monkey2-3.png") == "pA3")
        check("local newer: the other's picture comes along", movedA.map { read(a, "Saves/monkey2-\($0).png") == "pB3" } ?? false)

        // 3c. Library's moves (kept copies, healing): the save, its journal and its picture travel together.
        let lib = base.appendingPathComponent("lib")
        write(lib, "Saves/monkey2.s04", "S4", age: 10); write(lib, "Journal/j04.json", "j4", age: 10); write(lib, "Saves/monkey2-4.png", "p4", age: 10)
        write(lib, "Journal/j12.json", "stale", age: 10)
        let copied = SaveFiles.carry(4, to: 11, savePath: "Saves/monkey2.s04", in: lib, gameID: "monkey2", copy: true)
        check("a kept copy has all three", copied && read(lib, "Saves/monkey2.s11") == "S4" && read(lib, "Journal/j11.json") == "j4"
              && read(lib, "Saves/monkey2-11.png") == "p4" && read(lib, "Saves/monkey2.s04") == "S4")
        let moved = SaveFiles.carry(4, to: 12, savePath: "Saves/monkey2.s04", in: lib, gameID: "monkey2", copy: false)
        check("a moved save takes all three", moved && read(lib, "Saves/monkey2.s12") == "S4" && read(lib, "Journal/j12.json") == "j4"
              && read(lib, "Saves/monkey2-12.png") == "p4" && read(lib, "Saves/monkey2.s04") == nil && read(lib, "Saves/monkey2-4.png") == nil)
        check("a missing save moves nothing", !SaveFiles.carry(5, to: 13, savePath: "Saves/monkey2.s05", in: lib, gameID: "monkey2", copy: false))

        // 4. A resets: B's copies go to its trash, not away.
        try? fm.removeItem(at: a.appendingPathComponent("Saves")); try? fm.removeItem(at: a.appendingPathComponent("Journal"))
        let removed = syncA().removed
        check("A's reset clears iCloud", removed > 0 && SaveSync.files(in: cloud).isEmpty)
        let r = syncB()
        check("B moves its copies to the trash", r.trashed > 0 && read(b, "Saves/monkey2.s01") == nil && read(trashB, "Saves/monkey2.s01") == "B1")

        // 5. Slot names across engines.
        check("slots from file names", SaveFiles.slot(ofSavePath: "Saves/sword1.005") == 5 && SaveFiles.slot(ofSavePath: "Saves/SKY-VM.012") == 12 && SaveFiles.slot(ofSavePath: "Saves/dreamweb.d07") == 7
              && SaveFiles.slot(ofSavePath: "Saves/tucker.6") == 6 && SaveFiles.slot(ofSavePath: "Saves/myst-006.mys") == 6)
        check("renaming keeps the engine's digits", SaveFiles.renamed("Saves/SKY-VM.012", slot: 3) == "Saves/SKY-VM.003" && SaveFiles.renamed("Saves/monkey2.s05", slot: 11) == "Saves/monkey2.s11"
              && SaveFiles.renamed("Saves/myst-006.mys", slot: 12) == "Saves/myst-012.mys")

        // 6. One folder is one game (a player's three Kyrandias, 22 Nov 2026: each install replaced
        // the last one's files and the library dropped two of them at the next launch).
        let names = Catalog.all.map { $0.folderName.lowercased() }
        check("the game list is here", !names.isEmpty)
        check("no two games share a folder", Set(names).count == names.count)
        check("a game alone in its short title keeps it", Catalog.game("monkey2")?.folderName == "Monkey Island 2")
        if let k1 = Catalog.game("kyra1"), let k2 = Catalog.game("kyra2"), let k3 = Catalog.game("kyra3"),
           let atlantis = Catalog.game("atlantis"), let indy3 = Catalog.game("indy3") {
            check("games with one short title take their whole titles", k1.folderName == "The Legend of Kyrandia"
                  && k2.folderName == "The Legend of Kyrandia Hand of Fate" && k3.folderName == "The Legend of Kyrandia Book 3 - Malcolm's Revenge"
                  && atlantis.folderName == "Indiana Jones and the Fate of Atlantis" && indy3.folderName.hasPrefix("Indiana Jones and the Last Crusade"))
            check("and are found by the folder they shared", Set(Catalog.sharers(ofFolder: "the legend of kyrandia").map(\.id)) == ["kyra1", "kyra2", "kyra3"]
                  && Catalog.sharers(ofFolder: "Monkey Island 2").isEmpty)
            func separated(_ tag: String, shared: String, sharers: [Game], files: [String]) -> (games: URL, holds: Game?) {
                let games = base.appendingPathComponent(tag), root = games.appendingPathComponent(shared)
                for f in files { write(root, f, f, age: 10) }
                let holds = Installer.detect(in: root.appendingPathComponent(Paths.gameFolder), among: sharers)
                if let holds { Paths.separate(root, holding: holds, sharers: sharers) { games.appendingPathComponent($0.folderName) } }
                return (games, holds)
            }
            // Book 3 was installed last; Book 1 had been played before it, Book 3 since.
            var s = separated("k", shared: "The Legend of Kyrandia", sharers: [k1, k2, k3],
                              files: ["Game/ONETIME.PAK", "Saves/kyra3.001", "Saves/kyra3-1.png", "Saves/kyra1.002", "Saves/kyra1-2.png", "Journal/j01.json", "Saves/edition.txt"])
            check("a shared folder's files say whose it is", s.holds?.id == "kyra3")
            check("the game there moves to its own folder with its saves and journal",
                  read(s.games, "\(k3.folderName)/Game/ONETIME.PAK") != nil && read(s.games, "\(k3.folderName)/Saves/kyra3.001") != nil
                  && read(s.games, "\(k3.folderName)/Saves/kyra3-1.png") != nil && read(s.games, "\(k3.folderName)/Journal/j01.json") != nil
                  && read(s.games, "\(k3.folderName)/Saves/edition.txt") != nil)
            check("another game's saves stay in its own folder, with no Game there",
                  read(s.games, "\(k1.folderName)/Saves/kyra1.002") != nil && read(s.games, "\(k1.folderName)/Saves/kyra1-2.png") != nil
                  && !fm.fileExists(atPath: s.games.appendingPathComponent("\(k1.folderName)/Game").path) && read(s.games, "\(k1.folderName)/Saves/kyra3.001") == nil)
            // Book 1 was played, then Book 2 installed over it and never saved in: the journals are Book 1's.
            s = separated("k2", shared: "The Legend of Kyrandia", sharers: [k1, k2, k3], files: ["Game/FATE.PAK", "Saves/kyra1.001", "Journal/j01.json", "Journal/live.json"])
            check("journals go with the only game that has saves", s.holds?.id == "kyra2" && read(s.games, "\(k2.folderName)/Game/FATE.PAK") != nil
                  && !fm.fileExists(atPath: s.games.appendingPathComponent("\(k2.folderName)/Journal").path)
                  && read(s.games, "\(k1.folderName)/Saves/kyra1.001") != nil && read(s.games, "\(k1.folderName)/Journal/j01.json") != nil)
            // Fate of Atlantis's files under Last Crusade's saves: neither keeps the shared name.
            s = separated("i", shared: "Indiana Jones", sharers: [atlantis, indy3], files: ["Game/ATLANTIS.000", "Saves/indy3.s01", "Journal/j01.json"])
            check("two games leave a name neither keeps", s.holds?.id == "atlantis" && read(s.games, "\(atlantis.folderName)/Game/ATLANTIS.000") != nil
                  && read(s.games, "\(indy3.folderName)/Saves/indy3.s01") != nil && read(s.games, "\(indy3.folderName)/Journal/j01.json") != nil
                  && !fm.fileExists(atPath: s.games.appendingPathComponent("Indiana Jones").path))
            // A save already in the game's own folder is never written over: the one in the shared folder stays there.
            write(base.appendingPathComponent("o"), "\(k2.folderName)/Saves/kyra2.001", "mine", age: 5)
            s = separated("o", shared: "The Legend of Kyrandia", sharers: [k1, k2, k3], files: ["Game/GEMCUT.PAK", "Saves/kyra2.001"])
            check("nothing is written over", read(s.games, "\(k2.folderName)/Saves/kyra2.001") == "mine"
                  && read(s.games, "The Legend of Kyrandia/Saves/kyra2.001") == "Saves/kyra2.001" && read(s.games, "The Legend of Kyrandia/Game/GEMCUT.PAK") != nil)
        } else {
            check("the Kyrandias and Indiana Joneses are in the game list", false)
        }

        // 7. The game list's `savesNote` (a line about how a game saves; Gobliiins: by level): read when there, empty when not.
        let noted = try? JSONDecoder().decode(Game.self, from: Data(#"{"id": "x", "title": "X", "savesNote": "Saves by level."}"#.utf8))
        let plain = try? JSONDecoder().decode(Game.self, from: Data(#"{"id": "x", "title": "X"}"#.utf8))
        check("the list's savesNote is read, and empty without one", noted?.savesNote == "Saves by level." && plain?.savesNote == "")

        // 8. Every key the Type box draws types a character the game can be sent (GameKey): a key
        //    added to the rows alone would be drawn, tapped and dropped.
        check("every Type box key makes a GameKey", !TypeBox.characters.isEmpty && TypeBox.characters.allSatisfy { GameKey($0) != nil })

        // 9. The edition stamp leaves out a cut pack's size (Trim cuts it; the game is the same),
        //    in a stamp written before the cut too; any other file's size still counts.
        check("a pack's cut is not another copy", Edition.packsByName("monkey2.pak 506123456\nmonkey2.000 11135")
              == Edition.packsByName("monkey2.000 11135\nmonkey2.pak 10512345")
              && Edition.packsByName("monkey2.000 11135") != Edition.packsByName("monkey2.000 11136"))

        // 10. A file beside a game's folders goes; every folder (and what's in it) stays.
        let loose = base.appendingPathComponent("loose")
        for path in ["Game/MONKEY.000", "Saves/monkey.s01", "Journal/j01.json", "Game.old/MONKEY.000", "Monkey.zip", ".DS_Store"] { write(loose, path, path, age: 5) }
        let swept = Paths.sweepLoose(loose)
        check("a file beside the game's folders goes, the folders stay", swept == Int64("Monkey.zip".utf8.count + ".DS_Store".utf8.count)
              && !fm.fileExists(atPath: loose.appendingPathComponent("Monkey.zip").path)
              && ["Game/MONKEY.000", "Saves/monkey.s01", "Journal/j01.json", "Game.old/MONKEY.000"].allSatisfy { read(loose, $0) == $0 })

        // 11. Kept slots end at 98, one bound for handing them out and for reading them: a copy
        //     kept in the last kept slot (an autosave's, carrying the engine's "Autosave") is a kept
        //     moment, never taken back into the autosaves' rotation; 99 keeps its name's kind.
        SaveFiles.remember(maxSlot: 120, for: "kept-bound-test")
        let bound = SaveFiles.keptSlots(for: "kept-bound-test")
        UserDefaults.standard.removeObject(forKey: "saveSlots.kept-bound-test")
        check("kept slots end at 98, and the last one's copy is a kept moment", bound.upperBound == SaveFiles.keptTo
              && SaveFiles.kind(slot: bound.upperBound, name: SaveFiles.autoName) == .kept
              && SaveFiles.kind(slot: 99, name: SaveFiles.autoName) == .auto
              && SaveFiles.keptSlots(for: "never-run-test").upperBound == SaveFiles.keptTo)

        // 12. A seam is known by its journal or, when its journal never arrived, by its name.
        let named = SaveSlot(slot: 12, gameID: "x", description: SaveFiles.seamName, date: .now, playTime: 0, progress: 0, thumbnail: nil)
        let own = SaveSlot(slot: 13, gameID: "x", description: SaveFiles.keptName, date: .now, playTime: 0, progress: 0, thumbnail: nil)
        check("a seam is known by its name without its journal", named.isSeam && !own.isSeam && SaveFiles.label(named) == SaveFiles.seamName)

        // 13. Steel Sky's own index of names (SkyIndex): a save the app copies takes its name to
        //     the new slot, a move or a removal frees the old entry, every other entry stays as it was.
        let sky = base.appendingPathComponent("sky"), skySaves = sky.appendingPathComponent(Paths.savesFolder)
        try? fm.createDirectory(at: skySaves, withIntermediateDirectories: true)
        var skyNames = Array(repeating: "", count: SkyIndex.count); skyNames[0] = "Autosave"; skyNames[5] = "Quicksave"; skyNames[12] = "Old seam"
        try? Data(skyNames.flatMap { Array($0.utf8) + [0] }).write(to: skySaves.appendingPathComponent(SkyIndex.file))
        for slot in [1, 6] { try? Data("save \(slot)".utf8).write(to: skySaves.appendingPathComponent(String(format: "SKY-VM.%03d", slot))) }
        let skyCopied = SaveFiles.carry(1, to: 11, savePath: "Saves/SKY-VM.001", in: sky, gameID: "sky", copy: true)
        let skyMoved = SaveFiles.carry(6, to: 12, savePath: "Saves/SKY-VM.006", in: sky, gameID: "sky", copy: false)
        let after = SkyIndex.read(skySaves)
        check("Steel Sky's index names a copy, frees a move's old entry, keeps the rest", skyCopied && skyMoved
              && after.count == SkyIndex.count && after[0] == "Autosave" && after[10] == "Autosave"
              && after[5] == "" && after[11] == "Quicksave" && after[12] == "Old seam"
              && after.enumerated().allSatisfy { [0, 10, 11, 12].contains($0.offset) || $0.element.isEmpty })

        // 14. THE END's record and its iCloud copy (Completion.Store.mergeWithCloud): merged, never
        //     overwritten; a copy that can't be read is left alone; what comes back is merged into the
        //     records as they are by then, so a finish recorded meanwhile stays.
        let day = { (n: Double) in Date(timeIntervalSince1970: 1_800_000_000 + n * 86_400) }
        let rec = { (first: Double, all: [Double], played: TimeInterval?) in Completion.Record(first: day(first), finishes: all.map(day), played: played) }
        let both = Completion.merge(["monkey2": rec(5, [5, 9], nil), "sky": rec(3, [3], 600)],
                                    ["monkey2": rec(2, [2, 9], 1200), "loom": rec(1, [1], nil)])
        check("a merge keeps every game, the earlier first, every finish once, a known time",
              both.count == 3 && both["monkey2"] == rec(2, [2, 5, 9], 1200) && both["sky"] == rec(3, [3], 600) && both["loom"] == rec(1, [1], nil))
        let ends = base.appendingPathComponent("ends"), copy = ends.appendingPathComponent("completions.json")
        let mine = ["monkey2": rec(5, [5], nil)]
        check("no copy in iCloud: this device's is written there", Completion.Store.mergeWithCloud(mine, at: copy, coordinated: false) == nil
              && (try? JSONDecoder().decode([String: Completion.Record].self, from: Data(contentsOf: copy))) == mine)
        write(ends, "completions.json", "{\"loom\": {\"first\"", age: 0)   // half-arrived
        check("a copy that can't be read is left as it is, and nothing adopted", Completion.Store.mergeWithCloud(mine, at: copy, coordinated: false) == nil
              && read(ends, "completions.json") == "{\"loom\": {\"first\"")
        if let data = try? JSONEncoder().encode(["loom": rec(1, [1], nil)]) { try? data.write(to: copy) }
        let back = Completion.Store.mergeWithCloud(mine, at: copy, coordinated: false)
        check("another device's finish comes in, and this one's goes out", back?.keys.sorted() == ["loom", "monkey2"]
              && (try? JSONDecoder().decode([String: Completion.Record].self, from: Data(contentsOf: copy)))?.keys.sorted() == ["loom", "monkey2"])
        let meanwhile = ["monkey2": rec(5, [5], nil), "sky": rec(7, [7], 300)]
        check("adopting what came back keeps a finish recorded meanwhile", back.map { Completion.merge(meanwhile, $0).keys.sorted() } == ["loom", "monkey2", "sky"])

        // Squashed sound (SquashedAudio): the bundle's first four bytes, and Full Throttle's file names.
        let sq = base.appendingPathComponent("squashed")
        write(sq, "comi/RESOURCE/VOXDISK1.BUN", "LB23rest", age: 0); write(sq, "comi2/RESOURCE/VOXDISK1.BUN", "LB83rest", age: 0)
        write(sq, "ft/MONSTER.SOG", "x", age: 0); write(sq, "ft2/MONSTER.SOU", "x", age: 0)
        check("a squashed Curse of Monkey Island is found", SquashedAudio.found(in: sq.appendingPathComponent("comi"), gameID: "comi"))
        check("an original one isn't", !SquashedAudio.found(in: sq.appendingPathComponent("comi2"), gameID: "comi"))
        check("a squashed Full Throttle is found, an original one isn't",
              SquashedAudio.found(in: sq.appendingPathComponent("ft"), gameID: "ft") && !SquashedAudio.found(in: sq.appendingPathComponent("ft2"), gameID: "ft"))

        // 15. A problem report's scrubbing (AppLog, Scrub): nothing the player is, typed or signed in
        //     with leaves the phone; the line around it stays readable. And the ring: its cap, its window.
        let secrets = [Scrub.Secret(text: "guybrush_t", label: "[gog name]"), Scrub.Secret(text: "Simon's iPhone", label: "[device]"),
                       Scrub.Secret(text: "look at poster", label: "[typed]"), Scrub.Secret(text: "go", label: "[typed]")]
        func scrubbed(_ line: String) -> String { Scrub.text(line, secrets: secrets) }
        check("report: an email goes", scrubbed("Reply to player.one+pc@example.co.uk now") == "Reply to [email] now")
        check("report: the GOG name goes, any case", scrubbed("GOG: signed in as Guybrush_T (guybrush_t)") == "GOG: signed in as [gog name] ([gog name])")
        check("report: the device's name goes", scrubbed("sync: Simon's iPhone up 2") == "sync: [device] up 2")
        check("report: typed words go; a word too short to mean anything stays", scrubbed("type box: look at poster, then go") == "type box: [typed], then go")
        check("report: a link keeps its host and path, never its query",
              scrubbed("GET https://cdn.gog.com/secure/kyra3/setup.exe?token=abc&expires=9 failed") == "GET https://cdn.gog.com/secure/kyra3/setup.exe?[…] failed")
        check("report: tokens go (bearer, key=value, a long mixed-case run)",
              scrubbed("Bearer eyJhbGciOi.x y") == "Bearer [token] y"
              && scrubbed("refresh_token=r1x2 ok") == "refresh_token=[…] ok"
              && scrubbed("got aB3dE5fG7hJ9kL1mN3pQ5rS7tU9vW1xY3z here") == "got [token] here")
        check("report: a file name, an md5 and a game's words stay",
              scrubbed("GOGContent: kyra3: setup_the_legend_of_kyrandia_3_german.exe ae76899289ff9fd2a1ed439434389464; using GOG's installer instead")
                == "GOGContent: kyra3: setup_the_legend_of_kyrandia_3_german.exe ae76899289ff9fd2a1ed439434389464; using GOG's installer instead")
        check("report: this phone's folders go",
              scrubbed("Paths: /private/var/mobile/Containers/Data/Application/0F8FAD5B-D9CB-469F-A165-70867728950E/Library/x moved")
                == "Paths: ~/Library/x moved"
              && scrubbed("at /Users/someone/Desktop/f") == "at /Users/[me]/Desktop/f")
        let ring = AppLog(file: base.appendingPathComponent("applog/log.txt")), t0 = Date(timeIntervalSince1970: 1_800_000_000)
        ring.add("old: a day and more ago", now: t0)
        for i in 0..<(AppLog.keep + 20) { ring.add("line: \(i)", now: t0.addingTimeInterval(AppLog.window + 60 + Double(i))) }
        ring.add("type: key 65", now: t0.addingTimeInterval(AppLog.window + 600))
        let kept = ring.current(now: t0.addingTimeInterval(AppLog.window + 700))
        check("report: the ring keeps the newest \(AppLog.keep), none past its window, nothing typed key by key",
              kept.count == AppLog.keep && kept.last?.hasSuffix("line: \(AppLog.keep + 19)") == true
              && !kept.contains { $0.contains("old:") || $0.contains("type:") })
        let again = AppLog(file: base.appendingPathComponent("applog/again.txt"))
        for i in 0..<5 { again.add("hints: room=1", now: t0.addingTimeInterval(Double(i))) }
        let pendingRun = again.current(now: t0.addingTimeInterval(10)).map { String($0.dropFirst(20)) }
        again.add("hints: room=2", now: t0.addingTimeInterval(6))
        let saidRun = again.current(now: t0.addingTimeInterval(10)).map { String($0.dropFirst(20)) }
        check("report: the same line again is counted, not kept, and said once",
              pendingRun == ["hints: room=1", AppLog.repeatsLine(4)] && saidRun == ["hints: room=1", AppLog.repeatsLine(4), "hints: room=2"])
        let reread = AppLog(file: base.appendingPathComponent("applog/log.txt")).current(now: t0.addingTimeInterval(AppLog.window + 700))
        check("report: the ring comes back from disk as it was", reread == kept)
        check("report: what's sent stays under the cap, newest lines kept",
              ProblemReport.sent(lines: (0..<2000).map { "line \($0) " + String(repeating: "x", count: 80) }).utf8.count <= ProblemReport.maxBytes
              && ProblemReport.sent(lines: (0..<2000).map { "line \($0) " }).hasSuffix("line 1999 "))

        // 15b. A report's diagnostics (Diagnostics): MetricKit's crash, hang and exit counts read from
        //      their JSON, the run that ended in play joined to a crash of the same span, the ends kept
        //      (no copy twice, the newest `keep`), and the head always sent whole however long the log.
        let crashJSON = Data("""
        {"timeStampBegin":"2026-12-26 09:00:00 +0000","timeStampEnd":"2026-12-26 10:00:00 +0000",
         "crashDiagnostics":[{"diagnosticMetaData":{"exceptionType":1,"exceptionCode":0,"signal":11,
           "terminationReason":"Namespace SIGNAL, Code 11","appVersion":"1.9.1","appBuildVersion":"412","osVersion":"iPhone OS 26.3"},
           "callStackTree":{"callStackPerThread":true,"callStacks":[
             {"threadAttributed":false,"callStackRootFrames":[{"binaryName":"libsystem_kernel.dylib","offsetIntoBinaryTextSegment":1}]},
             {"threadAttributed":true,"callStackRootFrames":[{"binaryName":"PointyClicky","offsetIntoBinaryTextSegment":4096,
               "subFrames":[{"binaryName":"PointyClicky","offsetIntoBinaryTextSegment":255,"subFrames":[{"binaryName":"libdyld.dylib","offsetIntoBinaryTextSegment":16}]}]}]}]}}],
         "hangDiagnostics":[{"diagnosticMetaData":{"hangDuration":"3.2 sec","osVersion":"iPhone OS 26.3"},
           "callStackTree":{"callStacks":[{"threadAttributed":true,"callStackRootFrames":[{"binaryName":"UIKitCore","offsetIntoBinaryTextSegment":32}]}]}}]}
        """.utf8)
        let marker = LastSession.Marker(game: "kq7", slot: 2, controls: "Direct Touch", began: Date(timeIntervalSince1970: 1_798_277_400), away: nil)
        let crashes = Diagnostics.diagnostics(json: crashJSON, unclean: marker)
        check("report: a crash says its exception, signal, reason, versions and the run in play it ended",
              crashes.count == 2 && crashes[0].lines[0].contains("EXC_BAD_ACCESS code 0") && crashes[0].lines[0].contains("SIGSEGV")
              && crashes[0].lines[0].contains("Namespace SIGNAL, Code 11") && crashes[0].lines[0].contains("app 1.9.1 (412), iPhone OS 26.3")
              && crashes[0].lines[0].contains("while playing kq7 (restoring save 2, Direct Touch)"))
        check("report: a crash's stack is its own thread's, innermost first, library and offset",
              Array(crashes[0].lines.dropFirst()) == ["  0 PointyClicky +0x1000", "  1 PointyClicky +0xff", "  2 libdyld.dylib +0x10"])
        check("report: a hang says how long and where", crashes[1].lines == ["hang of 3.2 sec (iOS's report for 2026-12-26 09:00:00 to 2026-12-26 10:00:00 UTC); iPhone OS 26.3", "  0 UIKitCore +0x20"])
        check("report: a crash far from the run in play doesn't name it",
              !(Diagnostics.diagnostics(json: crashJSON, unclean: .init(game: "kq7", slot: 2, controls: "", began: Date(timeIntervalSince1970: 1_700_000_000)))[0].lines[0].contains("kq7")))
        let exitJSON = Data("""
        {"timeStampBegin":"2026-12-25 00:00:00 +0000","timeStampEnd":"2026-12-26 00:00:00 +0000","applicationExitMetrics":{
          "foregroundExitData":{"cumulativeNormalAppExitCount":4,"cumulativeMemoryResourceLimitExitCount":2,"cumulativeAppWatchdogExitCount":0},
          "backgroundExitData":{"cumulativeMemoryPressureExitCount":1}}}
        """.utf8)
        check("report: iOS's count of how runs ended, only the kinds that happened",
              Diagnostics.exits(json: exitJSON) == ["how runs ended (iOS's count for 2026-12-25 00:00:00 to 2026-12-26 00:00:00 UTC): in front: memory limit 2, normal 4; in the background: memory pressure 1"]
              && Diagnostics.exits(json: Data("{}".utf8)) == nil)
        check("report: a run that ended in play is said with its game, save, controls and where the app was",
              LastSession.ended(marker) == "the last run ended without leaving cleanly while playing kq7 (restoring save 2, Direct Touch); the app was in front; the game began 2026-12-26 09:30:00 UTC"
              && LastSession.ended(.init(game: "monkey2", slot: nil, controls: "Trackpad", began: marker.began, away: marker.began.addingTimeInterval(60))).contains("a new game, Trackpad); the app was away (in the background since 2026-12-26 09:31:00 UTC)"))
        let loadMark = CrashCatch.Marker(game: "kq7", slot: 2, file: "kq7.002", how: .continue, began: marker.began)
        check("crash catch: a load still marked asks, unless the last run ended away or the marker is stale",
              CrashCatch.asks(loadMark, lastRun: marker, now: marker.began.addingTimeInterval(60))
              && CrashCatch.asks(loadMark, lastRun: nil, now: marker.began.addingTimeInterval(60))
              && !CrashCatch.asks(loadMark, lastRun: .init(game: "kq7", slot: 2, controls: "", began: marker.began, away: marker.began.addingTimeInterval(3)), now: marker.began.addingTimeInterval(60))
              && !CrashCatch.asks(loadMark, lastRun: nil, now: marker.began.addingTimeInterval(CrashCatch.fresh + 1)))
        // A load's settle, step by step (held, running time): what each run of quarter-second readings ends at.
        func settles(heldAsItTook: Bool, _ steps: [(Bool, Duration)]) -> Int? {
            var s = CrashCatch.Settling(heldAsItTook: heldAsItTook)
            return steps.firstIndex { s.done(held: $0.0, ran: $0.1) }
        }
        check("crash catch: a load that took clears once held by the player (THE STORY SO FAR at once, a pause later) or run its settle",
              settles(heldAsItTook: false, [(true, .zero), (true, .zero)]) == 0
              && settles(heldAsItTook: false, [(false, .seconds(1)), (true, .zero)]) == 1
              && settles(heldAsItTook: false, [(false, .seconds(2)), (false, CrashCatch.settle)]) == 1)
        check("crash catch: a hold already there as the load took waits for the game to run first",
              settles(heldAsItTook: true, [(true, .zero), (true, .zero), (true, .zero)]) == nil
              && settles(heldAsItTook: true, [(true, .zero), (false, .seconds(1)), (true, .zero)]) == 2)
        // A picture coming in after a load, reading by reading: the reading it settles at (PlaySession.PictureSettle).
        func pictureSettles(_ readings: [Double?]) -> Int? {
            var s = PlaySession.PictureSettle()
            return readings.firstIndex { s.settled($0) }
        }
        check("picture settle: a room fading in from black settles once lit and no brighter (Queen's fade, 29 Dec 2026)",
              pictureSettles([0, 0, 0.05, 0.14, 0.26, 0.31, 0.31]) == 6
              && pictureSettles([0, 0, 0, 0]) == nil)
        check("picture settle: a lit picture settles at its second reading, a moving one too; no picture waits on nothing",
              pictureSettles([0.4, 0.4]) == 1 && pictureSettles([0.4, 0.39]) == 1 && pictureSettles([0.4, 0.405]) == 1
              && pictureSettles([nil]) == 0)
        let runEnds = Diagnostics.Ends(file: base.appendingPathComponent("applog/ends.json"))
        for i in 0..<(Diagnostics.Ends.keep + 3) { runEnds.add(["end \(i)"], at: t0.addingTimeInterval(Double(i))) }
        runEnds.add(["end 10"], at: t0.addingTimeInterval(20))
        runEnds.add(["too old"], at: t0.addingTimeInterval(-Diagnostics.Ends.window - 1))
        let endLines = runEnds.lines(now: t0.addingTimeInterval(30))
        check("report: the ends keep the newest \(Diagnostics.Ends.keep), none twice, none past the window",
              endLines.count == Diagnostics.Ends.keep && endLines.last?.hasSuffix(" end 10") == true && !endLines.contains { $0.contains("too old") })
        let longLog = ProblemReport.sent(lines: (0..<3000).map { "line \($0) " + String(repeating: "x", count: 80) }, ends: endLines)
        check("report: the head and the ends always go whole, the log gets what's left, under the cap",
              longLog.utf8.count <= ProblemReport.maxBytes && longLog.contains("== \(ProblemReport.Section.device) ==\nMemory: ")
              && endLines.allSatisfy { longLog.contains($0) } && longLog.contains("== \(ProblemReport.Section.log) ==") && longLog.hasSuffix("line 2999 " + String(repeating: "x", count: 80)))
        check("report: with no ends known, it says so", ProblemReport.sent(lines: [], ends: []).contains("== \(ProblemReport.Section.ends) ==\n\(ProblemReport.Section.noEnds)"))

        // 16. Direct Touch (DirectTouch) and the trackpad (TrackpadTouch): every gesture of the one
        // grammar, each way, and the guide's one mapping.
        DirectTouchTest.run(check)
        TrackpadTouchTest.run(check)
        // Every game pixel reaches the game as itself, at every size a backend draws a game at
        // (pt::backendPixel): read back by rounding down, as SCI's 640 x 440 does (y * 5 / 11), the
        // first and last rows and columns included (a room's edges are its exits).
        for (native, backend) in [(200, 440), (320, 640), (200, 400), (200, 300), (320, 480), (200, 240), (480, 480)] {
            let back = (0..<native).map { Int(PTScummVM.backendPixel(Int32($0), native: Int32(native), backend: Int32(backend))) * native / backend }
            check("pointer: every game pixel of \(native) reaches the game as itself on a \(backend) screen", back == Array(0..<native))
        }
        HoldActionTest.run(check)
        let words = ControlsGuide.DirectWords(icons: ["g-two": ["g-hold"], "g-hold": ["g-tap", "g-hold"]],
                                              words: [["Tap to act on what's under the pointer.", "Tap a thing to act on it."],
                                                      ["Tap a thing with two fingers", "Hold a thing"], ["Tap with two fingers", "Touch and hold"]],
                                              only: ["Tap to act on what's under the pointer."])
        let looked = words.row(.init(icons: ["g-two"], action: "Look", detail: "Tap a thing with two fingers to look at it."), direct: true)
        let walked = words.row(.init(icons: ["g-tap"], action: "Walk", detail: "Tap a place to walk there."), direct: true)
        check("direct: the guide's mapping swaps the icon and the most particular words",
              looked.icons == ["g-hold"] && looked.detail == "Hold a thing to look at it." && looked.action == "Look")
        check("direct: a row true both ways is left as it is", walked.icons == ["g-tap"] && walked.detail == "Tap a place to walk there.")
        let padLooked = words.row(.init(icons: ["g-two"], action: "Look", detail: "Tap a thing with two fingers to look at it."), direct: false)
        let act = ControlsGuide.Row(icons: ["g-tap"], action: "Act", detail: "Tap to act on what's under the pointer.")
        check("trackpad: the one grammar's swap reads on the trackpad too (hold to look)",
              padLooked.icons == ["g-hold"] && padLooked.detail == "Hold a thing to look at it.")
        check("trackpad: Direct Touch's own words stay Direct Touch's",
              words.row(act, direct: false).detail == act.detail && words.row(act, direct: true).detail == "Tap a thing to act on it.")
        check("controls: the Direct Touch | Trackpad pair, Direct Touch first, both ways",
              ControlsSetting.place(ControlsSetting.direct) == 0 && ControlsSetting.mode(at: 0) == ControlsSetting.direct
              && ControlsSetting.mode(at: ControlsSetting.place(ControlsSetting.trackpad)) == ControlsSetting.trackpad)

        // 17. Manuals: a failed version left for the day (a 404 twice, or a wrong file at once), GOG's
        // "none" believed for a week, the one PDF check, and the reader's pages from a PDF's sheets.
        let mg = "zz-manual-test", day0 = Date(timeIntervalSince1970: 1_800_000_000)
        UserDefaults.standard.removeObject(forKey: Manuals.failedKey + mg)
        Manuals.fail(mg, "0123456789ab", certain: false, today: day0)
        let once = Manuals.failed(mg, "0123456789ab", today: day0)
        Manuals.fail(mg, "0123456789ab", certain: false, today: day0)
        check("manuals: a 404 once is asked again (a refused token), twice is left for the day",
              !once && Manuals.failed(mg, "0123456789ab", today: day0))
        check("manuals: a failed version is asked again tomorrow, and a new version at once",
              !Manuals.failed(mg, "0123456789ab", today: day0.addingTimeInterval(86_400)) && !Manuals.failed(mg, "ba9876543210", today: day0))
        Manuals.fail(mg, "ba9876543210", certain: true, today: day0)
        check("manuals: a file that isn't the one listed is left for the day at once", Manuals.failed(mg, "ba9876543210", today: day0))
        UserDefaults.standard.removeObject(forKey: Manuals.failedKey + mg)
        UserDefaults.standard.removeObject(forKey: GOGAccount.noManualKey + mg)
        GOGAccount.markNoManual(mg, now: day0)
        check("manuals: GOG's none believed for a week, then asked again",
              GOGAccount.noManual(mg, now: day0.addingTimeInterval(6 * 86_400)) && !GOGAccount.noManual(mg, now: day0.addingTimeInterval(8 * 86_400)))
        UserDefaults.standard.removeObject(forKey: GOGAccount.noManualKey + mg)
        let pdfFile = base.appendingPathComponent("is.pdf"), notPDF = base.appendingPathComponent("not.pdf")
        try? Data("%PDF-1.4 x".utf8).write(to: pdfFile); try? Data("%PDx".utf8).write(to: notPDF)
        check("manuals: one PDF check, by its first bytes", Manual.isPDF(pdfFile) && !Manual.isPDF(notPDF) && !Manual.isPDF(base.appendingPathComponent("none.pdf")))
        // The reader's pages from any PDF's sheets (ManualPlan), and the place remembered.
        ManualPlanTest.run(check, gameID: mg)

        // 14. A save cut short (SaveFiles.cutShort): empty, or a gzip stream that stops before its end
        //     or fails its check, is never opened; a whole one, or an uncompressed one, is. A King's
        //     Quest VII autosave was cut at 64 KiB, four of the engine's 16 KiB blocks (28 Dec 2026).
        var bytes = [UInt8](); var seed: UInt32 = 7
        for _ in 0..<300_000 { seed = seed &* 1_103_515_245 &+ 12_345; bytes.append(UInt8(truncatingIfNeeded: seed >> 16) & 0x3f) }
        let gz = gzipped(Data(bytes))
        let cutDir = base.appendingPathComponent("cut"), cutSaves = cutDir.appendingPathComponent(Paths.savesFolder)
        try? fm.createDirectory(at: cutSaves, withIntermediateDirectories: true)
        func put(_ slot: Int, _ data: Data, age: TimeInterval) -> URL {
            let u = cutSaves.appendingPathComponent(String(format: "kq7.%03d", slot))
            try? data.write(to: u); try? fm.setAttributes([.modificationDate: Date.now.addingTimeInterval(-age)], ofItemAtPath: u.path)
            return u
        }
        var badCRC = gz; badCRC[badCRC.count - 6] ^= 0xff
        check("cut short: a whole save is whole", gz.count > 65_536 && !SaveFiles.cutShort(gz))
        check("cut short: one cut at 64 KiB, or missing its last bytes, is cut short",
              SaveFiles.cutShort(gz.prefix(65_536)) && SaveFiles.cutShort(gz.prefix(gz.count - 4)) && SaveFiles.cutShort(gz.prefix(12)))
        check("cut short: a wrong check is cut short", SaveFiles.cutShort(badCRC))
        check("cut short: an empty file is, an uncompressed save never is", SaveFiles.cutShort(Data()) && !SaveFiles.cutShort(Data("SCUMM save".utf8)))
        let whole1 = put(1, gz, age: 300), cut2 = put(2, gz.prefix(65_536), age: 100)
        let cutFiles = SaveFiles.files(gameID: "kq7", in: cutSaves)
        func slot(_ n: Int, age: TimeInterval) -> SaveSlot {
            SaveSlot(slot: n, gameID: "kq7", description: SaveFiles.autoName, date: .now.addingTimeInterval(-age), playTime: 0, progress: 0, thumbnail: nil)
        }
        let newestFirst = [slot(2, age: 100), slot(5, age: 200), slot(1, age: 300)]    // slot 5's file not there yet
        check("cut short: Continue passes it over for the newest that opens, by when each was written",
              SaveFiles.openable(newestFirst, files: cutFiles).map(\.slot) == [5, 1])
        check("cut short: judged by the file", SaveFiles.cutShort(cut2) && !SaveFiles.cutShort(whole1))
        _ = put(2, gz, age: 50)
        check("cut short: a whole save written over it is judged again", !SaveFiles.cutShort(cut2))
        check("cut short: an engine's unfinished file (.tmp) is no save and never travels",
              { _ = put(3, gz, age: 10); try? fm.moveItem(at: cutSaves.appendingPathComponent("kq7.003"), to: cutSaves.appendingPathComponent("kq7.003.tmp"))
                return SaveFiles.files(gameID: "kq7", in: cutSaves)[3] == nil && SaveSync.files(in: cutDir)["Saves/kq7.003.tmp"] == nil }())
        let empty4 = put(4, Data(), age: 10), plain6 = put(6, Data(repeating: 0x41, count: 200_000), age: 10)
        check("cut short: by the file, an empty one is, an uncompressed one never is (its first bytes decide)",
              SaveFiles.cutShort(empty4) && !SaveFiles.cutShort(plain6))
        check("cut short: the shelves' judgement, a game's slots cut short",
              SaveFiles.cutShortSlots(SaveFiles.files(gameID: "kq7", in: cutSaves)) == [4])
        // A save cut short never travels, and its slot is left alone on both sides: not taken for a
        // removal here (which would take iCloud's whole copy away), never copied over either side.
        let cloudCut = base.appendingPathComponent("cloud-cut"), cloudSaves = cloudCut.appendingPathComponent(Paths.savesFolder)
        try? fm.createDirectory(at: cloudSaves, withIntermediateDirectories: true)
        try? fm.copyItem(at: whole1, to: cloudSaves.appendingPathComponent("kq7.001"))
        var cutManifest = SaveSync.files(in: cloudCut)                  // slot 1 synced whole, last time
        let synced1 = cutManifest["Saves/kq7.001"]
        _ = put(1, gz.prefix(65_536), age: 5)                           // then cut short here
        let cutReport = SaveSync.sync(local: cutDir, cloud: cloudCut, manifest: &cutManifest,
                                      trash: base.appendingPathComponent("trash-cut"), coordinated: false, gameID: "kq7")
        let hereCut = SaveSync.files(in: cutDir)
        check("cut short: never travels, and its slot is left alone on both sides",
              hereCut["Saves/kq7.001"] == nil && hereCut["Saves/kq7.004"] == nil && cutReport.removed == 0
              && (try? Data(contentsOf: cloudSaves.appendingPathComponent("kq7.001"))) == gz
              && (try? Data(contentsOf: cutSaves.appendingPathComponent("kq7.001"))) == gz.prefix(65_536)
              && cutManifest["Saves/kq7.001"] == synced1
              && !fm.fileExists(atPath: cloudSaves.appendingPathComponent("kq7.004").path))

        log.append(failures == 0 ? "ALL PASS" : "\(failures) FAILED")
        try? log.joined(separator: "\n").write(to: Paths.documents.appendingPathComponent("sync-test.txt"), atomically: true, encoding: .utf8)
        try? fm.removeItem(at: base)
    }

    /// `data` as one gzip member, as ScummVM writes a compressed save.
    private static func gzipped(_ data: Data) -> Data {
        var z = z_stream()
        guard deflateInit2_(&z, Z_DEFAULT_COMPRESSION, Z_DEFLATED, 16 + MAX_WBITS, 8, Z_DEFAULT_STRATEGY, zlibVersion(), Int32(MemoryLayout<z_stream>.size)) == Z_OK else { return Data() }
        defer { deflateEnd(&z) }
        var input = [UInt8](data), out = Data(), chunk = [UInt8](repeating: 0, count: 1 << 16)
        input.withUnsafeMutableBufferPointer { i in
            z.next_in = i.baseAddress; z.avail_in = uInt(i.count)
            var r = Z_OK
            while r == Z_OK {
                chunk.withUnsafeMutableBufferPointer { o in
                    z.next_out = o.baseAddress; z.avail_out = uInt(o.count)
                    r = deflate(&z, Z_FINISH)
                    out.append(o.baseAddress!, count: o.count - Int(z.avail_out))
                }
            }
        }
        return out
    }
}
#endif
