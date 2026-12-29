// Twin: AppProof.swift (server: server/api/src/keyattest.ts, integrity.ts; the contract: android/SERVER.md)
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.services.Http
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/** Proof that a hint request comes from a genuine copy of PointyClicky on a real phone (App
 *  Attest's twin, Twin's mapping): once per install, a Keystore key made with our server's
 *  challenge, its certificate chain vouched for by Google's attestation roots, and Play Integrity
 *  asked once, at registration. Every request after: the exact body signed by that key, with a
 *  counter that only goes up. The emulator can't attest for real: a debug build sends the
 *  developer's token from a launch extra (`-dev-token`), never compiled in, as the iOS simulator
 *  does with PC_DEV_TOKEN.
 *
 *  The proof never stops a paying player: when it can't prove anything, the request carries the
 *  Play purchase token or a Hint Pass instead (`fallback`, for a hint and the shelf's token alike;
 *  SERVER.md §3). */
object AppProof {
    private const val ALIAS = "nudgeai"
    private const val KEY = "attestKeyID"                 // device-only (Prefs), as iOS's UserDefaults key
    private const val COUNTER = "attestKeyID.counter"
    /** The Cloud project Play Integrity's requests are made under (Play Console › App integrity;
     *  app/build.gradle.kts). Were it 0, registration would send no Integrity token, which the
     *  production server refuses. */
    private val cloudProject: Long = BuildConfig.PLAY_CLOUD_PROJECT
    private val lock = Mutex()
    /** After a refusal that isn't the network, registration rests a day (SERVER.md §1). */
    private var restUntil = 0L

    class Unsupported : Exception("unsupported")
    class Resting : Exception("resting")
    class Refused(val why: String) : Exception("attestation refused: $why")

    /** Headers that prove this request, signed over `body`. Throws when this phone can't prove
     *  itself right now; the caller falls back. */
    suspend fun headers(body: ByteArray): Map<String, String> {
        if (BuildConfig.DEBUG) DevArgs.value("-dev-token")?.let { return mapOf("X-PC-Dev" to it) }
        if (System.currentTimeMillis() < restUntil) throw Resting()
        return try { signed(body) } catch (e: IOException) { throw e }      // the network, not the key: no rest
        catch (e: Exception) { restUntil = System.currentTimeMillis() + 86_400_000; throw e }
    }

    private suspend fun signed(body: ByteArray): Map<String, String> = withContext(Dispatchers.IO) {
        val keyId = lock.withLock { attestedKey() }
        val key = (KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(ALIAS, null) as? PrivateKey)
            ?: run { forget(); throw Refused("key gone") }
        val counter = (Prefs.int(COUNTER) ?: 0) + 1
        Prefs.set(COUNTER, counter)
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(key); update("pc-android-1:$counter:".toByteArray()); update(body); sign()
        }
        mapOf("X-PC-Key" to keyId, "X-PC-Counter" to counter.toString(), "X-PC-Signature" to b64(sig))
    }

    /** The server didn't know the key (wiped, or the app reinstalled): start again. */
    fun forget() {
        Prefs.remove(KEY); Prefs.remove(COUNTER)
        restUntil = 0
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }

    private suspend fun attestedKey(): String {
        Prefs.string(KEY)?.let { return it }
        val challenge = post("v1/attest/challenge", JSONObject()).optString("challenge")
        val raw = Base64.decode(challenge, Base64.DEFAULT)
        val publicKey = makeKey(raw)
        val point = publicKey.takeLast(65).toByteArray()                // 04 || X || Y: the SPKI's end
        val idBytes = MessageDigest.getInstance("SHA-256").digest(point)
        val keyId = b64(idBytes)
        val chain = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getCertificateChain(ALIAS).map { b64(it.encoded) }
        val body = JSONObject().put("keyId", keyId).put("challenge", challenge).put("chain", JSONArray(chain))
        integrity(raw + idBytes)?.let { body.put("integrity", it) }
        val reply = post("v1/attest/android", body)
        if (!reply.optBoolean("ok")) throw Refused("not ok")
        Prefs.set(KEY, keyId); Prefs.set(COUNTER, 0)
        AppLog.note("appproof", "attested (${reply.optString("env", "?")})")
        return keyId
    }

    /** A P-256 signing key with the challenge in its attestation, in StrongBox where the phone has
     *  one, else the TEE. Its public key, encoded (SPKI). */
    private fun makeKey(challenge: ByteArray): ByteArray {
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
        fun spec(strong: Boolean) = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setAttestationChallenge(challenge)
            .setIsStrongBoxBacked(strong)
            .build()
        val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        return try { gen.initialize(spec(true)); gen.generateKeyPair().public.encoded }
        catch (_: StrongBoxUnavailableException) { gen.initialize(spec(false)); gen.generateKeyPair().public.encoded }
    }

    /** Play Integrity's standard request, its requestHash the hex SHA-256 of `binding`: this
     *  registration's (SERVER.md §1.4), or a shelf token request's exact body (§7, ShelfPass); null
     *  where it can't be asked (no Cloud project, no Play services: the emulator). Asked by the
     *  store's process (Store.kt): Play Integrity's library never runs in this one. */
    suspend fun integrity(binding: ByteArray): String? {
        if (cloudProject == 0L) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(binding).joinToString("") { "%02x".format(it) }
        return Store.integrity(cloudProject, hash).also { if (it == null) AppLog.note("appproof", "no integrity token") }
    }

    private suspend fun post(path: String, body: JSONObject): JSONObject {
        val r = Http.post(path, body, timeoutSeconds = 20) ?: throw IOException("no answer")
        if (r.status == 401) throw Refused(runCatching { JSONObject(String(r.body)).optString("reason") }.getOrDefault(""))
        if (r.status != 200) throw IOException("server ${r.status}")
        return runCatching { JSONObject(String(r.body)) }.getOrElse { JSONObject() }
    }

    // The fallback: what else shows a request is ours, beside the key or in its place (SERVER.md §3
    // and §7). One place for a hint (NudgeAI.send) and the shelf's token (ShelfPass.ask), so a header
    // renamed or a new proof reaches both (recce 1 Dec, A1).

    /** Dev: `-proof-fallback` skips the key and takes the fallback, keeping the dev token. */
    val forcedFallback: Boolean get() = BuildConfig.DEBUG && DevArgs.has("-proof-fallback")

    /** The purchases that go with a request, and the fallback's own word: PointyClicky+'s Play token
     *  (X-PC-Play-Token), a Hint Pass's (X-PC-Play-Pass), and, when `why` is given (the key couldn't
     *  prove this phone), `X-PC-Proof: subscription; <why>`. `passFor`: that game's pass, if held;
     *  null: the first pass held (the shelf names no game). Also says whose pass went. `askStore = false`
     *  sends only the purchases the phone already knows, never waiting on the store: for a case file or a
     *  report, whose own proof is the Keystore key and whose answer can't wait (a store that never answers,
     *  as an emulator's with no account, held the case file past its 6 s wait: 27 Dec 2026). */
    suspend fun fallback(why: String?, passFor: String?, askStore: Boolean = true): Pair<Map<String, String>, String?> {
        val h = linkedMapOf<String, String>()
        if (forcedFallback) DevArgs.value("-dev-token")?.let { h["X-PC-Dev"] = it }
        if (askStore && Plus.token == null) Plus.refresh()       // the store may not have answered yet
        var token = Plus.token
        if (BuildConfig.DEBUG && Plus.testingFree) token = null     // the server sees a phone without PointyClicky+
        token?.let { h["X-PC-Play-Token"] = it }
        val pass = if (passFor != null) Plus.passes[passFor]?.takeIf { Plus.holdsPass(passFor) }?.let { passFor to it }
                   else Plus.passes.entries.sortedBy { it.key }.firstOrNull { Plus.holdsPass(it.key) }?.let { it.key to it.value }
        pass?.let { h["X-PC-Play-Pass"] = it.second }
        why?.let { h["X-PC-Proof"] = "subscription; $it" }
        return h to pass?.first
    }

    /** A short word for why proof failed, for the server's counts (nothing that identifies anyone). */
    fun word(e: Exception): String = when (e) {
        is Unsupported -> "unsupported"
        is Resting -> "resting"
        is Refused -> "attestation refused"
        is IOException -> "network"
        else -> "other"
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
}
