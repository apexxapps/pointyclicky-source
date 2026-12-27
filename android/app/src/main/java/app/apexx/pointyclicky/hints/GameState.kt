// Twin: GameState.swift
package app.apexx.pointyclicky.hints

/** What the engine can tell us about the player's situation, read on demand. The hint matcher
 *  needs `room` and `inventory`; everything else sharpens it. */
data class GameState(
    val room: Int = -1,
    val roomName: String = "",
    val objects: List<Object> = emptyList(),
    val inventory: List<String> = emptyList(),
    val inventoryIds: List<Int> = emptyList(),   // the same items by the game's own object number
    val recentText: List<String> = emptyList(),
    val sentence: String = "",
    val inCutscene: Boolean = false,
    val vars: Map<String, Int> = emptyMap(),
    val raw: List<Int> = emptyList(),            // every script variable by number, when the engine gives them
    val bits: ByteArray = ByteArray(0),          // every bit variable (the game's on/off flags), 0 or 1
    val objectStates: ByteArray = ByteArray(0),  // every object's state, by object number
    val owners: ByteArray = ByteArray(0),        // every object's owner, by object number
    val awards: ByteArray = ByteArray(0),        // Atlantis's Indy Quotient awards (string 30)
) {
    /** `rect` in game pixels; null if unknown. */
    data class Object(val id: Int, val name: String, val rect: android.graphics.RectF?, val state: Int)

    /** What a Book's `done_when.vars` or a path's `detect` can name: a named engine variable
     *  ("egoRoom"), a numbered one ("v213"), a variable's bits ("v106&8192": 1 when any of the mask's
     *  bits is set, 0 when none, as the game's own `Var[106] & 8192` tests it; apps after 1.9.1), a
     *  flag ("b513", where the reader puts the running edition's flags, `bits`), an object's state
     *  ("o810") or an object's owner ("w812"). A key the reader filled by name comes first. */
    fun value(key: String): Int? {
        vars[key]?.let { return it }
        val amp = key.indexOf('&')
        if (key.startsWith('v') && amp > 1) {
            val n = key.substring(1, amp).toIntOrNull()
            val mask = key.substring(amp + 1).toIntOrNull()
            if (n != null && mask != null) return raw.getOrNull(n)?.let { if (it and mask != 0) 1 else 0 }
        }
        val first = key.firstOrNull() ?: return null
        val n = key.drop(1).toIntOrNull() ?: return vars[key]
        return when (first) {
            'v' -> raw.getOrNull(n)
            'b' -> bits.getOrNull(n)?.toUByte()?.toInt()
            'o' -> objectStates.getOrNull(n)?.toUByte()?.toInt()
            'w' -> owners.getOrNull(n)?.toUByte()?.toInt()
            'q' -> awards.getOrNull(n)?.toUByte()?.toInt()
            else -> vars[key]
        }
    }

    /** Whether the player carries an item, by the game's own name: exact, or as whole words
     *  ("map" in "map piece"), never inside a word ("rat" is not in "pirate hat"). */
    fun has(item: String): Boolean {
        val n = item.lowercase().trim(' ')
        if (n.isEmpty()) return false
        val pattern = Regex("(^|[^a-z0-9])" + Regex.escape(n) + "($|[^a-z0-9])")
        return inventory.any { name -> val l = name.lowercase(); l == n || pattern.containsMatchIn(l) }
    }

    override fun equals(other: Any?): Boolean = other is GameState && room == other.room && roomName == other.roomName &&
        objects == other.objects && inventory == other.inventory && inventoryIds == other.inventoryIds &&
        recentText == other.recentText && sentence == other.sentence && inCutscene == other.inCutscene && vars == other.vars &&
        raw == other.raw && bits.contentEquals(other.bits) &&
        objectStates.contentEquals(other.objectStates) && owners.contentEquals(other.owners) && awards.contentEquals(other.awards)

    override fun hashCode(): Int = room * 31 + inventory.hashCode()
}
