// Twin: PointyClickyApp.swift's WindowGroup (the shelf, portrait)
package app.apexx.pointyclicky.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import app.apexx.pointyclicky.services.Sfx
import androidx.activity.result.contract.ActivityResultContracts
import app.apexx.pointyclicky.play.PlayHost
import app.apexx.pointyclicky.services.NotificationAsk
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The shelf's Activity, portrait (the manifest's), dark bars over our ink. The launch intent's
 *  dev extras are read once: never on a recreation, nor reopened from Recents (Twin's mapping);
 *  RootView applies them once the feed is in, as iOS does. */
class MainActivity : ComponentActivity() {
    companion object {
        /** The launch's dev extras wait for RootView's launch work, which is the process's: it may
         *  be a later activity's RootView that hears it is done (a recreation at the start). */
        private var pending by mutableStateOf(false)
    }

    /** The notification permission, asked the first time a game the player asked for starts coming in (NotificationAsk). */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.volumeKeys(this)
        // Opened again while a game is in play (the launcher's icon on a task another way started,
        // a download's notification): Android would stack a second shelf over the game, and a game
        // started there finds the first one's session still running (the studio's Pixel, 1 Dec 2026).
        // The player goes back to the game instead, as an iPhone does; a zip handed over still arrives.
        if (savedInstanceState == null && !isTaskRoot && PlayHost.returnTo(this)) {
            handOver(intent)
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= 33) NotificationAsk.ask = { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) {
            DevArgs.read(intent)
            app.apexx.pointyclicky.services.GOGAccount.devLaunch()   // flags the process start couldn't see yet
            pending = true
            handOver(intent)
        }
        setContent { RootView(pending) { pending = false } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handOver(intent)
    }

    override fun onDestroy() {
        if (isFinishing) NotificationAsk.ask = null
        super.onDestroy()
    }

    /** A zip or a disc image (.iso) handed to the app (Quick Share, the Files app's "Open with"):
     *  Twin of RootView's onOpenURL. A zip is read through the content URI once, into the app's
     *  own storage; a disc image is read where it lies (Installer.takeIn). */
    private fun handOver(intent: Intent) {
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                                  else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        uri ?: return
        HandedOver.uri = uri                 // RootView takes it in, as iOS's onOpenURL does
    }
}
