// Android: screens/GOGFlow.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import WebKit

/// The GOG account, everywhere it appears: Setup's panel, the Add tab's
/// My GOG library, GOG's own sign-in page (full screen, a plain iOS screen), and the list of games the
/// account owns. A screen shows `GOGFlow` over itself when one of these asks.
enum GOGStep: Equatable {
    case signIn
    /// The owned games. Nothing downloads until a tap (10 Nov 2026).
    case library
}

/// Setup's GOG panel, at the top of Setup.
struct GOGPanel: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let open: (GOGStep) -> Void
    private var gog: GOGAccount { GOGAccount.shared }

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "GOG")
            if gog.connected {
                PixelHStack(spacing: Space.gap) {
                    PixelIcon("check", color: theme.cyan)
                    PixelText(gog.username.map { "Connected as \($0)" } ?? "Connected", color: theme.cream)
                }
                PixelText("Games you own on GOG install from here, and a game you buy while the GOG screen is open installs on its own.", face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                let waiting = gog.waiting(in: library).count
                if waiting > 0 {
                    PixelButton("Your GOG games (\(waiting))", icon: "download", style: .secondary, fullWidth: true) { open(.library) }
                }
                PixelButton("Disconnect", icon: "close", style: .ghost) { gog.disconnect() }
            } else {
                if gog.lost {
                    PixelText("GOG signed you out. Connect again to carry on.", color: theme.red)
                        .fixedSize(horizontal: false, vertical: true)
                }
                PixelText("Connect your GOG account and the games you own install with a tap, no downloading by hand. You sign in on GOG's own page; PointyClicky never sees your password.", color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                PixelButton("Connect your GOG account", icon: "external", style: .secondary, fullWidth: true) { open(.signIn) }
            }
        }
    }
}

/// GOG's sign-in, then the games the account owns. One overlay, started at either step.
struct GOGFlow: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @State var step: GOGStep
    /// Signing in from the GOG purchase screen: back to it once connected, no library list.
    var backAfterSignIn = false
    let close: () -> Void
    @State private var failed = false
    @State private var swapping = false
    /// GOG's page is up, full screen; it opens as the sign-in step starts.
    @State private var pageOpen = true
    @State private var checked = false
    /// Ticked to install. Nothing is ticked to start with (10 Nov 2026).
    @State private var ticked: Set<String> = []
    /// The language choice over the list: one game's own, or the preferred language's.
    @State private var languageOf: Game?
    @State private var preferring = false
    private var gog: GOGAccount { GOGAccount.shared }

    var body: some View {
        switch step {
        case .signIn: signIn
        case .library: owned
        }
    }

    // MARK: Sign in

    /// GOG's page runs full screen as a plain iOS screen (`GOGSignInPage`); this side
    /// only shows what comes after it: Connecting…, or that it didn't work.
    private var signIn: some View {
        ZStack {
            if swapping || failed {
                Overlay(dismiss: swapping ? nil : close) {
                    PixelDialog(title: "Sign in to GOG", footer: swapping ? nil : AnyView(PixelVStack(alignment: .leading, spacing: Space.header) {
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
        if ok { Sfx.play(.confirm); if backAfterSignIn { close() } else { step = .library } } else { Sfx.play(.error); failed = true }
        swapping = false
    }

    // MARK: The owned games

    /// The catalogue's games this account owns, here or not.
    private var games: [Game] { gog.ownedGames }
    private var waiting: [Game] { gog.waiting(in: library) }

    private var owned: some View {
        ZStack {
            ownedList
            if let game = languageOf {
                LanguageDialog(game: game, current: gog.language(for: game), here: [], onGOG: gog.languages(game), installed: false,
                               pick: { gog.choose($0, for: game); languageOf = nil }, download: { _ in }, close: { languageOf = nil })
            } else if preferring {
                PreferredLanguageDialog(explain: true) { preferring = false }
            }
        }
    }

    private var ownedList: some View {
        Overlay(dismiss: close) {
            PixelDialog(title: "Your GOG games", footer: AnyView(TickFooter(choice: checked && !games.isEmpty ? choice : nil, close: close))) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    if !checked {
                        PixelHStack(spacing: Space.gap) { BlinkCursor(); PixelText("Looking at your GOG library…", color: theme.muted) }
                    } else if games.isEmpty {
                        PixelText("None of the games PointyClicky plays are in your GOG library yet.", color: theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                    } else {
                        // The language the games come in, where a waiting game says its own below.
                        TickList(choice: choice, lead: { if !waiting.isEmpty { PreferredLanguageButton { preferring = true } } }, extra: { EmptyView() })
                    }
                }
            }
        }
        .task {
            await gog.refresh()
            for g in games { _ = await gog.pick(for: g) }
            checked = true
            #if DEBUG
            if DevArgs.has("-gog-tick-all") { ticked = Set(waiting.map(\.id)) }   // the store shot: the waiting games ticked
            #endif
            // Then what each waiting game downloads, as GOG answers (no size until it has).
            for g in waiting { await gog.measure(g) }
            #if DEBUG
            // The language choice over the list: one game's (`-gog-language <game>`), or the preferred language's.
            if let g = DevArgs.value("-gog-language").flatMap(Catalog.game) { languageOf = g }   // its dialog, open
            if DevArgs.has("-preferred-language") { preferring = true }
            Shot.reach(.gogSizes)
            #endif
        }
    }

    /// The list and its Install, as one choice (TickList in the content, TickFooter below).
    private var choice: TickChoice {
        TickChoice(rows: games.map(row), ticked: $ticked, busy: gog.installingAll, install: installTicked)
    }

    /// Not tied to the dialog: closing it never stops a download. Only games
    /// still waiting go (one installed meanwhile drops out).
    private func installTicked(_ ids: [String]) {
        let games = waiting.filter { ids.contains($0.id) }
        ticked = []
        Task { await gog.install(games, into: library) }
    }

    /// One game in the tick-list: tickable while it's waiting to come in, and then with
    /// the language it comes in once GOG has said what it has (GOGAccount.coming): a
    /// control where GOG has the game as a copy a language, plain words where it hasn't.
    private func row(_ game: Game) -> TickRow {
        let colour: Color = library.isOnDevice(game) ? theme.amber : gog.installable(game) == false ? theme.dim : theme.muted
        let tickable = waiting.contains { $0.id == game.id }
        let coming = tickable ? gog.coming(game) : nil
        return .init(id: game.id, game: game, title: game.shortTitle, status: status(game), ink: colour,
                     tickable: tickable, bytes: game.downloadBytes(route: .gog),
                     note: coming.map(LanguageWords.coming), noteAction: coming?.choice == true ? { languageOf = game } : nil)
    }

    private func status(_ game: Game) -> String {
        if library.isOnDevice(game) { return "Installed" }   // "library" is GOG's word on this sheet (12 Nov 2026)
        if let s = Installs.shared.stage[game.id] { return s.caption() }
        switch gog.installable(game) {
        case .some(false): return "No download we can open on GOG: bring the files"
        case .some(true): return "Ready to install" + (game.downloadBytes(route: .gog).map { " · \(Format.bytes($0))" } ?? "")
        case nil: return "Checking…"
        }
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
                present(nav, animated: true)
                shown = nav
            } else if !wanted, let page = shown {
                page.dismiss(animated: true)
                shown = nil
            }
        }

        /// The page has closed itself (see GOGSignInController.finish).
        private func finish(_ outcome: Outcome) {
            wanted = false
            shown = nil
            done(outcome)
        }
    }
}

final class GOGSignInController: UIViewController, WKNavigationDelegate {
    private let done: @MainActor (GOGSignInPage.Outcome) -> Void
    private let web: WKWebView
    private let spinner = UIActivityIndicatorView(style: .medium)
    private var loading: NSKeyValueObservation?
    private var finished = false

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

    #if DEBUG
    /// Dev: `-gog-focus` puts the cursor in the email field, for the keyboard's screenshot.
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        if DevArgs.has("-gog-focus") { webView.evaluateJavaScript("document.getElementById('login_username').focus()") }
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
