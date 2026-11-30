// Twin: SettingsView.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.PlatformWords
import app.apexx.pointyclicky.components.ConfirmDialog
import app.apexx.pointyclicky.components.LocalOpenRoute
import app.apexx.pointyclicky.components.MT32Panel
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelCheckbox
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.PixelRow
import app.apexx.pointyclicky.components.PixelTextField
import app.apexx.pointyclicky.components.ScreenTitle
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelGap
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.MT32
import app.apexx.pointyclicky.services.MT32Slot
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.launch

/** Setup: the small, plain screen behind the cog. About and the links the store wants, the
 *  version, MT-32 sound, a wipe, and the Apexx Apps mark at the bottom. Seven taps on the mark ask
 *  for a password, which the server checks (Extras). `focusMT32`: opened at MT-32 sound (a game's
 *  page links to it). */
@Composable
fun SettingsView(focusMT32: Boolean = false, back: () -> Unit) {
    val library = LocalLibrary.current
    val scope = rememberCoroutineScope()
    var askingCode by rememberSaveable { mutableStateOf(false) }
    var confirmWipe by rememberSaveable { mutableStateOf(false) }
    var gogStep by remember { mutableStateOf<GOGStep?>(null) }
    var removingROM by remember { mutableStateOf<MT32Slot?>(null) }
    val scroll = rememberScrollState()
    var mt32Top by remember { mutableIntStateOf(-1) }
    // Once the page is laid out: to MT-32 sound (ScrollViewReader's scrollTo).
    LaunchedEffect(mt32Top) { if (focusMT32 && mt32Top >= 0) scroll.animateScrollTo(mt32Top) }
    LaunchedEffect(Unit) {                                       // dev: GOG's sign-in, or the owned list
        if (DevArgs.has("-gog-signin")) gogStep = GOGStep.SignIn
        if (DevArgs.has("-gog-library")) gogStep = GOGStep.Library
    }
    val previewPrice = if (BuildConfig.DEBUG) Plus.previewPrice else null
    val covered = askingCode || removingROM != null || confirmWipe || gogStep != null

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)) {
            PixelVStack(Modifier.fillMaxWidth().verticalScroll(scroll).pad(Edges.Horizontal, Space.screen).pad(Edges.Top, Space.header),
                alignment = Alignment.Start, spacing = Space.screen) {
                ScreenTitle("Setup")
                Box(Modifier.fillMaxWidth().pixelCard()) { GOGPanel { gogStep = it } }
                // Always there outside a debug build: Amya's 2.3 rejection was a subscription the reviewer couldn't find.
                if (Plus.price != null || Plus.active || !Plus.isDebug || previewPrice != null) PlusCard(previewPrice)
                if (BuildConfig.DEBUG) DevFree()
                Box(Modifier.fillMaxWidth().pixelCard().onGloballyPositioned { mt32Top = it.positionInParent().y.toInt() }) {
                    MT32Panel { removingROM = it }
                }
                About()
                StartOver { confirmWipe = true }
                Apexx { askingCode = true }
                PixelGap(Space.screen)
            }
        }
        if (askingCode) CodePrompt { askingCode = false }
        removingROM?.let { slot ->
            ConfirmDialog("Remove the ${slot.file}?", PlatformWords.MT32_REMOVE_NOTE,
                deed = "Remove", keep = "Keep it", icon = "trash", cancel = { removingROM = null }) {
                MT32.remove(slot); Sfx.play(Sfx.Confirm); removingROM = null
            }
        }
        if (confirmWipe) ConfirmDialog(
            "Reset to a fresh install?",
            "Deletes every game, save, journal and setting on this phone, as if PointyClicky had just been installed. There is no undo.",
            keep = "Don't reset", deed = "Go ahead", icon = "trash", cancel = { confirmWipe = false },
        ) {
            AppWork.launch("reset to a fresh install") { library.resetToFreshInstall() }
            Sfx.play(Sfx.Confirm); confirmWipe = false; back()
        }
        gogStep?.let { GOGFlow(it) { gogStep = null } }
    }
}

/** PointyClicky+: subscribed (and Manage), or the offer. */
@Composable
private fun PlusCard(previewPrice: String?) {
    val theme = LocalTheme.current
    val scope = rememberCoroutineScope()
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("PointyClicky+")
        if (Plus.active) {
            PixelText(Plus.renews?.let { "Subscribed. Renews ${abbreviated(it)}." } ?: "Subscribed.", color = theme.cream)
            PixelButton("Manage subscription", icon = "external", style = PixelButtonStyle.Secondary, fullWidth = true) { AppWork.launch("manage subscription") { Plus.manage() } }
        } else PlusOffer(previewPrice)
    }
}

/** Debug builds only: try the free week on a phone that has PointyClicky+. */
@Composable
private fun DevFree() {
    val theme = LocalTheme.current
    var testingFree by remember { mutableStateOf(Plus.testingFree) }
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("Developer")
        PixelHStack(spacing = Space.row) {
            PixelCheckbox(testingFree, { testingFree = it; Plus.testingFree = it })
            PixelText("Test as a free player", color = theme.cream)
        }
        PixelText("Debug builds only. NudgeAI treats this phone as if it has no PointyClicky+: three puzzles this week, then the offer.",
            face = PixelFace.Small, color = theme.muted)
    }
}

@Composable
private fun About() {
    val theme = LocalTheme.current; val context = LocalContext.current; val open = LocalOpenRoute.current
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("About PointyClicky")
        PixelRow("Version", if (BuildConfig.DEBUG) "${AppLinks.version} (${AppLinks.build}) · debug" else AppLinks.version)
        // Both through the review sheet (16 Nov 2026): the stars, then the store or a note.
        AboutRow("star", "Rate PointyClicky", "chevron-right") { ReviewAsk.mode = ReviewAsk.Mode.Rate }
        AboutRow("mouth", "Something wrong? Tell us", "chevron-right") { ReviewAsk.mode = ReviewAsk.Mode.Tell }
        AboutRow("info", "What's New", "external") { AppLinks.open(context, AppLinks.page("whatsnew")) }
        AboutRow("bulb", "Support", "external") { AppLinks.open(context, AppLinks.page("support")) }
        AboutRow("lock", "Privacy Policy", "external") { AppLinks.open(context, AppLinks.page("privacy")) }
        AboutRow("disk", "Terms of Use", "external") { AppLinks.open(context, AppLinks.page("terms")) }
        PixelRow("Created by", "Apexx Apps")
        // The engine under every game, credited, and the licences it all comes under.
        PixelText("Built on ScummVM, free software by the ScummVM Team. PointyClicky is free software too, under the GNU GPL.",
            face = PixelFace.Small, color = theme.muted)
        AboutRow("info", "Licences and source code", "chevron-right") { open("licences") }
    }
}

/** One About row: its icon, its words, and where it goes (out of the app, or on). */
@Composable
private fun AboutRow(icon: String, title: String, trailing: String, action: () -> Unit) {
    val theme = LocalTheme.current
    PixelHStack(Modifier.fillMaxWidth().clickable { Sfx.play(Sfx.Tap); action() }.pad(Edges.Vertical, Space.line), spacing = Space.row) {
        PixelIcon(icon, color = theme.amber)
        PixelText(title, color = theme.cream)
        PixelSpacer()
        PixelIcon(trailing, color = theme.dim)
    }
}

@Composable
private fun StartOver(wipe: () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("Start over")
        // No saves between devices on Android (DECISIONS.md, Q2): iOS's iCloud sentence has no twin.
        PixelText("Back to a fresh install: every game, save, journal and setting on this phone goes. Your PointyClicky+ subscription stays.", color = theme.muted)
        PixelButton("Reset to a fresh install", icon = "trash", style = PixelButtonStyle.Ghost, action = wipe)
    }
}

/** The Apexx Apps mark; seven taps ask for the code. */
@Composable
private fun Apexx(ask: () -> Unit) {
    val theme = LocalTheme.current
    var taps by remember { mutableIntStateOf(0) }
    PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
        Box(Modifier.fillMaxWidth().clickable(indication = null, interactionSource = null) {
            taps += 1
            if (taps >= 7) { taps = 0; Sfx.play(Sfx.Pickup); ask() }
        }.semantics { contentDescription = "Apexx Apps"; onClick { taps += 1; if (taps >= 7) { taps = 0; ask() }; true } }.pad(Edges.Vertical, Space.header),
            contentAlignment = Alignment.Center) { PixelIcon("apexx", color = theme.white) }
        PixelText("Made in the UK", face = PixelFace.Small, color = theme.dim)
        Extras.grant?.let { grant ->
            // One line, on one baseline: the server's words and the way to lock it again.
            PixelHStack(spacing = Space.row) {
                PixelText(grant.status, face = PixelFace.Small, color = theme.green)
                PixelButton("Lock", style = PixelButtonStyle.Ghost) { Extras.lock(); Sfx.play(Sfx.Back) }
            }
        }
    }
}

/** The code prompt: a plain field in the dialog. */
@Composable
private fun CodePrompt(close: () -> Unit) {
    val theme = LocalTheme.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf<String?>(null) }
    val submit = {
        val entered = code
        AppWork.launch("private collection code") {
            when (Extras.unlock(entered)) {
                Extras.Answer.Yes -> { Sfx.play(Sfx.Confirm); close(); return@launch }
                Extras.Answer.No -> reply = "No."
                Extras.Answer.Busy -> reply = "Too many tries. Wait a minute."
                Extras.Answer.Offline -> reply = "Can't reach the server."
            }
            Sfx.play(Sfx.Error)
        }
        Unit
    }
    Overlay(dismiss = close) {
        PixelDialog("Code?", footer = {
            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                PixelButton("Never mind", Modifier.weight(1f), style = PixelButtonStyle.Secondary, fullWidth = true, action = close)
                PixelButton("Enter", Modifier.weight(1f), style = PixelButtonStyle.Primary, fullWidth = true, action = submit)
            }
        }) {
            PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                PixelTextField(code, { code = it }, caps = true, onSubmit = submit)
                reply?.let { PixelText(it, face = PixelFace.Small, color = theme.red) }
            }
        }
    }
}

/** A date as iOS's `.formatted(date: .abbreviated, time: .omitted)`: "26 Nov 2026". */
private fun abbreviated(d: java.time.Instant): String =
    java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withZone(java.time.ZoneId.systemDefault()).format(d)
