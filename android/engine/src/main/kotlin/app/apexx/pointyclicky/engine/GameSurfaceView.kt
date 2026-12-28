package app.apexx.pointyclicky.engine

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The view the game is drawn into (iOS: PTScummVM.gameView). One per play screen; the
 * engine, which outlives it, moves to whichever is current. The engine's own callback
 * is added first, so ScummVM has the surface before a waiting start is let go.
 */
class GameSurfaceView(context: Context, private val onFirstLayout: () -> Unit = {}) : SurfaceView(context) {
    private var laidOut = false
    private var bufferAsked: IntSize? = IntSize.Zero   // Zero: nothing asked yet (null is the view's own size)

    /** The engine's buffer size (null: the view's), given to the holder only when it changes: each
     *  call asks the system for a new layout of the surface, and play recomposes often. */
    fun buffer(size: IntSize?) {
        val asked = size?.takeIf { it.width > 0 && it.height > 0 }
        if (asked == bufferAsked) return
        bufferAsked = asked
        if (asked != null) holder.setFixedSize(asked.width, asked.height) else holder.setSizeFromLayout()
    }

    init {
        EngineHost.attach(holder)
        holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                EngineHost.surfaceChanged(width, height)
                if (!laidOut && width > 0 && height > 0) { laidOut = true; onFirstLayout() }
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) { EngineHost.surfaceGone(holder) }
        })
    }
}

/** Puts the engine's view into Compose and starts the engine on its first layout
 *  (iOS: EngineSurface, which calls `engine.start()` from makeUIView). `buffer`: the size the
 *  engine draws at, in device pixels, when it isn't the view's (`SurfaceHolder.setFixedSize`):
 *  the system scales it to the view linearly. Play's picture is drawn sharp this way (iOS's
 *  PixelScale.sharp): the engine at the whole-pixel zoom under the fit, the rest a smooth step.
 *  Never inside a graphics layer (a shadow, alpha, clip or transform on it or any box round it):
 *  the system moves the surface from the layer's drawing, on its render thread, and Android 17's
 *  crashed there (Play, Dec 2026); a glow goes on a box of its own behind it (Twin's surface row). */
@Composable
fun EngineSurface(modifier: Modifier = Modifier, buffer: IntSize? = null, onFirstLayout: () -> Unit) {
    AndroidView(factory = { GameSurfaceView(it, onFirstLayout) }, modifier = modifier, update = { v -> v.buffer(buffer) })
}
