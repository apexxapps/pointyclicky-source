// Twin: GOGAccount.swift. The Keychain (this device only) becomes an Android Keystore key
// encrypting the tokens in a prefs file of their own, left out of backup (Twin's mapping).
package app.apexx.pointyclicky.services

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameSource
import app.apexx.pointyclicky.models.InstallOrigin
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Toast
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What a GOG install came to. */
enum class GOGInstallOutcome { Installed, NoFile, Failed }

/** The game's GOG product id, from the game list's source. */
val Game.gogID: Int? get() = (source as? GameSource.Shop)?.gogID ?: freeOnGOG

/** The player's GOG account, connected once in Setup (or on Add): then the games they own on GOG
 *  install from their library with a tap. GOG Galaxy's own client id, signed in on GOG's own page
 *  (we never see the password), the code swapped for tokens kept on this phone only. */
object GOGAccount {
    // MARK: GOG's public endpoints (heroic-gogdl's constants, checked 10 Nov 2026)
    const val clientID = "46899977096215655"
    const val clientSecret = "9d85c43b1482497dbbce61f6e4aa173a433796eeae2ca8c5f6129f2dc4de46d9"
    const val redirect = "https://embed.gog.com/on_login_success?origin=client"
    private val redirectEncoded: String get() = URLEncoder.encode(redirect, "UTF-8")

    /** GOG's own sign-in page, in the Galaxy client's layout. */
    val loginURL: String get() = "https://auth.gog.com/auth?client_id=$clientID&redirect_uri=$redirectEncoded&response_type=code&layout=client2"
    fun tokenURL(code: String) = "https://auth.gog.com/token?client_id=$clientID&client_secret=$clientSecret&grant_type=authorization_code&code=$code&redirect_uri=$redirectEncoded"
    fun refreshURL(refresh: String) = "https://auth.gog.com/token?client_id=$clientID&client_secret=$clientSecret&grant_type=refresh_token&refresh_token=$refresh"
    const val userURL = "https://embed.gog.com/userData.json"
    const val ownedURL = "https://embed.gog.com/user/data/games"
    fun productURL(id: Int) = "https://api.gog.com/products/$id?expand=downloads"

    /** The code in GOG's redirect after a good sign-in, or null for any other page. */
    fun code(url: String): String? {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        if (u.host != "embed.gog.com" || u.path != "/on_login_success") return null
        return u.rawQuery?.split("&")?.firstOrNull { it.startsWith("code=") }?.removePrefix("code=")?.let { java.net.URLDecoder.decode(it, "UTF-8") }
    }

    // MARK: State

    data class Tokens(val access: String, val refresh: String, val expires: Long, val userID: String?) {
        fun encode(): String = JSONObject().put("access", access).put("refresh", refresh).put("expires", expires).put("userID", userID).toString()
        companion object {
            fun decode(s: String) = runCatching { JSONObject(s).let { Tokens(it.getString("access"), it.getString("refresh"), it.getLong("expires"), it.optString("userID").ifEmpty { null }) } }.getOrNull()
            /** GOG's answer to a token request. */
            fun reply(o: JSONObject, now: Long = System.currentTimeMillis()) = Tokens(o.getString("access_token"), o.getString("refresh_token"),
                now + (o.getDouble("expires_in") * 1000).toLong(), o.optString("user_id").ifEmpty { null })
        }
    }

    private var tokens: Tokens? = null
    var username by mutableStateOf<String?>(null); private set
    /** Product ids the player owns on GOG. */
    var owned by mutableStateOf<Set<Int>>(emptySet()); private set
    /** GOG signed the player out (the refresh token was refused): Setup says so. */
    var lost by mutableStateOf(false); private set
    /** What each product offers, once asked: a file we can open, or nothing (null). */
    private val files = mutableStateMapOf<Int, Pick?>()
    /** What installing each game from GOG downloads, by game id, once GOG has said. */
    private val downloads = mutableStateMapOf<String, Long>()
    private val measuring = HashSet<String>()
    private var fake by mutableStateOf(false)
    private var tokensKnown by mutableStateOf(false)
    val connected: Boolean get() = tokensKnown || fake

    private const val NAME_KEY = "gogUsername"
    private const val OWNED_KEY = "gogOwned"

    fun start(context: Context) {
        Vault.start(context)
        tokens = Vault.read()?.let(Tokens::decode)
        tokensKnown = tokens != null
        username = Prefs.string(NAME_KEY)
        owned = runCatching { JSONArray(Prefs.string(OWNED_KEY) ?: "[]").let { a -> (0 until a.length()).map(a::getInt).toSet() } }.getOrDefault(emptySet())
        if (tokens == null) { username = null; owned = emptySet() }
        devLaunch()
    }

    /** `-gog-fake` (debug): connected as "guybrush" with a made-up library, for screenshots. Also
     *  called once MainActivity has read the launch's extras, which come after the process starts
     *  (iOS has its arguments from the first moment). */
    fun devLaunch() {
        if (app.apexx.pointyclicky.BuildConfig.DEBUG && DevArgs.has("-gog-fake")) { fake = true; username = "guybrush"; fillFake() }
    }

    /** The made-up library (the feed may land after launch, so it's filled again on refresh). */
    private fun fillFake() {
        val ids = listOf("monkey", "monkey2", "tentacle", "ft", "simon1", "samnmax").mapNotNull { Catalog.game(it)?.gogID }.toMutableSet()
        DevArgs.value("-gog-own")?.let(Catalog::game)?.gogID?.let { ids += it }
        owned = ids
    }

    // MARK: Connecting

    /** The code from GOG's sign-in page, swapped for tokens; then who it is and what they own. */
    suspend fun connect(code: String): Boolean {
        val reply = runCatching { getJSON(tokenURL(code), auth = false) }.getOrNull() ?: return false
        keep(Tokens.reply(reply))
        lost = false
        refresh()
        return true
    }

    fun disconnect() {
        tokens = null; tokensKnown = false; username = null; owned = emptySet(); files.clear(); downloads.clear(); fake = false; lost = false
        Vault.delete()
        Prefs.remove(NAME_KEY); Prefs.remove(OWNED_KEY)
    }

    /** Who, and what they own. At launch, back at the front, and while a GOG screen waits. */
    suspend fun refresh() {
        if (fake) { fillFake(); return }
        if (!connected) return
        runCatching { getJSON(userURL) }.getOrNull()?.optString("username")?.takeIf { it.isNotEmpty() }?.let { username = it; Prefs.set(NAME_KEY, it) }
        runCatching { getJSON(ownedURL) }.getOrNull()?.optJSONArray("owned")?.let { a ->
            owned = (0 until a.length()).map(a::getInt).toSet()
            Prefs.set(OWNED_KEY, a.toString())
        }
    }

    // MARK: Games

    /** Asks GOG about one game directly: the owned list lags a purchase by a minute or two. */
    suspend fun checkOwnership(game: Game) {
        val id = game.gogID ?: return
        if (!connected || id in owned) return
        if (runCatching { getJSON("https://embed.gog.com/account/gameDetails/$id.json") }.isSuccess) owned = owned + id
    }

    fun owns(game: Game): Boolean = game.gogID?.let { it in owned } ?: false
    /** The catalogue's games this account owns. */
    val ownedGames: List<Game> get() = Catalog.all.filter(::owns)

    /** What to fetch for a game: an installer (Mac, Linux or Windows), or a goodie named in the
     *  game list. A big Windows installer comes in parts, fetched together. */
    data class Pick(val downlink: String, val bytes: Long, val name: String, val parts: List<String> = emptyList())

    /** The file this game installs from, or null when GOG has none we can open. Asked once per
     *  product and remembered for the run. */
    suspend fun pick(game: Game): Pick? {
        val id = game.gogID ?: return null
        if (files.containsKey(id)) return files[id]
        val product = runCatching { getJSON(productURL(id), auth = connected && !fake) }.getOrNull() ?: return null
        val p = if (game.storeHow != null && game.gogFiles.isEmpty()) null else choose(product, game.gogFiles)
        files[id] = p
        return p
    }

    /** What installing this game from GOG downloads, in bytes: null until GOG has said. */
    fun downloadBytes(game: Game): Long? = downloads[game.id]

    /** Asks GOG what installing this game downloads, the way `install` would fetch it. */
    suspend fun measure(game: Game) {
        if (game.gogID == null || downloads[game.id] != null || game.id in measuring) return
        measuring += game.id
        try {
            val plan = if (GOGContent.suits(game)) runCatching { GOGContent.plan(game) }.getOrNull() else null
            if (plan != null && plan.download > 0) downloads[game.id] = plan.download
            else pick(game)?.takeIf { it.bytes > 0 }?.let { downloads[game.id] = it.bytes }
        } finally { measuring -= game.id }
    }

    /** The route an install took knows its download exactly: that's the size from now on. */
    fun measured(game: Game, bytes: Long) { if (bytes > 0) downloads[game.id] = bytes }

    /** Whether this game can come straight from GOG: null until asked. */
    fun installable(game: Game): Boolean? {
        val id = game.gogID ?: return null
        if (!files.containsKey(id)) return null
        return files[id] != null
    }

    /** Connected, owned, and not known to lack a file we can open. */
    fun canInstall(game: Game): Boolean = connected && owns(game) && installable(game) != false

    /** The owned games that could come in from GOG now. */
    fun waiting(library: Library): List<Game> = ownedGames.filter { !library.isOnDevice(it) && canInstall(it) }

    val installers = listOf("mac", "linux", "windows")

    /** The game list's `gog_files`, in order: "mac", "linux" and "windows" are GOG's installers
     *  (English first), anything else a goodie by its exact name. Absent: Mac, Linux, Windows. */
    fun choose(product: JSONObject, wants: List<String>): Pick? {
        val d = product.optJSONObject("downloads")
        fun list(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
        fun filesOf(o: JSONObject) = list(o.optJSONArray("files"))
        for (want in wants.ifEmpty { installers }) {
            if (want in installers) {
                val all = list(d?.optJSONArray("installers")).filter { it.optString("os") == want && filesOf(it).isNotEmpty() && (want == "windows" || filesOf(it).size == 1) }
                val i = all.firstOrNull { it.optString("language") == "en" } ?: all.firstOrNull() ?: continue
                val fs = filesOf(i)
                val bytes = fs.sumOf { it.optLong("size", 0) }
                val name = when (want) { "mac" -> "Mac installer"; "linux" -> "Linux installer"; else -> "Windows installer" }
                return Pick(fs[0].getString("downlink"), if (bytes > 0) bytes else i.optLong("total_size", 0), name, fs.drop(1).map { it.getString("downlink") })
            } else {
                val b = list(d?.optJSONArray("bonus_content")).firstOrNull { it.optString("name").equals(want, ignoreCase = true) } ?: continue
                val fs = filesOf(b)
                if (fs.size != 1) continue
                return Pick(fs[0].getString("downlink"), fs[0].optLong("size", 0).takeIf { it > 0 } ?: b.optLong("total_size", 0), b.optString("name"))
            }
        }
        return null
    }

    /** Kinds of file the importer can't open: GOG's link to one of these is never followed. */
    fun opensHere(url: String): Boolean =
        runCatching { java.net.URI(url).path }.getOrNull()?.substringAfterLast('.', "")?.lowercase() !in setOf("dmg", "deb", "tar", "gz", "rar", "7z")

    /** Downloads and installs a game the player owns. Every way it can end is said here, unless
     *  the caller has its own next step (`quietIfNoFile`). */
    suspend fun install(game: Game, library: Library, quietIfNoFile: Boolean = false): GOGInstallOutcome {
        val outcome = fetch(game, library)
        if (outcome == GOGInstallOutcome.NoFile && !quietIfNoFile)
            Toast.say("GOG has no download of ${game.shortTitle} that PointyClicky can open. Bring the files instead.", good = false)
        return outcome
    }

    /** The install itself. A split Windows installer's .bin parts come down first, each into its
     *  own Arrived folder ("<game>~part1" …), where the importer finds them with the setup .exe. */
    private suspend fun fetch(game: Game, library: Library): GOGInstallOutcome {
        if (Installs.stage[game.id] != null) return GOGInstallOutcome.Failed   // already on its way
        Installs.stage[game.id] = Installs.Stage.Downloading(0.0)
        Installer.expect(InstallOrigin(InstallOrigin.Route.Gog), game.id)
        if (fake) return fakeInstall(game)
        Installer.begin(game.id)
        if (GOGContent.suits(game)) {
            when (val r = GOGContent.install(game, library)) {
                GOGContent.Outcome.Installed -> return GOGInstallOutcome.Installed
                GOGContent.Outcome.Failed -> return GOGInstallOutcome.Failed
                is GOGContent.Outcome.Unavailable -> Log.i("gog", "GOGContent: ${game.id}: ${r.why}; using GOG's installer instead")
            }
        }
        val pick = pick(game) ?: return if (Installer.finish(game.id, Installer.End.Quiet)) GOGInstallOutcome.Failed else GOGInstallOutcome.NoFile
        measured(game, pick.bytes)
        var fetched = 0L
        for ((n, part) in pick.parts.withIndex()) {
            val link = runCatching { getJSON(part).getString("downlink") }.getOrNull()
            if (link == null || !opensHere(link)) {
                Installer.finish(game.id, Installer.End.Failed(Installer.Said("GOG didn't hand over ${game.shortTitle}. Try again."))); return GOGInstallOutcome.Failed
            }
            val total = maxOf(pick.bytes, 1); val before = fetched
            try {
                val file = Downloader.download(link, Downloader.partID(game.id, n + 1)) { written, _ ->
                    kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { Installs.stage[game.id] = Installs.Stage.Downloading((before + written).toDouble() / total) }
                }
                fetched += file.length()
            } catch (e: Exception) {
                Installer.finish(game.id, Installer.End.Failed(e)); return GOGInstallOutcome.Failed     // the parts that came down go with it (Downloader.clear)
            }
        }
        val link = runCatching { getJSON(pick.downlink).getString("downlink") }.getOrNull()
            ?: run { Installer.finish(game.id, Installer.End.Failed(Installer.Said("GOG didn't hand over ${game.shortTitle}. Try again."))); return GOGInstallOutcome.Failed }
        if (!opensHere(link)) {
            game.gogID?.let { files[it] = null }
            return if (Installer.finish(game.id, Installer.End.Quiet)) GOGInstallOutcome.Failed else GOGInstallOutcome.NoFile
        }
        // The setup file's bar carries on from the parts; Installer.download ends the install.
        Installer.download(game, link, pick.bytes, fetched, emptyMap(), library)
        return if (library.isOnDevice(game)) GOGInstallOutcome.Installed else GOGInstallOutcome.Failed
    }

    /** Installing the ticked games one after another (the GOG sheet's Install). */
    var installingAll by mutableStateOf(false); private set

    suspend fun install(games: List<Game>, library: Library) {
        if (installingAll) return
        installingAll = true
        try {
            for (game in games) {
                if (library.isOnDevice(game)) continue
                if (pick(game) == null) continue
                install(game, library)
            }
        } finally { installingAll = false }
    }

    /** `-gog-fake`: a download that climbs to 40% and stays there, for screenshots. */
    private suspend fun fakeInstall(game: Game): GOGInstallOutcome {
        if (pick(game) == null) { Installer.finish(game.id, Installer.End.Quiet); return GOGInstallOutcome.NoFile }
        for (step in 1..8) { delay(250); Installs.stage[game.id] = Installs.Stage.Downloading(step * 0.05) }
        return GOGInstallOutcome.Failed
    }

    // MARK: Talking to GOG

    /** A content-system secure link (GOGContent): signed, refreshed once if stale. */
    suspend fun secureLink(url: String): ByteArray {
        if (fake) throw IOException("not signed in")
        val t = freshTokens() ?: throw IOException("not signed in")
        var r = http(url, t.access)
        if (r.first == 401) freshTokens(force = true)?.let { r = http(url, it.access) }
        if (r.first != 200) throw IOException("GOG answered ${r.first}")
        return r.second
    }

    /** A GET, signed with the access token (refreshed when due, and once more if GOG says it's
     *  stale), as JSON. */
    private suspend fun getJSON(url: String, auth: Boolean = true): JSONObject {
        var token: String? = null
        if (auth) token = (freshTokens() ?: throw IOException("not signed in")).access
        var r = http(url, token)
        if (auth && r.first == 401) freshTokens(force = true)?.let { r = http(url, it.access) }
        if (r.first != 200) throw IOException("GOG answered ${r.first}")
        return JSONObject(String(r.second))
    }

    private suspend fun http(url: String, bearer: String?): Pair<Int, ByteArray> = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 30_000; c.readTimeout = 30_000
        bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        try {
            val code = c.responseCode
            code to (if (code in 200..299) c.inputStream.use { it.readBytes() } else ByteArray(0))
        } finally { c.disconnect() }
    }

    private var refreshing: CompletableDeferred<Tokens?>? = null

    /** The tokens, refreshed a minute before they run out. A refused refresh token means GOG has
     *  signed the player out: disconnect and say so. */
    private suspend fun freshTokens(force: Boolean = false): Tokens? {
        val t = tokens ?: return null
        if (!force && t.expires > System.currentTimeMillis() + 60_000) return t
        refreshing?.let { return it.await() }
        val task = CompletableDeferred<Tokens?>()
        refreshing = task
        try {
            val r = runCatching { http(refreshURL(t.refresh), null) }.getOrNull()
            val next = when {
                r == null -> null                                     // offline: try later
                r.first == 200 -> runCatching { Tokens.reply(JSONObject(String(r.second))) }.getOrNull()?.also(::keep)
                r.first in listOf(400, 401, 403) -> { disconnect(); lost = true; null }   // refused (a 429 is just busy)
                else -> null
            }
            task.complete(next)
            return next
        } finally { refreshing = null }
    }

    private fun keep(t: Tokens) { tokens = t; tokensKnown = true; Vault.write(t.encode()) }

    /** The Keychain's twin: one item, this phone only. An AES key in the Android Keystore
     *  encrypts the tokens into a prefs file of their own that no backup carries (Backup.kt takes
     *  only prefs.xml). */
    private object Vault {
        private const val ALIAS = "app.apexx.pointyclicky.gog"
        private lateinit var prefs: android.content.SharedPreferences
        fun start(context: Context) { prefs = context.getSharedPreferences("gog-device", Context.MODE_PRIVATE) }

        private fun key(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
            val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            return g.generateKey()
        }

        fun read(): String? = runCatching {
            val all = Base64.decode(prefs.getString("tokens", null) ?: return null, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            String(c.doFinal(all, 12, all.size - 12))
        }.getOrNull()

        fun write(s: String) {
            runCatching {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, key())
                val out = c.iv + c.doFinal(s.toByteArray())
                prefs.edit().putString("tokens", Base64.encodeToString(out, Base64.NO_WRAP)).apply()
            }
        }

        fun delete() { prefs.edit().remove("tokens").apply() }
    }
}

