// Android: components/EdgeTab.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A little panel poking out of the screen's right edge, like a drawer pull:
/// notched on the corners that show, square where it meets the glass, the
/// bevel on its open sides. Home uses it for the cog beside the wordmark.
struct EdgeTab: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let icon: String
    /// What VoiceOver says.
    let label: String
    /// The amber pip on its corner (UpdatePip: this phone is behind the store).
    var pip = false
    let action: () -> Void
    @State private var pressed = false

    var body: some View {
        Button(action: { Sfx.play(.tap); action() }) {
            PixelIcon(icon, color: theme.muted)
                .pad(.vertical, Space.header)
                .pad(.leading, Space.panel)
                .pad(.trailing, Space.header)
                .background(SideTabShape(notch: px).fill(theme.panel))
                .overlay(alignment: .top) { Rectangle().fill(theme.edgeLight).frame(height: px).padding(.leading, px) }
                .overlay(alignment: .leading) { Rectangle().fill(theme.edgeLight).frame(width: px).padding(.vertical, px) }
                .overlay(alignment: .bottom) { Rectangle().fill(theme.edgeDark).frame(height: px).padding(.leading, px) }
                .updatePip(pip)
                .offset(x: pressed ? px : 0)
        }
        .buttonStyle(PressTracking(pressed: $pressed))
        // Out past the pane's margin, to the glass.
        .offset(x: px * Space.screen)
        .accessibilityLabel(label)
    }
}

/// Notched on the left, open on the right.
struct SideTabShape: Shape {
    var notch: CGFloat
    func path(in r: CGRect) -> Path {
        let n = notch
        var p = Path()
        p.move(to: CGPoint(x: r.minX + n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.minX, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.minX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.minY + n))
        p.closeSubpath()
        return p
    }
}
