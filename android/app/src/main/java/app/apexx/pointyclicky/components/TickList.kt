// Twin: TickList.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Toast
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Sfx

/** The one tick-list: your GOG games (GOGFlow) and Check a folder (FoundList). Select all /
 *  Deselect all, a list of rows (tick, small cover, name, a coloured status line, and for a GOG
 *  game the language it comes in) and whatever the screen puts over and under it, as the dialog's content;
 *  Install, counted in one set of words, with its size line, in the dialog's footer (TickFooter).
 *  Each screen brings its own rows, statuses and what Install does, as one TickChoice. */
class TickChoice(
    val rows: List<TickRow>,
    val ticked: Set<String>,
    val setTicked: (Set<String>) -> Unit,
    /** Installing, or whatever the screen says it's doing (`busyLabel`): no ticking, no second go. */
    val busy: Boolean = false,
    val busyLabel: String = "Installing…",
    /** How the total under Install reads: what GOG downloads, or files going in. */
    val sizeWords: SizeWords = SizeWords.Download,
    /** The ticked rows that can be ticked: what Install takes. */
    val install: (List<String>) -> Unit,
) {
    val tickable: List<String> get() = rows.filter { it.tickable }.map { it.id }
    val chosen: List<String> get() = tickable.filter { it in ticked }
    val allTicked: Boolean get() = tickable.isNotEmpty() && tickable.all { it in ticked }

    /** The ticked games' measured sizes added up; null when none is known. */
    val chosenBytes: Long? get() = rows.filter { it.id in chosen }.mapNotNull { it.bytes }.takeIf { it.isNotEmpty() }?.sum()

    /** Install, unless the ticked games plainly won't fit: then say so and start nothing. */
    fun start() {
        val total = chosenBytes
        val short = total?.let { Installer.noRoom(it) }
        if (short != null) {
            Sfx.play(Sfx.Error)
            Toast.say(Installer.InstallError.NoRoom(short.first, short.second).text, good = false)
            return
        }
        install(chosen)
    }

    companion object {
        /** "Install", "Install 1 game", "Install 3 games". */
        fun installLabel(n: Int) = if (n == 0) "Install" else if (n == 1) "Install 1 game" else "Install $n games"
    }
}

/** One row of a TickList. `note`: a second small line under the status (a GOG game's language to
 *  come); with `noteAction` it is a control (the choice for that one game), else plain words. */
data class TickRow(
    val id: String, val game: Game?, val title: String, val status: String, val ink: Color,
    val tickable: Boolean = true, val bytes: Long? = null, val note: String? = null, val noteAction: (() -> Unit)? = null,
    val delete: (() -> Unit)? = null, val deleteLabel: String = "",
)

/** The list itself, a plain list in the dialog's content (the dialog scrolls). `lead`: what the
 *  screen puts over the rows (your GOG games' install language); `extra`: under them (Check a
 *  folder's "Delete the originals"). */
@Composable
fun TickList(choice: TickChoice, lead: @Composable () -> Unit = {}, extra: @Composable () -> Unit = {}) {
    val theme = LocalTheme.current
    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
        lead()
        if (choice.tickable.isNotEmpty())
            PixelButton(if (choice.allTicked) "Deselect all" else "Select all", style = PixelButtonStyle.Ghost) {
                choice.setTicked(if (choice.allTicked) emptySet() else choice.tickable.toSet())
            }
        PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
            choice.rows.forEach { r ->
                PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = Space.gap) {
                    PixelCheckbox(r.id in choice.ticked, { on -> choice.setTicked(if (on) choice.ticked + r.id else choice.ticked - r.id) },
                        enabled = r.tickable && !choice.busy)
                    r.game?.let { PixelImage(it.smallCover) }
                    PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.line) {
                        PixelText(r.title, face = PixelFace.Small, color = theme.cream, maxLines = 2)
                        // A game coming in shows the one download bar, stop and all (14 Nov 2026).
                        if (r.game != null && Installs.stage[r.game.id] != null) InstallBar(r.game)
                        else {
                            PixelText(r.status, face = PixelFace.Small, color = r.ink)
                            r.note?.let { RowNote(it, if (choice.busy) null else r.noteAction) }
                        }
                    }
                    r.delete?.let { delete ->
                        Box(Modifier.clickable(onClick = delete).semantics { contentDescription = r.deleteLabel }) { PixelIcon("trash", color = theme.dim) }
                    }
                }
            }
        }
        extra()
    }
}

/** A row's second line: plain words, or with an action a quiet control (its chevron says so). */
@Composable
private fun RowNote(words: String, action: (() -> Unit)?) {
    val theme = LocalTheme.current
    if (action != null) {
        PixelKey(onClick = { Sfx.play(Sfx.Tap); action() }) {
            PixelHStack(spacing = Space.line) {
                PixelText(words, face = PixelFace.Small, color = theme.cream)
                PixelIcon("chevron-right", color = theme.muted)
            }
        }
    } else PixelText(words, face = PixelFace.Small, color = theme.muted)
}

/** A tick-list dialog's footer: Install and its size line (when there is a list), then Close. */
@Composable
fun TickFooter(choice: TickChoice?, close: () -> Unit) {
    PixelVStack(Modifier.fillMaxWidth(), spacing = Space.header) {
        if (choice != null && choice.tickable.isNotEmpty()) {
            PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
                PixelButton(if (choice.busy) choice.busyLabel else TickChoice.installLabel(choice.chosen.size), icon = "download",
                    style = if (choice.chosen.isEmpty()) PixelButtonStyle.Secondary else PixelButtonStyle.Primary, fullWidth = true,
                    enabled = choice.chosen.isNotEmpty() && !choice.busy) { choice.start() }
                // What the ticked games take, from the sizes we've measured (13 Nov 2026).
                SizeLine(choice.chosenBytes, choice.sizeWords)
            }
        }
        PixelButton("Close", style = PixelButtonStyle.Ghost, fullWidth = true, action = close)
    }
}
