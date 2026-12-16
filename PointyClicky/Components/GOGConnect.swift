// Android: screens/GOGFlow.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import WebKit
import AuthenticationServices

/// The GOG account, everywhere it appears (5 Dec 2026: "All Games is game-led, Got the
/// files? is file-led"): Setup's panel (who is signed in, connect, disconnect) and GOG's own
/// sign-in page (full screen, a plain iOS screen). The games the account owns are listed in one
/// place only, Add › Games › Your GOG; each installs from its own page. A screen shows
/// `GOGFlow` over itself to sign in.

/// Setup's GOG panel, at the top of Setup.
struct GOGPanel: View {
    @Environment(\.theme) private var theme
    let connect: () -> Void
    private var gog: GOGAccount { GOGAccount.shared }

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "GOG")
            if gog.connected {
                PixelHStack(spacing: Space.gap) {
                    PixelIcon("check", color: theme.cyan)
                    PixelText(gog.username.map { "Connected as \($0)" } ?? "Connected", color: theme.cream)
                }
                PixelText("The games you own on GOG that PointyClicky plays are in Add, under Games › Your GOG. Each one installs from its own page. A game you buy while the GOG screen is open installs by itself.", face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Disconnect", icon: "close", style: .ghost) { gog.disconnect() }
            } else {
                if gog.lost {
                    PixelText("GOG signed you out. Connect again to carry on.", color: theme.red)
                        .fixedSize(horizontal: false, vertical: true)
                }
                PixelText("Connect your GOG account and the games you own install with a tap, no downloading by hand. You sign in on GOG's own page; PointyClicky never sees your password.", color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Connect your GOG account", icon: "external", style: .secondary, fullWidth: true) { connect() }
            }
        }
    }
}

/// GOG's sign-in, over the screen that asked: Connecting…, or that it didn't work. Once
/// connected it closes, and the screen shows what it shows connected (Your GOG: the games).
struct GOGFlow: View {
    @Environment(\.theme) private var theme
    let close: () -> Void
    @State private var failed = false
    @State private var swapping = false
    /// GOG's page is up, full screen; it opens as the sign-in step starts.
    @State private var pageOpen = true
    private var gog: GOGAccount { GOGAccount.shared }

    /// The button that starts it, wherever it's offered (Games' Your GOG).
    static let connectWord = "Connect GOG"

    var body: some View { signIn }

    // MARK: Sign in

    /// GOG's page runs full screen as a plain iOS screen (`GOGSignInPage`); this side
    /// only shows what comes after it: Connecting…, or that it didn't work.
    private var signIn: some View {
        ZStack {
            if swapping || failed {
                Overlay {
                    PixelDialog(title: "Sign in to GOG", kind: .sheet, footer: swapping ? nil : AnyView(PixelVStack(alignment: .leading, spacing: Space.header) {
                        PixelButton("Try again", icon: "external", style: .primary, fullWidth: true) { failed = false; pageOpen = true }
                        PixelButton("Never mind", style: .ghost, fullWidth: true, action: close)
                    })) {
                        PixelVStack(alignment: .leading, spacing: Space.header) {
                            if swapping {
                                PixelHStack(spacing: Space.gap) { BlinkCursor(); PixelText("Connecting…", color: theme.muted) }
                            } else {
                                PixelText("GOG didn't let that through. Try again.", color: theme.red)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }
                    }
                }
            }
        }
        .background {
            GOGSignInPage(open: pageOpen) { outcome in
                pageOpen = false
                switch outcome {
                case .code(let code): swapping = true; Task { await swap(code) }
                case .cancelled: close()
                case .failed: Sfx.play(.error); failed = true
                }
            }
        }
    }

    private func swap(_ code: String) async {
        swapping = true
        let ok = await gog.connect(code: code)
        if ok { Sfx.play(.confirm); close() } else { Sfx.play(.error); failed = true }
        swapping = false
    }
}

/// GOG's sign-in, the one place the app leaves pixel land (10 Nov 2026:
/// "since the keyboard can't be ours … we depart from pixel land entirely,
/// browser, keyboard everything, then return"). A plain iOS screen, full
/// screen: the system bar with Cancel, GOG's page at its own mobile layout,
/// the system keyboard and Password AutoFill, system light (GOG's page is light).
///
/// ASWebAuthenticationSession can't catch GOG's https redirect (that needs an
/// associated domain we don't own), so the page runs in a web view that
/// watches where it goes: the moment GOG sends it to
/// embed.gog.com/on_login_success, the code is taken and the screen goes.
/// Nothing is kept: a private web session, gone when the screen closes.
///
/// Signing in with Google (or Steam, Discord, Xbox) is the one step that leaves the web view:
/// Google refuses sign-in inside an app's web view, and GOG's page opens it as a popup window,
/// which a web view without a window to give does nothing with (a player's report in 1.6.9:
/// "sign in with Google does nothing"). So that step runs as GOG's own launcher runs it in a
/// browser (GOG's "login process", `ExternalSignIn`): the page asks GOG for a process, the
/// provider's page opens in the system's sign-in sheet (ASWebAuthenticationSession, Safari's
/// engine), and the page asks GOG how the process is going until it is finished; GOG's
/// answer carries a login token the page then signs in with, and GOG's own redirect with
/// the code follows, caught as above.
///
/// Presented the UIKit way from an invisible anchor in GOGFlow, once that is
/// in the window (a SwiftUI fullScreenCover hides the status bar and carries
/// the app's dark scheme in). Over full screen, not .fullScreen: the app stays
/// in the window underneath, so nothing in it "appears" again when the page
/// goes (RootView's start-up task would re-sync the feed and rebuild every
/// screen, this flow with it).
struct GOGSignInPage: UIViewControllerRepresentable {
    enum Outcome { case code(String), cancelled, failed }
    let open: Bool
    let done: @MainActor (Outcome) -> Void

    func makeUIViewController(context: Context) -> Anchor { Anchor() }

    func updateUIViewController(_ anchor: Anchor, context: Context) {
        anchor.done = done
        anchor.wanted = open
        anchor.sync()
    }

    final class Anchor: UIViewController {
        var wanted = false
        var done: @MainActor (Outcome) -> Void = { _ in }
        private weak var shown: UIViewController?

        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            sync()
        }

        func sync() {
            if wanted, shown == nil, view.window != nil {
                let nav = UINavigationController(rootViewController: GOGSignInController { [weak self] in self?.finish($0) })
                nav.modalPresentationStyle = .overFullScreen
                nav.modalPresentationCapturesStatusBarAppearance = true
                // The app is dark by its Info.plist, so no trait says what the system
                // is set to. GOG's page is always light: the bar matches the page.
                nav.overrideUserInterfaceStyle = .light
                // A big screen: the bar round GOG's page is ours, so it is the app's dark (the studio's                // review, 9 Dec 2026); GOG's page itself stays as GOG draws it. The phone's as ever.
                if PixelScale.isBig(view.window?.bounds.size ?? .zero) { Self.darken(nav) }
                present(nav, animated: true)
                shown = nav
            } else if !wanted, let page = shown {
                page.dismiss(animated: true)
                shown = nil
            }
        }

        /// The bar in the app's dark, its words and Cancel cream, the status bar light on it.
        private static func darken(_ nav: UINavigationController) {
            let bar = UINavigationBarAppearance()
            bar.configureWithOpaqueBackground()
            bar.backgroundColor = UIColor(Palette.ink)
            bar.shadowColor = UIColor(Palette.edgeLight)
            bar.titleTextAttributes = [.foregroundColor: UIColor(Palette.cream)]
            nav.navigationBar.standardAppearance = bar
            nav.navigationBar.scrollEdgeAppearance = bar
            nav.navigationBar.compactAppearance = bar
            nav.navigationBar.tintColor = UIColor(Palette.amber)
            nav.navigationBar.overrideUserInterfaceStyle = .dark
            nav.navigationBar.barStyle = .black
        }

        /// The page has closed itself (see GOGSignInController.finish).
        private func finish(_ outcome: Outcome) {
            wanted = false
            shown = nil
            done(outcome)
        }
    }
}

final class GOGSignInController: UIViewController, WKNavigationDelegate, WKUIDelegate, ASWebAuthenticationPresentationContextProviding {
    private let done: @MainActor (GOGSignInPage.Outcome) -> Void
    private let web: WKWebView
    private let spinner = UIActivityIndicatorView(style: .medium)
    private var loading: NSKeyValueObservation?
    private var finished = false
    /// Google's (or another provider's) step, while it is out in the sign-in sheet.
    private var external: ExternalSignIn?

    /// GOG's fields only say autocomplete="on": name them, so AutoFill offers
    /// the saved GOG login, and a two-step code from Mail or Messages.
    private static let fieldNames = """
    (function(){function n(){[['#login_username','username'],['#login_password','current-password'],\
    ['input[name*="second_step_authentication"]','one-time-code']].forEach(function(p){\
    document.querySelectorAll(p[0]).forEach(function(e){if(e.type!=='hidden')e.setAttribute('autocomplete',p[1]);});});}\
    n();new MutationObserver(n).observe(document.documentElement,{childList:true,subtree:true});})();
    """

    /// GOG's page is the Galaxy client's, with its own close button for the
    /// client's window; here Cancel in the bar is the way out, so it goes.
    private static let noSecondClose = """
    (function(){var s=document.createElement('style');s.textContent='.js-close-modal{display:none!important}';document.head.appendChild(s);})();
    """

    /// The page fits the phone's width as it is, but its fields' small type
    /// makes iOS zoom in on a tap and push half the form off screen: hold it at 1.
    private static let noZoom = """
    (function(){var m=document.querySelector('meta[name=viewport]')||document.head.appendChild(document.createElement('meta'));\
    m.name='viewport';m.content='width=device-width, initial-scale=1, maximum-scale=1';})();
    """

    init(done: @escaping @MainActor (GOGSignInPage.Outcome) -> Void) {
        self.done = done
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        for script in [Self.fieldNames, Self.noSecondClose, Self.noZoom] {
            config.userContentController.addUserScript(WKUserScript(source: script, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        }
        web = WKWebView(frame: .zero, configuration: config)
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    override func loadView() { view = web }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "Sign in to GOG"
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: "Cancel", primaryAction: UIAction { [weak self] _ in
            self?.finish(.cancelled)
        })
        spinner.startAnimating()
        web.navigationDelegate = self
        web.uiDelegate = self
        // A spinner on the right while a page loads, nothing there otherwise.
        loading = web.observe(\.isLoading, options: [.initial, .new]) { [weak self] web, _ in
            let on = web.isLoading
            DispatchQueue.main.async {
                guard let self else { return }
                self.navigationItem.rightBarButtonItem = on ? UIBarButtonItem(customView: self.spinner) : nil
            }
        }
        web.load(URLRequest(url: GOGAccount.loginURL))
    }

    /// Back to the app, whatever happened; the pixel side takes it from there.
    /// The page closes itself, so Cancel always works, even if the screen
    /// under it was rebuilt meanwhile (a new feed redraws every screen).
    private func finish(_ outcome: GOGSignInPage.Outcome) {
        guard !finished else { return }
        finished = true
        external?.end()
        external = nil
        web.stopLoading()
        navigationController?.dismiss(animated: true)
        done(outcome)
    }

    // Every page on the way is GOG's (login, two-step, captcha) and all are
    // allowed; only the redirect carrying the code is stopped.
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void) {
        if let url = action.request.url, let code = GOGAccount.code(from: url) {
            decisionHandler(.cancel)
            finish(.code(code))
            return
        }
        decisionHandler(.allow)
    }

    // GOG's page opens a provider's sign-in as a popup (window.open of
    // external-accounts.gog.com/login/providers/<name>/init): it runs in the sign-in sheet
    // instead (ExternalSignIn). Any other window the page asks for opens nowhere, as before.
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        guard let url = action.request.url, let provider = ExternalSignIn.provider(from: url), external == nil else { return nil }
        external = ExternalSignIn(provider: provider, page: web, anchor: self) { [weak self] token in
            guard let self else { return }
            self.external = nil
            if let token { self.web.load(URLRequest(url: ExternalSignIn.signIn(with: token))) }
        }
        return nil
    }

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        view.window ?? ASPresentationAnchor()
    }

    #if DEBUG
    /// Dev: `-gog-focus` puts the cursor in the email field, for the keyboard's screenshot;
    /// `-gog-google` presses GOG's Google button, as a player would (its sheet opens).
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        if DevArgs.has("-gog-focus") { webView.evaluateJavaScript("document.getElementById('login_username').focus()") }
        if DevArgs.has("-gog-google"), webView.url?.host == "login.gog.com" {
            webView.evaluateJavaScript("document.querySelector('.ext-acc-google-popup-login:not(.is-hidden)')?.click()")
        }
    }
    #endif

    /// The page itself didn't load (no connection, GOG down): back to the app.
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        failed(error)
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        failed(error)
    }

    private func failed(_ error: Error) {
        let e = error as NSError
        if e.domain == NSURLErrorDomain && e.code == NSURLErrorCancelled { return }   // a page replaced by the next
        if e.domain == WKError.errorDomain && e.code == 102 { return }               // the code's redirect, stopped above
        finish(.failed)
    }
}

/// A provider's sign-in (Google, Steam, Discord, Xbox) for GOG, outside the web view: GOG's
/// "login process", the route its own launcher takes with a browser (GOG's login page's
/// handleRedirectLogin). POST login.gog.com/login_process/<provider> answers a process id and
/// the provider's first page; that page runs in ASWebAuthenticationSession (ephemeral, so
/// nothing is kept here either, and no system "wants to sign in" prompt); GET
/// login.gog.com/login_process/<id> says "in_progress" until the provider hands back, then
/// "finished" with a login token. The asking is done by GOG's page itself (its cookies, its
/// origin), never by us. The sheet never calls back (GOG's last page is its own): the
/// token is the sign that it's done, and the sheet is closed for the player.
@MainActor
final class ExternalSignIn {
    private let page: WKWebView
    private let done: @MainActor (String?) -> Void
    private var session: ASWebAuthenticationSession?
    private var polling: Task<Void, Never>?
    private var over = false

    /// The provider a popup is for: external-accounts.gog.com/login/providers/<name>/init.
    static func provider(from url: URL) -> String? {
        let parts = url.pathComponents
        guard url.host == "external-accounts.gog.com", parts.count == 5, parts[1] == "login", parts[2] == "providers",
              parts[4] == "init", parts[3].allSatisfy({ $0.isASCII && $0.isLetter }) else { return nil }
        return parts[3]
    }

    /// Where the page signs in with the token (GOG's page's own next step).
    static func signIn(with token: String) -> URL {
        var c = URLComponents(string: "https://login.gog.com/on_login_success_external")!
        c.queryItems = [URLQueryItem(name: "login_token", value: token)]
        return c.url!
    }

    /// Asks GOG for the process and opens the provider; `done` hears the token, or nil
    /// (the player closed the sheet, GOG said no): the page is still there to try again.
    init(provider: String, page: WKWebView, anchor: ASWebAuthenticationPresentationContextProviding,
         done: @escaping @MainActor (String?) -> Void) {
        self.page = page
        self.done = done
        Task { await begin(provider, anchor: anchor) }
    }

    /// GOG's answer to a request the page makes, as JSON; nil if there was none.
    private func ask(_ path: String, post: Bool = false) async -> [String: Any]? {
        let js = """
        const r = await fetch('https://login.gog.com' + path, {method: post ? 'POST' : 'GET', credentials: 'include',
            headers: {'X-Requested-With': 'XMLHttpRequest', 'Accept': 'application/json'}});
        return r.ok ? await r.text() : '';
        """
        guard let text = try? await page.callAsyncJavaScript(js, arguments: ["path": path, "post": post], contentWorld: .page) as? String,
              let data = text.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private func begin(_ provider: String, anchor: ASWebAuthenticationPresentationContextProviding) async {
        guard let reply = await ask("/login_process/" + provider, post: true),
              let id = (reply["process_id"] as? String) ?? (reply["process_id"] as? NSNumber)?.stringValue,
              let start = (reply["process_init_url"] as? String).flatMap(URL.init(string:)),
              start.scheme == "https", start.host?.hasSuffix(".gog.com") == true,
              id.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber) }) else { NSLog("GOG: %@ sign-in didn't start", provider); end(nil); return }
        // Never called back by a page (none leads to this scheme): it ends when the player
        // closes the sheet, or when the token comes and it is closed for them.
        let session = ASWebAuthenticationSession(url: start, callback: .customScheme("pointyclicky-gog")) { [weak self] _, _ in
            Task { @MainActor in self?.sheetClosed() }
        }
        session.prefersEphemeralWebBrowserSession = true
        session.presentationContextProvider = anchor
        self.session = session
        guard session.start() else { end(nil); return }
        NSLog("GOG: %@ sign-in opened in the sign-in sheet", provider)
        polling = Task { await poll(id) }
    }

    /// Asks GOG how the process is going, once a second, while the sheet is up (and a
    /// little after, for a sign-in finished just as the sheet was closed).
    private func poll(_ id: String) async {
        var grace = 8
        while !Task.isCancelled, !over {
            try? await Task.sleep(for: .seconds(1))
            if let reply = await ask("/login_process/" + id), reply["status"] as? String == "finished",
               let token = reply["login_token"] as? String, !token.isEmpty {
                NSLog("GOG: the provider's sign-in finished")
                end(token)
                return
            }
            if session == nil { grace -= 1; if grace <= 0 { end(nil); return } }
        }
    }

    private func sheetClosed() {
        session = nil
        if polling == nil { end(nil) }
    }

    /// Over: the sheet closed for the player, the asking stopped, the page told.
    private func end(_ token: String?) {
        guard !over else { return }
        over = true
        polling?.cancel()
        session?.cancel()
        session = nil
        done(token)
    }

    /// The screen went (Cancel, the code arrived): close the sheet without a word.
    func end() {
        guard !over else { return }
        over = true
        polling?.cancel()
        session?.cancel()
        session = nil
    }
}
