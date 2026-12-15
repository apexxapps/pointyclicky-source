// Android: components/TypeBox.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Typing into a game (28 Nov 2026; docs/DESIGN.md, "Typing into a
/// game"): our own floating box over the picture, which stays where it is and
/// at its size, and our own keyboard along the bottom. Put it on an `Overlay`
/// (the dim, and the margins every overlaid box keeps); on a phone one box at the
/// foot of what the Overlay leaves, the field directly above the keys, the game
/// showing above it (the keyboard and its field as one; the Adventure Deck's
/// keyboard is the same). Framed on a big screen on its side, a centred card over
/// whatever is open, its keys `PlayRules.typeKey` (`centred`; PlayRules G9).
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
///     ' . - [   Space   ] [ Clear ]   Space four keys, Clear three (14 Dec 2026)
///
/// It closes as every box does (STYLE.md, "One close"): the ✕ in its title bar, or a tap on the dim
/// while its field is empty (with words not yet sent, a stray tap never loses them).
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
    /// A centred card (framed play, PlayRules G9), not a box at the foot.
    var centred = false
    /// Its ✕: the box goes, nothing sent (off while `busy`, as Rewind's is).
    var close: (() -> Void)? = nil
    let press: (TypeKey) -> Void

    /// A key's width, in pixels: ten across are as wide as the in-play dialogs (the card's, PlayRules.typeKey).
    static let keysAcross: CGFloat = 10
    static let key = Space.wideDialog / keysAcross
    /// Its key: the card's or the in-play dialogs', or less where the room the Overlay leaves is
    /// narrower (the closed Duo's cover), whole pixels, so the box never runs off the screen.
    private func key(in room: CGFloat) -> CGFloat {
        min(centred ? PlayRules.typeKey : Self.key, ((room / px - 2 * Space.panel) / keysAcross).rounded(.down))
    }
    /// The box and the keyboard, their panels' padding included.
    private func width(key: CGFloat) -> CGFloat { keysAcross * key + 2 * Space.panel }
    private var keysAcross: CGFloat { Self.keysAcross }
    /// The field is over the first eight keys; Send over the rest.
    static let fieldKeys: CGFloat = 8
    /// A row's height: as tall as the screen allows between these, so the keys
    /// are a comfortable touch on a short screen without filling a tall one.
    static let row: ClosedRange<CGFloat> = 16...26
    /// What the box takes above the field: its title bar and its padding.
    private static let boxChrome = PixelFonts.grid + 2 * Space.row + 2 * Space.panel
    /// The least of the game left showing above the box.
    private static let above = Space.header

    /// Every character the keys type (TypeKeys has them).
    static var characters: [Character] { TypeKeys.characters }

    var body: some View {
        GeometryReader { geo in
            // Whole pixels: six rows share what's left (the field's is one of them).
            let free = (geo.size.height / px).rounded(.down) - Self.boxChrome - Self.above - 2 * Space.tight
            let row = centred ? PlayRules.typeRow
                : min(max((free / CGFloat(TypeKeys.rowCount + 1)).rounded(.down), Self.row.lowerBound), Self.row.upperBound)
            let key = key(in: geo.size.width)
            let keys = TypeKeys(field: field, busy: busy, key: key, row: row, press: press)
            PixelDialog(title: title, width: width(key: key), close: close, outsideCloses: field.text.isEmpty) {
                VStack(spacing: px * Space.row) {
                    keys.fieldRow
                    keys.keyRows
                }
            }
            .disabled(busy)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: centred ? .center : .bottom)
        }
    }
}

/// The TypeBox's keyboard, at any key size: its field with Send over the last two keys, and
/// its five rows of keys. The TypeBox draws it over the game; the Adventure Deck (an iPad
/// upright, Deck.swift) draws it filling the deck, its keys taller.
struct TypeKeys {
    let field: TypeField
    var busy = false
    /// A key's width and a row's height, in pixels.
    let key: CGFloat
    let row: CGFloat
    let press: (TypeKey) -> Void

    private typealias Row = (inset: CGFloat, keys: [(key: TypeKey, wide: CGFloat)])
    private static func chars(_ s: String) -> [(key: TypeKey, wide: CGFloat)] { s.map { (.char($0), 1) } }
    private static let rows: [Row] = [
        (0, chars("1234567890")),
        (0, chars("QWERTYUIOP")),
        (0.5, chars("ASDFGHJKL")),
        (0, [(.left, 1)] + chars("ZXCVBNM") + [(.right, 1), (.backspace, 1)]),
        (0, [(.char("'"), 1), (.char("."), 1), (.char("-"), 1), (.char(" "), 4), (.clear, 3)]),
    ]
    /// How many rows of keys (the field's row is one more).
    static var rowCount: Int { rows.count }
    /// Every character the keys type: each must make a GameKey (`-sync-test` holds the two lists together).
    static var characters: [Character] { rows.flatMap { $0.keys.compactMap { if case .char(let c) = $0.key { c } else { nil } } } }

    /// The field over the first eight keys, Send over the rest.
    var fieldRow: some View { FieldRow(keys: self) }
    /// The five rows, every key's edge on a half-key line.
    var keyRows: some View { KeyRows(keys: self) }

    private struct FieldRow: View {
        @Environment(\.px) private var px
        @Environment(\.theme) private var theme
        let keys: TypeKeys
        var body: some View {
            HStack(spacing: 0) {
                Line(keys: keys).frame(width: px * (TypeBox.fieldKeys * keys.key - 2 * Space.line), height: px * (keys.row - 2 * Space.line))
                    .pixelPanel(fill: theme.ink, pressed: true)
                    .padding(px * Space.line)
                Cap(keys: keys, key: .send, wide: TypeBox.keysAcross - TypeBox.fieldKeys)
            }
            .frame(width: px * TypeBox.keysAcross * keys.key)
        }
    }

    private struct KeyRows: View {
        @Environment(\.px) private var px
        let keys: TypeKeys
        var body: some View {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(TypeKeys.rows.indices, id: \.self) { r in
                    HStack(spacing: 0) {
                        ForEach(TypeKeys.rows[r].keys, id: \.key) { k in Cap(keys: keys, key: k.key, wide: k.wide) }
                    }
                    .padding(.leading, px * TypeKeys.rows[r].inset * keys.key)
                }
            }
            .frame(width: px * TypeBox.keysAcross * keys.key, alignment: .leading)
        }
    }

    /// What's typed, in the display capitals, the block cursor where the next letter goes.
    private struct Line: View {
        @Environment(\.px) private var px
        @Environment(\.theme) private var theme
        let keys: TypeKeys
        var body: some View {
            HStack(spacing: 0) {
                PixelText(keys.field.beforeCursor, face: .display, color: keys.busy ? theme.muted : theme.cream)
                BlinkCursor().padding(.horizontal, px * Space.line)
                PixelText(keys.field.afterCursor, face: .display, color: keys.busy ? theme.muted : theme.cream)
                Spacer(minLength: 0)
            }
            .lineLimit(1)
            .padding(.horizontal, px * Space.row)
        }
    }

    /// One key, `wide` keys wide: a bevelled cap a pixel inside its cell on every
    /// side, so two caps are two pixels apart and every cell's edge is on the grid.
    private struct Cap: View {
        @Environment(\.px) private var px
        @Environment(\.theme) private var theme
        let keys: TypeKeys
        let key: TypeKey
        let wide: CGFloat
        var body: some View {
            let send = key == .send
            Button {
                Sfx.play(send ? .confirm : .tap)
                keys.press(key)
            } label: {
                face(ink: send ? theme.ink : theme.cream)
                    .frame(width: px * (wide * keys.key - 2 * Space.line), height: px * (keys.row - 3 * Space.line))
                    // The whole cell is the touch, not only the cap.
                    .contentShape(Rectangle().inset(by: -px * Space.line))
            }
            .buttonStyle(send ? PixelKey(fill: theme.amber, light: theme.amber.lifted(0.5), dark: theme.amberDark, shadow: theme.amberDark)
                              : PixelKey(fill: theme.raised, light: theme.edgeLight, dark: theme.edgeDark, shadow: theme.edgeDark))
            .padding(px * Space.line)
            .disabled(keys.busy)
        }

        @ViewBuilder
        private func face(ink: Color) -> some View {
            switch key {
            case .char(" "): word("Space", ink)
            case .char(let c): PixelText(String(c), face: .display, color: ink)
            case .left: PixelIcon("key-left", color: ink)
            case .right: PixelIcon("key-right", color: ink)
            case .backspace: PixelIcon("key-back", color: ink)
            case .clear: word("Clear", ink)
            case .send: word("Send", ink)
            }
        }

        /// A key with a word on it: small capitals, as a `caps` PixelButton's.
        private func word(_ text: String, _ ink: Color) -> some View {
            PixelText(text.uppercased(), face: .ui, color: ink).lineLimit(1)
        }
    }
}
