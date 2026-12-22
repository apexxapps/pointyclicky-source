package app.apexx.pointyclicky.engine

import android.content.Context
import android.content.res.AssetManager
import android.media.midi.MidiDevice
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceHolder
import org.scummvm.scummvm.SAFFSTree
import org.scummvm.scummvm.ScummVM
import org.scummvm.scummvm.TextToSpeechManager
import java.util.concurrent.LinkedBlockingQueue

/**
 * The engine thread: ScummVM's own Java side (org.scummvm.scummvm.ScummVM), hosted
 * (android_ScummVM.java.patch): one thread for the life of the process, serving one
 * game session after another and, between them, the core's idle work (save listings,
 * detection), as iOS's serial engine queue does. It outlives every Activity (Twin R2):
 * a play screen only lends it a surface (GameSurfaceView).
 */
internal object EngineHost {
    private sealed interface Work
    private class Session(val args: Array<String>) : Work
    private class Idle(val ptr: Long) : Work

    private val queue = LinkedBlockingQueue<Work>()
    private val main = Handler(Looper.getMainLooper())
    private var thread: EngineThread? = null
    private lateinit var context: Context
    private var pendingLaunch: Array<String>? = null   // main thread: a start waiting for a surface
    var surfaceReady = false                           // main thread
        private set
    var surfaceWidth = 0; private set
    var surfaceHeight = 0; private set

    fun init(context: Context) { this.context = context.applicationContext }

    private fun started(): EngineThread {
        thread?.let { return it }
        val t = EngineThread(context.assets, context)
        thread = t
        Thread(t, "ScummVM").start()
        return t
    }

    fun idle(ptr: Long) { started(); queue.put(Idle(ptr)) }

    /** Main thread (pt::Host's launch): the session starts once a play screen has a surface. */
    fun launch(args: Array<String>) {
        started()
        if (surfaceReady) queue.put(Session(args)) else pendingLaunch = args
    }

    fun quitEvent() { thread?.pushEvent(JE_QUIT, 0, 0, 0, 0, 0, 0) }
    /** Engine thread only (pt_jni.cpp, suspendWhileAsked): it runs the engine's own pause and resume code. */
    fun suspend(paused: Boolean) { thread?.setPause(paused) }

    fun pointer(x: Int, y: Int) { thread?.pushEvent(JE_MOUSE_MOVE, x, y, 0, 0, 0, 0) }
    fun button(right: Boolean, down: Boolean, x: Int, y: Int) {
        val type = if (right) (if (down) JE_RMB_DOWN else JE_RMB_UP) else (if (down) JE_LMB_DOWN else JE_LMB_UP)
        thread?.pushEvent(type, x, y, 0, 0, 0, 0)
    }

    /** A play screen's surface: handed to ScummVM before our own callback sees it. */
    fun attach(holder: SurfaceHolder) { current = holder; started().attachHolder(holder) }
    private var current: SurfaceHolder? = null

    fun surfaceChanged(width: Int, height: Int) {
        surfaceReady = width > 0 && height > 0
        surfaceWidth = width; surfaceHeight = height
        val args = pendingLaunch
        if (surfaceReady && args != null) { pendingLaunch = null; queue.put(Session(args)) }
    }

    /** Only the current play screen's going counts (the last one may say so after the next arrived). */
    fun surfaceGone(holder: SurfaceHolder) { if (holder === current) surfaceReady = false }

    /** Engine thread (EngineThread.waitForSession). */
    fun next(): Array<String> {
        while (true) {
            when (val w = queue.take()) {
                is Idle -> Native.runIdle(w.ptr)
                is Session -> return w.args
            }
        }
    }

    fun ended(code: Int) { main.post { Native.sessionEnded(code) } }

    /** Main thread: where the engine thread is, for the log when a session doesn't answer
     *  (waiting for a session, in one, or in idle work), and what waits for it. */
    fun describe(): String {
        val t = thread?.let { _ -> Thread.getAllStackTraces().keys.firstOrNull { it.name == "ScummVM" } }
        // Our frames and ScummVM's (a native call shows as its Java method: main, runIdle), not the JDK's own.
        val where = t?.stackTrace?.filterNot { f -> listOf("java.", "jdk.", "sun.", "dalvik.").any { f.className.startsWith(it) } }
            ?.take(4)?.joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "not started"
        return "engine thread ${t?.state ?: "-"} at $where; queued ${queue.size}, waiting for a surface ${pendingLaunch != null}, surface ready $surfaceReady"
    }

    // events.cpp's JE_* (backends/platform/android)
    private const val JE_LMB_DOWN = 9
    private const val JE_LMB_UP = 10
    private const val JE_RMB_DOWN = 11
    private const val JE_RMB_UP = 12
    private const val JE_MOUSE_MOVE = 13
    private const val JE_QUIT = 0x1000
}

/** ScummVM.java, hosted: no launcher, no on-screen controls, no keyboard, no OSD. */
internal class EngineThread(assets: AssetManager, private val context: Context) :
    ScummVM(assets, null, { code -> Log.i("PointyClicky", "engine thread ended ($code)") }) {

    override fun hosted() = true
    override fun waitForSession(): Array<String> = EngineHost.next()
    override fun sessionEnded(code: Int) = EngineHost.ended(code)

    override fun getDPI(values: FloatArray) {
        val m = context.resources.displayMetrics
        values[0] = m.xdpi; values[1] = m.ydpi; values[2] = m.density
    }
    override fun displayMessageOnOSD(msg: String) { Log.i("PointyClicky", "engine OSD (not shown): $msg") }
    override fun openUrl(url: String) {}
    override fun hasTextInClipboard() = false
    override fun getTextFromClipboard() = ""
    override fun setTextInClipboard(text: String) = false
    override fun isConnectionLimited() = false
    override fun setWindowCaption(caption: String) {}
    override fun showVirtualKeyboard(enable: Boolean) {}
    override fun showOnScreenControls(enableMask: Int) {}
    private var touchMode = 0
    override fun setTouchMode(touchMode: Int) { this.touchMode = touchMode }
    override fun getTouchMode() = touchMode
    override fun setOrientation(orientation: Int) {}
    override fun getScummVMBasePath(): String = PTScummVM.filesRoot ?: context.filesDir.path
    override fun getScummVMConfigPath(): String = "${getScummVMBasePath()}/scummvm.ini"
    override fun getScummVMLogPath(): String = "${getScummVMBasePath()}/scummvm.log"
    override fun setCurrentGame(target: String) {}
    override fun notifyHTTPService(localPort: Int, minimal: Boolean) {}
    override fun getTTSManager(): TextToSpeechManager? = null
    override fun getMIDIDevices(): Array<String> = emptyArray()
    override fun openMIDIDevice(device: Int, portId: IntArray): MidiDevice? = null
    override fun getSysArchives(): Array<String> = arrayOf(EngineData.folder(context).path)
    override fun getAllStorageLocations(): Array<String> = emptyArray()
    override fun getNewSAFTree(write: Boolean, initialURI: String, prompt: String): SAFFSTree? = null
    override fun getSAFTrees(): Array<SAFFSTree> = emptyArray()
    override fun findSAFTree(name: String): SAFFSTree? = null
    override fun exportBackup(prompt: String) = 0
    override fun importBackup(prompt: String, path: String) = 0
}
