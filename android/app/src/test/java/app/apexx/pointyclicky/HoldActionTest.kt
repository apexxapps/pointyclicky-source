// Twin: PlaySettings.swift's HoldActionTest (`-sync-test`), case for case: Simon's consent rule
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.ControlsSetting
import app.apexx.pointyclicky.models.HoldAction
import app.apexx.pointyclicky.services.Prefs
import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HoldActionTest {
    private val day = 86_400L
    private val dec24 = HoldAction.ONE_GRAMMAR.minusSeconds(day / 2)
    private val dec26 = HoldAction.ONE_GRAMMAR.plusSeconds(day * 3 / 2)
    private val s = HoldAction.setting
    private val g = "sync-test-hold"

    @Before fun prefs() = Prefs.start(FakePrefs(), FakePrefs())

    private fun first(standard: Boolean, last: Instant?, had: Boolean = true) =
        HoldAction.first(standard, HoldAction.playedOneGrammar(last, had))
    private fun clear() { Prefs.remove(s.key(g)); HoldAction.settleWaiting { if (it == g) false else null }; Prefs.remove(s.key(g)) }

    @Test fun firstValue() {
        assertTrue("hold action: never played, a Left hold game starts at Left hold", first(true, null))
        assertTrue("hold action: last played 24 Dec, Left hold", first(true, dec24))
        assertFalse("hold action: last played 26 Dec on 1.9.1 or later, Right-click", first(true, dec26))
        assertTrue("hold action: last played 26 Dec on 1.8.4, updating, Left hold", first(true, dec26, had = false))
        assertTrue("hold action: a Right-click game starts at Right-click, played or not",
            listOf(null, dec24, dec26).all { last -> listOf(true, false).all { !first(false, last, it) } })
    }

    @Test fun settledOnceAndStored() {
        clear()
        s.set(true, g); HoldAction.settle(g, dec26, standard = true)
        assertTrue("hold action: a stored choice wins", s.stored(g) == true)
        clear()
        HoldAction.settle(g, dec24, standard = true)
        val settled = s.stored(g)
        HoldAction.settle(g, Instant.now(), standard = true)      // played today, settled again on a later start
        assertTrue("hold action: settled once and stored, stable after a new play", settled == true && s.stored(g) == true)
        clear()
        HoldAction.settle(g, dec26, standard = true, hadOneGrammar = false)
        assertTrue("hold action: on 1.8.4, played 26 Dec, updates: stored at Left hold", s.stored(g) == true)
        assertTrue("its key", s.key(g) == "play.game.hold.$g")
    }

    /** The feed doesn't say yet (an updating phone's cached feed): the first start's verdict kept. */
    @Test fun aStartBeforeTheFeedWaits() {
        clear()
        HoldAction.settle(g, null, standard = null)
        val unsettled = s.stored(g) == null
        HoldAction.settle(g, Instant.now(), standard = null)       // a second start, still no feed: the first verdict stays
        HoldAction.settleWaiting { if (it == g) true else null }
        assertTrue("hold action: never played, started before the feed said: Left hold once it does", unsettled && s.stored(g) == true)
        clear()
        HoldAction.settle(g, dec24, standard = null)
        HoldAction.settle(g, Instant.now(), standard = true)      // the next start has the feed: the first verdict, not today's
        assertTrue("hold action: a later start settles from the first start's verdict", s.stored(g) == true)
        clear()
        HoldAction.settle(g, dec26, standard = null, hadOneGrammar = true)
        HoldAction.settleWaiting { if (it == g) true else null }
        assertTrue("hold action: played 26 Dec on 1.9.1 or later, feed late: Right-click", s.stored(g) == false)
        clear()
        HoldAction.settle(g, null, standard = null)
        s.set(false, g)                                            // chosen while waiting
        HoldAction.settleWaiting { if (it == g) true else null }
        assertTrue("hold action: a choice made while waiting wins", s.stored(g) == false)
        clear()
        assertFalse("nothing left waiting", Prefs.has(HoldAction.WAITING_KEY))
    }

    /** Judged once at launch, before Controls is written (Android's twin of PointyClickyApp's order). */
    @Test fun noteLaunchJudgesOnce() {
        HoldAction.noteLaunch()
        assertFalse("a fresh install never had the one grammar", HoldAction.hadOneGrammar)
        Prefs.set(ControlsSetting.KEY, ControlsSetting.DIRECT); HoldAction.noteLaunch()
        assertFalse("kept: a later launch can't change it", HoldAction.hadOneGrammar)
        Prefs.remove(HoldAction.HAD_ONE_GRAMMAR_KEY); HoldAction.noteLaunch()
        assertTrue("Controls already there: 1.9.1 or later ran before", HoldAction.hadOneGrammar)
    }
}
