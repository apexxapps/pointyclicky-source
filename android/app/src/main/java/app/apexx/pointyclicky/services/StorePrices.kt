// Twin: StorePrices.swift
package app.apexx.pointyclicky.services

import androidx.compose.runtime.mutableStateMapOf
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameSource
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Live shop prices, so the app never carries a number that goes stale. GOG's public price
 *  endpoint is asked by product id, in the currency of the player's region, and the answer is kept
 *  for a day. Offline, or for a game without an id, there is simply no price shown. */
object StorePrices {
    private data class Cached(val text: String, val at: Long)
    private val cache = mutableStateMapOf<Int, Cached>()
    private val inFlight = HashSet<Int>()
    private const val KEY = "storePrices"
    private var loaded = false

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val o = JSONObject(Prefs.string(KEY) ?: return)
            o.keys().forEach { k -> o.getJSONObject(k).let { cache[k.toInt()] = Cached(it.getString("text"), it.getLong("at")) } }
        }
    }

    /** "£4.75", or null until GOG has answered. */
    fun price(game: Game): String? {
        load()
        val id = (game.source as? GameSource.Shop)?.gogID ?: return null
        return cache[id]?.text
    }

    /** Asks GOG if the cached price is older than a day. */
    suspend fun refresh(game: Game) {
        load()
        val id = (game.source as? GameSource.Shop)?.gogID ?: return
        if (id in inFlight) return
        cache[id]?.let { if (System.currentTimeMillis() - it.at < 86_400_000) return }
        inFlight += id
        try {
            val region = Locale.getDefault().country.ifEmpty { "GB" }
            val r = Http.absolute("https://api.gog.com/products/$id/prices?countryCode=$region", headers = mapOf("User-Agent" to "PointyClicky")) ?: return
            val text = parse(r.body.decodeToString()) ?: return
            cache[id] = Cached(text, System.currentTimeMillis())
            Prefs.set(KEY, JSONObject().apply { cache.forEach { (k, v) -> put(k.toString(), JSONObject().put("text", v.text).put("at", v.at)) } }.toString())
        } finally { inFlight -= id }
    }

    /** {"_embedded":{"prices":[{"currency":{"code":"GBP"},"finalPrice":"475 GBP"}, ...]}} */
    fun parse(body: String, locale: Locale = Locale.getDefault()): String? = runCatching {
        val prices = JSONObject(body).getJSONObject("_embedded").getJSONArray("prices")
        if (prices.length() == 0) return null
        val want = runCatching { Currency.getInstance(locale).currencyCode }.getOrNull()
        val all = (0 until prices.length()).map { prices.getJSONObject(it) }
        val pick = all.firstOrNull { it.optJSONObject("currency")?.optString("code") == want } ?: all[0]
        val parts = pick.getString("finalPrice").split(" ")
        if (parts.size != 2) return null
        val minor = parts[0].toIntOrNull() ?: return null
        val f = NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance(parts[1]) }
        f.format(minor / 100.0)
    }.getOrNull()
}
