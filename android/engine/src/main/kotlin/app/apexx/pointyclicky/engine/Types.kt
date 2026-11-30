package app.apexx.pointyclicky.engine

import android.graphics.Bitmap
import android.graphics.Rect

// Twin: the types of ScummVMKit/bridge/PTScummVM.h.

enum class Button { LEFT, RIGHT }

/** Common::KeyCode values for sendKey (PTScummVMKey). */
object Key {
    const val ESCAPE = 27
    const val SPACE = 32
    const val PERIOD = 46
    const val F1 = 282          // F2 = 283 ... F5 = 286
    const val F5 = 286
    const val ASCII_F1 = 315    // Common::ASCII_F1; F5 = 319
}

/** grimControlState()'s bits (PTGrimState). */
object GrimState {
    const val COAT = 1
    const val HOLDING = 2
}

/** One saved game as the engine's MetaEngine describes it (PTSaveInfo). */
data class SaveInfo(
    val slot: Int,
    val name: String,
    val date: Long?,           // epoch millis, local time as the save records it; null if none
    val playTime: Double,      // seconds, 0 if unknown
    val thumbnail: Bitmap?,
    val isAutosave: Boolean,
)

/** One object (or actor) of the current room (PTGameObject). */
data class EngineObject(val id: Int, val name: String, val rect: Rect?, val state: Int, val isActor: Boolean)

/** What the running game knows about where the player is (PTGameState). */
class EngineState(
    val gameId: String,
    val room: Int,
    val roomName: String,
    val objects: List<EngineObject>,
    val inventory: List<String>,
    val inventoryIds: List<Int>,
    val recentText: List<String>,
    val sentence: String,
    val verbs: List<String>,
    val inCutscene: Boolean,
    val vars: Map<String, Int>,
    // captureFullState only (null otherwise): the same frame as the rest.
    val rawVars: List<Int>?,
    val bits: ByteArray?,
    val objectStates: ByteArray?,
    val owners: ByteArray?,
    val stringBytes: ByteArray?,
)
