// Twin: MatcherTest.swift (-matcher-test), and walkthroughs/engine/matcher.py: the shared cases.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.hints.MatcherTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HintMatcherTest {
    /** walkthroughs/engine/matcher-cases.json, read from the checkout (never copied: one file,
     *  three twins). */
    @Test fun sharedCases() {
        val file = File("../../walkthroughs/engine/matcher-cases.json")
        assertTrue("the cases aren't at ${file.absolutePath}", file.exists())
        val log = MatcherTest.run(file.readText())
        println(log.joinToString("\n"))
        assertTrue(log.joinToString("\n"), log.last().endsWith("ALL PASS"))
    }
}
