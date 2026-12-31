package app.apexx.pointyclicky.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The JNI shell's Kotlin side (src/main/cpp/pt_jni.cpp): the calls into pt::Host and
 * the callbacks it makes. Only PTScummVM uses it. Every `token` call completes once,
 * on the main thread, through complete().
 */
internal object Native {
    private val main = Handler(Looper.getMainLooper())
    private val nextToken = AtomicLong(1)
    private val waiting = ConcurrentHashMap<Long, (Any?) -> Unit>()

    init { System.loadLibrary("scummvm") }

    fun <T> token(done: (T) -> Unit): Long {
        val t = nextToken.getAndIncrement()
        @Suppress("UNCHECKED_CAST")
        waiting[t] = { v -> done(v as T) }
        return t
    }

    // MARK: Into the core
    @JvmStatic external fun nativeInit(root: String)
    @JvmStatic external fun runMain(ptr: Long)
    @JvmStatic external fun runIdle(ptr: Long)
    @JvmStatic external fun startGame(gameId: String, data: String, saves: String, loadSlot: Int, token: Long)
    @JvmStatic external fun sessionEnded(code: Int)
    @JvmStatic external fun setNextStart(extraArgs: Array<String>, extraSettings: Array<String>, mt32Path: String, bootSaveFile: String)
    @JvmStatic external fun setBookValues(kv: Array<String>)
    @JvmStatic external fun setMuteWhenUp(on: Boolean)
    @JvmStatic external fun isRunning(): Boolean
    @JvmStatic external fun isPaused(): Boolean
    @JvmStatic external fun isBroken(): Boolean
    @JvmStatic external fun sessionDescription(): String
    @JvmStatic external fun flagsInVariables(gameId: String, version: Int, platform: String): Boolean
    @JvmStatic external fun supportsSaves(): Boolean
    @JvmStatic external fun supportsState(): Boolean
    @JvmStatic external fun featuresKnown(): Boolean
    @JvmStatic external fun maximumSaveSlot(): Int
    @JvmStatic external fun lastEngineMessage(): ByteArray?
    @JvmStatic external fun speechPlaying(): Boolean
    @JvmStatic external fun musicPlaying(): Boolean
    @JvmStatic external fun mixerStatus(): String
    @JvmStatic external fun key(keycode: Int, ascii: Int, down: Boolean, modifiers: Int)
    @JvmStatic external fun releaseAllKeys()
    @JvmStatic external fun sendKey(keycode: Int, ascii: Int)
    @JvmStatic external fun setGameAsked(on: Boolean)
    @JvmStatic external fun pause(paused: Boolean)
    @JvmStatic external fun setSubtitles(on: Boolean)
    @JvmStatic external fun setVolumes(music: Int, speech: Int, effects: Int)
    @JvmStatic external fun setCursorHidden(hidden: Boolean)
    @JvmStatic external fun logGameMouse(x: Int, y: Int)
    @JvmStatic external fun windowPoint(x: Int, y: Int, nativeW: Int, nativeH: Int): Long
    @JvmStatic external fun quit()
    @JvmStatic external fun listSaves(token: Long)
    @JvmStatic external fun listSavesForGame(gameId: String, savePath: String, token: Long)
    @JvmStatic external fun detectGamesIn(folders: Array<String>, token: Long)
    @JvmStatic external fun canSaveNow(token: Long)
    @JvmStatic external fun canLoadNow(token: Long)
    @JvmStatic external fun saveToSlot(slot: Int, name: String, token: Long)
    @JvmStatic external fun saveToSlotPictured(slot: Int, name: String, token: Long)
    @JvmStatic external fun quicksaveToSlot(slot: Int, name: String, token: Long)
    @JvmStatic external fun loadSlot(slot: Int, force: Boolean, token: Long)
    @JvmStatic external fun captureState(full: Boolean, stringNumber: Int, token: Long)
    @JvmStatic external fun captureSentence(token: Long)
    @JvmStatic external fun currentRoom(token: Long)
    @JvmStatic external fun touchState(token: Long)
    @JvmStatic external fun skipLine()
    @JvmStatic external fun captureScreenshot(token: Long)
    @JvmStatic external fun act(verb: Int, a: Int, b: Int)
    @JvmStatic external fun pressVerb(verb: Int)
    @JvmStatic external fun gotoRoom(room: Int)
    @JvmStatic external fun sentencesPending(token: Long)
    @JvmStatic external fun captureString(number: Int, token: Long)
    @JvmStatic external fun captureActors(token: Long)
    @JvmStatic external fun captureRawVars(token: Long)
    @JvmStatic external fun dumpObjectTable(token: Long)
    @JvmStatic external fun setVar(v: Int, value: Int)
    @JvmStatic external fun setBit(bit: Int, value: Int)
    @JvmStatic external fun setObjectState(obj: Int, state: Int)
    @JvmStatic external fun setObjectOwner(obj: Int, owner: Int)
    @JvmStatic external fun giveObject(obj: Int, room: Int)
    // The cast (pt_cast.h; PTScummVM's cast*)
    @JvmStatic external fun castStart(mutePhone: Boolean)
    @JvmStatic external fun castStop()
    @JvmStatic external fun castTick()
    @JvmStatic external fun castNoteInput(x: Int, y: Int)
    @JvmStatic external fun castNext(ms: Int): ByteArray?
    @JvmStatic external fun castCounters(): LongArray

    // MARK: Out of the core (any thread unless said)
    @JvmStatic fun postMain(ptr: Long, delayMs: Int) {
        if (delayMs <= 0) main.post { runMain(ptr) } else main.postDelayed({ runMain(ptr) }, delayMs.toLong())
    }

    @JvmStatic fun postIdle(ptr: Long) = EngineHost.idle(ptr)
    @JvmStatic fun launch(args: Array<String>) = EngineHost.launch(args)
    @JvmStatic fun quitEvent() = EngineHost.quitEvent()
    @JvmStatic fun suspend(paused: Boolean) = EngineHost.suspend(paused)
    /** Any thread: a line the bridge or the core wrote (pt_jni.cpp's Platform::log), to the app's
     *  log keeper (PTScummVM.logSink) once it is set, else to logcat alone. */
    @JvmStatic fun log(line: ByteArray) {
        PTScummVM.log(utf8(line))
    }
    /** Main thread: the game's own Save (true) or Restore (false) button (PTScummVM.gameAskedHandler). */
    @JvmStatic fun gameAsked(save: Boolean) { PTScummVM.gameAskedHandler?.invoke(save) }

    /** Main thread. */
    @JvmStatic fun complete(token: Long, value: Any?) {
        waiting.remove(token)?.invoke(value)
    }

    @JvmStatic fun makeSave(slot: Int, name: ByteArray, year: Int, month: Int, day: Int, hour: Int, minute: Int,
                            playTime: Double, thumb: ByteArray?, w: Int, h: Int, auto: Boolean): Any {
        val date = if (year == 0) null else Calendar.getInstance().apply {
            clear(); set(year, month - 1, day, hour, minute)
        }.timeInMillis
        return SaveInfo(slot, utf8(name), date, playTime, thumb?.let { bitmap(it, w, h) }, auto)
    }

    @JvmStatic fun makeState(gameId: ByteArray, room: Int, roomName: ByteArray, ids: IntArray, names: Array<ByteArray>,
                             rects: IntArray, states: IntArray, actors: IntArray, inventory: Array<ByteArray>, inventoryIds: IntArray,
                             recentText: Array<ByteArray>, sentence: ByteArray, verbs: Array<ByteArray>, inCutscene: Boolean,
                             varNames: Array<ByteArray>, varValues: IntArray, rawVars: IntArray?, bits: ByteArray?,
                             objectStates: ByteArray?, owners: ByteArray?, stringBytes: ByteArray?): Any {
        val objects = ids.indices.map { i ->
            val r = i * 5
            EngineObject(ids[i], game(names[i]),
                if (rects[r] == 1) Rect(rects[r + 1], rects[r + 2], rects[r + 1] + rects[r + 3], rects[r + 2] + rects[r + 4]) else null,
                states[i], actors[i] == 1)
        }
        return EngineState(game(gameId), room, game(roomName), objects, inventory.map(::game), inventoryIds.toList(),
            recentText.map(::game), game(sentence), verbs.map(::game), inCutscene,
            varNames.indices.associate { game(varNames[it]) to varValues[it] },
            rawVars?.toList(), bits, objectStates, owners, stringBytes)
    }

    @JvmStatic fun makeImage(rgba: ByteArray, w: Int, h: Int): Any = bitmap(rgba, w, h)

    /** Per folder: key, value, key, value ..., each game closed by an empty pair. */
    @JvmStatic fun makeDetected(flat: Array<ByteArray>): Any {
        val games = mutableListOf<Map<String, String>>()
        var game = mutableMapOf<String, String>()
        var i = 0
        while (i + 1 < flat.size) {
            val k = detection(flat[i]); val v = detection(flat[i + 1])
            if (k.isEmpty()) { games += game; game = mutableMapOf() } else game[k] = v
            i += 2
        }
        return games
    }

    private fun bitmap(rgba: ByteArray, w: Int, h: Int): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(ByteBuffer.wrap(rgba)) }

    /** Engine strings are the game's own 8-bit text (DOS code page); Latin-1 never fails (PTScummVM.mm). */
    fun game(b: ByteArray) = String(b, Charsets.ISO_8859_1)
    private fun utf8(b: ByteArray) = String(b, Charsets.UTF_8)

    /** A detection string: UTF-8, else Latin-1 (PTScummVM.mm's detectionString). */
    private fun detection(b: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) {
        String(b, Charsets.ISO_8859_1)
    }
}
