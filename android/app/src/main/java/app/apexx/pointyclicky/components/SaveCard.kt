// Twin: SaveCard.swift, PlayChrome.swift (SaveThumb)
package app.apexx.pointyclicky.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveSlot

/** A save as a moment in the story (12 Nov 2026): every save, rewind point and Continue
 *  shows one. The % is the walkthrough's; the line the latest done step's; the place the game's
 *  own name for it. Everything comes from the save's own journal (SaveStory). */
@Composable
fun SaveCard(
    save: SaveSlot, heading: String, modifier: Modifier = Modifier, headingIsGame: Boolean = false, headingAccent: Boolean = false,
    picture: Bitmap? = null,
    showsPicture: Boolean = false, showsPercent: Boolean = true, showsWhen: Boolean = true, action: (() -> Unit)? = null,
) {
    val theme = LocalTheme.current
    val story = save.story
    PixelVStack(modifier, alignment = Alignment.Start, spacing = Space.row) {
        PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = Space.gap) {
            if (showsPicture) SaveThumb(picture, icon = SaveFiles.icon(save.kind))
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.tight) {
                PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = Space.gap) {
                    // The words take what the % leaves (two weighted pieces would split the row in half).
                    PixelText(if (headingIsGame) heading.uppercase() else heading, Modifier.weight(1f),
                        face = if (headingIsGame) PixelFace.Display else PixelFace.Small, color = if (headingIsGame) theme.cream else if (headingAccent) theme.amber else theme.muted)
                    // One measure everywhere (Format.percent): only for walkthrough games, never 0%.
                    if (showsPercent && story?.walkthrough == true && save.progressPercent > 0)
                        PixelText("${save.progressPercent}% COMPLETE", face = PixelFace.Small, color = theme.cyan, softWrap = false)
                }
                story?.placeLine?.let { PixelText(it, face = PixelFace.Small, color = theme.cyan) }
            }
        }
        story?.line?.let { PixelText(it, color = theme.cream) }
        if (showsWhen || action != null) PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
            if (showsWhen) PixelText(saveWhen(save), Modifier.weight(1f), face = PixelFace.Small, color = theme.muted)
            else PixelSpacer()
            if (action != null) PixelButton("Rewind to here", style = PixelButtonStyle.Secondary, label = "Rewind to here, load this save", action = action)
        }
    }
}

/** "Saved 1d ago · 2h 14m into the game". */
fun saveWhen(save: SaveSlot): String {
    val saved = "Saved ${Format.date(save.date)}"
    return if (save.playTime > 0) "$saved · ${Format.intoGame(save.playTime)}" else saved
}

/** SaveThumb's two sizes, in pixels (PlayChrome.swift's `size` and `largeSize`). */
object SaveThumbSize {
    const val W = 32f; const val H = 20f
    const val LARGE_W = 64f; const val LARGE_H = 40f
}

/** A save's thumbnail: the 320×200 frame at a tenth (a fifth when large), one image pixel a UI pixel. */
@Composable
fun SaveThumb(image: Bitmap?, icon: String? = null, accent: Boolean = false, large: Boolean = false) {
    val theme = LocalTheme.current
    val w = if (large) SaveThumbSize.LARGE_W else SaveThumbSize.W; val h = if (large) SaveThumbSize.LARGE_H else SaveThumbSize.H
    Box(Modifier.pixels(w, h).background(theme.ink).border(ui(1f), theme.edgeDark), contentAlignment = Alignment.Center) {
        if (image != null) {
            val small = remember(image, w) { Bitmap.createScaledBitmap(image, w.toInt(), h.toInt(), true).asImageBitmap() }
            Image(small, null, Modifier.pixels(w, h), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
        } else if (icon != null) PixelIcon(icon, color = if (accent) theme.amber else theme.dim)
    }
}
