// Android: (no file of its own: a DEBUG lab on the Mac's simulator only)
#if DEBUG
import Foundation
import UIKit

/// The walkthrough lab (`-play <id> -wtlab`, debug builds only): the app as a
/// thin, obedient executor for `tools/wt` on the Mac, which holds all the
/// logic. The Mac appends commands, one JSON object per line, to
/// Documents/wtlab/inbox.jsonl; the lab runs each new one in order and appends
/// its answer to outbox.jsonl with the same `n`. Nothing here decides
/// anything, so changing how walkthroughs are proved never needs a rebuild.
///
///   {"n":1,"op":"state"}                         everything the engine knows
///   {"n":2,"op":"act","verb":9,"a":811,"b":0}    a sentence, as a click queues it
///   {"n":3,"op":"verb","id":101}                 a verb or dialogue choice
///   {"n":4,"op":"room","room":30}                jump, as the debugger does
///   {"n":5,"op":"setBit","i":513,"v":1}          also setVar, setState, setOwner, give
///   {"n":6,"op":"quiet","timeout":20}            wait until the game takes input
///   {"n":7,"op":"save","slot":60,"name":"x"}     also load
///   {"n":8,"op":"skip"} {"op":"click","x":23,"y":64} {"op":"shot","name":"a"}
///   {"op":"actors"}  every character, any room · {"op":"string","n":30} a runtime string
@MainActor
final class WalkLab {
    private let vm = PTScummVM.shared
    private let engine: ScummVMEngine
    private let dir = Paths.documents.appendingPathComponent("wtlab")
    private var inbox: URL { dir.appendingPathComponent("inbox.jsonl") }
    private var outbox: URL { dir.appendingPathComponent("outbox.jsonl") }
    private var last = 0

    init(engine: ScummVMEngine) { self.engine = engine }

    func run() {
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        // A fresh session answers from 1 again; the Mac starts a new inbox with each launch.
        try? FileManager.default.removeItem(at: outbox)
        FileManager.default.createFile(atPath: outbox.path, contents: nil)
        AppLog.note("wtlab: ready in %@", dir.path)
        Task {
            while true {
                for command in pending() {
                    let n = command["n"] as? Int ?? 0
                    var answer = await perform(command)
                    answer["n"] = n
                    reply(answer)
                    last = n
                }
                try? await Task.sleep(for: .milliseconds(150))
            }
        }
    }

    private func pending() -> [[String: Any]] {
        guard let text = try? String(contentsOf: inbox, encoding: .utf8) else { return [] }
        return text.split(separator: "\n").compactMap { line in
            (try? JSONSerialization.jsonObject(with: Data(line.utf8))) as? [String: Any]
        }.filter { ($0["n"] as? Int ?? 0) > last }.sorted { ($0["n"] as? Int ?? 0) < ($1["n"] as? Int ?? 0) }
    }

    private func reply(_ d: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: d, options: [.sortedKeys]),
              let h = try? FileHandle(forWritingTo: outbox) else { return }
        h.seekToEndOfFile(); h.write(data); h.write(Data("\n".utf8)); try? h.close()
    }

    private func int(_ c: [String: Any], _ k: String) -> Int32 { Int32(c[k] as? Int ?? 0) }

    private func perform(_ c: [String: Any]) async -> [String: Any] {
        switch c["op"] as? String ?? "" {
        case "ping": return ["ok": true, "game": engine.game.id]
        case "state": return await state()
        case "quiet": return await quiet(timeout: c["timeout"] as? Double ?? 20)
        case "act": vm.act(int(c, "verb"), objectA: int(c, "a"), objectB: int(c, "b")); return ["ok": true]
        case "verb": vm.pressVerb(int(c, "id")); return ["ok": true]
        case "room": vm.gotoRoom(int(c, "room")); return ["ok": true]
        case "setVar": vm.setVar(int(c, "i"), value: int(c, "v")); return ["ok": true]
        case "setBit": vm.setBit(int(c, "i"), value: int(c, "v")); return ["ok": true]
        case "setState": vm.setObject(int(c, "obj"), state: int(c, "v")); return ["ok": true]
        case "setOwner": vm.setObject(int(c, "obj"), owner: int(c, "v")); return ["ok": true]
        case "give": vm.giveObject(int(c, "obj"), fromRoom: int(c, "room")); return ["ok": true]
        case "skip": engine.skip(); return ["ok": true]
        case "click": engine.click(.left, at: CGPoint(x: c["x"] as? Double ?? 0, y: c["y"] as? Double ?? 0)); return ["ok": true]
        case "rclick": engine.click(.right, at: CGPoint(x: c["x"] as? Double ?? 0, y: c["y"] as? Double ?? 0)); return ["ok": true]
        case "dclick":   // what a double tap sends in Discworld: two clicks 150 ms apart
            let p = CGPoint(x: c["x"] as? Double ?? 0, y: c["y"] as? Double ?? 0)
            engine.hover(at: p); engine.click(.left, at: p)
            try? await Task.sleep(for: .milliseconds(150)); engine.click(.left, at: p)
            return ["ok": true]
        case "hover": engine.hover(at: CGPoint(x: c["x"] as? Double ?? 0, y: c["y"] as? Double ?? 0)); return ["ok": true]
        case "canSave": return ["ok": await engine.canSaveNow()]
        case "actors":   // every character in any room: where, what costume, walking or not
            let json = await withCheckedContinuation { c in vm.captureActors { c.resume(returning: $0) } }
            let list = json.flatMap { try? JSONSerialization.jsonObject(with: Data($0.utf8)) } ?? []
            return ["ok": json != nil, "actors": list]
        case "string":   // a string resource the game builds while it runs (an answer, a name)
            let n = int(c, "n")
            let bytes = await withCheckedContinuation { k in vm.captureString(n) { k.resume(returning: $0.map { [UInt8]($0) } ?? []) } }
            let text = String(decoding: bytes.prefix { $0 != 0 }, as: UTF8.self)
            return ["ok": !bytes.isEmpty, "text": text, "bytes": bytes.map(Int.init)]
        case "save":
            return ["ok": await engine.save(slot: Int(int(c, "slot")), name: c["name"] as? String ?? "wtlab") != nil]
        case "load":
            return ["ok": await engine.load(slot: Int(int(c, "slot")))]
        case "shot":
            let name = (c["name"] as? String ?? "shot").replacingOccurrences(of: "/", with: "-")
            guard let png = await engine.screenshot()?.pngData() else { return ["ok": false] }
            let url = dir.appendingPathComponent("\(name).png")
            try? png.write(to: url)
            return ["ok": true, "path": url.path]
        default:
            return ["ok": false, "error": "unknown op"]
        }
    }

    /// Everything the engine can say, in one answer.
    private func state() async -> [String: Any] {
        // One frame for all of it (the app's own read), then the sentence queue.
        guard let s = await withCheckedContinuation({ c in vm.captureFullState(30) { c.resume(returning: $0) } }) else {
            return ["ok": false, "error": "no state"]
        }
        let raw = s.rawVars ?? []
        let (bits, states, owners) = (s.bits, s.objectStates, s.owners)
        let pending = await withCheckedContinuation { c in vm.sentencesPending { c.resume(returning: Int($0)) } }
        let awards = s.stringBytes.map { [UInt8]($0) } ?? []
        return [
            "ok": true,
            "room": Int(s.room), "roomName": s.roomName,
            "inventory": s.inventory, "inventoryIds": s.inventoryIds.map(\.intValue),
            "objects": s.objects.map { o -> [String: Any] in
                var d: [String: Any] = ["id": Int(o.id), "name": o.name, "state": Int(o.state), "actor": o.isActor]
                if !o.rect.isNull { d["rect"] = [Int(o.rect.minX), Int(o.rect.minY), Int(o.rect.width), Int(o.rect.height)] }
                return d
            },
            "text": s.recentText, "sentence": s.sentence, "verbs": s.verbs, "cutscene": s.inCutscene,
            "vars": s.vars.mapValues(\.intValue),
            "raw": raw.map(\.intValue),
            // Bits as a string of 0s and 1s; object states and owners as plain numbers.
            "bits": String((bits.map { [UInt8]($0) } ?? []).map { $0 == 0 ? "0" : "1" }),
            "states": (states.map { [UInt8]($0) } ?? []).map { Int($0) },
            "owners": (owners.map { [UInt8]($0) } ?? []).map { Int($0) },
            "awards": awards.map { Int($0) },      // string 30 (Atlantis's Indy Quotient awards): q<id> evidence
            "pending": pending,
        ]
    }

    /// Waits for the sentence queue to drain, nobody to be talking, the cursor
    /// to be the player's again and no cutscene. `why` says what was in the way.
    private func quiet(timeout: Double) async -> [String: Any] {
        let t0 = Date()
        var why = ""
        while Date().timeIntervalSince(t0) < timeout {
            try? await Task.sleep(for: .milliseconds(400))
            guard let s = await withCheckedContinuation({ c in vm.captureState { c.resume(returning: $0) } }) else { why = "no state"; continue }
            let talking = (s.vars["haveMsg"]?.intValue ?? 0) != 0
            let userPut = (s.vars["userPut"]?.intValue ?? 0) > 0
            let queued = await withCheckedContinuation { c in vm.sentencesPending { c.resume(returning: Int($0)) } }
            if queued == 0, !talking, userPut, !s.inCutscene { return ["ok": true, "waited": Date().timeIntervalSince(t0)] }
            why = "pending=\(queued) talking=\(talking) userPut=\(userPut) cutscene=\(s.inCutscene)"
        }
        return ["ok": false, "why": why]
    }
}
#endif
