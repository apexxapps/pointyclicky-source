package app.apexx.pointyclicky.engine

import android.content.Context
import java.io.File

/**
 * The engine's data (ScummVMKit/data, the APK's assets under scummvm/) unpacked into
 * the app's storage once per app version, as ScummVM's own Android app does: its
 * asset reader is slow for big files, and ScummVM looks for the 3D engines' shaders in
 * a `shaders/` folder (on iOS: the bundle root). Never the player's data: it sits
 * beside filesRoot, not in it.
 */
internal object EngineData {
    @Volatile private var ready: File? = null

    @Synchronized
    fun folder(context: Context): File {
        ready?.let { return it }
        val dir = File(context.noBackupFilesDir, "engine-data")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val stamp = File(dir, ".version")
        if (!stamp.exists() || stamp.readText() != version) {
            dir.deleteRecursively()
            File(dir, "shaders").mkdirs()
            val assets = context.assets
            for (name in assets.list("scummvm").orEmpty()) {
                val shader = name.endsWith(".vertex") || name.endsWith(".fragment")
                val out = if (shader) File(dir, "shaders/$name") else File(dir, name)
                assets.open("scummvm/$name").use { input -> out.outputStream().use { input.copyTo(it) } }
            }
            stamp.writeText(version)
        }
        ready = dir
        return dir
    }
}
