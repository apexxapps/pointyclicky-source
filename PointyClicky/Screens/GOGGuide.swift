// Android: screens/GOGGuide.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UniformTypeIdentifiers

/// The journey from a GOG purchase to the library, on one screen that stays
/// open while the player is away buying and downloading: three steps, then
/// a live strip that watches Downloads and offers to add the game the
/// moment it lands. With a GOG account connected (GOGAccount) step two goes:
/// the screen watches the GOG library and installs the game itself; a game
/// GOG has no Mac file for falls back to Downloads.
struct GOGGuide: View {
    @Environment(\.theme) private var theme
    @Environment(\.scenePhase) private var scenePhase
    @Environment(Library.self) private var library
    @Environment(\.openURL) private var openURL
    let game: Game
    let store: String
    let url: URL
    let price: String?
    var playNow: () -> Void = {}
    let close: () -> Void
    @State private var grabbing = false
    /// The file going in, for the panel: "Unpacking… 89%", as any install says it.
    @State private var grabStage: Installs.Stage?
    @State private var ready = false        // added and checked: PLAY NOW
    @State private var opened = Date()
    @State private var installing = false   // a GOG install this screen started
    @State private var fellBack = false     // GOG had nothing we can open: Downloads, as before
    @State private var signingIn = false
    /// "No thanks, I'll download it myself each time": the old way, remembered.
    @AppStorage("gogByHand") private var byHand = false
    /// Buying needs a GOG sign-in anyway, so connecting comes first (10 Nov 2026).
    private var askToConnect: Bool { !gog.connected && !byHand && store == "GOG" }
    private var downloads: Downloads { Downloads.shared }

    var body: some View {
        Overlay(dismiss: close) {
            PixelDialog(title: "From \(store) to here", kind: .sheet, footer: AnyView(buttons)) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                  if askToConnect {
                    PixelText("You'll need to sign in to GOG to buy it. Sign in here once and every game you buy installs itself: no downloading, no files.", color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                  } else {
                    // Just the buying steps: which version is best is the game page's (13 Nov 2026).
                    step(1, "Buy \(game.shortTitle) on \(store).")
                    if viaGOG {
                        step(2, "Come back here. PointyClicky sees it in your GOG library and installs it.")
                    } else {
                        step(2, game.storeHow ?? "In your \(store) library, open \(game.shortTitle) and download the offline backup installer, any version: Mac, Windows or Linux (every file it lists).")
                        step(3, "Come back here. PointyClicky spots it in Downloads and you install it.")
                    }
                    live
                  }
                }
            }
        }
        .overlay { if signingIn { GOGFlow { signingIn = false } } }
        .task {
            if gog.connected { _ = await gog.pick(for: game) }     // does GOG have a file we can open?
            var tick = 0
            while !Task.isCancelled {
                if viaGOG {
                    // The GOG library, every ten seconds: the game installs the moment it's there.
                    if tick % 5 == 0 { await checkGOG() }
                } else {
                    downloads.refresh()
                    // This screen is for this game: its file, if it's only in iCloud, is fetched.
                    if let c = mine, c.inCloud, c.game?.id == game.id { Downloads.startFetching(c.url) }
                }
                tick += 1
                try? await Task.sleep(for: .seconds(2))
            }
        }
        .onChange(of: scenePhase) { _, p in
            guard p == .active else { return }
            if viaGOG { Task { await checkGOG() } } else { downloads.refresh() }
        }
        .onChange(of: library.isOnDevice(game)) { _, here in if here && viaGOG { ready = true } }
        #if DEBUG
        .onAppear { if DevArgs.has("-gog-ready") { ready = true } }   // dev: screenshot the last stage
        #endif
    }

    /// The dialog's buttons, fixed below what it says (PixelDialog's footer).
    private var buttons: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            if askToConnect {
                PixelButton("Sign in to GOG", icon: "external", style: .primary, fullWidth: true, big: true) { signingIn = true }
                PixelButton("No thanks, I'll download it myself each time", style: .ghost, fullWidth: true) { byHand = true }
                PixelButton("Never mind", style: .ghost, fullWidth: true, action: close)
            } else {
                if !ready {
                    PixelButton("Buy \(game.shortTitle) on \(store)", icon: "external", detail: price, style: found || Installs.shared.stage[game.id] != nil ? .secondary : .primary, fullWidth: true) { openURL(url) }
                    // An affiliate link says so, right beside it (UK ad rules; the feed turns it on).
                    if let note = Catalog.disclosure(for: store) {
                        PixelText(note, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                    }
                }
                PixelButton(ready ? "Later" : "Never mind", style: .ghost, fullWidth: true, action: close)
            }
        }
    }

    // MARK: Straight from GOG

    private var gog: GOGAccount { GOGAccount.shared }

    /// Connected, and GOG has (or may have) a file we can open: no Downloads,
    /// no tap. GOG failing for this game drops back to watching Downloads.
    private var viaGOG: Bool { gog.connected && !fellBack && gog.installable(game) != false }

    private func checkGOG() async {
        await gog.refresh()
        if !gog.owns(game) { await gog.checkOwnership(of: game) }
        guard gog.owns(game), !library.isOnDevice(game), Installs.shared.stage[game.id] == nil, !installing else { return }
        installing = true
        // Not tied to this screen: closing it never stops the download.
        Task {
            let outcome = await gog.install(game, into: library, quietIfNoFile: true)
            installing = false
            if outcome == .installed { ready = true } else if outcome == .noFile { fellBack = true }
        }
    }

    /// What Downloads holds right now, in the game's own words.
    @ViewBuilder private var live: some View {
        if ready {
            DownloadWatch(game: game, stage: .ready, grab: playNow)
        } else if viaGOG {
            if let s = Installs.shared.stage[game.id] {
                DownloadWatch(game: game, stage: .fromGOG(s))
            } else {
                DownloadWatch(game: game, stage: .watchingGOG)
            }
        } else if !downloads.granted {
            DownloadsFolderPanel()      // the one place the downloads folder is asked (10 Nov 2026)
        } else {
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                if let c = mine {
                    // A file that doesn't say which game it is goes by its own name, never as this game.
                    let file = c.game == nil ? c.name : nil
                    if c.growing || c.inCloud {
                        DownloadWatch(game: c.game ?? game, stage: .arriving(c.arrivingLabel), file: file)
                    } else {
                        DownloadWatch(game: c.game ?? game, stage: grabbing ? .grabbing(grabStage) : .found(c.sizeLabel), file: file) { grab(c) }
                    }
                } else {
                    DownloadWatch(game: game, stage: .watching)
                }
                DownloadsFolderPanel()      // which folder, and Change folder
            }
        }
    }

    /// The game is here and ready: ADD TO LIBRARY is the one thing to do, so Open GOG steps back.
    private var found: Bool {
        guard let c = mine else { return false }
        return !c.growing && !c.inCloud
    }

    /// This game's installer, or anything that lands while the screen is open.
    /// Old files for other games are left alone: they mustn't hold the screen up.
    private var mine: Downloads.Candidate? {
        // A file for a game already in the library is done with; deleted since, it counts again.
        let all = downloads.candidates.filter { c in !(c.game.map(library.isOnDevice) ?? false) }
        let relevant = all.filter { $0.game?.id == game.id || $0.modified > opened.addingTimeInterval(-60) }
        // GOG's Mac installer first if both are here; any of its installers will do.
        return relevant.first { $0.kind == .pkg } ?? relevant.first
    }

    private func grab(_ c: Downloads.Candidate) {
        guard !grabbing else { return }
        grabbing = true
        grabStage = nil
        Task {
            let found = await Installer.importItem(at: c.url, into: library) { grabStage = $0 }
            grabbing = false
            if !found.isEmpty {
                downloads.markTaken(c)
                // Its own game: offer to play. Something else landed: just close.
                if found.contains(where: { $0.id == game.id }) { ready = true } else { close() }
            }
        }
    }

    private func step(_ n: Int, _ text: String) -> some View {
        PixelHStack(alignment: .top, spacing: Space.gap) {
            PixelBadge(text: "\(n)", color: theme.amber)
            PixelText(text, color: theme.cream).fixedSize(horizontal: false, vertical: true)
        }
    }
}
