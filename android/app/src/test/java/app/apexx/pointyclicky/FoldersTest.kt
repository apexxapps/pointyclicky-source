// Twin: SaveSyncTest.swift's parts 6 to 10 (`-sync-test`), "One folder is one game" and after: case for case. The
// save sync's own parts have no Android twin (no saves between devices, DECISIONS.md Q2). The game
// list is the checkout's (content/details.json, where the feed is built from), given to Catalog as
// the feed it would have read.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.components.typeBoxCharacters
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Edition
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameVersions
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.play.GameKey
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Prefs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FoldersTest {
    private lateinit var base: File

    @Before fun theGameList() {
        base = Files.createTempDirectory("folders").toFile()
        Paths.appSupport = base
        val details = File("../../content/details.json")
        assertTrue("the game list's details aren't at ${details.absolutePath}", details.exists())
        val games = JSONObject(details.readText()).getJSONArray("games")
        Feed.catalogFile.parentFile!!.mkdirs()
        Feed.catalogFile.writeText(JSONObject().put("wall", JSONArray()).put("games", games).toString())
        Catalog.reload()
    }

    @After fun gone() { base.deleteRecursively(); Catalog.reload() }

    private fun read(games: File, path: String): String? = File(games, path).takeIf { it.isFile }?.readText()

    /** A shared folder as 1.4.7 left it, sorted out as a launch would (Library.rescan's two calls). */
    private fun separated(tag: String, shared: String, sharers: List<Game>, files: List<String>): Pair<File, Game?> {
        val games = File(base, tag); val root = File(games, shared)
        for (f in files) File(root, f).apply { parentFile!!.mkdirs(); writeText(f) }
        val holds = Installer.detect(File(root, Paths.GAME_FOLDER), sharers)
        if (holds != null) Paths.separate(root, holds, sharers) { File(games, it.folderName) }
        return games to holds
    }

    @Test fun noTwoGamesShareAFolder() {
        val names = Catalog.all.map { it.folderName.lowercase() }
        assertTrue("the game list is here", names.isNotEmpty())
        assertEquals("no two games share a folder", names.size, names.toSet().size)
        assertEquals("a game alone in its short title keeps it", "Monkey Island 2", Catalog.game("monkey2")?.folderName)
    }

    private val k1 get() = Catalog.game("kyra1")!!
    private val k2 get() = Catalog.game("kyra2")!!
    private val k3 get() = Catalog.game("kyra3")!!
    private val atlantis get() = Catalog.game("atlantis")!!
    private val indy3 get() = Catalog.game("indy3")!!

    @Test fun gamesWithOneShortTitleTakeTheirWholeTitles() {
        for (id in listOf("kyra1", "kyra2", "kyra3", "atlantis", "indy3")) assertNotNull("the Kyrandias and Indiana Joneses are in the game list", Catalog.game(id))
        assertEquals("The Legend of Kyrandia", k1.folderName)
        assertEquals("The Legend of Kyrandia Hand of Fate", k2.folderName)
        assertEquals("The Legend of Kyrandia Book 3 - Malcolm's Revenge", k3.folderName)
        assertEquals("Indiana Jones and the Fate of Atlantis", atlantis.folderName)
        assertTrue(indy3.folderName.startsWith("Indiana Jones and the Last Crusade"))
        // and are found by the folder they shared
        assertEquals(setOf("kyra1", "kyra2", "kyra3"), Catalog.sharers("the legend of kyrandia").map { it.id }.toSet())
        assertTrue(Catalog.sharers("Monkey Island 2").isEmpty())
    }

    @Test fun noTwoGamesShareAShortTitle() {
        val shorts = Catalog.all.map { it.shortTitle }
        assertEquals("no two games share a short title", shorts.size, shorts.toSet().size)
        assertEquals("a game alone in its cut title keeps it", "Monkey Island 2", Catalog.game("monkey2")?.shortTitle)
        assertEquals("the Kyrandias are said whole", "The Legend of Kyrandia: Hand of Fate", k2.shortTitle)
        assertEquals("both Indys are said whole", "Indiana Jones and the Fate of Atlantis", atlantis.shortTitle)
        assertEquals("folders keep the cut title", "The Legend of Kyrandia", k2.shortFolderName)
    }

    /** Book 3 was installed last; Book 1 had been played before it, Book 3 since. */
    @Test fun aSharedFoldersFilesSayWhoseItIs() {
        val (games, holds) = separated("k", "The Legend of Kyrandia", listOf(k1, k2, k3),
            listOf("Game/ONETIME.PAK", "Saves/kyra3.001", "Saves/kyra3-1.png", "Saves/kyra1.002", "Saves/kyra1-2.png", "Journal/j01.json", "Saves/edition.txt"))
        assertEquals("a shared folder's files say whose it is", "kyra3", holds?.id)
        // the game there moves to its own folder with its saves and journal
        for (f in listOf("Game/ONETIME.PAK", "Saves/kyra3.001", "Saves/kyra3-1.png", "Journal/j01.json", "Saves/edition.txt"))
            assertNotNull(f, read(games, "${k3.folderName}/$f"))
        // another game's saves stay in its own folder, with no Game there
        assertNotNull(read(games, "${k1.folderName}/Saves/kyra1.002")); assertNotNull(read(games, "${k1.folderName}/Saves/kyra1-2.png"))
        assertFalse(File(games, "${k1.folderName}/Game").exists())
        assertNull(read(games, "${k1.folderName}/Saves/kyra3.001"))
    }

    /** Book 1 was played, then Book 2 installed over it and never saved in: the journals are Book 1's. */
    @Test fun journalsGoWithTheOnlyGameThatHasSaves() {
        val (games, holds) = separated("k2", "The Legend of Kyrandia", listOf(k1, k2, k3),
            listOf("Game/FATE.PAK", "Saves/kyra1.001", "Journal/j01.json", "Journal/live.json"))
        assertEquals("kyra2", holds?.id)
        assertNotNull(read(games, "${k2.folderName}/Game/FATE.PAK"))
        assertFalse(File(games, "${k2.folderName}/Journal").exists())
        assertNotNull(read(games, "${k1.folderName}/Saves/kyra1.001")); assertNotNull(read(games, "${k1.folderName}/Journal/j01.json"))
    }

    /** Fate of Atlantis's files under Last Crusade's saves: neither keeps the shared name. */
    @Test fun twoGamesLeaveANameNeitherKeeps() {
        val (games, holds) = separated("i", "Indiana Jones", listOf(atlantis, indy3), listOf("Game/ATLANTIS.000", "Saves/indy3.s01", "Journal/j01.json"))
        assertEquals("atlantis", holds?.id)
        assertNotNull(read(games, "${atlantis.folderName}/Game/ATLANTIS.000"))
        assertNotNull(read(games, "${indy3.folderName}/Saves/indy3.s01")); assertNotNull(read(games, "${indy3.folderName}/Journal/j01.json"))
        assertFalse(File(games, "Indiana Jones").exists())
    }

    /** A save already in the game's own folder is never written over: the one in the shared folder stays there. */
    @Test fun nothingIsWrittenOver() {
        File(base, "o/${k2.folderName}/Saves/kyra2.001").apply { parentFile!!.mkdirs(); writeText("mine") }
        val (games, _) = separated("o", "The Legend of Kyrandia", listOf(k1, k2, k3), listOf("Game/GEMCUT.PAK", "Saves/kyra2.001"))
        assertEquals("mine", read(games, "${k2.folderName}/Saves/kyra2.001"))
        assertEquals("Saves/kyra2.001", read(games, "The Legend of Kyrandia/Saves/kyra2.001"))
        assertNotNull(read(games, "The Legend of Kyrandia/Game/GEMCUT.PAK"))
    }

    /** A launch on the folder 1.4.7 left, with the game list already on the phone (so the library's
     *  first scan, as it is made, mends it): Last Crusade's files under both games' saves and both
     *  games on record there. The launch must get as far as its first screen (it crashed in the
     *  scan, the caches it reaches not yet made: 29 Nov 2026), each game's things are in its own
     *  folder, and the record names the folder that is there. And again, as the next launch would. */
    @Test fun aLaunchMendsASharedFolder() {
        Prefs.start(FakePrefs(), FakePrefs())
        val shared = File(Paths.games, "Indiana Jones")
        for (f in listOf("Game/goggame-1440410803.info", "Game/00.LFL", "Saves/indy3.s01", "Saves/indy3-1.png", "Saves/atlantis.s02", "Saves/atlantis-2.png", "Journal/j01.json"))
            File(shared, f).apply { parentFile!!.mkdirs(); writeText(f) }
        fun record(id: String) = JSONObject().put("gameID", id).put("installedAt", 0.0).put("folder", "Indiana Jones").put("totalPlayTime", 0.0).put("onDevice", true)
        File(base, "library.json").writeText(JSONObject().put("installed", JSONObject().put("atlantis", record("atlantis")).put("indy3", record("indy3"))).put("saves", JSONArray()).toString())

        repeat(2) {
            val library = Library()
            assertEquals(setOf("indy3"), library.owned.keys)
            assertEquals(indy3.folderName, library.owned["indy3"]?.folder)
        }
        assertFalse(shared.exists())
        assertEquals("Game/00.LFL", read(Paths.games, "${indy3.folderName}/Game/00.LFL"))
        assertEquals("Saves/indy3.s01", read(Paths.games, "${indy3.folderName}/Saves/indy3.s01"))
        assertEquals("Journal/j01.json", read(Paths.games, "${indy3.folderName}/Journal/j01.json"))
        assertEquals("Saves/atlantis.s02", read(Paths.games, "${atlantis.folderName}/Saves/atlantis.s02"))
        assertEquals("Saves/atlantis-2.png", read(Paths.games, "${atlantis.folderName}/Saves/atlantis-2.png"))
        assertFalse(File(Paths.games, "${atlantis.folderName}/Game").exists())
        val kept = JSONObject(File(base, "library.json").readText()).getJSONObject("installed")
        assertEquals(indy3.folderName, kept.getJSONObject("indy3").getString("folder"))
        assertFalse(kept.has("atlantis"))
        // Fate of Atlantis installed again, into its own folder: the next launch finds it (a folder the
        // record doesn't have), beside its saves.
        File(Paths.games, "${atlantis.folderName}/Game/ATLANTIS.000").apply { parentFile!!.mkdirs(); writeText("x") }
        val library = Library()
        assertEquals(setOf("atlantis", "indy3"), library.owned.keys)
        assertEquals(atlantis.folderName, library.owned["atlantis"]?.folder)
        assertEquals(setOf(2), app.apexx.pointyclicky.models.SaveFiles.files(atlantis).keys)
    }

    /** The star on Install from GOG is the edition's that would come (Versions.swift's gogBest(in:);
     *  iOS has no test of its own): the list's own Fate of Atlantis, whose German copy is the floppy game. */
    @Test fun gogsStarFollowsTheLanguage() {
        val v: GameVersions = atlantis.versions!!
        fun lang(code: String) = GameLanguage.all.first { it.code == code }
        assertNotNull(v.gogBest); assertNotNull(v.gogBest(lang("en")))
        assertNotNull("the list says where GOG's copy in a language is another edition", v.gogIn)
        for (code in v.gogIn!!.keys) assertNull(code, v.gogBest(lang(code)))
        assertEquals(setOf("de", "fr", "it", "es"), v.gogIn.keys)
        // A game whose list names no language keeps one answer for all.
        val m = Catalog.game("monkey2")!!.versions!!
        assertEquals(m.gogBest, m.gogBest(lang("de")))
    }

    /** `-sync-test`'s part 7: the game list's `savesNote`, read when there and empty when not; and the list's own (Gobliiins' alone). */
    @Test fun theListsSavesNote() {
        assertEquals("Saves by level.", Game.decode(JSONObject("""{"id": "x", "title": "X", "savesNote": "Saves by level."}""")).savesNote)
        assertEquals("", Game.decode(JSONObject("""{"id": "x", "title": "X"}""")).savesNote)
        assertEquals("This game saves by level, as its own codes do. Continue takes you to the start of the level you reached.", Catalog.game("gob1")!!.savesNote)
        assertEquals(listOf("gob1"), Catalog.all.filter { it.savesNote.isNotEmpty() }.map { it.id })
    }

    /** `-sync-test`'s part 8: every key the Type box draws types a character the game can be sent
     *  (GameKey): a key added to the rows alone would be drawn, tapped and dropped. */
    @Test fun everyTypeBoxKeyMakesAGameKey() {
        assertTrue(typeBoxCharacters.isNotEmpty())
        assertTrue(typeBoxCharacters.all { GameKey.of(it, lowerCase = false) != null })
    }

    /** `-sync-test`'s part 9: the edition stamp leaves out a cut pack's size (Trim cuts it; the game
     *  is the same), in a stamp written before the cut too; any other file's size still counts. */
    @Test fun aPacksCutIsNotAnotherCopy() {
        assertEquals(Edition.packsByName("monkey2.pak 506123456\nmonkey2.000 11135"), Edition.packsByName("monkey2.000 11135\nmonkey2.pak 10512345"))
        assertNotEquals(Edition.packsByName("monkey2.000 11135"), Edition.packsByName("monkey2.000 11136"))
    }

    /** `-sync-test`'s part 10: a file beside a game's folders goes; every folder (and what's in it) stays. */
    @Test fun aFileBesideTheGamesFoldersGoes() {
        val loose = File(base, "loose")
        val folders = listOf("Game/MONKEY.000", "Saves/monkey.s01", "Journal/j01.json", "Game.old/MONKEY.000")
        for (path in folders + listOf("Monkey.zip", ".DS_Store")) File(loose, path).apply { parentFile!!.mkdirs(); writeText(path) }
        assertEquals(("Monkey.zip".length + ".DS_Store".length).toLong(), Paths.sweepLoose(loose))
        assertFalse(File(loose, "Monkey.zip").exists())
        for (path in folders) assertEquals(path, read(loose, path))
    }
}
