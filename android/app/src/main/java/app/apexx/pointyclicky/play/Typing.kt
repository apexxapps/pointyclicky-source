// Twin: Typing.swift, PlayView+TypeSteps.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.services.AppLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

// Typing into a game (28 Nov 2026; docs/DESIGN.md, "Typing into a game"). Nothing in a
// game is a dead end: where one asks for a name, a code or a save title, the player types on OUR
// keyboard into OUR field (components/TypeBox), and Send passes the text on as key presses. The
// system keyboard never appears over a game. Here: the keys, the field, and how text reaches the engine.

/** A key of our keyboard (TypeBox draws them, Typist acts on them). */
sealed class TypeKey {
    /** A letter, a digit, the space, the apostrophe or the full stop: into our field. */
    data class Char(val c: kotlin.Char) : TypeKey()
    /** The cursor, within our field. Never sent to the game. */
    data object Left : TypeKey()
    data object Right : TypeKey()
    data object Backspace : TypeKey()
    data object Clear : TypeKey()
    data object Send : TypeKey()
}

/** Our own one-line field: what's typed and where the cursor is (`cursor`: how many characters
 *  sit before it). A value, as iOS's struct: each change is a new field. */
data class TypeField(val text: String = "", val cursor: Int = 0) {
    val beforeCursor: String get() = text.take(cursor)
    val afterCursor: String get() = text.drop(cursor)

    fun insert(c: Char): TypeField = if (text.length >= LIMIT) this else TypeField(beforeCursor + c + afterCursor, cursor + 1)
    fun backspace(): TypeField = if (cursor <= 0) this else TypeField(text.removeRange(cursor - 1, cursor), cursor - 1)
    fun left(): TypeField = copy(cursor = maxOf(0, cursor - 1))
    fun right(): TypeField = copy(cursor = minOf(text.length, cursor + 1))

    companion object {
        /** As many as the field shows on one line in the display face, and more than any of these
         *  games keeps of a save's name. */
        const val LIMIT = 32
    }
}

/** A key as the game hears it: ScummVM's Common::KeyCode and the character it types. */
data class GameKey(val code: Int, val ascii: Int) {
    companion object {
        val enter = GameKey(13, 13)
        val backspace = GameKey(8, 8)
        /** End: the cursor to the end of the game's own field, where it has one, so the
         *  backspaces that follow take the whole name (Clear). */
        val end = GameKey(279, 0)

        /** The key that types `c`: only what our keyboard has. A letter is the letter's key
         *  (ScummVM's codes are the lower-case letters') typing the capital the keyboard shows:
         *  every one of these games' fonts has capitals, not all have lower case, and what
         *  arrives is what the box showed. */
        fun of(c: Char, lowerCase: Boolean = Companion.lowerCase): GameKey? {
            val a = c.code
            return when (c) {
                in 'A'..'Z' -> GameKey(a + LOWER, if (lowerCase) a + LOWER else a)
                in '0'..'9', ' ', '\'', '.', '-' -> GameKey(a, a)
                else -> null
            }
        }
        /** From a capital letter to its lower-case one, in ASCII. */
        private const val LOWER = 32

        /** Dev: `-type-lower` sends lower-case letters, to see what a game does with them. */
        val lowerCase: Boolean get() = DevArgs.has("-type-lower")
        /** Dev: `-type-log` logs each key as it goes to the game ("type: key 13"), to prove what a shut box stopped. */
        val logged: Boolean get() = DevArgs.has("-type-log")

        /** A key is held this long, and this long passes before the next (milliseconds): a game
         *  reads its keyboard once a frame and keeps only the last key it saw, so a burst drops
         *  letters (SCUMM's frame is up to a tenth of a second). */
        val hold: Long get() = DevArgs.value("-type-hold")?.toLongOrNull() ?: 60
        val gap: Long get() = DevArgs.value("-type-gap")?.toLongOrNull() ?: 60
        /** Clear: as many backspaces as the longest name any of these games' own fields holds. */
        const val WIPE = 40
    }
}

/** One key pressed and let go, at the pace a game can follow. Straight to the game as a key (the
 *  event manager's own event, past ScummVM's key mapper), so no letter is ever taken for a game's
 *  shortcut. Not pressed at all once its job is cancelled (the type box shut: Typist.stop); a key
 *  already down is still let go (Swift's cancelled sleep returns and the next line runs; Kotlin's
 *  `delay` throws, so the letting go is a `finally`). */
suspend fun GameEngine.tap(key: GameKey) {
    currentCoroutineContext().ensureActive()
    if (GameKey.logged) AppLog.note("type", "key ${key.code}")
    key(key.code, key.ascii, true)
    try { delay(GameKey.hold) } finally { key(key.code, key.ascii, false) }
    delay(GameKey.gap)
}

/** The text as key presses, in order. */
suspend fun GameEngine.type(text: String) {
    for (c in text) GameKey.of(c)?.let { tap(it) }
}

/** Empties the game's own field (a save screen that fills in a name): to its end, then backspaces. */
suspend fun GameEngine.wipeField() {
    tap(GameKey.end)
    repeat(GameKey.WIPE) { tap(GameKey.backspace) }
}

/** The type box at work: our field, and the one queue everything bound for the game goes
 *  through, so a Clear's backspaces always land before the Send that follows it. Made when the
 *  box opens; when it shuts it is stopped (`stop`: nothing still on its way reaches the game) and
 *  dropped. */
class Typist(private val engine: GameEngine, private val shut: () -> Unit) {
    var field by mutableStateOf(TypeField()); private set
    /** Send is on its way to the game: the keys wait, the box shuts when it's all there. */
    var sending by mutableStateOf(false); private set
    private var last: Job? = null

    /** Its ✕ (and the dev steps' `close`): the box goes, nothing sent. Not while a Send is on its way
     *  (the box shuts itself when it's all there; the ✕ is off meanwhile). */
    fun close() {
        if (sending) return
        shut()
    }

    fun press(key: TypeKey) {
        if (sending) return
        when (key) {
            is TypeKey.Char -> field = field.insert(key.c)
            TypeKey.Left -> field = field.left()
            TypeKey.Right -> field = field.right()
            TypeKey.Backspace -> field = field.backspace()
            TypeKey.Clear -> {
                field = TypeField()
                queue { it.wipeField() }
            }
            TypeKey.Send -> {
                // An empty field sends just Enter.
                sending = true
                val text = field.text
                AppLog.typed(text)      // never in a problem report
                queue { engine ->
                    engine.type(text)
                    engine.tap(GameKey.enter)
                    shut()
                }
            }
        }
    }

    /** After whatever is still on its way to the game. */
    private fun queue(work: suspend (GameEngine) -> Unit) {
        val before = last; val engine = engine
        val job = AppWork.launch("type into the game") {
            before?.join()
            work(engine)
        }
        // Stopped (waiting its turn, or at work): what's before it stops too.
        job.invokeOnCompletion { if (it is CancellationException) before?.cancel() }
        last = job
    }

    /** The box is shut (its ✕, Back, a paused game, the app left the front, the game quit):
     *  whatever hasn't reached the game yet never does, a Send's closing Enter included. */
    fun stop() { last?.cancel() }

    /** Everything sent so far has reached the game (the dev steps wait on it). */
    suspend fun settled() { last?.join() }
}

// MARK: The type box, pressed without a finger (PlayView+TypeSteps.swift; DEBUG: DevArgs is empty in a release)
//
// `-type-steps "wait:20 open keys:CASTLE_GATE left:3 back:2 clear send close"`: the type box's own
// keys, pressed in order through the same Typist a finger drives, for proving what reaches a game
// (the game itself is steered to its save screen with `-mouse-steps`, ScummVMEngine). `wait:N`
// seconds; `open` (the tray's Type); `keys:TEXT` taps each key (`_` is Space); `left:N`, `right:N`,
// `back:N` the cursor's arrows and backspace; `clear`, `send` and `close` those keys, each waiting
// until all of it has reached the game. `-type-lower`, `-type-hold MS` and `-type-gap MS` (GameKey)
// change what is sent and how fast; `-type-log` logs each key as it goes.

/** `typist`: the play screen's box, if open; `open`: its tray's Type. */
suspend fun runTypeSteps(steps: String, typist: () -> Typist?, open: () -> Unit) {
    suspend fun tap(key: TypeKey, times: Int = 1) {
        repeat(times) { typist()?.press(key); delay(120) }
    }
    for (step in steps.split(" ").filter { it.isNotEmpty() }) {
        val parts = step.split(":", limit = 2); val arg = parts.getOrElse(1) { "" }
        when (parts[0]) {
            "wait" -> delay(((arg.toDoubleOrNull() ?: 1.0) * 1000).toLong())
            "open" -> open()
            "keys" -> for (c in arg) tap(TypeKey.Char(if (c == '_') ' ' else c))
            "left" -> tap(TypeKey.Left, arg.toIntOrNull() ?: 1)
            "right" -> tap(TypeKey.Right, arg.toIntOrNull() ?: 1)
            "back" -> tap(TypeKey.Backspace, arg.toIntOrNull() ?: 1)
            "clear", "send" -> {
                val box = typist()
                tap(if (parts[0] == "clear") TypeKey.Clear else TypeKey.Send)
                box?.settled()
            }
            "close" -> typist()?.close()
            else -> AppLog.note("type-steps", "unknown step $step")
        }
        AppLog.note("type-steps", "$step -> field \"${typist()?.field?.text ?: "(shut)"}\"")
    }
    AppLog.note("type-steps", "done")
}
