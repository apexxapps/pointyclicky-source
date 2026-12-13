// Android: components/EdgeTab.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A tick box on the grid: a notched well, amber and ticked when on.
struct PixelCheckbox: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Binding var on: Bool
    var enabled = true

    /// The box: an icon (12) and a two-pixel border each side.
    private static let box: CGFloat = 16

    var body: some View {
        Button {
            guard enabled else { return }
            Sfx.play(.tap); on.toggle()
        } label: {
            ZStack {
                NotchedRect(notch: px).fill(on ? theme.amber : theme.edgeDark)
                NotchedRect(notch: px).stroke(enabled ? theme.edgeLight : theme.raised, lineWidth: px)
                if on { PixelIcon("check", color: theme.ink) }
            }
            .frame(width: px * Self.box, height: px * Self.box)
            .opacity(enabled ? 1 : PixelSteps.dimmed)
            .contentShape(TapArea())     // drawn small, touched as 44 points (TapArea)
        }
        .buttonStyle(.plain)
        .sensoryFeedback(.selection, trigger: on)
    }
}
