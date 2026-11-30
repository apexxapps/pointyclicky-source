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

/** PointyClicky+: £2.99 a month for unlimited NudgeAI (everyone gets three puzzles a week free:
 *  FreeWeek). Play Billing holds the truth; we read it, and send the purchase token with each
 *  hint so the server can check it with the Play Developer API for itself. Android has no saves
 *  between devices (DECISIONS.md Q2), so that's all it is here.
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
                purchaseDone?.complete(Unit)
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
        if (!::client.isInitialized || !connected()) return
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
    }

    private suspend fun acknowledge(p: Purchase) {
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED || p.isAcknowledged) return
        runCatching { client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) }
    }

    private var purchaseDone: CompletableDeferred<Unit>? = null

    /** Returns whether the player is now subscribed. */
    suspend fun buy(): Boolean {
        val details = product ?: return false
        val activity = Front.activity ?: return false
        if (busy || !connected()) return false
        busy = true
        try {
            val offer = details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return false
            val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(
                BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(offer).build())).build()
            purchaseDone = CompletableDeferred()
            val r = client.launchBillingFlow(activity, params)
            if (r.responseCode == BillingClient.BillingResponseCode.OK) purchaseDone?.await()
            else Log.i("plus", "purchase failed ${r.debugMessage}")
        } finally { busy = false; purchaseDone = null }
        refresh()
        return active
    }

    /** Restore Purchases: Play keeps them with the Google account; asking again is the restore. */
    suspend fun restore() {
        busy = true
        try { refresh() } finally { busy = false }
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
