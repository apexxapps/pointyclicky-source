// Android: components/PixelTabBar.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UIKit

enum AppTab: String, CaseIterable, Identifiable {
    case home, library, add
    var id: String { rawValue }

    var title: String {
        switch self {
        case .home: return "Home"
        case .library: return "Library"
        case .add: return "Add"
        }
    }
    var icon: String {
        switch self {
        case .home: return "home"
        case .library: return "shelf"
        case .add: return "plus"
        }
    }
}

/// The tray: three bevelled boxes in the SCUMM verb-grid style, the chosen
/// one lit amber, sitting right on the bottom of the screen. The outer two
/// run to the screen's edges and their outside bottom corners follow the
/// glass, concentric at the tray's margin (GlassCorner), drawn as a pixel
/// staircase so it still looks drawn rather than rounded.
struct PixelTabBar: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Binding var selection: AppTab
    /// The home-indicator zone's height; the labels sit above it, the boxes fill it.
    var bottomInset: CGFloat = 0

    var body: some View {
        HStack(spacing: px * Space.gap) {
            ForEach(AppTab.allCases) { tab in
                verb(tab)
            }
        }
        .padding(.horizontal, inset)
        .padding(.top, px * Space.gap)
        .padding(.bottom, inset)
        .background(theme.panel)
        .overlay(alignment: .top) { Rectangle().fill(theme.edgeLight).frame(height: px) }
    }

    /// The glass's corner radius at the bottom-left or bottom-right: on iOS 26 and later UIKit's
    /// own, through its public container-concentric corners (ScreenCorner), which answers for the
    /// window; before that, or until it is known, looked up by the window's size, and square for a
    /// window that isn't the whole screen (Slide Over, a third of Split View on iPadOS 18 to 25).
    /// A square screen (home-button phones), or a square side, gets none: the small stepped corner.
    private func screenRadius(right: Bool) -> CGFloat {
        let corner = ScreenCorner.shared, size = corner.window ?? UIScreen.main.bounds.size
        let r = Self.overridden(size, right: right) ?? corner.radius ?? (corner.wholeScreen ? Self.glassRadius(for: size) : 0)
        return r < ScreenCorner.square ? 0 : r
    }

    /// Screens whose corners aren't all alike: the closed iPhone Duo's cover, square on its hinge
    /// side and round on its outer side (`PixelScale.duoCoverCorner`, beside its size; Simon
    /// spotted the right side should curve, 9 Dec 2026).
    static func overridden(_ size: CGSize, right: Bool) -> CGFloat? {
        let cover = PixelScale.duoCover
        let isCover = (Int(min(size.width, size.height)), Int(max(size.width, size.height))) == (Int(cover.width), Int(cover.height))
        guard isCover else { return nil }
        return right ? PixelScale.duoCoverCorner.outer : PixelScale.duoCoverCorner.hinge
    }

    /// The fallback (iOS 18 to 25): Apple's corner by screen size, in points.
    static func glassRadius(for size: CGSize) -> CGFloat {
        let w = Int(min(size.width, size.height)), h = Int(max(size.width, size.height))
        switch (w, h) {
        case (375, 667), (414, 736), (320, 568): return 0       // home-button iPhones
        case (375, 812): return 39                              // X, XS, 11 Pro
        case (414, 896): return 41.5                            // XR, 11, XS Max, 11 Pro Max
        case (360, 780): return 44                              // 12 mini, 13 mini
        case (390, 844): return 47.33                           // 12, 13, 14
        case (428, 926): return 53.33                           // 12/13 Pro Max, 14 Plus
        case (393, 852), (430, 932): return 55                  // 14 Pro to 16 Plus
        case (402, 874), (440, 956), (420, 912): return 62      // 16 Pro onwards, Air
        default: return 44                                      // an unknown phone
        }
    }
    /// The purple margin round the boxes; the outer corners stay concentric with the glass.
    private var inset: CGFloat { px * Space.header }
    /// The glass's corner moved in by the margin; a home-button phone's square
    /// screen gets the small stepped corner it always had.
    private func glass(right: Bool) -> GlassCorner {
        let r = screenRadius(right: right)
        return r > 0 ? .traced(radius: r, margin: inset) : .circle(radius: px * Space.header)
    }

    private func verb(_ tab: AppTab) -> some View {
        let active = tab == selection
        let corner: VerbShape.Corner = tab == .home ? .bottomLeft : tab == .add ? .bottomRight : .none
        let shape = VerbShape(corner: corner, glass: glass(right: corner == .bottomRight), step: px * Space.tight, notch: px)
        return Button {
            if !active { Sfx.play(.tap); selection = tab }
        } label: {
            VStack(spacing: px * Space.tight) {
                // While games come in, the Library's shelf is a download arrow filling
                // with all of them together (Installs.total; 14 Nov 2026). Never
                // a pulse, and the tab is never switched for you when one lands.
                TabIcon(tab: tab, active: active)
                PixelText(tab.title.uppercased(), face: .small, color: active ? theme.amber : theme.muted)
            }
            .frame(maxWidth: .infinity)
            // The box runs on down into the home-indicator zone so its corner
            // sits the same distance from the bottom as from the side; the
            // label sits in the middle of the whole box.
            .padding(.vertical, px * Space.header + max(0, bottomInset - inset) / 2)
            .tabBox(shape, active: active)
        }
        .sensoryFeedback(.selection, trigger: selection)
    }
}

/// A tab's box: raised when it's the one showing, a light line along its top
/// (the bevel), the dark outline round its shape. The iPhone's tab bar and the
/// wide layout's header (WideHeader, square: no curves) both wear it.
private struct TabBox<S: Shape>: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let shape: S
    let active: Bool
    func body(content: Content) -> some View {
        content
            .background(shape.fill(active ? theme.raised : theme.panel))
            .overlay(alignment: .top) { Rectangle().fill(active ? theme.edgeLight : theme.raised).frame(height: px).padding(.horizontal, px) }
            .overlay(shape.stroke(theme.edgeDark, lineWidth: px))
    }
}

extension View {
    func tabBox<S: Shape>(_ shape: S, active: Bool) -> some View { modifier(TabBox(shape: shape, active: active)) }
}

/// The tab's icon: the Library's fills with games coming in (FillingIcon), the
/// others are their own, amber when showing. Shared by the tab bar and WideHeader.
struct TabIcon: View {
    @Environment(\.theme) private var theme
    let tab: AppTab
    let active: Bool
    var body: some View {
        if tab == .library, let total = Installs.shared.total {
            FillingIcon(fill: total)
                .accessibilityLabel("Library, games coming in, \(Int(total * 100))%")
        } else {
            PixelIcon(tab.icon, color: active ? theme.amber : theme.dim)
        }
    }
}

/// The Library tab while games come in: the download icon used everywhere
/// else, in white, filling amber from the bottom up with everything on its
/// way (14 Nov 2026: the plain icon, nothing more), in whole rows of
/// the icon. Any fill at all shows its first row, as the bar's first block does (Fill.lit).
struct FillingIcon: View {
    @Environment(\.theme) private var theme
    var fill: Double

    /// The icon's drawn rows (12x12, the bottom row empty).
    private static let rows = 11, under = 1

    var body: some View {
        let lit = Fill.lit(of: Self.rows, fill: fill)
        PixelIcon("download", color: theme.white)
            .fillingFromBottom(rows: lit + Self.under) { PixelIcon("download", color: theme.amber) }
    }
}

/// A bottom corner of the glass, moved in by the tray's margin so it is
/// concentric with the screen's own: its outline as line segments in the box's
/// corner, (in from the box's side, up from its bottom). An iPhone's glass is
/// Apple's continuous corner at the table's radius, not a circle: traced against
/// the simulator's display mask (`simctl io screenshot --mask=alpha`, iPhone 17,
/// 27 Nov 2026) the continuous curve sits within 1.2 device pixels of the mask
/// along the whole corner, a circle at the same radius 2.8 off, and the circle
/// ends where the glass is still curving (186 device pixels along the edge, the
/// glass 284). As Android's GlassCorner (the display's real outline), each point
/// moves in by the margin along the curve's inward normal: the continuous corner
/// at the radius less the margin is not the same curve.
struct GlassCorner {
    struct Segment { var a: CGPoint, b: CGPoint }
    let segments: [Segment]

    /// How far in from the box's side the curve is at `up` above its bottom; 0 past the curve.
    func inAt(_ up: CGFloat) -> CGFloat {
        var most: CGFloat = 0
        for s in segments where s.a.y != s.b.y && (s.a.y - up) * (s.b.y - up) <= 0 {
            most = max(most, s.a.x + (up - s.a.y) / (s.b.y - s.a.y) * (s.b.x - s.a.x))
        }
        return most
    }

    /// A quarter circle of `radius`, already concentric (a square screen's small corner).
    static func circle(radius: CGFloat) -> GlassCorner {
        let p = (0...90).map { d -> CGPoint in
            let a = CGFloat(d) * .pi / 180
            return CGPoint(x: radius - radius * cos(a), y: radius - radius * sin(a))
        }
        return GlassCorner(segments: zip(p, p.dropFirst()).map { Segment(a: $0, b: $1) })
    }

    /// The glass's continuous corner at `radius`, each point moved in by
    /// `margin` along the inward normal, then put in the box's corner (the box
    /// sits `margin` in from both edges). Never drawn: only traced for the stair.
    static func traced(radius: CGFloat, margin: CGFloat) -> GlassCorner {
        let side = radius * 4, centre = CGPoint(x: side / 2, y: side / 2)
        var outline: [CGPoint] = []
        Path(roundedRect: CGRect(x: 0, y: 0, width: side, height: side), cornerRadius: radius, style: .continuous).forEach { e in   // the glass, traced: never drawn
            func add(_ q: CGPoint) { if let l = outline.last, hypot(q.x - l.x, q.y - l.y) < 0.01 { return }; outline.append(q) }
            let from = outline.last ?? .zero
            switch e {
            case .move(let to), .line(let to): add(to)
            case .quadCurve(let to, let c):
                for i in 1...32 { let t = CGFloat(i) / 32, u = 1 - t
                    add(CGPoint(x: u * u * from.x + 2 * u * t * c.x + t * t * to.x, y: u * u * from.y + 2 * u * t * c.y + t * t * to.y)) }
            case .curve(let to, let c1, let c2):
                for i in 1...32 { let t = CGFloat(i) / 32, u = 1 - t
                    add(CGPoint(x: u * u * u * from.x + 3 * u * u * t * c1.x + 3 * u * t * t * c2.x + t * t * t * to.x,
                                y: u * u * u * from.y + 3 * u * u * t * c1.y + 3 * u * t * t * c2.y + t * t * t * to.y)) }
            case .closeSubpath: break
            }
        }
        if let f = outline.first, let l = outline.last, hypot(f.x - l.x, f.y - l.y) < 0.01 { outline.removeLast() }
        let n = outline.count
        let local = (0..<n).map { i -> CGPoint in
            let p = outline[i], a = outline[(i + n - 1) % n], b = outline[(i + 1) % n]
            let len = max(hypot(b.x - a.x, b.y - a.y), .ulpOfOne)
            var nx = -(b.y - a.y) / len, ny = (b.x - a.x) / len
            if nx * (centre.x - p.x) + ny * (centre.y - p.y) < 0 { nx = -nx; ny = -ny }
            return CGPoint(x: p.x + nx * margin - margin, y: side - (p.y + ny * margin) - margin)
        }
        // Only the bottom-left corner's own segments: neighbours along the outline, both near it.
        func near(_ q: CGPoint) -> Bool { q.x > -margin * 2 && q.x < side / 2 && q.y > -margin * 2 && q.y < side / 2 }
        return GlassCorner(segments: (0..<n).compactMap { i in
            let a = local[i], b = local[(i + 1) % n]
            return near(a) && near(b) ? Segment(a: a, b: b) : nil
        })
    }
}

/// The screen's corner radius, from UIKit's public API (iOS 26: `UICornerConfiguration`'s
/// container-concentric radius, resolved by `effectiveRadius(corner:)` for a view filling the
/// window, which is the display's own corner). Never the private `_displayCornerRadius` (taken
/// out 4 Nov 2026: an App Review risk). Nil before iOS 26 or before the probe has a window: the
/// tab bar then uses its size table (PixelTabBar.glassRadius).
@MainActor @Observable final class ScreenCorner {
    static let shared = ScreenCorner()
    var radius: CGFloat?
    /// The window's size, and whether it fills its screen (on any iOS: the fallback's question).
    var window: CGSize?
    var wholeScreen = true
    /// Under this many points a corner counts as square (the closed Duo's ~5 pt): the small stepped corner.
    static let square: CGFloat = 12
}

/// Fills the window (RootView's background, outside the safe area) and tells ScreenCorner the
/// window's size, whether it fills the screen, and the radius UIKit resolves for a view
/// concentric with the screen.
struct ScreenCornerProbe: UIViewRepresentable {
    func makeUIView(context: Context) -> ProbeView { ProbeView() }
    func updateUIView(_ view: ProbeView, context: Context) {}

    final class ProbeView: UIView {
        override func didMoveToWindow() { super.didMoveToWindow(); setNeedsLayout() }
        override func layoutSubviews() {
            super.layoutSubviews()
            if let window, window.bounds.width > 0 {
                let w = window.bounds.size, s = window.windowScene?.screen.bounds.size ?? w
                let whole = Set([w.width, w.height]) == Set([s.width, s.height])
                if ScreenCorner.shared.window != w { ScreenCorner.shared.window = w }
                if ScreenCorner.shared.wholeScreen != whole { ScreenCorner.shared.wholeScreen = whole }
            }
            guard #available(iOS 26.0, *), window != nil, bounds.width > 0 else { return }
            cornerConfiguration = .uniformCorners(radius: .containerConcentric())
            let r = effectiveRadius(corner: .bottomLeft)
            if ScreenCorner.shared.radius != r {
                ScreenCorner.shared.radius = r
                AppLog.note("glass: the screen's corner %.2f pt (UIKit, concentric); the table's %.2f", r,
                      PixelTabBar.glassRadius(for: UIScreen.main.bounds.size))
            }
        }
    }
}

/// A verb box: notched corners like the verb grid, except one bottom corner
/// may instead follow the glass (GlassCorner), stepped onto the pixel grid.
struct VerbShape: Shape {
    enum Corner { case none, bottomLeft, bottomRight }
    var corner: Corner
    var glass: GlassCorner
    var step: CGFloat
    var notch: CGFloat

    func path(in r: CGRect) -> Path {
        var p = Path()
        let n = notch
        // Start top-left, go clockwise.
        p.move(to: CGPoint(x: r.minX + n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.maxX, y: r.minY + n))
        if corner == .bottomRight {
            for q in stair(in: r).reversed() { p.addLine(to: CGPoint(x: r.maxX - q.x, y: r.maxY - q.y)) }
        } else {
            p.addLine(to: CGPoint(x: r.maxX, y: r.maxY - n))
            p.addLine(to: CGPoint(x: r.maxX - n, y: r.maxY - n))
            p.addLine(to: CGPoint(x: r.maxX - n, y: r.maxY))
        }
        if corner == .bottomLeft {
            for q in stair(in: r) { p.addLine(to: CGPoint(x: r.minX + q.x, y: r.maxY - q.y)) }
        } else {
            p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY))
            p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY - n))
            p.addLine(to: CGPoint(x: r.minX, y: r.maxY - n))
        }
        p.addLine(to: CGPoint(x: r.minX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.minY + n))
        p.closeSubpath()
        return p
    }

    /// The glass's curve as axis-aligned steps of `step`, as (in from the side,
    /// up from the bottom), from where it leaves the bottom to where it meets the
    /// side: each row of the stair one step tall, its edge where the curve is at
    /// the row's middle, snapped to whole steps from the box's own corner, so the
    /// stair is whole steps and meets both straight sides squarely whatever the
    /// box's width (snapped from the screen's origin, a box whose width isn't a
    /// whole number of steps began its stair with a jog: the Add box, a third of
    /// a pixel out on an iPhone 17; half a step out past its side on a Pixel 10a,
    /// 27 Nov 2026). Android's `stair` is the same walk.
    private func stair(in r: CGRect) -> [CGPoint] {
        let widest = ((r.width / 2) / step).rounded(.down) * step
        let rows = max(0, Int(((r.height - notch - step) / step).rounded(.down)))   // stops short of the top notch
        var edges: [CGFloat] = []
        for k in 0..<rows {
            let x = min(widest, (glass.inAt((CGFloat(k) + 0.5) * step) / step).rounded() * step)
            if x <= 0 { break }
            edges.append(x)
        }
        guard let first = edges.first else { return [.zero] }
        var p = [CGPoint(x: first, y: 0)]
        for (k, x) in edges.enumerated() {
            let up = CGFloat(k + 1) * step
            p.append(CGPoint(x: x, y: up))
            p.append(CGPoint(x: k + 1 < edges.count ? edges[k + 1] : 0, y: up))
        }
        // A row as wide as the one below is no step: drop the corners it would leave mid-line.
        var d: [CGPoint] = []
        for q in p where !d.contains(q) { d.append(q) }
        return d.indices.filter { i in
            guard i > 0, i < d.count - 1 else { return true }
            let a = d[i - 1], q = d[i], b = d[i + 1]
            return !((a.x == q.x && q.x == b.x) || (a.y == q.y && q.y == b.y))
        }.map { d[$0] }
    }
}
