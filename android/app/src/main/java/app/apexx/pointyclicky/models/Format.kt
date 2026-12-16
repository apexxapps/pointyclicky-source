// Twin: Format.swift, Stopwatch.swift
package app.apexx.pointyclicky.models

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

/** How times, dates and sizes are written, everywhere in the app. */
object Format {
    /** How far through, as a whole percentage, rounded (34.6% reads 35% everywhere). */
    fun percent(fraction: Double): Int = (fraction * 100).roundToInt()
    /** "Perfection 7/9": a Library tab's word with its score (Perfection's, the one tab that keeps one). */
    fun score(word: String, n: Int, total: Int): String = "$word $n/$total"
    /** "2h 14m into the game": how far into its own playthrough a save was made. */
    fun intoGame(t: Double): String = "${duration(t)} into the game"
    /** "2h 14m", "6m". */
    fun duration(t: Double): String {
        val s = t.toInt(); val h = s / 3600; val m = (s % 3600) / 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }
    /** "just now", "17m ago", "11h ago", "3d ago": the same shape as play time. */
    fun date(d: Instant, now: Instant = Instant.now()): String {
        val s = Duration.between(d, now).seconds
        return when {
            s < 60 -> "just now"
            s < 3600 -> "${s / 60}m ago"
            s < 86400 -> "${s / 3600}h ago"
            else -> "${s / 86400}d ago"
        }
    }

    /** "9 Dec 2026": a day to keep (a game's completion), always in British order. */
    fun day(d: Instant): String = DAY.format(d)
    private val DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK).withZone(java.time.ZoneId.systemDefault())

    /** "1.2 GB", the way the iPhone's Files writes sizes (ByteCountFormatter's file style:
     *  powers of 1000, whole KB, a tenth of an MB, a hundredth of a GB, no trailing zeros). */
    fun bytes(n: Long): String {
        fun fmt(v: Double, places: Int) = BigDecimal(v).setScale(places, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()
        return when {
            n == 0L -> "Zero KB"
            n < 1000 -> if (n == 1L) "1 byte" else "$n bytes"
            n < 1_000_000 -> "${fmt(n / 1e3, 0)} KB"
            n < 1_000_000_000 -> "${fmt(n / 1e6, 1)} MB"
            else -> "${fmt(n / 1e9, 2)} GB"
        }
    }
}

/** Time that counts only while running: the PLAYED clock (PlaySession) and a playthrough's run
 *  clock (Recorder), both stopped while the game is paused (15 Nov 2026). */
class Stopwatch {
    private var carried = 0.0
    private var since: Long? = System.nanoTime()

    /** Running time since the last reset, in seconds. */
    val elapsed: Double get() = carried + (since?.let { (System.nanoTime() - it) / 1e9 } ?: 0.0)
    fun start() { if (since == null) since = System.nanoTime() }
    fun stop() { carried = elapsed; since = null }
    /** Back to nothing, still running if it was. */
    fun reset() { carried = 0.0; if (since != null) since = System.nanoTime() }
}
