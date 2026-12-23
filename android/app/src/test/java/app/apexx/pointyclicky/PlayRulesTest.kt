// Twin: PlayRules.swift, PlaySettings.swift (SoundSetting.moveToFiveSteps), PixelWidgets.swift (Overlay.clear), FightPad.swift
package app.apexx.pointyclicky

import app.apexx.pointyclicky.components.Edges4
import app.apexx.pointyclicky.components.Fight
import app.apexx.pointyclicky.components.overlayClear
import app.apexx.pointyclicky.design.PlayRules
import app.apexx.pointyclicky.models.SoundSetting
import app.apexx.pointyclicky.play.SidePanel
import app.apexx.pointyclicky.play.dialogUp
import app.apexx.pointyclicky.play.pauseMenuUp
import app.apexx.pointyclicky.services.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 1.6.5–1.6.8 rules a phone's play keeps (iOS has no XCTest target: these hold the Kotlin to
 *  the Swift's numbers). */
class PlayRulesTest {
    @Test fun actionsColumnGoesDownOnlyWhereItClearsHint() {
        // Five keys (Quicksave, Quickload, Skip, Type and Actions): 5 × 25 + 4 × 5 + 2 × 5.
        assertEquals(155f, PlayRules.actionsColumn(5), 0f)
        assertTrue(PlayRules.actionsDown(5, 155f))
        assertFalse(PlayRules.actionsDown(6, 155f))   // with Fight, a sixth: across
        // A Pixel 10a's play: the picture 216 tall, less 2 × hud and a key's 25 = 163.
        assertTrue(PlayRules.actionsDown(5, 216f - 28f - 25f))
        assertFalse(PlayRules.actionsDown(6, 216f - 28f - 25f))
    }

    @Test fun overlayKeepsClearOfEverySide() {
        // No safe area: the wide margin all round.
        assertEquals(Edges4(16f, 16f, 16f, 16f), overlayClear(Edges4(0f, 0f, 0f, 0f)))
        // A cutout at the left: its inset and a screen step, the same on the right (the wider side's
        // room on both, so a box is centred); a bar at the foot and its margin.
        assertEquals(Edges4(16f, 28f, 26f, 28f), overlayClear(Edges4(0f, 20f, 10f, 0f)))
    }

    @Test fun pauseMenuIsNotTheHintSheets() {
        assertTrue(pauseMenuUp(true, null, false, false, false, false))
        assertTrue(pauseMenuUp(true, SidePanel.Settings, false, false, false, false))
        assertFalse(pauseMenuUp(true, SidePanel.Hint, false, false, false, false))
        assertFalse(pauseMenuUp(true, null, true, false, false, false))
        assertFalse(pauseMenuUp(false, null, false, false, false, false))
    }

    /** iOS's PlayView `dialog`: a stuck start is a dialog (a mouse doesn't play under it); THE STORY SO
     *  FAR is one only once the card has gone, and until then nothing is. */
    @Test fun dialogIsIOSs() {
        assertTrue(dialogUp(false, stuck = true, false, false, false, booted = true, paused = false, panel = null))
        assertFalse(dialogUp(false, false, false, false, recap = true, booted = false, paused = true, panel = null))
        assertTrue(dialogUp(false, false, false, false, recap = true, booted = true, paused = false, panel = null))
        assertFalse(dialogUp(false, false, false, false, false, booted = true, paused = true, panel = SidePanel.Hint))
        assertTrue(dialogUp(false, false, false, false, false, booted = true, paused = false, panel = SidePanel.Settings))
        assertFalse(dialogUp(false, false, false, false, false, booted = true, paused = false, panel = null))
    }

    @Test fun fightKeysAreTheKeypads() {
        assertEquals(263, Fight.keycode(7))
        assertEquals('7'.code, Fight.ascii(7))
        assertEquals(listOf(7, 8, 9, 4, 5, 6, 1, 2, 3), Fight.KEYS)
    }

    @Test fun mixerMovesToFiveStepsOnce() {
        Prefs.start(FakePrefs(), FakePrefs())
        Prefs.set(SoundSetting.Channel.Music.key, 4)     // 1.6.5's 192
        Prefs.set(SoundSetting.Channel.Speech.key, 5)    // Full
        Prefs.set(SoundSetting.Channel.Effects.key, 2)   // 96: nearest 128
        SoundSetting.moveToFiveSteps()
        assertEquals(192, SoundSetting.volume(SoundSetting.Channel.Music))
        assertEquals(256, SoundSetting.volume(SoundSetting.Channel.Speech))
        assertEquals(128, SoundSetting.volume(SoundSetting.Channel.Effects))
        SoundSetting.moveToFiveSteps()                    // once only
        assertEquals(192, SoundSetting.volume(SoundSetting.Channel.Music))
        // Never set: the standard step, the old 192.
        Prefs.start(FakePrefs(), FakePrefs())
        assertEquals(192, SoundSetting.volume(SoundSetting.Channel.Music))
    }
}
