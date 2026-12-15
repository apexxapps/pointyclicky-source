// Twin: PlaySettings.swift
package app.apexx.pointyclicky.models

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.services.Prefs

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

    /** The engines that take a change mid-game (their syncSoundSettings rereads it,
     *  docs/SUBTITLES.md). Elsewhere the tickbox takes effect at the game's next start, and the
     *  in-game Settings say so (`live`). */
    val liveEngines = setOf("scumm", "sword1", "sword2", "queen", "kyra", "saga", "tony", "bladerunner", "stark", "dreamweb",
        "sky", "agos", "tinsel", "sci",   // 1.6.2: ScummVMKit/patches/*_live_subtitles.patch
        "toon")   // its own syncSoundSettings rereads it, films included (a player's SUBTITLES.PAK)
    /** Games in those engines where the tickbox does nothing mid-game: Simon 1's English talkie has
     *  no subtitles, KQ5 CD and GK2 none to switch, and LSL6 hires only shows or hides its text
     *  window when a save is restored. */
    val notLive = setOf("simon1", "kq5", "gk2", "lsl6hires")

    /** The tickbox changes this game at once (its engine rereads it mid-game). */
    fun live(game: Game): Boolean = game.engineID in liveEngines && game.id !in notLive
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

    /** The player's Black: plain black, no glow at all. */
    fun isBlack(level: Int) = level <= 0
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
