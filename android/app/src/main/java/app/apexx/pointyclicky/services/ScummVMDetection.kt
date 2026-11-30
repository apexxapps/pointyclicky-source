// Twin: ScummVMDetection.swift (PointyClicky/Play): ScummVM's own detection of the folders an
// import brings, through the bridge (android/engine: PTScummVM.detectGamesIn, API.md).
package app.apexx.pointyclicky.services

import android.util.Log
import app.apexx.pointyclicky.models.DetectedCopy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

object ScummVMDetection {
    /** THE CALL SITE for the engine: set once the `:engine` module is in the app, to
     *  `{ PTScummVM.detectGamesIn(it) }` (android/engine/API.md). Until then detection doesn't
     *  answer and imports go by file names only, as iOS does when its detection times out. */
    @Volatile var detector: (suspend (List<String>) -> List<List<Map<String, String>>>)? = null

    /** Every copy ScummVM recognises in each folder. Off the main thread: it waits for the
     *  engine's answer, a minute at most. */
    fun detect(folders: List<File>): List<List<DetectedCopy>> {
        val ask = detector
        if (folders.isEmpty() || ask == null) {
            if (folders.isNotEmpty()) Log.i("detect", "ScummVM's detection isn't here; file names only")
            return folders.map { emptyList() }
        }
        // The answer is awaited, not the ask: the engine's call may not be cancellable (a callback
        // that never comes), and a timeout must still end the wait (an import sat for ever, 26 Nov 2026).
        val asked = CoroutineScope(Dispatchers.Default).async { ask(folders.map { it.path }) }
        val found = runBlocking { withTimeoutOrNull(60_000) { asked.await() } }
        if (found == null || found.size != folders.size) {
            Log.w("detect", "ScummVM's detection didn't answer; file names only")
            return folders.map { emptyList() }
        }
        return found.map { list -> list.map(DetectedCopy::of) }
    }
}
