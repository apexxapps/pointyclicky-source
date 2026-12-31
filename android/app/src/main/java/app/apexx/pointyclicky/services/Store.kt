// No iOS twin: on iOS StoreKit, the review prompt and App Attest are the OS's. Here Google's
// libraries run in a process of their own (android/store, android/DECISIONS.md 30 Nov 2026), and
// this is the app's only way to them: Android IPC, plain data both ways (StoreWire).
package app.apexx.pointyclicky.services

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import app.apexx.pointyclicky.store.StoreWire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The store's process, from the app's side. Bound on first use and for as long as the app runs;
 *  every answer is null (or FAILED) if the store can't be reached, and anything waiting when its
 *  process goes is answered so. Nothing of Google's is loaded here: the store's components are
 *  named by string and its answers are Bundles. Everything runs on the main thread. */
object Store {
    private lateinit var app: Context
    private var service: Messenger? = null
    private var binding = false
    private var bound = CompletableDeferred<Messenger?>()
    private var next = 1
    private val waiting = HashMap<Int, CompletableDeferred<Bundle?>>()
    /** Told when a purchase arrives while the app is open (Plus reads the store again). */
    var changed: (() -> Unit)? = null

    private val incoming by lazy {
        Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (msg.what == StoreWire.CHANGED) changed?.invoke()
            else if (msg.what == StoreWire.UPDATE_DOWNLOADED) Noticeboard.downloadFinished()
            else waiting.remove(msg.arg1)?.complete(Bundle(msg.data))
            true
        })
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = Messenger(binder); bound.complete(service)
        }
        override fun onServiceDisconnected(name: ComponentName) {
            // The store's process went: whatever waits is answered "nothing"; Android binds it
            // again when it comes back (BIND_AUTO_CREATE).
            AppLog.note("store", "the store's process went")
            service = null; bound = CompletableDeferred()
            gone()
        }
        override fun onBindingDied(name: ComponentName) {
            service = null; binding = false; bound = CompletableDeferred()
            runCatching { app.unbindService(this) }
            gone()
        }
        override fun onNullBinding(name: ComponentName) { bound.complete(null) }
    }

    private fun gone() {
        val all = waiting.values.toList(); waiting.clear()
        all.forEach { it.complete(null) }
    }

    fun start(context: Context) { app = context.applicationContext }

    private suspend fun messenger(): Messenger? {
        service?.let { return it }
        if (!binding) {
            binding = true
            val intent = Intent().setComponent(ComponentName(app.packageName, StoreWire.SERVICE))
            if (!app.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                binding = false; AppLog.note("store", "couldn't bind the store"); return null
            }
        }
        return withTimeoutOrNull(10_000) { bound.await() }
    }

    /** One request to the store's service, and its answer; null if the store couldn't answer. */
    private suspend fun ask(what: Int, data: Bundle = Bundle(), seconds: Long = 30): Bundle? = withContext(Dispatchers.Main.immediate) {
        val to = messenger() ?: return@withContext null
        val id = next++
        val answer = CompletableDeferred<Bundle?>()
        waiting[id] = answer
        val sent = runCatching { to.send(Message.obtain(null, what, id, 0).apply { this.data = data; replyTo = incoming }) }.isSuccess
        if (!sent) { waiting.remove(id); return@withContext null }
        withTimeoutOrNull(seconds * 1000) { answer.await() }.also { waiting.remove(id) }
    }

    /** A purchase as the store read it (StoreWire.PRODUCTS…). */
    data class Purchase(val products: List<String>, val purchased: Boolean, val token: String, val time: Long)
    /** What Google Play holds: null where that question failed. */
    class Held(val connected: Boolean, val subs: List<Purchase>?, val inapp: List<Purchase>?)

    suspend fun read(): Held {
        val b = ask(StoreWire.READ) ?: return Held(false, null, null)
        @Suppress("DEPRECATION")      // the typed getter is API 33
        fun list(key: String): List<Purchase>? = b.getParcelableArrayList<Bundle>(key)?.map {
            Purchase(it.getStringArrayList(StoreWire.PRODUCTS).orEmpty(), it.getBoolean(StoreWire.PURCHASED),
                     it.getString(StoreWire.TOKEN) ?: "", it.getLong(StoreWire.TIME))
        }
        return Held(b.getBoolean(StoreWire.CONNECTED), list(StoreWire.SUBS), list(StoreWire.INAPP))
    }

    /** A product as Google Play answered: whether it has it, its price as Play words it (null: none),
     *  and whether Play answered at all (`answered` false: the store couldn't be asked, or failed). */
    data class Product(val found: Boolean, val price: String?, val answered: Boolean)

    suspend fun product(id: String, subs: Boolean): Product {
        val b = ask(StoreWire.PRODUCT, Bundle().apply { putString(StoreWire.ID, id); putBoolean(StoreWire.SUBS, subs) }) ?: return Product(false, null, false)
        return Product(b.getBoolean(StoreWire.FOUND), b.getString(StoreWire.PRICE), b.getBoolean(StoreWire.CONNECTED))
    }

    /** A Play Integrity token for this request hash (hex), or null. */
    suspend fun integrity(cloud: Long, hash: String): String? =
        ask(StoreWire.INTEGRITY, Bundle().apply { putLong(StoreWire.CLOUD, cloud); putString(StoreWire.HASH, hash) }, seconds = 60)
            ?.getString(StoreWire.TOKEN)

    /** Google Play's purchase sheet over `activity` (in the store's process), and how it ended
     *  (StoreWire.YES…). The product is asked for first (the store keeps it), so the store's
     *  transparent activity only opens for a sheet Play can show: a store that can't connect fails
     *  the purchase without holding the screen. The store is bound by then, so its going answers
     *  the wait. */
    suspend fun buy(activity: Activity, id: String, subs: Boolean): Int = withContext(Dispatchers.Main.immediate) {
        if (!product(id, subs).found) return@withContext StoreWire.FAILED
        val request = next++
        val answer = CompletableDeferred<Bundle?>()
        waiting[request] = answer
        val intent = Intent().setComponent(ComponentName(activity.packageName, StoreWire.ACTIVITY))
            .putExtra(StoreWire.OP, StoreWire.OP_BUY).putExtra(StoreWire.ID, id).putExtra(StoreWire.SUBS, subs)
            .putExtra(StoreWire.REPLY, incoming).putExtra(StoreWire.REQUEST, request)
        if (runCatching { activity.startActivity(intent) }.isFailure) { waiting.remove(request); return@withContext StoreWire.FAILED }
        answer.await()?.getInt(StoreWire.BOUGHT, StoreWire.FAILED) ?: StoreWire.FAILED
    }

    /** How Google Play's in-app update began (the notices' Update: Noticeboard.update). */
    enum class UpdateOutcome { Started, Downloaded, Declined, None }

    /** Play's flexible update dialog over `activity`, from the store's process (Updates there). */
    suspend fun update(activity: Activity): UpdateOutcome = withContext(Dispatchers.Main.immediate) {
        messenger() ?: return@withContext UpdateOutcome.None       // bound first: the download's end is told to us
        val request = next++
        val answer = CompletableDeferred<Bundle?>()
        waiting[request] = answer
        val intent = Intent().setComponent(ComponentName(activity.packageName, StoreWire.ACTIVITY))
            .putExtra(StoreWire.OP, StoreWire.OP_UPDATE).putExtra(StoreWire.REPLY, incoming).putExtra(StoreWire.REQUEST, request)
        if (runCatching { activity.startActivity(intent) }.isFailure) { waiting.remove(request); return@withContext UpdateOutcome.None }
        when (answer.await()?.getInt(StoreWire.HOW, StoreWire.NONE)) {
            StoreWire.STARTED -> UpdateOutcome.Started
            StoreWire.ALREADY -> UpdateOutcome.Downloaded
            StoreWire.DECLINED -> UpdateOutcome.Declined
            else -> UpdateOutcome.None
        }
    }

    /** A flexible update downloaded and waiting for its restart. */
    suspend fun updateDownloaded(): Boolean = ask(StoreWire.UPDATE_STATE, seconds = 10)?.getBoolean(StoreWire.DOWNLOADED) == true

    /** Install what Play downloaded: Play restarts the app (nothing comes back). */
    suspend fun completeUpdate() { withContext(Dispatchers.Main.immediate) { messenger()?.let { runCatching { it.send(Message.obtain(null, StoreWire.UPDATE_COMPLETE, next++, 0).apply { replyTo = incoming }) } } } }

    /** Play's review card over `activity` (Play decides whether it shows; nothing comes back). */
    fun review(activity: Activity) {
        runCatching { activity.startActivity(Intent().setComponent(ComponentName(activity.packageName, StoreWire.ACTIVITY)).putExtra(StoreWire.OP, StoreWire.OP_REVIEW)) }
            .onFailure { AppLog.note("store", "no review: $it") }
    }
}
