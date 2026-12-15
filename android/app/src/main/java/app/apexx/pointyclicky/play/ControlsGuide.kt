// Twin: ControlsGuide.swift
package app.apexx.pointyclicky.play

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.apexx.pointyclicky.components.BesideOrStacked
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

    data class Group(val title: String, val intro: String? = null, val rows: List<Line>)

    /** Before a feed has brought the book: what's true of every game, in what it does. */
    val fallback = listOf(Group("Play", rows = listOf(
        Line(listOf("g-slide"), action = "Point", detail = "Slide a finger anywhere to move the pointer."),
        Line(listOf("g-tap"), action = "Act", detail = "Tap to act on what's under the pointer."),
    )))

    /** This game's groups: its family's, from the feed (content/controls.json). */
    fun groups(game: Game): List<Group> {
        val book = Catalog.controls ?: return fallback
        val families = book.optJSONObject("families") ?: return fallback
        val family = book.optJSONObject("games")?.optString(game.id)?.takeIf { it.isNotEmpty() } ?: "default"
        val arr = families.optJSONArray(family) ?: families.optJSONArray("default") ?: return fallback
        // Sections a game adds after its family's, by name from `families` (the fist fights' "fight":
        // Last Crusade and Fate of Atlantis). Older apps ignore it.
        val extras = book.optJSONObject("extras")?.optJSONArray(game.id)?.let { a -> (0 until a.length()).map(a::getString) } ?: emptyList()
        val all = (listOf(arr) + extras.mapNotNull { families.optJSONArray(it) }).flatMap { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val hero = book.optJSONObject("heroes")?.optString(game.id)?.takeIf { it.isNotEmpty() }
        return all.map { g ->
            val rows = g.optJSONArray("rows")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
            Group(named(g.getString("title"), hero), g.optString("intro").takeIf { it.isNotEmpty() }?.let { named(it, hero) },
                rows.map { r -> row(r, hero) })
        }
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
    val groups = ControlsGuide.groups(game)
    BesideOrStacked(groups.size, LEAST_COLUMN) { part ->
        for (group in groups) {
            // One part: the whole width; beside: shared; stacked: each the whole.
            PixelVStack(part, alignment = Alignment.Start, spacing = Space.tight) {
                PixelText(group.title.uppercase(), face = PixelFace.Small, color = theme.amber)
                group.intro?.let { PixelText(it, face = PixelFace.Small, color = theme.muted) }
                for (r in group.rows) PixelHStack(Modifier.clearAndSetSemantics { contentDescription = "${r.action}, ${r.detail}" },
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
        }
    }
}

/** The least a part may have beside another, in pixels: its pictures' column and a line of words. */
private const val LEAST_COLUMN = 100f
/** The column a row's pictures sit in, so every row's words start at one line. */
private const val PICTURE_COLUMN = 30f
