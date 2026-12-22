// Twin: HintMatcher.swift's storedStory, SaveFiles.swift's Edition.mismatch, GameShortcut.swift (1.8.0).
package app.apexx.pointyclicky

import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.hints.HintMatcher
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.hints.Recorder
import app.apexx.pointyclicky.models.Edition
import app.apexx.pointyclicky.play.GameShortcut
import app.apexx.pointyclicky.play.pauseMenuUp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryTest {
    /** Nine steps in one chapter; a story on steps 2 and 9 (every few steps, as walkthroughs/STORY.md writes them). */
    private val book: HintBook = HintBook.decode(JSONObject()
        .put("game", "story-test").put("voice", "a voice")
        .put("chapters", JSONArray().put(JSONObject().put("id", "c1").put("title", "One").put("weight", 1.0)))
        .put("steps", JSONArray().apply {
            for (i in 1..9) put(JSONObject().put("id", "s$i").put("chapter", "c1").put("goal", "goal $i")
                .put("nudge", "n").put("hint", "h").put("solution", "s").apply {
                    if (i == 2 || i == 9) put("story", "story at $i")
                })
        }))

    private fun steps(vararg n: Int) = n.map { "s$it" }.toSet()
    private fun story(done: Set<String>, lost: Set<String> = emptySet()): String? =
        HintMatcher(book, Recorder.reading("story-test", Journal(done = done, lost = lost))).storedStory(5)

    @Test fun theNearestStoryWithinReachOfTheFurthestSettledStep() {
        assertNull(story(emptySet()))                                   // nothing done: nothing to tell
        assertNull(story(steps(1)))                                     // no story at or before s1
        assertEquals("story at 2", story(steps(1, 2, 3)))
        assertEquals("story at 2", story(steps(1, 2, 3, 4, 5, 6)))      // s2 is five steps back from s6: within reach
        assertNull(story(steps(1, 2, 3, 4, 5, 6, 7)))                   // six back: too far
        assertEquals("story at 9", story(steps(1, 2, 3, 4, 5, 6, 7, 8, 9)))
    }

    @Test fun aLostStepIsLeftOutOfTheRun() {
        // s2 lost: the run settled is s1, s3, and s2's story isn't among the steps counted.
        assertNull(story(steps(1, 3), lost = steps(2)))
    }

    @Test fun tooFarAheadOutOfOrderIsLeftToNudgeAI() {
        assertEquals("story at 2", story(steps(1, 2, 4, 5, 6, 7, 8)))  // s3 open, five done beyond it: still the book's
        assertNull(story(steps(1, 2, 4, 5, 6, 7, 8, 9)))                // six beyond: written live, when asked
    }

    @Test fun aSavesCopyDiffersOnlyByAFileBothName() {
        assertFalse(Edition.differs("a.dat 10\nb.dat 20", "a.dat 10\nb.dat 20"))
        assertTrue(Edition.differs("a.dat 10", "a.dat 11"))
        assertFalse(Edition.differs("a.dat 10", "a.dat 10\nvoxdisk1.bun 500"))   // a file mended in since
        assertTrue(Edition.differs("a.dat 10", "b.dat 10"))                    // nothing in common
        assertFalse(Edition.differs("pack.bun", "pack.bun\na.dat 10"))         // a cut pack, by name alone
    }

    @Test fun larrysSkipQuizHoldsCtrlAndAlt() {
        assertEquals(1, GameShortcut.CTRL); assertEquals(2, GameShortcut.ALT); assertEquals(4, GameShortcut.SHIFT)   // common/keyboard.h
        val skip = GameShortcut.of("lsl1sci").single()
        assertEquals(120, skip.code); assertEquals(GameShortcut.CTRL or GameShortcut.ALT, skip.modifiers)   // script 720 asks Ctrl as well as Alt+X
        assertTrue(GameShortcut.of("monkey").isEmpty())
    }

    @Test fun noPauseMenuUnderTheStorySoFar() {
        assertFalse(pauseMenuUp(true, null, false, false, false, false, recap = true))
        assertTrue(pauseMenuUp(true, null, false, false, false, false, recap = false))
    }
}
