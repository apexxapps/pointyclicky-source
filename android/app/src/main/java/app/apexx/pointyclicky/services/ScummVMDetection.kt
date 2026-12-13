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
    /** Whether a game is running (the engine's singletons are busy, and detection answers nothing then). */
    @Volatile var busy: () -> Boolean = { false }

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

    /** The copies of `gameId` ScummVM's detection finds in `folder`, as a start would look for it
     *  (`-p <folder> <id>`): empty when it finds none, so the game could never start; null when it
     *  can't be asked now (no engine, a game running, or no answer). Off the main thread. */
    fun copies(gameId: String, folder: File): List<DetectedCopy>? {
        val ask = detector ?: return null
        if (busy()) return null
        val asked = CoroutineScope(Dispatchers.Default).async { ask(listOf(folder.path)) }
        val found = runBlocking { withTimeoutOrNull(60_000) { asked.await() } } ?: return null
        if (found.size != 1 || busy()) return null
        val bare = gameId.substringAfterLast(':')
        return found[0].filter { it["game"] == bare }.map(DetectedCopy::of)
    }
}
