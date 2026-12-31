// Twin: Plus.swift (server: server/api/src/play.ts; the contract: android/SERVER.md §3)
package app.apexx.pointyclicky.services

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.store.StoreWire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant

/** What NudgeAI sells (docs/GAME-PASS.md). PointyClicky+: £2.99 a month for unlimited NudgeAI in
 *  every game. A game's Hint Pass (from 1.5.0): bought once, unlimited NudgeAI in that one game,
 *  for good. Everyone gets three puzzles free in each game (FreePuzzles). Play Billing holds the
 *  truth; we read it, and send the purchase token with each hint so the server can check it with
 *  the Play Developer API for itself. Android has no saves between devices (DECISIONS.md Q2), so
 *  that's all PointyClicky+ is here.
 *
 *  Fails CLOSED in Play builds: if the product doesn't load, the hints stay locked and Setup still
 *  shows PointyClicky+ (with a retry). Play has no TestFlight environment to tell (Twin's mapping:
 *  `AppTransaction.environment`): debug builds fail open, every Play build fails closed, and
 *  testers are licence testers. Play's listener only hears purchases made in the app while it's
 *  open, so the store is asked again on every return to the app (Front, below).
 *
 *  Google Play's billing library runs in the store's own process, never in this one (Store.kt,
 *  android/DECISIONS.md 30 Nov 2026): what Play holds comes back as plain data, and its purchase
 *  sheet opens over the app from there. The rules about what is sold and held stay here. */
object Plus {
    const val productID = "app.apexx.pointyclicky.plus.monthly"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Debug screenshots: a price to show when the store has none (`-plus-preview`). */
    var previewPrice: String? = null
    /** PointyClicky+ as Google Play gave it: whether it has it, and its price. */
    private var product by mutableStateOf(false)
    private var plusPrice by mutableStateOf<String?>(null)
    /** What Google Play last answered when asked for PointyClicky+ (null: not yet asked). `Empty`: it
     *  answered with no product (iOS's lapse of the Paid Apps Agreement, 22-28 Dec 2026; Play's twin is
     *  a product made inactive, or a payments profile with a problem), `Error`: it couldn't be asked or
     *  failed (no Google account, Play services down). The open ping says it (Usage), so the server sees
     *  a dark store. android/DECISIONS.md, 29 Dec 2026. */
    var store by mutableStateOf<StoreAnswer?>(null); private set
    enum class StoreAnswer(val raw: String) { Ok("ok"), Empty("empty"), Error("error") }
    var active by mutableStateOf(false); private set
    var renews by mutableStateOf<Instant?>(null); private set
    /** The purchase token, sent as X-PC-Play-Token. */
    var token: String? = null; private set
    var busy by mutableStateOf(false); private set

    // MARK: Hint Passes

    /** A game's Hint Pass in Google Play: the one rule from a game's id to its product's (the
     *  server's `passProduct`, tools/passes/products.py), the same id as the App Store's. A
     *  one-time product, never consumed. No list of ids is kept anywhere. */
    private const val PASS_PREFIX = "app.apexx.pointyclicky.pass."
    fun passID(game: String) = PASS_PREFIX + game
    fun passGame(productID: String): String? = if (productID.startsWith(PASS_PREFIX)) productID.removePrefix(PASS_PREFIX) else null

    /** The games whose Hint Pass this Google account holds: each one's purchase token, sent as X-PC-Play-Pass. */
    var passes by mutableStateOf<Map<String, String>>(emptyMap()); private set
    /** The games whose pass Google Play has, once asked for, with its price (the store's, never
     *  ours; null if Play gave none). */
    private var passProducts by mutableStateOf<Map<String, String?>>(emptyMap())
    /** The games whose pass Google Play has answered for (found, not found or failed): the offer waits for this. */
    private var passAsked by mutableStateOf<Set<String>>(emptySet())
    /** What can be bought: PointyClicky+, or one game's Hint Pass. */
    sealed class Buying {
        data object Plus : Buying()
        data class Pass(val game: String) : Buying()
    }
    /** How the last try at buying something ended, for the offer to say (null: nothing to say).
     *  Emptied when the next purchase starts, and when what was being bought is held after all
     *  (a waiting one approved: `refresh`). */
    var trouble by mutableStateOf<Pair<Buying, Bought>?>(null); private set

    fun holdsPass(game: String): Boolean {
        if (BuildConfig.DEBUG) {
            if (testingFree) return false                                                 // dev: "Test as a free player" holds nothing
            if (game in (DevArgs.value("-pass-held") ?: "").split(",")) return true      // dev: as if bought
            if (Buying.Pass(game) in devBought) return true                              // dev: bought by `-pass-buys`
        }
        return game in passes
    }

    /** The games whose pass is held, for Setup's list (dev: `-pass-held`'s too, so an emulator can show the list). */
    val heldPasses: List<String>
        get() {
            var games = passes.keys
            if (BuildConfig.DEBUG) {
                games = games + (DevArgs.value("-pass-held") ?: "").split(",").filter { it.isNotEmpty() }
                games = games + devBought.filterIsInstance<Buying.Pass>().map { it.game }
                if (testingFree) games = emptySet()
            }
            return games.sorted()
        }

    /** Unlimited NudgeAI in this game: PointyClicky+, or the game's own pass. */
    fun unlimited(game: String): Boolean = entitled || holdsPass(game)

    /** The pass's price as Google Play words it for this country (null: the store hasn't given the product). */
    fun passPrice(game: String): String? {
        if (BuildConfig.DEBUG) {
            DevArgs.value("-pass-preview")?.let { return it }                            // dev: an emulator has no products
            if (DevArgs.has("-pass-none")) return null                                   // dev: as if the store gave no pass for this game
        }
        return passProducts[game]
    }

    /** Whether the store has answered for this game's pass, so the offer can draw its cards once, not twice. */
    fun passAnswered(game: String): Boolean {
        if (BuildConfig.DEBUG && (DevArgs.value("-pass-preview") != null || DevArgs.has("-pass-none"))) return true
        return game in passAsked
    }

    /** Ask Google Play for a game's pass (once: a product doesn't change while the app runs). */
    suspend fun loadPass(game: String) {
        if (game in passProducts) return
        try {
            if (BuildConfig.DEBUG && DevArgs.has("-store-empty")) return   // dev: as if Google Play gave nothing (loadPlus)
            val (found, price) = Store.product(passID(game), subs = false)
            if (found) passProducts = passProducts + (game to price) else AppLog.note("plus", "the store has no pass for $game")
        } finally { passAsked = passAsked + game }
    }

    enum class Bought { Yes, Cancelled, Pending, Failed }

    /** Buy PointyClicky+, or a game's Hint Pass: the one routine for both (`purchase`).
     *  `Pending`: a payment Play is still waiting for (cash, a slow card, a parent's approval);
     *  it arrives through the listener, or the next time the store is asked (every return to the
     *  app), whenever it's approved. */
    suspend fun buy(): Bought = purchase(Buying.Plus)
    suspend fun buyPass(game: String): Bought = purchase(Buying.Pass(game))

    private fun holds(what: Buying): Boolean = if (BuildConfig.DEBUG && what in devBought) true else when (what) {
        Buying.Plus -> active
        is Buying.Pass -> holdsPass(what.game)
    }

    /** One purchase at a time. How it ended is what Google Play holds afterwards, not what the
     *  purchase sheet said; a failed or waiting one is kept in `trouble` for the offer. */
    private suspend fun purchase(what: Buying): Bought {
        if (busy) return Bought.Cancelled
        busy = true
        try {
            trouble = null
            val how = ask(what)
            refresh()
            val ended = if (holds(what)) Bought.Yes else if (how == Bought.Yes) Bought.Failed else how
            if (ended == Bought.Failed || ended == Bought.Pending) trouble = what to ended
            return ended
        } finally { busy = false }
    }

    /** Google Play's own purchase sheet (opened by the store's process), and what it answered. */
    private suspend fun ask(what: Buying): Bought {
        if (BuildConfig.DEBUG) {
            // Dev: the purchase failing (`-pass-fail` a pass's, `-plus-fail` PointyClicky+'s), or
            // left waiting for approval (`-pass-wait`, `-plus-wait`): an emulator has no products.
            if (DevArgs.has(if (what == Buying.Plus) "-plus-fail" else "-pass-fail")) return Bought.Failed
            if (DevArgs.has(if (what == Buying.Plus) "-plus-wait" else "-pass-wait")) return Bought.Pending
            // And going through (`-pass-buys`, `-plus-buys`): held from then on, as a real one is, so the
            // offer's moment, the sheet's ticket and the library's can be seen without a store.
            if (DevArgs.has(if (what == Buying.Plus) "-plus-buys" else "-pass-buys")) { devBought = devBought + what; return Bought.Yes }
        }
        val activity = Front.activity ?: return Bought.Failed
        val ended = when (what) {
            Buying.Plus -> Store.buy(activity, productID, subs = true)
            is Buying.Pass -> Store.buy(activity, passID(what.game), subs = false)
        }
        return when (ended) {
            StoreWire.YES -> Bought.Yes
            StoreWire.CANCELLED -> Bought.Cancelled
            StoreWire.PENDING -> Bought.Pending
            else -> Bought.Failed
        }
    }

    /** The product's price as the store shows it; null until the store answers. */
    val price: String? get() = plusPrice

    /** The model's hints are for subscribers. Debug builds: only once it's on sale (iOS's beta rule). */
    val locked: Boolean
        get() {
            if (BuildConfig.DEBUG) {
                if (DevArgs.has("-plus-on") || Buying.Plus in devBought) return false        // dev: see what a subscriber sees
                if (DevArgs.has("-plus-off") || testingFree) return true
                return product && !active
            }
            return !active
        }

    /** Has what PointyClicky+ gives: the one test. */
    val entitled: Boolean get() = !locked
    val isDebug: Boolean get() = BuildConfig.DEBUG

    /** Dev: what `-pass-buys` / `-plus-buys` bought this launch (`ask`). */
    private var devBought by mutableStateOf<Set<Buying>>(emptySet())

    /** Debug builds: Setup's "Test as a free player" switch: no subscription sent to the hint server. */
    var testingFree: Boolean
        get() = Prefs.bool("dev.testingFree")
        set(v) = Prefs.set("dev.testingFree", v)

    fun start(app: Application) {
        Store.start(app)
        // A purchase made in the app while it's open (the store acknowledges it): read again.
        Store.changed = { scope.launch { refresh() } }
        Front.start(app)
        scope.launch { refresh() }
    }

    suspend fun refresh() {
        read()
        trouble?.let { if (holds(it.first)) trouble = null }   // it arrived after all
    }

    /** What Google Play holds, read again (the store acknowledges each purchase it reads: three
     *  days, or Google refunds it; the server does too). */
    private suspend fun read() {
        val held = Store.read()
        if (!held.connected) { if (!product) loadPlus(connected = false); passes = passes + devPasses(); return }   // (dev: a pass held by flag needs no store)
        if (!product) loadPlus()
        val subs = held.subs ?: return
        val mine = subs.filter { productID in it.products && it.purchased }.maxByOrNull { it.time }
        active = mine != null
        token = mine?.token
        // Play's client has no expiry (Twin's mapping: StoreKit's renewal info comes from the server).
        renews = null
        // Each game's Hint Pass: a one-time product, bought and not refunded (Play drops a refunded
        // one from its answer). A pending one unlocks nothing until Play says purchased.
        val bought = held.inapp ?: return
        val got = HashMap<String, String>()
        for (p in bought.sortedBy { it.time }) {
            if (!p.purchased) continue
            p.products.mapNotNull(::passGame).forEach { got[it] = p.token }
        }
        passes = got + devPasses()
    }

    /** Ask Google Play for PointyClicky+, and keep what it answered (`store`). Not `connected`: the store
     *  couldn't be reached just now (Store.read), so nothing is asked and the answer is an error. One ask
     *  at a time: a second caller (launch's refresh and the open ping both ask) waits for the one in flight. */
    private suspend fun loadPlus(connected: Boolean = true) {
        plusAsk?.let { return it.await() }
        // Dev: `-store-empty`, as if Google Play gave no products at all (PointyClicky+ and every pass):
        // the offers' "Nothing came back" card.
        if (BuildConfig.DEBUG && DevArgs.has("-store-empty")) { store = StoreAnswer.Empty; return }
        if (!connected) { store = StoreAnswer.Error; return }
        val ask = scope.async { askPlus() }     // in Plus's own scope: a caller that stops waiting leaves it running
        plusAsk = ask
        try { ask.await() } finally { if (plusAsk === ask) plusAsk = null }
    }
    private var plusAsk: Deferred<Unit>? = null

    private suspend fun askPlus() {
        val got = Store.product(productID, subs = true)
        product = got.found; plusPrice = got.price
        store = if (got.found) StoreAnswer.Ok else if (got.answered) StoreAnswer.Empty else StoreAnswer.Error
        if (!got.found) AppLog.note("plus", if (got.answered) "the store gave no PointyClicky+" else "PointyClicky+ didn't load")
    }

    /** For the open ping: what Google Play answers for PointyClicky+ now (asked again if it gave
     *  nothing before, so a store that comes back says so; the ask already in flight at launch is
     *  shared, never a second). Null if it hasn't answered within `limitMs`: the ping goes without it. */
    suspend fun storeAnswer(limitMs: Long = 3_000): StoreAnswer? {
        if (BuildConfig.DEBUG) store?.let { return it }     // dev: no second ask
        if (product) return store
        return if (withTimeoutOrNull(limitMs) { loadPlus() } != null) store else null
    }

    /** An offer's Try again: PointyClicky+ asked for again, and this game's pass with it. */
    suspend fun retry(pass: String? = null) {
        refresh()
        pass?.let { loadPass(it) }
    }

    /** Dev: `-pass-jws <game>=<file>` holds that game's pass with the purchase token in the file
     *  (a name in the dev mailbox, as `-gog-token-file`; iOS's file holds a signed transaction).
     *  An emulator has no purchases; the server asks Play about the token like any other. */
    private fun devPasses(): Map<String, String> {
        if (!BuildConfig.DEBUG) return emptyMap()
        val pair = DevArgs.value("-pass-jws")?.split("=", limit = 2)?.takeIf { it.size == 2 } ?: return emptyMap()
        val token = java.io.File(app.apexx.pointyclicky.models.Paths.documents, pair[1])
            .takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyMap()
        return mapOf(pair[0] to token)
    }

    /** Restore purchases: Play keeps them with the Google Account (PointyClicky+ and every Hint
     *  Pass); asking again is the restore. Returns whether anything is held afterwards. */
    suspend fun restore(): Boolean {
        if (busy) return active || passes.isNotEmpty()
        busy = true
        try { refresh() } finally { busy = false }
        return active || passes.isNotEmpty()
    }

    /** Play's own page for changing or cancelling (Twin's mapping: showManageSubscriptions). */
    fun manage() {
        val activity = Front.activity ?: return
        AppLinks.open(activity, "https://play.google.com/store/account/subscriptions?sku=$productID&package=${activity.packageName}")
    }

    /** The Activity at the front (a purchase and the review prompt need one), and the store asked
     *  again on every return to the app (Twin's mapping: `Transaction.updates`). */
    object Front : Application.ActivityLifecycleCallbacks {
        var activity: Activity? = null; private set
        private var started = false
        fun start(app: Application) { if (!started) { started = true; app.registerActivityLifecycleCallbacks(this) } }
        override fun onActivityResumed(a: Activity) { activity = a; scope.launch { refresh() } }
        override fun onActivityPaused(a: Activity) { if (activity === a) activity = null }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }
}
