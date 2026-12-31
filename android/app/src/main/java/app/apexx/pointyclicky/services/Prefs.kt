// Twin: UserDefaults.standard
package app.apexx.pointyclicky.services

import android.content.Context
import android.content.SharedPreferences

/** The app's plain settings, one for one with iOS's UserDefaults keys (Twin's mapping). Every key
 *  says whether it moves to a new phone: on iOS the phone's backup carries all of UserDefaults;
 *  here Auto Backup carries `prefs.xml` (res/xml/extraction.xml) and leaves `device.xml` behind.
 *  Which key lives where is written in android/DECISIONS.md (26 Nov 2026, the prefs). */
object Prefs {
    private lateinit var moving: SharedPreferences
    private lateinit var staying: SharedPreferences

    /** Keys that stay on this phone (a new phone asks again or learns them anew). */
    private val deviceOnly = listOf("usageInstall", "attestKeyID", "feedETag", "booksETag", "books2ETag", "mapsETag", "installOrigins", "storePrices", "freePuzzles", "manual.v", "manual.failed", "gog.noManual", "tv.phoneID")
    private fun store(key: String) = if (deviceOnly.any { key == it || key.startsWith("$it.") }) staying else moving

    fun start(context: Context) {
        moving = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        staying = context.getSharedPreferences("device", Context.MODE_PRIVATE)
    }

    /** The tests' own stores in place of a phone's (GOGTest: the preferred language). */
    internal fun start(moving: SharedPreferences, staying: SharedPreferences) { this.moving = moving; this.staying = staying }

    fun string(key: String): String? = store(key).getString(key, null)
    fun int(key: String): Int? = store(key).let { if (it.contains(key)) it.getInt(key, 0) else null }
    fun bool(key: String): Boolean = store(key).getBoolean(key, false)
    fun boolOrNull(key: String): Boolean? = store(key).let { if (it.contains(key)) it.getBoolean(key, false) else null }
    fun double(key: String): Double? = store(key).let { if (it.contains(key)) Double.fromBits(it.getLong(key, 0)) else null }
    fun has(key: String): Boolean = store(key).contains(key)

    fun set(key: String, value: String?) = store(key).edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    fun set(key: String, value: Int) = store(key).edit().putInt(key, value).apply()
    fun set(key: String, value: Boolean) = store(key).edit().putBoolean(key, value).apply()
    fun set(key: String, value: Double) = store(key).edit().putLong(key, value.toBits()).apply()
    fun remove(key: String) = store(key).edit().remove(key).apply()

    /** Every key starting with `prefix` that holds true (Library's engineSaves.<id>). */
    fun trueKeys(prefix: String): List<String> =
        listOf(moving, staying).flatMap { p -> p.all.filter { it.key.startsWith(prefix) && it.value == true }.map { it.key } }

    /** Reset to a fresh install: every setting goes (iOS's removePersistentDomain). */
    fun clear() { moving.edit().clear().apply(); staying.edit().clear().apply() }
}
