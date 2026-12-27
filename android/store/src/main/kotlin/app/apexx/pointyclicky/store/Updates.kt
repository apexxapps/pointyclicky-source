// No iOS twin: Google Play's in-app update, flexible, in the store's process (StoreWire). iOS opens
// the App Store's page as a sheet (Noticeboard.swift's openStore); docs/NOTICES.md, android/DECISIONS.md.
package app.apexx.pointyclicky.store

import android.app.Activity
import android.content.Context
import android.os.Message
import android.util.Log
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** The flexible update: Play downloads it while they play; once it has, the app is told
 *  (StoreWire.UPDATE_DOWNLOADED) and shows "Restart to update", which installs it. */
internal object Updates {
    private var manager: AppUpdateManager? = null
    private fun manager(context: Context) = manager ?: AppUpdateManagerFactory.create(context.applicationContext).also { manager = it }

    /** Listening from the first update asked for, for as long as the store's process lives. */
    private var listening = false
    private val listener = InstallStateUpdatedListener { state ->
        Log.i("store", "update: install status ${state.installStatus()}")
        if (state.installStatus() == InstallStatus.DOWNLOADED) {
            Billing.app?.let { app -> runCatching { app.send(Message.obtain(null, StoreWire.UPDATE_DOWNLOADED)) } }
        }
    }

    suspend fun info(context: Context): AppUpdateInfo? = suspendCancellableCoroutine { c ->
        manager(context).appUpdateInfo.addOnSuccessListener { c.resume(it) }.addOnFailureListener { Log.i("store", "update: no info: $it"); c.resume(null) }
    }

    suspend fun downloaded(context: Context): Boolean = info(context)?.installStatus() == InstallStatus.DOWNLOADED

    /** Play's flexible update dialog over `activity`: started, already downloaded, or none to give. */
    suspend fun start(activity: Activity, request: Int): Int {
        val info = info(activity) ?: return StoreWire.NONE
        if (info.installStatus() == InstallStatus.DOWNLOADED) return StoreWire.ALREADY
        if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE || !info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) return StoreWire.NONE
        if (!listening) { manager(activity).registerListener(listener); listening = true }
        return if (runCatching { manager(activity).startUpdateFlowForResult(info, activity, AppUpdateOptions.defaultOptions(AppUpdateType.FLEXIBLE), request) }.getOrDefault(false))
            StoreWire.STARTED else StoreWire.NONE
    }

    fun complete(context: Context) { manager(context).completeUpdate() }
}
