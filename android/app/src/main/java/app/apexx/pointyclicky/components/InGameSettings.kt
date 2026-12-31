// Twin: InGameSettings.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.SoundSetting
import app.apexx.pointyclicky.models.SubtitlesSetting
import app.apexx.pointyclicky.models.ScanlinesSetting
import app.apexx.pointyclicky.models.ControlsSetting
import app.apexx.pointyclicky.models.HoldAction
import app.apexx.pointyclicky.play.ControlsGuideColumns

/** The in-game Settings (13 Dec 2026; wireframe 31): what the play screen's cog opens, over
 *  the running game (the game plays on under it, its input held, so a change is heard and seen at
 *  once). Two tabs (PixelTabs): Options (the mixer, Behind the game, Scanlines, Subtitles) and
 *  Controls (Control style, Direct Touch | Trackpad, and the game's Hold action over the controls guide, worded for the one chosen). It always opens on Options (Simon's look, 13 Dec): PlayView holds
 *  the tab. Android plays on a phone only, so this is iOS's `.dialog` style, stacked (PlayView's
 *  settingsDialog): over the game like the pause menu (the Overlay law), as wide as every dialog in
 *  play (`Space.wideDialog`), a scrolling sheet; the tabs are its title (the gear, then Options |
 *  Controls in its bar: PixelDialog `tabs`), the side panel's two sections side by side inside, every
 *  name over its control. Its ✕ (or a tap on the dim) goes back to the game; every change applies as
 *  it's made, so there is nothing to confirm. (The big screen's beside and deck styles wait for the
 *  wide layouts: android/DECISIONS.md.) */
@Composable
fun InGameSettings(tab: SettingsTab, onTab: (SettingsTab) -> Unit, game: Game, voice: Boolean,
                   subtitles: SubtitlesSetting.Reach = SubtitlesSetting.Reach.Live,
                   applySound: () -> Unit, applySubtitles: () -> Unit, done: () -> Unit) {
    Overlay {
        PixelDialog(InGameSettingsWords.TITLE, width = Space.wideDialog, kind = OverlayKind.Sheet, close = done,
            tabs = { PixelTabs(listOf(SettingsTab.Options to InGameSettingsWords.OPTIONS, SettingsTab.Controls to InGameSettingsWords.CONTROLS), tab, onSelect = onTab) },
            icon = InGameSettingsWords.ICON) {
            Box(Modifier.fillMaxWidth()) {
                when (tab) {
                    SettingsTab.Options -> Options(voice, subtitles, applySound, applySubtitles)
                    SettingsTab.Controls -> ControlsPage(game)
                }
            }
        }
    }
}

/** Control style (Direct Touch | Trackpad) and the game's Hold action, each a setting as every other
 *  (SettingRow: its name, its steps, its line), laid out as the Options tab's (a phone's sheet: every
 *  name over its control, iOS's `namesOver` for the dialog style), over the guide, which follows both
 *  live. Hold action is this game's alone: only ever here, never in Setup. (iOS's Adventure Deck shows
 *  Hold action alone over the trackpad's guide: no deck on Android, a phone only.) */
@Composable
private fun ControlsPage(game: Game) {
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.panel) {
        SettingColumn(stacked = true, stackedGap = Space.screen) { s ->
            SettingRow(ControlsWords.TITLE, stacked = s, line = { ControlsLine() }) { ControlsSteps() }
            SettingRow(HoldActionWords.TITLE, stacked = s, line = { HoldActionLine(game.id) }) { HoldActionSteps(game.id) }
        }
        ControlsGuideColumns(game)
    }
}

/** The Settings' two tabs. */
enum class SettingsTab { Options, Controls }

/** A phone's sheet: Sound and Screen side by side, the same two sections as the iPad's side panel,
 *  every name over its control so both columns fit the sheet (learnt from the iPad's panel, Simon
 *  13 Dec 2026; the column rule, SettingColumn). A note runs across the sheet's whole width under the
 *  columns, never down one of them (14 Dec 2026: Settings whole on every phone). Every
 *  setting here is for every game, so no section says so. */
@Composable
private fun Options(voice: Boolean, subtitles: SubtitlesSetting.Reach, applySound: () -> Unit, applySubtitles: () -> Unit) {
    val theme = LocalTheme.current
    // Subtitles' Off | On can be changed: a copy with speech and subtitles to switch.
    val subtitlesEnabled = voice && subtitles != SubtitlesSetting.Reach.None
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ui(Space.screen)), Alignment.Top) {
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.header) {
                Section(InGameSettingsWords.SOUND)
                SettingColumn(stacked = true) { s -> SoundRows(voice = voice, stacked = s, apply = applySound) }
            }
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.header) {
                Section(InGameSettingsWords.SCREEN)
                SettingColumn(stacked = true) { s ->
                    SettingRow(BackdropWords.TITLE, stacked = s) { BackdropSteps() }
                    SettingRow(ScanlinesWords.TITLE, stacked = s) { ScanlinesSteps() }
                    SettingRow(SubtitlesWords.TITLE, enabled = subtitlesEnabled, stacked = s) { SubtitlesSteps(enabled = subtitlesEnabled, dimmedOff = voice, apply = applySubtitles) }
                }
            }
        }
        // Why Speech and Subtitles are dimmed; why Subtitles alone is (a copy whose voices have no
        // subtitles); or, in a game with voices whose engine reads Subtitles only as it starts, that a
        // change waits for then.
        if (!voice) PixelText(InGameSettingsWords.NO_VOICES, face = PixelFace.Small, color = theme.cream)
        else if (subtitles == SubtitlesSetting.Reach.None) PixelText(InGameSettingsWords.NO_SUBTITLES, face = PixelFace.Small, color = theme.cream)
        else if (subtitles == SubtitlesSetting.Reach.NextStart) PixelText(InGameSettingsWords.NEXT_START, face = PixelFace.Small, color = theme.muted)
    }
}

/** A part of the page: its word, small in the accent, and a dotted line to the edge. */
@Composable
private fun Section(title: String) {
    PixelHStack(Modifier.fillMaxWidth(), spacing = Space.header) {
        PixelText(title.uppercase(), face = PixelFace.Small, color = LocalTheme.current.amber)
        DottedLeader(Modifier.weight(1f))
    }
}

/** The settings' rows (13 Dec 2026: Subtitles a proper row, not an afterthought), every row
 *  the same space apart; anything that isn't a row (a note) runs across. iOS's SettingRows' grid:
 *  here the names' column is a fixed width (SettingRow), so the rows line up without one. */
@Composable
fun SettingRows(content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ui(Space.screen))) { content() }
}

/** The column rule (14 Dec 2026; docs/STYLE.md, "Settings"): within one column of settings (a
 *  section), every row has the same arrangement. Every name beside its control (SettingRows), or, if
 *  any row's control doesn't fit beside its name, every name over its control; names and controls
 *  share one left edge either way. The one place that decides: `stacked` forces names over (a phone's
 *  sheet); null, whichever fits the column's width (FirstThatFits, measured on `probe`: the rows
 *  without their notes, which wrap). `rows` builds the column's lines (SettingRow) for the arrangement
 *  it's given; anything else in it (a note) runs across. `stackedGap`: stacked, the space between
 *  lines where it isn't the rows' own (Setup's card, its notes close under their rows). */
@Composable
fun SettingColumn(stacked: Boolean? = null, stackedGap: Float? = null, probe: (@Composable () -> Unit)? = null,
                  rows: @Composable (stacked: Boolean) -> Unit) {
    @Composable fun arranged(over: Boolean) =
        if (over) Column(verticalArrangement = Arrangement.spacedBy(ui(stackedGap ?: Space.screen))) { rows(true) }
        else SettingRows { rows(false) }
    if (stacked != null) arranged(stacked)
    else FirstThatFits(Modifier.fillMaxWidth(), probe = { SettingRows { (probe ?: { rows(false) })() } },
        first = { arranged(false) }, then = { arranged(true) })
}

/** One setting, the one component that draws a setting (iOS's SettingLine and SettingName;
 *  docs/STYLE.md, "Settings"): its name, its control, then what it does (`line`, where it has one), in
 *  that order. Beside: the name in the first column (`Space.settingLabel`, a long name on two lines;
 *  `large`: Setup's reading type), dimmed with its control, the control beside it and the line under
 *  the control. `stacked` (SettingColumn decides, for the whole column): the name over its control at
 *  its own width and the line under it (the phone's in-game Settings). */
@Composable
fun SettingRow(name: String, enabled: Boolean = true, large: Boolean = false, stacked: Boolean = false,
               line: (@Composable () -> Unit)? = null, control: @Composable () -> Unit) {
    @Composable fun word(m: Modifier) = Box(m.alpha(if (enabled) 1f else DIMMED).clearAndSetSemantics {}) {
        PixelText(name, face = if (large) PixelFace.Ui else PixelFace.Small, color = LocalTheme.current.cream)
    }
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(ui(Space.tight))) { word(Modifier); control(); line?.invoke() }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(ui(if (large) Space.panel else Space.gap)), verticalAlignment = Alignment.CenterVertically) {
            word(Modifier.pixels(width = if (large) Space.settingLabelLarge else Space.settingLabel))
            if (line == null) control()
            else Column(verticalArrangement = Arrangement.spacedBy(ui(Space.tight))) { control(); line() }
        }
    }
}

/** The mixer's rows (SoundSetting): Music, Speech and Effects, each Off ▮▮▮ Full (PixelSteps, as
 *  Behind the game). In the in-game Settings, where the running game hears each change (`apply`),
 *  and Setup's While you play card. Without voices Speech is dimmed, untappable, shown at Off. */
@Composable
fun SoundRows(voice: Boolean = true, large: Boolean = false, stacked: Boolean = false, apply: () -> Unit = {}) {
    for ((word, channel, enabled) in listOf(
        Triple(SoundWords.MUSIC, SoundSetting.Channel.Music, true),
        Triple(SoundWords.SPEECH, SoundSetting.Channel.Speech, voice),
        Triple(SoundWords.EFFECTS, SoundSetting.Channel.Effects, true),
    )) SettingRow(word, enabled, large, stacked) {
        PixelSteps(SoundWords.OFF, SoundWords.FULL, if (enabled) SoundSetting.level(channel) else 0,
            label = word, enabled = enabled) { SoundSetting.set(channel, it); apply() }
    }
}

/** Subtitles' control (SubtitlesSetting): Off | On, the steps' two ends with no steps between, the
 *  chosen one lit. Dimmed (`enabled` false) it can't be changed and shows what the game does: On where
 *  the game has no voices (the words are the dialogue there), Off in a copy whose voices have no
 *  subtitles (`dimmedOff`). `apply` tells the running game at once. */
@Composable
fun SubtitlesSteps(enabled: Boolean = true, dimmedOff: Boolean = false, apply: () -> Unit = {}) {
    PixelStepsPair(SoundWords.OFF, SubtitlesWords.ON, if (enabled) SubtitlesSetting.on else !dimmedOff,
        label = SubtitlesWords.TITLE, enabled = enabled) { SubtitlesSetting.on = it; apply() }
}

/** The words (the wireframe's, signed off 13 Dec 2026; Controls Simon's, 13 Dec; the last line
 *  through the copy editor). */
object InGameSettingsWords {
    const val TITLE = "Settings"
    /** Its icon, the play screen's cog's: before its tabs where they are its title. */
    const val ICON = "gear"
    const val OPTIONS = "Options"
    const val CONTROLS = "Controls"
    const val SOUND = "Sound"
    const val SCREEN = "Screen"
    const val NO_VOICES = "No voices in this game: Speech is off, and its words always show."
    const val NEXT_START = "A change to Subtitles shows the next time this game starts."
    const val NO_SUBTITLES = "No subtitles in this copy: its lines are only spoken, so keep Speech on."
}

/** The mixer's words (the wireframe's, signed off 13 Dec 2026). */
object SoundWords {
    const val MUSIC = "Music"
    const val SPEECH = "Speech"
    const val EFFECTS = "Effects"
    const val OFF = "Off"
    const val FULL = "Full"
}

/** Scanlines' control (ScanlinesSetting): Off | Game | Everywhere, Subtitles' words in a row with a
 *  third between (PixelStepsChoice). CRTOverlay and UIScanlines read the same setting, so the running
 *  game and the app round it show a change at once. */
@Composable
fun ScanlinesSteps() {
    PixelStepsChoice(listOf(SoundWords.OFF, ScanlinesWords.GAME, ScanlinesWords.EVERYWHERE), ScanlinesSetting.where,
        label = ScanlinesWords.TITLE) { ScanlinesSetting.where = it }
}

/** Scanlines' words (through the copy editor, 14 Dec 2026). */
object ScanlinesWords {
    const val TITLE = "Scanlines"
    const val GAME = "Game"
    const val EVERYWHERE = "Everywhere"
}

/** Subtitles' words. */
object SubtitlesWords {
    const val TITLE = "Subtitles"
    const val ON = "On"
}

/** Controls' control (ControlsSetting): Direct Touch | Trackpad, Subtitles' kind of pair. TouchLayer
 *  reads the same setting, so the next touch plays the new way. */
@Composable
fun ControlsSteps() {
    PixelStepsPair(ControlsWords.DIRECT, ControlsWords.TRACKPAD, ControlsSetting.place(ControlsSetting.mode) == 1,
        label = ControlsWords.TITLE) { ControlsSetting.set(ControlsSetting.modeAt(if (it) 1 else 0)) }
}

/** What the chosen way does, in a line (the in-game Settings' Controls tab, under the switch),
 *  without its hold: the game's Hold action, the next setting, says what hold does there. */
@Composable
fun ControlsLine() {
    val theme = LocalTheme.current
    PixelText(ControlsWords.ways(ControlsSetting.mode), face = PixelFace.Small, color = theme.muted)
}

/** Control style's words (through the copy editor, 25 Dec 2026; the name, Simon's, 29 Dec 2026:
 *  "Controls" is the tab's). */
object ControlsWords {
    const val TITLE = "Control style"
    const val TRACKPAD = "Trackpad"
    const val DIRECT = "Direct Touch"
    const val TRACKPAD_WAYS = "Slide anywhere to move the pointer. Tap to click where it is."
    const val DIRECT_WAYS = "Tap to interact. Slide to explore."
    /** A way's line, without its hold (HoldActionWords says what a hold does). */
    fun ways(mode: Int): String = if (mode == ControlsSetting.DIRECT) DIRECT_WAYS else TRACKPAD_WAYS
}

/** Hold action's control (HoldAction): Right-click | Left hold for this game alone, Subtitles' kind of
 *  pair. TouchLayer reads the same setting as the next touch lands, and the guide under it follows. */
@Composable
fun HoldActionSteps(game: String) {
    PixelStepsPair(HoldActionWords.RIGHT, HoldActionWords.LEFT, HoldAction.leftButton(game),
        label = HoldActionWords.TITLE) { HoldAction.setting.set(it, game) }
}

/** What hold and tap then hold do now, in a line (under the switch). */
@Composable
fun HoldActionLine(game: String) {
    PixelText(if (HoldAction.leftButton(game)) HoldActionWords.LEFT_LINE else HoldActionWords.RIGHT_LINE,
        face = PixelFace.Small, color = LocalTheme.current.muted)
}

/** Hold action's words: every word on what a hold does lives here (Simon's own, 29 Dec 2026; Setup's
 *  note through the copy editor, 29 Dec 2026; two fingers', 1.10.0, too, added to Simon's lines). iOS's
 *  deck words (`holdShort`, `rightHoldShort`, `leftHoldShort`) have no twin: no deck. */
object HoldActionWords {
    const val TITLE = "Hold action"
    const val RIGHT = "Right-click"
    const val LEFT = "Left hold"
    const val RIGHT_HOLD = "Hold to right-click"
    /** Two fingers (TwoTap): the right button at either Hold action. */
    const val TWO_FINGER = "Two fingers at once are always the right button, at the pointer."
    const val RIGHT_LINE = "$RIGHT_HOLD. Tap, then hold to keep the left button down. $TWO_FINGER"
    const val LEFT_LINE = "Hold to keep the left button down. Tap, then hold to right-click. $TWO_FINGER"
    /** What a hold does, in a few words: the casting deck's first-use line (DeckSurface). At Left hold two
     *  fingers stay unsaid there (no room on one line); the Settings line says them. */
    const val RIGHT_HOLD_SHORT = "Hold or two-finger tap to right-click"
    const val LEFT_HOLD_SHORT = "Hold to keep the button down"
    fun holdShort(left: Boolean) = if (left) LEFT_HOLD_SHORT else RIGHT_HOLD_SHORT
    /** Setup's (While you play), under both ways to play: true for every game, whichever it starts at. */
    const val SETUP_NOTE = "In most games, a hold right-clicks and tap, then hold keeps the left button down. Each game's Hold action, in that game's own Settings, can swap the two. $TWO_FINGER The Hold action never changes them."
}
