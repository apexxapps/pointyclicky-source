// Twin: Plus.swift (server: server/api/src/play.ts; the contract: android/SERVER.md §3)
package app.apexx.pointyclicky.services

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
 *  open, so the store is asked again on every return to the app (Front, below). */
object Plus {
    const val productID = "app.apexx.pointyclicky.plus.monthly"
    private lateinit var client: BillingClient
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Debug screenshots: a price to show when the store has none (`-plus-preview`). */
    var previewPrice: String? = null
    private var product by mutableStateOf<ProductDetails?>(null)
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
    /** Google Play's product for a game's pass, once asked for: the price is the store's, never ours. */
    private var passProducts by mutableStateOf<Map<String, ProductDetails>>(emptyMap())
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
        }
        return game in passes
    }

    /** The games whose pass is held, for Setup's list (dev: `-pass-held`'s too, so an emulator can show the list). */
    val heldPasses: List<String>
        get() {
            var games = passes.keys
            if (BuildConfig.DEBUG) {
                games = games + (DevArgs.value("-pass-held") ?: "").split(",").filter { it.isNotEmpty() }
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
        return passProducts[game]?.oneTimePurchaseOfferDetails?.formattedPrice
    }

    /** Ask Google Play for a game's pass (once: a product doesn't change while the app runs). */
    suspend fun loadPass(game: String) {
        if (game in passProducts || !::client.isInitialized || !connected()) return
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(
            QueryProductDetailsParams.Product.newBuilder().setProductId(passID(game)).setProductType(BillingClient.ProductType.INAPP).build())).build()
        val found = runCatching { client.queryProductDetails(params).productDetailsList?.firstOrNull() }
            .onFailure { Log.i("plus", "pass for $game didn't load: $it") }.getOrNull()
        if (found != null) passProducts = passProducts + (game to found) else Log.i("plus", "Google Play has no pass for $game")
    }

    enum class Bought { Yes, Cancelled, Pending, Failed }

    /** Buy PointyClicky+, or a game's Hint Pass: the one routine for both (`purchase`).
     *  `Pending`: a payment Play is still waiting for (cash, a slow card, a parent's approval);
     *  it arrives through the listener, or the next time the store is asked (every return to the
     *  app), whenever it's approved. */
    suspend fun buy(): Bought = purchase(Buying.Plus)
    suspend fun buyPass(game: String): Bought = purchase(Buying.Pass(game))

    private fun holds(what: Buying): Boolean = when (what) {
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

    /** What the listener heard of the purchase on its way (`ask` waits for it). One listener
     *  hears every product, and one purchase runs at a time, so there is one of these. */
    private var asked: CompletableDeferred<Bought>? = null

    /** Google Play's own purchase sheet, and what it answered. */
    private suspend fun ask(what: Buying): Bought {
        if (BuildConfig.DEBUG) {
            // Dev: the purchase failing (`-pass-fail` a pass's, `-plus-fail` PointyClicky+'s), or
            // left waiting for approval (`-pass-wait`, `-plus-wait`): an emulator has no products.
            if (DevArgs.has(if (what == Buying.Plus) "-plus-fail" else "-pass-fail")) return Bought.Failed
            if (DevArgs.has(if (what == Buying.Plus) "-plus-wait" else "-pass-wait")) return Bought.Pending
        }
        if (what is Buying.Pass) loadPass(what.game)
        val details = when (what) {
            Buying.Plus -> product
            is Buying.Pass -> passProducts[what.game]
        } ?: return Bought.Failed
        val activity = Front.activity ?: return Bought.Failed
        if (!connected()) return Bought.Failed
        val one = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
        // A subscription is bought through one of its offers; a one-time product has none.
        if (what == Buying.Plus) one.setOfferToken(details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return Bought.Failed)
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(one.build())).build()
        val done = CompletableDeferred<Bought>()
        asked = done
        try {
            val r = client.launchBillingFlow(activity, params)
            if (r.responseCode != BillingClient.BillingResponseCode.OK) { Log.i("plus", "purchase failed ${r.debugMessage}"); return Bought.Failed }
            return done.await()
        } finally { asked = null }
    }

    /** The listener's word of a purchase, in Bought's terms. */
    private fun ended(result: BillingResult, purchases: List<Purchase>?): Bought = when (result.responseCode) {
        BillingClient.BillingResponseCode.OK ->
            if (purchases.orEmpty().any { it.purchaseState == Purchase.PurchaseState.PENDING }) Bought.Pending else Bought.Yes
        BillingClient.BillingResponseCode.USER_CANCELED -> Bought.Cancelled
        // Bought already (on another phone, or before a reinstall): the store read again finds it.
        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> Bought.Yes
        else -> { Log.i("plus", "purchase failed ${result.debugMessage}"); Bought.Failed }
    }

    /** The product's price as the store shows it; null until the store answers. */
    val price: String? get() = product?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice

    /** The model's hints are for subscribers. Debug builds: only once it's on sale (iOS's beta rule). */
    val locked: Boolean
        get() {
            if (BuildConfig.DEBUG) {
                if (DevArgs.has("-plus-on")) return false        // dev: see what a subscriber sees
                if (DevArgs.has("-plus-off") || testingFree) return true
                return product != null && !active
            }
            return !active
        }

    /** Has what PointyClicky+ gives: the one test. */
    val entitled: Boolean get() = !locked
    val isDebug: Boolean get() = BuildConfig.DEBUG

    /** Debug builds: Setup's "Test as a free player" switch: no subscription sent to the hint server. */
    var testingFree: Boolean
        get() = Prefs.bool("dev.testingFree")
        set(v) = Prefs.set("dev.testingFree", v)

    fun start(app: Application) {
        client = BillingClient.newBuilder(app)
            .setListener { result, purchases ->
                // A purchase made in the app while it's open: acknowledged, then the store read again.
                if (result.responseCode == BillingClient.BillingResponseCode.OK) scope.launch { purchases?.forEach { acknowledge(it) }; refresh() }
                asked?.complete(ended(result, purchases))
            }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
        Front.start(app)
        scope.launch { refresh() }
    }

    private suspend fun connected(): Boolean {
        if (client.isReady) return true
        val done = CompletableDeferred<Boolean>()
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) { done.complete(result.responseCode == BillingClient.BillingResponseCode.OK) }
            override fun onBillingServiceDisconnected() { done.complete(false) }
        })
        return withTimeoutOrNull(10_000) { done.await() } ?: false
    }

    suspend fun refresh() {
        read()
        trouble?.let { if (holds(it.first)) trouble = null }   // it arrived after all
    }

    /** What Google Play holds, read again. */
    private suspend fun read() {
        if (!::client.isInitialized || !connected()) { passes = passes + devPasses(); return }   // (dev: a pass held by flag needs no store)
        if (product == null) {
            val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(
                QueryProductDetailsParams.Product.newBuilder().setProductId(productID).setProductType(BillingClient.ProductType.SUBS).build())).build()
            product = runCatching { client.queryProductDetails(params).productDetailsList?.firstOrNull() }.getOrNull()
        }
        val purchases = runCatching {
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()).purchasesList
        }.getOrNull() ?: return
        val mine = purchases.filter { productID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
            .maxByOrNull { it.purchaseTime }
        mine?.let { acknowledge(it) }
        active = mine != null
        token = mine?.purchaseToken
        // Play's client has no expiry (Twin's mapping: StoreKit's renewal info comes from the server).
        renews = null
        // Each game's Hint Pass: a one-time product, bought and not refunded (Play drops a refunded
        // one from its answer). A pending one unlocks nothing until Play says purchased.
        val bought = runCatching {
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()).purchasesList
        }.getOrNull() ?: return
        val held = HashMap<String, String>()
        for (p in bought.sortedBy { it.purchaseTime }) {
            if (p.purchaseState != Purchase.PurchaseState.PURCHASED) continue
            val games = p.products.mapNotNull(::passGame)
            if (games.isEmpty()) continue
            acknowledge(p)                       // three days, or Google refunds it (the server does too)
            games.forEach { held[it] = p.purchaseToken }
        }
        passes = held + devPasses()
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

    private suspend fun acknowledge(p: Purchase) {
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED || p.isAcknowledged) return
        runCatching { client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) }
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
