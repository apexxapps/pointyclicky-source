// Twin: CastPairing.swift (the iOS code's own answers: tools/tv/vectors.sh writes tools/tv/vectors/cast-vectors.json)
package app.apexx.pointyclicky.cast

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/** The wire, the pairing's keys and proofs, the code's letters, LZ4 and clips, against what the
 *  iOS code (PointyClickyTV/Cast) answers to the same inputs: a TV here must pair and play with an
 *  iPhone there. */
class CastVectorsTest {
    private val v: JSONObject by lazy {
        // From android/cast (Gradle's working dir for the module's tests) up to the repo.
        val f = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "tools/tv/vectors/cast-vectors.json") }.first { it.exists() }
        JSONObject(f.readText())
    }
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun constants() {
        val c = v.getJSONObject("constants")
        assertEquals(c.getString("service"), CastProtocol.SERVICE)
        assertEquals(c.getString("testKey"), CastProtocol.TEST_KEY)
        assertEquals(c.getInt("tvPort"), CastProtocol.TV_PORT)
        assertEquals(c.getInt("version"), CastProtocol.VERSION)
        assertEquals(c.getDouble("handshake"), CastProtocol.HANDSHAKE, 0.0)
        assertEquals(c.getDouble("grace"), CastProtocol.GRACE, 0.0)
        assertEquals(c.getString("letters"), String(CastPair.letters.toCharArray()))
        assertEquals(c.getInt("length"), CastPair.LENGTH)
        val kinds = c.getJSONObject("kinds")
        assertEquals(kinds.length(), CastProtocol.Kind.entries.size)
        for (k in CastProtocol.Kind.entries) {
            val name = k.name.lowercase().split('_').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar(Char::uppercase) }.joinToString("")
            assertEquals(name, kinds.getInt(name), k.raw)
        }
        val refusals = c.getJSONObject("refusals")
        for (r in CastProtocol.Refusal.entries) {
            val name = r.name.lowercase().split('_').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar(Char::uppercase) }.joinToString("")
            assertEquals(name, refusals.getInt(name), r.raw)
        }
    }

    @Test fun cleanedCodes() {
        val a = v.getJSONArray("cleaned")
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            assertEquals(o.getString("typed"), o.getString("code"), CastPair.cleaned(o.getString("typed")))
        }
        repeat(200) { val c = CastPair.newCode(); assertEquals(4, c.length); assertEquals(c, CastPair.cleaned(c)) }
    }

    @Test fun messages() {
        val a = v.getJSONArray("messages")
        assertEquals(a.getJSONObject(0).getString("wire"), hex(CastProtocol.message(CastProtocol.Kind.PING, CastProtocol.u64(0x0102030405060708))))
        assertEquals(a.getJSONObject(1).getString("wire"), hex(CastProtocol.message(CastProtocol.Kind.WELCOME)))
        assertEquals(a.getJSONObject(2).getString("wire"), hex(CastProtocol.message(CastProtocol.Kind.LOOK, byteArrayOf(1))))
        val fields = hex(a.getJSONObject(3).getString("fields"))
        assertArrayEquals(fields, CastWriter().field("phone-1").field(byteArrayOf(1, 2, 3)).field("").build())
        val r = CastReader(fields)
        assertEquals("phone-1", r.text()); assertArrayEquals(byteArrayOf(1, 2, 3), r.field()); assertEquals("", r.text()); assertNull(r.field())
        // A field that runs past the body is refused, not read.
        assertNull(CastReader(byteArrayOf(5, 1, 2)).field())
    }

    @Test fun pairing() {
        val p = v.getJSONObject("pairing")
        val phonePriv = hex(p.getString("phonePriv")); val tvPriv = hex(p.getString("tvPriv"))
        val phonePub = X25519.publicKey(phonePriv); val tvPub = X25519.publicKey(tvPriv)
        assertEquals(p.getString("phonePub"), hex(phonePub))
        assertEquals(p.getString("tvPub"), hex(tvPub))
        assertEquals(p.getString("shared"), hex(X25519.sharedSecret(phonePriv, tvPub)!!))
        val code = p.getString("code")
        val kPhone = CastPair.key(phonePriv, tvPub, code, phonePub, tvPub)!!
        val kTV = CastPair.key(tvPriv, phonePub, code, phonePub, tvPub)!!
        assertEquals(p.getString("key"), hex(kPhone))
        assertEquals(p.getString("key"), hex(kTV))
        assertEquals(p.getString("keyWithWrongCode"), hex(CastPair.key(tvPriv, phonePub, "BXTV", phonePub, tvPub)!!))
        assertEquals(p.getString("phoneProof"), hex(CastPair.proof(kTV, "phone", phonePub, tvPub)))
        assertEquals(p.getString("tvProof"), hex(CastPair.proof(kTV, "tv", phonePub, tvPub)))
        assertEquals(p.getString("phoneConfirms"), hex(CastPair.proof(kTV, "phone confirms", phonePub, tvPub)))
        assertEquals(p.getString("tvStored"), hex(CastPair.proof(kTV, "tv stored", phonePub, tvPub)))
        val nP = hex(p.getString("nP")); val nT = hex(p.getString("nT"))
        assertEquals(p.getString("authTV"), hex(CastPair.proof(kTV, "tv", nP, nT)))
        assertEquals(p.getString("authPhone"), hex(CastPair.proof(kTV, "phone", nP, nT)))
        assertTrue(CastPair.check(hex(p.getString("phoneProof")), kTV, "phone", phonePub, tvPub))
        assertFalse(CastPair.check(hex(p.getString("phoneProof")), hex(p.getString("keyWithWrongCode")), "phone", phonePub, tvPub))
        assertFalse(CastPair.check(hex(p.getString("phoneProof")), kTV, "tv", phonePub, tvPub))
    }

    /** RFC 7748 §5.2 and §6.1: the curve itself. */
    @Test fun x25519Rfc() {
        assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552",
            hex(X25519.scalarMult(hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
                hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"))))
        val alice = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bob = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", hex(X25519.publicKey(alice)))
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", hex(X25519.publicKey(bob)))
        assertEquals("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742", hex(X25519.sharedSecret(alice, X25519.publicKey(bob))!!))
        assertNull(X25519.sharedSecret(alice, ByteArray(32)))
        val a = X25519.privateKey(); val b = X25519.privateKey()
        assertArrayEquals(X25519.sharedSecret(a, X25519.publicKey(b)), X25519.sharedSecret(b, X25519.publicKey(a)))
    }

    @Test fun lz4FromApplesEncoder() {
        val a = v.getJSONArray("lz4")
        for (i in 0 until a.length()) {
            val raw = Base64.getDecoder().decode(a.getJSONObject(i).getString("raw"))
            val packed = Base64.getDecoder().decode(a.getJSONObject(i).getString("packed"))
            val out = ByteArray(raw.size)
            assertEquals(raw.size, Lz4.decode(packed, 0, packed.size, out))
            assertArrayEquals(raw, out)
            // Cut short, it's refused rather than read past.
            assertTrue(Lz4.decode(packed, 0, packed.size / 2, ByteArray(raw.size)) != raw.size)
        }
    }

    @Test fun clip() {
        val c = v.getJSONObject("clip")
        val clip = CastClip.parse(hex(c.getString("file")))!!
        assertEquals(3, clip.messages.size)
        assertEquals(c.getDouble("seconds"), clip.seconds, 0.0)
        assertEquals(c.getString("file"), hex(clip.data))
        assertEquals(c.getString("shrunk"), hex(clip.shrunk().data))
        assertNull(CastClip.parse("PCCLIP2\n".toByteArray()))
    }

    @Test fun pairingsKeepAndForget() {
        var kept: String? = null
        val p = CastPairings(object : CastPairings.Store {
            override fun read() = kept
            override fun write(text: String): Boolean { kept = text; return true }
        })
        val key = ByteArray(32) { it.toByte() }
        assertTrue(p.add(CastPeer("phone-1", "Simon's iPhone"), key))
        assertTrue(p.add(CastPeer("phone-2", "iPad"), ByteArray(32)))
        assertArrayEquals(key, p.key("phone-1"))
        assertEquals(listOf("Simon's iPhone", "iPad"), p.peers().map { it.name })
        p.remove("phone-1")
        assertNull(p.key("phone-1"))
        // A store that can't keep it says so: the TV refuses with notStored.
        val broken = CastPairings(object : CastPairings.Store { override fun read(): String? = null; override fun write(text: String) = false })
        assertFalse(broken.add(CastPeer("x", "x"), key))
    }
}
