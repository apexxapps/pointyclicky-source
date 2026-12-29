// Twin: GOGAccount.swift. The Keychain (this device only) becomes an Android Keystore key
// encrypting the tokens in a prefs file of their own, left out of backup (Twin's mapping).
package app.apexx.pointyclicky.services

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.components.LanguageWords
import app.apexx.pointyclicky.models.GOGProduct
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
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

/** The game's GOG product id, from the game list's source: the one GOG sells (the shop's link
 *  and price). Ownership and installs ask `gogProducts` through GOGAccount.held. */
val Game.gogID: Int? get() = (source as? GameSource.Shop)?.gogID ?: freeOnGOG

/** Every GOG product that gives this game, in the list's order: the one it sells, with the
 *  game's `gog_files` (and nothing to install where `store_how` says its installers are the wrong
 *  game and no goodie is named), then `gog_also`'s. */
val Game.gogProducts: List<GOGProduct>
    get() = listOfNotNull(gogID?.let { GOGProduct(it, gogFiles, closed = storeHow != null && gogFiles.isEmpty()) }) + gogAlso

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
    /** The languages GOG has each game in, with what each downloads, by game id, once GOG has
     *  said (measure): one or none, no choice. */
    private val offered = mutableStateMapOf<String, List<Pair<GameLanguage, Long>>>()
    /** The language chosen for one game not yet installed, by game id (this run): that game's
     *  alone, over Setup's preferred language (`preferred`). */
    private val chosen = mutableStateMapOf<String, GameLanguage>()
    private val measuring = HashMap<String, CompletableDeferred<Unit>>()
    private var fake by mutableStateOf(false)
    /** The tokens are a file's, for this run (`-gog-token-file`): never kept, never refreshed. */
    private var borrowed = false
    private var tokensKnown by mutableStateOf(false)
    val connected: Boolean get() = tokensKnown || fake

    const val NAME_KEY = "gogUsername"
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
        if (!app.apexx.pointyclicky.BuildConfig.DEBUG) return
        if (DevArgs.has("-gog-fake")) { fake = true; username = "guybrush"; fillFake() }
        // `-gog-token-file <name>`: signed in for this run with a GOG token reply kept in a file in
        // the dev mailbox, for a real install without the sign-in page. Never written to the
        // Vault, never refreshed from here (GOG's refresh uses the token up: the file's keeper
        // refreshes it), so a stale one is simply not signed in.
        DevArgs.paths("-gog-token-file").firstOrNull()?.let { file ->
            val t = runCatching { Tokens.reply(JSONObject(file.readText()), now = file.lastModified()) }.getOrNull() ?: return@let
            if (t.expires > System.currentTimeMillis() + 300_000) { tokens = t; tokensKnown = true; borrowed = true }
        }
    }

    /** The made-up library (the feed may land after launch, so it's filled again on refresh).
     *  `-gog-own <game>` adds one, to see the GOG screen find a purchase; `-gog-owns a,b,c` is the whole library:
     *  each a game (the product the list sells) or a GOG product id (`1207658699`: an account that
     *  holds only Simon the Sorcerer's delisted original). */
    private fun fillFake() {
        val games = DevArgs.value("-gog-owns")?.split(",")?.filter { it.isNotEmpty() } ?: listOf("monkey", "monkey2", "tentacle", "ft", "simon1", "samnmax")
        val all = games.mapNotNull { it.toIntOrNull() ?: Catalog.game(it)?.gogID }.toMutableSet()
        DevArgs.value("-gog-own")?.let(Catalog::game)?.gogID?.let { all += it }
        own(all)
    }

    // MARK: Connecting

    /** The code from GOG's sign-in page, swapped for tokens; then who it is and what they own.
     *  False when GOG said no at any step (GOGFlow says so). */
    suspend fun connect(code: String): Boolean {
        GOGStandIn.now?.let { stand ->               // nothing is asked of GOG
            delay(3000)
            if (stand.accepts) { fake = true; username = "guybrush"; fillFake(); lost = false }
            return stand.accepts
        }
        val reply = runCatching { getJSON(tokenURL(code), auth = false) }.getOrNull() ?: return false
        keep(Tokens.reply(reply))
        lost = false
        refresh()
        return connected        // GOG can turn the new tokens down at once (freshTokens): that's no sign-in
    }

    fun disconnect() {
        tokens = null; tokensKnown = false; username = null; owned = emptySet(); files.clear(); downloads.clear(); offered.clear(); chosen.clear(); fake = false; lost = false
        Vault.delete()
        Prefs.remove(NAME_KEY); Prefs.remove(OWNED_KEY)
    }

    /** Who, and what they own. At launch, back at the front, and while a GOG screen waits. */
    suspend fun refresh() {
        if (fake) { fillFake(); return }
        if (!connected) return
        runCatching { getJSON(userURL) }.getOrNull()?.optString("username")?.takeIf { it.isNotEmpty() }?.let { username = it; Prefs.set(NAME_KEY, it) }
        runCatching { getJSON(ownedURL) }.getOrNull()?.optJSONArray("owned")?.let { a ->
            own((0 until a.length()).map(a::getInt).toSet())
            Prefs.set(OWNED_KEY, a.toString())
        }
    }

    // MARK: Games

    /** Asks GOG about one game directly. The owned-games list lags a minute or two behind a
     *  purchase (the studio's MI2 test, 10 Nov 2026); a product's own details answer for an account as
     *  soon as it owns it, and with nothing that reads before (an empty list, 29 Nov 2026). Each
     *  of the game's products is asked, in the list's order, until one is owned. */
    suspend fun checkOwnership(game: Game) {
        if (!connected || held(game) != null) return
        for (product in game.gogProducts) {
            // (An empty list is no JSON object: `getJSON` throws on it, as iOS's decoding does.)
            if (runCatching { getJSON("https://embed.gog.com/account/gameDetails/${product.id}.json") }.isSuccess) {
                own(owned + product.id)
                return
            }
        }
    }

    /** The one rule for "which GOG product does this account hold for this game": the first of
     *  the game's products (Game.gogProducts: the one the list sells, then `gog_also`) that it
     *  owns, a closed one (GOGProduct.closed: nothing of it installs) only when no other is owned
     *  (Sanitarium Enhanced, which brings the Legacy original as its own product). Everything that
     *  asks whether a game is owned, or what to install it from, asks here. */
    fun held(products: List<GOGProduct>, owned: Set<Int>): GOGProduct? {
        val mine = products.filter { it.id in owned }
        return mine.firstOrNull { !it.closed } ?: mine.firstOrNull()
    }
    fun held(game: Game): GOGProduct? = held(game.gogProducts, owned)

    /** The product a question about this game is asked of: the one held, or, for a game not
     *  owned, the one the list sells (what a purchase would bring). */
    fun product(game: Game): GOGProduct? = held(game) ?: game.gogProducts.firstOrNull()

    fun owns(game: Game): Boolean = held(game) != null

    /** What the account owns, set here alone once it is running: a game whose held product
     *  changed (the other edition bought, or gone) is measured again, since its languages and
     *  size were another product's. */
    private fun own(ids: Set<Int>) {
        val before = owned
        if (ids == before) return
        owned = ids
        for (game in Catalog.all) if (game.gogProducts.size > 1 && held(game.gogProducts, before) != held(game)) {
            offered.remove(game.id); downloads.remove(game.id)
        }
    }
    /** The catalogue's games this account owns. */
    val ownedGames: List<Game> get() = Catalog.all.filter(::owns)

    /** What to fetch for a game: an installer (Mac, Linux or Windows), or a goodie named in the
     *  game list. A big Windows installer comes in parts, fetched together. */
    data class Pick(val downlink: String, val bytes: Long, val name: String, val parts: List<String> = emptyList())

    /** The file this game installs from, or null when GOG has none we can open. Asked once per
     *  product and remembered for the run. */
    suspend fun pick(game: Game): Pick? {
        val from = product(game) ?: return null
        if (files.containsKey(from.id)) return files[from.id]
        val product = product(from.id) ?: return null
        // A game whose usual GOG download is the wrong one (it has its own store_how) never
        // installs from GOG's installers by default: only from what its gog_files names (GOGProduct.closed).
        val p = if (from.closed) null else choose(product, from.files)
        files[from.id] = p
        return p
    }

    /** GOG's answer about a product, asked once and kept for the run. */
    private suspend fun product(id: Int): JSONObject? {
        products[id]?.let { return it }
        val product = runCatching { getJSON(productURL(id), auth = connected && !fake) }.getOrNull() ?: return null
        products[id] = product
        return product
    }
    private val products = HashMap<Int, JSONObject>()

    // MARK: Languages (docs/LANGUAGES.md)

    /** The languages GOG has this game in, where there is a choice (two or more, English first);
     *  empty until GOG has said (measure), and for a game GOG has in one language or as one copy
     *  that holds them all. */
    fun languages(game: Game): List<GameLanguage> {
        val all = offered[game.id]?.map { it.first } ?: emptyList()
        return if (all.size > 1) all else emptyList()
    }

    /** The languages GOG's shop lists this game in (its product's own list, which may name
     *  languages the copy we play hasn't: Monkey Island 2's Special Edition), in the table's
     *  order: null until asked (`list`), and for a game that isn't on GOG. */
    fun listed(game: Game): List<GameLanguage>? = listings[game.id]
    private val listings = mutableStateMapOf<String, List<GameLanguage>>()

    /** Asks GOG's public product answer which languages it lists the game in, once a run
     *  (asked again next time if GOG doesn't answer). No sign-in needed. */
    suspend fun list(game: Game) {
        if (listings[game.id] != null) return
        val from = product(game) ?: return
        val answer = product(from.id) ?: return
        val names = answer.optJSONObject("languages")?.keys()?.asSequence()?.toList() ?: emptyList()
        listings[game.id] = GameLanguage.ordered(names.mapNotNull { GameLanguage.gog(it)?.code })
    }

    /** Setup's "Game language" (GameLanguage.preferred keeps it), as the screens watch
     *  it: the language a game comes in from GOG where GOG has that game in it, English where it
     *  hasn't, and the one a copy that holds it plays in. Only the setting's own choice writes it. */
    var preferred: GameLanguage
        get() = preferredSeen.let { GameLanguage.preferred }
        set(value) {
            GameLanguage.preferred = value
            preferredSeen++
            for (id in offered.keys.toList()) Catalog.game(id)?.let(::size)      // other copies, other sizes
        }
    /** Counts the setting's changes, so a screen that read `preferred` is drawn again (iOS's
     *  `access` / `withMutation` on the same value: the prefs file tells nobody). */
    private var preferredSeen by mutableIntStateOf(0)

    /** What a game not yet installed comes in from GOG, and how its row says it (the GOG sheet's
     *  label, the game page's button): the one rule, for every install. */
    data class Coming(
        /** The language it will install in. */
        val language: GameLanguage,
        /** GOG has it as several copies: the language is a choice for this game. */
        val choice: Boolean,
        /** The preferred language, when it isn't English, none was chosen for this game and GOG
         *  hasn't the game in it: said, so English is never a surprise. */
        val lacks: GameLanguage?,
    )

    /** The rule: the language chosen for this game where GOG has it; else the preferred language
     *  where GOG has the game in it; else English. `offered` is what GOG has it in, where there
     *  is a choice (`languages`): empty for one copy. */
    fun coming(offered: List<GameLanguage>, chosen: GameLanguage?, preferred: GameLanguage): Coming {
        if (chosen != null) return Coming(if (chosen in offered) chosen else GameLanguage.english, offered.isNotEmpty(), null)
        val language = if (offered.isEmpty()) GameLanguage.english else GameLanguage.first(offered, preferred)
        return Coming(language, offered.isNotEmpty(), if (preferred != GameLanguage.english && language != preferred) preferred else null)
    }

    /** What this game would come in, once GOG has said which languages it has it in (measure);
     *  null until then: nothing is claimed that GOG hasn't said. */
    fun coming(game: Game): Coming? =
        if (offered[game.id] == null) null else coming(languages(game), chosen[game.id], preferred)

    /** The language this game would install in (`coming`'s rule; English until GOG has answered). */
    fun language(game: Game): GameLanguage = coming(languages(game), chosen[game.id], preferred).language

    /** The player's choice for one game: that game's alone, never the preferred language. */
    fun choose(language: GameLanguage, game: Game) {
        chosen[game.id] = language
        size(game)                             // another copy, another size
    }

    /** The tests: the choice they made for a game, taken back (GOGAccountTest.swift's `forgetChoice`). */
    internal fun forgetChoice(game: Game) { chosen.remove(game.id); size(game) }

    /** What installing this game from GOG downloads, in bytes: null until GOG has said. */
    fun downloadBytes(game: Game): Long? = downloads[game.id]

    /** Asks GOG what installing this game downloads, the way `install` would fetch it, in each
     *  language GOG has it in: the kept files' compressed bytes (GOGContent's plans), else the
     *  installer's. Kept for the run once GOG has answered (asked again next time if it hasn't);
     *  an install that takes the other route says its own (`measured`). Asked once at a time:
     *  whoever asks meanwhile waits for the same answer (an install must know the languages). */
    suspend fun measure(game: Game) {
        if (product(game) == null || offered[game.id] != null) return
        measuring[game.id]?.let { it.await(); return }
        val running = CompletableDeferred<Unit>()
        measuring[game.id] = running
        try { ask(game) } finally { measuring.remove(game.id); running.complete(Unit) }
    }

    private suspend fun ask(game: Game) {
        // Each language GOG has the game in, and its size: the kept files' plans, one a language;
        // where the build is one language only, GOG's installers, which may still come in several (Myst's do).
        var all: List<Pair<GameLanguage, Long>> = emptyList()
        // Asked of the product the account holds (`product(game)`): another edition has other downloads.
        val from = product(game) ?: return
        val installers = if (!from.closed) product(from.id) else null
        fun fromInstallers(languages: List<GameLanguage>): List<Pair<GameLanguage, Long>> =
            if (installers == null) emptyList() else languages.mapNotNull { l -> choose(installers, from.files, l)?.let { l to it.bytes } }
        val plans = if (GOGContent.suits(game, from)) runCatching { GOGContent.plans(game, from) }.getOrNull() else null
        if (plans != null && plans[0].download > 0) {
            all = plans.map { it.language to it.download }
            if (plans.size == 1 && plans[0].languages.isEmpty() && installers != null)
                all = all + fromInstallers(languages(installers, from.files).filter { it != GameLanguage.english })
        } else if (installers != null) {
            val languages = languages(installers, from.files)
            all = fromInstallers(languages.ifEmpty { listOf(GameLanguage.english) })
        }
        if (all.isEmpty() || product(game) != from) return   // GOG hasn't answered, or the answer is another product's: asked again next time
        offered[game.id] = all
        size(game)
    }

    /** The size of the copy that would install: the chosen language's (or the preferred one's, or English's). */
    private fun size(game: Game) {
        val l = language(game)
        val bytes = offered[game.id]?.firstOrNull { it.first == l }?.second ?: offered[game.id]?.firstOrNull()?.second
        if (bytes != null && bytes > 0) downloads[game.id] = bytes
    }

    /** The route an install took knows its download exactly: that's the size from now on. */
    fun measured(game: Game, bytes: Long) { if (bytes > 0) downloads[game.id] = bytes }

    /** Whether this game can come straight from GOG: null until asked. */
    fun installable(game: Game): Boolean? {
        val from = product(game) ?: return null
        if (!files.containsKey(from.id)) return null
        return files[from.id] != null
    }

    /** Connected, owned, and not known to lack a file we can open. */
    fun canInstall(game: Game): Boolean = connected && owns(game) && installable(game) != false

    /** The game's page shows Install from GOG, not the shop's button, for every game the account
     *  owns, even once GOG is known to have no download of it we can open (a tap says so,
     *  `install`'s own words): the shop's button would sell the player a game they own (Marco's
     *  Kyrandia 2 and 3, 23 Dec 2026: Install turned into Buy after a tap). */
    fun offersInstall(game: Game): Boolean = connected && owns(game)

    val installers = listOf("mac", "linux", "windows")

    /** The game list's `gog_files`, in order: "mac", "linux" and "windows" are GOG's installers
     *  (English first), anything else a goodie by its exact name. Absent: Mac, Linux, Windows.
     *  `language`: the installer in that language where GOG has one, else English, else the first. */
    fun choose(product: JSONObject, wants: List<String>, language: GameLanguage = GameLanguage.english): Pick? {
        val d = product.optJSONObject("downloads")
        for (want in wants.ifEmpty { installers }) {
            if (want in installers) {
                val all = usable(list(d?.optJSONArray("installers")), want)
                val i = all.firstOrNull { language.among(listOf(it.optString("language"))) } ?: all.firstOrNull { GameLanguage.english.among(listOf(it.optString("language"))) } ?: all.firstOrNull() ?: continue
                val fs = filesOf(i)
                val bytes = fs.sumOf { it.optLong("size", 0) }
                val name = when (want) { "mac" -> DownloadCandidate.Kind.Pkg; "linux" -> DownloadCandidate.Kind.Linux; else -> DownloadCandidate.Kind.Windows }.label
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

    private fun list(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
    private fun filesOf(o: JSONObject) = list(o.optJSONArray("files"))

    /** GOG's installers for one system that the importer opens (a Mac or Linux one is one file). */
    private fun usable(all: List<JSONObject>, os: String) =
        all.filter { it.optString("os") == os && filesOf(it).isNotEmpty() && (os == "windows" || filesOf(it).size == 1) }

    /** The languages of the installers `choose` picks among: those of the first system in `wants`
     *  GOG has any for. Empty for one language, and for a goodie (a named file is what it is). */
    fun languages(product: JSONObject, wants: List<String>): List<GameLanguage> {
        val d = product.optJSONObject("downloads")
        for (want in wants.ifEmpty { installers }) {
            if (want !in installers) {
                if (list(d?.optJSONArray("bonus_content")).any { it.optString("name").equals(want, ignoreCase = true) && filesOf(it).size == 1 }) return emptyList()
                continue
            }
            val all = usable(list(d?.optJSONArray("installers")), want)
            if (all.isEmpty()) continue
            val found = GameLanguage.ordered(all.mapNotNull { GameLanguage.gog(it.optString("language"))?.code })
            return if (found.size > 1 && GameLanguage.english in found) found else emptyList()
        }
        return emptyList()
    }

    /** GOG has an installer of this game in this language (GOGContent asks, when its build is in one language only). */
    suspend fun hasInstaller(game: Game, language: GameLanguage): Boolean {
        val from = product(game) ?: return false
        val product = product(from.id) ?: return false
        return language in languages(product, from.files)
    }

    /** Kinds of file the importer can't open: GOG's link to one of these is never followed. */
    fun opensHere(url: String): Boolean =
        runCatching { java.net.URI(url).path }.getOrNull()?.substringAfterLast('.', "")?.lowercase() !in setOf("dmg", "deb", "tar", "gz", "rar", "7z")

    // MARK: The manual (1.9.0; docs/DESIGN.md, "The game's manual")

    /** GOG's manual of a game, among its goodies (`bonus_content` of type "manuals", one file): the one
     *  whose name says the game's language, else one naming no other language, else the first. */
    fun manual(product: JSONObject, language: GameLanguage = GameLanguage.english): JSONObject? {
        val all = list(product.optJSONObject("downloads")?.optJSONArray("bonus_content"))
            .filter { it.optString("type").lowercase() == "manuals" && filesOf(it).size == 1 }
        fun says(b: JSONObject, l: GameLanguage): Boolean {
            val n = b.optString("name").lowercase()
            return n.contains(l.name.lowercase()) || n.contains(l.scummvm.lowercase())
        }
        val others = GameLanguage.all.filter { it != GameLanguage.english }
        return all.firstOrNull { language != GameLanguage.english && says(it, language) }
            ?: all.firstOrNull { b -> others.none { says(b, it) } } ?: all.firstOrNull()
    }

    /** Games whose manual is on its way from GOG (`fetchManual`). */
    private val fetchingManual = HashSet<String>()

    /** A copy on the phone without its manual (one installed before 1.9.0, whose PDFs the trim threw
     *  away, or from an installer without it), owned on GOG where GOG has the manual: fetched quietly
     *  (24 Dec 2026: no offer, no words), as every GOG file is (the Downloader: checked, a fresh
     *  link when refused), and filed as the game's Manual.pdf (`fileManual`). Nothing to fetch (not
     *  connected, not owned, no manual at GOG) or a failure: nothing is said; it's asked again next
     *  time, except that GOG having none is believed for a week (`noManual`), not asked at every page
     *  open. Whether it's there now. */
    suspend fun fetchManual(game: Game): Boolean {
        if (!connected || !owns(game) || game.id in fetchingManual || noManual(game.id)) return false
        val from = product(game) ?: return false
        fetchingManual += game.id
        try {
            val product = product(from.id) ?: return false
            val bonus = manual(product, language(game))
            val file = bonus?.let { filesOf(it).firstOrNull() }
            if (file == null) { markNoManual(game.id); return false }
            val downlink = file.getString("downlink")
            val link = link(downlink) ?: return false
            val id = game.id + "~manual"
            val got = try { Downloader.download(fetch(id, downlink, link) { 0L }) { _, _ -> } }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Throwable) { AppLog.note("manual", "${game.id} from GOG didn't come; asked again next time"); return false }
            val ok = fileManual(got, app.apexx.pointyclicky.models.Paths.game(game))
            got.parentFile?.deleteRecursively()
            AppLog.note("manual", "${game.id} from GOG: ${if (ok) "filed" else "no PDF in it"}")
            if (ok) Manuals.didFile()
            return ok
        } finally { fetchingManual -= game.id }
    }

    /** "No manual at GOG" for a game, believed this long before GOG is asked again. */
    const val NO_MANUAL_MS = 7L * 24 * 3600 * 1000
    const val NO_MANUAL_KEY = "gog.noManual."
    /** GOG said it has no manual of this game within the week (`NO_MANUAL_MS`). */
    fun noManual(gameID: String, now: Long = System.currentTimeMillis()): Boolean {
        val at = Prefs.string(NO_MANUAL_KEY + gameID)?.toLongOrNull() ?: return false
        return now - at < NO_MANUAL_MS && at <= now
    }
    fun markNoManual(gameID: String, now: Long = System.currentTimeMillis()) = Prefs.set(NO_MANUAL_KEY + gameID, now.toString())

    /** A manual as GOG hands it over (a PDF, or a zip holding one: `Trim.manual` picks) filed as
     *  `Manual.pdf` in the game's folder: written beside it first, then put in its place in one step
     *  (a rename inside the folder), so a manual already there stays whole until the new one is.
     *  Whether it's there. */
    fun fileManual(file: java.io.File, folder: java.io.File): Boolean {
        val to = java.io.File(folder, Trim.MANUAL_NAME)
        if (!folder.isDirectory) return false
        val passing = java.io.File(folder, Trim.MANUAL_PASSING)
        passing.delete()
        try {
            if (app.apexx.pointyclicky.components.Manual.isPDF(file)) {
                runCatching { file.copyTo(passing, overwrite = true) }.getOrNull() ?: return false
            } else {
                val zip = runCatching { ZipArchive(file) }.getOrNull() ?: return false
                val ok = zip.use { z ->
                    val files = z.entries.filter { !it.isDirectory && !it.isLink && !it.name.startsWith("__MACOSX") }
                    val sizes = buildMap { files.forEach { putIfAbsent(it.name, it.uncompressedSize) } }
                    val pick = Trim.manual(files.map { it.name }, sizes)
                    val entry = files.firstOrNull { it.name == pick } ?: return@use false
                    runCatching { z.extract(entry, passing) }.isSuccess
                }
                if (!ok) return false
            }
            // One step over whatever is there (File.renameTo replaces a file on one volume, as replaceItemAt).
            if (!passing.renameTo(to)) return false
            app.apexx.pointyclicky.components.Manual.reread(to)
            return true
        } finally { passing.delete() }
    }

    /** Downloads and installs a game the player owns. Every way it can end is said here, unless
     *  the caller has its own next step (`quietIfNoFile`). */
    suspend fun install(game: Game, library: Library, quietIfNoFile: Boolean = false): GOGInstallOutcome {
        if (Installs.stage[game.id] != null) return GOGInstallOutcome.Failed   // already on its way
        Installs.stage[game.id] = Installs.Stage.Downloading(0.0)
        if (!fake) Installer.begin(game.id)     // every way out below ends with Installer.finish (here, or in GOGContent / Installer.download)
        // Every question to GOG on the way is asked until the connection lets it through, for as
        // long as the player hasn't stopped it (Downloader.patiently): a blip is never "GOG has no download".
        return withContext(Downloader.Installing(game.id)) { installing(game, library, quietIfNoFile) }
    }

    private suspend fun installing(game: Game, library: Library, quietIfNoFile: Boolean): GOGInstallOutcome {
        // The language to ask GOG for: the one chosen for this game, or Setup's preferred one
        // where GOG has the game in it (GOG says which it has: measure). English otherwise.
        if (offered[game.id] == null) measure(game)
        // A copy being replaced (an upgrade) keeps the language it's played in, unless another was just chosen.
        if (chosen[game.id] == null && library.isOnDevice(game)) chosen[game.id] = library.language(game)
        val wanted = language(game)
        val outcome = fetch(game, library, wanted)
        // A copy that isn't English is said, never silent (it may have come unasked: a purchase
        // installs itself in the preferred language): the language it's in, or that it isn't
        // the one asked for (GOG's build hadn't the files).
        if (outcome == GOGInstallOutcome.Installed && wanted != GameLanguage.english) {
            val got = library.language(game)
            if (got == wanted) Toast.say(LanguageWords.ready(game, got))
            else Toast.say(LanguageWords.fellBack(game, wanted, got), good = false)
        }
        if (outcome == GOGInstallOutcome.NoFile && !quietIfNoFile)
            Toast.say("GOG has no download of ${game.shortTitle} that PointyClicky can open. Bring the files instead.", good = false)
        return outcome
    }

    /** The install itself. A split Windows installer's .bin parts come down first, each into its
     *  own Arrived folder ("<game>~part1" …), where the importer finds them with the setup .exe. */
    private suspend fun fetch(game: Game, library: Library, language: GameLanguage): GOGInstallOutcome {
        Installer.expect(InstallOrigin(InstallOrigin.Route.Gog, language = language.code), game.id)     // Your version: this copy came from GOG
        if (fake) return fakeInstall(game)
        // Carried on at the next launch if the app ends before this does (Installer.carryOn).
        Installer.record(game.id, Installer.Job(Installer.Job.Route.Gog, language.code))
        // Only the files the game plays, fetched one by one from GOG's content system (GOGContent),
        // when the game list says which and GOG's build has them; otherwise, and for games whose
        // files are a goodie, the installer. All of it from the product the account holds
        // (`product(game)`), decided once for the install.
        val from = product(game) ?: return if (Installer.finish(game.id, Installer.End.Quiet)) GOGInstallOutcome.Failed else GOGInstallOutcome.NoFile
        if (GOGContent.suits(game, from)) {
            when (val r = GOGContent.install(game, from, library, language)) {
                GOGContent.Outcome.Installed -> return GOGInstallOutcome.Installed
                GOGContent.Outcome.Failed -> return GOGInstallOutcome.Failed
                is GOGContent.Outcome.Unavailable -> AppLog.note("gog", "GOGContent: ${game.id}: ${r.why}; using GOG's installer instead")
            }
        }
        var pick = pick(game) ?: return if (Installer.finish(game.id, Installer.End.Quiet)) GOGInstallOutcome.Failed else GOGInstallOutcome.NoFile
        // Another language's installer, where GOG has one (the pick kept for the run is the English one).
        val other = if (language != GameLanguage.english && hasInstaller(game, language))
            product(from.id)?.let { choose(it, from.files, language) } else null
        if (other != null) pick = other
        else if (language != GameLanguage.english)
            Installer.expect(InstallOrigin(InstallOrigin.Route.Gog, language = GameLanguage.english.code), game.id)   // GOG has no such installer: English
        // The setup file's link first: GOG's Mac installer for some games is a disk image (.dmg),
        // which can't be opened here, so the next system's installer (Linux, then Windows) is
        // taken instead, in the same language, before anything comes down (Marco's Kyrandia 2
        // and 3, 23 Dec 2026). None left: GOG has no file we can open.
        val tried = mutableSetOf<String>()
        val setupLink: Link
        while (true) {
            val l = link(pick.downlink)
                ?: run { Installer.finish(game.id, Installer.End.Failed(Installer.InstallError.NotHandedOver(game.shortTitle))); return GOGInstallOutcome.Failed }
            if (opensHere(l.downlink)) { setupLink = l; break }
            tried += pick.name
            val rest = installers.filter { os ->
                (when (os) { "mac" -> DownloadCandidate.Kind.Pkg; "linux" -> DownloadCandidate.Kind.Linux; else -> DownloadCandidate.Kind.Windows }).label !in tried
            }
            val next = product(from.id)?.let { choose(it, rest, language) }
            if (next == null || next.name in tried) {
                files[from.id] = null
                return if (Installer.finish(game.id, Installer.End.Quiet)) GOGInstallOutcome.Failed else GOGInstallOutcome.NoFile
            }
            pick = next
        }
        measured(game, pick.bytes)
        val factor = Installer.unpackFactor(if (pick.name == DownloadCandidate.Kind.Pkg.label) "pkg" else "exe")
        var fetched = 0L
        for ((n, part) in pick.parts.withIndex()) {
            val link = link(part)
            if (link == null || !opensHere(link.downlink)) {
                Installer.finish(game.id, Installer.End.Failed(Installer.InstallError.NotHandedOver(game.shortTitle))); return GOGInstallOutcome.Failed
            }
            val total = maxOf(pick.bytes, 1); val before = fetched
            try {
                // Each part carries on from what was kept of it, and a part that came whole before is handed straight back.
                val file = Downloader.download(fetch(Downloader.partID(game.id, n + 1), part, link) { size -> maxOf(0, pick.bytes - before - size) + (pick.bytes * factor).toLong() }) { written, _ ->
                    kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                        Installs.downloading(game.id, (before + written).toDouble() / total)
                    }
                }
                fetched += file.length()
            } catch (e: Throwable) {        // an install always ends
                Installer.finish(game.id, Installer.End.Failed(e)); return GOGInstallOutcome.Failed     // Installer.finish decides whether the parts are kept
            }
        }
        // The setup file's bar carries on from the parts; Installer.download ends the install.
        val before = fetched
        Installer.download(game, fetch(game.id, pick.downlink, setupLink) { size -> maxOf(0, pick.bytes - before - size) + (pick.bytes * factor).toLong() },
            pick.bytes, fetched, library)
        return if (library.isOnDevice(game)) GOGInstallOutcome.Installed else GOGInstallOutcome.Failed
    }

    /** GOG's answer to a file's authorised link: the real link (signed, good for a day) and where its
     *  checksum file is (an installer's; a goodie's has none). */
    data class Link(val downlink: String, val checksum: String?)

    /** The link for one of GOG's files, asked (patiently, during an install) until GOG answers. */
    private suspend fun link(downlink: String): Link? = runCatching {
        val j = getJSON(downlink)
        Link(j.getString("downlink"), j.optString("checksum").takeIf { it.isNotEmpty() })
    }.getOrNull()

    /** One of GOG's files as the Downloader fetches it: a fresh link whenever the old one is refused,
     *  and the whole file's md5 from GOG's checksum file where it has one. */
    private suspend fun fetch(id: String, downlink: String, link: Link, room: (Long) -> Long): Downloader.Fetch {
        val md5 = link.checksum?.let { c ->
            runCatching { Downloader.patiently(Downloader.game(id)) { http(c, null) } }.getOrNull()
                ?.takeIf { it.first == 200 }?.let { md5FromChecksum(String(it.second)) }
        }
        return Downloader.Fetch(id, link.downlink, renew = { link(downlink)?.downlink }, md5 = md5, room = room)
    }

    /** The whole file's md5 in GOG's checksum file (`<file name=… md5="…" chunks=…>`). */
    fun md5FromChecksum(xml: String): String? =
        Regex("<file[^>]*>").find(xml)?.value?.let { Regex("md5=\"([0-9a-fA-F]{32})\"").find(it)?.groupValues?.get(1)?.lowercase() }

    /** `-gog-fake`: a download that climbs to 40% and stays there, for screenshots. */
    private suspend fun fakeInstall(game: Game): GOGInstallOutcome {
        if (pick(game) == null) { Installer.finish(game.id, Installer.End.Quiet); return GOGInstallOutcome.NoFile }
        for (step in 1..8) { delay(250); Installs.stage[game.id] = Installs.Stage.Downloading(step * 0.05) }
        return GOGInstallOutcome.Failed
    }

    // MARK: Talking to GOG

    /** A content-system secure link (GOGContent): signed, refreshed once if stale. */
    suspend fun secureLink(url: String): ByteArray {
        Downloader.installing()?.let { game -> return Downloader.patiently(game) { secureLinkOnce(url) } }
        return secureLinkOnce(url)
    }

    private suspend fun secureLinkOnce(url: String): ByteArray {
        if (fake) throw Downloader.SignedOut()
        val t = freshTokens() ?: throw signedOut()
        var r = http(url, t.access)
        if (r.first == 401) freshTokens(force = true)?.let { r = http(url, it.access) }
        if (r.first != 200) throw Downloader.StatusError(r.first)
        return r.second
    }

    /** A GET, signed with the access token (refreshed when due, and once more if GOG says it's
     *  stale), as JSON. During an install, asked until the connection lets it through. */
    private suspend fun getJSON(url: String, auth: Boolean = true): JSONObject {
        Downloader.installing()?.let { game -> return Downloader.patiently(game) { getJSONOnce(url, auth) } }
        return getJSONOnce(url, auth)
    }

    private suspend fun getJSONOnce(url: String, auth: Boolean): JSONObject {
        var token: String? = null
        if (auth) token = (freshTokens() ?: throw signedOut()).access
        var r = http(url, token)
        if (auth && r.first == 401) freshTokens(force = true)?.let { r = http(url, it.access) }
        if (r.first != 200) throw Downloader.StatusError(r.first)
        return JSONObject(String(r.second))
    }

    /** No tokens to sign with: signed out (or a borrowed reply that's run out), which waiting won't
     *  change; or still signed in with a refresh that didn't get through, which it may. */
    private fun signedOut(): IOException = if (tokens == null || borrowed) Downloader.SignedOut() else java.net.ConnectException("token refresh didn't get through")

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
        if (borrowed) return null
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

    private fun keep(t: Tokens) { tokens = t; tokensKnown = true; if (!borrowed) Vault.write(t.encode()) }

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

