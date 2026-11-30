// Twin: Swift's Codable (JSONDecoder / JSONEncoder), as the iOS app uses it.
package app.apexx.pointyclicky.models

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Lenient reads of the shapes the iOS app's Codable writes, so files are the same bytes on
 *  both phones: an absent key is the default, as `decodeIfPresent ?? default`. */
object Json {
    /** Swift's JSONEncoder writes a Date as seconds since 1 Jan 2001 (Apple's reference date). */
    private const val REFERENCE = 978_307_200.0

    fun date(seconds: Double): Instant = Instant.ofEpochMilli(((seconds + REFERENCE) * 1000).toLong())
    fun seconds(d: Instant): Double = d.toEpochMilli() / 1000.0 - REFERENCE

    fun strings(a: JSONArray?): List<String> = a?.let { (0 until it.length()).map { i -> it.optString(i) } } ?: emptyList()
    fun ints(a: JSONArray?): List<Int> = a?.let { (0 until it.length()).map { i -> it.optInt(i) } } ?: emptyList()
    fun objects(a: JSONArray?): List<JSONObject> = a?.let { (0 until it.length()).mapNotNull { i -> it.optJSONObject(i) } } ?: emptyList()
    fun stringMap(o: JSONObject?): Map<String, String> = o?.keys()?.asSequence()?.associateWith { o.optString(it) } ?: emptyMap()
    fun intMap(o: JSONObject?): Map<String, Int> = o?.keys()?.asSequence()?.associateWith { o.optInt(it) } ?: emptyMap()

    fun array(items: Iterable<Any?>): JSONArray = JSONArray().apply { items.forEach { put(it) } }
    fun obj(map: Map<String, Any?>): JSONObject = JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }
}

fun JSONObject.str(key: String): String? = if (has(key) && !isNull(key)) optString(key) else null
fun JSONObject.int(key: String): Int? = if (has(key) && !isNull(key)) optInt(key) else null
fun JSONObject.dbl(key: String): Double? = if (has(key) && !isNull(key)) optDouble(key) else null
fun JSONObject.bool(key: String): Boolean? = if (has(key) && !isNull(key)) optBoolean(key) else null
fun JSONObject.obj(key: String): JSONObject? = if (has(key) && !isNull(key)) optJSONObject(key) else null
fun JSONObject.arr(key: String): JSONArray? = if (has(key) && !isNull(key)) optJSONArray(key) else null
