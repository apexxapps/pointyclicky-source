// Twin: GOGAccountTest.swift and GOGContentTest.swift (`-gog-test`), the checks that need neither a
// sign-in, the network nor the game list: case for case. The live parts (every catalogue game
// against GOG's product API, a public file reassembled, the plans) run on a phone, not here.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.GOGContent
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Trim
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
