// Android: components/TypeBox.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Typing into a game (28 Nov 2026; docs/DESIGN.md, "Typing into a
/// game"): our own floating box over the picture, which stays where it is and
/// at its size, and our own keyboard along the bottom. Put it on an `Overlay`
/// (the dim, and the margins every overlaid box keeps); it fills what the
/// Overlay leaves, the box at the top and the keys at the bottom, the game
/// showing between them.
///
/// The keyboard is a strict grid ("the alignment should either be
/// perfect, or half, like bricks"): ten whole keys across, every key's edge on
/// a half-key line. The box is as wide as the keyboard, its field over the
/// first eight keys and Send over the last two.
///
///     1 2 3 4 5 6 7 8 9 0
///     Q W E R T Y U I O P
///      A S D F G H J K L          half a key in
///     < Z X C V B N M > ⌫         the cursor's arrows, backspace
///     Close ' - [ Space ] . Clear
///
/// No shift, no accents: capitals only, as the pixel face has them. The
/// symbols are the few a game asks for: the apostrophe, the full stop, and the
/// hyphen (Leisure Suit Larry 7's locker takes XX-XX-XX; a player, 6 Dec 2026).
struct TypeBox: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let title: String
    let field: TypeField
    /// Send is on its way to the game: the keys wait.
    var busy = false
    let press: (TypeKey) -> Void

    /// A key's width, in pixels: ten across are as wide as the in-play dialogs.
    static let keysAcross: CGFloat = 10
    static let key = Space.wideDialog / keysAcross
    /// The box and the keyboard, their panels' padding included.
    static let width = Space.wideDialog + 2 * Space.panel
    /// The field is over the first eight keys; Send over the rest.
    static let fieldKeys: CGFloat = 8
    /// A row's height: as tall as the screen allows between these, so the keys
    /// are a comfortable touch on a short screen without filling a tall one.
    static let row: ClosedRange<CGFloat> = 16...26
    /// What the box takes above the field: its title bar and its padding.
    private static let boxChrome = PixelFonts.grid + 2 * Space.row + 2 * Space.panel
    /// The least of the game left showing between the box and the keys.
    private static let between = Space.header

    private typealias Row = (inset: CGFloat, keys: [(key: TypeKey, wide: CGFloat)])
    private static func chars(_ s: String) -> [(key: TypeKey, wide: CGFloat)] { s.map { (.char($0), 1) } }
    private static let rows: [Row] = [
        (0, chars("1234567890")),
        (0, chars("QWERTYUIOP")),
        (0.5, chars("ASDFGHJKL")),
        (0, [(.left, 1)] + chars("ZXCVBNM") + [(.right, 1), (.backspace, 1)]),
        (0, [(.close, 2), (.char("'"), 1), (.char("-"), 1), (.char(" "), 3), (.char("."), 1), (.clear, 2)]),
    ]
    /// Every character the keys type: each must make a GameKey (`-sync-test` holds the two lists together).
    static var characters: [Character] { rows.flatMap { $0.keys.compactMap { if case .char(let c) = $0.key { c } else { nil } } } }

    var body: some View {
        GeometryReader { geo in
            // Whole pixels: six rows share what's left (the field's is one of them).
            let free = (geo.size.height / px).rounded(.down) - Self.boxChrome - Self.between - 2 * Space.tight
            let row = min(max((free / CGFloat(Self.rows.count + 1)).rounded(.down), Self.row.lowerBound), Self.row.upperBound)
            VStack(spacing: 0) {
                PixelDialog(title: title, width: Self.width) {
                    HStack(spacing: 0) {
                        line.frame(width: px * (Self.fieldKeys * Self.key - 2 * Space.line), height: px * (row - 2 * Space.line))
                            .pixelPanel(fill: theme.ink, pressed: true)
                            .padding(px * Space.line)
                        cap(.send, wide: Self.keysAcross - Self.fieldKeys, row: row)
                    }
                    // The dialog pads its content; the row sits on the keys' columns.
                    .frame(width: px * Space.wideDialog)
                }
                Spacer(minLength: px * Self.between)
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(Self.rows.indices, id: \.self) { r in
                        HStack(spacing: 0) {
                            ForEach(Self.rows[r].keys, id: \.key) { k in cap(k.key, wide: k.wide, row: row) }
                        }
                        .padding(.leading, px * Self.rows[r].inset * Self.key)
                    }
                }
                .frame(width: px * Space.wideDialog, alignment: .leading)
                .padding(.horizontal, px * Space.panel)
                .padding(.vertical, px * Space.tight)
                .pixelPanel(fill: theme.panel)
                .pixelShadow(depth: 2)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    /// What's typed, in the display capitals, the block cursor where the next letter goes.
    private var line: some View {
        HStack(spacing: 0) {
            PixelText(field.beforeCursor, face: .display, color: busy ? theme.muted : theme.cream)
            BlinkCursor().padding(.horizontal, px * Space.line)
            PixelText(field.afterCursor, face: .display, color: busy ? theme.muted : theme.cream)
            Spacer(minLength: 0)
        }
        .lineLimit(1)
        .padding(.horizontal, px * Space.row)
    }

    /// One key, `wide` keys wide: a bevelled cap a pixel inside its cell on every
    /// side, so two caps are two pixels apart and every cell's edge is on the grid.
    private func cap(_ key: TypeKey, wide: CGFloat, row: CGFloat) -> some View {
        let send = key == .send
        return Button {
            Sfx.play(send ? .confirm : .tap)
            press(key)
        } label: {
            face(key, ink: send ? theme.ink : theme.cream)
                .frame(width: px * (wide * Self.key - 2 * Space.line), height: px * (row - 3 * Space.line))
                // The whole cell is the touch, not only the cap.
                .contentShape(Rectangle().inset(by: -px * Space.line))
        }
        .buttonStyle(send ? PixelKey(fill: theme.amber, light: theme.amber.lifted(0.5), dark: theme.amberDark, shadow: theme.amberDark)
                          : PixelKey(fill: theme.raised, light: theme.edgeLight, dark: theme.edgeDark, shadow: theme.edgeDark))
        .padding(px * Space.line)
        .disabled(busy)
    }

    @ViewBuilder
    private func face(_ key: TypeKey, ink: Color) -> some View {
        switch key {
        case .char(" "): word("Space", ink)
        case .char(let c): PixelText(String(c), face: .display, color: ink)
        case .left: PixelIcon("key-left", color: ink)
        case .right: PixelIcon("key-right", color: ink)
        case .backspace: PixelIcon("key-back", color: ink)
        case .close: word("Close", ink)
        case .clear: word("Clear", ink)
        case .send: word("Send", ink)
        }
    }

    /// A key with a word on it: small capitals, as a `caps` PixelButton's.
    private func word(_ text: String, _ ink: Color) -> some View {
        PixelText(text.uppercased(), face: .ui, color: ink).lineLimit(1)
    }
}
