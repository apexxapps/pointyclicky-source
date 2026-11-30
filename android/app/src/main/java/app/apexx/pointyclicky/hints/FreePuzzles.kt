// Twin: FreePuzzles.swift (the contract: android/SERVER.md §4)
package app.apexx.pointyclicky.hints

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.services.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** NudgeAI's free puzzles (29 Nov 2026, from 1.5.0): without PointyClicky+ or the game's
 *  Hint Pass, three puzzles in each game, for good. Nothing comes back with time. A puzzle is one
 *  walkthrough step: its Nudge, Hint and Just Tell Me count once, and asking again about one
 *  already counted is free, always.
 *
 *  The server keeps the count (per device, under `Ledger.id`, so a reinstall goes on where it
 *  was); this is the phone's copy of what it last said, so the sheet can show what's left in this
 *  game and, once the three are used, the offer without asking. See docs/GAME-PASS.md. (Before
 *  1.5.0 it was three a week: FreeWeek, whose saved copy is dropped here.) The copy stays on this
 *  phone (`device.xml`: the count it mirrors is this device's, DECISIONS.md). */
object FreePuzzles {
    /** One game's count: how many are left there, and the puzzles counted (step ids). */
    data class Count(val left: Int, val counted: Set<String>)

    /** Free puzzles in each game, until the server says otherwise. */
    var of by mutableStateOf(3); private set
    /** What the server last said of each game asked about. */
    private var games by mutableStateOf<Map<String, Count>>(emptyMap())

    private const val STORE = "freePuzzles"

    /** Dev: `-free-left N` shows every game as if the server had said N were left there (0: the offer). */
    private val pretend: Int? get() = DevArgs.value("-free-left")?.toIntOrNull()

    private var loaded = false
    /** Read once, when first asked (the launch's extras arrive after the process starts). */
    private fun load() {
        if (loaded) return
        loaded = true
        Prefs.remove("freeWeek")     // the week's copy (before 1.5.0): every game starts at three, clean
        Prefs.string(STORE)?.let { runCatching { read(JSONObject(it)) } }
        // Dev: a pretended count, or another phone's ledger (`-ledger`), starts from what the server says, not from this install's copy.
        if (pretend != null || DevArgs.value("-ledger") != null) games = emptyMap()
    }

    private fun read(o: JSONObject) {
        of = o.optInt("of", 3)
        val g = o.optJSONObject("games") ?: return
        games = g.keys().asSequence().associateWith { id ->
            val c = g.getJSONObject(id); val a = c.optJSONArray("counted")
            Count(c.optInt("left", of), a?.let { (0 until it.length()).map(it::getString).toSet() } ?: emptySet())
        }
    }

    /** Free puzzles left in this game (all of them, for a game never asked about). */
    fun left(game: String): Int {
        load()
        val known = games[game]
        if (known == null) pretend?.let { return it }
        return known?.left ?: of
    }

    /** No free puzzle left in this game for this step (it isn't one already counted). */
    fun spent(game: String, step: String): Boolean = left(game) == 0 && !isCounted(game, step)

    fun isCounted(game: String, step: String): Boolean { load(); return games[game]?.counted?.contains(step) ?: false }

    /** The server answered from this game's free puzzles. */
    fun heard(game: String, left: Int, of: Int, step: String) {
        load()
        this.of = of
        games = games + (game to Count(left, (games[game]?.counted ?: emptySet()) + step))
        save()
    }

    /** The server said this game's free puzzles are used up. */
    fun usedUp(game: String, of: Int?) {
        load()
        this.of = of ?: this.of
        games = games + (game to Count(0, games[game]?.counted ?: emptySet()))
        save()
    }

    private fun save() {
        val g = JSONObject()
        for ((id, c) in games) g.put(id, JSONObject().put("left", c.left).put("counted", JSONArray(c.counted.sorted())))
        Prefs.set(STORE, JSONObject().put("of", of).put("games", g).toString())
    }

    /** The tests': forget what was read, so the next ask reads the prefs given. */
    internal fun forget() { loaded = false; games = emptyMap(); of = 3 }
}

/** This phone's name for its free count on the server: where the iPhone keeps a random number in
 *  its Keychain (which deleting the app doesn't reach), Android has `ANDROID_ID`, a number it gives
 *  each app (by signing key) per device and user, which survives a reinstall and changes only on a
 *  factory reset. The number itself never leaves the phone: the name is a hash of it
 *  (android/SERVER.md §4). It says nothing about the player, never moves to another phone, and is
 *  sent inside the body the Keystore key signs; the server keeps only a hash of it
 *  (docs/GAME-PASS.md, "Where the free count lives"). */
object Ledger {
    private var context: Context? = null
    fun start(context: Context) { this.context = context.applicationContext }

    /** Null only when Android gives no number (the server then counts on the registered key, as the free week was). */
    @delegate:SuppressLint("HardwareIds")   // not an id of ours: hashed, and it names a count, not a person (DECISIONS.md, 29 Nov 2026)
    val id: String? by lazy {
        DevArgs.value("-ledger")?.let { return@lazy it }   // dev: another phone's count, or the same one after a "reinstall"
        val number = context?.let { Settings.Secure.getString(it.contentResolver, Settings.Secure.ANDROID_ID) }
        number?.takeIf { it.isNotEmpty() }?.let(::name)
    }

    /** Lowercase hex of SHA-256 over `pc-ledger-1:` and the number. */
    fun name(number: String): String =
        MessageDigest.getInstance("SHA-256").digest("pc-ledger-1:$number".toByteArray()).joinToString("") { "%02x".format(it) }
}
