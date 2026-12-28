// Twin: GOGGuide.swift, DownloadsFolderPanel.swift
package app.apexx.pointyclicky.screens

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import app.apexx.pointyclicky.app.AppWork
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.PlatformWords
import app.apexx.pointyclicky.components.DownloadWatch
import app.apexx.pointyclicky.components.OverlayKind
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelBadge
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.WatchStage
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Downloads
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.GOGInstallOutcome
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Saf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The journey from a GOG purchase to the library, on one screen that stays open while the player
 *  is away buying. With a GOG account connected the screen watches the GOG library and installs
 *  the game itself. Without one, Android can't watch the Downloads folder (its root can't be
 *  granted on Android 11+): the player downloads the installer, then picks it, the picker opening
 *  in Downloads (android/DECISIONS.md, Q5). */
@Composable
fun GOGGuide(game: Game, store: String, url: String, price: String?, playNow: () -> Unit = {}, close: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gog = GOGAccount
    var grabbing by remember { mutableStateOf(false) }
    var grabStage by remember { mutableStateOf<Installs.Stage?>(null) }
    /** The picked file, when its name doesn't say which game it is: it goes by its own name, never as this game. */
    var grabFile by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var fellBack by remember { mutableStateOf(false) }
    /** "No thanks, I'll download it myself each time": the old way, remembered. */
    var byHand by remember { mutableStateOf(Prefs.bool(BY_HAND_KEY)) }
    /** Buying needs a GOG sign-in anyway, so connecting comes first (10 Nov 2026). */
    val askToConnect = !gog.connected && !byHand && store == "GOG"
    val viaGOG = gog.connected && !fellBack && gog.installable(game) != false

    // The download-it-yourself route: the file picked, the picker opening in Downloads.
    val picker = rememberLauncherForActivityResult(OpenInDownloads()) { uri ->
        if (uri == null || grabbing) return@rememberLauncherForActivityResult
        grabbing = true; grabStage = null
        AppWork.launch("GOG import") {
            // The provider's name for it: a binder call, off the main thread (Saf).
            grabFile = withContext(Dispatchers.IO) { Saf.name(uri) }.takeIf { Downloads.guess(it) == null }
            val found = Installer.importItem(uri, library) { grabStage = it }
            grabbing = false
            // Its own game: offer to play. Something else came in: just close.
            if (found.isNotEmpty()) { if (found.any { it.id == game.id }) ready = true else close() }
        }
    }

    suspend fun checkGOG() {
        gog.refresh()
        if (!gog.owns(game)) gog.checkOwnership(game)
        if (!gog.owns(game) || library.isOnDevice(game) || Installs.stage[game.id] != null || installing) return
        installing = true
        // Not tied to this screen: closing it never stops the download.
        AppWork.launch("GOG install") {
            val outcome = gog.install(game, library, quietIfNoFile = true)
            installing = false
            if (outcome == GOGInstallOutcome.Installed) ready = true else if (outcome == GOGInstallOutcome.NoFile) fellBack = true
        }
    }

    LaunchedEffect(Unit) {
        if (gog.connected) gog.pick(game)     // does GOG have a file we can open?
        var tick = 0
        while (true) {
            // The GOG library, every ten seconds: the game installs the moment it's there.
            if (gog.connected && !fellBack && gog.installable(game) != false && tick % 5 == 0) checkGOG()
            tick += 1
            delay(2000)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (viaGOG) AppWork.launch("GOG check") { checkGOG() } }
    LaunchedEffect(Unit) { snapshotFlow { library.isOnDevice(game) }.collect { if (it && viaGOG) ready = true } }
    LaunchedEffect(Unit) { if (DevArgs.has("-gog-ready")) ready = true }   // dev: screenshot the last stage

    Overlay {
        // The dialog's buttons, fixed below what it says: none once the game is ready (its Play now is
        // in the strip); the ✕ in the bar closes it at every stage.
        PixelDialog("From $store to here", kind = OverlayKind.Sheet, close = close, footer = if (ready && !askToConnect) null else ({
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                if (askToConnect) {
                    PixelButton("Sign in to GOG", icon = "external", style = PixelButtonStyle.Primary, fullWidth = true, big = true) { GOGSignIn.start() }
                    PixelButton("No thanks, I'll download it myself each time", style = PixelButtonStyle.Ghost, fullWidth = true) { Prefs.set(BY_HAND_KEY, true); byHand = true }
                } else {
                    PixelButton("Buy ${game.shortTitle} on $store", icon = "external", detail = price,
                        style = if (grabbing || Installs.stage[game.id] != null) PixelButtonStyle.Secondary else PixelButtonStyle.Primary,
                        fullWidth = true) { AppLinks.open(context, url) }
                    // An affiliate link says so, right beside it (UK ad rules; the feed turns it on).
                    Catalog.disclosure(store)?.let { PixelText(it, face = PixelFace.Small, color = theme.muted) }
                }
            }
        })) {
            PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                if (askToConnect) {
                    PixelText("You'll need to sign in to GOG to buy it. Sign in here once and every game you buy installs itself: no downloading, no files.", color = theme.cream)
                } else {
                    // Just the buying steps: which version is best is the game page's (13 Nov 2026).
                    Step(1, "Buy ${game.shortTitle} on $store.")
                    if (viaGOG) Step(2, "Come back here. PointyClicky sees it in your GOG library and installs it.")
                    else {
                        Step(2, game.storeHow ?: "In your $store library, open ${game.shortTitle} and download the offline backup installer, any version: Mac, Windows or Linux (every file it lists).")
                        Step(3, PlatformWords.PICK_STEP)
                    }
                    when {
                        ready -> DownloadWatch(game, WatchStage.Ready, grab = playNow)
                        viaGOG -> Installs.stage[game.id]?.let { DownloadWatch(game, WatchStage.FromGOG(it)) } ?: DownloadWatch(game, WatchStage.WatchingGOG)
                        grabbing -> DownloadWatch(game, WatchStage.Grabbing(grabStage), file = grabFile)
                        else -> DownloadedPanel { picker.launch(arrayOf("*/*")) }
                    }
                }
            }
        }
    }
}

/** Android's twin of DownloadsFolderPanel: no folder to watch, so the file is picked once it's
 *  downloaded, the picker opening in Downloads (DECISIONS.md, Q5). */
@Composable
private fun DownloadedPanel(pick: () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        PixelText(PlatformWords.PICK_HEAD, color = theme.cream)
        PixelButton(PlatformWords.PICK_BUTTON, icon = "folder", style = PixelButtonStyle.Secondary, fullWidth = true, action = pick)
        PixelText(PlatformWords.PICK_NOTE, face = PixelFace.Small, color = theme.muted)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    val theme = LocalTheme.current
    PixelHStack(alignment = Alignment.Top, spacing = Space.gap) {
        PixelBadge("$n", color = theme.amber)
        PixelText(text, color = theme.cream)
    }
}

/** The system picker, opening in the Downloads folder where the browser put the installer. */
private class OpenInDownloads : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).apply {
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"))
    }
}

private const val BY_HAND_KEY = "gogByHand"
