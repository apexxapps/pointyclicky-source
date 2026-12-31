// Twin: CastPairing.swift
package app.apexx.pointyclicky.cast

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/* The pairing (docs/tv/POC.md, "Pairing"), shared by the TV and, later, the phone.
 *
 * A phone casts only to a TV it's paired with, and a TV takes only its paired phones. Pairing: the TV
 * shows a four-letter code; the phone asks for it. Both make a one-off X25519 key, swap the public
 * halves, and derive the pair's key from the shared secret with the code as salt (HKDF-SHA256); the
 * phone proves it knew the code (an HMAC over the exchange), then the TV does. Each side keeps the
 * key, and only once both agree: the phone confirms it checked the TV's proof, the TV keeps the key
 * and says so, and only then does the phone keep it and say Paired. Every cast after starts with both
 * proving they hold it: fresh nonces from each, an HMAC each way, the TV's first. The stream itself
 * isn't encrypted, and a four-letter code over an unauthenticated exchange can be guessed offline
 * from the phone's proof by someone already in the middle: a real version uses a PAKE. */

/** A device at the other end of a pairing. */
data class CastPeer(val id: String, val name: String)

/** The pairings this device keeps: peers and their keys. iOS keeps each in the Keychain for this
 *  device only; here the list is one blob sealed by an Android Keystore key that never leaves the
 *  device (`KeystoreBlob`), or a plain store in a JVM test. */
class CastPairings(private val store: Store) {
    /** Where the list lives, as one string. */
    interface Store { fun read(): String?; fun write(text: String): Boolean }

    private val lock = Any()

    fun peers(): List<CastPeer> = synchronized(lock) { load().map { it.peer } }
    fun key(id: String): ByteArray? = synchronized(lock) { load().firstOrNull { it.peer.id == id }?.key }

    /** Keeps it; true once it's really there (read back). */
    fun add(peer: CastPeer, key: ByteArray): Boolean = synchronized(lock) {
        val all = load().filter { it.peer.id != peer.id } + Entry(peer, key)
        save(all)
        load().any { it.peer.id == peer.id && it.key.contentEquals(key) }
    }

    fun remove(id: String) = synchronized(lock) { save(load().filter { it.peer.id != id }) }

    private class Entry(val peer: CastPeer, val key: ByteArray)

    private fun load(): List<Entry> {
        val text = store.read() ?: return emptyList()
        return try {
            val a = JSONArray(text)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Entry(CastPeer(o.getString("id"), o.getString("name")), Base64.getDecoder().decode(o.getString("key")))
            }
        } catch (e: Exception) { emptyList() }
    }

    private fun save(all: List<Entry>) {
        val a = JSONArray()
        for (e in all) a.put(JSONObject().put("id", e.peer.id).put("name", e.peer.name).put("key", Base64.getEncoder().encodeToString(e.key)))
        store.write(a.toString())
    }

    /** The Keychain's twin: the list sealed (AES-GCM) by a key made in the Android Keystore, which can't
     *  be read out or carried to another device, kept in its own prefs file (left out of any backup:
     *  the receiver's manifest allows none). */
    class KeystoreBlob(context: Context) : Store {
        private val prefs = context.getSharedPreferences("tv-pairing", Context.MODE_PRIVATE)

        override fun read(): String? {
            val sealed = prefs.getString("sealed", null) ?: return null
            return try {
                val raw = Base64.getDecoder().decode(sealed)
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
                String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
            } catch (e: Exception) { null }
        }

        override fun write(text: String): Boolean = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val sealed = c.iv + c.doFinal(text.toByteArray(Charsets.UTF_8))
            prefs.edit().putString("sealed", Base64.getEncoder().encodeToString(sealed)).commit()
        } catch (e: Exception) { false }

        private fun key(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(SERVICE, null) as? SecretKey)?.let { return it }
            val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            g.init(KeyGenParameterSpec.Builder(SERVICE, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            return g.generateKey()
        }
    }

    companion object { const val SERVICE = "app.apexx.pointyclicky.tv-pairing" }
}

/** The handshake's arithmetic (both ends do the same). */
object CastPair {
    /** The TV's pairing code: four capital letters, no vowels, so a code never spells a word; Y kept:
     *  21 letters, 194,481 codes. */
    val letters: List<Char> = "BCDFGHJKLMNPQRSTVWXYZ".toList()
    const val LENGTH = 4
    private val random = SecureRandom()
    fun newCode(): String = String(CharArray(LENGTH) { letters[random.nextInt(letters.size)] })
    /** What someone typed or pasted, as a code: capitals, only the code's letters, at most four. */
    fun cleaned(typed: String): String = typed.uppercase().filter { it in letters }.take(LENGTH)

    /** The pair's key, from the exchange and the code; null for a public key that can't be used. */
    fun key(mine: ByteArray, theirs: ByteArray, code: String, phonePub: ByteArray, tvPub: ByteArray): ByteArray? {
        val secret = X25519.sharedSecret(mine, theirs) ?: return null
        return hkdf(secret, code.toByteArray(Charsets.UTF_8), "pointyclicky tv pairing".toByteArray(Charsets.UTF_8) + phonePub + tvPub, 32)
    }

    /** One side's proof: who it is ("phone" or "tv") and what it proves over. */
    fun proof(key: ByteArray, side: String, vararg parts: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        m.update(side.toByteArray(Charsets.UTF_8))
        for (p in parts) m.update(p)
        return m.doFinal()
    }

    fun check(tag: ByteArray, key: ByteArray, side: String, vararg parts: ByteArray): Boolean =
        MessageDigest.isEqual(tag, proof(key, side, *parts))

    fun nonce(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    /** HKDF-SHA256 (RFC 5869), as CryptoKit's `hkdfDerivedSymmetricKey`. */
    fun hkdf(secret: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val extract = Mac.getInstance("HmacSHA256")
        extract.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = extract.doFinal(secret)
        val expand = Mac.getInstance("HmacSHA256")
        expand.init(SecretKeySpec(prk, "HmacSHA256"))
        var t = ByteArray(0)
        var out = ByteArray(0)
        var i = 1
        while (out.size < length) {
            expand.update(t); expand.update(info); expand.update(i.toByte())
            t = expand.doFinal()
            out += t
            i++
        }
        return out.copyOf(length)
    }
}
