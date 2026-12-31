// Twin: CodeBoxes.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import app.apexx.pointyclicky.cast.CastPair
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixels

/** The pairing code (docs/tv/POC.md): four boxes like the TV's, one capital letter in each
 *  (CastPair.letters). `CodeCells` draws them; `CodeBoxes` types into them. Outside a game, so the system
 *  keyboard types it (docs/DESIGN.md, "Typing into a game"), into the app's one text field
 *  (PixelTextField), kept out of sight: the boxes show what it holds, the next box lit; typing fills them
 *  in capitals, backspace goes back, a pasted code fills all four. */
@Composable
fun CodeCells(code: String, next: Int? = null) {
    val theme = LocalTheme.current
    PixelHStack(spacing = Space.gap) {
        for (i in 0 until CastPair.LENGTH) {
            val lit = i == next
            Box(Modifier.pixels(CODE_BOX, CODE_BOX).pixelPanel(fill = theme.ink, light = if (lit) theme.amber else null, dark = if (lit) theme.amber else null, pressed = true),
                contentAlignment = Alignment.Center) {
                PixelText(code.getOrNull(i)?.toString() ?: " ", face = PixelFace.Display, color = theme.amber)
            }
        }
    }
}
/** A box's side, in UI pixels: a display letter and the panel's pad round it. */
private const val CODE_BOX = 24f

@Composable
fun CodeBoxes(code: String, onChange: (String) -> Unit, onSubmit: () -> Unit = {}) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clickable(remember { MutableInteractionSource() }, null) { runCatching { focus.requestFocus() } }
            .clearAndSetSemantics {
                contentDescription = TVWords.CODE_SPOKEN
                stateDescription = if (code.isEmpty()) TVWords.CODE_EMPTY else code.toList().joinToString(" ")
            },
    ) {
        Box(Modifier.matchParentSize().alpha(0f).onFocusChanged { focused = it.hasFocus }) {
            PixelTextField(code, { onChange(CastPair.cleaned(it)) }, caps = true, onSubmit = onSubmit, focus = focus)
        }
        CodeCells(code, next = if (focused) minOf(code.length, CastPair.LENGTH - 1) else null)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
