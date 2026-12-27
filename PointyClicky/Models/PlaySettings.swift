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

    /// What Off | On does in a copy with speech (docs/SUBTITLES.md), for the in-game Settings: changes it
    /// at once; at the game's next start (they say so); or nothing, because the copy has no subtitles
    /// (they dim the row at Off and say so).
    enum Reach { case live, nextStart, none }

    /// The engines that take a change mid-game (their syncSoundSettings rereads
    /// it, docs/SUBTITLES.md). Elsewhere Off | On takes effect at the game's
    /// next start.
    static let liveEngines: Set<String> = ["scumm", "sword1", "sword2", "queen", "kyra", "saga", "tony", "bladerunner", "stark", "dreamweb",
                                           "sky", "agos", "tinsel", "sci",   // 1.6.2: ScummVMKit/patches/*_live_subtitles.patch
                                           "toon"]   // its own syncSoundSettings rereads it, films included (a player's SUBTITLES.PAK)
    /// Games in those engines with no subtitles to switch: KQ5 CD (SCI1.0 ignores the setting) and
    /// GK2 (its films have none).
    static let none: Set<String> = ["kq5", "gk2"]
    /// Simon 1's English and German talkies: ScummVM turns their subtitles off whatever the setting
    /// (AGOSEngine::init and our agos_live_subtitles.patch: "don't have full subtitles"); its other
    /// languages take a change at once. The engine goes by the language it starts in
    /// (Library.startLanguage, else ScummVM's default "en"), which is the language played here.
    static let noneIn: [String: Set<String>] = ["simon1": ["en", "de"]]
    /// LSL6 hires only shows or hides its text window when a save is restored.
    static let nextStart: Set<String> = ["lsl6hires"]

    /// What Off | On does in this game, played in this language.
    static func reach(_ game: Game, language: GameLanguage) -> Reach {
        if none.contains(game.id) || noneIn[game.id]?.contains(language.code) == true { return .none }
        return liveEngines.contains(game.engineID) && !nextStart.contains(game.id) ? .live : .nextStart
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

/// Controls (the in-game Settings' Controls tab and Setup; 25 Dec 2026): Direct Touch
/// (DirectTouch) or the Trackpad, one setting for every game, taken from the next touch. The
/// Adventure Deck's pad is a trackpad either way.
///
/// Who gets which (`settle`, at the first launch of 1.9.0, before anything else writes): a new
/// player Direct Touch, everyone who has opened an earlier version the Trackpad they know. Written
/// once, so it never flips later; the one-time card on the shelf (TouchIntro) teaches the first and
/// invites the second.
enum ControlsSetting {
    static let key = "play.controls"
    /// Its two choices as stored (Settings show Direct Touch | Trackpad, `place`).
    static let trackpad = 0, direct = 1
    /// Unset is the Trackpad: `settle` always writes it at launch, and nobody's play changes unasked.
    static var mode: Int { UserDefaults.standard.object(forKey: key) as? Int ?? trackpad }
    static var isDirect: Bool { mode == direct }
    static func set(_ mode: Int) { UserDefaults.standard.set(mode, forKey: key) }

    /// Direct Touch | Trackpad: a stored mode's place in the pair, and back.
    static func place(_ mode: Int) -> Int { mode == direct ? 0 : 1 }
    static func mode(at place: Int) -> Int { place == 0 ? direct : trackpad }

    /// The first launch of this version: Controls written once, Direct Touch for a new player, the
    /// Trackpad for anyone who opened an earlier one (`returning`), and the card each is to see.
    static func settle() {
        let d = UserDefaults.standard
        guard d.object(forKey: key) == nil else { return }
        let old = returning
        set(old ? trackpad : direct)
        if d.string(forKey: TouchIntro.key) == nil { d.set(old ? TouchIntro.existing : TouchIntro.new, forKey: TouchIntro.key) }
    }

    /// Someone has opened an earlier version here: a mark every version since the first leaves on
    /// its first launch, read before this launch writes any of them. The game list (Feed: its file
    /// and tag, every version), the free-game pick done (Installer), the usage install number
    /// (1.4.4 on), the library's file, or a game's folder (older versions' Documents already moved
    /// in by Paths.prepare).
    static var returning: Bool {
        let d = UserDefaults.standard, fm = FileManager.default
        if [Feed.etagKey, Installer.welcomeKey, Usage.key].contains(where: { d.object(forKey: $0) != nil }) { return true }
        if [Feed.catalogFile, LibraryStore.file].contains(where: { fm.fileExists(atPath: $0.path) }) { return true }
        let games = (try? fm.contentsOfDirectory(atPath: Paths.games.path)) ?? []
        return games.contains { !$0.hasPrefix(".") }
    }
}

/// The one-time card on the shelf that tells a player about Direct Touch (25 Dec 2026;
/// never over a game): "How to play" for a new player, an invitation for one who knows the
/// trackpad. Which is written once with Controls (ControlsSetting.settle); shown, it's done.
enum TouchIntro {
    static let key = "touchIntro"
    static let new = "new", existing = "existing", done = "done"

    /// The card still to show, if any.
    static var due: String? {
        #if DEBUG
        // `-touch-intro new|existing`: that card, once this launch, whatever was shown before. A dev
        // build shows it only then, so screenshot rigs and runners on a fresh Simulator aren't covered.
        guard let v = DevArgs.value("-touch-intro"), v == new || v == existing, !debugShown else { return nil }
        return v
        #else
        let v = UserDefaults.standard.string(forKey: key)
        return v == new || v == existing ? v : nil
        #endif
    }
    static func shown() {
        #if DEBUG
        debugShown = true
        #endif
        UserDefaults.standard.set(done, forKey: key)
    }
    #if DEBUG
    nonisolated(unsafe) private static var debugShown = false
    #endif
}
