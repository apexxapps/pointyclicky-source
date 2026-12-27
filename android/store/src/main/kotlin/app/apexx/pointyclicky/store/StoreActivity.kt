// No iOS twin: the activity Play's purchase sheet and review card open over, in the store's
// process (StoreWire). Transparent: the player sees only Google's sheet over the app.
package app.apexx.pointyclicky.store

import android.app.Activity
import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.util.Log
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.launch

/** Started by the app with StoreWire.OP: "buy" runs Play's purchase sheet and sends how it ended
 *  to the app's Messenger (StoreWire.BUY); "review" asks Play for its review card, which answers
 *  nothing (Play decides whether it shows); "update" opens Play's flexible update dialog (Updates)
 *  and sends how it began (StoreWire.UPDATE). Each closes itself when done. */
internal class StoreActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) { finish(); return }      // brought back after the process went: nothing to do
        when (intent.getStringExtra(StoreWire.OP)) {
            StoreWire.OP_BUY -> buy()
            StoreWire.OP_REVIEW -> review()
            StoreWire.OP_UPDATE -> update()
            else -> finish()
        }
    }

    private fun buy() {
        @Suppress("DEPRECATION")
        val reply = intent.getParcelableExtra<Messenger>(StoreWire.REPLY)
        val request = intent.getIntExtra(StoreWire.REQUEST, 0)
        val id = intent.getStringExtra(StoreWire.ID) ?: ""
        val subs = intent.getBooleanExtra(StoreWire.SUBS, false)
        Billing.start(this)
        // The process's scope, not the activity's: the answer goes back however the sheet ends.
        Billing.scope.launch {
            val bought = Billing.buy(this@StoreActivity, id, subs)
            reply?.let { r ->
                val msg = Message.obtain(null, StoreWire.BUY, request, 0).apply { data = Bundle().apply { putInt(StoreWire.BOUGHT, bought) } }
                runCatching { r.send(msg) }
            }
            finish()
        }
    }

    private var updateReply: (Int) -> Unit = {}

    private fun update() {
        @Suppress("DEPRECATION")
        val reply = intent.getParcelableExtra<Messenger>(StoreWire.REPLY)
        val request = intent.getIntExtra(StoreWire.REQUEST, 0)
        Billing.app = reply ?: Billing.app      // the download's end is told to the app's Messenger
        updateReply = { how ->
            reply?.let { r ->
                val msg = Message.obtain(null, StoreWire.UPDATE, request, 0).apply { data = Bundle().apply { putInt(StoreWire.HOW, how) } }
                runCatching { r.send(msg) }
            }
            finish()
        }
        Billing.scope.launch {
            val how = Updates.start(this@StoreActivity, UPDATE_REQUEST)
            Log.i("store", "update: $how")
            if (how != StoreWire.STARTED) updateReply(how)       // else Play's dialog answers in onActivityResult
        }
    }

    @Deprecated("Play's in-app update answers through it")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == UPDATE_REQUEST) updateReply(if (resultCode == RESULT_OK) StoreWire.STARTED else if (resultCode == RESULT_CANCELED) StoreWire.DECLINED else StoreWire.NONE)
    }

    private companion object { const val UPDATE_REQUEST = 4711 }

    private fun review() {
        val manager = ReviewManagerFactory.create(this)
        manager.requestReviewFlow().addOnCompleteListener { asked ->
            if (!asked.isSuccessful || isFinishing) { Log.i("store", "review: none to show"); finish(); return@addOnCompleteListener }
            manager.launchReviewFlow(this, asked.result).addOnCompleteListener { Log.i("store", "review: asked"); finish() }
        }
    }
}
