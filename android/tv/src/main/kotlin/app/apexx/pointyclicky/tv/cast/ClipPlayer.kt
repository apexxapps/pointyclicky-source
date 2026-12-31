// Twin: CastClip.swift
package app.apexx.pointyclicky.tv.cast

import android.os.Handler
import android.os.Looper
import app.apexx.pointyclicky.cast.CastClip
import app.apexx.pointyclicky.cast.CastProtocol
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Plays a clip through `receiver`, from its start, on its recorded times (CastClip.Player). The
 *  picture goes `PICTURE_LAG` behind the sound, as the sound's own queue holds it that long before
 *  it's heard. */
class ClipPlayer(private val receiver: CastReceiver) {
    private val queue = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "cast.clip").apply { priority = Thread.MAX_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())
    private var timer: ScheduledFuture<*>? = null
    @Volatile private var generation = 0

    /** Plays `clip`, then calls `done` on the main thread (unless stopped first). */
    fun play(clip: CastClip, done: () -> Unit) = queue.execute {
        generation += 1
        val mine = generation
        timer?.cancel(false)
        receiver.startPlayback()
        // Sound on its own time, everything else a little behind it.
        // (In their own order where the times match: a band depends on the ones before it.)
        val order = clip.messages.mapIndexed { i, m ->
            Triple(if (m.kind == CastProtocol.Kind.AUDIO.raw) m.ms else m.ms + PICTURE_LAG, i, m)
        }.sortedWith(compareBy({ it.first }, { it.second }))
        val start = System.nanoTime()
        var i = 0
        timer = queue.scheduleWithFixedDelay({
            if (generation != mine) return@scheduleWithFixedDelay
            val elapsed = (System.nanoTime() - start) / 1_000_000
            while (i < order.size && order[i].first <= elapsed + 2) {
                receiver.feed(order[i].third.kind, order[i].third.body)
                i += 1
            }
            if (i >= order.size) {
                timer?.cancel(false)
                receiver.stopPlayback()
                main.post { if (generation == mine) done() }
            }
        }, 0, 5, TimeUnit.MILLISECONDS)
    }

    fun stop() = queue.execute {
        generation += 1
        timer?.cancel(false)
        timer = null
        receiver.stopPlayback()
    }

    companion object { const val PICTURE_LAG = 90L }
}
