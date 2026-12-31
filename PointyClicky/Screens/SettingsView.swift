// Android: screens/SettingsView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Setup: the small, plain screen behind the cog. GOG, the preferred game
/// language, While you play, Menu sounds, About and the links Apple
/// wants, the version, MT-32 sound, a wipe, and the Apexx Apps mark at the
/// bottom. Seven taps on the mark ask for a password, which the server checks (Extras).
///
/// Every card is its own small view, and so is each layout: one view nesting them all
/// made a generic type so deep that Swift's runtime, building it on first use, ran out
/// of the main thread's stack on a device (12 Dec 2026, the Sounds card the last straw).
/// Keep each body shallow: a new card is a new struct here, never another property.
struct SettingsView: View {
    /// Its name, everywhere it's said: the screen's title, the cog's VoiceOver label on the
    /// phone's Home and in the big screen's header.
    static let title = "Setup"
    /// A section to open at (a game's page links to MT-32 sound; a notice's `setup` button, by its
    /// board name: docs/NOTICES.md).
    enum Focus: Hashable {
        case gog, language, whileYouPlay, purchases, mt32, about
        /// The names a notice's `setup` button may give; any other is no notice on this build.
        init?(board name: String) {
            switch name {
            case "gog": self = .gog
            case "language": self = .language
            case "controls": self = .whileYouPlay
            case "purchases": self = .purchases
            case "mt32": self = .mt32
            case "about": self = .about
            default: return nil
            }
        }
    }
    var focus: Focus? = nil
    @Environment(\.layout) private var layout
    @State private var prompts = SetupPrompts()

    var body: some View {
        ZStack {
            ScrollViewReader { proxy in
                ScrollView { SetupPage(focus: focus) }
                    // Once the page is laid out (on appear it isn't yet, and the scroll goes nowhere).
                    .task {
                        var focus = focus
                        #if DEBUG
                        if DevArgs.has("-purchases") { focus = .purchases }   // dev: Setup, open at Your purchases
                        if DevArgs.has("-while-you-play") { focus = .whileYouPlay }   // dev: Setup, open at While you play
                        #endif
                        guard let focus, layout == .compact else { return }
                        try? await Task.sleep(for: .milliseconds(150))
                        var anchor = UnitPoint.top
                        #if DEBUG
                        if DevArgs.has("-panel-end") { anchor = .bottom }   // dev: that card's foot (While you play's Controls)
                        #endif
                        withAnimation { proxy.scrollTo(focus, anchor: anchor) }
                    }
            }
            SetupPromptLayer()
        }
        .environment(prompts)
        #if DEBUG
        .onAppear {                                       // dev: the preferred language's choice
            if DevArgs.has("-preferred-language") { prompts.choosingLanguage = true }
            if DevArgs.has("-notices-list") { prompts.devNotices = true }   // dev: Developer › Notices open
        }
        #endif
    }
}

/// What Setup's cards open over the page: each card says so here, and the layer shows it.
@MainActor @Observable private final class SetupPrompts {
    var askingCode = false
    var confirmWipe = false
    var removingROM: MT32.Slot?
    var choosingLanguage = false
    /// Developer › Notices (DEBUG builds only: App/DevNotices.swift).
    var devNotices = false
}

// MARK: The page, in its three layouts

private struct SetupPage: View {
    let focus: SettingsView.Focus?
    @Environment(\.layout) private var layout

    var body: some View {
        Group {
            if layout == .compact {
                CompactSetup()
            } else if let focus {
                FocusedSetup(focus: focus)
            } else {
                WideSetup()
            }
        }
        .pad(.horizontal, Space.screen)
        .pad(.top, Space.header)
    }
}

/// The phone: every card in one column.
private struct CompactSetup: View {
    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            ScreenTitle(SettingsView.title)
            if TVCast.onThisDevice { TVCard() }       // Apple TV (docs/tv/POC.md)
            GOGCard()
                .id(SettingsView.Focus.gog)
            LanguageCard()
                .id(SettingsView.Focus.language)
            WhileYouPlayCard()
                .id(SettingsView.Focus.whileYouPlay)
            SoundsCard()
            PlusIfOffered()
            PurchasesCard()
                .id(SettingsView.Focus.purchases)
            #if DEBUG
            DevFreeCard()
            #endif
            MT32Card()
            AboutCard()
                .id(SettingsView.Focus.about)
            StartOverCard()
            ApexxMark()
            PixelSpacer(Space.screen)
        }
    }
}

/// Opened at one card from elsewhere (a game's page: MT-32 sound): on a big screen that
/// card on its own, by the standalone pages rule, not Setup's columns scrolled to it.
private struct FocusedSetup: View {
    let focus: SettingsView.Focus

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            SectionHeader(title: SettingsView.title, accent: true)
            switch focus {
            case .gog: GOGCard()
            case .language: LanguageCard()
            case .mt32: MT32Card()
            case .purchases: PurchaseCards()
            case .whileYouPlay: WhileYouPlayCard()
            case .about: AboutCard()
            }
            PixelSpacer(Space.screen)
        }
        .standalonePage()
    }
}

/// The iPad (docs/ipad/wireframes, frames 5 and 6): the same cards in three groups,
/// columns flowing on their own, never balanced or filled.
private struct WideSetup: View {
    @Environment(\.layout) private var layout

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            SectionHeader(title: SettingsView.title, accent: true)
            if layout == .wide {
                PixelHStack(alignment: .top, spacing: Wide.gutter) { SetupGroups() }
            } else {
                // Upright, two columns: each group in turn goes to the shorter one
                // (Simon's review, 9 Dec 2026), so neither runs on alone.
                FlowColumns(spacing: Wide.gutter, rowSpacing: Space.screen) { SetupGroups() }
            }
            PixelSpacer(Space.screen)
        }
    }
}

/// A big screen's three groups, in order, however the columns hold them.
private struct SetupGroups: View {
    var body: some View {
        SetupGroup(title: "Your games") { GOGCard(); LanguageCard(); MT32Card() }
        SetupGroup(title: "The app") { AppCards() }
        SetupGroup(title: "Purchases") { PurchaseCards() }
    }
}

/// One of the iPad's Setup groups: its word, then its cards.
private struct SetupGroup<Cards: View>: View {
    let title: String
    @ViewBuilder let cards: Cards
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            PixelText(title.uppercased(), face: .small, color: theme.cream)
            cards
        }
        .frame(maxWidth: .infinity, alignment: .top)
    }
}

private struct AppCards: View {
    var body: some View {
        if TVCast.onThisDevice { TVCard() }
        WhileYouPlayCard()
        SoundsCard()
        AboutCard()
        StartOverCard()
        #if DEBUG
        DevFreeCard()
        #endif
        ApexxMark()
    }
}

private struct PurchaseCards: View {
    var body: some View {
        PlusIfOffered()
        PurchasesCard().id(SettingsView.Focus.purchases)
    }
}

// MARK: Your games

private struct GOGCard: View {
    var body: some View { GOGPanel().pixelCard() }
}

private struct MT32Card: View {
    @Environment(SetupPrompts.self) private var prompts
    var body: some View { MT32Panel { prompts.removingROM = $0 }.pixelCard().id(SettingsView.Focus.mt32) }
}

/// The preferred game language (docs/LANGUAGES.md): what games from GOG come in.
/// Its words and its choice are LanguageChoice's.
private struct LanguageCard: View {
    @Environment(SetupPrompts.self) private var prompts
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: LanguageWords.preferred)
            PreferredLanguageButton(named: false) { prompts.choosingLanguage = true }
            PixelText(LanguageWords.preferredNote, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
        .pixelCard()
    }
}

// MARK: The app

/// While you play: behind the game (the glow around a game, in steps to black) and Subtitles.
private struct WhileYouPlayCard: View {
    var body: some View { WhileYouPlay().pixelCard() }
}

/// Menu sounds: the app's clicks and blips, on or off.
private struct SoundsCard: View {
    var body: some View { MenuSounds().pixelCard() }
}

private struct AboutCard: View {
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "About PointyClicky")
            PixelRow(label: "Version", value: versionLabel)
            // This phone behind the store (docs/NOTICES.md): there until it's up to date.
            if let newer = Noticeboard.shared.behind { UpdateRow(version: newer) { Noticeboard.openStore() } }
            // Both through the review sheet (16 Nov 2026): the stars, then the App Store or a note;
            // "Something wrong?" can send the app's log too (24 Dec 2026).
            AboutRow(icon: "star", title: "Rate PointyClicky") { ReviewAsk.shared.mode = .rate }
            AboutRow(icon: "mouth", title: ReviewSheet.Words.tellRow) { ReviewAsk.shared.tell() }
            AboutLink(icon: "info", title: "What's New", url: AppLinks.page("whatsnew"))
            AboutLink(icon: "bulb", title: "Support", url: AppLinks.page("support"))
            AboutLink(icon: "lock", title: "Privacy Policy", url: AppLinks.page("privacy"))
            AboutLink(icon: "disk", title: "Terms of Use", url: AppLinks.page("terms"))
            PixelRow(label: "Created by", value: "Apexx Apps")
            // The engine under every game, credited, and the licences it all comes under.
            PixelText("Built on ScummVM, free software by the ScummVM Team. PointyClicky is free software too, under the GNU GPL.",
                      face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            NavigationLink(value: Route.licences) { AboutRowLabel(icon: "info", title: "Licences and source code", trailing: "chevron-right") }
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
}

/// One About row: its icon, its words, and where it goes (out of the app, or on).
private struct AboutRowLabel: View {
    let icon: String
    let title: String
    let trailing: String
    @Environment(\.theme) private var theme

    var body: some View {
        PixelHStack(spacing: Space.row) {
            PixelIcon(icon, color: theme.amber)
            PixelText(title, color: theme.cream)
            Spacer()
            PixelIcon(trailing, color: theme.dim)
        }
        .pad(.vertical, Space.line)
        .tapRow()
    }
}

/// An About row that leaves the app for the site.
private struct AboutLink: View {
    let icon: String
    let title: String
    let url: URL
    @Environment(\.openURL) private var openURL

    var body: some View {
        Button { Sfx.play(.tap); openURL(url) } label: { AboutRowLabel(icon: icon, title: title, trailing: "external") }
            .buttonStyle(.plain)
    }
}

/// An About row that opens a sheet in the app.
private struct AboutRow: View {
    let icon: String
    let title: String
    let open: () -> Void

    var body: some View {
        Button { Sfx.play(.tap); open() } label: { AboutRowLabel(icon: icon, title: title, trailing: "chevron-right") }
            .buttonStyle(.plain)
    }
}

private struct StartOverCard: View {
    @Environment(SetupPrompts.self) private var prompts
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "Start over")
            PixelText("Back to a fresh install: every game, save, journal and setting on this \(UIDevice.current.model) goes. Your PointyClicky+ subscription stays. Saves in iCloud come back, unless you choose to reset iCloud too.",
                      color: theme.muted).fixedSize(horizontal: false, vertical: true)
            PixelButton("Reset to a fresh install", icon: "trash", style: .destructive) { prompts.confirmWipe = true }
        }
        .pixelCard()
    }
}

/// Apple TV: pairing one (docs/tv/POC.md).
private struct TVCard: View {
    var body: some View { TVPairingPanel().pixelCard() }
}

#if DEBUG
/// Xcode builds only: try the free puzzles on a phone that has PointyClicky+, and every kind of
/// notice on Home (Notices: App/DevNotices.swift).
private struct DevFreeCard: View {
    @State private var testingFree = Plus.testingFree
    @Environment(SetupPrompts.self) private var prompts
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "Developer")
            PixelHStack(spacing: Space.row) {
                PixelCheckbox(on: Binding(get: { testingFree }, set: { testingFree = $0; Plus.testingFree = $0 }))
                PixelText("Test as a free player", color: theme.cream)
            }
            PixelText("Only in builds from Xcode. NudgeAI treats this phone as having bought nothing: three puzzles in each game, then the offer.",
                      face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            AboutRow(icon: "info", title: "Notices") { prompts.devNotices = true }
        }
        .pixelCard()
    }
}
#endif

/// The Apexx Apps mark; seven taps ask for the code.
private struct ApexxMark: View {
    @Environment(SetupPrompts.self) private var prompts
    @Environment(\.theme) private var theme
    @State private var taps = 0

    var body: some View {
        PixelVStack(spacing: Space.tight) {
            PixelIcon("apexx", color: .white)
                .pad(.vertical, Space.header)
                .frame(maxWidth: .infinity)
                .touchable()
                .onTapGesture {
                    taps += 1
                    if taps >= 7 { taps = 0; Sfx.play(.pickup); prompts.askingCode = true }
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
}

// MARK: Purchases

/// Xcode's price for the offer, when there's no product to show (DEBUG only).
@MainActor private var previewPrice: String? {
    #if DEBUG
    return Plus.previewPrice
    #else
    return nil
    #endif
}

/// Always there outside Xcode: App Review's builds count as beta (sandbox
/// receipt), and Amya's 2.3 rejection was a subscription the reviewer couldn't find.
private struct PlusIfOffered: View {
    var body: some View {
        if Plus.shared.product != nil || Plus.shared.active || !Plus.isDebug || previewPrice != nil || devStoreEmpty { PlusCard() }
    }
    /// Dev: `-store-empty` shows the card as an App Store build would, with the store giving nothing.
    private var devStoreEmpty: Bool {
        #if DEBUG
        return DevArgs.has("-store-empty")
        #else
        return false
        #endif
    }
}

private struct PlusCard: View {
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout

    var body: some View {
        let p = Plus.shared
        PixelVStack(alignment: .leading, spacing: Space.header) {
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
}

/// What this Apple Account holds (PointyClicky+, each game's Hint Pass), and Restore
/// purchases, always in view: a pass bought on another iPhone arrives by itself, and
/// this is the button for when it hasn't.
private struct PurchasesCard: View {
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout
    /// What Restore purchases found, to say so (nil: not pressed).
    @State private var restored: Bool?

    var body: some View {
        let p = Plus.shared
        let held = p.heldPasses.map { Catalog.game($0)?.title ?? $0 }.sorted()
        PixelVStack(alignment: .leading, spacing: Space.header) {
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
}

// MARK: What the cards open

/// Over the page: the code prompt, MT-32's removal, the wipe, the language.
private struct SetupPromptLayer: View {
    @Environment(SetupPrompts.self) private var prompts

    var body: some View {
        if prompts.askingCode { CodePrompt() }
        if let slot = prompts.removingROM { RemoveROMPrompt(slot: slot) }
        if prompts.confirmWipe { WipePrompt() }
        if prompts.choosingLanguage { PreferredLanguageDialog { prompts.choosingLanguage = false } }
        #if DEBUG
        if prompts.devNotices { DevNoticesSheet { prompts.devNotices = false } }
        #endif
    }
}

private struct RemoveROMPrompt: View {
    let slot: MT32.Slot
    @Environment(SetupPrompts.self) private var prompts

    var body: some View {
        ConfirmDialog(title: "Remove the \(slot.file)?",
                      message: "MT-32 sound stops until it's back. You can add it again from Files.",
                      keep: "Keep it", deed: "Remove", icon: "trash",
                      cancel: { prompts.removingROM = nil },
                      confirm: { MT32.shared.remove(slot); Sfx.play(.confirm); prompts.removingROM = nil })
    }
}

private struct WipePrompt: View {
    @Environment(SetupPrompts.self) private var prompts
    @Environment(Library.self) private var library
    @Environment(\.dismiss) private var dismiss
    /// Off unless ticked: a fresh start here never costs another device its saves by accident.
    @State private var resetCloud = false

    var body: some View {
        let here = "Deletes every game, save, journal and setting on this \(UIDevice.current.model), as if PointyClicky had just been installed."
        let cloud = CloudSaves.shared.available
        ConfirmDialog(title: "Reset to a fresh install?",
                      message: here + (!cloud ? " There is no undo."
                          : resetCloud ? " Your saves in iCloud go too, on every device. There is no undo."
                          : " Saves in iCloud aren't touched. There is no undo."),
                      keep: "Don't reset", deed: "Go ahead", icon: "trash",
                      extra: cloud ? AnyView(CloudChoice(on: $resetCloud)) : nil,
                      cancel: { prompts.confirmWipe = false },
                      confirm: {
                          let alsoCloud = cloud && resetCloud
                          Task { await library.resetToFreshInstall(cloud: alsoCloud) }
                          Sfx.play(.confirm); prompts.confirmWipe = false; dismiss()
                      })
    }
}

private struct CloudChoice: View {
    @Binding var on: Bool
    @Environment(\.theme) private var theme

    var body: some View {
        PixelHStack(spacing: Space.row) {
            PixelCheckbox(on: $on)
            PixelText("Also reset iCloud: my saves on every device", color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// The code prompt: a plain field in the dialog, in the monospaced face. Fresh, and so
/// empty, each time the mark asks for it.
private struct CodePrompt: View {
    @Environment(SetupPrompts.self) private var prompts
    @Environment(\.theme) private var theme
    @State private var code = ""
    @State private var reply: String?

    var body: some View {
        Overlay {
            PixelDialog(title: "Code?", footer: AnyView(PixelHStack(spacing: Space.gap) {
                PixelButton("Never mind", style: .secondary, fullWidth: true) { prompts.askingCode = false }
                PixelButton("Enter", style: .primary, fullWidth: true, action: submit)
            })) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelTextField(text: $code, caps: true, onSubmit: submit)
                    if let reply { PixelText(reply, face: .small, color: theme.red) }
                }
            }
        }
    }

    private func submit() {
        let entered = code
        Task {
            switch await Extras.shared.unlock(entered) {
            case .yes: Sfx.play(.confirm); prompts.askingCode = false; return
            case .no: reply = "No."
            case .busy: reply = "Too many tries. Wait a minute."
            case .offline: reply = "Can't reach the server."
            }
            Sfx.play(.error)
        }
    }
}
