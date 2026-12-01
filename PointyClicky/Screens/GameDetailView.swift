// Android: screens/GameDetailView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UniformTypeIdentifiers
import SwiftUI

/// One game: what it is, what to do next, and your saves.
struct GameDetailView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    var play: (Game, Int?) -> Void      // the game and the save to load, nil for a fresh start
    /// The one dialog open over the page, if any: two can never be open at once.
    private enum Dialog { case remove, reset, startAgain, bringBack, readme, gogGuide, whyBest, language }
    @State private var dialog: Dialog?
    /// Where the player is with this game, worked out once per draw: not here
    /// (how to get it), here and not started, or in play (Library.started).
    /// A game coming in (Installs.stage) is any of them, with the bar for a button.
    private enum Phase { case notHere, here, inPlay }
    @State private var showAllSaves = false
    @State private var showEarlier = false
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
        ScrollView {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                PixelHStack(alignment: .top, spacing: Space.panel) {
                    PixelImage(game.cover, scale: 1).pixelShadow(depth: 2).passTicket(game.id)
                    PixelVStack(alignment: .leading, spacing: Space.tight) {
                        PixelText(game.title.uppercased(), face: .display, color: theme.cream)
                            .fixedSize(horizontal: false, vertical: true)
                        PixelText("\(game.developer), \(String(game.year))", face: .small, color: theme.muted)
                        PixelHStack(spacing: Space.tight) {
                            if game.experimental { ExperimentalBadge() }
                            if !game.hours.isEmpty { PixelBadge(text: game.hours, color: theme.raised, ink: theme.cream) }
                            if onDevice {
                                ForEach(library.features(of: game), id: \.self) { f in
                                    PixelBadge(text: f.rawValue, color: theme.cyanDark, ink: theme.cream)
                                }
                            } else if game.hasVoice { PixelBadge(text: "Voice", color: theme.raised, ink: theme.cream) }
                            // What PointyClicky brings: a Master Walkthrough behind the hint button
                            // (with the game's Hint Pass held, the line under the box says so).
                            if HintBook.exists(for: game.id) { PixelBadge(text: "Hints", color: theme.cyan) }
                        }
                        if onDevice {
                            ProgressLine(game: game)
                            PlayStats(game: game)
                            UntrackedNote(game: game)
                        }
                    }
                }
                // The game's Hint Pass, held: the gold ticket (on the box too) and what it means.
                if Plus.shared.holdsPass(game.id) { passHeld }
                // The box's story until you start; then your own (Your last moment) takes
                // its place (13 Nov 2026). Under the box, before the ways to get or play it.
                if phase != .inPlay { story }
                if comingIn {
                    InstallBar(game: game)
                } else if onDevice {
                    playActions
                } else {
                    getActions
                }
                // A better copy than this one, by a route the player has (Upgrades): quiet, under the button.
                if let offer = upgrade, !comingIn {
                    UpgradeNotice(offer: offer, game: game, library: library, title: "A better copy is ready") {
                        Task { await Upgrades.start(offer, for: game, in: library) }
                    }
                }
                // What it's rated, and the player's own stars: any game, here or not (GameRatings).
                GameRatings(game: game)
                // Installed, a returning player wants to play (the earlier moments sit
                // under Continue); the version notes are occasional reading, so they follow.
                // Not installed, they follow the readme.
                if onDevice { version(onDevice: true) }
                // A freeware game's licence travels with it: its readme, readable here.
                if readme != nil {
                    PixelButton("Readme and licence", icon: "external", style: .ghost) { dialog = .readme }
                }
                if !onDevice { version(onDevice: false) }
                if onDevice {
                    // Two ways out, side by side: back to the start, or off the device.
                    PixelHStack(spacing: Space.gap) {
                        if phase == .inPlay {
                            PixelButton("Reset progress", icon: "clock", style: .ghost, fullWidth: true) { dialog = .reset }
                        }
                        PixelButton("Remove game", icon: "trash", style: .ghost, fullWidth: true) { dialog = .remove }
                    }
                    if library.canUndoReset(game) {
                        PixelButton("Bring back the saves you reset", icon: "clock", style: .ghost, fullWidth: true) { library.undoReset(game) }
                    }
                }
                PixelSpacer(Space.screen)
            }
            .pad(.horizontal, Space.screen)
            .pad(.top, Space.header)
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
        if let dialog { overlay(dialog) }
        }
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
                    PixelDialog(title: "Readme", footer: AnyView(PixelButton("Close", style: .secondary, fullWidth: true, action: close))) {
                        PixelText(readme, face: .small, color: theme.cream)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        case .startAgain:
            ConfirmDialog(title: "Start again?",
                          message: library.savesInOwnMenu(game)
                            ? "\(game.shortTitle) starts from the top. Every save you have is kept, in the game's own menu."
                            : "\(game.shortTitle) starts from the top. Every save you have is kept, and where you are now stays here as a kept moment to come back to.",
                          keep: "Not now", deed: "Start again", icon: "play",
                          cancel: close,
                          confirm: { close(); library.startNewGame(game); play(game, nil) })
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

    /// The upgrade on offer for the copy here, if any (Upgrades).
    private var upgrade: Upgrades.Offer? { Upgrades.offer(for: game, in: library) }

    /// Your version: which copy this is and what it lacks, the best version
    /// and where to get it, and what we add on top. Facts about versions, never a pitch.
    @ViewBuilder private func version(onDevice: Bool) -> some View {
        let copy = onDevice ? library.copy(of: game) : nil
        let edition = onDevice ? library.edition(of: game) : nil
        let showBest = !(edition?.best ?? false)
        let adds = game.adds(for: edition, onDevice: onDevice)
        if copy != nil || (showBest && game.bestNote != nil) || !adds.isEmpty || oldSaves != nil || (onDevice && languageChoice) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                SectionHeader(title: onDevice ? "Your version" : "Which version is best?")
                PixelVStack(alignment: .leading, spacing: Space.row) {
                    if let copy {
                        YourVersionNote(game: game, copy: copy, standing: library.standing(of: game),
                                        onWhy: game.why == nil ? nil : { dialog = .whyBest })
                    }
                    if showBest, let note = game.bestNote { BestVersionNote(text: note, lead: onDevice) }
                    if !adds.isEmpty { WeAddNote(lines: adds) }
                    if onDevice, languageChoice { LanguageButton(language: library.language(of: game)) { dialog = .language } }
                    if onDevice, let old = oldSaves {
                        PixelButton("Bring back your \(old.note.edition) saves", icon: "clock", style: .ghost, fullWidth: true) { dialog = .bringBack }
                    }
                }
            }
        }
    }

    /// Saves an upgrade moved aside, if any (OldSaves).
    private var oldSaves: (url: URL, note: OldSaves.Note)? {
        _ = library.saves(for: game)        // re-read when the saves change
        return OldSaves.newestMoved(game)
    }

    /// Here: Continue or Play, your last moment, the earlier ones, a new game.
    private var playActions: some View {
        PixelVStack(spacing: Space.row) {
            if ready { ReadyToPlay { ready = false } }
            let current = library.continueSave(for: game)
            ContinueButton(game: game, play: play)
            // Where Continue picks up, joined to the button: the same moment, not
            // another save to choose (12 Nov 2026).
            // Only with something to say: a game we can't read yet has no story, and an empty card looks broken.
            if !library.savesInOwnMenu(game), let current, current.story?.placeLine != nil || current.story?.line != nil {
                // Your last moment: where you are and what you'd done, for a player
                // coming back after months (13 Nov 2026). The page's progress
                // line above already says how far, so the card doesn't repeat it.
                SaveCard(save: current, heading: "YOUR LAST MOMENT", showsPercent: false, showsWhen: false)
                    .pad(Space.row)
                    .pixelPanel(fill: theme.raised)
            }
            saves
            if current != nil {
                PixelButton("Start a new game", style: .ghost, fullWidth: true) { dialog = .startAgain }
            }
        }
    }

    /// Not here: the ways to get it (free, from a shop or GOG, the private collection, your own files).
    @ViewBuilder private var getActions: some View {
        if game.isFree {
            PixelVStack(spacing: Space.tight) {
                PixelButton("Free download", icon: "download", style: .download, fullWidth: true, big: true) {
                    Task { await Installer.download(game, into: library) }
                }
                SizeLine(bytes: game.downloadBytes(route: .free))
            }
        } else if case .shop(let store, _, _) = game.source {
            PixelVStack(spacing: Space.row) {
                // Owned on a connected GOG account, with a file we can open: straight from the library
                // (and never the shop's button for a game owned as another edition: GOGAccount.offersInstall).
                if gog.offersInstall(game) {
                    PixelButton("Install from GOG", icon: "download", trailing: gogIsBest ? "star" : nil, style: .primary, fullWidth: true, big: true) {
                        Task { await gog.install(game, into: library) }
                    }
                    .task { await gog.measure(game) }      // the line below waits for GOG's own count
                    SizeLine(bytes: game.downloadBytes(route: .gog), words: .from("From your GOG library"))
                    if gog.languages(game).count > 1 { LanguageButton(language: gog.language(for: game)) { dialog = .language } }
                } else {
                    PixelButton("Buy from \(store)", icon: "external", trailing: store == "GOG" && gogIsBest ? "star" : nil, detail: prices.price(for: game), style: .primary, fullWidth: true, big: true) { dialog = .gogGuide }
                }
                privateDownload
                PixelButton("I have the files", icon: "folder", style: .secondary, fullWidth: true) { addFiles() }
                PixelText(game.buyNote.isEmpty ? "Already own it? Bring \(store)'s installer for Mac, Windows or Linux, a zip, a disc image or your CD's files, and PointyClicky sets it up." : game.buyNote,
                          face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        } else if case .unavailable = game.source {
            PixelVStack(spacing: Space.row) {
                privateDownload
                PixelButton("I have the files", icon: "folder", style: .primary, fullWidth: true, big: true) { addFiles() }
                // The game list's buyNote says why, where the usual line would be wrong (Grim: only the Remastered is sold).
                PixelText(!game.buyNote.isEmpty ? game.buyNote : "Not on sale anywhere at the moment, because the rights are in limbo. If you have the CD, bring its files and PointyClicky sets it up.",
                          face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// "I have the files": pick the zip or folder.
    private func addFiles() { picking = true }

    /// What GOG sells is the best version: its button wears the star, so one tap
    /// is the way to the best (13 Nov 2026). In the language that would come
    /// (GOGAccount.language): GOG's German Fate of Atlantis has no voices, and no star.
    private var gogIsBest: Bool { game.versions?.gogBest(in: gog.language(for: game)) != nil }

    /// The blurb as the back of the box (13 Nov 2026): its own section,
    /// a panel with the game's colour along the top, not a loose paragraph.
    /// Under the box until you start playing; gone once you have (Your last moment
    /// tells your story then).
    private var story: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "The story")
            PixelText(game.synopsis, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
                .pad(Space.panel)
                .frame(maxWidth: .infinity, alignment: .leading)
                .pixelPanel(fill: theme.panel)
                .overlay(alignment: .top) { PixelRule(game.accentColor).pad(.horizontal, Space.line) }
        }
    }

    /// The game's Hint Pass, held (1.5.1): the gold ticket, that it's yours and what that means,
    /// in one line under the box. It comes as the pass is bought or restored and goes if it's refunded.
    private var passHeld: some View {
        Yours(words: PassWords.yours, ticket: true, what: PassWords.yoursWhat, still: true)
    }

    /// A granted extra download (the server's grant offers this game): a button
    /// beside the shop link, never instead of it, in the server's words.
    @ViewBuilder private var privateDownload: some View {
        if Extras.shared.offers(game), let grant = Extras.shared.grant {
            PixelButton(grant.button, icon: "download", style: .download, fullWidth: true, caps: true) {
                Task { await Installer.downloadPrivate(game, into: library) }
            }
        }
    }

    /// Earlier moments: one quiet Rewind link under your last moment; the save
    /// cards only once it's opened, so the page reads as your story, not a
    /// list of slots (13 Nov 2026). Loading one starts the game there.
    private var saves: some View {
        let here = library.newestSlot(for: game)
        let slots = library.savesInOwnMenu(game) ? [] : library.moments(for: game).filter { $0.slot != here }
        return PixelVStack(alignment: .leading, spacing: Space.header) {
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
                PixelButton(showEarlier ? "Hide" : "Rewind",
                            icon: "clock", trailing: showEarlier ? nil : "chevron-right", style: .ghost, fullWidth: true) { showEarlier.toggle() }
                if showEarlier {
                    if Edition.mismatch(game) {
                        PixelText("These saves were made with a different copy of the game, so some may not load.", face: .small, color: theme.red)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    // Each save as its moment in the story (SaveCard): how far, where, what you'd done.
                    ForEach(showAllSaves ? slots : Array(slots.prefix(5))) { save in
                        SaveCard(save: save, heading: SaveFiles.label(save.kind).uppercased(),
                                 picture: library.picture(of: save),
                                 showsPicture: true) { play(game, save.slot) }
                        .pad(Space.row)
                        .pixelPanel(fill: theme.panel)
                    }
                    if slots.count > 5 {
                        PixelButton(showAllSaves ? "Show fewer" : "Show all \(slots.count) moments", style: .ghost, fullWidth: true) { showAllSaves.toggle() }
                    }
                }
            }
        }
    }
}
