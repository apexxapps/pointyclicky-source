// Android: components/PlayChrome.kt (SaveThumb: components/SaveCard.kt) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

// The chrome drawn over a running game: the corner buttons and a save's
// thumbnail. Everything here is at the app's pixel, which is the
// VGA game's own, so a button beside Guybrush is drawn at his pixel.

/// A corner button that belongs to the game, not to us: dark glass, a one-pixel
/// edge in the game's own colour, an optional one-word label.
struct HUDButton: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let icon: String
    var label: String? = nil
    let tint: Color
    var active = false
    /// Said out loud for an icon-only button.
    var spoken: String? = nil
    let action: () -> Void
    @State private var pressed = false

    /// A play button (PlayView.playButtons) worn as the phone's: its icon alone, lit as it says
    /// (or `active`: the blinking bulb's beat), spoken as it says.
    init(_ button: PlayButton, tint: Color, active: Bool? = nil) {
        icon = button.icon; self.tint = tint; self.active = active ?? button.active
        spoken = button.spoken ?? button.label; action = button.action
    }

    var body: some View {
        Button(action: { Sfx.play(.tap); action() }) {
            PixelVStack(spacing: Space.line) {
                PixelIcon(icon, color: active ? theme.ink : theme.cream)
                    .pad(Space.header)
                    .background(NotchedRect(notch: px).fill(active ? tint : Color.black.opacity(pressed ? 0.7 : 0.45)))
                    .overlay(NotchedRect(notch: px).stroke(tint.opacity(active ? 1 : 0.55), lineWidth: px))
                if let label { GlassLabel(label) }
            }
            .offset(y: pressed ? px : 0)
            // Drawn small to keep off the picture; touched as at least 44 points.
            .contentShape(Rectangle().inset(by: -7))
        }
        .buttonStyle(PressTracking(pressed: $pressed))
        .accessibilityLabel(label ?? spoken ?? icon)
    }
}

/// A save's picture, 32×20 real pixels, or a glyph where there is none yet.
struct SaveThumb: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let image: UIImage?
    var icon: String? = nil
    var accent = false
    /// Rewind's strip: twice the size, so a scene is recognisable at a glance.
    var large = false

    /// A save's thumbnail: the 320×200 frame at a tenth (a fifth when large).
    static let size = CGSize(width: 32, height: 20)
    static let largeSize = CGSize(width: 64, height: 40)

    var body: some View {
        let size = large ? Self.largeSize : Self.size
        Group {
            if let image {
                Image(uiImage: image.pixelated(to: size)).resizable().interpolation(.none)
            } else {
                theme.ink.overlay { if let icon { PixelIcon(icon, color: accent ? theme.amber : theme.dim) } }
            }
        }
        .frame(width: size.width * px, height: size.height * px)
        .sceneEdge()
    }
}
