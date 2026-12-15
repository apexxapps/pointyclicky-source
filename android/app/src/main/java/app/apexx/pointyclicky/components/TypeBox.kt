// Twin: TypeBox.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelFonts
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.lifted
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.play.TypeField
import app.apexx.pointyclicky.play.TypeKey
import app.apexx.pointyclicky.services.Sfx
import kotlin.math.floor

/** Typing into a game (28 Nov 2026; docs/DESIGN.md, "Typing into a game"): our own
 *  floating box over the picture, which stays where it is and at its size, and our own keyboard
 *  along the bottom. Put it on an `Overlay` (the dim, and the margins every overlaid box keeps);
 *  one box at the foot of what the Overlay leaves, the field directly above the keys, the game
 *  showing above it (the iPad's take-back, 9 Dec 2026: the keyboard and its field as one).
 *
 *  The keyboard is a strict grid ("the alignment should either be perfect, or half, like
 *  bricks"): ten whole keys across, every key's edge on a half-key line. The box is as wide as the
 *  keyboard, its field over the first eight keys and Send over the last two.
 *
 *      1 2 3 4 5 6 7 8 9 0
 *      Q W E R T Y U I O P
 *       A S D F G H J K L          half a key in
 *      < Z X C V B N M > ⌫         the cursor's arrows, backspace
 *      ' . - [   Space   ] [ Clear ]   Space four keys, Clear three (14 Dec 2026)
 *
 *  It closes as every box does (STYLE.md, "One close"): the ✕ in its title bar, or a tap on the dim
 *  while its field is empty (with words not yet sent, a stray tap never loses them).
 *
 *  No shift, no accents: capitals only, as the pixel face has them. The symbols are the few a game
 *  asks for: the apostrophe, the full stop, and the hyphen (Leisure Suit Larry 7's locker takes
 *  XX-XX-XX; a player, 6 Dec 2026). `busy`: Send is on its way to the game, the keys wait. `close`:
 *  its ✕: the box goes, nothing sent (off while `busy`, as Rewind's is). */
@Composable
fun TypeBox(title: String, field: TypeField, busy: Boolean = false, close: (() -> Unit)? = null, press: (TypeKey) -> Unit) {
    val px = LocalPx.current; val theme = LocalTheme.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // Whole pixels: six rows share what's left (the field's is one of them).
        val free = floor(constraints.maxHeight / px) - BOX_CHROME - ABOVE - Space.tight - Space.tight
        val row = floor(free / (ROWS.size + 1)).coerceIn(ROW_MIN, ROW_MAX)
        // Its key: the in-play dialogs', or less where the room the Overlay leaves is narrower (the
        // closed Duo's cover on iOS), whole pixels, so the box never runs off the screen.
        val key = minOf(KEY, floor((constraints.maxWidth / px - Space.panel - Space.panel) / KEYS_ACROSS))
        PixelDialog(title, width = KEYS_ACROSS * key + Space.panel + Space.panel, close = close, closeEnabled = !busy, outsideCloses = field.text.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(ui(Space.row))) {
                // The field over the first eight keys, Send over the rest.
                Row(Modifier.width(ui(KEYS_ACROSS * key))) {
                    Box(
                        Modifier.padding(ui(Space.line)).size(ui(FIELD_KEYS * key - Space.line - Space.line), ui(row - Space.line - Space.line))
                            .pixelPanel(fill = theme.ink, pressed = true),
                        contentAlignment = Alignment.CenterStart,
                    ) { Line(field, busy) }
                    Cap(TypeKey.Send, (KEYS_ACROSS - FIELD_KEYS) * key, row, busy, press)
                }
                // The five rows, every key's edge on a half-key line.
                Column(Modifier.width(ui(KEYS_ACROSS * key))) {
                    for (r in ROWS) Row(Modifier.padding(start = ui(r.inset * key))) {
                        for ((k, wide) in r.keys) Cap(k, wide * key, row, busy, press)
                    }
                }
            }
        }
    }
}

/** What's typed, in the display capitals, the block cursor where the next letter goes. */
@Composable
private fun Line(field: TypeField, busy: Boolean) {
    val theme = LocalTheme.current
    val ink = if (busy) theme.muted else theme.cream
    Row(Modifier.padding(horizontal = ui(Space.row)), verticalAlignment = Alignment.CenterVertically) {
        PixelText(field.beforeCursor, face = PixelFace.Display, color = ink, maxLines = 1, softWrap = false)
        BlinkCursor(Modifier.padding(horizontal = ui(Space.line)))
        PixelText(field.afterCursor, face = PixelFace.Display, color = ink, maxLines = 1, softWrap = false)
    }
}

/** One key, `width` pixels wide (its keys times the key's width): a bevelled cap a pixel inside its cell on every side, so two caps
 *  are two pixels apart and every cell's edge is on the grid. The whole cell is the touch, not
 *  only the cap. */
@Composable
private fun Cap(key: TypeKey, width: Float, row: Float, busy: Boolean, press: (TypeKey) -> Unit) {
    val theme = LocalTheme.current
    val send = key == TypeKey.Send
    val ink = if (send) theme.ink else theme.cream
    PixelKey(
        fill = if (send) theme.amber else theme.raised, light = if (send) theme.amber.lifted(SEND_LIFT) else theme.edgeLight,
        dark = if (send) theme.amberDark else theme.edgeDark, shadow = if (send) theme.amberDark else theme.edgeDark,
        enabled = !busy, margin = Space.line,
        onClick = { Sfx.play(if (send) Sfx.Confirm else Sfx.Tap); press(key) },
    ) {
        // The cap's face: the cell less its margin, and less the pixel its shadow takes below.
        Box(Modifier.size(ui(width - Space.line - Space.line), ui(row - Space.line - Space.line - Space.line)), contentAlignment = Alignment.Center) {
            when (key) {
                is TypeKey.Char -> if (key.c == ' ') Word("Space", ink) else PixelText(key.c.toString(), face = PixelFace.Display, color = ink)
                TypeKey.Left -> PixelIcon("key-left", color = ink)
                TypeKey.Right -> PixelIcon("key-right", color = ink)
                TypeKey.Backspace -> PixelIcon("key-back", color = ink)
                TypeKey.Clear -> Word("Clear", ink)
                TypeKey.Send -> Word("Send", ink)
            }
        }
    }
}

/** A key with a word on it: small capitals, as a `caps` PixelButton's. */
@Composable
private fun Word(text: String, ink: Color) = PixelText(text.uppercase(), face = PixelFace.Ui, color = ink, maxLines = 1, softWrap = false)

/** Ten whole keys across: as wide as the in-play dialogs. */
private const val KEYS_ACROSS = 10f
/** A key's width, in pixels, where the room allows: ten across are as wide as the in-play dialogs. */
private const val KEY = Space.wideDialog / KEYS_ACROSS
/** The field is over the first eight keys; Send over the rest. */
private const val FIELD_KEYS = 8f
/** A row's height: as tall as the screen allows between these, so the keys are a comfortable
 *  touch on a short screen without filling a tall one. */
private const val ROW_MIN = 16f
private const val ROW_MAX = 26f
/** What the box takes above the field: its title bar and its padding. */
private const val BOX_CHROME = PixelFonts.GRID + Space.row + Space.row + Space.panel + Space.panel
/** The least of the game left showing above the box. */
private const val ABOVE = Space.header
/** Send's bevel highlight, as a primary PixelButton's. */
private const val SEND_LIFT = 0.5f

private class KeyRow(val inset: Float, val keys: List<Pair<TypeKey, Float>>)
private fun chars(s: String) = s.map { TypeKey.Char(it) as TypeKey to 1f }
private val ROWS = listOf(
    KeyRow(0f, chars("1234567890")),
    KeyRow(0f, chars("QWERTYUIOP")),
    KeyRow(0.5f, chars("ASDFGHJKL")),
    KeyRow(0f, listOf(TypeKey.Left to 1f) + chars("ZXCVBNM") + listOf(TypeKey.Right to 1f, TypeKey.Backspace to 1f)),
    KeyRow(0f, listOf(TypeKey.Char('\'') to 1f, TypeKey.Char('.') to 1f, TypeKey.Char('-') to 1f, TypeKey.Char(' ') to 4f, TypeKey.Clear to 3f)),
)
/** Every character the keys type: each must make a GameKey (FoldersTest, `-sync-test`'s twin, holds
 *  the two lists together). */
val typeBoxCharacters: List<Char> get() = ROWS.flatMap { r -> r.keys.mapNotNull { (it.first as? TypeKey.Char)?.c } }
