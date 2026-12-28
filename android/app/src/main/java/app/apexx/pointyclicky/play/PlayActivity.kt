// Twin: PointyClickyApp.swift's Orientation and PlayHostController (the play screen's own controller)
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.services.AppLog
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import app.apexx.pointyclicky.services.Sfx
import android.view.KeyEvent
import android.view.MotionEvent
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
import java.lang.ref.WeakReference

/** The game in play, process-wide (Twin's mapping R2): the session and its engine outlive any
 *  Activity, which only lends them a surface. One game at a time. */
object PlayHost {
    var session: PlaySession? = null; private set
    private var onDismissed: (again: Boolean) -> Unit = {}
    /** The play screen showing `session`, while it lives. */
    private var screen: WeakReference<Activity>? = null

    /** Opens the play screen over the shelf: its own Activity, landscape, no animation in or out
     *  (15 Nov 2026: "that would never have happened in the 90s"). One play screen at a
     *  time: one still open behind this shelf (the app opened over it again) goes first, its
     *  session ended, so two screens never steer one engine (the studio's Pixel, 1 Dec 2026). */
    fun present(from: Activity, game: Game, slot: Int?, onDismissed: (again: Boolean) -> Unit) {
        session?.let { old ->
            AppLog.note("play", "a play screen was left open behind the shelf (${old.game.id}); ending it first")
            old.engine.end()
            screen?.get()?.finish()
        }
        session = PlaySession(game, slot, Library.shared.copy(game), Library.shared.language(game), Library.shared.startLanguage(game))
        this.onDismissed = onDismissed
        from.startActivity(Intent(from, PlayActivity::class.java))
        noTransition(from, opening = true)
    }

    /** The play screen for `session` is showing. `onDismissed` hears whether Rewind's very beginning
     *  was confirmed there (PlaySession.startAgain): the game is then started again from the top. */
    fun shown(activity: Activity, session: PlaySession) { if (session === this.session) screen = WeakReference(activity) }

    /** The play screen is done: the engine's session ends, the shelf is told. A screen whose session
     *  is no longer the one in play (ended by a later present) only closes. */
    fun dismiss(activity: Activity, session: PlaySession) {
        if (session === this.session) {
            app.apexx.pointyclicky.services.LastSession.left()   // a clean leave: the next launch says nothing of it (Diagnostics)
            app.apexx.pointyclicky.services.CrashCatch.left()    // and no load is under way (CrashCatch)
            session.engine.end()
            this.session = null
            screen = null
            onDismissed(session.startAgain).also { onDismissed = {} }
        }
        activity.finish()
        noTransition(activity, opening = false)
    }

    /** The game in play, brought back to the front (the app opened again from the launcher or a
     *  notification while a game was open: the player returns to it, as on iPhone). False when none. */
    fun returnTo(from: Activity): Boolean {
        val playing = screen?.get()?.takeIf { session != null && !it.isFinishing } ?: return false
        from.startActivity(Intent(from, playing::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        return true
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
    /** A mouse or trackpad of the player's own (PointerSurface). */
    private var mouse: PlayMouse? = null

    /** Whose touch it is, said before the screen hears it. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { mouse?.hears(ev); return super.dispatchTouchEvent(ev) }
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean { mouse?.hears(ev); return super.dispatchGenericMotionEvent(ev) }
    /** Some phones send a mouse's right button as Back: over the picture it's the game's (PlayMouse.back). */
    // androidx's ComponentActivity marks its own dispatchKeyEvent override @RestrictTo (its library group),
    // yet it's Activity's public API, overridden here as every Activity may.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = mouse?.back(event) == true || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.volumeKeys(this)
        val session = PlayHost.session ?: run { finish(); return }
        PlayHost.shown(this, session)
        val mouse = PlayMouse(session.engine, ScummVMEngine.tapHold(session.game.id)).also { this.mouse = it }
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
                    PlayView(session, mouse, portraitHeld = savedInstanceState == null) { PlayHost.dismiss(this, session) }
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
