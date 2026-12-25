// Twin: GOGContentTest.swift (the manual's cases) and SaveSyncTest.swift (part 17, Manuals)
package app.apexx.pointyclicky

import app.apexx.pointyclicky.components.Manual
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Manuals
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Trim
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ManualsTest {
    private lateinit var base: File

    @Before fun theGameList() {
        base = Files.createTempDirectory("manuals").toFile()
        Paths.appSupport = base
        Prefs.start(FakePrefs(), FakePrefs())
        val games = JSONObject(File("../../content/details.json").readText()).getJSONArray("games")
        Feed.catalogFile.parentFile!!.mkdirs()
        Feed.catalogFile.writeText(JSONObject().put("wall", JSONArray()).put("games", games).toString())
        Catalog.reload()
    }

    @After fun gone() { base.deleteRecursively(); Catalog.reload() }

    // The game's manual: the one PDF kept, beside the game as Manual.pdf (Trim.manual).

    @Test fun theManualAmongAGamesPDFs() {
        assertEquals("manual: the PDF named as one, never the copy-protection sheet", "Manual.pdf",
            Trim.manual(listOf("Manual.pdf", "PROTECT.PDF", "readme.pdf"), mapOf("Manual.pdf" to 2_000_000L, "PROTECT.PDF" to 9_000_000L)))
        assertEquals("manual: else the largest PDF, never a licence", "docs/b.pdf",
            Trim.manual(listOf("docs/a.pdf", "docs/b.pdf", "Licence.pdf"), mapOf("docs/a.pdf" to 10L, "docs/b.pdf" to 20L, "Licence.pdf" to 99L)))
        assertNull("manual: none among readmes and licences", Trim.manual(listOf("readme.pdf", "EULA.pdf", "game.dat")))
    }

    @Test fun lureKeepsItsManualOnDisk() {
        val lure = Catalog.game("lure")!!
        val k = Trim.kept(listOf("Disk1.vga", "Lure.exe", "Manual.pdf", "PROTECT.PDF", "README"), lure).first
        assertTrue("Lure keeps its manual, not its copy-protection sheet", "Manual.pdf" in k && "PROTECT.PDF" !in k)
        // On disk: a folder's manual under another name lands beside the game as Manual.pdf.
        val dir = File(base, "manual-trim-test").apply { File(this, "Extras").mkdirs() }
        for ((name, bytes) in listOf("Disk1.vga" to 10, "Extras/Lure_Manual_EN.pdf" to 30, "Extras/readme.pdf" to 50)) File(dir, name).writeBytes(ByteArray(bytes))
        // GOG's own name (Monkey Island's depot: manual.pdf), only its case apart, stays.
        val lower = File(base, "manual-trim-case").apply { mkdirs() }
        for ((name, bytes) in listOf("Disk1.vga" to 10, "manual.pdf" to 30)) File(lower, name).writeBytes(ByteArray(bytes))
        Trim.trim(lower, lure)
        assertEquals("a manual named in another case is kept as Manual.pdf, not lost", listOf("Disk1.vga", "Manual.pdf"), lower.list()!!.sorted())
        Trim.trim(dir, lure)
        assertTrue("an import's manual is kept beside the game as Manual.pdf",
            File(dir, "Manual.pdf").exists() && !File(dir, "Extras/readme.pdf").exists())
    }

    // GOG's manual among a product's goodies (GOGAccount.manual), from a stand-in for GOG's answer
    // (api.gog.com/products/<id>?expand=downloads), and filed from a PDF or a zip (fileManual).

    @Test fun gogsManual() {
        val product = JSONObject("""
            {"downloads": {"installers": [], "bonus_content": [
              {"name": "soundtrack", "type": "audio", "total_size": 9, "files": [{"downlink": "https://api.gog.com/x/1", "size": 9}]},
              {"name": "manual (French)", "type": "manuals", "total_size": 5, "files": [{"downlink": "https://api.gog.com/x/2", "size": 5}]},
              {"name": "Special Edition manual", "type": "manuals", "total_size": 7, "files": [{"downlink": "https://api.gog.com/x/3", "size": 7}]}]}}
        """.trimIndent())
        val fr = GameLanguage.all.first { it.code == "fr" }
        assertEquals("GOG's manual: a goodie of type manuals, the English one", "Special Edition manual", GOGAccount.manual(product)?.optString("name"))
        assertEquals("GOG's manual: the game's language where GOG names it", "manual (French)", GOGAccount.manual(product, fr)?.optString("name"))
        val none = JSONObject("""{"downloads": {"bonus_content": [{"name": "art", "type": "artworks", "files": []}]}}""")
        assertNull("GOG's manual: none when GOG lists none", GOGAccount.manual(none))
    }

    @Test fun gogsManualFiled() {
        val game = File(base, "manual-gog-test/Game").apply { mkdirs() }
        val pdf = "%PDF-1.4 stand-in".toByteArray()
        val loose = File(base, "manual-download").apply { writeBytes(pdf) }
        assertTrue("GOG's manual as a PDF: filed as Manual.pdf", GOGAccount.fileManual(loose, game) && File(game, "Manual.pdf").readBytes().contentEquals(pdf))
        File(game, "Manual.pdf").writeBytes("%PDF-1.4 an older manual".toByteArray())   // replaced in one step, below
        // A stored zip by hand: a readme and the manual, in a folder.
        fun le16(v: Int) = listOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte())
        fun le32(v: Int) = le16(v and 0xFFFF) + le16(v ushr 16)
        val body = ArrayList<Byte>(); val directory = ArrayList<Byte>()
        val members = listOf("Docs/readme.pdf" to "%PDF readme, longer than the manual".toByteArray(), "Docs/Manual_EN.pdf" to pdf)
        for ((name, bytes) in members) {
            val n = name.toByteArray().toList(); val at = body.size
            body += le32(0x04034b50) + le16(20) + le16(0) + le16(0) + le32(0) + le32(0) + le32(bytes.size) + le32(bytes.size) + le16(n.size) + le16(0) + n + bytes.toList()
            directory += le32(0x02014b50) + le16(20) + le16(20) + le16(0) + le16(0) + le32(0) + le32(0) + le32(bytes.size) + le32(bytes.size) +
                le16(n.size) + le16(0) + le16(0) + le16(0) + le16(0) + le32(0) + le32(at) + n
        }
        val zip = body + directory + le32(0x06054b50) + le16(0) + le16(0) + le16(members.size) + le16(members.size) + le32(directory.size) + le32(body.size) + le16(0)
        val zipped = File(base, "manual-zip").apply { writeBytes(zip.toByteArray()) }
        assertTrue("GOG's manual in a zip: its manual PDF filed as Manual.pdf over the older one, the readme left, nothing passing",
            GOGAccount.fileManual(zipped, game) && File(game, "Manual.pdf").readBytes().contentEquals(pdf) && game.list()!!.toList() == listOf("Manual.pdf"))
    }

    // SaveSyncTest part 17: a failed version left for the day (a 404 twice, or a wrong file at once),
    // GOG's "none" believed for a week, and the one PDF check.

    @Test fun manualsRemembersFailures() {
        val mg = "zz-manual-test"; val day0 = 1_800_000_000_000L; val dayMs = 86_400_000L
        Manuals.fail(mg, "0123456789ab", certain = false, today = day0)
        val once = Manuals.failed(mg, "0123456789ab", today = day0)
        Manuals.fail(mg, "0123456789ab", certain = false, today = day0)
        assertTrue("manuals: a 404 once is asked again (a refused token), twice is left for the day", !once && Manuals.failed(mg, "0123456789ab", today = day0))
        assertTrue("manuals: a failed version is asked again tomorrow, and a new version at once",
            !Manuals.failed(mg, "0123456789ab", today = day0 + dayMs) && !Manuals.failed(mg, "ba9876543210", today = day0))
        Manuals.fail(mg, "ba9876543210", certain = true, today = day0)
        assertTrue("manuals: a file that isn't the one listed is left for the day at once", Manuals.failed(mg, "ba9876543210", today = day0))
        GOGAccount.markNoManual(mg, now = day0)
        assertTrue("manuals: GOG's none believed for a week, then asked again",
            GOGAccount.noManual(mg, now = day0 + 6 * dayMs) && !GOGAccount.noManual(mg, now = day0 + 8 * dayMs))
    }

    @Test fun onePDFCheck() {
        val pdf = File(base, "is.pdf").apply { writeText("%PDF-1.4 x") }
        val not = File(base, "not.pdf").apply { writeText("%PDx") }
        assertTrue("manuals: one PDF check, by its first bytes", Manual.isPDF(pdf) && !Manual.isPDF(not) && !Manual.isPDF(File(base, "none.pdf")))
        assertFalse(Manual.isPDF(not))
    }

    /** The booklet's slots (BookletController's on iOS): the cover alone on the right, then pairs. */
    @Test fun bookletSlots() {
        val s = app.apexx.pointyclicky.components.BookletSlots(5, spread = true)
        assertEquals(6, s.slots)
        assertEquals(0..0, s.showing(0))          // the nothing, then the cover
        assertEquals(1..2, s.showing(2))
        assertEquals(3..4, s.showing(4))
        assertEquals(4, s.slot(3)); assertEquals(0, s.slot(0))
        assertEquals(3, s.turns)
        val up = app.apexx.pointyclicky.components.BookletSlots(5, spread = false)
        assertEquals(5, up.turns); assertEquals(3..3, up.showing(3))
    }
}
