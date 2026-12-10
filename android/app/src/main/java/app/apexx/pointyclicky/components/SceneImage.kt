// Twin: HeroCard.swift (SceneImage, SceneWithBox)
package app.apexx.pointyclicky.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.ui
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A save's scene as wide as it is given, crisp: each picture pixel a whole number of screen
 *  pixels (the fewest that fill the width), cropped to `room` of its height (the verb bar off;
 *  Game.room: shown from its top; 1, all of it, centred) and to a banner (Wide.sceneHeight; a game's
 *  details, Wide.detailsScene). */
@Composable
fun SceneImage(picture: Bitmap, modifier: Modifier = Modifier, room: Float = 1f, banner: Float = Wide.sceneHeight) {
    val alignment = if (room < 1f) Alignment.TopCenter else Alignment.Center
    val px = LocalPx.current; val theme = LocalTheme.current; val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()                                   // device pixels
        val dots = max(1f, ceil(width / picture.width))                              // device pixels per picture pixel
        val drawnW = picture.width * dots; val drawnH = picture.height * dots
        val height = min(drawnH * room, width * banner)
        val image = remember(picture) { picture.asImageBitmap() }
        Box(
            Modifier.fillMaxWidth().height(with(density) { (floor(height / px + 0.5f) * px).toDp() }).clipToBounds()
                .border(ui(1f), theme.edgeDark),
            contentAlignment = alignment,
        ) {
            Image(image, null, Modifier.requiredSize(with(density) { drawnW.roundToInt().toDp() }, with(density) { drawnH.roundToInt().toDp() }),
                contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
        }
    }
}

/** The recurring pattern (docs/STYLE.md, the shared components): a scene with the box over its foot,
 *  `pad` in from the scene's left and dropping `below` pixels under it, and the words beside the box
 *  under the scene, as tall as the box's drop at least (`least` more where the words want a little
 *  air). Home's hero (HeroCard), the first launch's cards (FirstAdventure) and a game's details
 *  (DetailsHeader). */
@Composable
fun SceneWithBox(pad: Float, below: Float, least: Float = 0f, scene: @Composable BoxScope.() -> Unit,
                 box: @Composable () -> Unit, words: @Composable () -> Unit) {
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = 0f) {
        Box(Modifier.fillMaxWidth()) {
            scene()
            Box(Modifier.align(Alignment.BottomStart).pad(Edges.Leading, pad).offset(y = ui(below))) { box() }
        }
        // iOS's `.pad(.top).frame(minHeight:)`: the frame is outside the padding, so the least height
        // counts it (Compose's chain reads outward the other way: heightIn first, then the padding).
        Box(Modifier.fillMaxWidth().heightIn(min = ui(below + least)).pad(Edges.Leading, besideBox(pad)).pad(Edges.Top, pad)) { words() }
    }
}
