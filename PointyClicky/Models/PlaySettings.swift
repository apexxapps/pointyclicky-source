// Android: models/PlaySettings.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The player's Subtitles (Setup and the pause menu; 6 Dec 2026): on
/// unless turned off. Only a game with speech drops its words; ScummVM keeps
/// the text of a game without (pt_host's ini, pt::engine::setSubtitles).
enum SubtitlesSetting {
    static let key = "play.subtitles"
    static var on: Bool { UserDefaults.standard.object(forKey: key) as? Bool ?? true }

    /// The engines that take a change mid-game (their syncSoundSettings rereads
    /// it, docs/SUBTITLES.md). Elsewhere Setup's tickbox takes effect at the
    /// game's next start, so the pause menu leaves it out.
    static let liveEngines: Set<String> = ["scumm", "sword1", "sword2", "queen", "kyra", "saga", "tony", "bladerunner", "stark", "dreamweb",
                                           "sky", "agos", "tinsel", "sci"]   // 1.6.2: ScummVMKit/patches/*_live_subtitles.patch
    /// Games in those engines where the tickbox does nothing mid-game: Simon 1's
    /// English talkie has no subtitles, KQ5 CD and GK2 none to switch, and LSL6
    /// hires only shows or hides its text window when a save is restored.
    static let notLive: Set<String> = ["simon1", "kq5", "gk2", "lsl6hires"]

    /// The pause menu's tickbox: a copy with speech (`voice`: the game's own flag
    /// or its files, Installer.Feature.voice) in an engine that changes at once.
    static func inPauseMenu(_ game: Game, voice: Bool) -> Bool {
        voice && liveEngines.contains(game.engineID) && !notLive.contains(game.id)
    }
}

/// Behind the game (Setup and the pause menu; 6 Dec 2026): how much of
/// the scene's glow fills the screen around a game, in steps from Black (0) to
/// the full glow (`steps`, the default). AmbientBackdrop draws it, BackdropSteps sets it.
enum BackdropSetting {
    static let key = "play.backdrop.glow"
    static let steps = 4
    /// The player's Black: plain black, no glow at all.
    static func isBlack(_ level: Int) -> Bool { level <= 0 }
}
