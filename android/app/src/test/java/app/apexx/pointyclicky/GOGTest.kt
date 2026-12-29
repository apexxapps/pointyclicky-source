// Twin: GOGAccountTest.swift and GOGContentTest.swift (`-gog-test`), the checks that need neither a
// sign-in, the network nor the game list: case for case. The live parts (every catalogue game
// against GOG's product API, a public file reassembled, the plans) run on a phone, not here.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.LanguageLack
import android.content.SharedPreferences
import app.apexx.pointyclicky.components.LanguageWords
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.models.GOGProduct
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.GameVersions
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.GOGAccount.Coming
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.GOGContent
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Trim
import app.apexx.pointyclicky.services.gogID
import app.apexx.pointyclicky.services.gogProducts
import app.apexx.pointyclicky.models.Paths
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater

class GOGTest {
    @Test fun codeFromTheRedirect() {
        assertEquals("abc123", GOGAccount.code("https://embed.gog.com/on_login_success?origin=client&code=abc123"))
        assertNull(GOGAccount.code("https://auth.gog.com/login?code=nope"))
        assertNull(GOGAccount.code("https://embed.gog.com/on_login_success?origin=client"))
    }

    @Test fun urls() {
        assertTrue(GOGAccount.loginURL.startsWith("https://auth.gog.com/auth?client_id=46899977096215655&redirect_uri=https%3A%2F%2Fembed.gog.com%2Fon_login_success%3Forigin%3Dclient&response_type=code&layout=client2"))
        assertTrue(GOGAccount.tokenURL("abc123").contains("grant_type=authorization_code&code=abc123&redirect_uri=https%3A%2F%2Fembed.gog.com%2Fon_login_success%3Forigin%3Dclient"))
        assertTrue(GOGAccount.refreshURL("r1").endsWith("grant_type=refresh_token&refresh_token=r1"))
    }

    @Test fun tokenReply() {
        val t = GOGAccount.Tokens.reply(JSONObject("""{"expires_in":3600,"scope":"","token_type":"bearer","access_token":"a","user_id":"4","refresh_token":"r","session_id":"s"}"""), now = 0)
        assertEquals(GOGAccount.Tokens("a", "r", 3_600_000, "4"), t)
    }

    @Test fun opensHere() {
        assertTrue(listOf("setup_game.exe", "setup_game-1.bin", "game.sh", "game.pkg").all { GOGAccount.opensHere("https://cdn.gog.com/x/$it?t=1") })
        assertTrue(!GOGAccount.opensHere("https://cdn.gog.com/x/game.dmg?t=1"))
    }

    /** GOGContentTest.swift's case: a generation 1 file's pieces. Larry 6's RESOURCE.AUD, the size
     *  that asked an Android phone for 256 MB at once when a piece was 64 MiB (four in flight). */
    @Test fun aGeneration1FilesPieces() {
        val size = 508_000_001L; val cut = GOGContent.ranges(size, 1000)
        assertEquals(61, cut.size)
        assertEquals(1000L, cut.first().first); assertEquals(1000 + size - 1, cut.last().last)
        assertTrue("8 MiB at most", cut.all { it.last - it.first + 1 <= 8L shl 20 })
        assertTrue("the whole file once, in order", cut.zipWithNext().all { (a, b) -> a.last + 1 == b.first })
        assertTrue(GOGContent.ranges(0, 1000).isEmpty())
        assertEquals(listOf(0L..(8L shl 20) - 1), GOGContent.ranges(8L shl 20, 0))
        assertTrue("four in flight stay well inside a phone's heap", 4 * GOGContent.PIECE_SIZE <= 32L shl 20)
    }

    @Test fun trimPatterns() {
        assertTrue(Trim.matches("Audio/Speech.XWB", "audio/speech.xwb") && !Trim.matches("x/audio/speech.xwb", "audio/speech.xwb"))
        assertTrue(Trim.matches("a.dat", "*.dat") && !Trim.matches("de/a.dat", "*.dat") && Trim.matches("de/a.dat", "**/*.dat") && Trim.matches("a.dat", "**/*.dat"))
        assertTrue(Trim.matches("queen.1c", "queen.1|queen.1c"))
        assertTrue(Trim.isJunk("__MACOSX/x/._a") && Trim.isJunk("setup.exe") && Trim.isJunk("goggame-1.info") && Trim.isJunk("DOSBOX/dosbox.exe")
            && !Trim.isJunk("Grim/gfupd101.exe") && !Trim.isJunk("game.exe") && !Trim.isJunk("stripped.txt"))
        assertEquals("Simon_data/", Trim.root(listOf("Simon_data/De/GAMEPC", "Simon_data/GAMEPC"), "gamepc"))
    }

    @Test fun packCut() {
        fun le(v: Int) = ByteArray(4) { (v shr (8 * it)).toByte() }
        val names = "classic/en/tentacle.000\u0000costumes/ben.dxt\u0000".toByteArray()
        val data = 36 + 40 + names.size
        val head = ByteArrayOutputStream()
        listOf("KAPL".toByteArray(), le(1), le(36), le(36), le(76), le(data), le(0), le(40), ByteArray(4),
            le(0), le(0), le(1_500_000), le(1_500_000), le(0), le(1_500_000), le(24), le(500_000), le(500_000), le(0), names).forEach(head::write)
        val f = File.createTempFile("tenta", ".cle")
        f.writeBytes(head.toByteArray() + ByteArray(2_000_000))
        val saved = Trim.Pack.cut(f, Trim.Pack.Layout.Dott)
        assertEquals(500_000L, saved)
        assertEquals((data + 1_500_000).toLong(), f.length())
        assertEquals(0L, Trim.Pack.cut(f, Trim.Pack.Layout.Dott))
        f.delete()
    }

    @Test fun installerChoice() {
        val macLegacy = listOf("english/simon_the_sorcerer_enUS_classic_19763.pkg", "english/simon_the_sorcerer_enUS_classic_19763.pkg.xml",
            "deutch/simon_the_sorcerer_2_deDE_classic_19763.pkg", "deutch/simon_the_sorcerer_2_deDE_classic_19763.pkg.xml",
            "french/simon_the_sorcerer_frFR_classic_19763.pkg")
        assertEquals(listOf("english/simon_the_sorcerer_enUS_classic_19763.pkg"), Installer.installerChoice(macLegacy))
        // Asked for German or French, it opens that one; for a language it hasn't, the English one.
        assertEquals(listOf("deutch/simon_the_sorcerer_2_deDE_classic_19763.pkg"), Installer.installerChoice(macLegacy, GameLanguage.of("de")!!))
        assertEquals(listOf("french/simon_the_sorcerer_frFR_classic_19763.pkg"), Installer.installerChoice(macLegacy, GameLanguage.of("fr")!!))
        assertEquals(listOf("english/simon_the_sorcerer_enUS_classic_19763.pkg"), Installer.installerChoice(macLegacy, GameLanguage.of("it")!!))
        assertEquals(listOf("setup_simon_the_sorcerer_classic_(19666).exe"), Installer.installerChoice(listOf("setup_simon_the_sorcerer_classic_(19666).exe")))
        assertEquals(listOf("setup_x.exe", "setup_x-1.bin", "setup_x-2.bin"), Installer.installerChoice(listOf("setup_x.exe", "setup_x-2.bin", "setup_x-1.bin")))
        assertNull(Installer.installerChoice(listOf("GAMEPC", "SIMON.GME", "INSTALL.EXE")))
        assertNull(Installer.installerChoice(listOf("readme.txt")))
    }

    @Test fun contentPieces() {
        assertEquals("7d/03/7d03a91a301adb15477c7870b84fbdcf", GOGContent.galaxyPath("7d03a91a301adb15477c7870b84fbdcf"))
        assertEquals("audio/Speech.xwb", GOGContent.normal("\\audio\\Speech.xwb"))
        assertEquals("monkey2.pak", GOGContent.normal("/monkey2.pak"))
        val fastly = GOGContent.Endpoint("fastly", "{base_url}/token=nva={expires_at}~dirs={dirs}~token={token}{path}",
            mapOf("base_url" to "https://gog-cdn-fastly.gog.com", "expires_at" to "1700000000", "dirs" to "4", "token" to "abc", "path" to "/content-system/v2/store/1207666253"), 1, true)
        assertEquals("https://gog-cdn-fastly.gog.com/token=nva=1700000000~dirs=4~token=abc/content-system/v2/store/1207666253/a8/a8/a8a81f", fastly.url("a8/a8/a8a81f"))
        val reply = """{"urls":[{"endpoint_name":"fastly","url_format":"{base_url}{path}","parameters":{"base_url":"https://a","path":"/x"},"priority":1,"fallback_only":true},{"endpoint_name":"gcore","url_format":"{base_url}{path}?t={token}","parameters":{"base_url":"https://b","path":"/x","token":7},"priority":10,"fallback_only":false}]}"""
        val eps = GOGContent.endpoints(reply.toByteArray())
        assertEquals(listOf("gcore", "fastly"), eps.map { it.name })
        assertEquals("https://b/x/c?t=7", eps.first().url("c"))
        assertEquals("https://content-system.gog.com/products/1207666253/secure_link?_version=2&generation=2&path=/", GOGContent.secureLinkURL(1207666253, 2, "windows", ""))
        assertEquals("https://content-system.gog.com/products/1425039730/secure_link?_version=2&type=depot&path=/windows/32971092/", GOGContent.secureLinkURL(1425039730, 1, "windows", "32971092"))
        val pack = JSONObject("""{"_links":{"includesGames":[{"href":"https://api.gog.com/v2/games/1207661413?locale=en-US"},{"href":"https://api.gog.com/v2/games/1207661423"}]}}""")
        assertEquals(listOf(1207661413, 1207661423), GOGContent.included(pack))
        assertTrue(GOGContent.included(JSONObject("""{"_links":{}}""")).isEmpty())
    }

    /** The language choice's pure pieces (GOGContentTest.swift's `languages`, case for case):
     *  which depots and installers a language picks, English when it's missing. */
    @Test fun languages() {
        val en = GameLanguage.english; val de = GameLanguage.of("de")!!; val fr = GameLanguage.of("fr")!!; val pl = GameLanguage.of("pl")!!
        // GOG's words for a language, both generations'.
        assertEquals(de, GameLanguage.gog("de-DE")); assertEquals(de, GameLanguage.gog("German"))
        assertEquals(en, GameLanguage.gog("en-US")); assertEquals(en, GameLanguage.gog("English"))
        assertNull(GameLanguage.gog("*")); assertNull(GameLanguage.gog("Neutral")); assertNull(GameLanguage.gog("jp"))
        // ScummVM's codes; its two Englishes are English.
        assertEquals(en, GameLanguage.of("gb")); assertEquals(en, GameLanguage.of("us")); assertEquals(de, GameLanguage.of("DE"))
        assertNull(GameLanguage.of("")); assertNull(GameLanguage.of("xx"))
        // Depots as GOG lists them: Sam & Max's (a copy a language, each twice), Steel Sky's (one copy for all), Inherit the Earth's Mac build.
        val samnmax = listOf("en-US", "de-DE", "fr-FR", "it-IT", "es-ES", "en-US", "de-DE", "fr-FR", "it-IT", "es-ES").map { listOf(it) }
        val sky = listOf(listOf("de-DE", "it-IT", "pt-BR", "en-US", "sv-SE", "fr-FR", "es-ES"), listOf("*"))
        val ite = listOf(listOf("en-US"), listOf("de-DE"), listOf("de-DE", "en-US"))
        fun codes(l: List<GameLanguage>) = l.map { it.code }
        assertEquals(listOf("en", "de", "fr", "it", "es"), codes(GOGContent.languages(samnmax)))      // a copy a language: each is on offer, English first
        assertTrue(GOGContent.languages(sky).isEmpty())                                               // one copy for every language: no choice before the download
        assertEquals(listOf("en", "de"), codes(GOGContent.languages(ite)))                            // a depot two languages share doesn't hide the choice
        assertTrue(GOGContent.languages(listOf(listOf("en-US"), listOf("en-US"))).isEmpty() && GOGContent.languages(listOf(listOf("Neutral"), listOf("English"))).isEmpty()
            && GOGContent.languages(emptyList()).isEmpty())                                           // English only, in either generation's words: no choice
        assertEquals(listOf("en", "pl"), codes(GOGContent.languages(listOf(listOf("*"), listOf("en-US"), listOf("pl-PL"), listOf("ja-JP")))))   // a language we don't offer isn't offered
        fun picked(depots: List<List<String>>, l: GameLanguage): List<Int> {
            val use = GOGContent.language(l, depots)
            return depots.indices.filter { GOGContent.speaks(depots[it], use) }
        }
        assertEquals(listOf(1, 6), picked(samnmax, de)); assertEquals(listOf(0, 5), picked(samnmax, en))
        assertEquals(listOf(0, 5), picked(samnmax, pl)); assertEquals(en, GOGContent.language(pl, samnmax))   // a language GOG hasn't picks the English depots
        assertEquals(listOf(0, 1), picked(sky, de)); assertEquals(listOf(0, 1), picked(sky, en))              // one copy for all: the same depots whatever is asked
        assertEquals(listOf(1, 2), picked(ite, de)); assertEquals(listOf(0, 2), picked(ite, en))              // a shared depot comes with either language
        assertEquals(listOf(0, 2), picked(listOf(listOf("*"), listOf("en-US"), listOf("pl-PL")), pl))         // the depot for every language comes with each

        // Installers, as GOG's product API lists them.
        val p = JSONObject("""{"downloads":{"installers":[{"os":"windows","language":"en","files":[{"downlink":"https://x/en","size":10}],"total_size":10},{"os":"windows","language":"de","files":[{"downlink":"https://x/de","size":11}],"total_size":11},{"os":"windows","language":"jp","files":[{"downlink":"https://x/jp","size":12}],"total_size":12},{"os":"mac","language":"en","files":[{"downlink":"https://x/mac","size":9}],"total_size":9}],"bonus_content":[{"name":"Legacy version (OSX)","files":[{"downlink":"https://x/legacy","size":5}],"total_size":5}]}}""")
        assertEquals("https://x/en", GOGAccount.choose(p, listOf("windows"))?.downlink)               // English when nothing is asked
        assertEquals("https://x/de", GOGAccount.choose(p, listOf("windows"), de)?.downlink)           // the German one when asked
        assertEquals("https://x/en", GOGAccount.choose(p, listOf("windows"), fr)?.downlink)           // English when GOG has none in the language
        assertEquals(listOf("en", "de"), codes(GOGAccount.languages(p, listOf("windows"))))           // the languages on offer are the system's that would be fetched
        assertTrue(GOGAccount.languages(p, emptyList()).isEmpty()); assertEquals("https://x/mac", GOGAccount.choose(p, emptyList(), de)?.downlink)   // the Mac one comes first and is English only, so no choice
        assertTrue(GOGAccount.languages(p, listOf("Legacy version (OSX)")).isEmpty())                 // a goodie is what it is: no choice
        assertEquals("Legacy version (OSX)", GOGAccount.choose(p, listOf("Legacy version (OSX)"), de)?.name)

        // What a copy can be played in, from ScummVM's answers (Library.identifyCopies).
        val skyCopy = DetectedCopy(game = "sky", options = "lang_English (GB) lang_German lang_French lang_English (US) lang_Swedish lang_Italian lang_Portuguese (Brazil) lang_Spanish")
        assertEquals(listOf("gb", "de", "fr", "sv", "it", "br", "es"), GameLanguage.playable(listOf(skyCopy)))   // Steel Sky's one answer lists its languages, in ScummVM's codes, English once
        val kyra = listOf("en", "fr", "de").map { DetectedCopy(game = "kyra2", language = it, options = "lang_" + GameLanguage.of(it)!!.scummvm) }
        assertEquals(listOf("en", "fr", "de"), GameLanguage.playable(kyra))                           // three answers for one CD, a language each
        assertEquals(listOf("en", "de", "fr"), codes(GameLanguage.ordered(GameLanguage.playable(kyra))))
        assertEquals("erzählst, drau\u00E1en, Über", GameLanguage.readable("erz\u0084hlst, drau\u00E1en, \u009Aber"))   // a DOS game's accented letters are read; the rest is left as it came
        assertEquals("plain", GameLanguage.readable("plain"))
        val mi = DetectedCopy(game = "monkey", language = "en", options = "sndNoSpeech lang_English plat_pc")
        assertEquals(listOf("en"), GameLanguage.playable(listOf(mi))); assertTrue(GameLanguage.playable(listOf(DetectedCopy(game = "x"))).isEmpty())   // one language, or none said: no choice
    }

    /** The language a game comes in (docs/LANGUAGES.md; GOGAccountTest.swift's cases, one for
     *  one): Setup's preferred language where GOG has the game in it, English otherwise and said
     *  so; a choice for one game is that game's alone. */
    @Test fun comingLanguage() {
        val en = GameLanguage.english; val de = GameLanguage.of("de")!!; val fr = GameLanguage.of("fr")!!; val pl = GameLanguage.of("pl")!!
        fun coming(offered: List<GameLanguage>, chosen: GameLanguage?, preferred: GameLanguage) = GOGAccount.coming(offered, chosen, preferred)
        assertEquals(Coming(en, true, null), coming(listOf(en, de, fr), null, en))      // English preferred, a game GOG has in three: English, a choice, nothing to add
        assertEquals(Coming(de, true, null), coming(listOf(en, de, fr), null, de))      // German preferred, GOG has the game in it: German
        assertEquals(Coming(en, true, pl), coming(listOf(en, de, fr), null, pl))        // Polish preferred, GOG hasn't the game in it: English, and says Polish is missing
        assertEquals(Coming(en, false, de), coming(emptyList(), null, de))              // German preferred, a game GOG has as one copy: English, no choice, and says so
        assertEquals(Coming(en, false, null), coming(emptyList(), null, en))            // English preferred, one copy: English, plainly
        assertEquals(Coming(fr, true, null), coming(listOf(en, de, fr), fr, de))        // French chosen for one game over German preferred: French, nothing claimed missing
        assertEquals(Coming(en, true, null), coming(listOf(en, de), en, de))            // English chosen for one game over German preferred: English by choice, not for want of German
        assertEquals(Coming(en, true, null), coming(listOf(en, de), fr, de))            // a choice GOG hasn't for the game: English
        // A game's line names the language, and the preferred one GOG lacks.
        assertEquals("English · no Deutsch copy", LanguageWords.coming(coming(emptyList(), null, de)))
        assertEquals("Deutsch", LanguageWords.coming(coming(listOf(en, de), null, de)))
    }

    /** The preference itself: the device's language until set (English where the table hasn't it:     *  26 Dec 2026), and set by nothing but itself. */
    @Test fun preferredLanguage() {
        val en = GameLanguage.english; val de = GameLanguage.of("de")!!; val fr = GameLanguage.of("fr")!!
        val device = GameLanguage::device
        assertTrue(device(listOf("de-DE")) == de && device(listOf("fr-CA", "en-GB")) == fr && device(listOf("cs-CZ")).code == "cs" && device(listOf("pt-BR")).code == "br")   // a device in a language the table has starts the preference there
        assertTrue(device(listOf("en-GB")) == en && device(listOf("ja-JP", "de-DE")) == en && device(listOf("pt-PT")) == en && device(listOf("br-FR")) == en && device(emptyList()) == en)   // any other device starts it at English (the first language only; Portugal's Portuguese and Breton aren't Brazil's)
        val prefs = FakePrefs()
        Prefs.start(prefs, FakePrefs())
        val gog = GOGAccount
        val start = device(GameLanguage.deviceTags())
        assertTrue(GameLanguage.preferred == start && gog.preferred == start)           // the preferred language starts at the device's
        val game = Game(id = "samnmax", title = "Sam & Max Hit the Road")
        gog.choose(de, game)
        assertTrue(GameLanguage.preferred == start && prefs.getString("gameLanguage", null) == null)   // choosing German for one game leaves the preferred language alone
        gog.preferred = fr
        assertTrue(GameLanguage.preferred == fr && gog.preferred == fr && prefs.getString("gameLanguage", null) == "fr")   // Setup's choice sets it
        assertEquals(en, gog.language(game))                                            // a game GOG hasn't answered for is English, whatever is chosen or preferred
        assertNull(gog.coming(game))                                                    // and its line says nothing until GOG has answered
        gog.forgetChoice(game)
    }

    /** The language a copy here plays in (Library.language): the game's own choice, else the preferred one
     *  where the copy holds it, else the copy's own, else English (Steel Sky, 26 Dec 2026). */
    @Test fun theLanguageACopyPlaysIn() {
        val en = GameLanguage.english; val de = GameLanguage.of("de")!!; val fr = GameLanguage.of("fr")!!
        fun plays(chosen: GameLanguage? = null, holds: List<GameLanguage> = emptyList(), preferred: GameLanguage, asked: GameLanguage? = null, own: GameLanguage? = null) =
            app.apexx.pointyclicky.models.Library.language(chosen, holds, preferred, asked, own)
        assertEquals("Deutsch preferred, a copy that holds it plays in it (Steel Sky)", de, plays(holds = listOf(en, de, fr), preferred = de, own = en))
        assertEquals("the game's own choice stands over the preferred language", fr, plays(chosen = fr, holds = listOf(en, de, fr), preferred = de, own = en))
        assertTrue("a copy without it plays in its own language, else English",
            plays(holds = listOf(en, fr), preferred = de, own = en) == en && plays(preferred = de, own = fr) == fr && plays(preferred = de) == en)
        assertTrue("the English asked of GOG isn't a choice: a copy that holds the preferred one plays in it",
            plays(holds = listOf(en, de), preferred = de, asked = en) == de && plays(preferred = de, asked = en, own = en) == en)
    }

    /** Why a copy here can't be played in the preferred language (LanguageLack), from GOG's answers alone. */
    @Test fun whyACopyLacksThePreferredLanguage() {
        val en = GameLanguage.english; val de = GameLanguage.of("de")!!; val fr = GameLanguage.of("fr")!!; val pl = GameLanguage.of("pl")!!
        fun lack(preferred: GameLanguage, playable: Boolean = false, onGOG: Boolean = true, copies: List<GameLanguage>?, listed: List<GameLanguage>?) =
            LanguageLack.of(preferred, playable, onGOG, copies, listed)
        assertTrue("nothing said with English preferred, or a copy that plays the preferred language",
            lack(en, copies = emptyList(), listed = listOf(en)) == null && lack(de, playable = true, copies = emptyList(), listed = listOf(en)) == null)
        assertEquals("a game not on GOG says so (DreamWeb)", LanguageLack.NotOnGOG, lack(de, onGOG = false, copies = null, listed = null))
        assertEquals("GOG has a German copy of its own (Sam & Max)", LanguageLack.GogHasCopy, lack(de, copies = listOf(en, de, fr), listed = listOf(en, de, fr)))
        assertEquals("GOG lists German, but the one copy we play hasn't it (Monkey Island 2)", LanguageLack.NotTheVersionWePlay, lack(de, copies = emptyList(), listed = listOf(en, de, fr)))
        assertTrue("GOG English only (Loom); GOG with others but not Polish",
            lack(de, copies = emptyList(), listed = listOf(en)) == LanguageLack.EnglishOnlyOnGOG && lack(pl, copies = emptyList(), listed = listOf(en, de)) == LanguageLack.NotOnGOGInIt)
        assertTrue("until GOG has said both, nothing is claimed of it",
            lack(de, copies = null, listed = listOf(en, de)) == LanguageLack.CopyOnly && lack(de, copies = emptyList(), listed = null) == LanguageLack.CopyOnly)
    }

    /** The best edition, and so the star, never follows a copy's language (28 Nov 2026):
     *  no edition in the game list is told by it, and the same edition in German is the same
     *  edition. The game list's editions are read where the list is built from
     *  (content/details.json, in the checkout: a JVM test has no feed). */
    @Test fun perfectionNeverFollowsTheLanguage() {
        val file = File("../../content/details.json")
        assertTrue("the game list's details aren't at ${file.absolutePath}", file.exists())
        val games = JSONObject(file.readText()).getJSONArray("games")
        val versions = (0 until games.length()).map { games.getJSONObject(it) }.filter { it.has("versions") }
            .associate { it.getString("id") to GameVersions.decode(it.getJSONObject("versions")) }
        val byLanguage = versions.filter { (_, v) -> v.editions.any { "language" in it.match.keys } }.keys
        assertTrue("an edition told by its language: $byLanguage", byLanguage.isEmpty())
        fun copy(extra: String, language: String, description: String) =
            DetectedCopy(engine = "scumm", extra = extra, platform = "pc", language = language, description = description)
        fun edition(id: String, c: DetectedCopy) = versions[id]?.edition(c)
        // As ScummVM named GOG's copies on 28 Nov 2026 (docs/LANGUAGES.md, Proved).
        assertTrue(edition("samnmax", copy("CD", "de", "Sam & Max Hit the Road (CD/German)"))?.best == true
            && edition("samnmax", copy("CD", "de", "x")) == edition("samnmax", copy("CD", "en", "x")))   // Sam & Max's German CD copy is the best edition, as the English one is
        assertTrue(edition("atlantis", copy("Floppy", "de", "Indiana Jones and the Fate of Atlantis (Floppy/DOS/German)"))?.best == false
            && edition("atlantis", copy("Floppy", "en", "x"))?.best == false)           // Fate of Atlantis on floppy isn't the best edition, in German or in English
        assertTrue(edition("atlantis", copy("CD", "en", "x"))?.best == true && edition("atlantis", copy("CD", "de", "x"))?.best == true)   // Fate of Atlantis on CD is, in any language
    }

    /** A game on GOG as more than one product (`gog_also`; docs/DESIGN.md, "A game as two GOG
     *  products"): owning any is owning the game, and the product held is the one asked.
     *  GOGAccountTest.swift's `editions`, case for case: the rule itself and the list's three. The
     *  game list is the checkout's (content/details.json, given to Catalog as the feed it would
     *  have read, as FoldersTest does). Not here: "kept through the cached game list" (Android
     *  keeps the feed's own file and never writes a game back), and the account's view and the
     *  other product's plan, which ask GOG (on a phone: `-gog-fake -gog-owns 1207658699`). */
    @Test fun editions() {
        val sold = GOGProduct(1, listOf("Legacy version (OSX)")); val old = GOGProduct(2); val closed = GOGProduct(3, closed = true)
        fun held(p: List<GOGProduct>, owned: Set<Int>) = GOGAccount.held(p, owned)?.id
        assertTrue(held(listOf(sold, old), emptySet()) == null && held(listOf(sold, old), setOf(9)) == null)   // owning neither product is not owning the game
        assertEquals(2, held(listOf(sold, old), setOf(2)))                              // owning only the second product is owning the game, held as that one
        assertTrue(held(listOf(sold, old), setOf(1)) == 1 && held(listOf(sold, old), setOf(1, 2)) == 1 && held(listOf(old, sold), setOf(1, 2)) == 2)   // owning both, the list's first is the one held
        assertNull(held(emptyList(), setOf(1)))                                         // a game with no GOG product is never owned there
        assertTrue(held(listOf(closed, old), setOf(2, 3)) == 2 && held(listOf(closed, old), setOf(3)) == 3)   // a closed product is held only when no other is owned

        val base = java.nio.file.Files.createTempDirectory("editions").toFile()
        val before = runCatching { Paths.appSupport }.getOrNull()
        try {
            Paths.appSupport = base
            val details = File("../../content/details.json")
            assertTrue("the game list's details aren't at ${details.absolutePath}", details.exists())
            Feed.catalogFile.parentFile!!.mkdirs()
            Feed.catalogFile.writeText(JSONObject().put("wall", JSONArray()).put("games", JSONObject(details.readText()).getJSONArray("games")).toString())
            Catalog.reload()

            val simon = Catalog.game("simon1")!!
            // A product whose game is a goodie stays on the installer route, one with its own game is fetched by its files, a closed one neither.
            assertTrue(!GOGContent.suits(simon, sold) && GOGContent.suits(simon, old) && !GOGContent.suits(simon, closed))
            val json = """{"id":"simon1","title":"Simon","source":{"kind":"shop","store":"GOG","url":"https://www.gog.com/game/x","gog":2134529414},"gog_files":["Legacy version (OSX)"],"gog_also":[{"id":1207658699},{"id":7,"gog_files":["windows"]}]}"""
            // The list's `gog_also` read, after the product it sells, each with its own gog_files and never the game's.
            assertEquals(listOf(GOGProduct(2134529414, listOf("Legacy version (OSX)")), GOGProduct(1207658699), GOGProduct(7, listOf("windows"))),
                Game.decode(JSONObject(json)).gogProducts)
            val bad = """{"id":"x","title":"X","source":{"kind":"shop","store":"GOG","url":"https://www.gog.com/game/x","gog":5},"gog_also":"nonsense"}"""
            assertEquals(listOf(GOGProduct(5)), Game.decode(JSONObject(bad)).gogProducts)   // a gog_also that doesn't read costs the game nothing
            // The list as it is: the three delisted originals, and no product named twice.
            val also = mapOf("simon1" to listOf(1207658699), "simon2" to listOf(1207658700), "t7g" to listOf(1207658999))
            for ((id, ids) in also) assertEquals("editions: $id also counts GOG's $ids", ids, Catalog.game(id)?.gogAlso?.map { it.id })
            val twice = Catalog.all.filter { g -> g.gogProducts.map { it.id }.toSet().size != g.gogProducts.size }.map { it.id }
            assertTrue("editions: no game names a GOG product twice: $twice", twice.isEmpty())
            // The 7th Guest's two products both install; a game with one product has one.
            assertTrue(Catalog.game("t7g")!!.gogProducts.let { !it.first().closed && !it.last().closed && it.size == 2 } && Catalog.game("sword1")?.gogProducts?.size == 1)
            // Sanitarium (coming: its listing in details-coming.json): Enhanced's own installer is the remake
            // (closed); the package brings the Legacy original, the one product installed.
            val coming = JSONObject(File("../../content/details-coming.json").readText()).getJSONArray("games")
            val asylum = (0 until coming.length()).map { coming.getJSONObject(it) }.firstOrNull { it.optString("id") == "asylum" }?.let { Game.decode(it) }
            if (asylum != null) {
                assertTrue("editions: Sanitarium installs only the Legacy original, never Enhanced's remake",
                    asylum.gogProducts.map { it.id } == listOf(1904413710, 1207658811) && asylum.gogProducts.first().closed && !asylum.gogProducts.last().closed
                        && GOGAccount.held(asylum.gogProducts, setOf(1904413710, 1207658811))?.id == 1207658811)
                // Sanitarium (Legacy)'s Windows build, 1.0 SVM, as GOG's public manifests list it (27 Dec 2026):
                // the game under Data/, beside GOG's own ScummVM, which goes (GOGContentTest's case).
                val legacy = listOf("Data/SNTRM.DAT", "Data/RES.000", "Data/res.002", "Data/SCN.006", "Data/vids.cap", "Data/Vids/mov000.smk", "Data/Music/MUS.005",
                    "ScummVM/scummvm.exe", "ScummVM/SDL2.dll", "app/sanitarium.ini", "readme.txt", "manual.pdf")
                val (k, root) = Trim.kept(legacy, asylum)
                assertTrue("Sanitarium (Legacy) keeps the game under Data/, never GOG's ScummVM: $root $k", root == "Data/" && k.toSet() == legacy.take(7).toSet())
            }
            // The product on sale is still the shop's (its link and price): gogID.
            assertEquals(simon.gogProducts.first().id, simon.gogID)
        } finally {
            base.deleteRecursively()
            before?.let { Paths.appSupport = it }
            Catalog.reload()
        }
    }

    @Test fun chunks() {
        val plain = ByteArray(200_000) { ((it * 7) % 251).toByte() }
        val body = zlib(plain)
        val chunk = GOGContent.Chunk(GOGContent.md5(plain), plain.size.toLong(), GOGContent.md5(body), body.size.toLong())
        assertArrayEquals(plain, GOGContent.open(body, chunk))
        val bad = body.copyOf(); bad[bad.size / 2] = (bad[bad.size / 2].toInt() xor 0xFF).toByte()
        assertTrue(runCatching { GOGContent.open(bad, chunk) }.isFailure)
        val wrong = chunk.copy(md5 = "0".repeat(32))
        assertTrue(runCatching { GOGContent.open(body, wrong) }.isFailure)
    }

    /** zlib with its header and Adler-32 trailer, as GOG stores chunks. */
    private fun zlib(d: ByteArray): ByteArray {
        val def = Deflater(); def.setInput(d); def.finish()
        val out = ByteArrayOutputStream(); val buf = ByteArray(65536)
        while (!def.finished()) out.write(buf, 0, def.deflate(buf))
        def.end()
        return out.toByteArray()
    }
}
