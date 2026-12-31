// No iOS twin: Play Billing, in the store's process (StoreWire). The app's side, and the rules
// about what is sold, are Plus.kt (Twin: Plus.swift).
package app.apexx.pointyclicky.store

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.util.Log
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

/** Google Play's billing client and what it answers, in StoreWire's plain terms. One client for
 *  the process; one listener hears every purchase; one purchase runs at a time (the app's Plus
 *  holds that rule), so there is one deferred for it. */
internal object Billing {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var client: BillingClient
    /** Each product once asked for (a product doesn't change while the app runs). */
    private val products = HashMap<String, ProductDetails>()
    /** The app's Messenger, from its last request: told when a purchase arrives unasked. */
    var app: Messenger? = null
    /** What the listener heard of the purchase on its way (`buy` waits for it). */
    private var asked: CompletableDeferred<Int>? = null

    fun start(context: Context) {
        if (::client.isInitialized) return
        client = BillingClient.newBuilder(context.applicationContext)
            .setListener { result, purchases ->
                // A purchase made while the app is open: acknowledged, and the app asks again.
                if (result.responseCode == BillingClient.BillingResponseCode.OK) scope.launch {
                    purchases?.forEach { acknowledge(it) }
                    app?.let { runCatching { it.send(Message.obtain(null, StoreWire.CHANGED)) } }
                }
                asked?.complete(ended(result, purchases))
            }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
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

    private fun type(subs: Boolean) = if (subs) BillingClient.ProductType.SUBS else BillingClient.ProductType.INAPP

    /** The product, and whether Google Play answered at all (connected, and the question came back
     *  OK): no product from an answer is Play giving none, the open ping's `store=empty`. */
    private suspend fun asked(id: String, subs: Boolean): Pair<ProductDetails?, Boolean> {
        products[id]?.let { return it to true }
        if (!connected()) return null to false
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(
            QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(type(subs)).build())).build()
        val result = runCatching { client.queryProductDetails(params) }
            .onFailure { Log.i("store", "$id didn't load: $it") }.getOrNull()
        val answered = result?.billingResult?.responseCode == BillingClient.BillingResponseCode.OK
        val found = result?.productDetailsList?.firstOrNull()
        if (found != null) products[id] = found
        else if (answered) Log.i("store", "Google Play has no $id")
        else Log.i("store", "$id didn't load: ${result?.billingResult?.debugMessage}")
        return found to answered
    }

    private suspend fun details(id: String, subs: Boolean): ProductDetails? = asked(id, subs).first

    /** StoreWire.PRODUCT. */
    suspend fun product(id: String, subs: Boolean): Bundle {
        val (d, answered) = asked(id, subs)
        val price = if (subs) d?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
                    else d?.oneTimePurchaseOfferDetails?.formattedPrice
        return Bundle().apply {
            putBoolean(StoreWire.FOUND, d != null); putBoolean(StoreWire.CONNECTED, answered)
            price?.let { putString(StoreWire.PRICE, it) }
        }
    }

    /** StoreWire.READ: both kinds of purchase, each acknowledged if it's purchased and isn't yet
     *  (three days, or Google refunds it; the server does too). */
    suspend fun read(): Bundle {
        val out = Bundle()
        val ok = connected()
        out.putBoolean(StoreWire.CONNECTED, ok)
        if (!ok) return out
        for ((key, subs) in listOf(StoreWire.SUBS to true, StoreWire.INAPP to false)) {
            val list = runCatching { client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type(subs)).build()).purchasesList }
                .getOrNull() ?: break     // the app reads nothing past a question that failed
            list.forEach { acknowledge(it) }
            out.putParcelableArrayList(key, ArrayList(list.map { p ->
                Bundle().apply {
                    putStringArrayList(StoreWire.PRODUCTS, ArrayList(p.products))
                    putBoolean(StoreWire.PURCHASED, p.purchaseState == Purchase.PurchaseState.PURCHASED)
                    putString(StoreWire.TOKEN, p.purchaseToken)
                    putLong(StoreWire.TIME, p.purchaseTime)
                }
            }))
        }
        return out
    }

    private suspend fun acknowledge(p: Purchase) {
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED || p.isAcknowledged) return
        runCatching { client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) }
    }

    /** Google Play's own purchase sheet over `activity`, and what it answered (StoreWire.YES…). */
    suspend fun buy(activity: Activity, id: String, subs: Boolean): Int {
        val d = details(id, subs) ?: return StoreWire.FAILED
        if (!connected()) return StoreWire.FAILED
        val one = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d)
        // A subscription is bought through one of its offers; a one-time product has none.
        if (subs) one.setOfferToken(d.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return StoreWire.FAILED)
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(one.build())).build()
        val done = CompletableDeferred<Int>()
        asked = done
        try {
            val r = client.launchBillingFlow(activity, params)
            if (r.responseCode != BillingClient.BillingResponseCode.OK) { Log.i("store", "purchase failed ${r.debugMessage}"); return StoreWire.FAILED }
            return done.await()
        } finally { asked = null }
    }

    /** The listener's word of a purchase, in StoreWire's terms. */
    private fun ended(result: BillingResult, purchases: List<Purchase>?): Int = when (result.responseCode) {
        BillingClient.BillingResponseCode.OK ->
            if (purchases.orEmpty().any { it.purchaseState == Purchase.PurchaseState.PENDING }) StoreWire.PENDING else StoreWire.YES
        BillingClient.BillingResponseCode.USER_CANCELED -> StoreWire.CANCELLED
        // Bought already (on another phone, or before a reinstall): the store read again finds it.
        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> StoreWire.YES
        else -> { Log.i("store", "purchase failed ${result.debugMessage}"); StoreWire.FAILED }
    }
}
