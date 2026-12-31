// Android: components/TVSwitch.kt (android/app/src/main/java/app/apexx/pointyclicky/)
// TVSwitch.swift — TV casting (docs/tv/POC.md): the pause menu's TV button, and
// PLAY ON TV, the pairing Setup's Connect opens (docs/tv/wireframes, E).
//
// The TV button sits beside RESUME (30 Dec 2026; it was a switch in the PAUSED bar on 29 Dec),
// as tall as RESUME, the state its lamp and, while casting, its colour (TVButton). It's there only while
// a TV is connected (paired in Setup); it never opens the pairing.
import SwiftUI

/// The words of the TV's controls on the phone (through the copy editor, 29 and 30 Dec 2026; Disconnect is
/// the studio's word, kept over the editor's "Forget TV"). 1.10.1: "TV" for every TV, an Apple TV or an
/// Android TV (31 Dec 2026; copy editor, 31 Dec 2026).
enum TVWords {
    static let switchLabel = "TV"
    static let title = "Play on TV"
    static let howTo = "Open PointyClicky on your TV, then type the code it shows."
    static let go = "Let's play"
    static let openOnTV = "Open PointyClicky on your TV"
    static let noTV = "No TV with PointyClicky open on this network."
    static func wrongCode(_ tv: String) -> String { "That isn't the code on \(tv). Try again. After three wrong tries, it shows a new one." }
    static func unreachable(_ tv: String) -> String { "Couldn't reach \(tv). Check PointyClicky is open on it." }
    static var setup: String { "Play on the big screen. The game shows on the TV, and this \(UIDevice.current.model) is its trackpad. Open PointyClicky on the TV and tap Connect. Enter the code the TV shows. You only do this once for each TV." }
    /// Setup's card's title: the TV's own steps say "Setup › TV › Connect".
    static let card = "TV"
    static let connect = "Connect"
    static let disconnect = "Disconnect"
}

/// The pause menu's TV button (30 Dec 2026): beside RESUME on its row, as tall as RESUME, laid
/// out as the other slabs, its lamp, the TV icon and "TV" on one line, as wide as they need. The state, by
/// its lamp: dim while the connected TV isn't in reach (`away`), the house amber, blinking, while waiting for it after a
/// tap (`waiting`: the pause menu says to open PointyClicky on it), cream when it's open
/// (`ready`), and casting lit, its lamp blinking (30 Dec 2026: blinking orange waiting, blinking green
/// casting). Lit two ways, for
/// Simon to choose (`-tv-button lamp|accent`, accent the default): `accent` the whole slab the game's
/// accent, as RESUME is; `lamp` the card's colour with its lamp in the accent.
struct TVButton: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    enum Lamp { case away, waiting, ready, lit }
    enum Lit { case accent, lamp }
    let lamp: Lamp
    let action: () -> Void

    /// Waiting for its TV: the house amber, whatever the game's accent (the lamp and the pause menu's caption).
    static let waiting = Palette.amber

    static var lit: Lit { DevArgs.value("-tv-button") == "lamp" ? .lamp : .accent }

    var body: some View {
        let accent = lamp == .lit && Self.lit == .accent
        let ink = accent ? theme.ink : theme.cream
        Button { Sfx.play(.tap); action() } label: {
            PixelHStack(spacing: Space.gap) {
                Rectangle().fill(lampColour).pixels(width: Space.tight, height: 2 * Space.gap)
                    .blinking(lamp == .waiting || lamp == .lit)
                PixelIcon("tv", color: ink)
                PixelText(TVWords.switchLabel, face: .ui, color: ink)
            }
            .pad(.horizontal, PixelButton.pad.h)
            .frame(maxHeight: .infinity)
        }
        .buttonStyle(PixelKey(fill: accent ? theme.amber : theme.raised, light: accent ? theme.amber.lifted(0.5) : theme.edgeLight,
                              dark: accent ? theme.amberDark : nil, shadow: theme.edgeDark))
        .accessibilityLabel(lamp == .lit ? "Play on phone" : TVWords.title)
    }

    private var lampColour: Color {
        switch lamp {
        case .away: return theme.dim
        case .waiting: return Self.waiting
        case .ready: return theme.cream
        case .lit: return Self.lit == .accent ? theme.ink : theme.amber
        }
    }
}

/// PLAY ON TV (wireframe E), from Setup's Connect: how to, four boxes, Let's play once all four are in,
/// Cancel (30 Dec 2026: the little TV picture over them went, it read as a second entry). Pairs
/// with the first PointyClicky TV on the network not yet paired; once paired (both sides
/// agreed, TVCast.pair), with a soft chime, then `done`. Outside a game, so the system's keyboard types into the boxes.
struct TVPairSheet: View {
    @Environment(\.theme) private var theme
    var width: CGFloat = Space.dialog
    let done: () -> Void
    @State private var code = ""
    @State private var status: String?
    @State private var busy = false

    /// The first TV found not yet paired (dev: `-tv-pick <name>`, that one).
    private var target: TVCast.Found? {
        let cast = TVCast.shared
        if let name = DevArgs.value("-tv-pick") { return cast.found.first { $0.name == name } }
        return cast.found.first { f in !cast.paired.contains { $0.id == f.id } }
    }

    var body: some View {
        PixelDialog(title: TVWords.title, width: width, footer: AnyView(buttons), close: { done() }) {
            PixelVStack(spacing: Space.panel) {
                PixelText(TVWords.howTo, face: .ui, color: theme.muted)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                if target == nil {
                    PixelText(TVWords.noTV, face: .small, color: theme.dim).multilineTextAlignment(.center)
                } else {
                    CodeBoxes(code: $code) { go() }
                }
                if let status { PixelText(status, face: .small, color: theme.red).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true) }
            }
            .frame(maxWidth: .infinity)
        }
        .onAppear {
            if let typed = DevArgs.value("-tv-typed") { code = CastPair.cleaned(typed) }   // dev: as if typed or pasted
        }
    }

    private var buttons: some View {
        PixelVStack(spacing: Space.row) {
            PixelButton(busy ? "Pairing…" : TVWords.go, trailing: "chevron-right", style: .primary, fullWidth: true, big: true) { go() }
                .disabled(code.count != CastPair.length || target == nil || busy)
            PixelButton("Cancel", style: .ghost) { done() }
        }
    }

    private func go() {
        guard let tv = target, code.count == CastPair.length, !busy else { return }
        busy = true
        Task {
            let result = await TVCast.shared.pair(with: tv, code: code)
            busy = false
            switch result {
            case .paired: Sfx.play(.chime); done()
            case .wrongCode: status = TVWords.wrongCode(tv.name); code = ""
            case .failed: status = TVWords.unreachable(tv.name)
            }
        }
    }
}
