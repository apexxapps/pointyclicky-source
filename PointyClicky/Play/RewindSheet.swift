// Android: play/RewindSheet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Rewind: the moments you can go back to, as a strip of the scenes
/// themselves, oldest on the left, newest on the right (selected first).
/// Quicksaves and kept moments only: autosaves stay behind the scenes, for
/// Continue. It replaces the old Load sheet (decided 8 Nov 2026, SaveFiles).
struct RewindSheet: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    let session: PlaySession
    var onLoaded: () -> Void = {}
    let close: () -> Void

    @State private var picked: Int?            // the chosen moment's slot
    @State private var busy = false
    @State private var failed = false
    @State private var outcome = Outcome()

    /// Oldest first, so the newest sits at the right, where the strip opens.
    private var moments: [SaveSlot] { library.moments(for: game).reversed() }
    private var chosen: SaveSlot? { moments.first { $0.slot == picked } ?? moments.last }

    var body: some View {
        Overlay(dismiss: close) {
            PixelDialog(title: "Rewind", width: Space.wideDialog, footer: AnyView(
                PixelHStack(spacing: Space.row) {
                    if let s = chosen {
                        PixelButton("Rewind to here", icon: "clock", style: .primary, fullWidth: true) {
                            Task { await rewind(to: s) }
                        }
                        .accessibilityLabel("Rewind to here, load this save")
                    }
                    PixelButton("Back to the game", icon: "play", style: .secondary, fullWidth: true, action: close)
                }
                .disabled(busy))) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    if moments.isEmpty {
                        PixelText("Nothing to rewind to yet. Quicksave, or Save this moment from the pause menu.",
                                  color: theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                    } else {
                        strip
                        if let s = chosen { detail(s) }
                    }
                    if failed { PixelText("That save wouldn't open. Your saves are untouched.", face: .small, color: theme.red) }
                }
                .disabled(busy)
            }
        }
        .transition(.opacity)
        .sensoryFeedback(trigger: outcome) { _, o in o.ok ? .success : .error }
    }

    /// The scenes, side by side; opens scrolled to the newest.
    private var strip: some View {
        ScrollViewReader { reader in
            ScrollView(.horizontal, showsIndicators: false) {
                PixelHStack(spacing: Space.row) {
                    ForEach(moments, id: \.slot) { s in
                        Button { picked = s.slot } label: { card(s) }
                            .buttonStyle(.plain)
                            .id(s.slot)
                            .accessibilityLabel("\(SaveFiles.label(s.kind)), \(Format.date(s.date))")
                    }
                }
            }
            .onAppear { if let last = moments.last { reader.scrollTo(last.slot, anchor: .trailing) } }
        }
    }

    private func card(_ s: SaveSlot) -> some View {
        let on = s.slot == chosen?.slot
        return PixelVStack(alignment: .leading, spacing: Space.tight) {
            SaveThumb(image: thumbnail(s), icon: SaveFiles.icon(s.kind), accent: on, large: true)
            PixelText(SaveFiles.tag(s.kind), face: .small, color: on ? theme.amber : theme.muted)
        }
        .pad(Space.tight)
        .pixelPanel(fill: on ? theme.raised : theme.panel)
    }

    /// The chosen moment as its card: how far through, where, what you'd done
    /// by then, when (SaveCard). Rewind to here sits under it, for the strip.
    private func detail(_ s: SaveSlot) -> some View {
        SaveCard(save: s, heading: game.shortTitle, headingIsGame: true)
            .pad(Space.row)
            .pixelPanel(fill: theme.raised)
    }

    private func thumbnail(_ s: SaveSlot) -> UIImage? { library.picture(of: s) }

    private func rewind(to s: SaveSlot) async {
        busy = true; failed = false
        let ok = await session.running { await session.load(slot: s.slot, library: library) }
        busy = false
        outcome.report(ok)
        if ok { onLoaded(); close() } else { failed = true }
    }
}
