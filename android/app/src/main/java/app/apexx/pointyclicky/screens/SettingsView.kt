// Twin: SettingsView.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.models.Format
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
import app.apexx.pointyclicky.components.MenuSounds
import app.apexx.pointyclicky.components.WhileYouPlay
import app.apexx.pointyclicky.components.ConfirmDialog
import app.apexx.pointyclicky.components.LanguageWords
import app.apexx.pointyclicky.components.PreferredLanguageButton
import app.apexx.pointyclicky.components.PreferredLanguageDialog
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
import app.apexx.pointyclicky.design.tapRow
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
import app.apexx.pointyclicky.play.TVCast
import app.apexx.pointyclicky.components.TVPairing
import app.apexx.pointyclicky.components.TVPairingPanel
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.MT32
import app.apexx.pointyclicky.services.MT32Slot
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.services.Sfx
import app.apexx.pointyclicky.services.Noticeboard
import app.apexx.pointyclicky.components.UpdateRow
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.launch

/** Setup: the small, plain screen behind the cog. GOG, the preferred game language, While you play, Menu sounds, About and the links the store wants, the
 *  version, MT-32 sound, a wipe, and the Apexx Apps mark at the bottom. Seven taps on the mark ask
 *  for a password, which the server checks (Extras). `focus`: opened at one card, by a notice's board
 *  name (iOS's SettingsView.Focus(board:)): "gog", "language", "controls" (While you play), "purchases",
 *  "mt32" (a game's page links to it) or "about"; the dev flags `-purchases`, `-while-you-play` and
 *  `-about` open it at Your purchases, at While you play and at About PointyClicky. */
@Composable
fun SettingsView(focus: String? = null, back: () -> Unit) {
    val library = LocalLibrary.current
    val scope = rememberCoroutineScope()
    var askingCode by rememberSaveable { mutableStateOf(false) }
    var confirmWipe by rememberSaveable { mutableStateOf(false) }
    var removingROM by remember { mutableStateOf<MT32Slot?>(null) }
    var choosingLanguage by remember { mutableStateOf(false) }
    var pairingTV by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    /** Where each card a focus can name starts on the page, once laid out. */
    val tops = remember { mutableStateMapOf<String, Int>() }
    var playHeight by remember { mutableIntStateOf(0) }
    val want = focus ?: when {
        DevArgs.has("-purchases") -> "purchases"            // dev: Setup, open at PointyClicky+ and Your purchases (with -store-empty: the store giving nothing)
        DevArgs.has("-while-you-play") -> "controls"        // dev: Setup, open at While you play
        DevArgs.has("-about") -> "about"                    // dev: Setup, open at About PointyClicky
        else -> null
    }
    // Once the page is laid out: to the card asked for (ScrollViewReader's scrollTo). dev: `-panel-end`
    // with While you play: that card's foot (its Controls), as iOS's anchor .bottom.
    LaunchedEffect(want?.let { tops[it] }) {
        val top = want?.let { tops[it] } ?: return@LaunchedEffect
        scroll.animateScrollTo(if (want == "controls" && DevArgs.has("-panel-end")) (top + playHeight - scroll.viewportSize).coerceAtLeast(0) else top)
    }
    fun at(name: String) = Modifier.onGloballyPositioned { tops[name] = it.positionInParent().y.toInt() }
    LaunchedEffect(Unit) {                                       // dev: the preferred language's choice
        if (DevArgs.has("-preferred-language")) choosingLanguage = true
    }
    val previewPrice = if (BuildConfig.DEBUG) Plus.previewPrice else null
    val covered = askingCode || removingROM != null || confirmWipe || choosingLanguage || pairingTV

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)) {
            PixelVStack(Modifier.fillMaxWidth().verticalScroll(scroll).pad(Edges.Horizontal, Space.screen).pad(Edges.Top, Space.header),
                alignment = Alignment.Start, spacing = Space.screen) {
                ScreenTitle(SetupWords.TITLE)
                // PointyClicky Television (docs/tv/POC.md): first, as on the iPhone.
                if (TVCast.ON_THIS_DEVICE) TVPairingPanel { pairingTV = true }
                Box(Modifier.fillMaxWidth().then(at("gog")).pixelCard()) { GOGPanel() }
                Box(Modifier.fillMaxWidth().then(at("language"))) { Language { choosingLanguage = true } }
                // While you play: Behind the game (the glow around a game, in steps to black) and Subtitles.
                WhileYouPlay(Modifier.pixelCard().onGloballyPositioned { playHeight = it.size.height; tops["controls"] = it.positionInParent().y.toInt() })
                // Menu sounds: the app's clicks and blips, on or off.
                MenuSounds(Modifier.pixelCard())
                // Always there outside a debug build: Amya's 2.3 rejection was a subscription the reviewer couldn't find.
                // Dev: `-store-empty` shows it as a Play build would, with the store giving nothing.
                val plusShown = Plus.price != null || Plus.active || !Plus.isDebug || previewPrice != null || (BuildConfig.DEBUG && DevArgs.has("-store-empty"))
                if (plusShown) Box(Modifier.fillMaxWidth().then(at("purchases"))) { PlusCard(previewPrice) }
                Box(Modifier.fillMaxWidth().then(if (plusShown) Modifier else at("purchases"))) { Purchases() }
                if (BuildConfig.DEBUG) DevFree()
                Box(Modifier.fillMaxWidth().pixelCard().then(at("mt32"))) {
                    MT32Panel { removingROM = it }
                }
                Box(Modifier.fillMaxWidth().then(at("about"))) { About() }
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
        if (choosingLanguage) PreferredLanguageDialog { choosingLanguage = false }
        TVPairing(pairingTV) { pairingTV = false }
    }
}

/** The preferred game language (docs/LANGUAGES.md): the one language setting, what games from GOG
 *  come in. Its words and its choice are LanguageChoice's. */
@Composable
private fun Language(choose: () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(LanguageWords.PREFERRED)
        PreferredLanguageButton(named = false, action = choose)
        PixelText(LanguageWords.PREFERRED_NOTE, face = PixelFace.Small, color = theme.muted)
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
            PixelText(Plus.renews?.let { "Subscribed. Renews ${Format.day(it)}." } ?: "Subscribed.", color = theme.cream)
            PixelButton("Manage subscription", icon = "external", style = PixelButtonStyle.Secondary, fullWidth = true) { AppWork.launch("manage subscription") { Plus.manage() } }
        } else PlusOffer(previewPrice)
    }
}

/** What this Google Account holds (PointyClicky+, each game's Hint Pass), and Restore purchases,
 *  always in view: a pass bought on another phone arrives by itself, and this is the button for
 *  when it hasn't. */
@Composable
private fun Purchases() {
    val theme = LocalTheme.current
    val p = Plus
    /** What Restore purchases found, to say so (null: not pressed). */
    var restored by remember { mutableStateOf<Boolean?>(null) }
    val held = p.heldPasses.map { Catalog.game(it)?.title ?: it }.sorted()
    LaunchedEffect(Unit) { if (DevArgs.has("-restore")) restored = p.restore() }   // dev: Restore purchases, pressed
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("Your purchases")
        if (p.active) PixelText("PointyClicky+", color = theme.cream)
        held.forEach { PixelText(PassWords.held(it), color = theme.cream) }
        if (!p.active && held.isEmpty()) PixelText(PlatformWords.NOTHING_BOUGHT, color = theme.muted)
        PixelButton(PassWords.RESTORE, style = PixelButtonStyle.Secondary, fullWidth = true) { AppWork.launch("restore purchases") { restored = p.restore() } }
        restored?.let { PixelText(if (it) PlatformWords.RESTORED else PlatformWords.NOTHING_TO_RESTORE, face = PixelFace.Small, color = theme.muted) }
    }
}

/** Debug builds only: try the free puzzles on a phone that has PointyClicky+. */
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
        PixelText("Debug builds only. NudgeAI treats this phone as having bought nothing: three puzzles in each game, then the offer.",
            face = PixelFace.Small, color = theme.muted)
    }
}

@Composable
private fun About() {
    val theme = LocalTheme.current; val context = LocalContext.current; val open = LocalOpenRoute.current
    PixelVStack(Modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("About PointyClicky")
        PixelRow("Version", if (BuildConfig.DEBUG) "${AppLinks.version} (${AppLinks.build}) · debug" else AppLinks.version)
        // This phone behind the store (docs/NOTICES.md): there until it's up to date ("Restart to update"
        // once Google Play has downloaded it).
        Noticeboard.behind?.let { newer ->
            UpdateRow(newer, restart = Noticeboard.downloaded) {
                if (Noticeboard.downloaded) Noticeboard.restart() else (context as? android.app.Activity)?.let(Noticeboard::update)
            }
        }
        // Both through the review sheet (16 Nov 2026): the stars, then the store or a note;
        // "Something wrong?" can send the app's log too (24 Dec 2026).
        AboutRow("star", "Rate PointyClicky", "chevron-right") { ReviewAsk.mode = ReviewAsk.Mode.Rate }
        AboutRow("mouth", ReviewWords.TELL_ROW, "chevron-right") { ReviewAsk.tell() }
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
    PixelHStack(Modifier.clickable { Sfx.play(Sfx.Tap); action() }.tapRow().pad(Edges.Vertical, Space.line), spacing = Space.row) {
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
        PixelButton("Reset to a fresh install", icon = "trash", style = PixelButtonStyle.Destructive, action = wipe)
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
    Overlay {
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

/** Setup's name, everywhere it's said: the screen's title and the cog's TalkBack label on Home
 *  (iOS's SettingsView.title). */
object SetupWords {
    const val TITLE = "Setup"
}
