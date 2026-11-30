// Android: components/TickList.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The one tick-list: your GOG games (GOGFlow) and Check a folder (FoundList).
/// Select all / Deselect all, a list of rows (tick, small cover, name, a
/// coloured status line, and for a GOG game the language it comes in) and
/// whatever the screen puts over and under it, as the
/// dialog's content; the Install button, counted in one set of words, with
/// its size line, in the dialog's footer (TickFooter), fixed below while the
/// list scrolls with the dialog (15 Nov 2026: one set of rules for every
/// windowed popup). 12 Nov 2026: "library" was meaning two things, so a
/// game already here says Installed, and the deed is Install. Each screen
/// brings its own rows, statuses and what Install does, as one TickChoice.
struct TickChoice {
    let rows: [TickRow]
    @Binding var ticked: Set<String>
    /// Installing, or whatever the screen says it's doing (`busyLabel`): no ticking, no second go.
    var busy = false
    var busyLabel = "Installing…"
    /// How the total under Install reads: what GOG downloads, or files going in.
    var sizeWords: SizeLine.Words = .download
    /// The ticked rows that can be ticked: what Install takes.
    let install: ([String]) -> Void

    var tickable: [String] { rows.filter(\.tickable).map(\.id) }
    var chosen: [String] { tickable.filter(ticked.contains) }
    var allTicked: Bool { !tickable.isEmpty && tickable.allSatisfy(ticked.contains) }

    /// The ticked games' measured sizes added up (one not measured yet is left
    /// out); nil when none is known.
    var chosenBytes: Int64? {
        let known = rows.filter { chosen.contains($0.id) }.compactMap(\.bytes)
        return known.isEmpty ? nil : known.reduce(0, +)
    }

    /// Install, unless the ticked games plainly won't fit: then say so and start nothing.
    @MainActor func start() {
        if let total = chosenBytes, let short = Installer.noRoom(for: total) {
            Sfx.play(.error)
            Toast.say(Installer.InstallError.noRoom(need: short.need, free: short.free).localizedDescription, good: false)
            return
        }
        install(chosen)
    }

    /// "Install", "Install 1 game", "Install 3 games".
    static func installLabel(_ n: Int) -> String {
        n == 0 ? "Install" : n == 1 ? "Install 1 game" : "Install \(n) games"
    }
}

/// The list itself, a plain list in the dialog's content (the dialog scrolls).
struct TickList<Lead: View, Extra: View>: View {
    @Environment(\.theme) private var theme
    let choice: TickChoice
    /// What the screen puts over the rows (your GOG games' install language).
    @ViewBuilder var lead: () -> Lead
    /// What the screen puts under the rows (Check a folder's "Delete the originals").
    @ViewBuilder var extra: () -> Extra

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            lead()
            if !choice.tickable.isEmpty {
                PixelButton(choice.allTicked ? "Deselect all" : "Select all", style: .ghost) {
                    choice.ticked = choice.allTicked ? [] : Set(choice.tickable)
                }
            }
            PixelVStack(alignment: .leading, spacing: Space.row) {
                ForEach(choice.rows) { row($0) }
            }
            extra()
        }
    }

    private func row(_ r: TickRow) -> some View {
        PixelHStack(alignment: .top, spacing: Space.gap) {
            PixelCheckbox(on: Binding(get: { choice.ticked.contains(r.id) },
                                      set: { on in if on { choice.ticked.insert(r.id) } else { choice.ticked.remove(r.id) } }),
                          enabled: r.tickable && !choice.busy)
            if let g = r.game { PixelImage(g.smallCover) }
            PixelVStack(alignment: .leading, spacing: Space.line) {
                PixelText(r.title, face: .small, color: theme.cream).lineLimit(2)
                // A game coming in shows the one download bar, stop and all (14 Nov 2026).
                if let g = r.game, Installs.shared.stage[g.id] != nil {
                    InstallBar(game: g)
                } else {
                    PixelText(r.status, face: .small, color: r.ink).fixedSize(horizontal: false, vertical: true)
                    if let note = r.note { self.note(note, action: choice.busy ? nil : r.noteAction) }
                }
            }
            PixelSpacer(Space.gap)
            if let delete = r.delete {
                Button(action: delete) { PixelIcon("trash", color: theme.dim) }.buttonStyle(.plain)
                    .accessibilityLabel(r.deleteLabel)
            }
        }
    }

    /// A row's second line: plain words, or with an action a quiet control (its chevron says so).
    @ViewBuilder private func note(_ words: String, action: (() -> Void)?) -> some View {
        if let action {
            Button { Sfx.play(.tap); action() } label: {
                PixelHStack(spacing: Space.line) {
                    PixelText(words, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                    PixelIcon("chevron-right", color: theme.muted)
                }
                .touchable()
            }
            .buttonStyle(PixelKey())
        } else {
            PixelText(words, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
    }
}

extension TickList where Lead == EmptyView {
    init(choice: TickChoice, @ViewBuilder extra: @escaping () -> Extra) { self.init(choice: choice, lead: { EmptyView() }, extra: extra) }
}
extension TickList where Lead == EmptyView, Extra == EmptyView {
    init(choice: TickChoice) { self.init(choice: choice, lead: { EmptyView() }, extra: { EmptyView() }) }
}


/// A tick-list dialog's footer: Install and its size line (when there is a
/// list to install from), then Close.
struct TickFooter: View {
    let choice: TickChoice?
    let close: () -> Void

    var body: some View {
        PixelVStack(spacing: Space.header) {
            if let choice, !choice.tickable.isEmpty {
                PixelVStack(spacing: Space.tight) {
                    PixelButton(choice.busy ? choice.busyLabel : TickChoice.installLabel(choice.chosen.count), icon: "download",
                                style: choice.chosen.isEmpty ? .secondary : .primary, fullWidth: true) { choice.start() }
                        .disabled(choice.chosen.isEmpty || choice.busy)
                    // What the ticked games take, from the sizes we've measured (13 Nov 2026).
                    SizeLine(bytes: choice.chosenBytes, words: choice.sizeWords)
                }
            }
            PixelButton("Close", style: .ghost, fullWidth: true, action: close)
        }
    }
}

/// One row of a TickList.
struct TickRow: Identifiable {
    let id: String
    /// The game, when it's known: its small cover.
    var game: Game?
    let title: String
    let status: String
    let ink: Color
    /// Whether it can be ticked now (one still arriving can't).
    var tickable = true
    /// What it takes, when measured (Game.downloadBytes, a file's bytes): the total under Install, and the space check.
    var bytes: Int64? = nil
    /// A second small line under the status (a GOG game's language to come); with
    /// `noteAction` it is a control (the choice for that one game), else plain words.
    var note: String? = nil
    var noteAction: (() -> Void)? = nil
    /// A bin at the end of the row, and what it says to VoiceOver.
    var delete: (() -> Void)? = nil
    var deleteLabel = ""
}
