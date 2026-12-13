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
 *  PixelScale.sharp): the engine at the whole-pixel zoom under the fit, the rest a smooth step. */
@Composable
fun EngineSurface(modifier: Modifier = Modifier, buffer: IntSize? = null, onFirstLayout: () -> Unit) {
    AndroidView(factory = { GameSurfaceView(it, onFirstLayout) }, modifier = modifier, update = { v ->
        if (buffer != null && buffer.width > 0 && buffer.height > 0) v.holder.setFixedSize(buffer.width, buffer.height)
        else v.holder.setSizeFromLayout()
    })
}
