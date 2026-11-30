// Twin: ControlsGuide.swift
package app.apexx.pointyclicky.play

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelCheckbox
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.services.Prefs
import org.json.JSONObject

/** How to play this game, drawn rather than told (15 Nov 2026): a gesture icon or the
 *  game's own cursor, and a word or two. Designed per game: only what the game uses, all of it,
 *  always in the same order. Opened from the play screen's bottom-left button (which can be
 *  hidden) and the pause menu. */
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
        val hero = book.optJSONObject("heroes")?.optString(game.id)?.takeIf { it.isNotEmpty() }
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { g ->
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

    /** The play screen's bottom-left button, shown unless the player hid it (the guide's own switch). */
    const val BUTTON_KEY = "controlsButton"
    var showButton: Boolean
        get() = Prefs.boolOrNull(BUTTON_KEY) ?: true
        set(v) = Prefs.set(BUTTON_KEY, v)
}

/** The guide itself, over the game. One layout for every game: a column per part of the game, its
 *  name, then its controls; the box for the corner button and Done share the last line. */
@Composable
fun ControlsSheet(game: Game, done: () -> Unit) {
    val theme = LocalTheme.current
    var showButton by remember { mutableStateOf(ControlsGuide.showButton) }
    Overlay(dismiss = done) {
        PixelDialog("Controls", width = Space.wideDialog, footer = {
            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                // The corner button, kept or hidden; the pause menu's Controls is always there.
                PixelHStack(Modifier.clickable { showButton = !showButton; ControlsGuide.showButton = showButton }, spacing = Space.gap) {
                    PixelCheckbox(showButton, { showButton = it; ControlsGuide.showButton = it })
                    PixelText("Show controls button during play", face = PixelFace.Small, color = theme.muted)
                }
                PixelSpacer()
                PixelButton("Done", style = PixelButtonStyle.Primary, action = done)
            }
        }) {
            // Play is landscape only: the parts side by side, sharing the width.
            PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = Space.panel) {
                for (group in ControlsGuide.groups(game)) {
                    PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.tight) {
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
    }
}

/** The column a row's pictures sit in, so every row's words start at one line. */
private const val PICTURE_COLUMN = 30f
