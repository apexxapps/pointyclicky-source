// Twin: CastProtocol.swift
package app.apexx.pointyclicky.cast

import java.io.ByteArrayOutputStream

/** The cast's wire (docs/tv/POC.md), shared by the TV receiver (:tv) and, later, the phone's sender.
 *  Every message: u32 length (of what follows), u8 type, the body. Little-endian. */
object CastProtocol {
    /** A cast that breaks by accident: the TV holds its last frame this long, and the phone tries to
     *  get back to it as long, so a blip resumes and a real end doesn't linger. */
    const val GRACE: Double = 3.0

    // no twin: holdStandardStreams (an app a Simulator launches has fds 0-2 closed; an Android process never does).

    /** The TV advertises this (its id in the TXT record); the phone browses for it. */
    const val SERVICE = "_pointyclicky._tcp"
    /** Seconds a phone waits for a TV's handshake before it gives up. */
    const val HANDSHAKE: Double = 6.0
    /** The TXT key a test receiver carries (an emulator's TV): real phones never list it. */
    const val TEST_KEY = "test"
    /** The TV's listener (the phone finds it by DNS-SD; fixed, so a firewall rule or a test can name it). */
    const val TV_PORT = 47801
    /** HELLO's version: 2 brought the game's own cursor; 3 pairing, and the phone connecting to the TV. */
    const val VERSION = 3

    enum class Refusal(val raw: Int) { WRONG_CODE(1), NOT_PAIRED(2), BAD_PROOF(3), NOT_STORED(4) }

    /** The message kinds (CastProtocol.Kind). */
    enum class Kind(val raw: Int) {
        HELLO(1),         // phone -> TV: u16 version
        PALETTE(2),       // phone -> TV: u16 first, u16 count, count x RGB
        FRAME(3),         // phone -> TV: see CastReceiver.frame
        AUDIO(4),         // phone -> TV: u32 seq, u64 tCapture, u32 rate, u8 channels, u8 0, s16 interleaved PCM
        POINTER(5),       // phone -> TV: u64 t, i16 x, i16 y (game pixels)
        PING(6),          // TV -> phone: u64 tTV
        PONG(7),          // phone -> TV: u64 tTV (echoed), u64 tPhone
        CURSOR(8),        // phone -> TV: u16 w, u16 h, i16 hotspot x, y, u32 scale x, y (1 << 16 = the game's), w x h RGBA
        CURSOR_SHOWN(9),  // phone -> TV: u8 1 drawn, 0 hidden
        LOOK(10),         // phone -> TV: u8 scanlines (0 off, else the game's lines and vignette)
        BYE(22),          // phone -> TV: the reason (a field); the cast ends on purpose, the TV straight back to its loop
        CUT(30),          // clips only: a cut between two shots; the TV crossfades over it
        // The handshake (CastPairing.kt); fields are u8 length + bytes.
        PAIR(11),         // phone -> TV: phone id, phone name, phone's X25519 public key
        PAIR_REPLY(12),   // TV -> phone: TV id, TV name, TV's public key
        PAIR_PROOF(13),   // phone -> TV: HMAC(key, "phone", phonePub, tvPub)
        PAIR_DONE(14),    // TV -> phone: HMAC(key, "tv", phonePub, tvPub)
        REFUSED(15),      // TV -> phone: u8 Refusal, then the TV closes
        AUTH(16),         // phone -> TV: phone id, nonce P
        CHALLENGE(17),    // TV -> phone: TV id, nonce T, HMAC(key, "tv", P, T)
        AUTH_PROOF(18),   // phone -> TV: HMAC(key, "phone", P, T)
        WELCOME(19),      // TV -> phone: proven; the phone streams from here
        PAIR_CONFIRM(20), // phone -> TV: HMAC(key, "phone confirms", phonePub, tvPub)
        PAIR_STORED(21);  // TV -> phone: HMAC(key, "tv stored", phonePub, tvPub)

        companion object {
            private val byRaw = entries.associateBy { it.raw }
            fun of(raw: Int): Kind? = byRaw[raw]
        }
    }

    /** This device's clock in nanoseconds (iOS: mach's uptime; here the monotonic clock). Each side
     *  only ever compares its own times; the pings match the two. */
    fun now(): Long = System.nanoTime()

    fun message(kind: Kind, body: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(5 + body.size)
        val n = body.size + 1
        out[0] = n.toByte(); out[1] = (n ushr 8).toByte(); out[2] = (n ushr 16).toByte(); out[3] = (n ushr 24).toByte()
        out[4] = kind.raw.toByte()
        body.copyInto(out, 5)
        return out
    }

    fun u64(v: Long): ByteArray = ByteArray(8) { (v ushr (8 * it)).toByte() }
}

/** Reads a message body front to back. */
class CastReader(val data: ByteArray, var at: Int = 0, val end: Int = data.size) {
    fun u8(): Int = data[at++].toInt() and 0xFF
    fun u16(): Int = u8() or (u8() shl 8)
    fun u32(): Long = u16().toLong() or (u16().toLong() shl 16)
    fun u64(): Long = u32() or (u32() shl 32)
    val remaining: Int get() = end - at
    fun rest(): ByteArray = data.copyOfRange(at, end).also { at = end }
    fun take(n: Int): ByteArray = data.copyOfRange(at, at + n).also { at += n }

    /** A short length-prefixed field (the handshake's), or null if the body ends first. */
    fun field(): ByteArray? {
        if (at >= end) return null
        val n = u8()
        if (at + n > end) return null
        return take(n)
    }
    fun text(): String? = field()?.toString(Charsets.UTF_8)
}

/** Builds a message body: little-endian numbers and the handshake's short fields. */
class CastWriter {
    private val out = ByteArrayOutputStream()
    fun u8(v: Int) = apply { out.write(v and 0xFF) }
    fun u16(v: Int) = apply { u8(v); u8(v ushr 8) }
    fun u32(v: Long) = apply { u16(v.toInt()); u16((v ushr 16).toInt()) }
    fun u64(v: Long) = apply { u32(v); u32(v ushr 32) }
    fun bytes(b: ByteArray) = apply { out.write(b) }
    fun field(b: ByteArray) = apply { u8(b.size); out.write(b) }
    fun field(s: String) = field(s.toByteArray(Charsets.UTF_8))
    fun build(): ByteArray = out.toByteArray()
}
