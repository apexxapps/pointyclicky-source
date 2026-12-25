// Twin: SwiftUI's `Task { … }` started from a button (an unstructured task, which outlives the view)
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.services.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Work a screen starts that must outlive the screen: an install, a download, an import, an
 *  upgrade, the MT-32 files, a reset. iOS starts these as `Task { }` from a button, and the task
 *  runs on when the view goes; a composable's `rememberCoroutineScope()` is cancelled the moment
 *  the view leaves composition, which an install's own first step does (the page swaps its buttons
 *  for the install bar). That killed the private collection's download on the studio's Pixel without a
 *  word (27 Nov 2026). `rememberCoroutineScope` is for work bound to what's on screen only (a
 *  delay that hides a word, a scroll); the uxlint twin refuses the rest.
 *
 *  Every piece of work is named, and its end is logged if it fails or is cancelled, so an install
 *  that stops is never silent. The work's own end (an install's `Installer.finish`) is the work's
 *  to call, from a catch that takes `Throwable` too. */
object AppWork {
    private const val TAG = "PointyClicky"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate +
        CoroutineExceptionHandler { _, e -> AppLog.error(TAG, "work failed", e) })

    fun launch(what: String, block: suspend CoroutineScope.() -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            AppLog.warn(TAG, "$what: cancelled")
            throw e
        } catch (e: Throwable) {
            // Everything thrown, as Swift's `catch`: an Error (out of memory) is no `Exception`, and
            // one that passed here ended its work without this line (a player's Larry 6, 29 Nov 2026).
            AppLog.error(TAG, "$what: failed", e)
        }
    }
}
