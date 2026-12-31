// Android: design/CRTOverlay.kt (android/app/src/main/java/app/apexx/pointyclicky/)
// The scanlines' look, in one place: the phone's game picture (CRTOverlay), the app's UI
// (UIScanlines) and the TV proof of concept's receiver (PointyClickyTV, GameView) all draw these.
import SwiftUI

/// The scanline law (docs/STYLE.md, "Scanlines"): every surface gets lines at its own pixel,
/// never two sets in one place. The game's picture in play has its rows' (CRTOverlay); everything
/// else, the app's UI, has the UI pixel's (UIScanlines, drawn once over each window by PixelGrid).
/// The player's Scanlines (ScanlinesSetting: Off | Game | Everywhere) says which are drawn, at once, mid-game.
enum Scanlines {
    /// One line's shade: 18% black.
    static let shade = Color.black.opacity(0.18)
    /// One line's height, in points.
    static let line: CGFloat = 1
    /// The game's vignette: clear in the middle to this at `vignetteRadius` points out (the phone's
    /// play, `vignetteScreen` points tall; the TV draws it at its picture's size in proportion).
    static let vignette = Color.black.opacity(0.28)
    static let vignetteRadius: CGFloat = 420
    static let vignetteScreen: CGFloat = 402

    /// A line every `pitch` points down `size`, the first at `phase`, each on whole screen pixels
    /// (so every caller passes the screen's `displayScale`: without it lines snap to whole points
    /// and bunch wherever the pitch isn't a whole number of them).
    static func rows(_ size: CGSize, pitch: CGFloat, phase: CGFloat = 0, displayScale: CGFloat) -> Path {
        var p = Path()
        guard pitch > 0 else { return p }
        var y = phase.truncatingRemainder(dividingBy: pitch)
        if y > 0 { y -= pitch }
        while y < size.height {
            let top = (y * displayScale).rounded() / displayScale
            p.addRect(CGRect(x: 0, y: top, width: size.width, height: line))
            y += pitch
        }
        return p
    }
}

