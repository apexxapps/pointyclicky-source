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
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.os.Message
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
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
 *  `shouldOverrideUrlLoading`. Back is Cancel.
 *
 *  Signing in with Google (or Steam, Discord, Xbox) is the one step that leaves the web view:
 *  Google refuses sign-in inside an app's web view, and GOG's page opens it as a popup window,
 *  which a web view that doesn't support windows does nothing with (a player's report in 1.6.9:
 *  "sign in with Google does nothing"). So that step runs as GOG's own launcher runs it in a
 *  browser (GOG's "login process", `ExternalSignIn`): the page asks GOG for a process, the
 *  provider's page opens in a Custom Tab (the player's browser, ephemeral where it can be: Twin's
 *  twin of ASWebAuthenticationSession), and the page asks GOG how the process is going until it
 *  is finished; GOG's answer carries a login token the page then signs in with, and GOG's own
 *  redirect with the code follows, caught as above. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GOGSignInPage(done: (SignInOutcome) -> Unit) {
    var finished by remember { mutableStateOf(false) }
    /** Google's (or another provider's) step, while it is out in a Custom Tab. */
    val external = remember { arrayOfNulls<ExternalSignIn>(1) }
    val finish = { o: SignInOutcome -> if (!finished) { finished = true; external[0]?.end(); external[0] = null; done(o) } }
    // Back from the Custom Tab: the provider's step was closed (or finished); GOG is asked a little longer.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { external[0]?.tabClosed() }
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
                // GOG's page opens a provider's sign-in as a popup (window.open of
                // external-accounts.gog.com/login/providers/<name>/init): it runs in a Custom Tab
                // instead (ExternalSignIn). Any other window the page asks for opens nowhere, as before.
                settings.setSupportMultipleWindows(true)
                settings.javaScriptCanOpenWindowsAutomatically = true
                val page = this
                ExternalSignIn.bridge(page)
                webChromeClient = object : WebChromeClient() {
                    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                        // The popup's address only comes with its first load: a window of our own that never shows, read and let go.
                        val popup = WebView(view.context)
                        popup.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                                val provider = ExternalSignIn.provider(request.url)
                                if (provider != null && external[0] == null && !finished) {
                                    external[0] = ExternalSignIn(provider, page, view.context) { token ->
                                        external[0] = null
                                        if (token != null) page.loadUrl(ExternalSignIn.signIn(token))
                                    }
                                }
                                v.post { v.destroy() }
                                return true
                            }
                        }
                        (resultMsg.obj as WebView.WebViewTransport).webView = popup
                        resultMsg.sendToTarget()
                        return true
                    }
                }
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
                        // Dev: `-gog-google` presses GOG's Google button, as a player would (its Custom Tab opens).
                        if (DevArgs.has("-gog-google") && android.net.Uri.parse(url).host == "login.gog.com") {
                            view.evaluateJavascript("document.querySelector('.ext-acc-google-popup-login:not(.is-hidden)')?.click()", null)
                        }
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

/** A provider's sign-in (Google, Steam, Discord, Xbox) for GOG, outside the web view: GOG's
 *  "login process", the route its own launcher takes with a browser (GOG's login page's
 *  handleRedirectLogin). POST login.gog.com/login_process/<provider> answers a process id and
 *  the provider's first page; that page runs in a Custom Tab (ephemeral where the browser offers it,
 *  so nothing is kept); GET login.gog.com/login_process/<id> says "in_progress" until the provider
 *  hands back, then "finished" with a login token. The asking is done by GOG's page itself (its
 *  cookies, its origin), never by us: the page's fetch, its answer handed back through the page's
 *  one bridge (`bridge`). The tab never calls back (GOG's last page is its own): the token is the
 *  sign that it's done, and the app comes back over the tab for the player. Twin of GOGConnect.swift's
 *  `ExternalSignIn`. */
class ExternalSignIn(provider: String, private val page: WebView, private val context: Context, private val done: (String?) -> Unit) {
    private var polling: Job? = null
    private var opened = false
    private var tabUp = false
    private var over = false

    init { AppWork.launch("GOG provider sign-in") { begin(provider) } }

    /** GOG's answer to a request the page makes, as JSON; null if there was none. */
    private suspend fun ask(path: String, post: Boolean = false): JSONObject? {
        val id = next++
        val reply = CompletableDeferred<String>()
        waiting[id] = reply
        val js = "(async function(){try{const r=await fetch('https://login.gog.com'+${JSONObject.quote(path)},{method:'${if (post) "POST" else "GET"}',credentials:'include'," +
            "headers:{'X-Requested-With':'XMLHttpRequest','Accept':'application/json'}});PTGog.reply($id,r.ok?await r.text():'');}catch(e){PTGog.reply($id,'');}})();"
        page.evaluateJavascript(js, null)
        val text = withTimeoutOrNull(15_000) { reply.await() }
        waiting.remove(id)
        return text?.takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    private suspend fun begin(provider: String) {
        val reply = ask("/login_process/$provider", post = true)
        val id = reply?.opt("process_id")?.toString()
        val start = reply?.optString("process_init_url")?.let(Uri::parse)
        if (id == null || start == null || start.scheme != "https" || start.host?.endsWith(".gog.com") != true ||
            !id.all { it.isLetterOrDigit() && it.code < 128 }) { Log.i("gog", "$provider sign-in didn't start"); end(null); return }
        // The player's browser over the app; never called back by a page: it ends when the player
        // comes back to the app (tabClosed), or when the token comes and the app comes back over it.
        val tab = CustomTabsIntent.Builder().setEphemeralBrowsingEnabled(true).build()
        runCatching { tab.launchUrl(context, start) }.onFailure { Log.w("gog", "no browser for $provider's sign-in: $it"); end(null); return }
        opened = true; tabUp = true
        Log.i("gog", "$provider sign-in opened in a Custom Tab")
        polling = AppWork.launch("GOG provider sign-in: asking") { poll(id) }
    }

    /** Asks GOG how the process is going, once a second, while the tab is up (and a little
     *  after, for a sign-in finished just as the tab was closed). */
    private suspend fun poll(id: String) {
        var grace = 8
        while (!over) {
            delay(1000)
            val reply = ask("/login_process/$id")
            val token = reply?.optString("login_token")
            if (reply?.optString("status") == "finished" && !token.isNullOrEmpty()) {
                Log.i("gog", "the provider's sign-in finished")
                end(token)
                return
            }
            if (!tabUp) { grace -= 1; if (grace <= 0) { end(null); return } }
        }
    }

    // no twin: iOS's sheet's completion handler hops to the main actor in a Task (sheetClosed); Android hears the
    // tab closing as the app's return to the front (GOGSignInPage's ON_RESUME calls tabClosed), already on Main.
    /** The app is in front again: the tab was closed by the player (or by us, the token in). */
    fun tabClosed() {
        if (!opened || !tabUp) return
        tabUp = false
        if (polling == null) end(null)
    }

    /** Over: the tab closed for the player (the app brought back over it), the asking stopped, the page told. */
    private fun end(token: String?) {
        if (over) return
        over = true
        polling?.cancel()
        if (tabUp) {
            tabUp = false
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        done(token)
    }

    /** The screen went (Cancel, the code arrived): the asking stopped without a word. */
    fun end() {
        if (over) return
        over = true
        polling?.cancel()
    }

    companion object {
        private val waiting = HashMap<Int, CompletableDeferred<String>>()
        private var next = 1

        /** The page's one way to hand GOG's answers back (`PTGog.reply`): text only, to a request this app made. */
        fun bridge(page: WebView) {
            page.addJavascriptInterface(object {
                @JavascriptInterface fun reply(id: Int, text: String) { page.post { waiting[id]?.complete(text) } }
            }, "PTGog")
        }

        /** The provider a popup is for: external-accounts.gog.com/login/providers/<name>/init. */
        fun provider(url: Uri): String? {
            val parts = url.pathSegments
            if (url.host != "external-accounts.gog.com" || parts.size != 4 || parts[0] != "login" || parts[1] != "providers" || parts[3] != "init") return null
            return parts[2].takeIf { p -> p.isNotEmpty() && p.all { it in 'a'..'z' || it in 'A'..'Z' } }
        }

        /** Where the page signs in with the token (GOG's page's own next step). */
        fun signIn(token: String): String =
            Uri.parse("https://login.gog.com/on_login_success_external").buildUpon().appendQueryParameter("login_token", token).build().toString()
    }
}
