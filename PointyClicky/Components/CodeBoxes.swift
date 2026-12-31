// Android: components/CodeBoxes.kt (android/app/src/main/java/app/apexx/pointyclicky/)
// CodeBoxes.swift — Apple TV casting (docs/tv/POC.md): the pairing code, four
// boxes like the TV's, one capital letter in each (CastPair.letters). `CodeCells` draws them; `CodeBoxes`
// types into them. Outside a game, so the system
// keyboard types it (docs/DESIGN.md, "Typing into a game"), into the app's one text field
// (PixelTextField), kept out of sight: the boxes show what it holds, the next box lit; typing fills
// them in capitals, backspace goes back, a pasted code fills all four.
import SwiftUI

/// Four boxes with what's in them; `next` lights the box the next letter goes in.
struct CodeCells: View {
    @Environment(\.theme) private var theme
    let code: String
    var next: Int? = nil
    /// A box's side, in UI pixels: a display letter and the panel's pad round it.
    private let box: CGFloat = 24

    var body: some View {
        let letters = Array(code)
        PixelHStack(spacing: Space.gap) {
            ForEach(0..<CastPair.length, id: \.self) { i in
                let lit = i == next
                PixelText(i < letters.count ? String(letters[i]) : " ", face: .display, color: theme.amber)
                    .pixels(width: box, height: box)
                    .pixelPanel(fill: theme.ink, light: lit ? theme.amber : nil, dark: lit ? theme.amber : nil, pressed: true)
            }
        }
    }
}

struct CodeBoxes: View {
    @Binding var code: String
    var onSubmit: () -> Void = {}
    @FocusState private var focused: Bool

    var body: some View {
        CodeCells(code: code, next: focused ? min(code.count, CastPair.length - 1) : nil)
            .background {
                PixelTextField(text: Binding(get: { code }, set: { code = CastPair.cleaned($0) }), caps: true, onSubmit: onSubmit, focus: $focused)
                    .opacity(0)
                    .accessibilityHidden(true)
            }
            .contentShape(Rectangle())
            .onTapGesture { focused = true }
            .onAppear { focused = true }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Pairing code")
            .accessibilityValue(code.isEmpty ? "empty" : code.map(String.init).joined(separator: " "))
    }
}
