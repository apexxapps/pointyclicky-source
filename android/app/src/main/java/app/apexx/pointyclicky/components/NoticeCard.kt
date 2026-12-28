// Twin: NoticeCard.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.tapRow
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.Palette
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.services.BoardAction
import app.apexx.pointyclicky.services.BoardButton
import app.apexx.pointyclicky.services.BoardSheet
import app.apexx.pointyclicky.services.BoardText
import app.apexx.pointyclicky.services.NoticeCard
import app.apexx.pointyclicky.services.Sfx

/** The noticeboard's words that are ours, not the board's (docs/NOTICES.md): through the copy editor. */
object NoticeWords {
    const val STUDIO = "From the studio"
    /** Held together (no-break spaces): one line on a phone's card, never broken at the dot. */
    const val UPDATE_READY_ALONE = "Update ready"
    fun updateReady(version: String) = UPDATE_READY_ALONE.replace(" ", "\u00A0") + "\u00A0·\u00A0$version"
    fun updateTo(version: String) = "Update to $version"
    /** Android's alone: Google Play's flexible update has downloaded. */
    const val RESTART = "Restart to update"
}

/** The numbers the notices keep to. */
object NoticeRules {
    /** The update card's lines from its What's New: two or three. */
    const val NOTES = 3
    /** The pip's side, in pixels. */
    const val PIP = 4f
}

/** A notice on Home (docs/NOTICES.md): a card in Home's flow above Playing now, never an overlay.
 *  The studio's in amber, headed "From the studio"; the update in cyan, headed "Update ready ·
 *  <version>". Its heading, a ✕ where the board allows it, the words in their own sunken well (a
 *  game's small cover beside them), and the board's one or two buttons, right. `restart`: Google
 *  Play's update has downloaded (Android's alone): the update card's one button is Restart to update. */
@Composable
fun NoticeCardView(card: NoticeCard, restart: (() -> Unit)? = null, press: (BoardButton) -> Unit) {
    val theme = LocalTheme.current
    val update = card is NoticeCard.UpdateReady
    val heading = when (card) { is NoticeCard.UpdateReady -> NoticeWords.updateReady(card.version); is NoticeCard.Studio -> NoticeWords.STUDIO }
    PixelVStack(
        Modifier.fillMaxWidth().pixelShadow(depth = 2f)
            .pixelPanel(fill = if (update) Palette.updatePanel else theme.raised, light = if (update) Palette.updateLight else null).pad(Space.panel),
        alignment = Alignment.Start, spacing = Space.row,
    ) {
        PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
            PixelText(heading.uppercase(), Modifier.weight(1f).semantics { contentDescription = heading.replace("·", ",") },
                face = PixelFace.Display, color = if (update) theme.cyan else theme.amber)
            if (card.closable && restart == null) CloseButton(color = theme.muted, outside = false) { press(BoardButton(BoardText.of("✕"), BoardAction.Close)) }
        }
        // The words: the studio's message, or the update's lines from its What's New.
        PixelHStack(Modifier.fillMaxWidth().pixelPanel(fill = if (update) Palette.updateWell else theme.panel, pressed = true)
            .pad(Edges.Vertical, Space.row).pad(Edges.Horizontal, Space.panel), alignment = Alignment.Top, spacing = Space.panel) {
            if (card is NoticeCard.Studio) card.notice.cover?.let(Catalog::game)?.let { PixelImage(it.smallCover, Modifier.pixelShadow(depth = 1f)) }
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.tight) {
                when (card) {
                    is NoticeCard.Studio -> PixelText(card.notice.text.said, color = theme.cream)
                    is NoticeCard.UpdateReady -> (card.latest.notes ?: emptyList()).take(NoticeRules.NOTES).forEach { line ->
                        PixelHStack(alignment = Alignment.Top, spacing = Space.gap) {
                            PixelText("·", color = theme.cyan)
                            PixelText(line.said, color = theme.cream)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(ui(Space.gap), Alignment.End), Alignment.CenterVertically) {
            if (restart != null) {
                PixelButton(NoticeWords.RESTART, icon = "download", style = PixelButtonStyle.Primary, pairedHeight = true, action = restart)
            } else card.buttons.forEachIndexed { i, b ->
                // The last is the way on (amber); one before it the way out (raised).
                PixelButton(b.label.said, icon = icon(b.action), pairedHeight = true,
                    style = if (i == card.buttons.lastIndex) PixelButtonStyle.Primary else PixelButtonStyle.Secondary) { press(b) }
            }
        }
    }
}

/** The whole notice as its sheet (the `more` sheet's look): the heading, every word, the cover, and
 *  the card's own buttons, which answer it as the card's do. iOS opens it from its wide form's cut
 *  words; a phone's card shows every word, so here it's only `-board-press`'s `w` step. */
val NoticeCard.whole: BoardSheet get() = when (this) {
    is NoticeCard.UpdateReady -> BoardSheet(BoardText.of(NoticeWords.updateReady(version)), (latest.notes ?: emptyList()).take(NoticeRules.NOTES), null, buttons)
    is NoticeCard.Studio -> BoardSheet(BoardText.of(NoticeWords.STUDIO), listOf(notice.text), notice.cover, buttons)
}

private fun icon(action: BoardAction): String? = when (action) {
    is BoardAction.Update -> "download"
    is BoardAction.Url, is BoardAction.Walkthrough, is BoardAction.Gog, is BoardAction.WhatsNew -> "external"
    is BoardAction.Play -> "play"
    else -> null
}

/** A `more` sheet (docs/NOTICES.md): the scrolling sheet (OverlayKind.Sheet), so the overlays law
 *  holds. Its title, a game's cover, short paragraphs, and its own one or two buttons in the sheet's
 *  fixed bar. The ✕ only closes the sheet: the card stays until a button answers it. */
@Composable
fun NoticeSheet(sheet: BoardSheet, press: (BoardButton) -> Unit, close: () -> Unit) {
    val theme = LocalTheme.current
    val buttons = sheet.buttons ?: emptyList()
    Overlay {
        PixelDialog(sheet.title?.said ?: NoticeWords.STUDIO, kind = OverlayKind.Sheet, close = close, footer = {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically) {
                buttons.forEachIndexed { i, b ->
                    PixelButton(b.label.said, Modifier.weight(1f), pairedHeight = true,
                        style = if (i == buttons.lastIndex) PixelButtonStyle.Primary else PixelButtonStyle.Secondary, fullWidth = true) { press(b) }
                }
            }
        }) {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                sheet.cover?.let(Catalog::game)?.let { g ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PixelImage(g.cover, Modifier.pixelShadow(depth = 1f)) }
                }
                sheet.text.forEach { PixelText(it.said, color = theme.cream) }
            }
        }
    }
}

/** Setup › About's row while this phone is behind the store (docs/NOTICES.md): cyan, "Update to
 *  X.Y.Z ›" under Version ("Restart to update" once Play has downloaded it). It can't be put aside. */
@Composable
fun UpdateRow(version: String, restart: Boolean, action: () -> Unit) {
    val theme = LocalTheme.current
    PixelHStack(Modifier.fillMaxWidth().pixelPanel(fill = Palette.updatePanel, light = Palette.updateLight)
        .clickable { Sfx.play(Sfx.Tap); action() }.tapRow().pad(Space.row), spacing = Space.row) {
        PixelIcon("download", color = theme.cyan)
        PixelText(if (restart) NoticeWords.RESTART else NoticeWords.updateTo(version), Modifier.weight(1f), color = theme.cyan)
        PixelIcon("chevron-right", color = theme.cyan)
    }
}

/** Home's notice, above Playing now (docs/NOTICES.md, "Where the card goes"): a phone's column the
 *  full form (the wide column's form is the big screen's, which Android hasn't: DECISIONS.md).
 *  `shown`: once the card is drawn (the log, and a debug build's `-board-press`). */
@Composable
fun NoticeSlot(card: NoticeCard, restart: (() -> Unit)? = null, shown: suspend () -> Unit = {}, press: (BoardButton) -> Unit) {
    NoticeCardView(card, restart, press)
    LaunchedEffect(card.logName) { shown() }
}

/** The amber pip on Setup's gear while this phone is behind the store (docs/NOTICES.md): drawn over
 *  the gear's top-left corner, its hard shadow a pixel down and right. It can't be put aside. */
@Composable
fun Modifier.updatePip(on: Boolean): Modifier {
    if (!on) return this
    val px = LocalPx.current; val theme = LocalTheme.current
    return drawWithContent {
        drawContent()
        val side = px * NoticeRules.PIP; val at = -px * Space.tight
        drawRect(theme.edgeDark, Offset(at + px * Space.line, at + px * Space.line), Size(side, side))
        drawRect(theme.amber, Offset(at, at), Size(side, side))
    }
}
