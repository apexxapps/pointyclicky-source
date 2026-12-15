// Android: models/PlaySettings.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The player's Subtitles (Setup and the in-game Settings; 6 Dec 2026): on
/// unless turned off. Only a game with speech drops its words; ScummVM keeps
/// the text of a game without (pt_host's ini, pt::engine::setSubtitles), and
/// with Speech at Off the words show whatever this says (`shown`).
enum SubtitlesSetting {
    static let key = "play.subtitles"
    static var on: Bool { UserDefaults.standard.object(forKey: key) as? Bool ?? true }

    /// What the game is told: the player's choice, or on while Speech is at Off
    /// (never both silent and wordless).
    static var shown: Bool { on || SoundSetting.level(.speech) == 0 }

    /// The engines that take a change mid-game (their syncSoundSettings rereads
    /// it, docs/SUBTITLES.md). Elsewhere Off | On takes effect at the game's
    /// next start, and the in-game Settings say so (`live`).
    static let liveEngines: Set<String> = ["scumm", "sword1", "sword2", "queen", "kyra", "saga", "tony", "bladerunner", "stark", "dreamweb",
                                           "sky", "agos", "tinsel", "sci",   // 1.6.2: ScummVMKit/patches/*_live_subtitles.patch
                                           "toon"]   // its own syncSoundSettings rereads it, films included (a player's SUBTITLES.PAK)
    /// Games in those engines where Off | On does nothing mid-game: Simon 1's
    /// English talkie has no subtitles, KQ5 CD and GK2 none to switch, and LSL6
    /// hires only shows or hides its text window when a save is restored.
    static let notLive: Set<String> = ["simon1", "kq5", "gk2", "lsl6hires"]

    /// Off | On changes this game at once (its engine rereads it mid-game).
    static func live(_ game: Game) -> Bool {
        liveEngines.contains(game.engineID) && !notLive.contains(game.id)
    }
}

/// The sound mixer (the in-game Settings and Setup's While you play; 13 Dec 2026):
/// Music, Speech and Effects, one setting for every game, each in steps from Off (0) to
/// Full (`steps`), as Behind the game's: every stepped control's five levels (PixelSteps.top).
/// The running game hears a change at once (pt::engine::setVolumes) and every game starts
/// with it (pt_host's ini).
enum SoundSetting {
    enum Channel: String, CaseIterable, Identifiable {
        case music, speech, effects
        var id: String { rawValue }
        var key: String { "play.sound.\(rawValue)" }
    }
    static let steps = PixelSteps.top
    /// Before the player sets one: ScummVM's 192, the volume every game had until 1.6.5.
    static let standard = 3
    /// ScummVM's volume (0 to 256) at each step: 0, 25, 50, 75 and 100%, the old 192 at 75%.
    /// Android's twin: models/PlaySettings.kt, the same table.
    static let volumes = [0, 64, 128, 192, 256]

    static func level(_ c: Channel) -> Int {
        min(max(UserDefaults.standard.object(forKey: c.key) as? Int ?? standard, 0), steps)
    }
    static func volume(_ c: Channel) -> Int { volumes[level(c)] }

    /// 1.6.5's mixer had four middle steps (0 to 5: 0, 48, 96, 144, 192, 256); every stepped
    /// control now has three (13 Dec 2026). Once, at launch: each stored step to the new step
    /// nearest its old volume, so 192 stays 192 and Full stays Full.
    static func moveToFiveSteps() {
        let d = UserDefaults.standard, done = "play.sound.fiveSteps"
        guard !d.bool(forKey: done) else { return }
        let old = [0, 1, 2, 2, 3, 4]
        for c in Channel.allCases {
            if let n = d.object(forKey: c.key) as? Int { d.set(old[min(max(n, 0), old.count - 1)], forKey: c.key) }
        }
        d.set(true, forKey: done)
    }

/// The game's start: the three volumes for pt_host's ini, with Speech at Off muted there too.
    static var ini: [String: String] {
        var out = ["music_volume": "\(volume(.music))", "speech_volume": "\(volume(.speech))", "sfx_volume": "\(volume(.effects))"]
        if level(.speech) == 0 { out["speech_mute"] = "true" }
        return out
    }
}

/// Behind the game (Setup and the in-game Settings; 6 Dec 2026): how much of
/// the scene's glow fills the screen around a game, in steps from Black (0) to
/// the full glow (`steps`, the default). AmbientBackdrop draws it, BackdropSteps sets it.
enum BackdropSetting {
    static let key = "play.backdrop.glow"
    static let steps = PixelSteps.top
    /// The player's Black: plain black, no glow at all.
    static func isBlack(_ level: Int) -> Bool { level <= 0 }
}

/// Scanlines (the in-game Settings and Setup; 14 Dec 2026, after a player asked to turn
/// them off in Sam & Max), three ways since the same day: Off | Game | Everywhere. Game, the
/// standard: the CRT look over every game, a faint line per game row and a soft vignette
/// (CRTOverlay). Everywhere: that, and a faint line per UI pixel row over the whole app
/// (UIScanlines; the scanline law, docs/STYLE.md). One setting for every game, shown at once.
enum ScanlinesSetting {
    /// Where the lines are: `off`, `game` or `everywhere` (a level, as the steps count).
    static let key = "play.scanlines.where"
    static let off = 0, game = 1, everywhere = 2
    /// The standard, read once by each view: the two-way switch's choice carried over (its On is
    /// Game, its Off is Off), else Game, so nobody's look changes.
    static var standard: Int { UserDefaults.standard.object(forKey: "play.scanlines") as? Bool == false ? off : game }
}
