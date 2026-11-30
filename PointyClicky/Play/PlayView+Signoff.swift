// Android: (no file of its own: the DEBUG sign-off runs on the simulator only)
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
                let result = await session.save(.quick, wait: 3, library: library, name: SaveFiles.quickName + " · sign-off")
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

    private func signoffWrite(_ out: [String: Any], name: String = "signoff.json") {
        if let data = try? JSONSerialization.data(withJSONObject: out, options: [.sortedKeys]) {
            try? data.write(to: Paths.documents.appendingPathComponent(name), options: .atomic)
        }
        NSLog("signoff: %@", "\(out)")
    }
}
#endif
