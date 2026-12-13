// Android: components/PlayChrome.kt (SaveThumb: components/SaveCard.kt) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

// The chrome drawn over a running game: a save's thumbnail (the corner
// keys are PlayKey, FramedPlay.swift). Everything here is at the app's pixel, which is the
// VGA game's own, so a button beside Guybrush is drawn at his pixel.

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
