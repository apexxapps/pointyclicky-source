// Twin: PlaySettings.swift
package app.apexx.pointyclicky.models

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.play.ControlsGuide
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Usage
import java.time.Instant

/** The player's Subtitles (Setup and the in-game Settings; 6 Dec 2026): on unless turned off.
 *  Only a game with speech drops its words; ScummVM keeps the text of a game without (pt_host's
 *  ini, pt::engine::setSubtitles), and with Speech at Off the words show whatever this says (`shown`). In `prefs.xml` (moves to a new phone, as iOS's backup carries
 *  the key); watched through a snapshot counter, as BackdropSetting.glow. */
object SubtitlesSetting {
    const val KEY = "play.subtitles"
    var on: Boolean
        get() = seen.let { Prefs.boolOrNull(KEY) ?: true }
        set(v) { Prefs.set(KEY, v); seen++ }
    private var seen by mutableIntStateOf(0)

    /** What the game is told: the player's choice, or on while Speech is at Off (never both silent
     *  and wordless). */
    val shown: Boolean get() = on || SoundSetting.level(SoundSetting.Channel.Speech) == 0

    /** What Off | On does in a copy with speech (docs/SUBTITLES.md), for the in-game Settings: changes it
     *  at once; at the game's next start (they say so); or nothing, because the copy has no subtitles
     *  (they dim the row at Off and say so). */
    enum class Reach { Live, NextStart, None }

    /** The engines that take a change mid-game (their syncSoundSettings rereads it,
     *  docs/SUBTITLES.md). Elsewhere Off | On takes effect at the game's next start. */
    val liveEngines = setOf("scumm", "sword1", "sword2", "queen", "kyra", "saga", "tony", "bladerunner", "stark", "dreamweb",
        "sky", "agos", "tinsel", "sci",   // 1.6.2: ScummVMKit/patches/*_live_subtitles.patch
        "toon")   // its own syncSoundSettings rereads it, films included (a player's SUBTITLES.PAK)
    /** Games in those engines with no subtitles to switch: KQ5 CD (SCI1.0 ignores the setting) and
     *  GK2 (its films have none). */
    val none = setOf("kq5", "gk2")
    /** Simon 1's English and German talkies: ScummVM turns their subtitles off whatever the setting
     *  (AGOSEngine::init and our agos_live_subtitles.patch: "don't have full subtitles"); its other
     *  languages take a change at once. The engine goes by the language it starts in
     *  (Library.startLanguage, else ScummVM's default "en"), which is the language played here. */
    val noneIn = mapOf("simon1" to setOf("en", "de"))
    /** LSL6 hires only shows or hides its text window when a save is restored. */
    val nextStart = setOf("lsl6hires")

    /** What Off | On does in this game, played in this language. */
    fun reach(game: Game, language: GameLanguage): Reach {
        if (game.id in none || noneIn[game.id]?.contains(language.code) == true) return Reach.None
        return if (game.engineID in liveEngines && game.id !in nextStart) Reach.Live else Reach.NextStart
    }
}

/** The sound mixer (the in-game Settings and Setup's While you play; 13 Dec 2026): Music,
 *  Speech and Effects, one setting for every game, each in steps from Off (0) to Full (`STEPS`), as
 *  Behind the game's: every stepped control's five levels (PixelSteps.TOP). The running game hears a
 *  change at once (pt::engine::setVolumes) and every game starts with it (pt_host's ini). In
 *  `prefs.xml` (moves to a new phone, as iOS's backup carries the keys), watched through a snapshot
 *  counter, as BackdropSetting.glow. */
object SoundSetting {
    enum class Channel(val raw: String) {
        Music("music"), Speech("speech"), Effects("effects");
        val key get() = "play.sound.$raw"
    }
    const val STEPS = PIXEL_STEPS_TOP
    /** Before the player sets one: ScummVM's 192, the volume every game had until 1.6.5. */
    const val STANDARD = 3
    /** ScummVM's volume (0 to 256) at each step: 0, 25, 50, 75 and 100%, the old 192 at 75%.
     *  iOS's twin: PlaySettings.swift, the same table. */
    val volumes = listOf(0, 64, 128, 192, 256)
    private var seen by mutableIntStateOf(0)

    fun level(c: Channel): Int = seen.let { (Prefs.int(c.key) ?: STANDARD).coerceIn(0, STEPS) }
    fun set(c: Channel, level: Int) { Prefs.set(c.key, level); seen++ }
    fun volume(c: Channel): Int = volumes[level(c)]

    /** iOS 1.6.5's mixer had four middle steps (0 to 5: 0, 48, 96, 144, 192, 256); every stepped
     *  control now has three (13 Dec 2026). Once, at launch: each stored step to the new step nearest
     *  its old volume, so 192 stays 192 and Full stays Full. No Android release had the six-level
     *  mixer, so here it only marks itself done; it is kept as iOS's twin (a phone restored from a
     *  backup made by a debug build, or a later port, meets the same rule). */
    fun moveToFiveSteps() {
        if (Prefs.bool(FIVE_STEPS)) return
        val old = listOf(0, 1, 2, 2, 3, 4)
        for (c in Channel.entries) Prefs.int(c.key)?.let { n -> Prefs.set(c.key, old[n.coerceIn(0, old.size - 1)]) }
        Prefs.set(FIVE_STEPS, true)
        seen++
    }
    private const val FIVE_STEPS = "play.sound.fiveSteps"

    /** The game's start: the three volumes for pt_host's ini, with Speech at Off muted there too. */
    val ini: Map<String, String> get() = buildMap {
        put("music_volume", "${volume(Channel.Music)}"); put("speech_volume", "${volume(Channel.Speech)}"); put("sfx_volume", "${volume(Channel.Effects)}")
        if (level(Channel.Speech) == 0) put("speech_mute", "true")
    }
}

/** Every stepped control's top (iOS's PixelSteps.top: `PIXEL_STEPS_MIDDLE` steps between the two
 *  ends, so five levels, 0, 25, 50, 75 and 100%; 13 Dec 2026). */
const val PIXEL_STEPS_MIDDLE = 3
const val PIXEL_STEPS_TOP = PIXEL_STEPS_MIDDLE + 1

/** Behind the game (Setup and the in-game Settings; 6 Dec 2026): how much of the scene's glow
 *  fills the screen around a game, in steps from Black (0) to the full glow (`STEPS`, the default).
 *  AmbientBackdrop draws it, BackdropSteps sets it. In `prefs.xml` (moves to a new phone, as iOS's
 *  backup carries the key); watched through a snapshot counter (Twin's mapping: SharedPreferences
 *  tells no composable it changed). */
object BackdropSetting {
    const val KEY = "play.backdrop.glow"
    const val STEPS = PIXEL_STEPS_TOP
    var glow: Int
        get() = seen.let { Prefs.int(KEY) ?: STEPS }
        set(v) { Prefs.set(KEY, v); seen++ }
    private var seen by mutableIntStateOf(0)
}

/** Scanlines (the in-game Settings and Setup; 14 Dec 2026, after a player asked to turn them
 *  off in Sam & Max), three ways since the same day: Off | Game | Everywhere. Game, the standard: the
 *  CRT look over every game, a faint line per game row and a soft vignette (CRTOverlay). Everywhere:
 *  that, and a faint line per UI pixel row over the whole app (UIScanlines; the scanline law,
 *  docs/STYLE.md). One setting for every game, shown at once. In `prefs.xml` (moves to a new phone,
 *  as iOS's backup carries the key; android/DECISIONS.md); watched through a snapshot counter. */
object ScanlinesSetting {
    /** Where the lines are: `OFF`, `GAME` or `EVERYWHERE` (a level, as the steps count). */
    const val KEY = "play.scanlines.where"
    const val OFF = 0
    const val GAME = 1
    const val EVERYWHERE = 2
    /** The standard: the two-way switch's choice carried over (its On is Game, its Off is Off), else
     *  Game, so nobody's look changes. (No Android release had the two-way switch: iOS's twin.) */
    val standard: Int get() = if (Prefs.boolOrNull(TWO_WAY) == false) OFF else GAME
    private const val TWO_WAY = "play.scanlines"
    var where: Int
        get() = seen.let { Prefs.int(KEY) ?: standard }
        set(v) { Prefs.set(KEY, v); seen++ }
    private var seen by mutableIntStateOf(0)
}

/** Controls (the in-game Settings' Controls tab and Setup; 25 Dec 2026): Direct Touch
 *  (DirectTouch) or the Trackpad, one setting for every game, taken from the next touch.
 *
 *  Who gets which (`settle`, at the first launch of 1.9.0, before anything else writes): a new
 *  player Direct Touch, everyone who has opened an earlier version the Trackpad they know. Written
 *  once, so it never flips later; the one-time card on the shelf (TouchIntro) teaches the first and
 *  invites the second. In `prefs.xml` (moves to a new phone, as iOS's backup carries the key);
 *  watched through a snapshot counter (TouchLayer, the Settings' pair and the guide read it). */
object ControlsSetting {
    const val KEY = "play.controls"
    /** Its two choices as stored (Settings show Direct Touch | Trackpad, `place`). */
    const val TRACKPAD = 0
    const val DIRECT = 1
    /** Unset is the Trackpad: `settle` always writes it at launch, and nobody's play changes unasked. */
    val mode: Int get() = seen.let { Prefs.int(KEY) ?: TRACKPAD }
    val isDirect: Boolean get() = mode == DIRECT
    fun set(mode: Int) { Prefs.set(KEY, mode); seen++ }
    private var seen by mutableIntStateOf(0)

    /** Direct Touch | Trackpad: a stored mode's place in the pair, and back. */
    fun place(mode: Int): Int = if (mode == DIRECT) 0 else 1
    fun modeAt(place: Int): Int = if (place == 0) DIRECT else TRACKPAD

    /** The first launch of this version: Controls written once, Direct Touch for a new player, the
     *  Trackpad for anyone who opened an earlier one (`returning`), and the card each is to see. */
    fun settle() {
        if (Prefs.has(KEY)) return
        val old = returning
        set(if (old) TRACKPAD else DIRECT)
        if (Prefs.string(TouchIntro.KEY) == null) Prefs.set(TouchIntro.KEY, if (old) TouchIntro.EXISTING else TouchIntro.NEW)
    }

    /** Someone has opened an earlier version here: a mark every version since the first leaves on
     *  its first launch, read before this launch writes any of them. The game list (Feed: its file
     *  and tag), the free-game pick done (Installer), the usage install number, the library's file,
     *  or a game's folder. */
    val returning: Boolean get() {
        if (listOf(Feed.ETAG_KEY, Installer.WELCOME_KEY, Usage.KEY).any { Prefs.has(it) }) return true
        if (listOf(Feed.catalogFile, LibraryStore.file).any { it.exists() }) return true
        return Paths.games.list()?.any { !it.startsWith(".") } == true
    }
}

/** Where a setting lives says whose it is (28 Dec 2026): one that Setup shows is GLOBAL, one
 *  setting for every game, even where the in-game Settings show it too (Sound, Subtitles, Scanlines,
 *  Behind the game, Controls: keys `play.*`); one shown ONLY in a game's own Settings is PER GAME,
 *  kept here, its key `play.game.<setting>.<game id>`. A per-game setting the player hasn't set reads
 *  its game's default, so a default can change later in one place. In `prefs.xml` (moves to a new
 *  phone, as iOS's backup carries the keys: android/DECISIONS.md); watched through a snapshot counter
 *  (the switch, its line and the guide read it). Booleans only: the one per-game setting so far is one. */
class PerGameSetting(
    /** The setting's name in its keys. */
    val name: String,
    /** This game's value until the player sets one. */
    val standard: (game: String) -> Boolean,
) {
    fun key(game: String): String = "play.game.$name.$game"
    fun value(game: String): Boolean = stored(game) ?: standard(game)
    fun set(value: Boolean, game: String) { Prefs.set(key(game), value); seen++ }
    /** The player's own value, or one stored for them; null while the game's default stands. */
    fun stored(game: String): Boolean? = seen.let { Prefs.boolOrNull(key(game)) }
    private var seen by mutableIntStateOf(0)
}

/** Hold action (Simon, 28-29 Dec 2026), the one per-game choice in the one grammar (TrackpadTouch,
 *  DirectTouch): Right-click (a hold right-clicks, a tap then hold keeps the left button down) or Left
 *  hold (flipped: a hold keeps the left button down, a tap then hold right-clicks). Every game shows
 *  it (in-game Settings, Controls tab: never Setup) and keeps the player's choice; until they choose,
 *  a game plays its feed's default: Left hold where the held button is the game's main verb (the
 *  coin in The Curse of Monkey Island and Full Throttle, Myst's levers: the feed's controls `flipped`,
 *  by family, ControlsGuide), Right-click elsewhere. The touch layers read it as each touch lands.
 *
 *  Nobody's hold changes from what they last had (Simon's consent rule, 29 Dec 2026): a game whose
 *  default is Left hold starts at Right-click only where its player has had the one grammar's hold in
 *  it: this phone ran 1.9.1 or later before (`hadOneGrammar`) and last played the game since 1.9.1's
 *  release (`ONE_GRAMMAR`). Anyone else (a phone coming from 1.8.x, a game not played since) starts at
 *  Left hold, what they last had. Settled once, as the game starts (`settle`, before that start counts
 *  as played), and stored as the player's value, so a later play can't move it. A start before any
 *  feed has said which games start at Left hold (every updating phone's first, on a feed from before
 *  `flipped`) keeps its verdict (`WAITING_KEY`) until a feed does (`settleWaiting`). */
object HoldAction {
    /** True for Left hold. */
    val setting = PerGameSetting("hold") { ControlsGuide.flippedByDefault(it) }
    /** This game's hold keeps the left button down now. */
    fun leftButton(game: String): Boolean = setting.value(game)

    /** 1.9.1's release, 25 Dec 2026 00:00 UTC: from then a hold right-clicked in every game. */
    val ONE_GRAMMAR: Instant = Instant.ofEpochSecond(1_798_156_800)

    /** This phone had run 1.9.1 or later before it first ran this version: Controls (written by
     *  every version since the one grammar's, ControlsSetting.settle) was there already. Judged once,
     *  at launch before Controls is written (`noteLaunch`), and kept, so a later launch can't change it. */
    const val HAD_ONE_GRAMMAR_KEY = "play.hold.hadOneGrammar"
    val hadOneGrammar: Boolean get() = Prefs.bool(HAD_ONE_GRAMMAR_KEY)

    /** At launch, before ControlsSetting.settle writes Controls: `hadOneGrammar` judged, the first time. */
    fun noteLaunch() {
        if (Prefs.has(HAD_ONE_GRAMMAR_KEY)) return
        Prefs.set(HAD_ONE_GRAMMAR_KEY, Prefs.has(ControlsSetting.KEY))
    }

    /** Its player has had the one grammar's hold in this game: what the first value turns on. */
    fun playedOneGrammar(lastPlayed: Instant?, hadOneGrammar: Boolean): Boolean =
        hadOneGrammar && (lastPlayed?.let { !it.isBefore(ONE_GRAMMAR) } ?: false)

    /** What a game starts at for a player who hasn't chosen: its default, except Right-click where
     *  the default is Left hold but its player has had the one grammar's hold in it. */
    fun first(standard: Boolean, playedOneGrammar: Boolean): Boolean = standard && !playedOneGrammar

    /** Games started before a feed said their default: game → `playedOneGrammar` as judged at the
     *  first such start, before it counted as played (a JSON object in prefs.xml). */
    const val WAITING_KEY = "play.hold.waiting"
    private var waiting: Map<String, Boolean>
        get() = Prefs.string(WAITING_KEY)?.let { runCatching {
            val o = org.json.JSONObject(it); o.keys().asSequence().associateWith { k -> o.getBoolean(k) }
        }.getOrNull() } ?: emptyMap()
        set(v) = Prefs.set(WAITING_KEY, if (v.isEmpty()) null else org.json.JSONObject(v).toString())

    /** As a game starts, before it is marked played (`lastPlayed`: when it last was): its Hold action
     *  settled and stored, once (`standard`: the feed's default, null while no feed has said; then the
     *  verdict waits for one). `hadOneGrammar` is for HoldActionTest. */
    fun settle(game: String, lastPlayed: Instant?, standard: Boolean?, hadOneGrammar: Boolean = this.hadOneGrammar) {
        if (setting.stored(game) != null) return
        val w = waiting
        val verdict = w[game] ?: playedOneGrammar(lastPlayed, hadOneGrammar)
        if (standard != null) {
            setting.set(first(standard, verdict), game)
            if (game in w) waiting = w - game
        } else if (game !in w) {
            waiting = w + (game to verdict)
        }
    }

    /** A feed has arrived: every game waiting for it settled from the verdict kept at its first start
     *  (`standard`: the feed's default, ControlsGuide.flippedByDefaultKnown; null leaves it waiting). */
    fun settleWaiting(standard: (String) -> Boolean? = { ControlsGuide.flippedByDefaultKnown(it) }) {
        val left = waiting.toMutableMap()
        if (left.isEmpty()) return
        for ((game, verdict) in waiting) {
            val s = standard(game) ?: continue
            if (setting.stored(game) == null) setting.set(first(s, verdict), game)
            left.remove(game)
        }
        waiting = left
    }
}

/** The Left hold card (29 Dec 2026, 1.10.0): a game whose default is Left hold (the feed's
 *  `flipped`) that opens at Right-click (kept by the consent rule: played on 1.9.1-1.9.3, or chosen)
 *  asks once whether to switch, since at Right-click its coin can't open on a thing carried (The Curse
 *  of Monkey Island's bottle). Answered either way, never again in that game (HoldAskCard). The games
 *  asked are kept in prefs.xml, a JSON list: they move to a new phone with the player's choices. */
object HoldAsk {
    const val KEY = "play.hold.asked"
    private val asked: List<String>
        get() = Prefs.string(KEY)?.let { runCatching { Json.strings(org.json.JSONArray(it)) }.getOrNull() } ?: emptyList()

    /** As the game opens: ask now? (`-hold-ask`, debug: always, for the card's look.) */
    fun due(game: String): Boolean {
        if (DevArgs.has("-hold-ask")) return true
        return ControlsGuide.flippedByDefaultKnown(game) == true && !HoldAction.leftButton(game) && game !in asked
    }

    /** The player's answer: Left hold (`left`) or Right-click kept; either way it's asked no more. */
    fun answer(game: String, left: Boolean) {
        if (left) HoldAction.setting.set(true, game)
        if (game !in asked) Prefs.set(KEY, org.json.JSONArray(asked + game).toString())
    }
}

/** The one-time card on the shelf that tells a player about Direct Touch (25 Dec 2026;
 *  never over a game): "How to play" for a new player, an invitation for one who knows the
 *  trackpad. Which is written once with Controls (ControlsSetting.settle); shown, it's done. In
 *  `prefs.xml`, with Controls. */
object TouchIntro {
    const val KEY = "touchIntro"
    const val NEW = "new"
    const val EXISTING = "existing"
    const val DONE = "done"

    /** The card still to show, if any. A debug build shows it only with `-touch-intro new|existing`
     *  (once a launch, whatever was shown before), so screenshot rigs and Twin's fresh installs
     *  aren't covered. */
    val due: String? get() {
        if (BuildConfig.DEBUG) {
            val v = DevArgs.value("-touch-intro")
            return if ((v == NEW || v == EXISTING) && !debugShown) v else null
        }
        val v = Prefs.string(KEY)
        return if (v == NEW || v == EXISTING) v else null
    }
    fun shown() {
        if (BuildConfig.DEBUG) debugShown = true
        Prefs.set(KEY, DONE)
    }
    private var debugShown = false
}
