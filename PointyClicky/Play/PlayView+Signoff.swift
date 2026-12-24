// Android: play/RewindProof.kt (rewindProof only; the rest of the DEBUG sign-off, and rewindFill, run on the simulator only)
#if DEBUG
import SwiftUI

// MARK: Sign-off (tools/signoff/signoff.py)
//
// `-signoff`: boot, get past the intro, quicksave through the real save
// path, quit the way a player does. `-signoff-continue`: Continue, then say
// where it landed. `-signoff-click "x,y;x,y"`: the game's own start clicks,
// in game pixels. signoff.py reads Documents/signoff.json and
// signoff-continue.json; their keys are its contract.
// `-signoff-tries N`: how many tries to get past the opening (default 16).
// `-signoff-noskip`: no Skip between the clicks. `-signoff-after N`: no save before try N.

extension PlayView {
    /// Waits for the game, gets past its intro (Skip, and a click for a title
    /// menu), quicksaves as soon as the game allows, notes the room, then quits
    /// the way a player does (which writes the resume point). Writes
    /// Documents/signoff.json.
    func signoffSave() async {
        var out: [String: Any] = ["phase": "save"]
        let t0 = Date.now
        while !booted, Date.now.timeIntervalSince(t0) < 120 { try? await Task.sleep(for: .seconds(1)) }
        out["booted"] = booted
        out["boot_s"] = Int(Date.now.timeIntervalSince(t0))
        let bootRoom = await engine.currentRoom()
        out["room_at_boot"] = bootRoom
        let clicks = DevArgs.points("-signoff-click")
        // `-signoff-tries N`: more tries for a game whose opening film runs long (default 16).
        let tries = DevArgs.value("-signoff-tries").flatMap { Int($0) } ?? 16
        let after = DevArgs.value("-signoff-after").flatMap { Int($0) } ?? 3
        var saved = false, attempts = 0
        while !saved, attempts < tries {
            attempts += 1
            try? await Task.sleep(for: .seconds(attempts < 4 ? 4 : 6))
            // Into the game proper first: a save in the room the game boots into
            // (an opening scene) proves little. After eight tries, take what there is.
            let room = await engine.currentRoom()
            // `-signoff-after N`: no save before try N, for a game whose title menu takes one (default 3).
            let inPlay = attempts >= after && (room != bootRoom || attempts >= max(8, after))
            if inPlay {
                let result = await session.save(.quick, wait: 3, library: library, name: SaveFiles.quickName + " - sign-off")
                if result != .notCalm { out["room_at_save"] = await engine.currentRoom() }
                if case .saved = result { saved = true }
            }
            if !saved {
                // Title menus, difficulty and character screens: the game's own
                // start clicks if the sign-off gave them (one per try in turn),
                // else the middle. Pointer there first, then the click; Skip
                // (Escape) on alternate tries so it can't undo the click.
                let at = clicks.isEmpty ? CGPoint(x: engine.nativeSize.width / 2, y: engine.nativeSize.height / 2)
                                        : clicks[(attempts - 1) % clicks.count]
                // `-signoff-noskip`: games whose Skip opens a note or starts over (LSL5, Freddy Pharkas).
                if attempts % 2 == 1, !DevArgs.has("-signoff-noskip") { engine.skip(); try? await Task.sleep(for: .seconds(1)) }
                engine.hover(at: at)
                try? await Task.sleep(for: .milliseconds(500))
                engine.click(.left, at: at)
            }
        }
        out["saved"] = saved
        out["save_attempts"] = attempts
        // Stuck: the game's own frame, at its own resolution, so a start click can be placed exactly.
        if !saved, let frame = await engine.screenshot(), let png = frame.pngData() {
            try? png.write(to: Paths.documents.appendingPathComponent("signoff-stuck.png"), options: .atomic)
        }
        out["save_s"] = Int(Date.now.timeIntervalSince(t0))
        out["room_at_quit"] = await engine.currentRoom()
        signoffWrite(out)
        try? await Task.sleep(for: .seconds(2))
        quit()
    }

    /// After Continue: where did it land? Writes Documents/signoff-continue.json.
    func signoffContinue() async {
        let t0 = Date.now
        while !booted, Date.now.timeIntervalSince(t0) < 120 { try? await Task.sleep(for: .seconds(1)) }
        try? await Task.sleep(for: .seconds(8))
        // Myst's own load puts the player at the linking book, showing the age
        // of the save: one touch on the picture links in, as in the original.
        // The sign-off's start clicks (`-signoff-click`) do that touch.
        let clicks = DevArgs.points("-signoff-click")
        var room = await engine.currentRoom(), linked = 0
        while room < 0, linked < clicks.count * 2 {
            let at = clicks[linked % clicks.count]
            linked += 1
            engine.hover(at: at)
            try? await Task.sleep(for: .milliseconds(500))
            engine.click(.left, at: at)
            try? await Task.sleep(for: .seconds(5))
            room = await engine.currentRoom()
        }
        signoffWrite(["phase": "continue", "booted": booted, "resume_ok": resumeOK, "start_clicks": linked,
                      "failed_slot": failedSlot ?? -1, "room": room], name: "signoff-continue.json")
    }

    /// `-rewind-proof` (with `-play <id> -resume`): save before rewind, proved on a real save.
    /// After Continue: where you are (room A, picture A); a moment to go back to (one from
    /// another room if the saves have one, else the newest; with none, a quicksave made now);
    /// the real rewind (PlaySession.rewind: the seam kept, then the moment loaded: room B);
    /// then the seam loaded, which must land back in room A. Writes Documents/rewind-proof.json
    /// and the three frames (rewind-a.png, rewind-b.png, rewind-seam.png), then leaves the game.
    func rewindProof() async {
        var out: [String: Any] = ["phase": "rewind", "game": game.id]
        let t0 = Date.now
        while !booted, Date.now.timeIntervalSince(t0) < 120 { try? await Task.sleep(for: .seconds(1)) }
        try? await Task.sleep(for: .seconds(8))
        out["booted"] = booted; out["resume_ok"] = resumeOK
        // The pointer in the middle of the picture, as a player's would be (at the top edge
        // Broken Sword II holds its icon bar open, and won't save while it is).
        engine.hover(at: CGPoint(x: engine.nativeSize.width / 2, y: engine.nativeSize.height / 2))
        try? await Task.sleep(for: .seconds(2))
        let roomA = await engine.currentRoom()
        out["room_a"] = roomA
        // The game's own state where you are (the active character, its room, what it holds):
        // in a game of several heroes (Day of the Tentacle) "the room" is the active one's.
        let stateA = await proofState()
        out["state_a"] = stateA
        await proofFrame("rewind-a.png")
        var moments = library.moments(for: game).filter { !$0.isSeam }
        if moments.isEmpty {
            out["made_quicksave"] = "\(await session.running { await session.save(.quick, wait: 10, library: library) })"
            moments = library.moments(for: game).filter { !$0.isSeam }
        }
        let roomOf = { (s: SaveSlot) in Journal.load(game: game.id, slot: s.slot)?.lastRoom ?? -1 }
        guard let target = moments.first(where: { roomOf($0) >= 0 && roomOf($0) != roomA }) ?? moments.first else {
            out["ok"] = false; out["note"] = "no moment to rewind to"
            signoffWrite(out, name: "rewind-proof.json"); quit(); return
        }
        out["target_slot"] = target.slot
        out["target_room"] = roomOf(target)
        // A game busy at that moment (a cutscene) refuses the save, and so the rewind, as a player
        // would see it: ask again a little later, a few times.
        let filesBefore = SaveFiles.files(for: game).count
        var result = await session.rewind(to: target.slot, library: library)
        var asked = 1
        while result == .notCalm, asked < 4 {
            asked += 1
            try? await Task.sleep(for: .seconds(10))
            result = await session.rewind(to: target.slot, library: library)
        }
        out["rewind"] = "\(result)"
        out["rewind_asks"] = asked
        // A scene that refuses every load (MI2's coffin): no rewind, and nothing kept either.
        if result == .sceneHolds {
            out["kept_nothing"] = SaveFiles.files(for: game).count == filesBefore
            out["ok"] = out["kept_nothing"]
            signoffWrite(out, name: "rewind-proof.json"); quit(); return
        }
        guard case .rewound(let seam) = result else {
            out["ok"] = false
            signoffWrite(out, name: "rewind-proof.json"); quit(); return
        }
        try? await Task.sleep(for: .seconds(4))
        out["room_b"] = await engine.currentRoom()
        await proofFrame("rewind-b.png")
        let listed = library.saves(for: game).first { $0.slot == seam }
        out["seam_slot"] = seam
        out["seam_marked"] = listed?.isSeam ?? false
        out["seam_label"] = listed.map(SaveFiles.label) ?? ""
        out["seam_name_in_engine"] = listed?.description ?? ""
        // The moment rewound to may be one the game won't load from at once (MI2's coffin scene):
        // ask again a little later, as a player would.
        var back = await session.running { await session.load(slot: seam, library: library) }
        var loads = 1
        while !back, loads < 8 {
            loads += 1
            try? await Task.sleep(for: .seconds(4))
            back = await session.running { await session.load(slot: seam, library: library) }
        }
        out["seam_load_asks"] = loads
        // Read at once: a game that carries on by itself (a cutscene, a walk) changes room later.
        let stateS = await proofState()
        out["state_seam"] = stateS
        try? await Task.sleep(for: .seconds(4))
        let roomS = await engine.currentRoom()
        out["seam_loaded"] = back
        out["room_seam"] = roomS
        out["room_seam_at_once"] = stateS["room"] ?? -1
        await proofFrame("rewind-seam.png")
        // Back where you were: the same hero, room and things held as the moment the seam was made.
        let same = stateA.isEmpty || stateA == stateS
        out["state_same"] = same
        out["ok"] = back && (listed?.isSeam ?? false) && same
        out["rooms_verified"] = roomA >= 0
        signoffWrite(out, name: "rewind-proof.json")
        try? await Task.sleep(for: .seconds(1))
        quit()
    }

    /// `-rewind-fill` (with `-play <id> -resume`): rewinds never run out of kept slots while
    /// seams can rotate, and the player's own kept moments are never touched. On the game's real
    /// saves, put back as they were at the end. (A) six rewinds with room: never more than five
    /// seams. (B) every free kept slot filled with the player's own moments, two more rewinds:
    /// each lets the oldest seam go to SaveHistory. (C) the player's own moments in every slot
    /// (the seams made room for them): Rewind and Save this moment say there's no room. Writes
    /// Documents/rewind-fill.json, then leaves the game.
    func rewindFill() async {
        var out: [String: Any] = ["phase": "rewind-fill", "game": game.id]
        let fm = FileManager.default
        let t0 = Date.now
        while !booted, Date.now.timeIntervalSince(t0) < 120 { try? await Task.sleep(for: .seconds(1)) }
        try? await Task.sleep(for: .seconds(8))
        engine.hover(at: CGPoint(x: engine.nativeSize.width / 2, y: engine.nativeSize.height / 2))
        out["booted"] = booted; out["kept_slots"] = "\(SaveFiles.keptSlots(for: game.id))"
        // The saves as they are, put back at the end.
        let folders = [Paths.saves(for: game), Paths.journal(for: game)]
        let backup = fm.temporaryDirectory.appendingPathComponent("rewind-fill-\(UUID().uuidString)")
        try? fm.createDirectory(at: backup, withIntermediateDirectories: true)
        for f in folders where fm.fileExists(atPath: f.path) { try? fm.copyItem(at: f, to: backup.appendingPathComponent(f.lastPathComponent)) }
        func history() -> Int { ((try? fm.contentsOfDirectory(atPath: SaveHistory.folder(game).path)) ?? []).count }
        let historyBefore = history()
        if library.moments(for: game).filter({ !$0.isSeam }).isEmpty {
            _ = await session.running { await session.save(.quick, wait: 10, library: library) }
        }
        guard let target = library.moments(for: game).first(where: { !$0.isSeam }) else {
            out["ok"] = false; out["note"] = "no moment to rewind to"
            signoffWrite(out, name: "rewind-fill.json"); quit(); return
        }
        out["target_slot"] = target.slot
        // The player's kept moments (every kept slot's file on disk but the seams'), file by
        // file: they must never change. On disk, since a running engine's list can lag behind.
        func own() -> [Int: Data] {
            let seamSlots = Set(library.saves(for: game).filter(\.isSeam).map(\.slot)), kept = SaveFiles.keptSlots(for: game.id)
            return SaveFiles.files(for: game).filter { kept.contains($0.key) && !seamSlots.contains($0.key) }
                .compactMapValues { try? Data(contentsOf: $0) }
        }
        func seams() -> Int { library.saves(for: game).filter(\.isSeam).count }
        func rewind() async -> PlaySession.RewindResult {
            var result = await session.rewind(to: target.slot, library: library)
            var asked = 1
            while result == .notCalm, asked < 4 {
                asked += 1
                try? await Task.sleep(for: .seconds(10))
                result = await session.rewind(to: target.slot, library: library)
            }
            try? await Task.sleep(for: .seconds(4))
            await library.refreshSaves(only: game)
            return result
        }
        func fill(_ room: () -> Int?) async -> [Int] {
            var filled: [Int] = []
            for _ in 0..<100 {
                guard let slot = room(), SaveFiles.carry(target.slot, to: slot, of: game, copy: true) else { break }
                filled.append(slot)
            }
            await library.refreshSaves(only: game)
            return filled
        }
        var ok = true
        // (A)
        let ownA = own()
        var a: [String] = [], seamsA: [Int] = []
        for _ in 1...6 {
            let r = await rewind(); a.append("\(r)"); seamsA.append(seams())
            if case .rewound = r {} else { ok = false }
        }
        out["a_rewinds"] = a; out["a_seams"] = seamsA
        out["a_own_intact"] = own() == ownA; out["a_own_moments"] = ownA.count
        ok = ok && seamsA.allSatisfy { $0 <= SaveFiles.seamsKept } && seamsA.last == SaveFiles.seamsKept && own() == ownA
        // (B)
        out["b_filled"] = (await fill { library.freeKeptSlot(for: game) }).count
        let ownB = own()
        out["b_free_after_fill"] = library.freeKeptSlot(for: game) ?? -1
        out["b_own_moments"] = ownB.count; out["b_files"] = SaveFiles.files(for: game).count
        var b: [String] = [], seamsB: [Int] = []
        for _ in 1...2 {
            let r = await rewind(); b.append("\(r)"); seamsB.append(seams())
            if case .rewound = r {} else { ok = false }
        }
        out["b_rewinds"] = b; out["b_seams"] = seamsB
        out["b_own_intact"] = own() == ownB
        ok = ok && library.freeKeptSlot(for: game) == nil && own() == ownB && seamsB.allSatisfy { $0 == SaveFiles.seamsKept }
        // (C)
        out["c_filled"] = (await fill { library.makeKeptRoom(for: game) }).count
        let ownC = own()
        out["c_seams"] = seams()
        out["c_own_moments"] = ownC.count
        let c = await session.rewind(to: target.slot, library: library)
        let kept = await session.running { await session.save(.kept, wait: 10, library: library) }
        out["c_rewind"] = "\(c)"; out["c_save_moment"] = "\(kept)"
        out["c_own_intact"] = own() == ownC
        ok = ok && seams() == 0 && c == .noRoom && kept == .noRoom && own() == ownC
        // Every seam that went was copied to SaveHistory first.
        out["history_added"] = history() - historyBefore
        ok = ok && history() > historyBefore
        // Put the saves back.
        for f in folders {
            try? fm.removeItem(at: f)
            let kept = backup.appendingPathComponent(f.lastPathComponent)
            if fm.fileExists(atPath: kept.path) { try? fm.copyItem(at: kept, to: f) }
        }
        try? fm.removeItem(at: backup)
        await library.refreshSaves(only: game)
        out["restored_moments"] = library.moments(for: game).count
        out["ok"] = ok
        signoffWrite(out, name: "rewind-fill.json")
        try? await Task.sleep(for: .seconds(1))
        quit()
    }

    /// The game's own state for the proof: the active character (`ego`), its room, the
    /// inventory's object numbers, sorted. Empty for an engine that reports none.
    private func proofState() async -> [String: Int] {
        guard engine.supportsState, let s = await engine.captureState() else { return [:] }
        var out = ["room": s.room]
        if let ego = s.vars["ego"] { out["ego"] = ego }
        out["inventory_hash"] = s.inventoryIds.sorted().reduce(17) { $0 &* 31 &+ $1 }
        out["inventory_count"] = s.inventoryIds.count
        return out
    }

    private func proofFrame(_ name: String) async {
        if let frame = await engine.screenshot(), let png = frame.pngData() {
            try? png.write(to: Paths.documents.appendingPathComponent(name), options: .atomic)
        }
    }

    private func signoffWrite(_ out: [String: Any], name: String = "signoff.json") {
        if let data = try? JSONSerialization.data(withJSONObject: out, options: [.sortedKeys]) {
            try? data.write(to: Paths.documents.appendingPathComponent(name), options: .atomic)
        }
        AppLog.note("signoff: %@", "\(out)")
    }
}
#endif
