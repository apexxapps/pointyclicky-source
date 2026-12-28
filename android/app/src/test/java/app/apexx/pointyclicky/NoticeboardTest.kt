// Twin: Noticeboard.swift's reading of the board, its version rules and its sessions (docs/NOTICES.md,
// "One card a session"; iOS has no test of its own: its proof is the Simulator's, android/DECISIONS.md, 26 Dec 2026).
package app.apexx.pointyclicky

import app.apexx.pointyclicky.services.Board
import app.apexx.pointyclicky.services.BoardAction
import app.apexx.pointyclicky.services.Noticeboard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NoticeboardTest {
    @Test fun versionsCompareByNumber() {
        assertEquals(-1, Noticeboard.compare("1.9.1", "1.9.10"))
        assertEquals(0, Noticeboard.compare("1.9", "1.9.0"))
        assertEquals(1, Noticeboard.compare("2.0.0", "1.99.99"))
    }

    @Test fun versionRules() {
        assertTrue(Noticeboard.matches("1.9.1", "1.9.1"))
        assertFalse(Noticeboard.matches("1.9.2", "1.9.1"))
        assertTrue(Noticeboard.matches("1.8.4", "<1.9.0"))
        assertFalse(Noticeboard.matches("1.9.0", "<1.9.0"))
        assertTrue(Noticeboard.matches("1.9.0", "<=1.9.0"))
        assertTrue(Noticeboard.matches("1.9.0", ">=1.8.0"))
        assertTrue(Noticeboard.matches("1.9.0", "≥1.9.0"))
        assertFalse(Noticeboard.matches("1.8.0", ">1.8.0"))
    }

    @Test fun aNoticeAndTheLatest() {
        val b = Board.read("""{"latest":{"ios":"1.9.2","android":"1.9.2","notes":["a","b"]},
            "notice":{"id":7,"text":{"en":"Hello","de":"Hallo"},"until":"2027-01-15","cover":"loom",
            "to":{"platform":"android","has":["kq7"]},
            "buttons":[{"label":"Not now","do":"close"},{"label":"Later","do":"snooze","days":2}]}}""")!!
        val latest = b.latest!!
        assertEquals("1.9.2", latest.android)
        assertNull(latest.buttons)                    // left out: the card's own Not now and Update
        val n = b.notice!!
        assertEquals(7, n.id)
        assertEquals("Hello", n.text.byLanguage["en"])
        assertEquals("Hallo", n.text.byLanguage["de"])
        assertEquals(Instant.parse("2027-01-15T00:00:00Z"), n.until)
        assertEquals(BoardAction.Close, n.buttons[0].action)
        assertEquals(BoardAction.Snooze(2.0), n.buttons[1].action)
        assertFalse(n.buttons[1].action.answers)
        assertTrue(n.buttons[0].action.answers)
    }

    @Test fun withoutUntilThereIsNoNotice() {
        val b = Board.read("""{"notice":{"id":7,"text":"x","buttons":[{"label":"OK","do":"close"}]}}""")!!
        assertNull(b.notice)
    }

    @Test fun whatThisBuildCantDoIsUnknown() {
        val b = Board.read("""{"notice":{"id":8,"text":"x","until":"2027-01-15T09:00:00Z","buttons":[
            {"label":"a","do":"teleport"},{"label":"b","do":"setup","section":"nowhere"}]}}""")!!
        assertTrue(b.notice!!.buttons.all { it.action is BoardAction.Unknown })
        val snooze = Board.read("""{"notice":{"id":9,"text":"x","until":"2027-01-15","buttons":[{"label":"a","do":"snooze"}]}}""")!!
        assertTrue(snooze.notice!!.buttons[0].action is BoardAction.Unknown)     // no days
    }

    @Test fun aMoreSheetOneLevelDeep() {
        val b = Board.read("""{"notice":{"id":10,"text":"x","until":"2027-01-15","buttons":[
            {"label":"More","do":"more","title":"T","text":["p1","p2"],"cover":"sky",
             "buttons":[{"label":"Setup","do":"setup","section":"controls"},{"label":"Try","do":"play","id":"sky"}]}]}}""")!!
        val more = b.notice!!.buttons[0].action as BoardAction.More
        assertEquals(2, more.sheet.text.size)
        assertEquals(BoardAction.Setup("controls"), more.sheet.buttons!![0].action)
        assertFalse(more.answers)
    }

    @Test fun theClearBoard() {
        val b = Board.read("{}")
        assertNotNull(b)
        assertNull(b!!.notice); assertNull(b.latest)
        assertNull(Board.read("not json"))
    }

    @Test fun aSessionIsThirtyMinutesAway() {
        val gap = 30 * 60.0
        assertFalse(Noticeboard.newSessionAfter(null, 10_000, gap))           // never away: a cold open is its own
        assertFalse(Noticeboard.newSessionAfter(10_000, 10_000 + 29 * 60, gap))
        assertTrue(Noticeboard.newSessionAfter(10_000, 10_000 + 30 * 60, gap))
    }
}
