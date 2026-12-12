// Twin: PlaySettings.swift
package app.apexx.pointyclicky.models

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.services.Prefs

/** The player's Subtitles (Setup and the pause menu; 6 Dec 2026): on unless turned off.
 *  Only a game with speech drops its words; ScummVM keeps the text of a game without (pt_host's
 *  ini, pt::engine::setSubtitles). In `prefs.xml` (moves to a new phone, as iOS's backup carries
 *  the key); watched through a snapshot counter, as BackdropSetting.glow. */
object SubtitlesSetting {
    const val KEY = "play.subtitles"
    var on: Boolean
        get() = seen.let { Prefs.boolOrNull(KEY) ?: true }
        set(v) { Prefs.set(KEY, v); seen++ }
    private var seen by mutableIntStateOf(0)

    /** The engines that take a change mid-game (their syncSoundSettings rereads it,
     *  docs/SUBTITLES.md). Elsewhere Setup's tickbox takes effect at the game's next start, so the
     *  pause menu leaves it out. */
    val liveEngines = setOf("scumm", "sword1", "sword2", "queen", "kyra", "saga", "tony", "bladerunner", "stark", "dreamweb",
        "sky", "agos", "tinsel", "sci")   // 1.6.2: ScummVMKit/patches/*_live_subtitles.patch
    /** Games in those engines where the tickbox does nothing mid-game: Simon 1's English talkie has
     *  no subtitles, KQ5 CD and GK2 none to switch, and LSL6 hires only shows or hides its text
     *  window when a save is restored. */
    val notLive = setOf("simon1", "kq5", "gk2", "lsl6hires")

    /** The pause menu's tickbox: a copy with speech (`voice`: the game's own flag or its files,
     *  Installer.Feature.Voice) in an engine that changes at once. */
    fun inPauseMenu(game: Game, voice: Boolean): Boolean = voice && game.engineID in liveEngines && game.id !in notLive
}

/** Behind the game (Setup and the pause menu; 6 Dec 2026): how much of the scene's glow
 *  fills the screen around a game, in steps from Black (0) to the full glow (`STEPS`, the default).
 *  AmbientBackdrop draws it, BackdropSteps sets it. In `prefs.xml` (moves to a new phone, as iOS's
 *  backup carries the key); watched through a snapshot counter (Twin's mapping: SharedPreferences
 *  tells no composable it changed). */
object BackdropSetting {
    const val KEY = "play.backdrop.glow"
    const val STEPS = 4
    var glow: Int
        get() = seen.let { Prefs.int(KEY) ?: STEPS }
        set(v) { Prefs.set(KEY, v); seen++ }
    private var seen by mutableIntStateOf(0)

    /** The player's Black: plain black, no glow at all. */
    fun isBlack(level: Int) = level <= 0
}
