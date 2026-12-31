// Android: design/Grid.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

// MARK: - The grid, as the only way to lay things out
//
// Screens never see the pixel. They pad, space and size through the few
// words below, every one of which lands on a whole UI pixel, and the UX lint
// (tools/uxlint.sh, a build phase) fails the build if a screen reaches past
// them: no `px`, no bare numbers in a padding, no system fonts or shapes.
// Only Design/ and Components/ may touch the pixel; if a screen needs a new
// distance or a new shape, it is added here first, with a name.

/// Padding in named spaces. `.pad(.panel)`, `.pad(.horizontal, .screen)`.
struct PixelPadding: ViewModifier {
    @Environment(\.px) private var px
    let edges: Edge.Set
    let space: CGFloat
    func body(content: Content) -> some View { content.padding(edges, px * space) }
}

/// A frame in whole UI pixels, for art-sized things: a 56-wide cover, a
/// 32×20 thumbnail, a 180-wide dialog.
struct PixelFrame: ViewModifier {
    @Environment(\.px) private var px
    var width: CGFloat?
    var height: CGFloat?
    var maxWidth: CGFloat?
    var maxHeight: CGFloat?
    var alignment: Alignment = .center
    func body(content: Content) -> some View {
        content
            .frame(width: width.map { $0 * px }, height: height.map { $0 * px }, alignment: alignment)
            .frame(maxWidth: maxWidth.map { $0 * px }, maxHeight: maxHeight.map { $0 * px }, alignment: alignment)
    }
}

extension View {
    func pad(_ space: CGFloat) -> some View { modifier(PixelPadding(edges: .all, space: space)) }
    func pad(_ edges: Edge.Set, _ space: CGFloat) -> some View { modifier(PixelPadding(edges: edges, space: space)) }
    /// Size in whole UI pixels.
    func pixels(width: CGFloat? = nil, height: CGFloat? = nil, maxWidth: CGFloat? = nil, maxHeight: CGFloat? = nil,
                alignment: Alignment = .center) -> some View {
        modifier(PixelFrame(width: width, height: height, maxWidth: maxWidth, maxHeight: maxHeight, alignment: alignment))
    }
}

/// VStack with its spacing in named spaces.
struct PixelVStack<Content: View>: View {
    @Environment(\.px) private var px
    var alignment: HorizontalAlignment = .center
    var spacing: CGFloat = Space.gap
    @ViewBuilder var content: Content
    init(alignment: HorizontalAlignment = .center, spacing: CGFloat = Space.gap, @ViewBuilder content: () -> Content) {
        self.alignment = alignment; self.spacing = spacing; self.content = content()
    }
    var body: some View { VStack(alignment: alignment, spacing: px * spacing) { content } }
}

/// HStack with its spacing in named spaces.
struct PixelHStack<Content: View>: View {
    @Environment(\.px) private var px
    var alignment: VerticalAlignment = .center
    var spacing: CGFloat = Space.gap
    @ViewBuilder var content: Content
    init(alignment: VerticalAlignment = .center, spacing: CGFloat = Space.gap, @ViewBuilder content: () -> Content) {
        self.alignment = alignment; self.spacing = spacing; self.content = content()
    }
    var body: some View { HStack(alignment: alignment, spacing: px * spacing) { content } }
}

/// A row that wraps: each item keeps its own width (a badge never breaks mid-word, as Grim's
/// EXPERIMENTAL did beside its play time and Voice, 23 Dec 2026), and what doesn't fit moves to
/// the next line, never past the edge.
struct PixelFlowRow: SwiftUI.Layout {
    var spacing: CGFloat
    func sizeThatFits(proposal: ProposedViewSize, subviews: LayoutSubviews, cache: inout ()) -> CGSize {
        rows(proposal.width ?? .infinity, subviews).size
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: LayoutSubviews, cache: inout ()) {
        for (i, p) in rows(bounds.width, subviews).points.enumerated() {
            subviews[i].place(at: CGPoint(x: bounds.minX + p.x, y: bounds.minY + p.y), proposal: .unspecified)
        }
    }
    private func rows(_ width: CGFloat, _ subviews: LayoutSubviews) -> (points: [CGPoint], size: CGSize) {
        var points: [CGPoint] = [], x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        for v in subviews {
            let s = v.sizeThatFits(.unspecified)
            if x > 0, x + s.width > width { x = 0; y += line + spacing; line = 0 }
            points.append(CGPoint(x: x, y: y))
            x += s.width + spacing; line = max(line, s.height); widest = max(widest, x - spacing)
        }
        return (points, CGSize(width: widest, height: y + line))
    }
}

/// A spacer that never collapses below a named space.
struct PixelSpacer: View {
    @Environment(\.px) private var px
    var min: CGFloat = Space.gap
    init(_ min: CGFloat = Space.gap) { self.min = min }
    var body: some View { Spacer(minLength: px * min) }
}

/// A one-pixel line, full width, in a theme colour.
struct PixelRule: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var color: Color? = nil
    init(_ color: Color? = nil) { self.color = color }
    var body: some View { Rectangle().fill(color ?? theme.edgeLight).frame(height: px) }
}

/// A grid of cards: a fixed count across, or as many as fit a minimum width.
struct PixelColumns<Content: View>: View {
    @Environment(\.px) private var px
    enum Fit { case count(Int), adaptive(minimum: CGFloat) }
    let fit: Fit
    var spacing: CGFloat = Space.header
    var rowSpacing: CGFloat = Space.panel
    @ViewBuilder var content: Content
    init(count: Int, spacing: CGFloat = Space.header, rowSpacing: CGFloat = Space.panel, @ViewBuilder content: () -> Content) {
        fit = .count(count); self.spacing = spacing; self.rowSpacing = rowSpacing; self.content = content()
    }
    init(minimum: CGFloat, spacing: CGFloat = Space.header, rowSpacing: CGFloat = Space.panel, @ViewBuilder content: () -> Content) {
        fit = .adaptive(minimum: minimum); self.spacing = spacing; self.rowSpacing = rowSpacing; self.content = content()
    }
    var body: some View {
        let columns: [GridItem]
        switch fit {
        case .count(let n): columns = Array(repeating: GridItem(.flexible(), spacing: px * spacing, alignment: .top), count: n)
        case .adaptive(let minimum): columns = [GridItem(.adaptive(minimum: minimum * px), spacing: px * spacing, alignment: .top)]
        }
        return LazyVGrid(columns: columns, alignment: .leading, spacing: px * rowSpacing) { content }
    }
}

/// The glow under the game's picture in play: the lit screen in a dark room.
/// The one soft thing in the app, and the only place a shadow blurs.
/// On the game's surface alone, never on anything drawn over it: the game is a UIKit view, so a
/// shadow of its lines and vignette would land on the picture too and darken it (×0.67, not ×0.79).
struct PixelGlow: ViewModifier {
    @Environment(\.px) private var px
    func body(content: Content) -> some View { content.shadow(color: .black.opacity(0.7), radius: px * 6) }
}

/// In play, a corner button sits centred in the dead space beside the
/// picture, never hugging the screen's edge. `gutter` is that space's width.
struct GutterInset: ViewModifier {
    @Environment(\.px) private var px
    let edge: Edge.Set
    let gutter: CGFloat
    func body(content: Content) -> some View {
        content.padding(edge, max(px * Space.tight, (gutter - px * Wide.playKey) / 2))
    }
}

/// Sets the UI pixel for everything beneath: the VGA game's zoom on this
/// screen. The shelf and the play screen both start here, so it is the same
/// number on both, and the UI's scanlines are drawn here, once over each (UIScanlines).
/// Measured from the window, safe areas included. `play`: the play screen's, where a phone is
/// always `compact` (a phone on its side is as wide as the regular or wide layout, and every
/// shared component over a game must draw its phone form there); a big screen's play as its width says.
struct PixelGrid: ViewModifier {
    @Environment(\.displayScale) private var displayScale
    @State private var window = UIScreen.main.bounds.size
    /// The window's safe area (the Dynamic Island, the home bar, rounded corners), for the
    /// Overlay law, which keeps every box clear of it wherever the view under it ignores it (play).
    @State private var insets = EdgeInsets()
    var play = false
    func body(content: Content) -> some View {
        content
            .environment(\.px, PixelScale.forScreen(window, displayScale: displayScale))
            .environment(\.layout, play && !PixelScale.isBig(window) ? .compact
                         : Layout(width: window.width / PixelScale.forScreen(window, displayScale: displayScale)))
            .environment(\.bigScreen, PixelScale.isBig(window))
            .environment(\.screen, ScreenEdges(size: window, insets: insets))
            .onGeometryChange(for: ScreenEdges.self) { g in
                ScreenEdges(size: CGSize(width: g.size.width + g.safeAreaInsets.leading + g.safeAreaInsets.trailing,
                                         height: g.size.height + g.safeAreaInsets.top + g.safeAreaInsets.bottom),
                            insets: g.safeAreaInsets)
            } action: { now in
                if now.size.width > 0, now.size.height > 0 { window = now.size; insets = now.insets }
            }
            .uiScanlineLayer(px: PixelScale.forScreen(window, displayScale: displayScale), insets: insets)
    }
}

/// The corner buttons a step in from the picture's top and bottom where the picture doesn't reach
/// them (stepped down beside its buttons: PixelScale.besideButtons, the closed Duo's cover, whose
/// camera sat close to Menu when they stood level: 22 Dec 2026); on an iPhone, whose game
/// fills the height, nothing. `inset` is the picture's distance from the window's top, in points.
/// There it pads them by the picture's inset less their own `Space.hud`, plus a step in (PlayRules.cornerIn).
struct BesidePicture: ViewModifier {
    @Environment(\.px) private var px
    let inset: CGFloat
    func body(content: Content) -> some View {
        content.padding(.vertical, inset > px * Space.hud ? inset - px * Space.hud + px * PlayRules.cornerIn : 0)
    }
}

extension View {
    func pixelGlow() -> some View { modifier(PixelGlow()) }
    func besidePicture(_ inset: CGFloat) -> some View { modifier(BesidePicture(inset: inset)) }
    func gutterInset(_ edge: Edge.Set, _ gutter: CGFloat) -> some View { modifier(GutterInset(edge: edge, gutter: gutter)) }
    func pixelGrid(play: Bool = false) -> some View { modifier(PixelGrid(play: play)) }
    /// A transparent view that still takes touches.
    func touchable() -> some View { contentShape(Rectangle()) }
    /// A row that's a button (Setup's About rows, a link line with a chevron): the whole row is
    /// the touch, the room its Spacer leaves too, and it stands at least 44 points tall
    /// (`TapArea.least`), its contents centred in that height. Every tappable row wears it
    /// (STYLE.md, "Rows you tap").
    func tapRow() -> some View {
        frame(maxWidth: .infinity, minHeight: TapArea.least, alignment: .leading).contentShape(Rectangle())
    }
}
