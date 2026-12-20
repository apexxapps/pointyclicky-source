// Twin: SourceDots.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixels

/** What an answer from NudgeAI had behind it, said in two dots at the right of its title bar, in
 *  binary (19 Dec 2026: "nerdy", and so he always knows what he's judging): [ ][■] the least,
 *  [■][ ] written live from the walkthrough, [■][■] written ahead and checked. The same three on the
 *  recap and on a hint. */
enum class AnswerSource(val raw: Int) {
    /** A recap from the save alone (no walkthrough); a hint the walkthrough's own line, NudgeAI having failed. */
    Least(1),
    /** Written live by NudgeAI, with the walkthrough to go on. */
    Live(2),
    /** Written ahead and checked: a stored story, a stored ladder's rung. */
    Written(3);

    companion object {
        /** A hint's, from the server's word for where it came from (its reply's `model`). */
        fun of(model: String?): AnswerSource = when (model) {
            "stored" -> Written
            "solution" -> Least
            else -> Live
        }
    }
}

/** The two dots (hidden from TalkBack, as iOS's from VoiceOver). */
@Composable
fun SourceDots(source: AnswerSource, color: Color, modifier: Modifier = Modifier) {
    PixelHStack(modifier.clearAndSetSemantics {}, spacing = Space.tight) {
        Dot(source.raw and 2 != 0, color)
        Dot(source.raw and 1 != 0, color)
    }
}

/** Four pixels: an empty one's hole is two, plain at a glance beside a full one. */
@Composable
private fun Dot(on: Boolean, color: Color) {
    val px = LocalPx.current
    Box(Modifier.pixels(width = DOT, height = DOT).drawBehind {
        if (on) { drawRect(color); return@drawBehind }
        val line = px * Space.line
        drawRect(color, Offset.Zero, Size(size.width, line))
        drawRect(color, Offset(0f, size.height - line), Size(size.width, line))
        drawRect(color, Offset(0f, line), Size(line, size.height - 2 * line))
        drawRect(color, Offset(size.width - line, line), Size(line, size.height - 2 * line))
    })
}

/** A dot's side: two `tight` steps (iOS's `Space.tight * 2`). */
private const val DOT = Space.tight * 2
