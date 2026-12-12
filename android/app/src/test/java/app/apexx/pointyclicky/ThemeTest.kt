// Game themes from the game list (Theme.swift's `servedFiles` and `File.isValid`): the server's copy
// is read one theme at a time, and a malformed one costs only its own game.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.design.Theme
import app.apexx.pointyclicky.design.hex
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ThemeTest {
    private val bundled = File("../../PointyClicky/Resources/Themes")

    private fun theme(accent: String, extra: String? = null) = JSONObject(File(bundled, "theme-monkey2.json").readText())
        .put("accent", accent).apply { if (extra != null) put("extra", extra) }

    @Test fun everyBundledThemeReads() {
        val files = bundled.listFiles { f -> f.name.startsWith("theme-") }!!
        assertTrue(files.size >= 26)
        for (f in files) assertNotNull(f.name, Theme.parse(JSONObject(f.readText())))
    }

    @Test fun theFeedsThemesOneByOne() {
        val feed = JSONObject().put("games", org.json.JSONArray()).put("themes", JSONObject()
            .put("monkey2", theme("#123456"))
            .put("sky", theme("#12345"))          // a typo: not a colour
            .put("queen", theme("#123456", extra = "purple"))
            .put("lure", "not a theme"))
        val served = Theme.fromFeed(feed.toString())
        assertEquals(setOf("monkey2"), served.keys)
        assertEquals(hex("#123456"), served["monkey2"]!!.amber)
    }

    @Test fun noThemesInAnOlderListOrNoList() {
        assertTrue(Theme.fromFeed(JSONObject().put("games", org.json.JSONArray()).toString()).isEmpty())
        // The live list as it is now (11 Dec 2026: no palettes on the server yet): an empty `themes`.
        assertTrue(Theme.fromFeed(JSONObject().put("themes", JSONObject()).toString()).isEmpty())
        assertTrue(Theme.fromFeed(null).isEmpty())
        assertTrue(Theme.fromFeed("{ not json").isEmpty())
        assertNull(Theme.parse(JSONObject().put("accent", "#123456")))
    }
}
