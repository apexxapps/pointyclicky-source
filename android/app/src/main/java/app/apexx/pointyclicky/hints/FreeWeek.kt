// Twin: FreeWeek.swift
package app.apexx.pointyclicky.hints

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.services.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.TimeZone

/** NudgeAI's free week (11 Nov 2026): without PointyClicky+, three puzzles a week, Sunday
 *  to Sunday in this phone's time zone. A puzzle is one walkthrough step: its Nudge, Hint and Just
 *  Tell Me count once. The server keeps the count (per registered key: Android has no DeviceCheck
 *  twin, DECISIONS.md); this is the phone's copy of what it last said. */
object FreeWeek {
    /** What the server last said: puzzles left this week (null: not asked yet this week). */
    var left by mutableStateOf<Int?>(null); private set
    var of by mutableStateOf(3); private set
    var resets: Instant? = null; private set
    /** The puzzles answered this week ("game/step"): free to ask again. */
    var counted by mutableStateOf<Set<String>>(emptySet()); private set

    private const val STORE = "freeWeek"

    init { load() }

    private fun load() {
        Prefs.string(STORE)?.let { runCatching {
            val o = JSONObject(it)
            left = if (o.isNull("left") || !o.has("left")) null else o.getInt("left")
            of = o.optInt("of", 3)
            resets = o.optString("resets").takeIf { s -> s.isNotEmpty() }?.let(Instant::parse)
            counted = o.optJSONArray("counted")?.let { a -> (0 until a.length()).map(a::getString).toSet() } ?: emptySet()
        } }
        // Dev: `-free-left N` shows the sheet as if the server had said N were left (0: the offer).
        DevArgs.value("-free-left")?.toIntOrNull()?.let { left = it; counted = emptySet(); resets = nextSunday() }
        turnOver()
    }

    fun key(game: String, step: String) = "$game/$step"

    /** No free puzzle left this week for this one (it isn't one already counted). */
    fun spent(puzzle: String): Boolean { turnOver(); return left == 0 && puzzle !in counted }

    fun isCounted(puzzle: String): Boolean { turnOver(); return puzzle in counted }

    /** What's left, as last heard (read by the sheet). */
    fun current(): Int? = left

    /** The server answered from the free week. */
    fun heard(left: Int, of: Int, resets: Instant?, puzzle: String) {
        this.left = left; this.of = of; this.resets = resets ?: this.resets
        counted = counted + puzzle
        save()
    }

    /** The server said the week's puzzles are used up. */
    fun usedUp(of: Int?, resets: Instant?) {
        left = 0; this.of = of ?: this.of; this.resets = resets ?: this.resets ?: nextSunday()
        save()
    }

    /** Sunday came: forget last week's count (the server starts a new one). */
    private fun turnOver() {
        val r = resets ?: return
        if (r.isAfter(Instant.now())) return
        left = null; counted = emptySet(); resets = null
        save()
    }

    private fun save() {
        val o = JSONObject().put("of", of).put("counted", JSONArray(counted.toList()))
        left?.let { o.put("left", it) }
        resets?.let { o.put("resets", it.toString()) }
        Prefs.set(STORE, o.toString())
    }

    /** The next Sunday 00:00 here (only a guess for when the server hasn't said). */
    fun nextSunday(after: Instant = Instant.now()): Instant {
        val now = ZonedDateTime.ofInstant(after, ZoneId.systemDefault())
        return now.toLocalDate().with(TemporalAdjusters.next(DayOfWeek.SUNDAY)).atStartOfDay(now.zone).toInstant()
    }

    /** The phone's offset from UTC in minutes, sent so the server knows when this phone's Sunday starts. */
    val offsetMinutes: Int get() = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
}
