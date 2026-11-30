// Twin: Fill.swift
package app.apexx.pointyclicky.design

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.floor

/** How much of something counted in whole steps (a bar's blocks, an icon's or a cover's rows) a
 *  fill lights. Anything started shows: a sliver lights the first step, so 1% never looks like
 *  nothing; 0 stays empty. The download bar, the Library tab's icon and a cover coming in all ask here. */
object Fill {
    fun lit(count: Int, fill: Double): Int {
        val f = if (fill.isFinite()) fill.coerceIn(0.0, 1.0) else 0.0
        return if (f > 0) maxOf(1, floor(count * f).toInt()) else 0
    }
}

/** A picture filling from the bottom up (a cover coming in, the Library tab's icon): `lit`, the
 *  coloured copy, laid over `base` and shown `rows` pixels up from the bottom. */
@Composable
fun FillingFromBottom(rows: Int, base: @Composable () -> Unit, lit: @Composable () -> Unit) {
    val px = LocalPx.current
    Box(contentAlignment = Alignment.BottomCenter) {
        base()
        Box(Modifier.clipToBounds().drawWithContent {
            val h = rows * px
            clipRect(0f, size.height - h, size.width, size.height) { this@drawWithContent.drawContent() }
        }) { lit() }
    }
}

