// Twin: FreePuzzles.swift's count and Plus.swift's product rule (docs/GAME-PASS.md; iOS has no
// test of its own: android/DECISIONS.md, 29 Nov 2026), and the ledger's name as android/SERVER.md §4 gives it.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.hints.FreePuzzles
import app.apexx.pointyclicky.hints.Ledger
import app.apexx.pointyclicky.screens.PassWords
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FreePuzzlesTest {
    private lateinit var moving: FakePrefs
    private lateinit var staying: FakePrefs

    @Before fun fresh() {
        moving = FakePrefs(); staying = FakePrefs()
        Prefs.start(moving, staying)
        FreePuzzles.forget()
    }

    /** Three in each game, for good: a game never asked about has them all, and one game's count is not another's. */
    @Test fun threeAGame() {
        assertEquals(3, FreePuzzles.left("sky"))
        FreePuzzles.heard("sky", left = 2, of = 3, step = "a")
        assertEquals(2, FreePuzzles.left("sky"))
        assertEquals(3, FreePuzzles.left("monkey2"))
        assertTrue(FreePuzzles.isCounted("sky", "a"))
        assertFalse(FreePuzzles.isCounted("monkey2", "a"))
    }

    /** Spent: none left in this game and this isn't a puzzle already counted (asking again about one is free, always). */
    @Test fun spentButForTheCounted() {
        for ((left, step) in listOf(2 to "a", 1 to "b", 0 to "c")) FreePuzzles.heard("sky", left, 3, step)
        assertTrue(FreePuzzles.spent("sky", "d"))
        assertFalse(FreePuzzles.spent("sky", "b"))
        assertFalse(FreePuzzles.spent("monkey2", "d"))
    }

    /** The server's refusal (402 game_spent) with nothing heard before: the game is spent, its number the server's. */
    @Test fun usedUpByTheServer() {
        FreePuzzles.usedUp("sky", of = 2)
        assertEquals(0, FreePuzzles.left("sky"))
        assertEquals(2, FreePuzzles.of)
        assertTrue(FreePuzzles.spent("sky", "a"))
        FreePuzzles.usedUp("dig", of = null)
        assertEquals(2, FreePuzzles.of)
    }

    /** Kept across a launch, on this phone only (`device.xml`: the count is this device's), and the week's copy is dropped. */
    @Test fun keptOnThisPhone() {
        moving.edit().putString("freeWeek", """{"left": 0, "of": 3}""").apply()
        FreePuzzles.forget()
        FreePuzzles.heard("sky", left = 1, of = 3, step = "a")
        assertTrue(staying.contains("freePuzzles"))
        assertFalse(moving.contains("freePuzzles"))
        assertNull(moving.getString("freeWeek", null))
        FreePuzzles.forget()                                   // a new launch
        assertEquals(1, FreePuzzles.left("sky"))
        assertTrue(FreePuzzles.isCounted("sky", "a"))
    }

    /** The ledger's name: lowercase hex of SHA-256 over `pc-ledger-1:` and the phone's number (android/SERVER.md §4),
     *  which the server takes (16 to 64 of [A-Za-z0-9-]). */
    @Test fun theLedgersName() {
        val name = Ledger.name("9774d56d682e549c")
        assertEquals("f3d63621c0acaa6b03990552407b4067f1fa9febc91ce583508389b0d3d7db5d", name)
        assertTrue(Regex("^[A-Za-z0-9-]{16,64}$").matches(name))
    }

    /** One rule from a game's id to its pass's product and back (the server's passProduct, tools/passes/products.py). */
    @Test fun thePassesProduct() {
        assertEquals("app.apexx.pointyclicky.pass.monkey2", Plus.passID("monkey2"))
        assertEquals("monkey2", Plus.passGame("app.apexx.pointyclicky.pass.monkey2"))
        assertNull(Plus.passGame(Plus.productID))
    }

    /** The title bar's line, and the count spelled as iOS's NumberFormatter spells it. */
    @Test fun theWords() {
        assertEquals("3 free puzzles left in this game", PassWords.left(3))
        assertEquals("1 free puzzle left in this game", PassWords.left(1))
        assertEquals("No free puzzles left in this game", PassWords.left(0))
        assertEquals("You've used your three free puzzles in this game.", PassWords.used(3))
        assertEquals("You've used your free puzzle in this game.", PassWords.used(1))
        assertEquals("You have two free puzzles left in this game.", PassWords.stillLeft(2))
        assertEquals("You have one free puzzle left in this game.", PassWords.stillLeft(1))
        assertEquals("HINT PASS · £2.99", PassWords.passLabel("£2.99"))
        assertEquals("POINTYCLICKY+ · £2.99/month", PassWords.plusLabel("£2.99"))
        assertEquals("three puzzles in each game are free", PassWords.freeRule(3))
        assertEquals("one puzzle in each game is free", PassWords.freeRule(1))
    }
}
