// Twin: TVCast.swift (the phone's side of the handshake, played against the receiver as an iPhone plays it)
package app.apexx.pointyclicky.tv

import app.apexx.pointyclicky.cast.CastPair
import app.apexx.pointyclicky.cast.CastPairings
import app.apexx.pointyclicky.cast.CastProtocol
import app.apexx.pointyclicky.cast.CastProtocol.Kind
import app.apexx.pointyclicky.cast.CastReader
import app.apexx.pointyclicky.cast.CastWriter
import app.apexx.pointyclicky.cast.X25519
import app.apexx.pointyclicky.tv.cast.CastReceiver
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The receiver over a real socket, the phone's turns written as TVCast.swift writes them: a pairing by
 *  the code (and a wrong code refused), a cast proven by the pairing's key, then a palette and a frame
 *  drawn into the picture, a goodbye ending it; a phone it doesn't know refused; a long message before
 *  the proof cut off. */
class CastReceiverTest {
    private var kept: String? = null
    private val pairings = CastPairings(object : CastPairings.Store {
        override fun read() = kept
        override fun write(text: String): Boolean { kept = text; return true }
    })
    private lateinit var receiver: CastReceiver
    private val states = LinkedBlockingQueue<String>()
    private val pictures = LinkedBlockingQueue<CastReceiver.Picture>()
    private val live = LinkedBlockingQueue<String>()
    private var port = 0

    @Before fun start() {
        port = ServerSocket(0).use { it.localPort }
        receiver = CastReceiver("tv-1", pairings).apply {
            name = "Lounge TV"; pinnedCode = "BXTW"; syncPicture = false
            onState = { states.add(it) }
            onPicture = { pictures.add(it) }
            onLive = { live.add(it) }
        }
        receiver.start(null, port)
        waitFor { it.startsWith("Waiting") }
    }

    @After fun stop() { receiver.stop() }

    private fun waitFor(match: (String) -> Boolean): String {
        while (true) { val s = states.poll(5, TimeUnit.SECONDS) ?: error("no state"); if (match(s)) return s }
    }

    private class Phone(port: Int) {
        val s = Socket("127.0.0.1", port).apply { soTimeout = 5000; tcpNoDelay = true }
        val input = DataInputStream(s.getInputStream())
        fun send(kind: Kind, body: ByteArray = ByteArray(0)) { s.getOutputStream().write(CastProtocol.message(kind, body)) }
        /** One whole message, skipping the TV's pings. */
        fun next(): Pair<Kind, CastReader> {
            while (true) {
                val h = ByteArray(4); input.readFully(h)
                val n = (h[0].toInt() and 0xFF) or ((h[1].toInt() and 0xFF) shl 8) or ((h[2].toInt() and 0xFF) shl 16) or ((h[3].toInt() and 0xFF) shl 24)
                val b = ByteArray(n); input.readFully(b)
                val k = Kind.of(b[0].toInt() and 0xFF)!!
                if (k != Kind.PING) return k to CastReader(b, 1)
            }
        }
        fun closed(): Boolean = try { input.read() == -1 } catch (e: java.io.IOException) { true }
    }

    /** TVCast.pair: the code typed, both proofs, the confirm; the key, or null if refused. */
    private fun pair(code: String): ByteArray? {
        val p = Phone(port)
        val mine = X25519.privateKey(); val phonePub = X25519.publicKey(mine)
        p.send(Kind.PAIR, CastWriter().field("phone-1").field("Simon's iPhone").field(phonePub).build())
        val (k1, reply) = p.next(); assertEquals(Kind.PAIR_REPLY, k1)
        assertEquals("tv-1", reply.text()); assertEquals("Lounge TV", reply.text())
        val tvPub = reply.field()!!
        val key = CastPair.key(mine, tvPub, CastPair.cleaned(code), phonePub, tvPub)!!
        p.send(Kind.PAIR_PROOF, CastWriter().field(CastPair.proof(key, "phone", phonePub, tvPub)).build())
        val (k2, done) = p.next()
        if (k2 == Kind.REFUSED) { assertEquals(CastProtocol.Refusal.WRONG_CODE.raw, done.u8()); assertTrue(p.closed()); return null }
        assertEquals(Kind.PAIR_DONE, k2)
        assertTrue(CastPair.check(done.field()!!, key, "tv", phonePub, tvPub))
        p.send(Kind.PAIR_CONFIRM, CastWriter().field(CastPair.proof(key, "phone confirms", phonePub, tvPub)).build())
        val (k3, stored) = p.next(); assertEquals(Kind.PAIR_STORED, k3)
        assertTrue(CastPair.check(stored.field()!!, key, "tv stored", phonePub, tvPub))
        p.s.close()
        return key
    }

    /** TVCast.prove: both prove the pairing (the TV first), then the TV's welcome. */
    private fun prove(id: String, key: ByteArray): Phone {
        val p = Phone(port)
        val nP = CastPair.nonce()
        p.send(Kind.AUTH, CastWriter().field(id).field(nP).build())
        val (k, c) = p.next(); assertEquals(Kind.CHALLENGE, k)
        assertEquals("tv-1", c.text())
        val nT = c.field()!!
        assertTrue(CastPair.check(c.field()!!, key, "tv", nP, nT))
        p.send(Kind.AUTH_PROOF, CastWriter().field(CastPair.proof(key, "phone", nP, nT)).build())
        assertEquals(Kind.WELCOME, p.next().first)
        return p
    }

    @Test fun pairsCastsAndDraws() {
        assertNull(pair("bxtv"))                          // a wrong code: refused
        val key = pair("bxtw")!!                          // typed in lower case, cleaned
        waitFor { it == "paired with Simon's iPhone" }
        assertArrayEquals(key, pairings.key("phone-1"))
        val p = prove("phone-1", key)
        assertEquals("Simon's iPhone", live.poll(5, TimeUnit.SECONDS))
        // A palette (index 1 red, 2 green) and a 4x2 indexed frame, one band, raw.
        p.send(Kind.PALETTE, CastWriter().u16(1).u16(2).bytes(byteArrayOf(-1, 0, 0, 0, -1, 0)).build())
        val raw = byteArrayOf(1, 2, 1, 2, 2, 1, 2, 1)
        p.send(Kind.FRAME, CastWriter().u32(7).u64(1).u64(0).u64(2).u16(4).u16(2).u8(1).u8(0).u32(raw.size.toLong()).u16(1)
            .u16(0).u16(0).u16(4).u16(2).bytes(raw).build())
        val pic = pictures.poll(5, TimeUnit.SECONDS)
        assertNotNull(pic); pic!!
        assertEquals(7L, pic.seq); assertEquals(4, pic.width); assertEquals(2, pic.height)
        assertArrayEquals(byteArrayOf(-1, 0, 0, -1), pic.rgba.copyOfRange(0, 4))          // red
        assertArrayEquals(byteArrayOf(0, -1, 0, -1), pic.rgba.copyOfRange(4, 8))          // green
        // A band repainted alone, LZ4'd as PTCast packs it: just the literals here.
        val band = byteArrayOf(2, 2)
        val lz4 = byteArrayOf(0x20, 2, 2)                   // one token, two literals, the last sequence
        p.send(Kind.FRAME, CastWriter().u32(8).u64(1).u64(0).u64(2).u16(4).u16(2).u8(1).u8(1).u32(band.size.toLong()).u16(1)
            .u16(0).u16(0).u16(2).u16(1).bytes(lz4).build())
        val pic2 = pictures.poll(5, TimeUnit.SECONDS)!!
        assertArrayEquals(byteArrayOf(0, -1, 0, -1), pic2.rgba.copyOfRange(0, 4))         // green now
        // The phone says goodbye: the cast ends, said as deliberate.
        p.send(Kind.BYE, CastWriter().field("brought back").build())
        assertTrue(waitFor { it.contains("the cast ended") }.contains(CastReceiver.GOODBYE))
    }

    @Test fun refusesAPhoneItDoesntKnow() {
        val p = Phone(port)
        p.send(Kind.AUTH, CastWriter().field("stranger").field(CastPair.nonce()).build())
        val (k, r) = p.next()
        assertEquals(Kind.REFUSED, k); assertEquals(CastProtocol.Refusal.NOT_PAIRED.raw, r.u8())
        assertTrue(p.closed())
    }

    @Test fun cutsOffALongMessageBeforeTheProof() {
        val p = Phone(port)
        p.send(Kind.FRAME, ByteArray(2000))
        assertTrue(p.closed())
    }
}
