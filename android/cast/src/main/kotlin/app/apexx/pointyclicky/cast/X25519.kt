// Twin: CastPairing.swift (CryptoKit's Curve25519.KeyAgreement, which the pairing uses)
package app.apexx.pointyclicky.cast

import java.math.BigInteger
import java.security.SecureRandom

/** X25519 (RFC 7748), the key agreement the pairing uses, written out: Android's own ("XDH")
 *  arrives only in API 33, and the TV app runs from Android 9 (Fire TV, older Android TVs). Only
 *  ever a one-off key per pairing, so plain BigInteger arithmetic is quick enough; held by RFC 7748's
 *  vectors and CryptoKit's own answers (CastVectorsTest). */
object X25519 {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24 = BigInteger.valueOf(121665)
    private val BASE = ByteArray(32).also { it[0] = 9 }

    /** A new private key: 32 random bytes (clamped when used). */
    fun privateKey(): ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }

    fun publicKey(privateKey: ByteArray): ByteArray = scalarMult(privateKey, BASE)

    /** The shared secret, or null where it would be all zeros (a low-order point: CryptoKit throws). */
    fun sharedSecret(privateKey: ByteArray, theirPublic: ByteArray): ByteArray? {
        if (theirPublic.size != 32) return null
        val s = scalarMult(privateKey, theirPublic)
        return if (s.all { it == 0.toByte() }) null else s
    }

    /** RFC 7748 §5: the Montgomery ladder. */
    fun scalarMult(k: ByteArray, u: ByteArray): ByteArray {
        val scalar = k.copyOf(32)
        scalar[0] = (scalar[0].toInt() and 248).toByte()
        scalar[31] = ((scalar[31].toInt() and 127) or 64).toByte()
        val uBytes = u.copyOf(32)
        uBytes[31] = (uBytes[31].toInt() and 127).toByte()
        val x1 = littleEndian(uBytes).mod(P)
        var x2 = BigInteger.ONE; var z2 = BigInteger.ZERO
        var x3 = x1; var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val bit = (scalar[t ushr 3].toInt() ushr (t and 7)) and 1
            swap = swap xor bit
            if (swap == 1) { val a = x2; x2 = x3; x3 = a; val b = z2; z2 = z3; z3 = b }
            swap = bit
            val a = x2.add(z2).mod(P); val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P); val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P); val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P); val cb = c.multiply(b).mod(P)
            x3 = da.add(cb).mod(P).let { it.multiply(it).mod(P) }
            z3 = x1.multiply(da.subtract(cb).mod(P).let { it.multiply(it).mod(P) }).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }
        if (swap == 1) { x2 = x3; z2 = z3 }
        return toLittleEndian(x2.multiply(z2.modPow(P.subtract(BigInteger.valueOf(2)), P)).mod(P))
    }

    private fun littleEndian(b: ByteArray): BigInteger = BigInteger(1, b.reversedArray())

    private fun toLittleEndian(v: BigInteger): ByteArray {
        val big = v.toByteArray()
        val out = ByteArray(32)
        for (i in 0 until minOf(32, big.size)) out[i] = big[big.size - 1 - i]
        return out
    }
}
