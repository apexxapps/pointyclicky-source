// Twin: the bundle (Bundle.main): the iOS app's Resources, the Android app's assets
// (app/build.gradle.kts syncs PointyClicky/Resources' Art, Fonts, Sounds, Themes and Games in).
package app.apexx.pointyclicky.services

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** The app's own files (art, fonts, sounds, themes, readmes), read by name. */
object Assets {
    lateinit var context: Context; private set
    fun start(context: Context) { this.context = context.applicationContext }

    fun text(path: String): String? =
        runCatching { context.assets.open(path).use { it.readBytes().decodeToString() } }.getOrNull()

    /** A picture at its own pixels (never scaled to the screen's density: one image pixel is
     *  one UI pixel, and the grid scales it). */
    fun bitmap(path: String): Bitmap? = runCatching {
        context.assets.open(path).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) }
    }.getOrNull()

    fun exists(path: String): Boolean = runCatching { context.assets.open(path).close(); true }.getOrDefault(false)
}
