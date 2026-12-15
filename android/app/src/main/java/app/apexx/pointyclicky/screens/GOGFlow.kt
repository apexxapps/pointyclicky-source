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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import app.apexx.pointyclicky.components.BlinkCursor
import app.apexx.pointyclicky.components.OverlayKind
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.launch

/** The GOG account, everywhere it appears (5 Dec 2026: "All Games is game-led, Got the
 *  files? is file-led"): Setup's panel (who is signed in, connect, disconnect) and GOG's own
 *  sign-in page (full screen, a plain screen). The games the account owns are listed in one place
 *  only, Add › Games › Your GOG; each installs from its own page. A screen shows `GOGFlow` over
 *  itself to sign in. */

/** Setup's GOG section: connected (as whom, where its games are, Disconnect) or how to connect. */
@Composable
fun GOGPanel(connect: () -> Unit) {
    val theme = LocalTheme.current
    val gog = GOGAccount
    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("GOG")
        if (gog.connected) {
            PixelHStack(spacing = Space.gap) {
                PixelIcon("check", color = theme.cyan)
                PixelText(gog.username?.let { "Connected as $it" } ?: "Connected", color = theme.cream)
            }
            PixelText("The games you own on GOG that PointyClicky plays are in Add, under Games › Your GOG. Each one installs from its own page. A game you buy while the GOG screen is open installs by itself.", face = PixelFace.Small, color = theme.muted)
            PixelButton("Disconnect", icon = "close", style = PixelButtonStyle.Ghost) { gog.disconnect() }
        } else {
            if (gog.lost) PixelText("GOG signed you out. Connect again to carry on.", color = theme.red)
            PixelText("Connect your GOG account and the games you own install with a tap, no downloading by hand. You sign in on GOG's own page; PointyClicky never sees your password.", color = theme.muted)
            PixelButton("Connect your GOG account", icon = "external", style = PixelButtonStyle.Secondary, fullWidth = true, action = connect)
        }
    }
}

/** GOG's sign-in, over the screen that asked: Connecting…, or that it didn't work. Once connected
 *  it closes, and the screen shows what it shows connected (Your GOG: the games). */
@Composable
fun GOGFlow(close: () -> Unit) {
    val theme = LocalTheme.current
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
                        if (ok) { Sfx.play(Sfx.Confirm); close() } else { Sfx.play(Sfx.Error); failed = true }
                        swapping = false
                    }
                }
                SignInOutcome.Cancelled -> close()
                SignInOutcome.Failed -> { Sfx.play(Sfx.Error); failed = true }
            }
        }
    } else if (swapping || failed) {
        Overlay {
            PixelDialog("Sign in to GOG", kind = OverlayKind.Sheet, footer = if (swapping) null else {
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

/** The button that starts GOG's sign-in, wherever it's offered (Games' Your GOG). */
const val GOG_CONNECT_WORD = "Connect GOG"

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
