// Twin: GOGConnect.swift (GOGPanel, GOGFlow, GOGSignInPage)
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toolbar
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.Shot
import app.apexx.pointyclicky.components.BlinkCursor
import app.apexx.pointyclicky.components.LanguageDialog
import app.apexx.pointyclicky.components.LanguageWords
import app.apexx.pointyclicky.components.PreferredLanguageButton
import app.apexx.pointyclicky.components.PreferredLanguageDialog
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.components.TickChoice
import app.apexx.pointyclicky.components.TickFooter
import app.apexx.pointyclicky.components.TickList
import app.apexx.pointyclicky.components.TickRow
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.InstallOrigin
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Sfx
import app.apexx.pointyclicky.services.downloadBytes
import kotlinx.coroutines.launch

enum class GOGStep { SignIn, Library }

/** Setup's GOG section: connected (as whom, the waiting games, Disconnect) or how to connect. */
@Composable
fun GOGPanel(open: (GOGStep) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val gog = GOGAccount
    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("GOG")
        if (gog.connected) {
            PixelHStack(spacing = Space.gap) {
                PixelIcon("check", color = theme.cyan)
                PixelText(gog.username?.let { "Connected as $it" } ?: "Connected", color = theme.cream)
            }
            PixelText("Games you own on GOG install from here, and a game you buy while the GOG screen is open installs on its own.", face = PixelFace.Small, color = theme.muted)
            val waiting = gog.waiting(library).size
            if (waiting > 0) PixelButton("Your GOG games ($waiting)", icon = "download", style = PixelButtonStyle.Secondary, fullWidth = true) { open(GOGStep.Library) }
            PixelButton("Disconnect", icon = "close", style = PixelButtonStyle.Ghost) { gog.disconnect() }
        } else {
            if (gog.lost) PixelText("GOG signed you out. Connect again to carry on.", color = theme.red)
            PixelText("Connect your GOG account and the games you own install with a tap, no downloading by hand. You sign in on GOG's own page; PointyClicky never sees your password.", color = theme.muted)
            PixelButton("Connect your GOG account", icon = "external", style = PixelButtonStyle.Secondary, fullWidth = true) { open(GOGStep.SignIn) }
        }
    }
}

/** GOG's sign-in, then the games the account owns. One overlay, started at either step.
 *  `backAfterSignIn`: signing in from the GOG purchase screen goes back to it once connected. */
@Composable
fun GOGFlow(start: GOGStep, backAfterSignIn: Boolean = false, close: () -> Unit) {
    var step by remember { mutableStateOf(start) }
    when (step) {
        GOGStep.SignIn -> SignIn(backAfterSignIn, close) { step = GOGStep.Library }
        GOGStep.Library -> Owned(close)
    }
}

@Composable
private fun SignIn(backAfterSignIn: Boolean, close: () -> Unit, toLibrary: () -> Unit) {
    val theme = LocalTheme.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf(false) }
    var pageOpen by remember { mutableStateOf(true) }
    if (pageOpen) {
        GOGSignInPage { outcome ->
            pageOpen = false
            when (outcome) {
                is SignInOutcome.Code -> {
                    swapping = true
                    AppWork.launch("GOG connect") {
                        val ok = GOGAccount.connect(outcome.code)
                        if (ok) { Sfx.play(Sfx.Confirm); if (backAfterSignIn) close() else toLibrary() } else { Sfx.play(Sfx.Error); failed = true }
                        swapping = false
                    }
                }
                SignInOutcome.Cancelled -> close()
                SignInOutcome.Failed -> { Sfx.play(Sfx.Error); failed = true }
            }
        }
    } else if (swapping || failed) {
        Overlay(dismiss = if (swapping) null else close) {
            PixelDialog("Sign in to GOG", footer = if (swapping) null else {
                {
                    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                        PixelButton("Try again", icon = "external", style = PixelButtonStyle.Primary, fullWidth = true) { failed = false; pageOpen = true }
                        PixelButton("Never mind", style = PixelButtonStyle.Ghost, fullWidth = true, action = close)
                    }
                }
            }) {
                if (swapping) PixelHStack(spacing = Space.gap) { BlinkCursor(); PixelText("Connecting…", color = theme.muted) }
                else PixelText("GOG didn't let that through. Try again.", color = theme.red)
            }
        }
    }
}

/** The catalogue's games this account owns, here or not, as a tick-list. */
@Composable
private fun Owned(close: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val gog = GOGAccount
    val scope = rememberCoroutineScope()
    var checked by remember { mutableStateOf(false) }
    // Ticked to install. Nothing is ticked to start with (10 Nov 2026).
    var ticked by remember { mutableStateOf(setOf<String>()) }
    // The language choice over the list: one game's own, or the preferred language's.
    var languageOf by remember { mutableStateOf<Game?>(null) }
    var preferring by remember { mutableStateOf(false) }
    val games = gog.ownedGames
    val waiting = gog.waiting(library)
    LaunchedEffect(Unit) {
        gog.refresh()
        for (g in gog.ownedGames) gog.pick(g)
        checked = true
        if (DevArgs.has("-gog-tick-all")) ticked = gog.waiting(library).map { it.id }.toSet()   // the store shot
        for (g in gog.waiting(library)) gog.measure(g)
        // The language choice over the list: one game's (`-gog-language <game>`), or the preferred language's.
        DevArgs.value("-gog-language")?.let(Catalog::game)?.let { languageOf = it }   // its dialog, open
        if (DevArgs.has("-preferred-language")) preferring = true
        Shot.reach(Shot.Mark.GogSizes)
    }
    fun status(game: Game): String = Installs.stage[game.id].let { stage ->
        if (library.isOnDevice(game)) "Installed"   // "library" is GOG's word on this sheet (12 Nov 2026)
        else stage?.caption() ?: when (gog.installable(game)) {
            false -> "No download we can open on GOG: bring the files"
            true -> "Ready to install" + (game.downloadBytes(InstallOrigin.Route.Gog)?.let { " · ${Format.bytes(it)}" } ?: "")
            null -> "Checking…"
        }
    }
    // One game in the tick-list: tickable while it's waiting to come in, and then with the language
    // it comes in once GOG has said what it has (GOGAccount.coming): a control where GOG has the
    // game as a copy a language, plain words where it hasn't.
    val choice = TickChoice(
        rows = games.map { g ->
            val ink: Color = if (library.isOnDevice(g)) theme.amber else if (gog.installable(g) == false) theme.dim else theme.muted
            val tickable = waiting.any { it.id == g.id }
            val coming = if (tickable) gog.coming(g) else null
            TickRow(g.id, g, g.shortTitle, status(g), ink, tickable = tickable, bytes = g.downloadBytes(InstallOrigin.Route.Gog),
                note = coming?.let(LanguageWords::coming), noteAction = if (coming?.choice == true) ({ languageOf = g }) else null)
        },
        ticked = ticked, setTicked = { ticked = it }, busy = gog.installingAll,
    ) { ids ->
        // Not tied to the dialog: closing it never stops a download.
        val chosen = waiting.filter { it.id in ids }
        ticked = emptySet()
        AppWork.launch("GOG install") { gog.install(chosen, library) }
    }
    val over = languageOf
    // The list under a language choice is covered: nothing of it for TalkBack (Twin's mapping).
    Box(if (over != null || preferring) Modifier.clearAndSetSemantics {} else Modifier) {
        Overlay(dismiss = close) {
            PixelDialog("Your GOG games", footer = { TickFooter(if (checked && games.isNotEmpty()) choice else null, close) }) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                    when {
                        !checked -> PixelHStack(spacing = Space.gap) { BlinkCursor(); PixelText("Looking at your GOG library…", color = theme.muted) }
                        games.isEmpty() -> PixelText("None of the games PointyClicky plays are in your GOG library yet.", color = theme.muted)
                        // The language the games come in, where a waiting game says its own below.
                        else -> TickList(choice, lead = { if (waiting.isNotEmpty()) PreferredLanguageButton { preferring = true } })
                    }
                }
            }
        }
    }
    if (over != null) {
        LanguageDialog(over, current = gog.language(over), here = emptyList(), onGOG = gog.languages(over), installed = false,
            pick = { gog.choose(it, over); languageOf = null }, download = {}, close = { languageOf = null })
    } else if (preferring) PreferredLanguageDialog(explain = true) { preferring = false }
}

sealed class SignInOutcome { data class Code(val code: String) : SignInOutcome(); data object Cancelled : SignInOutcome(); data object Failed : SignInOutcome() }

/** GOG's sign-in, the one place the app leaves pixel land (10 Nov 2026). Twin's mapping (a
 *  WKWebView screen that leaves the app's look): a plain screen with the platform's own top bar
 *  (✕ and the title), Android's WebView, system light (GOG's page is light); cookies and storage
 *  cleared before and after (a private session); the redirect carrying the code caught in
 *  `shouldOverrideUrlLoading`. Back is Cancel. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GOGSignInPage(done: (SignInOutcome) -> Unit) {
    var finished by remember { mutableStateOf(false) }
    val finish = { o: SignInOutcome -> if (!finished) { finished = true; done(o) } }
    BackHandler { finish(SignInOutcome.Cancelled) }
    fun forget() { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData() }
    DisposableEffect(Unit) { forget(); onDispose { forget() } }
    Box(Modifier.fillMaxSize().systemBarsPadding()) {
        AndroidView(modifier = Modifier.fillMaxWidth().fillMaxSize(), factory = { ctx ->
            val spinner = ProgressBar(ctx).apply { isIndeterminate = true }
            val bar = Toolbar(ctx).apply {
                title = "Sign in to GOG"
                setBackgroundColor(android.graphics.Color.WHITE)
                setTitleTextColor(android.graphics.Color.BLACK)
                setNavigationIcon(android.R.drawable.ic_menu_close_clear_cancel)
                navigationContentDescription = "Cancel"
                setNavigationOnClickListener { finish(SignInOutcome.Cancelled) }
                addView(spinner, Toolbar.LayoutParams(Toolbar.LayoutParams.WRAP_CONTENT, Toolbar.LayoutParams.WRAP_CONTENT, android.view.Gravity.END))
            }
            val web = WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.setSupportZoom(false)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val code = GOGAccount.code(request.url.toString()) ?: return false
                        view.stopLoading(); finish(SignInOutcome.Code(code)); return true
                    }
                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { spinner.visibility = android.view.View.VISIBLE }
                    override fun onPageFinished(view: WebView, url: String) {
                        spinner.visibility = android.view.View.GONE
                        // GOG's page is the Galaxy client's, with its own close for the client's window; Cancel is the way out here.
                        view.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent='.js-close-modal{display:none!important}';document.head.appendChild(s);})();", null)
                    }
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) finish(SignInOutcome.Failed)
                    }
                }
                loadUrl(GOGAccount.loginURL)
            }
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(android.graphics.Color.WHITE)
                addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            }
        })
    }
}
