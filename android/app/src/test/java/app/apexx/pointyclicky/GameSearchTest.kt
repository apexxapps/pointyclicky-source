// Twin: GameSearch.swift's rules (the search's cases are content/search-cases.json, the download names' content/guess-cases.json, shared with
// iOS's MatcherTest.swift and the site; the shelf's order and the type box's field and keys are
// held here alone: android/DECISIONS.md), Typing.swift's field and keys.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.AskList
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Downloads
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameSearch
import app.apexx.pointyclicky.play.GameKey
import app.apexx.pointyclicky.play.TypeField
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GameSearchTest {
    private fun finds(query: String, title: String, also: String = "") =
        GameSearch.matches(GameSearch.name(title, also), GameSearch.words(query))

    /** The search rule's shared cases (content/search-cases.json): the file iOS's `-sync-test`
     *  (MatcherTest.swift, matcher-test.txt) and the site's search (site/build.py `check_search`)
     *  answer to, so the three can't drift. A case is added there, never here. */
    @Test fun aSearchFindsItsGame() {
        val file = File("../../content/search-cases.json")
        assertTrue("the search cases aren't at ${file.absolutePath}", file.exists())
        val root = JSONObject(file.readText())
        val words = root.getJSONArray("words"); val found = root.getJSONArray("finds")
        assertTrue(words.length() > 0 && found.length() > 0)
        for (i in 0 until words.length()) {
            val c = words.getJSONObject(i); val q = c.getString("q")
            val want = c.getJSONArray("words").let { a -> (0 until a.length()).map(a::getString) }
            assertEquals("the words of \"$q\"", want, GameSearch.words(q))
        }
        for (i in 0 until found.length()) {
            val c = found.getJSONObject(i); val q = c.getString("q"); val title = c.getString("title")
            assertEquals("\"$q\" finds $title", c.getBoolean("finds"), finds(q, title, c.optString("also")))
        }
    }

    /** Download file names to games (Downloads.guess): content/guess-cases.json, the file iOS's
     *  `-sync-test` (MatcherTest.swift's `guessCases`) answers to. A null game is "none of ours",
     *  the answer for a game we don't play (never another game's name). The game list is the
     *  checkout's (content/details.json, given to Catalog as the feed it would have read). */
    @Test fun aDownloadsNameIsItsGame() {
        val file = File("../../content/guess-cases.json")
        assertTrue("the guess cases aren't at ${file.absolutePath}", file.exists())
        val base = java.nio.file.Files.createTempDirectory("guess").toFile()
        val before = runCatching { Paths.appSupport }.getOrNull()
        try {
            Paths.appSupport = base
            val details = File("../../content/details.json")
            Feed.catalogFile.parentFile!!.mkdirs()
            Feed.catalogFile.writeText(JSONObject().put("wall", JSONArray()).put("games", JSONObject(details.readText()).getJSONArray("games")).toString())
            Catalog.reload()
            val cases = JSONObject(file.readText()).getJSONArray("cases")
            assertTrue(cases.length() > 0)
            val failed = (0 until cases.length()).map(cases::getJSONObject).mapNotNull { c ->
                val name = c.getString("name"); val want = if (c.isNull("game")) null else c.getString("game")
                val got = Downloads.guess(name)?.id
                if (got == want) null else "$name is ${got ?: "none of ours"}, expected ${want ?: "none of ours"}"
            }
            assertTrue(failed.joinToString("\n"), failed.isEmpty())
        } finally {
            base.deleteRecursively()
            before?.let { Paths.appSupport = it }
            Catalog.reload()
        }
    }

    /** Numbers in counting order, as Swift's `.numeric` compare. */
    @Test fun numbersCount() {
        assertTrue(GameSearch.counting("gobliins 2", "goblins quest 3") < 0)
        assertTrue(GameSearch.counting("space quest 2", "space quest 10") < 0)
        assertTrue(GameSearch.counting("7th guest", "11th hour") < 0)
        assertEquals(0, GameSearch.counting("loom", "loom"))
        assertTrue(GameSearch.counting("loom", "loom 2") < 0)
    }

    /** The whole supported list in the shelf's order (content/details.json, where the game list is
     *  built from): articles set aside, no game lost, each name no later than the next. */
    @Test fun theShelfIsAToZ() {
        val file = File("../../content/details.json")
        assertTrue("the game list's details aren't at ${file.absolutePath}", file.exists())
        val games = JSONObject(file.readText()).getJSONArray("games").let { a -> (0 until a.length()).map { Game.decode(a.getJSONObject(it)) } }
        val shelf = GameSearch.shelfOrder(games)
        assertEquals(games.size, shelf.size)
        fun key(g: Game) = GameSearch.fold(g.shortTitle).let { t -> listOf("the ", "an ", "a ").firstOrNull { t.startsWith(it) }?.let { t.substring(it.length) } ?: t }
        shelf.zipWithNext { a, b -> assertTrue("${a.title} before ${b.title}", GameSearch.counting(key(a), key(b)) <= 0) }
        assertEquals("7", key(shelf.first()).take(1))                  // The 7th Guest leads, its "The" set aside
        // Every supported game is found by its own id and its own title.
        for (g in games) assertTrue(g.id, GameSearch.matches(GameSearch.name(g.title, g.id), GameSearch.words(g.id)) && finds(g.title, g.title))
    }

    /** The iOS app's own askable.json (one source: an asset by the Gradle sync) reads here. */
    @Test fun theAskListReads() {
        val file = File("../../PointyClicky/Resources/Games/askable.json")
        assertTrue("askable.json isn't at ${file.absolutePath}", file.exists())
        val (aliases, games) = AskList.parse(file.readText())
        assertTrue(aliases.isNotEmpty() && games.size > 100)
        assertTrue(games.any { it.id.isNotEmpty() && it.also != null } && games.any { it.also == null })
        assertTrue(AskList.parse("not json").second.isEmpty() && AskList.parse(null).second.isEmpty())
    }

    /** Our field (Typing.swift's TypeField): the cursor's arrows and backspace work within it. */
    @Test fun theTypeBoxsField() {
        var f = TypeField()
        "CASTLE".forEach { f = f.insert(it) }
        assertEquals(TypeField("CASTLE", 6), f)
        f = f.left().left().backspace()                                // CAS|LE
        assertEquals("CAS", f.beforeCursor); assertEquals("LE", f.afterCursor)
        f = f.insert('T').right().right().right()                      // past the end stays at the end
        assertEquals(TypeField("CASTLE", 6), f)
        assertEquals(TypeField("ASTLE", 0), TypeField("CASTLE", 1).backspace().left().backspace())
        var long = TypeField(); repeat(TypeField.LIMIT + 5) { long = long.insert('A') }
        assertEquals(TypeField.LIMIT, long.text.length)
    }

    /** A key as the game hears it: the letter's key typing the capital shown; only our keyboard's characters. */
    @Test fun keysAsTheGameHearsThem() {
        assertEquals(GameKey(97, 65), GameKey.of('A', lowerCase = false))
        assertEquals(GameKey(122, 122), GameKey.of('Z', lowerCase = true))
        assertEquals(GameKey(48, 48), GameKey.of('0', lowerCase = false))
        assertEquals(GameKey(32, 32), GameKey.of(' ', lowerCase = false))
        assertEquals(GameKey(39, 39), GameKey.of('\'', lowerCase = false))
        assertEquals(GameKey(46, 46), GameKey.of('.', lowerCase = false))
        assertEquals(GameKey(45, 45), GameKey.of('-', lowerCase = false))
        assertNull(GameKey.of('a', lowerCase = false)); assertNull(GameKey.of('!', lowerCase = false)); assertNull(GameKey.of('É', lowerCase = false))
    }
}
