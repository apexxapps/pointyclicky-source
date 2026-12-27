// No iOS twin: the store's process answering the app (StoreWire). Prices and purchases are
// Billing's; an in-app update's state and its install are Updates'; the integrity token is asked here (the app's side: AppProof.kt, Twin: AppProof.swift).
package app.apexx.pointyclicky.store

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Bound by the app for as long as it runs. Each request is answered on its own (the answer
 *  carries the request's number); nothing is kept for the app but the Messenger it last gave. */
internal class StoreService : Service() {
    private val messenger by lazy {
        Messenger(Handler(Looper.getMainLooper()) { msg -> answer(Message.obtain(msg)); true })
    }

    override fun onCreate() {
        super.onCreate()
        Billing.start(this)
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    private fun answer(msg: Message) {
        val reply = msg.replyTo ?: return
        Billing.app = reply
        val data = msg.data
        Billing.scope.launch {
            val out = when (msg.what) {
                StoreWire.READ -> Billing.read()
                StoreWire.PRODUCT -> Billing.product(data.getString(StoreWire.ID) ?: "", data.getBoolean(StoreWire.SUBS))
                StoreWire.UPDATE_STATE -> Bundle().apply { putBoolean(StoreWire.DOWNLOADED, Updates.downloaded(this@StoreService)) }
                StoreWire.UPDATE_COMPLETE -> { Updates.complete(this@StoreService); return@launch }
                StoreWire.INTEGRITY -> Bundle().apply {
                    integrity(this@StoreService, data.getLong(StoreWire.CLOUD), data.getString(StoreWire.HASH) ?: "")?.let { putString(StoreWire.TOKEN, it) }
                }
                else -> return@launch
            }
            runCatching { reply.send(Message.obtain(null, msg.what, msg.arg1, 0).apply { this.data = out }) }
            msg.recycle()
        }
    }

    /** Play Integrity's standard request with this request hash; null where it can't be had (no
     *  Play services: an emulator without them). */
    private suspend fun integrity(context: Context, cloud: Long, hash: String): String? = runCatching {
        val manager = IntegrityManagerFactory.createStandard(context)
        val provider = suspendCancellableCoroutine<StandardIntegrityManager.StandardIntegrityTokenProvider> { c ->
            manager.prepareIntegrityToken(StandardIntegrityManager.PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(cloud).build())
                .addOnSuccessListener { c.resume(it) }.addOnFailureListener { c.resumeWithException(it) }
        }
        suspendCancellableCoroutine<String> { c ->
            provider.request(StandardIntegrityManager.StandardIntegrityTokenRequest.builder().setRequestHash(hash).build())
                .addOnSuccessListener { c.resume(it.token()) }.addOnFailureListener { c.resumeWithException(it) }
        }
    }.onFailure { Log.i("store", "no integrity token: $it") }.getOrNull()
}
