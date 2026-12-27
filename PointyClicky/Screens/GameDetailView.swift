// Android: screens/GameDetailView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UniformTypeIdentifiers
import SwiftUI

/// One game: what it is, what to do next, and your saves.
struct GameDetailView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    var play: (Game, Int?) -> Void      // the game and the save to load, nil for a fresh start
    /// The iPad's panel beside the catalogue (BrowseSplit), rather than a screen of its own.
    var panel = false
    @Environment(\.layout) private var layout
    @Environment(\.pushRoute) private var pushRoute
    /// The one dialog open over the page, if any: two can never be open at once.
    fileprivate enum Dialog { case remove, reset, startAgain, bringBack, readme, gogGuide, whyBest, language, theEnd }
    @State private var dialog: Dialog?
    /// Where the player is with this game, worked out once per draw: not here
    /// (how to get it), here and not started, or in play (Library.started).
    /// A game coming in (Installs.stage) is any of them, with the bar for a button.
    fileprivate enum Phase { case notHere, here, inPlay }
    @State private var picking = false
    /// The "Ready to play!" moment, shown once as an install lands while the page is open.
    @State private var ready = false
    private var prices: StorePrices { StorePrices.shared }
    private var gog: GOGAccount { GOGAccount.shared }

    private var phase: Phase {
        guard library.isOnDevice(game) else { return .notHere }
        return library.started(game) ? .inPlay : .here
    }

    var body: some View {
        let phase = phase
        let onDevice = phase != .notHere
        let comingIn = Installs.shared.stage[game.id] != nil
        ZStack {
        scroller {
            // A big screen (docs/ipad/wireframes, frame 17): in the panel the ways to get the game sit
            // one over the other, edge to edge; as their own screen (upright), side by side, a page wide
            // and centred. A phone: the screen's margins, the header's gap above. One call either way, so
            // the page's type is in the body once.
            let big = layout != .compact, page = big && !panel
            sections(phase: phase, onDevice: onDevice, comingIn: comingIn, wide: big)
                .pad(.horizontal, big && panel ? 0 : Space.screen)
                .pad(.top, big && panel ? 0 : Space.header)
                .pad(.bottom, page ? Space.header : 0)
                .pixels(maxWidth: page ? Wide.page : nil)
                .frame(maxWidth: big ? .infinity : nil)
        }
        .task {
            await library.refreshSaves(only: game)       // a save copied in from Files or a computer shows up here, unplayed
            await prices.refresh(game)
            if gog.owns(game) { _ = await gog.pick(for: game) }     // can it come straight from GOG?
        }
        // The languages GOG has for a copy that came from there (the language button, under Your
        // version): asked once the account is known to own it, which may be after the page opens.
        .task(id: library.isOnDevice(game) && library.origin(of: game)?.route == .gog && gog.canInstall(game)) {
            if library.isOnDevice(game), library.origin(of: game)?.route == .gog, gog.canInstall(game) { await gog.measure(game) }
        }
        // The copy here can't be played in the preferred language: GOG's public answers say why (LanguageLack).
        .task(id: lackAsks) {
            if lackAsks { async let copies: Void = gog.measure(game); async let listing: Void = gog.list(game); _ = await (copies, listing) }
        }
        // An install landed while the page was open, by any route (GOG, a free
        // game, the private collection, a folder or files picked): the moment.
        .onChange(of: library.isOnDevice(game)) { was, now in
            guard !was, now else { return }
            ready = true
            Task {      // the page says it; the shelf's "… is ready" toast (Toast.readyGame) would say it twice
                try? await Task.sleep(for: .milliseconds(400))
                if Toast.shared.readyGame == game.id { Toast.shared.clear() }
            }
        }
        #if DEBUG
        .onAppear {                                       // dev: open the guide, the readme or the note
            if DevArgs.has("-gog") { dialog = .gogGuide }
            if DevArgs.has("-readme") { dialog = .readme }
            if DevArgs.has("-whats-best") { dialog = .whyBest }
            if DevArgs.has("-ready") { ready = true }
            if DevArgs.has("-language") { dialog = .language }
        }
        #endif
        // Several at once, for the files that only work together: a cue sheet and its .bin, a setup .exe and its parts.
        .fileImporter(isPresented: $picking, allowedContentTypes: Installer.importTypes, allowsMultipleSelection: true) { result in
            if case .success(let urls) = result, !urls.isEmpty {
                Task { await Installer.importPicked(urls, into: library) }
            }
        }
        // A big screen's readme opens over the game's page (the panel, or the page), never leaving it.
        if readmeOver { readmePage }
        // In the panel a dialog goes over the whole split, not squeezed into the panel (BrowseSplit).
        else if let dialog, !panel { overlay(dialog) }
        }
        .preference(key: PanelDialogKey.self, value: panel && !readmeOver ? dialog.map { PanelDialog(view: AnyView(overlay($0))) } : nil)
    }

    /// The readme on a big screen, as a page over the game's (docs/STYLE.md, "Big screens"): in
    /// the panel, the panel's own scroll; as a page, at a reading width from the left margin.
    private var readmeOver: Bool { dialog == .readme && layout != .compact && readme != nil }

    private var readmePage: some View {
        let words = PixelVStack(alignment: .leading, spacing: Space.screen) {
            BackLink(title: game.title) { dialog = nil }
                .accessibilityLabel("Back to \(game.title)")
            SectionHeader(title: "Readme")
            PixelText(readme ?? "", face: .small, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
        }
        return Group {
            if panel {
                PanelScroll { words.frame(maxWidth: .infinity, alignment: .leading) }
            } else {
                ScrollView { words.standalonePage().pad(.horizontal, Space.screen).pad(.vertical, Space.header) }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(theme.ink)
    }

    /// The page's scroll: the iPhone's and the iPad's own screen scroll as a page; the iPad's
    /// panel is as tall as what it holds (PanelScroll).
    @ViewBuilder private func scroller<C: View>(@ViewBuilder _ content: () -> C) -> some View {
        if panel {
            // The main action never lost: scrolled out of sight, a copy waits at the panel's
            // foot (the review, 7 Dec 2026): CONTINUE for a game here, the ways to get it else.
            PanelScroll(footer: mainShown ? nil : AnyView(pinnedAction)) { content() }
        } else {
            // Dev `-panel-end`: the page opens scrolled to its foot too (for screenshots).
            let page = content()
            ScrollViewReader { proxy in
                ScrollView { page.id(Self.page) }
                    .task {
                        guard DevArgs.has("-panel-end") else { return }
                        try? await Task.sleep(for: .seconds(2))     // the page's saves and prices in
                        proxy.scrollTo(Self.page, anchor: .bottom)
                    }
            }
        }
    }

    private static let page = "page"

    /// Whether the panel's main action (CONTINUE, or the ways to get the game) is in sight.
    @State private var mainShown = true

    @ViewBuilder private var pinnedAction: some View {
        let onDevice = library.isOnDevice(game)
        if Installs.shared.stage[game.id] == nil {
            Group {
                if onDevice { MainButton(game: game, play: play, dialog: $dialog) }
                else { GetActions(game: game, wide: true, sideBySide: true, dialog: $dialog, picking: $picking) }
            }
            .pad(.top, Wide.panelPad)
            .background(theme.panel)
            .background(alignment: .top) { PixelRule() }
            .transition(.opacity)
        }
    }

    /// A game's page, every screen: its sections, once, in one order (frames 17 and 21). The
    /// top is the scene with the box over its foot, the title apart from its subtitle, the maker,
    /// year and badges beside the box; then how far. `wide` (a big screen) is how they dress:
    /// the spacing, the story's, What we add's and the buttons' (docs/STYLE.md, the named exceptions).
    /// Each section is its own small view (GameHeader, GetActions, …): one view nesting them all
    /// ran Debug builds near the end of the main thread's stack (Setup's crash, 12 Dec 2026).
    private func sections(phase: Phase, onDevice: Bool, comingIn: Bool, wide: Bool) -> some View {
        PixelVStack(alignment: .leading, spacing: wide ? Wide.section : Space.screen) {
            GameHeader(game: game, phase: phase, onDevice: onDevice, panel: panel, dialog: $dialog)
            // The game's Hint Pass, held: the gold ticket (on the box too) and what it means.
            if Plus.shared.holdsPass(game.id) { PassHeld() }
            // The box's story until you start; then your own (Your last moment) takes
            // its place (13 Nov 2026). Under the box, before the ways to get or play it.
            if phase != .inPlay { GameStory(game: game, wide: wide) }
            if comingIn {
                InstallBar(game: game)
            } else if onDevice {
                PlayActions(game: game, wide: wide, play: play, ready: $ready, mainShown: $mainShown, dialog: $dialog)
            } else {
                GetActions(game: game, wide: wide, sideBySide: wide && !panel, dialog: $dialog, picking: $picking)
                    .onScrollVisibilityChange(threshold: 0.3) { mainShown = $0 }
            }
            // The game's own manual when it isn't here yet (here, it sits under Rewind: PlayActions).
            if !onDevice, !comingIn { ManualRow(game: game) }
            // A better copy than this one, by a route the player has (Upgrades): quiet, under the button.
            if let offer = upgrade, !comingIn {
                UpgradeNotice(offer: offer, game: game, library: library, title: "A better copy is ready") {
                    Task { await Upgrades.start(offer, for: game, in: library) }
                }
            } else if onDevice, !comingIn, let part = library.missingParts[game.id] {
                // Missing a file it needs, and no route of ours to bring it whole (Upgrades mends the
                // rest): the player's own files again, through the page's picker. Saves stay (place).
                UpgradeNotice.missing(game, part: part) { picking = true }
            }
            // What it's rated, and the player's own stars: any game, here or not (GameRatings).
            GameRatings(game: game)
            // Installed, a returning player wants to play (the earlier moments sit
            // under Continue); the version notes are occasional reading, so they follow.
            // Not installed, they follow the readme.
            if onDevice { versionSection(onDevice: true, wide: wide) }
            // A freeware game's licence travels with it: its readme, readable here.
            if readme != nil {
                PixelButton("Readme and licence", icon: "external", style: .ghost) { dialog = .readme }
            }
            if !onDevice { versionSection(onDevice: false, wide: wide) }
            if onDevice { WaysOut(game: game, phase: phase, dialog: $dialog) }
            if !wide { PixelSpacer(Space.screen) }
        }
    }

    private func versionSection(onDevice: Bool, wide: Bool) -> VersionSection {
        VersionSection(game: game, onDevice: onDevice, wide: wide, languageChoice: onDevice && languageChoice,
                       lack: onDevice ? lack : nil, old: oldSaves, dialog: $dialog)
    }

    /// The dialog over the page; each closes by setting `dialog` back to nil.
    @ViewBuilder private func overlay(_ which: Dialog) -> some View {
        let close = { dialog = nil }
        switch which {
        case .gogGuide:
            if case .shop(let store, let url, _) = game.source {
                GOGGuide(game: game, store: store, url: url, price: prices.price(for: game),
                         playNow: { close(); play(game, nil) }, close: close)
            }
        case .whyBest:
            WhatMakesItBest(game: game, close: close)
        case .language:
            let onDevice = library.isOnDevice(game)
            LanguageDialog(game: game, current: onDevice ? library.language(of: game) : gog.language(for: game),
                           here: onDevice ? (library.languages(of: game).isEmpty ? [library.language(of: game)] : library.languages(of: game)) : [],
                           onGOG: onDevice ? otherCopies : gog.languages(game), installed: onDevice,
                           pick: { l in
                               if onDevice { library.setLanguage(l, for: game) } else { gog.choose(l, for: game) }
                               close()
                           },
                           download: { l in
                               gog.choose(l, for: game)
                               close()
                               Task { await Upgrades.otherLanguage(game, in: library) }
                           },
                           close: close)
        case .readme:
            if let readme {
                Overlay {
                    PixelDialog(title: "Readme", kind: .sheet, close: close) {
                        PixelText(readme, face: .small, color: theme.cream)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        case .theEnd:
            TheEndCard(game: game, mode: .look, done: close)
        case .startAgain:
            StartAgainDialog(game: game, close: close, play: play)
        case .reset:
            ConfirmDialog(title: "Reset \(game.shortTitle)?",
                          message: "Every save goes and the game starts from the top next time. Changed your mind? You can bring them back for a week, until you save again.",
                          deed: "Reset", icon: "clock",
                          cancel: close,
                          confirm: { library.resetProgress(game); close() })
        case .bringBack:
            if let old = oldSaves {
                ConfirmDialog(title: "Bring them back?",
                              message: "Your \(old.note.edition) saves go back in place, and the saves there now are kept aside. They were made with another copy of \(game.shortTitle), so some may not load in this one.",
                              keep: "Not now", deed: "Bring back", icon: "clock",
                              cancel: close,
                              confirm: {
                                  OldSaves.bringBack(game, current: library.edition(of: game)?.name ?? "newer copy")
                                  close()
                                  Task { await library.refreshSaves() }
                              })
            }
        case .remove:
            ConfirmDialog(title: "Remove \(game.shortTitle)?",
                          message: "The game files go from this device and it leaves the library. Your saves stay, for when it comes back.",
                          deed: "Remove", icon: "trash",
                          cancel: close,
                          confirm: { library.removeFromDevice(game); close() })
        }
    }

    private var readme: String? { game.readme }

    /// The languages GOG has this game in as copies of their own, beyond what the copy here
    /// holds: only for a copy that came from GOG (another route's copy may be another edition).
    private var otherCopies: [GameLanguage] {
        guard library.origin(of: game)?.route == .gog, gog.canInstall(game) else { return [] }
        let here = library.languages(of: game)
        return gog.languages(game).filter { !here.contains($0) && $0 != library.language(of: game) }
    }
    /// The copy here has a language to choose: one it holds, or another copy on GOG.
    private var languageChoice: Bool { !library.languages(of: game).isEmpty || !otherCopies.isEmpty }
    /// Why the copy here can't be played in the preferred language, if it can't (LanguageLack):
    /// from what GOG has said (`lackAsks` asks it).
    private var lack: LanguageLack? {
        let preferred = gog.preferred
        return LanguageLack.of(preferred: preferred, playable: !lackAsks, onGOG: gog.product(of: game) != nil,
                               copies: gog.coming(game).map { _ in gog.languages(game) }, listed: gog.listed(game))
    }
    /// The copy here can't be played in the preferred language, which isn't English: GOG is asked why.
    private var lackAsks: Bool {
        let preferred = gog.preferred
        return library.isOnDevice(game) && preferred != .english
            && library.language(of: game) != preferred && !library.languages(of: game).contains(preferred)
    }

    /// The upgrade on offer for the copy here, if any (Upgrades).
    private var upgrade: Upgrades.Offer? { Upgrades.offer(for: game, in: library) }

    /// Saves an upgrade moved aside, if any (OldSaves).
    private var oldSaves: (url: URL, note: OldSaves.Note)? {
        _ = library.saves(for: game)        // re-read when the saves change
        return OldSaves.newestMoved(game)
    }
}

// MARK: The page's sections, each its own view

/// The top of the page, the iPhone's and the iPad's alike (frames 17 and 21): DetailsHeader,
/// then, here, the progress bar and the play time.
private struct GameHeader: View {
    let game: Game
    let phase: GameDetailView.Phase
    let onDevice: Bool
    let panel: Bool
    @Binding var dialog: GameDetailView.Dialog?
    @Environment(Library.self) private var library

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            DetailsHeader(game: game, inPlay: phase == .inPlay, page: !panel, openEnd: { dialog = .theEnd })
            // Completed, and when first (THE END): over the progress, here or not.
            if library.isCompleted(game) {
                CompletedLine(game: game).pad(.top, Space.header)
                    // Dev: `-end-card` opens the card the stamp opens (screenshots; DevArgs is empty in release).
                    .onAppear { if DevArgs.has("-end-card") { dialog = .theEnd } }
            }
            if onDevice {
                PixelVStack(alignment: .leading, spacing: Space.row) {
                    ProgressLine(game: game, style: .bar)
                    if phase == .inPlay { PlayStats(game: game, form: .sentence) }
                    UntrackedNote(game: game)
                }
                .pad(.top, Space.header)
            }
        }
    }
}

/// The game's Hint Pass, held (1.5.1): the gold ticket, that it's yours and what that means,
/// in one line under the box. It comes as the pass is bought or restored and goes if it's refunded.
private struct PassHeld: View {
    var body: some View { Yours(words: PassWords.yours, ticket: true, what: PassWords.yoursWhat, still: true) }
}

/// The blurb as the back of the box (13 Nov 2026): its own section,
/// a panel with the game's colour along the top, not a loose paragraph; on a big screen
/// (`wide`) the box's words under their heading, plainly. Under the box until you start
/// playing; gone once you have (Your last moment tells your story then).
private struct GameStory: View {
    let game: Game
    let wide: Bool
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: wide ? Space.screen : Space.header) {
            SectionHeader(title: "The story")
            if wide {
                PixelText(game.synopsis, color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                PixelText(game.synopsis, color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                    .pad(Space.panel)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .pixelPanel(fill: theme.panel)
                    .overlay(alignment: .top) { PixelRule(game.accentColor).pad(.horizontal, Space.line) }
            }
        }
    }
}

/// Continue, or once this playthrough has reached its ending, Play again (THE END).
private struct MainButton: View {
    let game: Game
    let play: (Game, Int?) -> Void
    @Binding var dialog: GameDetailView.Dialog?
    var body: some View { ContinueButton(game: game, play: play, again: { dialog = .startAgain }) }
}

/// Here: Continue or Play, your last moment, the earlier ones, a new game. On an iPad (`wide`)
/// the last moment shows its picture and when, Rewind its count, and Start a new game is raised.
private struct PlayActions: View {
    let game: Game
    let wide: Bool
    let play: (Game, Int?) -> Void
    @Binding var ready: Bool
    @Binding var mainShown: Bool
    @Binding var dialog: GameDetailView.Dialog?
    @Environment(Library.self) private var library
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(spacing: wide ? Wide.cardGap : Space.row) {
            if ready { ReadyToPlay { ready = false } }
            let current = library.continueSave(for: game)
            MainButton(game: game, play: play, dialog: $dialog)
                .onScrollVisibilityChange(threshold: 0.3) { mainShown = $0 }
            // Where Continue picks up, joined to the button: the same moment, not
            // another save to choose (12 Nov 2026).
            // Only with something to say: a game we can't read yet has no story, and an empty card looks broken.
            if !library.savesInOwnMenu(game), let current, current.story?.placeLine != nil || current.story?.line != nil {
                // Your last moment: where you are and what you'd done, for a player
                // coming back after months (13 Nov 2026). The page's progress
                // line above already says how far, so the card doesn't repeat it.
                SaveCard(save: current, heading: "YOUR LAST MOMENT", picture: library.picture(of: current),
                         showsPicture: true, showsPercent: false, showsWhen: true)
                    .pad(Space.row)
                    .pixelPanel(fill: theme.raised)
            }
            EarlierMoments(game: game)
                // The manual, fetched quietly where there's a better one or none: ours, else GOG's (ManualRow).
                .task(id: game.id) { await Manuals.shared.ensure(game) }
            ManualRow(game: game)
            if current != nil, !library.playthroughFinished(game) {
                PixelButton("Start a new game", style: wide ? .secondary : .ghost, fullWidth: true) { dialog = .startAgain }
            }
        }
    }
}

/// The game's own manual, when it has one (Manual.url): a row like Rewind's, its name and how many
/// pages, opening the booklet full screen. A copy on the phone has it fetched quietly (EarlierMoments'
/// task, Manuals.ensure): our collection's where the game list names one, else GOG's where the player
/// owns it there and GOG has it (GOGAccount.fetchManual); the row appears once it's here, and never otherwise.
private struct ManualRow: View {
    let game: Game
    var body: some View {
        let _ = Manuals.shared.filed      // one just fetched: the folders read again
        if let manual = Manual.of(game) {
            PixelButton(ManualWords.row(manual.pageCount), icon: "book", trailing: "chevron-right",
                        style: .secondary, fullWidth: true) { ManualReader.open(manual) }
        }
    }
}

/// Earlier moments: one Rewind link under your last moment, saying how many, that opens
/// them as their own page (RewindPage; docs/ipad/wireframes, frames 11, 12 and 21), so the
/// page reads as your story, not a list of slots (13 Nov 2026).
private struct EarlierMoments: View {
    let game: Game
    @Environment(Library.self) private var library
    @Environment(\.theme) private var theme
    @Environment(\.pushRoute) private var pushRoute

    var body: some View {
        let here = library.newestSlot(for: game)
        let slots = library.savesInOwnMenu(game) ? [] : library.moments(for: game).filter { $0.slot != here }
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if library.savesInOwnMenu(game) {
                PixelText(library.canContinue(game)
                          ? "This game saves from its own menu. Continue opens your latest save."
                          : "This game saves from its own menu: load your saves from there once it's running.",
                          face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            } else if !game.savesNote.isEmpty {
                // The game list's word on how this game saves (Gobliiins: by level), where the own-menu line stands for others.
                PixelText(game.savesNote, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if !library.savesInOwnMenu(game), !slots.isEmpty {
                PixelButton("Rewind · " + RewindPage.count(slots.count), icon: "clock", trailing: "chevron-right",
                            style: .secondary, fullWidth: true) { pushRoute(.rewind(game.id)) }
            }
        }
    }
}

/// Not here: the ways to get it (free, from a shop or GOG, the private collection, your own files).
/// On an iPad (`wide`) the two big buttons are the wireframe's plain words, Buy and I have
/// the files alike, side by side as their own screen; only a game's own buy note follows.
private struct GetActions: View {
    /// The way in for a player's own copy, wherever the page offers it.
    private static let haveFiles = "I have the files"
    let game: Game
    let wide: Bool
    let sideBySide: Bool
    @Binding var dialog: GameDetailView.Dialog?
    /// "I have the files": pick the zip or folder.
    @Binding var picking: Bool
    @Environment(Library.self) private var library
    @Environment(\.theme) private var theme
    private var prices: StorePrices { StorePrices.shared }
    private var gog: GOGAccount { GOGAccount.shared }

    var body: some View {
        if game.isFree {
            PixelVStack(spacing: Space.tight) {
                PixelButton("Free download", icon: "download", style: .download, fullWidth: true, big: true) {
                    Task { await Installer.download(game, into: library) }
                }
                SizeLine(bytes: game.downloadBytes(route: .free))
            }
        } else if case .shop(let store, _, _) = game.source {
            let pair = wide && sideBySide && !gog.offersInstall(game)
            PixelVStack(spacing: wide ? Wide.cardGap : Space.row) {
                // Owned on a connected GOG account, with a file we can open: straight from the library
                // (and never the shop's button for a game owned as another edition: GOGAccount.offersInstall).
                if pair {
                    // Side by side the two stand the same height: Buy's icons are taller than the words alone (22 Dec 2026).
                    PixelHStack(alignment: .top, spacing: Wide.cardGap) {
                        buyButton(store, wide: true).pairedHeight()
                        filesButton(wide: true, big: true).pairedHeight()
                    }
                    .fixedSize(horizontal: false, vertical: true)
                } else if gog.offersInstall(game) {
                    PixelButton("Install from GOG", icon: "download", trailing: gogIsBest ? "star" : nil, style: .primary, fullWidth: true, big: true) {
                        Task { await gog.install(game, into: library) }
                    }
                    .task { await gog.measure(game) }      // the line below waits for GOG's own count
                    SizeLine(bytes: game.downloadBytes(route: .gog), words: .from("From your GOG library"))
                    if gog.languages(game).count > 1 { LanguageButton(language: gog.language(for: game)) { dialog = .language } }
                } else {
                    buyButton(store, wide: wide)
                }
                PrivateDownload(game: game)
                if !pair { filesButton(wide: wide) }
                if !wide || !game.buyNote.isEmpty {
                    PixelText(game.buyNote.isEmpty ? "Already own it? Bring \(store)'s installer for Mac, Windows or Linux, a zip, a disc image or your CD's files, and PointyClicky sets it up." : game.buyNote,
                              face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        } else if case .unavailable = game.source {
            PixelVStack(spacing: Space.row) {
                PrivateDownload(game: game)
                PixelButton(Self.haveFiles, icon: "folder", style: .primary, fullWidth: true, big: true) { picking = true }
                // The game list's buyNote says why, where the usual line would be wrong (Grim: only the Remastered is sold).
                PixelText(!game.buyNote.isEmpty ? game.buyNote : "Not on sale anywhere at the moment, because the rights are in limbo. If you have the CD, bring its files and PointyClicky sets it up.",
                          face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// Buy from the shop: on an iPad without the price (it's in the guide it opens), but with the
    /// iPhone's external-link icon, so the action reads as leaving for the shop (the review, 7 Dec 2026).
    private func buyButton(_ store: String, wide: Bool) -> PixelButton {
        PixelButton("Buy from \(store)", icon: "external", trailing: store == "GOG" && gogIsBest ? "star" : nil,
                    detail: wide ? nil : prices.price(for: game), style: .primary, fullWidth: true, big: true) { dialog = .gogGuide }
    }

    /// Big beside Buy as its pair (the iPad's own screen); under it, the everyday size.
    private func filesButton(wide: Bool, big: Bool = false) -> PixelButton {
        PixelButton(Self.haveFiles, icon: wide ? nil : "folder", style: .secondary, fullWidth: true, big: big) { picking = true }
    }

    /// What GOG sells is the best version: its button wears the star, so one tap
    /// is the way to the best (13 Nov 2026). In the language that would come
    /// (GOGAccount.language): GOG's German Fate of Atlantis has no voices, and no star.
    private var gogIsBest: Bool { game.versions?.gogBest(in: gog.language(for: game)) != nil }
}

/// A granted extra download (the server's grant offers this game): a button
/// beside the shop link, never instead of it, in the server's words.
private struct PrivateDownload: View {
    let game: Game
    @Environment(Library.self) private var library

    var body: some View {
        if Extras.shared.offers(game), let grant = Extras.shared.grant {
            PixelButton(grant.button, icon: "download", style: .download, fullWidth: true, caps: true) {
                Task { await Installer.downloadPrivate(game, into: library) }
            }
        }
    }
}

/// Your version: which copy this is and what it lacks, the best version
/// and where to get it, and what we add on top. Facts about versions, never a pitch.
/// On an iPad (`wide`) what we add is a section of its own after it (the wireframe's).
private struct VersionSection: View {
    let game: Game
    let onDevice: Bool
    let wide: Bool
    /// The copy here has a language to choose (GameDetailView.languageChoice).
    let languageChoice: Bool
    /// Why the copy here can't be played in the preferred language (GameDetailView.lack).
    let lack: LanguageLack?
    /// Saves an upgrade moved aside, if any (OldSaves).
    let old: (url: URL, note: OldSaves.Note)?
    @Binding var dialog: GameDetailView.Dialog?
    @Environment(Library.self) private var library

    var body: some View {
        let copy = onDevice ? library.copy(of: game) : nil
        let edition = onDevice ? library.edition(of: game) : nil
        let showBest = !(edition?.best ?? false)
        let adds = game.adds(for: edition, onDevice: onDevice)
        if copy != nil || (showBest && game.bestNote != nil) || (!wide && !adds.isEmpty) || old != nil || languageChoice || lack != nil {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                SectionHeader(title: onDevice ? "Your version" : "Which version is best?")
                PixelVStack(alignment: .leading, spacing: Space.row) {
                    if let copy {
                        YourVersionNote(game: game, copy: copy, standing: library.standing(of: game),
                                        onWhy: game.why == nil ? nil : { dialog = .whyBest })
                    }
                    if showBest, let note = game.bestNote { BestVersionNote(text: note, lead: onDevice) }
                    if !wide, !adds.isEmpty { WeAddNote(lines: adds) }
                    if let lack { LanguageLackNote(lack: lack, game: game) }
                    if languageChoice { LanguageButton(language: library.language(of: game)) { dialog = .language } }
                    if onDevice, let old {
                        PixelButton("Bring back your \(old.note.edition) saves", icon: "clock", style: .ghost, fullWidth: true) { dialog = .bringBack }
                    }
                }
            }
        }
        if wide, !adds.isEmpty { WeAddNote(lines: adds, section: true) }
    }
}

/// Two ways out, side by side, in the muted red of a door to something that can't be undone
/// (Setup's Start over's): back to the start, or off the device. Bringing the saves back is a ghost, and
/// so is "Something wrong? Tell us", opened about this game.
private struct WaysOut: View {
    let game: Game
    let phase: GameDetailView.Phase
    @Binding var dialog: GameDetailView.Dialog?
    @Environment(Library.self) private var library

    var body: some View {
        PixelHStack(spacing: Space.gap) {
            if phase == .inPlay {
                PixelButton("Reset progress", icon: "clock", style: .destructive, fullWidth: true) { dialog = .reset }
            }
            PixelButton("Remove game", icon: "trash", style: .destructive, fullWidth: true) { dialog = .remove }
        }
        if library.canUndoReset(game) {
            PixelButton("Bring back the saves you reset", icon: "clock", style: .ghost, fullWidth: true) { library.undoReset(game) }
        }
        // Setup's "Something wrong? Tell us", about this game (ReviewAsk.tellAbout).
        PixelButton(ReviewSheet.Words.tellRow, icon: "mouth", style: .ghost, fullWidth: true) { ReviewAsk.shared.tell(about: game) }
    }
}
