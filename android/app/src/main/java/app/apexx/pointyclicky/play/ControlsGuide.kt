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
import app.apexx.pointyclicky.models.HoldAction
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
     *  thing, a double tap, a slide to the top).
     *
     *  `flip` (HoldAction, after 1.9.3) is how a row reads in a game played flipped (Left hold), both ways to play:
     *  its `icons` and `words` are taken before the rest (the hold is the feed's hold again, the right
     *  button a tap then hold; a phrase written to itself stays as it is). Older apps ignore it. */
    data class DirectWords(val icons: Map<String, List<String>> = emptyMap(), val words: List<List<String>> = emptyList(),
                           val only: List<String> = emptyList(), val rows: List<Line> = emptyList(), val flip: Flip? = null) {
        data class Flip(val icons: Map<String, List<String>> = emptyMap(), val words: List<List<String>> = emptyList())

        fun row(r: Line, direct: Boolean, flipped: Boolean = false): Line {
            val flip = if (flipped) flip else null
            val icons = r.icons.flatMap { flip?.icons?.get(it) ?: this.icons[it] ?: listOf(it) }
            val words = (flip?.words ?: emptyList()) + (if (direct) words else words.filter { it.firstOrNull() !in only })
            val pair = words.firstOrNull { it.size == 2 && r.detail.contains(it[0]) } ?: return r.copy(icons = icons)
            return r.copy(icons = icons, detail = r.detail.replaceFirst(pair[0], pair[1]))
        }

        companion object {
            fun from(o: JSONObject?): DirectWords? {
                o ?: return null
                val only = strings(o.optJSONArray("only"))     // an older feed has none
                val rows = o.optJSONArray("rows")?.let { a -> (0 until a.length()).map { row(a.getJSONObject(it), null) } } ?: emptyList()
                val flip = o.optJSONObject("flip")?.let { f -> Flip(icons(f), words(f)) }
                return DirectWords(icons(o), words(o), only, rows, flip)
            }
            private fun icons(o: JSONObject): Map<String, List<String>> =
                o.optJSONObject("icons")?.let { m -> m.keys().asSequence().associateWith { k -> strings(m.optJSONArray(k)) } } ?: emptyMap()
            private fun words(o: JSONObject): List<List<String>> =
                o.optJSONArray("words")?.let { a -> (0 until a.length()).map { strings(a.optJSONArray(it)) } } ?: emptyList()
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
     *  through the book's one mapping (DirectWords) for the one grammar, and with `direct` Direct Touch's own words and rows.
     *  With `flipped` (Hold action at Left hold), the book's flip words first. */
    fun groups(game: Game, direct: Boolean, flipped: Boolean = false): List<Group> = groups(game, Catalog.controls, direct, flipped)

    /** The same from a given book (DirectTouchTest reads content/controls.json from the checkout). */
    fun groups(game: Game, book: JSONObject?, direct: Boolean, flipped: Boolean = false): List<Group> {
        book ?: return fallback
        val families = book.optJSONObject("families") ?: return fallback
        val family = family(game.id, book)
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
                rows.map { r -> row(r, hero).let { words?.row(it, direct, flipped) ?: it } })
        }.toMutableList()
        // Direct Touch's own rows (the second finger), under the first part's, headed as on the intro card.
        if (direct && words != null && out.isNotEmpty() && words.rows.isNotEmpty())
            out[0] = out[0].copy(advanced = words.rows.map { it.copy(action = named(it.action, hero), detail = named(it.detail, hero)) })
        return out
    }

    /** The family a game plays as: its patched one (this app carries the patch: Tony's verbs stay open,
     *  tony_verbs_stay_open.patch, 1.9.0; an older app ignores it), else the feed's, else "default". */
    private fun family(game: String, book: JSONObject): String =
        book.optJSONObject("patched")?.optString(game)?.takeIf { it.isNotEmpty() }
            ?: book.optJSONObject("games")?.optString(game)?.takeIf { it.isNotEmpty() } ?: "default"

    /** The family a game plays as, from the feed (null while there's none). */
    fun family(game: String): String? = Catalog.controls?.let { family(game, it) }

    /** The game's family plays flipped by default (the feed's `flipped`; HoldAction). */
    fun flippedByDefault(game: String): Boolean = flippedByDefaultKnown(game) ?: false
    /** The same, or null while no feed has said (one from before `flipped`, or none yet). */
    fun flippedByDefaultKnown(game: String, book: JSONObject? = Catalog.controls): Boolean? {
        book ?: return null
        val flipped = book.optJSONArray("flipped") ?: return null
        return family(game, book) in strings(flipped)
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
    // This game's Hold action (HoldAction), watched so the rows follow its switch.
    val groups = ControlsGuide.groups(game, ControlsSetting.isDirect, flipped = HoldAction.leftButton(game.id))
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
