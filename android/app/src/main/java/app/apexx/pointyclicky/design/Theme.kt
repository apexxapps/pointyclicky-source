// Twin: Theme.swift
package app.apexx.pointyclicky.design

import android.graphics.Bitmap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.services.Assets
import app.apexx.pointyclicky.services.Feed
import org.json.JSONObject

/** The colours of the chrome. The shelf uses the app's own (`Theme.app`); inside a game every
 *  button, dialog, badge and glow takes the game's, so pausing or asking for a hint never feels
 *  like leaving. Authored per game in Resources/Themes/theme-<id>.json next to its book and its
 *  cover, and sent with the game list too (the feed's `themes`), so a new game brings its colours
 *  and a theme can be tuned without an app update; a game without one gets a theme derived from
 *  its cover art. */
data class Theme(
    val ink: Color,          // the background behind everything
    val panel: Color,        // cards, bars
    val raised: Color,       // buttons, raised panels
    val edgeLight: Color,    // bevel highlight
    val edgeDark: Color,     // bevel shadow
    val cream: Color,        // primary text
    val parchment: Color,    // secondary text on the accent
    val muted: Color,        // secondary text
    val dim: Color,          // tertiary text, disabled
    val amber: Color,        // the accent: primary action, selection, glow
    val amberDark: Color,    // accent shadow
    val cyan: Color,         // info, progress, "right here"
    val cyanDark: Color,
    val green: Color,        // a game from us; nothing else
    val red: Color,          // destructive
    val magenta: Color,      // shop
    val white: Color,
) {
    /** Pure black, whatever the game: the play screen's Black backdrop (an OLED screen's pixels
     *  off, so the picture sits in the phone's own edge). */
    val black: Color get() = Palette.black
    /** Black laid over the play screen's glow, 0 (none) to 1 (just black). */
    fun shroud(amount: Double): Color = Palette.black.copy(alpha = amount.toFloat())
    /** The gold standard: the star that means "the best there is". The same gold in every
     *  theme (12 Nov 2026). */
    val gold: Color get() = Palette.amber
    /** The page dimmed behind a dialog (Overlay), and the dark glass under a word on the art
     *  (GlassLabel): the only see-through colours. */
    val scrim: Color get() = ink.copy(alpha = 0.7f)
    val glass: Color get() = Palette.black.copy(alpha = 0.5f)

    companion object {
        /** PointyClicky's own colours, as in `Palette`. */
        val app = Theme(
            Palette.ink, Palette.panel, Palette.raised, Palette.edgeLight, Palette.edgeDark,
            Palette.cream, Palette.parchment, Palette.muted, Palette.dim,
            Palette.amber, Palette.amberDark, Palette.cyan, Palette.cyanDark,
            Palette.green, Palette.red, Palette.magenta, Palette.white,
        )

        private val cache = HashMap<String, Theme>()
        /** The themes in the game list we have (Feed.catalogFile), read once per feed. */
        private var served: Map<String, Theme>? = null
        /** A new feed may bring new covers and new themes: forget the ones made from the old. */
        fun clearCache() = synchronized(cache) { cache.clear(); served = null }

        /** The authored theme if there is one, else one derived from the cover. */
        fun forGame(game: Game): Theme = synchronized(cache) {
            cache.getOrPut(game.id) { load(game.id) ?: derived(game) }
        }

        /** The game's theme: the server's copy (the feed's `themes`, kept with the game list), else
         *  the one the app shipped with (Themes/theme-<id>.json, the same file: the feed is built
         *  from them), else none. Either must be whole and readable, or it isn't used. */
        fun load(gameID: String): Theme? {
            servedThemes()[gameID]?.let { return it }
            val text = Assets.text("Themes/theme-$gameID.json") ?: return null
            return runCatching { parse(JSONObject(text)) }.getOrNull()
        }

        /** No list yet (an offline first launch), or one from before themes travelled: none, so
         *  the bundled ones. */
        private fun servedThemes(): Map<String, Theme> = synchronized(cache) {
            served ?: fromFeed(runCatching { Feed.catalogFile.readText() }.getOrNull()).also { served = it }
        }

        /** The feed's `themes`, one by one: a bad theme costs only its own game. */
        fun fromFeed(text: String?): Map<String, Theme> {
            val themes = text?.let { runCatching { JSONObject(it).optJSONObject("themes") }.getOrNull() } ?: return emptyMap()
            val out = HashMap<String, Theme>()
            for (id in themes.keys()) {
                val t = themes.optJSONObject(id)?.let { runCatching { parse(it) }.getOrNull() }
                if (t == null) { android.util.Log.w("theme", "the server's $id won't read; using the app's own"); continue }
                out[id] = t
            }
            return out
        }

        private val KEYS = listOf("background", "panel", "raised", "edgeLight", "edgeDark", "text", "textOnAccent",
            "muted", "dim", "accent", "accentDark", "info", "infoDark", "good", "bad")
        private val HEX = Regex("#[0-9A-Fa-f]{6}")

        /** Sixteen hex colours with plain names (the last optional), every one a real "#RRGGBB"
         *  (a typo would otherwise show as magenta), else null. */
        fun parse(f: JSONObject): Theme? {
            val keys = if (f.has("extra")) KEYS + "extra" else KEYS
            if (!keys.all { HEX.matches(f.optString(it)) }) return null
            fun c(k: String) = hex(f.getString(k))
            return Theme(
                c("background"), c("panel"), c("raised"), c("edgeLight"), c("edgeDark"),
                c("text"), c("textOnAccent"), c("muted"), c("dim"), c("accent"), c("accentDark"),
                c("info"), c("infoDark"), c("good"), c("bad"),
                if (f.has("extra")) c("extra") else c("accent"), Palette.white,
            )
        }

        /** A theme from the cover: the cover's dark tones become the chrome, the catalogue
         *  accent becomes the accent. Good enough for every game we haven't sat down with. */
        fun derived(game: Game): Theme {
            val accent = HSB.of(Palette.amberHex)
            val baseHue = Feed.image(game.cover)?.let { dominantDarkHue(it.asAndroidBitmap()) } ?: accent.h
            val info = HSB((accent.h + 0.5f) % 1f, 0.55f, 0.85f)
            return Theme(
                ink = HSB(baseHue, 0.45f, 0.09f).color, panel = HSB(baseHue, 0.42f, 0.17f).color,
                raised = HSB(baseHue, 0.38f, 0.27f).color, edgeLight = HSB(baseHue, 0.35f, 0.45f).color,
                edgeDark = HSB(baseHue, 0.5f, 0.04f).color,
                cream = Palette.cream, parchment = Palette.parchment,
                muted = HSB(baseHue, 0.18f, 0.72f).color, dim = HSB(baseHue, 0.25f, 0.45f).color,
                amber = HSB(accent.h, minOf(1f, accent.s * 1.1f), maxOf(0.75f, accent.b)).color,
                amberDark = HSB(accent.h, minOf(1f, accent.s * 1.2f), accent.b * 0.55f).color,
                cyan = info.color, cyanDark = HSB(info.h, info.s, 0.5f).color,
                green = Palette.green, red = Palette.red, magenta = Palette.magenta, white = Palette.white,
            )
        }

        /** The hue that dominates the cover's darker half, by a 24×24 sample. */
        private fun dominantDarkHue(image: Bitmap): Float? {
            val n = 24
            val small = Bitmap.createScaledBitmap(image.copy(Bitmap.Config.ARGB_8888, false), n, n, true)
            val bins = FloatArray(12)
            val hsv = FloatArray(3)
            for (y in 0 until n) for (x in 0 until n) {
                android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
                val h = hsv[0] / 360f; val s = hsv[1]; val v = hsv[2]
                if (v >= 0.5f || s <= 0.2f) continue      // dark and coloured
                bins[(h * 11.99f).toInt()] += s
            }
            val best = bins.indices.maxBy { bins[it] }
            return if (bins[best] > 0) (best + 0.5f) / 12f else null
        }
    }

    private data class HSB(val h: Float, val s: Float, val b: Float) {
        val color: Color get() = Color(android.graphics.Color.HSVToColor(floatArrayOf(h * 360f, s, b)))
        companion object {
            fun of(rgb: Int): HSB {
                val hsv = FloatArray(3)
                android.graphics.Color.colorToHSV(rgb or (0xFF shl 24), hsv)
                return HSB(hsv[0] / 360f, hsv[1], hsv[2])
            }
        }
    }
}

val LocalTheme = staticCompositionLocalOf { Theme.app }
