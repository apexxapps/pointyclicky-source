// Android: screens/FoundList.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Check a folder's list: what the player picked in Files (FolderCheck),
/// each row named in our words, ticked if it's a game ready to come in.
/// Nothing is opened to build it; the game's own files confirm it on import.
/// The picked items stay readable while the list is up (security scope).
struct FoundList: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let picked: [URL]
    let close: () -> Void

    @State private var items: [Downloads.Candidate] = []
    @State private var ticked: Set<String> = []
    @State private var tidy = false
    @State private var importing = false
    @State private var fetchingName: String?
    /// The import under way, for Install's label: "Unpacking… 42%".
    @State private var stage: Installs.Stage?
    @State private var deleting: Downloads.Candidate?
    @State private var scoped: [URL] = []

    /// One folder picked: its name. Files: "what you picked".
    private var place: String {
        if picked.count == 1, picked[0].hasDirectoryPath || (try? picked[0].resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true { return picked[0].lastPathComponent }
        return "what you picked"
    }
    private var title: String { place == "what you picked" ? "What you picked" : "In \(place)" }

    var body: some View {
        ZStack {
            Overlay(dismiss: close) {
                PixelDialog(title: title, footer: AnyView(TickFooter(choice: items.isEmpty ? nil : choice, close: close))) {
                    PixelVStack(alignment: .leading, spacing: Space.header) {
                        if items.isEmpty {
                            PixelText("No games, zips, installers or disc images in \(place).", color: theme.muted)
                                .fixedSize(horizontal: false, vertical: true)
                        } else {
                            TickList(choice: choice) {
                                PixelHStack(spacing: Space.gap) {
                                    PixelCheckbox(on: $tidy)
                                    PixelText("Delete the originals once they're in", face: .small, color: theme.muted)
                                }
                            }
                        }
                    }
                }
            }
            if let d = deleting {
                ConfirmDialog(title: "Delete it?", message: "\(d.name) goes from your phone. There is no undo.",
                              keep: "Keep it", deed: "Delete", icon: "trash",
                              cancel: { deleting = nil }, confirm: { delete(d); deleting = nil })
            }
        }
        .onAppear {
            scoped = picked.filter { $0.startAccessingSecurityScopedResource() }
            load()
        }
        .onDisappear { for u in scoped { u.stopAccessingSecurityScopedResource() }; scoped = [] }
        // Opened on purpose, so it stays current while it's up: arrivals land,
        // deleted files go, and a game that finishes downloading gets ticked.
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(2))
                if !importing { refreshKeepingTicks() }
            }
        }
    }

    /// The list and its Install, as one choice (TickList in the content, TickFooter below).
    private var choice: TickChoice {
        TickChoice(rows: items.map(row), ticked: $ticked, busy: importing,
                   busyLabel: fetchingName.map { "Fetching \($0)…" } ?? stage?.caption() ?? "Installing…", sizeWords: .install, install: importTicked)
    }

    // MARK: Rows

    private enum Status { case ready, owned, unknown, arriving, cloud }

    private func status(_ c: Downloads.Candidate) -> Status {
        if c.growing { return .arriving }
        // In the library is the only thing that matters; imported once and since deleted is fresh again.
        if let g = c.game, library.isOnDevice(g) { return .owned }
        if c.game == nil && ![.pkg, .windows, .linux].contains(c.kind) { return .unknown }
        if c.inCloud { return .cloud }
        return .ready
    }

    /// One file in the tick-list, in our words; a game already here says Installed, as on the GOG sheet.
    private func row(_ c: Downloads.Candidate) -> TickRow {
        let st = status(c)
        let name = c.game?.shortTitle ?? c.name
        let kind = c.kind.label
        let line: (String, Color) = {
            switch st {
            case .ready: return ("\(kind) · \(c.sizeLabel)", theme.muted)
            case .owned: return ("Installed", theme.amber)
            case .unknown: return ("not a game we recognise · tick to try", theme.dim)
            case .arriving: return ("arriving… \(c.arrivingLabel)", theme.cyan)
            case .cloud: return ("\(kind) · \(c.sizeLabel) · in iCloud, downloaded when you install", theme.muted)
            }
        }()
        return .init(id: c.id, game: c.game, title: name, status: line.0, ink: line.1, tickable: canTick(c),
                     bytes: c.bytes > 0 ? c.bytes : nil, delete: { deleting = c }, deleteLabel: "Delete \(c.name)")
    }

    // MARK: Doing

    private func canTick(_ c: Downloads.Candidate) -> Bool { [.ready, .unknown, .owned, .cloud].contains(status(c)) }

    /// Looks again without losing the player's choices; a file that has
    /// just become ready is ticked for them.
    private func refreshKeepingTicks() {
        let wasReady = Set(items.filter { [.ready, .cloud].contains(status($0)) }.map(\.id))
        let before = ticked
        items = FolderCheck.scan(picked)
        let ids = Set(items.map(\.id))
        let nowReady = Set(items.filter { [.ready, .cloud].contains(status($0)) }.map(\.id))
        ticked = before.intersection(ids).union(nowReady.subtracting(wasReady))
    }

    private func load() {
        items = FolderCheck.scan(picked)
        ticked = Set(items.filter { [.ready, .cloud].contains(status($0)) }.map(\.id))
    }

    private func delete(_ c: Downloads.Candidate) {
        Downloads.shared.delete(c)
        Sfx.play(.back)
        load()
    }

    private func importTicked(_ ids: [String]) {
        guard !importing else { return }
        importing = true
        stage = nil
        let chosen = items.filter { ids.contains($0.id) }
        Task {
            let out = await FolderCheck.add(chosen, tidy: tidy, into: library, fetching: { fetchingName = $0 }, stage: { stage = $0 })
            importing = false
            stage = nil
            if out.failed.isEmpty { close() } else { load() }
        }
    }
}
