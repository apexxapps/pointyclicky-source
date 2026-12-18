// Android: design/CRTOverlay.kt (android/app/src/main/java/app/apexx/pointyclicky/)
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

/// Subtle phosphor over the game's picture: a faint line on every game row plus a gentle vignette.
/// Drawn, not shaded, so it needs no Metal toolchain and costs nothing.
struct CRTOverlay: View {
    @AppStorage(ScanlinesSetting.key) private var reach = ScanlinesSetting.standard
    @Environment(\.displayScale) private var displayScale
    let lineHeight: CGFloat     // points per game row

    var body: some View {
        if reach != ScanlinesSetting.off { crt }
    }

    private var crt: some View {
        ZStack {
            Canvas(opaque: false, rendersAsynchronously: true) { ctx, size in
                ctx.fill(Scanlines.rows(size, pitch: lineHeight, displayScale: displayScale), with: .color(Scanlines.shade))
            }
            RadialGradient(colors: [.clear, .black.opacity(0.28)], center: .center, startRadius: 0, endRadius: 420)
        }
        .allowsHitTesting(false)
    }
}

/// Where the UI's lines go round the game: the game's picture (`own`: it has its own lines, so
/// none of the UI's) and the UI drawn over it (`over`: a dialog, a key, a toast, which do get them).
struct ScanlineMarks {
    var own: [Anchor<CGRect>] = []
    var over: [Anchor<CGRect>] = []
}

private struct ScanlineMarksKey: PreferenceKey {
    static let defaultValue = ScanlineMarks()
    static func reduce(value: inout ScanlineMarks, nextValue: () -> ScanlineMarks) {
        let next = nextValue()
        value.own += next.own
        value.over += next.over
    }
}

extension View {
    /// This is the game's picture, with its own lines (CRTOverlay): the UI's stay off it. `when`
    /// false while it isn't the picture on screen (the start card over it).
    func ownScanlines(_ when: Bool = true) -> some View {
        anchorPreference(key: ScanlineMarksKey.self, value: .bounds) { when ? ScanlineMarks(own: [$0]) : ScanlineMarks() }
    }
    /// This box is the UI, drawn over whatever is under it (the game too): it gets the UI's lines.
    /// `when` false while it isn't showing (the Actions row shut).
    func uiScanlines(_ when: Bool = true) -> some View {
        anchorPreference(key: ScanlineMarksKey.self, value: .bounds) { when ? ScanlineMarks(over: [$0]) : ScanlineMarks() }
    }
    /// The UI's lines over everything beneath (PixelGrid, once per window).
    func uiScanlineLayer(px: CGFloat, insets: EdgeInsets) -> some View {
        overlayPreferenceValue(ScanlineMarksKey.self) { marks in
            UIScanlines(marks: marks, px: px, top: insets.top)
        }
    }
}

/// The UI's lines: a 1-point line at 18% on every UI pixel row (pitch `px`), on the UI's grid (from
/// the safe area's top, where the screens are laid out), over the whole window but the game's
/// picture, and over any UI drawn on that picture, when Scanlines is Everywhere. No vignette. One Canvas, redrawn only when the
/// window, the pixel or the marks change; it takes no touches. Under the status bar, which iOS
/// draws in its own window above the app.
private struct UIScanlines: View {
    @AppStorage(ScanlinesSetting.key) private var reach = ScanlinesSetting.standard
    @Environment(\.displayScale) private var displayScale
    let marks: ScanlineMarks
    let px: CGFloat
    let top: CGFloat

    var body: some View {
        if reach == ScanlinesSetting.everywhere {
            GeometryReader { g in
                let own = marks.own.map { g[$0] }
                // Boxes matter only over a picture: on the shelf they never redraw the lines.
                let over = own.isEmpty ? [] : marks.over.map { g[$0] }
                UIScanlineCanvas(pitch: px, phase: top - g.frame(in: .global).minY, scale: displayScale, own: own, over: over)
                    .equatable()
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}

/// The UI's lines themselves: redrawn only when what they depend on changes (equatable), never
/// because the views round them were.
private struct UIScanlineCanvas: View, Equatable {
    let pitch: CGFloat
    let phase: CGFloat
    let scale: CGFloat
    let own: [CGRect]
    let over: [CGRect]

    var body: some View {
        Canvas(opaque: false) { ctx, size in
            let rows = Scanlines.rows(size, pitch: pitch, phase: phase, displayScale: scale)
            guard !own.isEmpty else { ctx.fill(rows, with: .color(Scanlines.shade)); return }
            var outside = Path(CGRect(origin: .zero, size: size))
            var picture = Path()
            for r in own { outside.addRect(r); picture.addRect(r) }
            ctx.drawLayer { l in
                l.clip(to: outside, style: FillStyle(eoFill: true))
                l.fill(rows, with: .color(Scanlines.shade))
            }
            guard !over.isEmpty else { return }
            var boxes = Path()
            for r in over { boxes.addRect(r) }
            ctx.drawLayer { l in
                l.clip(to: picture)
                l.clip(to: boxes)
                l.fill(rows, with: .color(Scanlines.shade))
            }
        }
    }
}
