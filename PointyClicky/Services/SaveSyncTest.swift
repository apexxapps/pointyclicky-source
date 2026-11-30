#if DEBUG
import Foundation

/// `-sync-test`: two pretend devices and a pretend iCloud, in scratch folders,
/// through the cases that matter. Writes Documents/sync-test.txt.
enum SaveSyncTest {
    static func run() {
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

        log.append(failures == 0 ? "ALL PASS" : "\(failures) FAILED")
        try? log.joined(separator: "\n").write(to: Paths.documents.appendingPathComponent("sync-test.txt"), atomically: true, encoding: .utf8)
        try? fm.removeItem(at: base)
    }
}
#endif
