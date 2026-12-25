// Twin: ControlsGuide.swift
package app.apexx.pointyclicky.play

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.apexx.pointyclicky.components.BesideOrStacked
import app.apexx.pointyclicky.components.TouchIntroWords
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.ControlsSetting
import app.apexx.pointyclicky.models.Game
import org.json.JSONObject

/** How to play this game, drawn rather than told (15 Nov 2026): a gesture icon or the
 *  game's own cursor, and a word or two. Designed per game: only what the game uses, all of it,
 *  always in the same order. The in-game Settings' Controls tab (InGameSettings), from the play
 *  screen's cog. */
object ControlsGuide {
    /** A row's picture: one of the app's gesture icons (tinted) or a picture in full colour. */
    sealed class Picture { data class Gesture(val icon: String) : Picture(); data class Image(val name: String) : Picture() }

    data class Line(val icons: List<String> = emptyList(), val image: String? = null, val action: String, val detail: String) {
        val pictures: List<Picture> get() = icons.map { Picture.Gesture(it) } + listOfNotNull(image?.let { Picture.Image(it) })
    }

    /** `advanced`: Direct Touch's own rows (the second finger), under the part's others with their own
     *  heading, "Advanced controls", as on the intro card (TouchIntroCard). Never in the feed: set by `groups`. */
    data class Group(val title: String, val intro: String? = null, val rows: List<Line>, val advanced: List<Line>? = null)

    /** How a row as the feed words it (the trackpad to 1.9.0: two fingers for the right button, a hold
     *  for the left) reads now. Both ways to play share one grammar from 1.9.1 (25 Dec 2026: hold
     *  right-clicks, tap then hold holds the button), so in both its gesture icons are swapped (`icons`:
     *  the two-finger tap is a hold, the hold a tap then hold) and the first of `words` its sentence
     *  holds rewritten (longest first in the file, so the most particular wins). `only` names the
     *  phrases of `words` that are Direct Touch's alone (a tap where you touch, a slide that clicks
     *  nothing), and `rows` are Direct Touch's too, added to the first part under its "Advanced
     *  controls" heading (the second finger). 1.9.0 read the whole mapping with Direct Touch alone, and
     *  ignores `only`. A row with neither icon nor words to change is true both ways (a tap on a
     *  thing, a double tap, a slide to the top). */
    data class DirectWords(val icons: Map<String, List<String>> = emptyMap(), val words: List<List<String>> = emptyList(),
                           val only: List<String> = emptyList(), val rows: List<Line> = emptyList()) {
        fun row(r: Line, direct: Boolean): Line {
            val icons = r.icons.flatMap { this.icons[it] ?: listOf(it) }
            val words = if (direct) words else words.filter { it.firstOrNull() !in only }
            val pair = words.firstOrNull { it.size == 2 && r.detail.contains(it[0]) } ?: return r.copy(icons = icons)
            return r.copy(icons = icons, detail = r.detail.replaceFirst(pair[0], pair[1]))
        }

        companion object {
            fun from(o: JSONObject?): DirectWords? {
                o ?: return null
                val icons = o.optJSONObject("icons")?.let { m -> m.keys().asSequence().associateWith { k -> strings(m.optJSONArray(k)) } } ?: emptyMap()
                val words = o.optJSONArray("words")?.let { a -> (0 until a.length()).map { strings(a.optJSONArray(it)) } } ?: emptyList()
                val only = strings(o.optJSONArray("only"))     // an older feed has none
                val rows = o.optJSONArray("rows")?.let { a -> (0 until a.length()).map { row(a.getJSONObject(it), null) } } ?: emptyList()
                return DirectWords(icons, words, only, rows)
            }
        }
    }

    private fun strings(a: org.json.JSONArray?): List<String> = a?.let { (0 until it.length()).map(it::getString) } ?: emptyList()

    /** Before a feed has brought the book: what's true of every game, in what it does.
     *  (Only ever the trackpad's: no game can be played before the feed, which brings Direct Touch's words.) */
    val fallback = listOf(Group("Play", rows = listOf(
        Line(listOf("g-slide"), action = "Point", detail = "Slide a finger anywhere to move the pointer."),
        Line(listOf("g-tap"), action = "Act", detail = "Tap to act on what's under the pointer."),
    )))

    /** This game's groups as the player plays: its family's, from the feed (content/controls.json),
     *  through the book's one mapping (DirectWords) for the one grammar, and with `direct` Direct Touch's own words and rows. */
    fun groups(game: Game, direct: Boolean): List<Group> = groups(game, Catalog.controls, direct)

    /** The same from a given book (ControlsGuideTest reads content/controls.json from the checkout). */
    fun groups(game: Game, book: JSONObject?, direct: Boolean): List<Group> {
        book ?: return fallback
        val families = book.optJSONObject("families") ?: return fallback
        // Games whose controls changed with an engine patch this app carries, read in place of `games`
        // (Tony's verbs stay open: tony_verbs_stay_open.patch, 1.9.0). An older app ignores it.
        val family = book.optJSONObject("patched")?.optString(game.id)?.takeIf { it.isNotEmpty() }
            ?: book.optJSONObject("games")?.optString(game.id)?.takeIf { it.isNotEmpty() } ?: "default"
        val arr = families.optJSONArray(family) ?: families.optJSONArray("default") ?: return fallback
        // Sections a game adds after its family's, by name from `families` (the fist fights' "fight":
        // Last Crusade and Fate of Atlantis). Older apps ignore it.
        val extras = book.optJSONObject("extras")?.optJSONArray(game.id)?.let { a -> (0 until a.length()).map(a::getString) } ?: emptyList()
        val all = (listOf(arr) + extras.mapNotNull { families.optJSONArray(it) }).flatMap { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val hero = book.optJSONObject("heroes")?.optString(game.id)?.takeIf { it.isNotEmpty() }
        val words = DirectWords.from(book.optJSONObject("direct"))
        val out = all.map { g ->
            val rows = g.optJSONArray("rows")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
            Group(named(g.getString("title"), hero), g.optString("intro").takeIf { it.isNotEmpty() }?.let { named(it, hero) },
                rows.map { r -> row(r, hero).let { words?.row(it, direct) ?: it } })
        }.toMutableList()
        // Direct Touch's own rows (the second finger), under the first part's, headed as on the intro card.
        if (direct && words != null && out.isNotEmpty() && words.rows.isNotEmpty())
            out[0] = out[0].copy(advanced = words.rows.map { it.copy(action = named(it.action, hero), detail = named(it.detail, hero)) })
        return out
    }

    private fun row(r: JSONObject, hero: String?): Line = Line(
        icons = r.optJSONArray("icons")?.let { a -> (0 until a.length()).map(a::getString) } ?: emptyList(),
        image = r.optString("image").takeIf { it.isNotEmpty() },
        action = named(r.getString("action"), hero), detail = named(r.getString("detail"), hero))

    /** `{hero|fallback}` as the hero's name, or the fallback for a game without one. */
    fun named(text: String, hero: String?): String {
        if (!text.contains("{hero")) return text
        return Regex("\\{hero\\|([^}]*)\\}").replace(text) { hero ?: it.groupValues[1] }.replace("  ", " ")
    }

}

/** The guide itself, the Settings' Controls tab (InGameSettings). One layout for every game
 *  (15 Nov 2026): a column per part of the game, its name, then its controls (a picture and a
 *  word or two, and what it does). A game with one part is one column; Grim is three, side by side,
 *  sharing the width. The rule (13 Dec 2026): parts sit side by side only while each gets
 *  `LEAST_COLUMN`; where the room is narrower they stack, one under another (BesideOrStacked). */
@Composable
fun ControlsGuideColumns(game: Game) {
    val theme = LocalTheme.current
    val groups = ControlsGuide.groups(game, ControlsSetting.isDirect)
    BesideOrStacked(groups.size, LEAST_COLUMN) { part ->
        for (group in groups) {
            // One part: the whole width; beside: shared; stacked: each the whole.
            PixelVStack(part, alignment = Alignment.Start, spacing = Space.tight) {
                PixelText(group.title.uppercase(), face = PixelFace.Small, color = theme.amber)
                group.intro?.let { PixelText(it, face = PixelFace.Small, color = theme.muted) }
                for (r in group.rows) ControlsGuideRow(r)
                group.advanced?.takeIf { it.isNotEmpty() }?.let { advanced ->
                    PixelText(TouchIntroWords.ADVANCED_TITLE.uppercase(), face = PixelFace.Small, color = theme.amber)
                    for (r in advanced) ControlsGuideRow(r)
                }
            }
        }
    }
}

/** One of the guide's rows: its pictures in their column, the action, what it does. The guide's,
 *  and Direct Touch's card on the shelf (TouchIntroCard). */
@Composable
fun ControlsGuideRow(r: ControlsGuide.Line) {
    val theme = LocalTheme.current
    PixelHStack(Modifier.clearAndSetSemantics { contentDescription = "${r.action}, ${r.detail}" },
        alignment = Alignment.Top, spacing = Space.gap) {
        PixelHStack(Modifier.pixels(width = PICTURE_COLUMN), spacing = Space.line) {
            for (p in r.pictures) when (p) {
                is ControlsGuide.Picture.Gesture -> PixelIcon(p.icon, color = theme.cream)
                // A game's cursor at the size it is in play, not blown up.
                is ControlsGuide.Picture.Image -> PixelImage(p.name, scale = 0.5f)
            }
        }
        PixelVStack(alignment = Alignment.Start, spacing = 0f) {
            PixelText(r.action, face = PixelFace.Small, color = theme.cream)
            PixelText(r.detail, face = PixelFace.Small, color = theme.muted)
        }
    }
}

/** The least a part may have beside another, in pixels: its pictures' column and a line of words. */
private const val LEAST_COLUMN = 100f
/** The column a row's pictures sit in, so every row's words start at one line. */
private const val PICTURE_COLUMN = 30f
