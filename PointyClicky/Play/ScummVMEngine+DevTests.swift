// Android: (no file of its own: DEBUG engine tests on the simulator only)
#if DEBUG
import Foundation
import UIKit

/// Debug-only probes of the bridge, kept out of the engine itself:
/// `-vmtest` (every bridge call), `-vmaudio`, `-vmstate` / `-vmquick`.
/// WalkLab (`-wtlab`) is the tool for walkthrough work; these predate it.
@MainActor
extension ScummVMEngine {
    /// `-vmsentence`: once the game is up, read the hover sentence (the light
    /// probe) beside the full state's, and log both. They must agree.
    func runSentenceCheck() {
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(20))
            for _ in 0..<3 {
                let light = await currentSentence() ?? "nil"
                let full = await captureState()?.sentence ?? "nil"
                AppLog.note("vmsentence: light=\"%@\" full=\"%@\" %@", light, full, light == full ? "AGREE" : "DIFFER")
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    /// Dev hook (`-play <id> -vmtest`): exercises every bridge call without a
    /// finger — skip the intro, click, screenshot, save to slot 1, list, load,
    /// pause, quit, start again. Watch Documents/scummvm.log and the device log
    /// for "vmtest" lines.
    func runSelfTest() {
        if DevArgs.has("-vmstate") || DevArgs.has("-vmquick") { runStateSpike(quicksave: DevArgs.has("-vmquick")); return }
        if DevArgs.has("-vmaudio") { runAudioProbe(); return }
        Task { @MainActor in
            let vm = self.vm   // the bridge calls below run in continuation closures, off the actor
            func step(_ s: Double, _ name: String, _ body: () async -> Void) async {
                try? await Task.sleep(for: .seconds(s)); AppLog.note("vmtest: \(name)"); await body()
            }
            func listSaves(_ label: String) async {
                let saves = await withCheckedContinuation { c in vm.listSaves { c.resume(returning: $0) } }
                AppLog.note("vmtest: \(label): \(saves.count) save(s), supportsSaves=\(vm.supportsSaves)")
                for s in saves { AppLog.note("vmtest:   \(s)") }
            }
            // `-vmkeys 13,click` (Debug): at 9 s send these keycodes / a centre click
            // instead of the Escapes, to probe what a game prompt reacts to.
            if let keys = UserDefaults.standard.string(forKey: "vmkeys") {
                await step(9, "vmkeys \(keys)") {
                    for k in keys.split(separator: ",") {
                        if k.hasPrefix("click") {    // "click" or "click:x:y"
                            let xy = k.split(separator: ":").dropFirst().compactMap { Double($0) }
                            click(.left, at: xy.count == 2 ? CGPoint(x: xy[0], y: xy[1]) : CGPoint(x: 160, y: 100))
                        }
                        else if let n = Int32(k) { vm.sendKey(n, ascii: n) }
                        try? await Task.sleep(for: .milliseconds(300))
                    }
                }
                await step(4, "after vmkeys") {}
            } else {
                await step(10, "skip intro") { skip() }
                await step(4, "skip again") { skip() }
            }
            // MI2 floppy: the library's engine patch answers the copy protection
            // itself; what is left is the game's "Monkey Island 2 / Monkey 2 Lite"
            // choice. Tick the first box (a click at 23,64 is harmless elsewhere).
            await step(2, "pick Monkey Island 2") { click(.left, at: CGPoint(x: 23, y: 64)) }
            await step(3, "hover") { hover(at: CGPoint(x: 200, y: 160)) }
            await step(1, "click left") { click(.left, at: CGPoint(x: 200, y: 160)) }
            await step(4, "screenshot") {
                let image = await screenshot()
                let url = Paths.documents.appendingPathComponent("vmtest-screenshot.png")
                try? image?.pngData()?.write(to: url)
                AppLog.note("vmtest: screenshot \(image.map { "\($0.size)" } ?? "nil") -> \(url.path)")
            }
            await step(1, "saves before") { await listSaves("saves before") }
            await step(1, "canSaveNow") {
                let can = await withCheckedContinuation { c in vm.canSaveNow { c.resume(returning: $0) } }
                AppLog.note("vmtest: canSaveNow=\(can)")
            }
            await step(1, "save slot 1") {
                let ok = await withCheckedContinuation { c in vm.save(toSlot: 1, name: "vmtest save") { c.resume(returning: $0) } }
                AppLog.note("vmtest: save ok=\(ok)")
            }
            await step(3, "saves after") { await listSaves("saves after save") }
            await step(1, "load slot 1") {
                let ok = await withCheckedContinuation { c in vm.loadSlot(1) { c.resume(returning: $0) } }
                AppLog.note("vmtest: load ok=\(ok)")
            }
            if DevArgs.has("-vmsoak") {
                // Stay in the game and watch the engine's own autosave (slot 0, 5 min) appear.
                while vm.isRunning { await step(60, "soak") { await listSaves("saves during soak") } }
                return
            }
            await step(4, "click right (look)") { click(.right, at: CGPoint(x: 160, y: 120)) }
            await step(3, "pause") { pause(true) }
            await step(2, "resume") { pause(false) }
            await step(2, "quit") { vm.quit() }
            await step(3, "exit code \(exitCode.map(String.init) ?? "pending"); saves while stopped") { await listSaves("saves offline") }
            await step(1, "start second session") { start() }
            await step(12, "second session running=\(vm.isRunning)") {}
        }
    }

    /// Audio probe (`-play <id> -vmtest -vmaudio [speech|music] [-vmaudio-click x,y]`): proves the
    /// compressed-audio decoders work without listening. Samples the engine's
    /// mixer every second and logs each change as "vmaudio: t=Ns speech=.. music=..":
    /// a talkie (atlantis with monster.sof) must light up `speech`, a CD game
    /// (monkey with Track*.fla) `music`. Stops 5 s after the wanted type was
    /// first heard (or after 150 s), logs a summary with `lastEngineMessage`
    /// (the "audio tracks" notice would land there) and quits the session.
    func runAudioProbe() {
        let want = UserDefaults.standard.string(forKey: "vmaudio") ?? "speech"
        Task { @MainActor in
            let vm = self.vm   // the bridge calls below run in continuation closures, off the actor
            var last = "", speechSeen = false, musicSeen = false, firstHeard: Int?
            var tick = 0
            while tick < 150 {
                try? await Task.sleep(for: .seconds(1)); tick += 1
                guard vm.isRunning else { AppLog.note("vmaudio: session ended at \(tick)s"); break }
                // `-vmaudio-click "x,y;…"`: a game's own start clicks (MI2's difficulty box), from 8 s, one every 3 s.
                let clicks = DevArgs.points("-vmaudio-click")
                if tick >= 8, (tick - 8) % 3 == 0, (tick - 8) / 3 < clicks.count { click(.left, at: clicks[(tick - 8) / 3]) }
                let status = vm.mixerStatus
                if status != last { AppLog.note("vmaudio: t=\(tick)s \(status)"); last = status }
                speechSeen = speechSeen || vm.isSpeechPlaying
                musicSeen = musicSeen || vm.isMusicPlaying
                let heard = want == "music" ? musicSeen : speechSeen
                if heard && firstHeard == nil { firstHeard = tick; AppLog.note("vmaudio: \(want) first heard at \(tick)s") }
                if let f = firstHeard, tick >= f + 5 { break }
            }
            AppLog.note("vmaudio: summary game=\(game.id) want=\(want) heard=\(want == "music" ? musicSeen : speechSeen) speechSeen=\(speechSeen) musicSeen=\(musicSeen) after=\(tick)s engineMessage=\"\(vm.lastEngineMessage ?? "")\"")
            vm.quit()
            try? await Task.sleep(for: .seconds(3))
            AppLog.note("vmaudio: exit code \(exitCode.map(String.init) ?? "pending")")
        }
    }


    /// Research spike (`-play <id> -vmstate`): what does the game know about
    /// where the player is? Boots, ticks MI2's difficulty box, lets the intro
    /// talk for a while, skips it, then every 3 s for ~60 s captures
    /// PTGameState (+ a diff of the raw SCUMM variables) as one JSON line, with
    /// a few clicks around the first screen so rooms and objects change. Lines
    /// go to AppLog ("vmstate" ...) in <900-byte chunks (the unified log
    /// truncates) and in full to Documents/vmstate-<id>.log; the object-name
    /// table of every room lands in Documents/<id>-objects.json.
    /// `-vmquick` instead reproduces the Quicksave-in-the-intro freeze: save to
    /// slot 99 three seconds into the intro, list straight away, keep polling.
    func runStateSpike(quicksave: Bool) {
        Task { @MainActor in
            let vm = self.vm   // the bridge calls below run in continuation closures, off the actor
            let t0 = Date()
            let logURL = Paths.documents.appendingPathComponent("vmstate-\(game.id).log")
            try? "".write(to: logURL, atomically: true, encoding: .utf8)
            func emit(_ line: String) {
                if let h = try? FileHandle(forWritingTo: logURL) { h.seekToEndOfFile(); h.write((line + "\n").data(using: .utf8)!); try? h.close() }
                let chunks = stride(from: 0, to: max(line.count, 1), by: 900).map { i -> String in
                    let a = line.index(line.startIndex, offsetBy: i), b = line.index(a, offsetBy: 900, limitedBy: line.endIndex) ?? line.endIndex
                    return String(line[a..<b])
                }
                for (i, c) in chunks.enumerated() { AppLog.note("vmstate%@ %@", chunks.count > 1 ? "[\(i + 1)/\(chunks.count)]" : "", c) }
            }
            func wait(_ s: Double) async { try? await Task.sleep(for: .seconds(s)) }
            var lastVars: [NSNumber] = []
            func capture(_ label: String) async {
                let t = Int(Date().timeIntervalSince(t0))
                let state = await withCheckedContinuation { c in vm.captureState { c.resume(returning: $0) } }
                let raw = await withCheckedContinuation { c in vm.captureRawVars { c.resume(returning: $0) } } ?? []
                var diff: [String: [Int]] = [:]
                if !lastVars.isEmpty && lastVars.count == raw.count {
                    for i in 0..<raw.count where raw[i] != lastVars[i] { diff["\(i)"] = [lastVars[i].intValue, raw[i].intValue] }
                }
                lastVars = raw
                guard let s = state else { emit("{\"t\":\(t),\"label\":\"\(label)\",\"state\":null,\"supportsState\":\(vm.supportsState)}"); return }
                let objects: [[String: Any]] = s.objects.map { o in
                    var d: [String: Any] = ["id": Int(o.id), "n": o.name, "s": Int(o.state)]
                    if !o.rect.isNull { d["r"] = [Int(o.rect.minX), Int(o.rect.minY), Int(o.rect.width), Int(o.rect.height)] }
                    if o.isActor { d["a"] = 1 }
                    return d
                }
                let dict: [String: Any] = ["t": t, "label": label, "room": Int(s.room), "roomName": s.roomName, "cut": s.inCutscene,
                                           "sentence": s.sentence, "inv": s.inventory, "text": s.recentText, "verbs": s.verbs,
                                           "objects": objects, "vars": s.vars, "dvars": diff]
                let data = (try? JSONSerialization.data(withJSONObject: dict, options: [.sortedKeys])) ?? Data()
                emit(String(decoding: data, as: UTF8.self))
            }
            func saves(_ label: String) async {
                let saves = await withCheckedContinuation { c in vm.listSaves { c.resume(returning: $0) } }
                emit("{\"label\":\"\(label)\",\"saves\":\(saves.count)}")
            }
            await wait(10); skip()
            await wait(4); skip()
            await wait(2); click(.left, at: CGPoint(x: 23, y: 64))      // MI2: "Monkey Island 2" box; harmless elsewhere
            await wait(1)
            if quicksave {
                // Save/load matrix: (a) the opening cutscene, mid-sentence, (b) the
                // next cutscene, (c) normal play in Woodtick. After every load the
                // game must keep running (timerTotal advances) and take input.
                func save(_ slot: Int32, _ label: String) async {
                    let can = await withCheckedContinuation { c in vm.canSaveNow { c.resume(returning: $0) } }
                    let ok = await withCheckedContinuation { c in vm.save(toSlot: slot, name: "matrix \(slot)") { c.resume(returning: $0) } }
                    let n = await withCheckedContinuation { c in vm.listSaves { c.resume(returning: $0.count) } }
                    emit("{\"label\":\"save \(slot) \(label)\",\"canSaveNow\":\(can),\"ok\":\(ok),\"savesListedRightAfter\":\(n)}")
                }
                func load(_ slot: Int32, _ label: String) async {
                    let ok = await withCheckedContinuation { c in vm.loadSlot(slot) { c.resume(returning: $0) } }
                    emit("{\"label\":\"load \(slot) \(label)\",\"ok\":\(ok)}")
                }
                await wait(3)                                                 // (a) intro, Elaine talking
                let introBefore = await screenshot()?.pngData()
                await save(99, "intro cutscene"); await wait(3)
                let introAfter = await screenshot()?.pngData()
                emit("{\"label\":\"intro save 99 check\",\"fileExists\":\(FileManager.default.fileExists(atPath: Paths.saves(for: game).appendingPathComponent("\(game.id).s99").path)),\"screenChanged3sLater\":\(introBefore != nil && introAfter != nil && introBefore != introAfter)}")
                await capture("after save 99")
                await wait(2); await save(98, "intro mid-sentence"); await wait(1)
                await load(98, "intro mid-sentence"); for i in 0..<3 { await wait(3); await capture("after load 98 #\(i)") }
                skip(); await wait(3); await capture("after skip 1")      // (b) the next cutscene (long shot)
                await save(97, "second cutscene"); await load(97, "second cutscene")
                for i in 0..<2 { await wait(3); await capture("after load 97 #\(i)") }
                skip(); await wait(4); await capture("after skip 2")       // (c) Woodtick
                for i in 0..<6 { await wait(3); await capture("woodtick \(i)") }   // let Largo's scene play out
                for i in 0..<8 { await wait(3); await capture("largo \(i)") }         // Largo's scene; then control
                // The UI's exact Quicksave sequence, three times in a row: canSaveNow,
                // save 99, list in the save's completion, thumbnails written into the
                // save folder (Library.syncSaves does that), then load it back.
                for i in 0..<3 {
                    let before = await screenshot()?.pngData()
                    let can = await withCheckedContinuation { c in vm.canSaveNow { c.resume(returning: $0) } }
                    let ok = await withCheckedContinuation { c in vm.save(toSlot: 99, name: "Quicksave · test · \(i)") { c.resume(returning: $0) } }
                    let list = await withCheckedContinuation { c in vm.listSaves { c.resume(returning: $0) } }
                    for info in list {
                        if let data = info.thumbnail?.pngData() {
                            try? data.write(to: SaveFiles.picture(slot: Int(info.slot), game: game))
                        }
                    }
                    let file = FileManager.default.fileExists(atPath: Paths.saves(for: game).appendingPathComponent("\(game.id).s99").path)
                    await wait(3)
                    let after = await screenshot()?.pngData()
                    emit("{\"label\":\"ui quicksave \(i)\",\"canSaveNow\":\(can),\"ok\":\(ok),\"fileExists\":\(file),\"listed\":\(list.map { Int($0.slot) }),\"screenChanged3sLater\":\(before != nil && after != nil && before != after),\"engineMessage\":\"\(vm.lastEngineMessage ?? "")\"}")
                    await capture("after ui quicksave \(i)")
                }
                // What a toast does: RootView re-renders, PlayView.init runs again and
                // SwiftUI discards the engine it made. That instance's deinit used to
                // quit the live session (the "quicksave freezes the game" bug).
                _ = ScummVMEngine(game: game)
                await wait(2); await capture("after throwaway engine deinit")
                let q = await withCheckedContinuation { c in vm.quicksave(toSlot: 96, name: "matrix quick") { c.resume(returning: $0) } }
                emit("{\"label\":\"quicksave 96 woodtick\",\"ok\":\(q)}")
                await load(99, "woodtick quicksave"); await wait(2); await capture("after load 99")
                click(.left, at: CGPoint(x: 300, y: 130)); await wait(3); await capture("after walk click")
                click(.right, at: CGPoint(x: 160, y: 100)); await wait(3); await capture("after look click")
                await load(96, "woodtick"); await wait(2); await capture("after load 96")
                click(.left, at: CGPoint(x: 20, y: 130)); await wait(3); await capture("after walk click 2")
                let saves = await withCheckedContinuation { c in vm.listSaves { c.resume(returning: $0) } }
                emit("{\"label\":\"saves at end\",\"saves\":\(saves.count),\"slots\":\(saves.map { Int($0.slot) })}")
                return
            }
            // Intro: let it talk (recent text), then skip it.
            for i in 0..<5 { await wait(3); await capture("intro \(i)") }
            let json = await vm.dumpObjectTable()
            let url = Paths.documents.appendingPathComponent("\(game.id)-objects.json")
            try? json?.write(to: url, atomically: true, encoding: .utf8)
            AppLog.note("vmstate: object table %@ -> %@", json.map { "\($0.count) bytes" } ?? "nil", url.path)
            await wait(1); skip()
            await wait(3); skip()                                        // a second Escape for a two-part intro
            // First playable screen: hover, look, walk to the edges, use a verb.
            let moves: [(Int, () -> Void)] = [
                (1, { self.hover(at: CGPoint(x: 160, y: 100)) }),
                (3, { self.click(.right, at: CGPoint(x: 160, y: 100)) }),           // look at whatever is mid-screen
                (5, { self.click(.left, at: CGPoint(x: 310, y: 130)) }),            // walk right
                (8, { self.click(.left, at: CGPoint(x: 315, y: 120)) }),
                (11, { self.click(.left, at: CGPoint(x: 5, y: 130)) }),             // walk left
                (14, { self.click(.left, at: CGPoint(x: 2, y: 120)) }),
                (16, { self.click(.left, at: CGPoint(x: 24, y: 162)) }),            // a verb button (MI2: top-left of the verb grid)
                (17, { self.hover(at: CGPoint(x: 200, y: 90)) }),
                (18, { self.click(.left, at: CGPoint(x: 200, y: 90)) }),
            ]
            for i in 0..<20 {
                for (at, action) in moves where at == i { action() }
                await wait(3); await capture("play \(i)")
            }
            await saves("saves at end")
        }
    }
}

/// `-steps-live`: a game steered while it runs, a step at a time, for a screen
/// whose next move depends on what it shows (a quiz, a hero's sheet). Each line
/// written to Documents/live-mouse.txt is run as `-mouse-steps` (ScummVMEngine),
/// each line of Documents/live-type.txt as `-type-steps` (PlayView+TypeSteps;
/// there `quicksave`, `quickload`, `pause`, `tray` and `hints` press those buttons). A file is taken when
/// it is read, and "live: done <file>" is logged when its lines have run.
@MainActor
enum LiveSteps {
    static func follow(_ name: String, run: @escaping (String) async -> Void) async {
        let file = Paths.documents.appendingPathComponent(name)
        while !Task.isCancelled {
            if let text = try? String(contentsOf: file, encoding: .utf8) {
                try? FileManager.default.removeItem(at: file)
                for line in text.split(separator: "\n") { await run(line.trimmingCharacters(in: .whitespaces)) }
                AppLog.note("live: done %@", name)
            }
            try? await Task.sleep(for: .milliseconds(300))
        }
    }
}
#endif
