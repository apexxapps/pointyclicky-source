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

/// Where a setting lives says whose it is (28 Dec 2026): one that Setup shows is GLOBAL, one
/// setting for every game, even where the in-game Settings show it too (Sound, Subtitles, Scanlines,
/// Behind the game, Controls: keys `play.*`); one shown ONLY in a game's own Settings is PER GAME,
/// kept here, its key `play.game.<setting>.<game id>`. A per-game setting the player hasn't set reads
/// its game's default, so a default can change later in one place.
struct PerGameSetting<Value> {
    /// The setting's name in its keys.
    let name: String
    /// This game's value until the player sets one.
    let standard: (_ game: String) -> Value

    func key(_ game: String) -> String { "play.game.\(name).\(game)" }
    func value(_ game: String) -> Value { UserDefaults.standard.object(forKey: key(game)) as? Value ?? standard(game) }
    func set(_ value: Value, for game: String) { UserDefaults.standard.set(value, forKey: key(game)) }
    /// The player's own value, or one stored for them; nil while the game's default stands.
    func stored(_ game: String) -> Value? { UserDefaults.standard.object(forKey: key(game)) as? Value }
}

/// Hold action (Simon, 28-29 Dec 2026), the one per-game choice in the one grammar (TrackpadTouch,
/// DirectTouch): Right-click (a hold right-clicks, a tap then hold keeps the left button down) or Left
/// hold (flipped: a hold keeps the left button down, a tap then hold right-clicks). Every game shows
/// it (in-game Settings, Controls tab: never Setup) and keeps the player's choice; until they choose,
/// a game plays its feed's default: Left hold where the held button is the game's main verb (the
/// coin in The Curse of Monkey Island and Full Throttle, Myst's levers: the feed's controls `flipped`,
/// by family, ControlsGuide.Book), Right-click elsewhere. The touch layers read it as each touch lands.
///
/// Nobody's hold changes from what they last had (Simon's consent rule, 29 Dec 2026): a game whose
/// default is Left hold starts at Right-click only where its player has had the one grammar's hold in
/// it: this phone ran 1.9.1 or later before (`hadOneGrammar`) and last played the game since 1.9.1's
/// release (`oneGrammar`). Anyone else (a phone coming from 1.8.x, a game not played since) starts at
/// Left hold, what they last had. Settled once, as the game starts (`settle`, before that start counts
/// as played), and stored as the player's value, so a later play can't move it. A start before any
/// feed has said which games start at Left hold (every updating phone's first, on a feed from before
/// `flipped`) keeps its verdict (`waitingKey`) until a feed does (`settleWaiting`).
enum HoldAction {
    /// True for Left hold.
    static let setting = PerGameSetting<Bool>(name: "hold") { ControlsGuide.flippedByDefault($0) }
    /// This game's hold keeps the left button down now (`chosen`: the choice as a view already watches it).
    static func leftButton(_ game: String, chosen: Bool? = nil) -> Bool { chosen ?? setting.value(game) }

    /// 1.9.1's release, 25 Dec 2026 00:00 UTC: from then a hold right-clicked in every game.
    static let oneGrammar = Date(timeIntervalSince1970: 1_798_156_800)

    /// This phone had run 1.9.1 or later before it first ran this version: Controls (written by
    /// every version since the one grammar's, ControlsSetting.settle) was there already. Judged once,
    /// at launch before Controls is written (`noteLaunch`), and kept, so a later launch can't change it.
    static let hadOneGrammarKey = "play.hold.hadOneGrammar"
    static var hadOneGrammar: Bool { UserDefaults.standard.bool(forKey: hadOneGrammarKey) }

    /// At launch, before ControlsSetting.settle writes Controls: `hadOneGrammar` judged, the first time.
    static func noteLaunch() {
        let d = UserDefaults.standard
        guard d.object(forKey: hadOneGrammarKey) == nil else { return }
        d.set(d.object(forKey: ControlsSetting.key) != nil, forKey: hadOneGrammarKey)
    }

    /// Its player has had the one grammar's hold in this game: what the first value turns on.
    static func playedOneGrammar(lastPlayed: Date?, hadOneGrammar: Bool) -> Bool {
        hadOneGrammar && (lastPlayed.map { $0 >= oneGrammar } ?? false)
    }

    /// What a game starts at for a player who hasn't chosen: its default, except Right-click where
    /// the default is Left hold but its player has had the one grammar's hold in it.
    static func first(standard: Bool, playedOneGrammar: Bool) -> Bool { standard && !playedOneGrammar }

    /// Games started before a feed said their default: game → `playedOneGrammar` as judged at the
    /// first such start, before it counted as played.
    static let waitingKey = "play.hold.waiting"
    private static var waiting: [String: Bool] {
        get { UserDefaults.standard.dictionary(forKey: waitingKey) as? [String: Bool] ?? [:] }
        set { newValue.isEmpty ? UserDefaults.standard.removeObject(forKey: waitingKey) : UserDefaults.standard.set(newValue, forKey: waitingKey) }
    }

    /// As a game starts, before it is marked played (`lastPlayed`: when it last was): its Hold action
    /// settled and stored, once (`standard`: the feed's default, nil while no feed has said; then the
    /// verdict waits for one). `hadOneGrammar` is for -sync-test.
    static func settle(_ game: String, lastPlayed: Date?, standard: Bool?, hadOneGrammar: Bool = hadOneGrammar) {
        guard setting.stored(game) == nil else { return }
        let verdict = waiting[game] ?? playedOneGrammar(lastPlayed: lastPlayed, hadOneGrammar: hadOneGrammar)
        if let standard {
            setting.set(first(standard: standard, playedOneGrammar: verdict), for: game)
            waiting[game] = nil
        } else if waiting[game] == nil {
            waiting[game] = verdict
        }
    }

    /// A feed has arrived: every game waiting for it settled from the verdict kept at its first start
    /// (`standard`: the feed's default, ControlsGuide.flippedByDefaultKnown; nil leaves it waiting).
    static func settleWaiting(standard: (String) -> Bool? = ControlsGuide.flippedByDefaultKnown) {
        var left = waiting
        guard !left.isEmpty else { return }
        for (game, verdict) in left {
            guard let standard = standard(game) else { continue }
            if setting.stored(game) == nil { setting.set(first(standard: standard, playedOneGrammar: verdict), for: game) }
            left[game] = nil
        }
        waiting = left
    }
}

/// The Left hold card (29 Dec 2026, 1.10.0): a game whose default is Left hold (the feed's
/// `flipped`) that opens at Right-click (kept by the consent rule: played on 1.9.1-1.9.3, or chosen)
/// asks once whether to switch, since at Right-click its coin can't open on a thing carried (The Curse
/// of Monkey Island's bottle). Answered either way, never again in that game (HoldAskCard).
enum HoldAsk {
    static let key = "play.hold.asked"
    private static var asked: [String] { UserDefaults.standard.stringArray(forKey: key) ?? [] }

    /// As the game opens: ask now? (`-hold-ask`, DEBUG: always, for the card's look.)
    static func due(_ game: String) -> Bool {
        #if DEBUG
        if DevArgs.has("-hold-ask") { return true }
        #endif
        return ControlsGuide.flippedByDefaultKnown(game) == true && !HoldAction.leftButton(game) && !asked.contains(game)
    }

    /// The player's answer: Left hold (`left`) or Right-click kept; either way it's asked no more.
    static func answer(_ game: String, left: Bool) {
        if left { HoldAction.setting.set(true, for: game) }
        if !asked.contains(game) { UserDefaults.standard.set(asked + [game], forKey: key) }
    }
}

#if DEBUG
/// Hold action's first value, case by case (`-sync-test`, in sync-test.txt): Simon's consent rule.
enum HoldActionTest {
    static func run(_ check: (String, Bool) -> Void) {
        let day: TimeInterval = 86_400
        let dec24 = HoldAction.oneGrammar.addingTimeInterval(-day / 2), dec26 = HoldAction.oneGrammar.addingTimeInterval(day * 1.5)
        func first(_ standard: Bool, _ last: Date?, had: Bool = true) -> Bool {
            HoldAction.first(standard: standard, playedOneGrammar: HoldAction.playedOneGrammar(lastPlayed: last, hadOneGrammar: had))
        }
        check("hold action: never played, a Left hold game starts at Left hold", first(true, nil))
        check("hold action: last played 24 Dec, Left hold", first(true, dec24))
        check("hold action: last played 26 Dec on 1.9.1 or later, Right-click", !first(true, dec26))
        check("hold action: last played 26 Dec on 1.8.4, updating, Left hold", first(true, dec26, had: false))
        check("hold action: a Right-click game starts at Right-click, played or not",
              [nil, dec24, dec26].allSatisfy { last in [true, false].allSatisfy { !first(false, last, had: $0) } })

        let s = HoldAction.setting, g = "sync-test-hold", d = UserDefaults.standard
        func clear() { d.removeObject(forKey: s.key(g)); HoldAction.settleWaiting { $0 == g ? false : nil }; d.removeObject(forKey: s.key(g)) }
        clear()
        s.set(true, for: g); HoldAction.settle(g, lastPlayed: dec26, standard: true)
        check("hold action: a stored choice wins", s.stored(g) == true)
        clear()
        HoldAction.settle(g, lastPlayed: dec24, standard: true)
        let settled = s.stored(g)
        HoldAction.settle(g, lastPlayed: .now, standard: true)      // played today, settled again on a later start
        check("hold action: settled once and stored, stable after a new play", settled == true && s.stored(g) == true)
        clear()
        HoldAction.settle(g, lastPlayed: dec26, standard: true, hadOneGrammar: false)
        check("hold action: on 1.8.4, played 26 Dec, updates: stored at Left hold", s.stored(g) == true)

        // The feed doesn't say yet (an updating phone's cached feed): the first start's verdict kept.
        clear()
        HoldAction.settle(g, lastPlayed: nil, standard: nil)
        let unsettled = s.stored(g) == nil
        HoldAction.settle(g, lastPlayed: .now, standard: nil)       // a second start, still no feed: the first verdict stays
        HoldAction.settleWaiting { $0 == g ? true : nil }
        check("hold action: never played, started before the feed said: Left hold once it does", unsettled && s.stored(g) == true)
        clear()
        HoldAction.settle(g, lastPlayed: dec24, standard: nil)
        HoldAction.settle(g, lastPlayed: .now, standard: true)      // the next start has the feed: the first verdict, not today's
        check("hold action: a later start settles from the first start's verdict", s.stored(g) == true)
        clear()
        HoldAction.settle(g, lastPlayed: dec26, standard: nil, hadOneGrammar: true)
        HoldAction.settleWaiting { $0 == g ? true : nil }
        check("hold action: played 26 Dec on 1.9.1 or later, feed late: Right-click", s.stored(g) == false)
        clear()
        HoldAction.settle(g, lastPlayed: nil, standard: nil)
        s.set(false, for: g)                                        // chosen while waiting
        HoldAction.settleWaiting { $0 == g ? true : nil }
        check("hold action: a choice made while waiting wins", s.stored(g) == false)
        clear()
    }
}
#endif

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
