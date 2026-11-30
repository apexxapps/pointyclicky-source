// Twin: Sfx.swift's gameAudio (the AVAudioSession's .playback while a game runs)
package app.apexx.pointyclicky.play

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/** A game's sound (Twin's mapping: AVAudioSession `.playback` while something plays): the game
 *  takes the audio focus as a game (`USAGE_GAME`) while it runs, and gives it back when it ends.
 *  Losing it (a call, another app's music) pauses the game as the app going away does; getting
 *  it back resumes only what the loss paused. The UI's blips stay as they are (Sfx). */
object GameAudio {
    private var audio: AudioManager? = null
    private var request: AudioFocusRequest? = null
    /** The play screen's: pause (true) or resume (false) for the focus. */
    var onFocus: (lost: Boolean) -> Unit = {}

    fun start(context: Context) { audio = context.getSystemService(AudioManager::class.java) }

    fun playing(on: Boolean) {
        val a = audio ?: return
        if (on) {
            if (request != null) return
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { change ->
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onFocus(true)
                        AudioManager.AUDIOFOCUS_GAIN -> onFocus(false)
                    }
                }
                .build()
            request = r
            a.requestAudioFocus(r)
        } else {
            request?.let(a::abandonAudioFocusRequest)
            request = null
        }
    }
}
