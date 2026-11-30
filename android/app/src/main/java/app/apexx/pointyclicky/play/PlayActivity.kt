// Twin: PointyClickyApp.swift's Orientation and PlayHostController (the play screen's own controller)
package app.apexx.pointyclicky.play

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.apexx.pointyclicky.design.PixelGrid
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.LocalLibrary

/** The game in play, process-wide (Twin's mapping R2): the session and its engine outlive any
 *  Activity, which only lends them a surface. One game at a time. */
object PlayHost {
    var session: PlaySession? = null; private set
    private var onDismissed: () -> Unit = {}

    /** Opens the play screen over the shelf: its own Activity, landscape, no animation in or out
     *  (15 Nov 2026: "that would never have happened in the 90s"). */
    fun present(from: Activity, game: Game, slot: Int?, onDismissed: () -> Unit) {
        session = PlaySession(game, slot, Library.shared.copy(game), Library.shared.language(game), Library.shared.startLanguage(game))
        this.onDismissed = onDismissed
        from.startActivity(Intent(from, PlayActivity::class.java))
        noTransition(from, opening = true)
    }

    /** The play screen is done: the engine's session ends, the shelf is told. */
    fun dismiss(activity: Activity) {
        session?.engine?.end()
        session = null
        activity.finish()
        noTransition(activity, opening = false)
        onDismissed().also { onDismissed = {} }
    }

    fun noTransition(a: Activity, opening: Boolean) {
        if (Build.VERSION.SDK_INT >= 34) a.overrideActivityTransition(if (opening) Activity.OVERRIDE_TRANSITION_OPEN else Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") a.overridePendingTransition(0, 0)
    }
}

/** The play screen's Activity: landscape (the manifest's), never recreated under a running engine
 *  (configChanges covers turning, screen size, layout, keyboard and night mode), immersive (the
 *  system bars hidden, shown by a swipe), drawn into the display cutout's short edges. A process
 *  that Android ended while a game was open comes back without a session: this closes at once and
 *  the shelf has Continue (android/DECISIONS.md, PLAN.md risk 3). */
class PlayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = PlayHost.session ?: run { finish(); return }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent {
            PixelGrid {
                CompositionLocalProvider(LocalLibrary provides Library.shared) {
                    // The shelf is portrait only, so the phone is upright as the player taps Play:
                    // the logo swings as on iOS (no swing on a recreation, already turned).
                    PlayView(session, portraitHeld = savedInstanceState == null) { PlayHost.dismiss(this) }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Bars a swipe brought out go again once the game has the screen back.
        if (hasFocus) WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
    }
}
