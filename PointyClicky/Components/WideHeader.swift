// Android: none yet (the wide layout comes to Android through Twin later; docs/ipad/PLAN.md)
import SwiftUI

/// The iPad layouts' one piece of their own: the website's header in spirit
/// (site/static/css/shell.css, `.top` on a wide screen; 7 Dec 2026).
/// The wide wordmark on the left; on the right the three tabs and Setup as the
/// iPhone's tab boxes, square (no curves), each its icon and word side by side;
/// a rule under the row. In place of the iPhone's tab bar; it stays put while the
/// screen under it scrolls. Upright (regular) it tightens to fit: a smaller
/// wordmark, closer boxes, "Add" for "Add games".
struct WideHeader: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout
    @Binding var tab: AppTab
    /// Setup is showing: its gear is the lit tab.
    var inSetup = false
    let openSettings: () -> Void

    /// A tab box's height, as drawn: 26 on its side, 24 upright (the icon is 12).
    private var boxHeight: CGFloat { layout == .wide ? 26 : 24 }
    private static let icon: CGFloat = 12

    var body: some View {
        PixelVStack(spacing: 0) {
            PixelHStack(alignment: .center, spacing: layout == .wide ? Space.panel : Space.header) {
                Button { tab = .home } label: { Logo(wide: true, devicePixels: layout == .wide ? Wide.logoWide : Wide.logoRegular, wordOnly: true) }
                    .buttonStyle(.plain)
                    .accessibilityLabel("PointyClicky, Home")
                Spacer(minLength: 0)
                ForEach(AppTab.allCases) { t in
                    let on = t == tab && !inSetup
                    // Set even when lit: it takes the tab back to its own screen from a page over it.
                    box(active: on) { if !on { Sfx.play(.tap) }; tab = t } label: {
                        TabIcon(tab: t, active: on)
                        PixelText((t == .add && layout == .wide ? "Add games" : t.title).uppercased(), face: .small, color: on ? theme.amber : theme.muted)
                    }
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
                box(active: inSetup, action: openSettings) { PixelIcon("gear", color: inSetup ? theme.amber : theme.dim) }
                    .updatePip(Noticeboard.shared.behind != nil)     // this phone behind the store (docs/NOTICES.md)
                    .accessibilityLabel(SettingsView.title)
            }
            .pad(.horizontal, Space.screen)
            .pad(.vertical, Space.screen)            // the logo's room above and below (the wireframe's; 7 Dec 2026)
            PixelRule()
        }
        // Solid, up under the status bar: the screen scrolls beneath it.
        .background(theme.ink.ignoresSafeArea(edges: .top))
        // As drawn: no status bar over the header (the iPhone keeps its own).
        .statusBarHidden(true)
        .sensoryFeedback(.selection, trigger: tab)
    }

    private func box<L: View>(active: Bool, action: @escaping () -> Void, @ViewBuilder label: () -> L) -> some View {
        Button(action: action) {
            // Room round the label as the iPhone's tab boxes have (7 Dec 2026).
            PixelHStack(spacing: Space.panel) { label() }
                .fixedSize()                     // a word is never cut short
                .padding(.horizontal, px * (layout == .wide ? Space.screen : Wide.cardGap))
                .padding(.vertical, px * (boxHeight - Self.icon) / 2)
                .tabBox(Rectangle(), active: active)
        }
        .buttonStyle(.plain)
    }
}

/// One thing in the iPad's layouts (regular or wide), another in the iPhone's: the
/// switch, read where the environment has it (below `.pixelGrid()`).
struct WideOr<Wide: View, Narrow: View>: View {
    @Environment(\.layout) private var layout
    let wideView: Wide
    let narrow: Narrow
    init(wide: Wide, @ViewBuilder narrow: () -> Narrow) { wideView = wide; self.narrow = narrow() }
    var body: some View { if layout == .compact { narrow } else { wideView } }
}

/// WideHeader over a page, in the wide layouts only: the root's screens and each page pushed
/// over them (RootView).
struct WideHeaderInset: ViewModifier {
    @Binding var tab: AppTab
    /// Setup is showing: its gear is the lit tab.
    var inSetup = false
    let openSettings: () -> Void
    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .top, spacing: 0) {
            WideOr(wide: WideHeader(tab: $tab, inSetup: inSetup, openSettings: openSettings)) { EmptyView() }
        }
    }
}
