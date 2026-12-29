// Twin: FoundList.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.apexx.pointyclicky.components.ConfirmDialog
import app.apexx.pointyclicky.components.OverlayKind
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelCheckbox
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.TickChoice
import app.apexx.pointyclicky.components.TickFooter
import app.apexx.pointyclicky.components.TickList
import app.apexx.pointyclicky.components.TickRow
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.DownloadCandidate
import app.apexx.pointyclicky.services.Downloads
import app.apexx.pointyclicky.services.FolderCheck
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

private enum class Status { Ready, Owned, Unknown, Arriving }

/** Check a folder's list: what the player picked (a folder, or files: SAF's content URIs), each row
 *  named in our words, ticked if it's a game ready to come in. Nothing is opened to build it; the
 *  game's own files confirm it on import. (iOS's "in iCloud" rows have no twin: SAF's providers
 *  hand over the bytes themselves.) */
@Composable
fun FoundList(picked: List<Uri>, folder: Boolean, close: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(listOf<DownloadCandidate>()) }
    var ticked by remember { mutableStateOf(setOf<String>()) }
    var tidy by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf<Installs.Stage?>(null) }
    var deleting by remember { mutableStateOf<DownloadCandidate?>(null) }

    /** One folder picked: its name. Files: "what you picked". */
    val place = if (folder && picked.size == 1) folderName(picked[0]) else "what you picked"
    val title = if (place == "what you picked") "What you picked" else "In $place"

    fun status(c: DownloadCandidate): Status = when {
        c.growing -> Status.Arriving
        c.game?.let(library::isOnDevice) == true -> Status.Owned
        c.game == null && c.kind !in setOf(DownloadCandidate.Kind.Pkg, DownloadCandidate.Kind.Windows, DownloadCandidate.Kind.Linux) -> Status.Unknown
        else -> Status.Ready
    }
    // Every look at what was picked asks its provider (a card, a cloud drive), so it is never made on
    // the main thread: FolderCheck.scan runs on Dispatchers.IO and the list waits for it (Saf; Play's
    // ANRs in FolderCheck and Saf.size, 1.5.0–1.9.1). `again` asks for a look now (after a delete, or
    // an import that left rows), restarting the loop; what to delete goes with it, off the main thread too.
    var again by remember { mutableIntStateOf(0) }
    var toDelete by remember { mutableStateOf<DownloadCandidate?>(null) }
    suspend fun load() { items = FolderCheck.scan(picked); ticked = items.filter { status(it) == Status.Ready }.map { it.id }.toSet() }
    /** Looks again without losing the player's choices; a file just become ready is ticked for them.
     *  The ticks are read after the look, never before it: the scan suspends (Dispatchers.IO), and a tick
     *  made while it ran was lost to a copy taken first (iOS's scan runs where it's called, so it can't be;
     *  Twin's discs flow, 28 Dec 2026: Select all, then Install, installed nothing). */
    suspend fun refreshKeepingTicks() {
        val wasReady = items.filter { status(it) == Status.Ready }.map { it.id }.toSet()
        val found = FolderCheck.scan(picked)
        if (importing) return
        items = found
        val ids = items.map { it.id }.toSet()
        val nowReady = items.filter { status(it) == Status.Ready }.map { it.id }.toSet()
        ticked = ticked.intersect(ids) + (nowReady - wasReady)
    }
    LaunchedEffect(again) {
        toDelete?.let { d -> toDelete = null; withContext(Dispatchers.IO) { Downloads.delete(d) } }
        load()
        // Opened on purpose, so it stays current while it's up.
        while (true) { delay(2000); if (!importing) refreshKeepingTicks() }
    }

    fun row(c: DownloadCandidate): TickRow {
        val st = status(c)
        val (line, ink) = when (st) {
            Status.Ready -> "${c.kind.label} · ${c.sizeLabel}" to theme.muted
            Status.Owned -> "Installed" to theme.amber
            Status.Unknown -> "not a game we recognise · tick to try" to theme.dim
            Status.Arriving -> "arriving… ${c.arrivingLabel}" to theme.cyan
        }
        return TickRow(c.id, c.game, c.game?.shortTitle ?: c.name, line, ink, tickable = st != Status.Arriving,
            bytes = c.bytes.takeIf { it > 0 }, delete = { deleting = c }, deleteLabel = "Delete ${c.name}")
    }
    val choice = TickChoice(items.map(::row), ticked, { ticked = it }, busy = importing,
        busyLabel = stage?.caption() ?: "Installing…") { ids ->
        if (!importing) {
            importing = true; stage = null
            val chosen = items.filter { it.id in ids }
            AppWork.launch("Check a folder import") {
                val out = FolderCheck.add(chosen, tidy, library) { stage = it }
                importing = false; stage = null
                if (out.failed.isEmpty()) close() else again++
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(if (deleting != null) Modifier.clearAndSetSemantics {} else Modifier) {
            Overlay {
                PixelDialog(title, kind = OverlayKind.Sheet,
                    footer = if (items.isEmpty() || choice.tickable.isEmpty()) null else ({ TickFooter(choice) }), close = close) {
                    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                        if (items.isEmpty()) PixelText("No games, zips, installers or disc images in $place.", color = theme.muted)
                        else TickList(choice) {
                            PixelHStack(spacing = Space.gap) {
                                PixelCheckbox(tidy, { tidy = it })
                                PixelText("Delete the originals once they're in", face = PixelFace.Small, color = theme.muted)
                            }
                        }
                    }
                }
            }
        }
        deleting?.let { d ->
            ConfirmDialog("Delete it?", "${d.name} goes from your phone. There is no undo.", keep = "Keep it", deed = "Delete", icon = "trash",
                cancel = { deleting = null }) { toDelete = d; Sfx.play(Sfx.Back); again++; deleting = null }
        }
    }
}

/** A picked folder's own name (a tree URI's last path segment). */
private fun folderName(uri: Uri): String =
    (if (uri.scheme == "file") uri.lastPathSegment else null) ?: runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':').substringAfterLast('/') }.getOrNull()?.ifEmpty { null } ?: "what you picked"
