// Android: screens/SettingsView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Setup: the small, plain screen behind the cog. GOG, the preferred game
/// language, About and the links Apple
/// wants, the version, MT-32 sound, a wipe, and the Apexx Apps mark at the
/// bottom. Seven taps on the mark ask for a password, which the server checks (Extras).
struct SettingsView: View {
    /// A section to open at (a game's page links to MT-32 sound).
    enum Focus: Hashable { case mt32, purchases }
    var focus: Focus? = nil
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    @Environment(\.openURL) private var openURL
    @State private var taps = 0
    @State private var askingCode = false
    @State private var code = ""
    @State private var codeReply: String?
    @State private var confirmWipe = false
    @State private var resetCloud = false
    @State private var signingIn = false
    @State private var removingROM: MT32.Slot?
    @State private var choosingLanguage = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack {
            ScrollViewReader { proxy in
            ScrollView {
                Group {
                if layout == .compact {
                    PixelVStack(alignment: .leading, spacing: Space.screen) {
                        ScreenTitle("Setup")
                        gog
                        language
                        backdrop
                        plusIfOffered
                        purchases
                            .id(Focus.purchases)
                        #if DEBUG
                        devFree
                        #endif
                        mt32
                        about
                        startOver
                        apexx
                        PixelSpacer(Space.screen)
                    }
                } else if let focus {
                    // Opened at one card from elsewhere (a game's page: MT-32 sound): on a big
                    // screen that card on its own, by the standalone pages rule, not Setup's
                    // columns scrolled to it.
                    PixelVStack(alignment: .leading, spacing: Space.screen) {
                        SectionHeader(title: "Setup", accent: true)
                        switch focus {
                        case .mt32: mt32
                        case .purchases: purchaseCards
                        }
                        PixelSpacer(Space.screen)
                    }
                    .standalonePage()
                } else {
                    // The iPad (docs/ipad/wireframes, frames 5 and 6): the same cards in three
                    // groups, columns flowing on their own, never balanced or filled.
                    PixelVStack(alignment: .leading, spacing: Space.screen) {
                        SectionHeader(title: "Setup", accent: true)
                        if layout == .wide {
                            PixelHStack(alignment: .top, spacing: Wide.gutter) { groups }
                        } else {
                            // Upright, two columns: each group in turn goes to the shorter one
                            // (Simon's review, 9 Dec 2026), so neither runs on alone.
                            FlowColumns(spacing: Wide.gutter, rowSpacing: Space.screen) { groups }
                        }
                        PixelSpacer(Space.screen)
                    }
                }
                }
                .pad(.horizontal, Space.screen)
                .pad(.top, Space.header)
            }
            // Once the page is laid out (on appear it isn't yet, and the scroll goes nowhere).
            .task {
                var focus = focus
                #if DEBUG
                if DevArgs.has("-purchases") { focus = .purchases }   // dev: Setup, open at Your purchases
                #endif
                guard let focus, layout == .compact else { return }
                try? await Task.sleep(for: .milliseconds(150))
                withAnimation { proxy.scrollTo(focus, anchor: .top) }
            }
            }
            if askingCode { codePrompt }
            if let removingROM { removeROMPrompt(removingROM) }
            if confirmWipe { wipePrompt }
            if signingIn { GOGFlow { signingIn = false } }
            if choosingLanguage { PreferredLanguageDialog { choosingLanguage = false } }
        }
        #if DEBUG
        .onAppear {                                       // dev: GOG's sign-in, or the preferred language's choice
            if DevArgs.has("-gog-signin") { signingIn = true }
            if DevArgs.has("-preferred-language") { choosingLanguage = true }
        }
        #endif
    }

    @Environment(\.layout) private var layout

    private var gog: some View { GOGPanel { signingIn = true }.pixelCard() }
    private var mt32: some View { MT32Panel { removingROM = $0 }.pixelCard().id(Focus.mt32) }
    // Always there outside Xcode: App Review's builds count as beta (sandbox
    // receipt), and Amya's 2.3 rejection was a subscription the reviewer couldn't find.
    @ViewBuilder private var plusIfOffered: some View {
        if Plus.shared.product != nil || Plus.shared.active || !Plus.isDebug || previewPrice != nil { plus }
    }
    @ViewBuilder private var appCards: some View {
        backdrop
        about
        startOver
        #if DEBUG
        devFree
        #endif
        apexx
    }
    @ViewBuilder private var purchaseCards: some View {
        plusIfOffered
        purchases.id(Focus.purchases)
    }

    /// One of the iPad's Setup groups: its word, then its cards.
    /// A big screen's three groups, in order, however the columns hold them.
    @ViewBuilder private var groups: some View {
        group("Your games") { gog; language; mt32 }
        group("The app") { appCards }
        group("Purchases") { purchaseCards }
    }

    private func group<C: View>(_ title: String, @ViewBuilder _ cards: () -> C) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            PixelText(title.uppercased(), face: .small, color: theme.cream)
            cards()
        }
        .frame(maxWidth: .infinity, alignment: .top)
    }

    // MARK: The preferred game language (docs/LANGUAGES.md)

    /// The one language setting: what games from GOG come in. Its words and its choice are LanguageChoice's.
    private var language: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: LanguageWords.preferred)
            PreferredLanguageButton(named: false) { choosingLanguage = true }
            PixelText(LanguageWords.preferredNote, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
        .pixelCard()
    }

    // MARK: While you play

    /// Behind the game (the glow around a game, in steps to black) and Subtitles.
    private var backdrop: some View {
        WhileYouPlay().pixelCard()
    }

    // MARK: PointyClicky+

    private var previewPrice: String? {
        #if DEBUG
        return Plus.previewPrice
        #else
        return nil
        #endif
    }

    private var plus: some View {
        let p = Plus.shared
        return PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "PointyClicky+")
            if p.active {
                PixelText(p.renews.map { "Subscribed. Renews \(Format.day($0))." } ?? "Subscribed.",
                          color: theme.cream)
                PixelButton("Manage subscription", icon: "external", style: .secondary, fullWidth: true) { Task { await p.manage() } }
            } else {
                PlusOffer(previewPrice: previewPrice)
            }
            if CloudSaves.shared.allowed {
                PixelHStack(spacing: Space.row) {
                    PixelCheckbox(on: Binding(get: { CloudSaves.shared.on }, set: { CloudSaves.shared.on = $0 }))
                    PixelText("Saves in iCloud, on every device", color: theme.cream)
                }
            }
        }
        .pixelCard()
        // The iPad's featured edge (the review, 7 Dec 2026; the iPhone's: a take-back).
        .overlay(alignment: .top) { if layout != .compact { PixelRule(theme.amber).pad(.horizontal, Space.line) } }
    }

    // MARK: What's been bought

    /// What Restore purchases found, to say so (nil: not pressed).
    @State private var restored: Bool?

    /// What this Apple Account holds (PointyClicky+, each game's Hint Pass), and Restore
    /// purchases, always in view: a pass bought on another iPhone arrives by itself, and
    /// this is the button for when it hasn't.
    private var purchases: some View {
        let p = Plus.shared
        let held = p.heldPasses.map { Catalog.game($0)?.title ?? $0 }.sorted()
        return PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: layout == .compact ? "Your purchases" : PassWords.restore)
            if p.active { PixelText("PointyClicky+", color: theme.cream) }
            ForEach(held, id: \.self) { title in
                PixelText(PassWords.held(title), color: theme.cream).fixedSize(horizontal: false, vertical: true)
            }
            if !p.active && held.isEmpty {
                PixelText(PassWords.nothingBought, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            }
            PixelButton(PassWords.restore, style: .secondary, fullWidth: true) { Task { restored = await p.restore() } }
            if let restored {
                PixelText(restored ? PassWords.restored : PassWords.nothingToRestore, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .pixelCard()
        #if DEBUG
        .task { if DevArgs.has("-restore") { restored = await p.restore() } }   // dev: Restore purchases, pressed
        #endif
    }

    #if DEBUG
    /// Xcode builds only: try the free puzzles on a phone that has PointyClicky+.
    @State private var testingFree = Plus.testingFree
    private var devFree: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "Developer")
            PixelHStack(spacing: Space.row) {
                PixelCheckbox(on: Binding(get: { testingFree }, set: { testingFree = $0; Plus.testingFree = $0 }))
                PixelText("Test as a free player", color: theme.cream)
            }
            PixelText("Only in builds from Xcode. NudgeAI treats this phone as having bought nothing: three puzzles in each game, then the offer.",
                      face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
        .pixelCard()
    }
    #endif

    // MARK: About

    private var about: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "About PointyClicky")
            PixelRow(label: "Version", value: versionLabel)
            // Both through the review sheet (16 Nov 2026): the stars, then the App Store or a note.
            sheetRow("star", "Rate PointyClicky") { ReviewAsk.shared.mode = .rate }
            sheetRow("mouth", "Something wrong? Tell us") { ReviewAsk.shared.mode = .tell }
            link("info", "What's New", AppLinks.page("whatsnew"))
            link("bulb", "Support", AppLinks.page("support"))
            link("lock", "Privacy Policy", AppLinks.page("privacy"))
            link("disk", "Terms of Use", AppLinks.page("terms"))
            PixelRow(label: "Created by", value: "Apexx Apps")
            // The engine under every game, credited, and the licences it all comes under.
            PixelText("Built on ScummVM, free software by the ScummVM Team. PointyClicky is free software too, under the GNU GPL.",
                      face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            NavigationLink(value: Route.licences) { rowLabel("info", "Licences and source code", trailing: "chevron-right") }
                .buttonStyle(.plain)
        }
        .pixelCard()
    }

    private var versionLabel: String {
        #if DEBUG
        return "\(AppLinks.version) (\(AppLinks.build)) · Xcode"
        #else
        return AppLinks.version
        #endif
    }

    /// One About row: its icon, its words, and where it goes (out of the app, or on).
    private func rowLabel(_ icon: String, _ title: String, trailing: String) -> some View {
        PixelHStack(spacing: Space.row) {
            PixelIcon(icon, color: theme.amber)
            PixelText(title, color: theme.cream)
            Spacer()
            PixelIcon(trailing, color: theme.dim)
        }
        .pad(.vertical, Space.line)
    }

    private func link(_ icon: String, _ title: String, _ url: URL) -> some View {
        Button { Sfx.play(.tap); openURL(url) } label: { rowLabel(icon, title, trailing: "external") }
            .buttonStyle(.plain)
    }

    private func sheetRow(_ icon: String, _ title: String, open: @escaping () -> Void) -> some View {
        Button { Sfx.play(.tap); open() } label: { rowLabel(icon, title, trailing: "chevron-right") }
            .buttonStyle(.plain)
    }

    // MARK: MT-32 sound

    private func removeROMPrompt(_ slot: MT32.Slot) -> some View {
        let file = slot.file
        return ConfirmDialog(title: "Remove the \(file)?",
                             message: "MT-32 sound stops until it's back. You can add it again from Files.",
                             keep: "Keep it", deed: "Remove", icon: "trash",
                             cancel: { removingROM = nil },
                             confirm: { MT32.shared.remove(slot); Sfx.play(.confirm); removingROM = nil })
    }

    // MARK: Start over

    private var startOver: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "Start over")
            PixelText("Back to a fresh install: every game, save, journal and setting on this \(UIDevice.current.model) goes. Your PointyClicky+ subscription stays. Saves in iCloud come back, unless you choose to reset iCloud too.",
                      color: theme.muted).fixedSize(horizontal: false, vertical: true)
            PixelButton("Reset to a fresh install", icon: "trash", style: .destructive) { confirmWipe = true }
        }
        .pixelCard()
    }

    private var wipePrompt: some View {
        let here = "Deletes every game, save, journal and setting on this \(UIDevice.current.model), as if PointyClicky had just been installed."
        let cloud = CloudSaves.shared.available
        return ConfirmDialog(title: "Reset to a fresh install?",
                             message: here + (!cloud ? " There is no undo."
                                 : resetCloud ? " Your saves in iCloud go too, on every device. There is no undo."
                                 : " Saves in iCloud aren't touched. There is no undo."),
                             keep: "Don't reset", deed: "Go ahead", icon: "trash",
                             extra: cloud ? AnyView(cloudChoice) : nil,
                             cancel: { confirmWipe = false; resetCloud = false },
                             confirm: {
                                 let alsoCloud = cloud && resetCloud
                                 Task { await library.resetToFreshInstall(cloud: alsoCloud) }
                                 Sfx.play(.confirm); confirmWipe = false; resetCloud = false; dismiss()
                             })
    }

    /// Off unless ticked: a fresh start here never costs another device its saves by accident.
    private var cloudChoice: some View {
        PixelHStack(spacing: Space.row) {
            PixelCheckbox(on: $resetCloud)
            PixelText("Also reset iCloud: my saves on every device", color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    // MARK: Apexx

    private var apexx: some View {
        PixelVStack(spacing: Space.tight) {
            PixelIcon("apexx", color: .white)
                .pad(.vertical, Space.header)
                .frame(maxWidth: .infinity)
                .touchable()
                .onTapGesture {
                    taps += 1
                    if taps >= 7 { taps = 0; Sfx.play(.pickup); code = ""; codeReply = nil; askingCode = true }
                }
            PixelText("Made in the UK", face: .small, color: theme.dim)
            if let grant = Extras.shared.grant {
                // One line, on one baseline: the server's words and the way to lock it again.
                PixelHStack(alignment: .firstTextBaseline, spacing: Space.row) {
                    PixelText(grant.status, face: .small, color: theme.green)
                    PixelButton("Lock", style: .ghost) { Extras.shared.lock(); Sfx.play(.back) }
                }
            }
        }
        .frame(maxWidth: .infinity)
    }

    /// The code prompt: a plain field in the dialog, in the monospaced face.
    private var codePrompt: some View {
        Overlay(dismiss: { askingCode = false }) {
            PixelDialog(title: "Code?", footer: AnyView(PixelHStack(spacing: Space.gap) {
                PixelButton("Never mind", style: .secondary, fullWidth: true) { askingCode = false }
                PixelButton("Enter", style: .primary, fullWidth: true, action: submitCode)
            })) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelTextField(text: $code, caps: true, onSubmit: submitCode)
                    if let codeReply { PixelText(codeReply, face: .small, color: theme.red) }
                }
            }
        }
    }

    private func submitCode() {
        let entered = code
        Task {
            switch await Extras.shared.unlock(entered) {
            case .yes: Sfx.play(.confirm); askingCode = false; return
            case .no: codeReply = "No."
            case .busy: codeReply = "Too many tries. Wait a minute."
            case .offline: codeReply = "Can't reach the server."
            }
            Sfx.play(.error)
        }
    }
}
