// Android: play/PlayView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
#if DEBUG
import SwiftUI

// MARK: The store's play scenes (Shot, tools/appstore/shoot.py)

extension PlayView {
    /// The store's play scenes (Shot): Monkey Island 2's opening, skipped to the first
    /// frame you play, the game's cursor resting in the sky (bridge); or, once Continue's
    /// save is in, the hint sheet on the puzzle in front of you with the journal's kept
    /// nudge and hint (nudge); or just the game from its save (play). Each once the
    /// backdrop has caught up.
    func shotScene() async {
        while !booted { try? await Task.sleep(for: .milliseconds(200)) }
        if Shot.name == "bridge" {
            // Past the difficulty screen (the -clicks), then Escape through the intro's
            // cutscenes until the game hands over, on the bridge.
            try? await Task.sleep(for: .seconds(18))
            while true {
                let s = await engine.captureState()
                if let s, s.room == Shot.bridgeRoom, !s.inCutscene, (s.vars["userPut"] ?? 0) > 0 { break }
                if s?.inCutscene == true { engine.skip() }
                try? await Task.sleep(for: .seconds(1))
            }
            try? await Task.sleep(for: Shot.gameSettle)
            engine.hover(at: Shot.skyPoint)
            try? await Task.sleep(for: .seconds(1))          // drawn on the next frames
            Shot.reach(.cursor)
            return
        }
        try? await Task.sleep(for: Shot.gameSettle)
        if Shot.name == "play" { Shot.reach(.game); return }
        // The player in control, the puzzle known and its words kept. The sheet takes a
        // fresh reading as it opens; one caught mid-cutscene says "Nothing to solve yet",
        // so it closes and tries again.
        func kept() -> Bool {
            guard let hints, hints.state.room >= 0, !hints.watching, let step = hints.next else { return false }
            let said = hints.rungs(for: step)
            return said[.nudge] != nil && said[.hint] != nil
        }
        while true {
            while !kept() { try? await Task.sleep(for: .milliseconds(500)) }
            showHints = true
            try? await Task.sleep(for: .seconds(1))
            if kept() { break }
            showHints = false; session.resume()
            try? await Task.sleep(for: .seconds(1))
        }
        Shot.reach(.hints)
    }
}
#endif
