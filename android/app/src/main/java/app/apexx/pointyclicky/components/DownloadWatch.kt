// Twin: DownloadWatch.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.InstallOrigin
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.services.downloadBytes
import kotlinx.coroutines.delay

/** The GOG screen's live panel, one panel through the whole wait: the game's box, what's
 *  happening, and a strip of pixel cells. Watching: cyan, a scanner sweeping. Found: amber, the
 *  strip fills and holds, with Install under it. Ready: PLAY NOW. With a GOG account the wait is on
 *  the GOG library: watchingGOG, then fromGOG (the install's own bar). (Android has no Downloads
 *  watch, DECISIONS.md Q5: the file is picked, so Arriving never shows; it's kept for the twin.) */
sealed class WatchStage {
    data object Watching : WatchStage()
    data class Arriving(val sofar: String) : WatchStage()
    data class Found(val size: String) : WatchStage()
    data class Grabbing(val stage: Installs.Stage?) : WatchStage()
    data object Ready : WatchStage()
    data object WatchingGOG : WatchStage()
    data class FromGOG(val stage: Installs.Stage) : WatchStage()
}

/** `file`: a picked file that doesn't say it's this game (nor any game of ours): named as itself,
 *  with no box, never as the game the screen is for. What it holds is decided when it goes in
 *  (Installer). King's Quest VII's download read as Broken Sword II on its screen (12 Dec 2026). */
@Composable
fun DownloadWatch(game: Game, stage: WatchStage, file: String? = null, grab: () -> Unit = {}) {
    val theme = LocalTheme.current
    val installing = stage is WatchStage.FromGOG && Installs.stage[game.id] != null
    val watching = stage == WatchStage.Watching || stage == WatchStage.WatchingGOG
    val color = if (watching) theme.cyan else theme.amber
    val icon = when (stage) {
        WatchStage.Watching, WatchStage.WatchingGOG -> "eye"
        is WatchStage.Arriving, is WatchStage.Grabbing, is WatchStage.FromGOG -> "download"
        is WatchStage.Found, WatchStage.Ready -> "check"
    }
    val heading = when (stage) {
        WatchStage.Watching -> "Watching Downloads"; is WatchStage.Arriving -> "Arriving"; is WatchStage.Found -> "Found it"
        is WatchStage.Grabbing -> "Installing"; WatchStage.Ready -> "Ready to play"
        WatchStage.WatchingGOG -> "Watching your GOG library"; is WatchStage.FromGOG -> "From your GOG library"
    }
    // What's landing: the game, or the file that doesn't say it is.
    val named = file ?: game.shortTitle
    val detail = when (stage) {
        WatchStage.Watching -> "${game.shortTitle} appears here the moment it lands."
        is WatchStage.Arriving -> "$named is landing… ${stage.sofar}"
        is WatchStage.Found -> "$named, ${stage.size}, all here."
        is WatchStage.Grabbing -> stage.stage?.caption() ?: "Installing $named…"
        WatchStage.Ready -> "${game.shortTitle} is installed, every file checked."
        WatchStage.WatchingGOG -> "${game.shortTitle} downloads the moment it's yours. GOG can take a minute to show a new purchase."
        is WatchStage.FromGOG -> stage.stage.caption(game.downloadBytes(InstallOrigin.Route.Gog)?.let(Format::bytes))
    }
    val progress = when (stage) { is WatchStage.FromGOG -> stage.stage.bar; is WatchStage.Grabbing -> stage.stage?.bar; else -> null }
    val locked = stage is WatchStage.Found || stage == WatchStage.Ready
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        PixelHStack(alignment = Alignment.Top, spacing = Space.gap) {
            if (file == null) Box(Modifier.pixelShadow(depth = 1f)) { EndStamped(game, small = true) { PixelImage(game.smallCover) } }
            PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
                PixelHStack(spacing = Space.tight) { PixelIcon(icon, color = color); PixelText(heading, color = color) }
                if (!installing) PixelText(detail, face = PixelFace.Small, color = theme.muted)
            }
        }
        // A download from GOG is the one download bar, stop and all; the moving light is for
        // waiting on something that isn't ours to stop.
        if (installing) InstallBar(game)
        else CellStrip(color, if (watching) theme.cyanDark else theme.amberDark, locked, progress)
        when (stage) {
            is WatchStage.Found -> PixelButton("Install", icon = "download", style = PixelButtonStyle.Primary, fullWidth = true, big = true, action = grab)
            is WatchStage.Grabbing -> PixelButton("Installing…", icon = "download", style = PixelButtonStyle.Primary, fullWidth = true, big = true) {}
            WatchStage.Ready -> PixelButton("PLAY NOW", trailing = "chevron-right", style = PixelButtonStyle.Primary, fullWidth = true, big = true, action = grab)
            else -> {}
        }
    }
}

/** A row of pixel cells. Unlocked: a bright head runs back and forth with a two-cell trail.
 *  Locked: the cells fill left to right and stay lit. Stepped, never smooth. */
@Composable
private fun CellStrip(color: Color, trail: Color, locked: Boolean, progress: Double?) {
    val theme = LocalTheme.current; val px = LocalPx.current
    val still = reduceMotion()
    BoxWithConstraints(Modifier.fillMaxWidth().pixels(height = CELL).clearAndSetSemantics {}) {
        val count = maxOf(8, (constraints.maxWidth / (px * (CELL + GAP))).toInt())
        var head by remember { mutableIntStateOf(0) }
        var step by remember { mutableIntStateOf(1) }
        var filled by remember { mutableIntStateOf(0) }
        LaunchedEffect(count, locked) {
            if (still) { filled = if (locked) count else 0; head = 0; return@LaunchedEffect }
            if (locked) {
                filled = 0
                while (filled < count) { delay(18); filled += 1 }
                return@LaunchedEffect
            }
            while (true) {
                delay(60)
                if (head + step >= count || head + step < 0) step = -step
                head += step
            }
        }
        fun shade(i: Int): Color {
            if (progress != null) return if (i < (progress.coerceIn(0.0, 1.0) * count).toInt()) color else theme.raised
            if (locked) return if (i < filled) color else theme.raised
            if (i == head) return color
            val behind = (head - i) * step
            return if (behind == 1 || behind == 2) trail else theme.raised
        }
        app.apexx.pointyclicky.design.PixelHStack(spacing = GAP) {
            for (i in 0 until count) Box(Modifier.pixels(CELL, CELL).background(shade(i)))
        }
    }
}
private const val CELL = 3f
private const val GAP = 1f
