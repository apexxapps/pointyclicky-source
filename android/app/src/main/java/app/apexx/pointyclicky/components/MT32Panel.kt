// Twin: MT32Panel.swift, MT32OfferDialog.swift
package app.apexx.pointyclicky.components

import app.apexx.pointyclicky.app.AppWork
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.tapRow
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.MT32
import app.apexx.pointyclicky.services.MT32Harvest
import app.apexx.pointyclicky.services.MT32Outcome
import app.apexx.pointyclicky.services.MT32Slot
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.launch

/** Setup › MT-32 sound (12 Nov 2026): what the MT-32 is, one button that takes anything
 *  (files, a folder, a zip), and two boxes that show what was kept. The choosing is MT32's. */
@Composable
fun MT32Panel(askRemove: (MT32Slot) -> Unit) {
    val theme = LocalTheme.current
    val scope = rememberCoroutineScope()
    val mt32 = MT32
    var said by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    fun report(outcome: MT32Outcome) {
        outcome.problem?.let { said = it to true; Sfx.play(Sfx.Error); return }
        if (outcome is MT32Outcome.Found) {
            said = if (outcome.better) null else "Nothing better than the files already here." to false
            Sfx.play(if (outcome.better) Sfx.Confirm else Sfx.Tap)
        }
    }
    // Several at once (Twin's mapping: SAF, ACTION_OPEN_DOCUMENT, multiple); zips are read in place.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) AppWork.launch("MT-32 add") { report(mt32.add(uris)) }
    }
    val pick = { if (!mt32.busy) { said = null; picker.launch(arrayOf("*/*")) } }
    // What the installed games hold, looked at again whenever Setup's pair changes.
    LaunchedEffect((mt32.rom(MT32Slot.Control)?.sha1 ?: "-") + "|" + (mt32.rom(MT32Slot.Pcm)?.sha1 ?: "-")) { MT32Harvest.refresh() }

    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("MT-32 sound")
        PixelText("Many classic soundtracks were written for the Roland MT-32, a sound module of the day, and the games still carry that version of their music. PointyClicky plays it in every game that has one, with two files from an MT-32 or CM-32L you own: its control file and its sound file.",
            color = theme.muted)
        // The private collection's own pair first, above the do-it-yourself route (12 Nov 2026).
        if (Extras.unlocked && !mt32.ready) {
            PixelButton(if (mt32.busy) "Downloading…" else "From Si's private collection", icon = "download", style = PixelButtonStyle.Download, fullWidth = true, caps = true) {
                if (!mt32.busy) { said = null; AppWork.launch("MT-32 private download") { report(mt32.downloadFromPrivateCollection()) } }
            }
        }
        // Files the games came with that beat Setup's: the offer's Keep, here too.
        val found = MT32Harvest.inGames
        if (found != null && !mt32.goldStandard) {
            PixelText(found.setupLine, color = theme.cream)
            PixelButton(if (mt32.busy) "Adding…" else "Use them for every game", icon = "plus", style = PixelButtonStyle.Secondary, fullWidth = true) {
                if (!mt32.busy) { said = null; AppWork.launch("MT-32 use in games") { MT32Harvest.useInGames() } }
            }
        }
        PixelButton(if (mt32.busy) "Looking…" else "Add MT-32 files", icon = "folder", style = PixelButtonStyle.Secondary, fullWidth = true, action = pick)
        PixelText("Pick the files, a folder or a zip: PointyClicky finds the right two and keeps only those.", face = PixelFace.Small, color = theme.muted)
        RomBox(MT32Slot.Control, pick, askRemove)
        RomBox(MT32Slot.Pcm, pick, askRemove)
        if (mt32.ready) {
            val best = mt32.goldStandard
            PixelHStack(alignment = Alignment.Top, spacing = Space.gap) {
                QualityMark(best)
                PixelText(if (best) "The best MT-32 sound there is, on for every game that uses it." else "MT-32 sound is on for every game that uses it.", color = theme.cream)
            }
            if (!best) PixelText("A CM-32L pair (control 1.02) would be the gold standard.", face = PixelFace.Small, color = theme.muted)
        } else mt32.missing?.let { PixelText(it, face = PixelFace.Small, color = theme.cream) }
        said?.let { (text, bad) -> PixelText(text, face = PixelFace.Small, color = if (bad) theme.red else theme.muted) }
    }
}

/** One kept file: what it is and a tick, or a well while there's none. Tap to pick again; the bin removes it. */
@Composable
private fun RomBox(slot: MT32Slot, pick: () -> Unit, askRemove: (MT32Slot) -> Unit) {
    val theme = LocalTheme.current
    val rom = MT32.rom(slot)
    val label = slot.label
    // The button is the whole box but the bin: its pad inside the touch, a row at least TAP_ROW_LEAST tall (tapRow).
    PixelHStack(Modifier.fillMaxWidth().pixelPanel(fill = if (rom == null) theme.edgeDark else theme.raised, pressed = rom == null), spacing = 0f) {
        val spoken = rom?.let { "$label: ${it.name}, in place" } ?: "$label: not yet. Add MT-32 files"
        PixelHStack(Modifier.weight(1f).clickable { if (!MT32.busy) { Sfx.play(Sfx.Tap); pick() } }
            .clearAndSetSemantics { contentDescription = spoken; onClick { pick(); true } }.tapRow().pad(Space.row), spacing = Space.gap) {
            PixelText(rom?.let { "$label: ${it.name}" } ?: "$label: not yet", color = if (rom == null) theme.muted else theme.cream)
            if (rom != null) QualityMark(false)   // the files: valid; the star is the pair's, on the line below
            PixelSpacer()
        }
        if (rom != null) PixelButton("", Modifier.pad(Edges.Vertical, Space.row).pad(Edges.Trailing, Space.row), icon = "trash", style = PixelButtonStyle.Destructive, label = "Remove the ${slot.file}") { askRemove(slot) }
    }
}

/** The MT-32 files a game came with, offered for every game (MT32Harvest): "Not now" or keep. It
 *  waits for the answer (no ✕: nothing outside it closes it). RootView shows it on the shelf only,
 *  never over a game. */
@Composable
fun MT32OfferDialog(offer: MT32Harvest.Offer) {
    val theme = LocalTheme.current
    val scope = rememberCoroutineScope()
    Overlay {
        PixelDialog("MT-32 sound", footer = {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelButton(offer.keep, style = PixelButtonStyle.Primary, fullWidth = true) { AppWork.launch("MT-32 keep") { MT32Harvest.keep() } }
                PixelButton("Not now", style = PixelButtonStyle.Secondary, fullWidth = true) { MT32Harvest.notNow() }
            }
        }) { PixelText(offer.message, color = theme.cream) }
    }
}
