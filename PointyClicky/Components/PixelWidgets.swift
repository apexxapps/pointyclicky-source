// Android: components/PixelWidgets.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Segmented progress bar, the kind you watched fill while a floppy loaded.
struct PixelProgressBar: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var progress: Double            // 0...1
    var color: Color? = nil
    var height: CGFloat = 6         // in pixels

    /// One block of the bar is this wide, with a one-pixel gap.
    private static let block: CGFloat = 3

    var body: some View {
        // The bar is a whole number of blocks: whatever width it's given, the
        // track and its border shrink to the last whole block (left-aligned, flush
        // with the text above), so a full bar always ends on a full block, never a gap.
        GeometryReader { geo in
            let segment = px * Self.block
            let gap = px
            let border = px                 // one pixel, each side
            let count = max(1, Int((geo.size.width - 2 * border + gap) / (segment + gap)))
            // Anything started shows its first block (Fill.lit).
            let lit = Fill.lit(of: count, fill: progress)
            HStack(spacing: gap) {
                ForEach(0..<count, id: \.self) { i in
                    Rectangle()
                        .fill(i < lit ? (color ?? theme.cyan) : theme.edgeDark)
                        .frame(width: segment)
                }
            }
            .frame(height: height * px)
            .padding(px)
            .background(theme.edgeDark)
            .overlay(NotchedRect(notch: px).stroke(theme.edgeLight, lineWidth: px).padding(px / 2))
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(height: (height + 2) * px)
    }
}

/// The one CONTINUE / PLAY button (Home and a game's page): big, full width,
/// with the caret blinking on the button in its ink (12 Nov 2026).
struct ContinueButton: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    /// Starts the game: from the save Continue loads (Library.continueSave), or fresh (nil).
    let play: (Game, Int?) -> Void
    var body: some View {
        // While the game is coming in (a first install, or an upgrade over the copy
        // you have), there's nothing to play: the button is the download's bar, so a
        // game is never started from files about to be replaced (13 Nov 2026).
        if Installs.shared.stage[game.id] != nil {
            InstallBar(game: game)
        } else {
            button
        }
    }

    private var button: some View {
        let save = library.continueSave(for: game)
        return PixelButton(save != nil ? "CONTINUE" : "PLAY", trailing: "chevron-right", style: .primary, fullWidth: true, big: true) { play(game, save?.slot) }
            .overlay(alignment: .leading) {
                BlinkCursor(color: theme.ink).pad(.leading, Space.header).allowsHitTesting(false)
            }
    }
}

/// A game coming in: the amber bar and its one caption (Installs.Stage.caption),
/// wherever an install shows (ContinueButton, a game's page, Home's rows, the
/// welcome card). The caption quotes the download's own size, by the route it
/// comes from (Game.downloadBytes), or none. Nothing while the game isn't on its way.
struct InstallBar: View {
    @Environment(\.theme) private var theme
    let game: Game
    /// The first tap on the × asks; a second within a few seconds stops it.
    @State private var asking = false
    var body: some View {
        if let stage = Installs.shared.stage[game.id] {
            let bytes = Installer.expecting(game.id).flatMap { game.downloadBytes(route: $0.route) }
            let stopping = Installs.shared.stopping.contains(game.id)
            PixelVStack(spacing: Space.tight) {
                PixelHStack(alignment: .center, spacing: Space.gap) {
                    PixelProgressBar(progress: stage.bar, color: stopping ? theme.dim : theme.amber)
                    if !stopping { stop }
                }
                PixelText(stopping ? "Stopping…" : stage.caption(size: bytes.map(Format.bytes)), face: .small, color: theme.muted)
            }
        }
    }

    /// Every download bar can stop its download (14 Nov 2026): a ×, then
    /// STOP? to be sure (a big game is a long wait to lose by a slip).
    @ViewBuilder private var stop: some View {
        Button {
            if asking { Installs.shared.stop(game.id); asking = false }
            else {
                asking = true
                Task { try? await Task.sleep(for: .seconds(3)); asking = false }
            }
        } label: {
            if asking {
                PixelText("STOP?", face: .small, color: theme.amber)
            } else {
                PixelIcon("close", color: theme.muted)
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(asking ? "Tap again to stop downloading \(game.shortTitle)" : "Stop downloading \(game.shortTitle)")
    }
}

/// A size under its button: small, muted, centred (a size isn't a feature, so
/// not a badge; beside the big capitals it would wrap the button). Only a size
/// we've measured (Game.downloadBytes, a file's own bytes); nothing without one.
/// The game page's download buttons and the tick-lists' Install draw it.
struct SizeLine: View {
    @Environment(\.theme) private var theme
    enum Words {
        /// "12.4 MB to download"
        case download
        /// "1.1 GB to install": files already here, going in
        case install
        /// "From your GOG library · 5.47 GB": where it comes from (13 Nov 2026)
        case from(String)
    }
    let bytes: Int64?
    var words: Words = .download

    var body: some View {
        if let bytes {
            PixelText(text(Format.bytes(bytes)), face: .small, color: theme.muted).frame(maxWidth: .infinity)
        }
    }

    private func text(_ size: String) -> String {
        switch words {
        case .download: "\(size) to download"
        case .install: "\(size) to install"
        case .from(let lead): "\(lead) · \(size)"
        }
    }
}

/// A blinking block cursor, like a prompt waiting for you.
struct BlinkCursor: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var color: Color? = nil
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var on = true
    /// Steady with Reduce Motion, and in a store shot (Shot), so every take shows it lit.
    private var still: Bool {
        #if DEBUG
        if Shot.name != nil { return true }
        #endif
        return reduceMotion
    }

    /// The caret: four wide, a line of text tall.
    private static let size = CGSize(width: 4, height: 7)

    var body: some View {
        Rectangle()
            .fill(color ?? theme.amber)
            .frame(width: px * Self.size.width, height: px * Self.size.height)
            .opacity(on ? 1 : 0)
            .accessibilityHidden(true)
            .task {
                while !Task.isCancelled && !still {
                    try? await Task.sleep(for: .milliseconds(530))
                    on.toggle()
                }
            }
    }
}

/// "READY TO PLAY!": the moment an install lands on a game's page (/// 12 Nov 2026). No screen, no dialog, no confetti: one line in the display
/// caps over the big button, flashing like a 1990s score banner, with the
/// success blip and a light tap. It flashes in stepped beats, holds, then
/// goes (`done`). Reduce Motion: no flashing, just the hold.
struct ReadyToPlay: View {
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var still
    let done: () -> Void
    @State private var lit = true
    @State private var tapped = false

    /// Six beats of the flash (on, off, …), then the hold.
    private static let beat = Duration.milliseconds(130)
    private static let beats = 6
    private static let hold = Duration.milliseconds(2600)

    var body: some View {
        PixelHStack(spacing: Space.gap) {
            QualityMark(best: false)
            PixelText("READY TO PLAY!", face: .display, color: theme.amber)
        }
        .pixelShadow(depth: 1)
        .opacity(lit ? 1 : 0)
        .frame(maxWidth: .infinity, alignment: .center)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Ready to play")
        .sensoryFeedback(.impact(weight: .light), trigger: tapped)
        .task {
            Sfx.play(.download)
            tapped = true
            if !still {
                for _ in 0..<Self.beats {
                    try? await Task.sleep(for: Self.beat)
                    lit.toggle()
                }
                lit = true
            }
            try? await Task.sleep(for: Self.hold)
            if !Task.isCancelled { done() }
        }
    }
}

/// Small coloured label: INSTALLED, FREE, 3.2 MB...
struct PixelBadge: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let text: String
    var color: Color? = nil
    var ink: Color? = nil

    var body: some View {
        PixelText(text.uppercased(), face: .small, color: ink ?? theme.ink)
            .padding(.horizontal, px * Space.tight)
            .padding(.vertical, px)
            .background(NotchedRect(notch: px).fill(color ?? theme.cyan))
    }
}

/// EXPERIMENTAL: a game that runs but not yet the way the list's games do
/// (the game list's `experimental: true`; Grim Fandango). On its box and its
/// page. Raised, in red ink: a warning, not an error.
struct ExperimentalBadge: View {
    @Environment(\.theme) private var theme

    var body: some View {
        PixelBadge(text: "Experimental", color: theme.raised, ink: theme.red)
    }
}

/// Section title with a dotted leader line, in the style of a 90s menu.
struct SectionHeader: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let title: String
    var action: (() -> Void)? = nil
    var actionTitle = "See all"

    var body: some View {
        HStack(alignment: .bottom, spacing: px * Space.gap) {
            // The title takes its width first; the leader fills what's left. A title wider than
            // its row wraps (Setup's "Game language" on an iPhone 17): held to one
            // line it widened the whole page past the screen's edges (Twin, 28 Nov 2026).
            PixelText(title.uppercased(), face: .display, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
                .layoutPriority(1)
            DottedLeader().frame(height: px).padding(.bottom, px)
            if let action {
                Button(action: { Sfx.play(.tap); action() }) {
                    PixelText(actionTitle, color: theme.cyan)
                }
            }
        }
    }
}

struct DottedLeader: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    /// A dot every two pixels.
    private static let pitch: CGFloat = 2

    var body: some View {
        GeometryReader { geo in
            let n = Int(geo.size.width / (px * Self.pitch))
            HStack(spacing: px) {
                ForEach(0..<max(n, 0), id: \.self) { _ in
                    Rectangle().fill(theme.dim).frame(width: px, height: px)
                }
            }
        }
    }
}

/// A message that slides in then away: on the shelf from the bottom, in a
/// game from the top. The icon says how it went.
struct PixelToast: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let message: String
    var icon: String = "check"
    var color: Color? = nil

    var body: some View {
        HStack(spacing: px * Space.gap) {
            PixelIcon(icon, color: color ?? theme.amber)
            PixelText(message, color: theme.cream)
        }
        .padding(.horizontal, px * Space.panel)
        .padding(.vertical, px * Space.header)
        .pixelPanel(fill: theme.raised)
        .pixelShadow()
    }
}

/// Folder tabs on a rule, like a card index: small caps, the open one a
/// panel bevelled on top and joined to the page below, the others recessed
/// behind it. For splitting one pane or one dialog into two or three views;
/// the tray is the only other tab row.
struct PixelTabs<T: Hashable>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let items: [(T, String)]
    @Binding var selection: T
    var fill: Color? = nil          // the open tab's colour: the page's panel, or a dialog's raised
    /// The tab that wears the small gold star after its word (GoldStar):
    /// Library's PERFECTION once earned (13 Nov 2026).
    var star: T? = nil

    var body: some View {
        let open = fill ?? theme.panel
        HStack(alignment: .bottom, spacing: px) {
            ForEach(items, id: \.0) { item in
                let on = item.0 == selection
                Button {
                    if !on { Sfx.play(.tap); selection = item.0 }
                } label: {
                    HStack(spacing: px * Space.tight) {
                        PixelText(item.1.uppercased(), face: .small, color: on ? theme.cream : theme.muted)
                        if star == item.0 { GoldStar(size: .small) }
                    }
                        .padding(.horizontal, px * Space.header)
                        .padding(.top, px * Space.row)
                        .padding(.bottom, on ? px * Space.row + px : px * Space.row)
                        .background(TabShape(notch: px).fill(on ? open : theme.edgeDark))
                        .overlay(TabShape(notch: px).stroke(on ? theme.edgeLight : theme.raised, lineWidth: px).padding(px / 2))
                }
                .buttonStyle(.plain)
            }
            Spacer(minLength: 0)
        }
        // The rule the tabs stand on; the open tab runs a pixel over it.
        .background(alignment: .bottom) { Rectangle().fill(theme.edgeLight).frame(height: px) }
        .sensoryFeedback(.selection, trigger: selection)
    }
}

/// A row of small filters over a list (Add › All games: All · Free · Your GOG;
/// 4 Dec 2026). Lighter than the tabs above it, so it reads as a way of
/// looking at the same list, not another page: each word in a notched box, the
/// picked one raised with a light edge, the others muted on the dark edge colour.
struct PixelFilter<T: Hashable>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let items: [(T, String)]
    @Binding var selection: T

    var body: some View {
        HStack(spacing: px * Space.gap) {
            ForEach(items, id: \.0) { item in
                let on = item.0 == selection
                Button {
                    if !on { Sfx.play(.tap); selection = item.0 }
                } label: {
                    FilterBox(word: item.1, on: on)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
            Spacer(minLength: 0)
        }
        .sensoryFeedback(.selection, trigger: selection)
    }
}

/// One word in a notched box: the filters' (PixelFilter) and the steps' two ends
/// (PixelSteps). On: raised, with a light edge; off: muted on the dark edge colour.
private struct FilterBox: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let word: String
    let on: Bool

    var body: some View {
        PixelText(word.uppercased(), face: .small, color: on ? theme.cream : theme.muted)
            .padding(.horizontal, px * Space.header)
            .padding(.vertical, px * Space.row)
            .background(NotchedRect(notch: px).fill(on ? theme.raised : theme.edgeDark))
            .overlay(NotchedRect(notch: px).stroke(on ? theme.edgeLight : theme.raised, lineWidth: px).padding(px / 2))
    }
}

/// A setting in steps between two words (Behind the game: Black ▮▮▮ Glow; Simon,
/// 6 Dec 2026): the words are the two ends, the cells between them the steps,
/// lit up to the pick. A tap picks; the ends are the filters' boxes (FilterBox), no slider.
struct PixelSteps: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let low: String
    let high: String
    let steps: Int                 // the top of the range: low is 0, high is `steps`
    @Binding var level: Int

    var body: some View {
        HStack(spacing: px * Space.gap) {
            end(low, at: 0)
            ForEach(1..<steps, id: \.self) { i in
                Button { pick(i) } label: {
                    NotchedRect(notch: px).fill(i <= level ? theme.amber : theme.edgeDark)
                        .overlay(NotchedRect(notch: px).stroke(i <= level ? theme.edgeLight : theme.raised, lineWidth: px).padding(px / 2))
                        .frame(width: px * Space.screen * 2)
                        .frame(maxHeight: .infinity)
                }
                .buttonStyle(.plain)
            }
            end(high, at: steps)
            Spacer(minLength: 0)
        }
        .fixedSize(horizontal: false, vertical: true)
        .sensoryFeedback(.selection, trigger: level)
        .accessibilityElement(children: .ignore)
        .accessibilityValue(level == 0 ? low : level == steps ? high : "\(level) of \(steps)")
        .accessibilityAdjustableAction { d in
            switch d {
            case .increment: pick(min(steps, level + 1))
            case .decrement: pick(max(0, level - 1))
            @unknown default: break
            }
        }
    }

    private func end(_ word: String, at value: Int) -> some View {
        Button { pick(value) } label: { FilterBox(word: word, on: level == value) }
            .buttonStyle(.plain)
    }

    private func pick(_ value: Int) {
        guard value != level else { return }
        Sfx.play(.tap); level = value
    }
}

/// A tab: notched at the top two corners, square and open at the bottom.
struct TabShape: Shape {
    var notch: CGFloat
    func path(in r: CGRect) -> Path {
        let n = notch
        var p = Path()
        p.move(to: CGPoint(x: r.minX, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.maxX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
        p.closeSubpath()
        return p
    }
}

/// The name of a pane, top left, in the display caps. One per screen.
struct ScreenTitle: View {
    @Environment(\.theme) private var theme
    let title: String
    init(_ title: String) { self.title = title }
    var body: some View { PixelText(title.uppercased(), face: .display, color: theme.cream) }
}

/// A word on the game's picture: small cream type on dark glass, the one
/// way text ever sits over the art.
struct GlassLabel: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        PixelText(text, face: .small, color: theme.cream)
            .padding(.horizontal, px * Space.tight).padding(.vertical, px)
            .background(Color.black.opacity(0.5))
    }
}

/// The dimmed backdrop every dialog sits on. A tap outside dismisses when
/// the dialog can be walked away from.
///
/// A box never goes past the screen, and never near its top or bottom
/// (15 Nov 2026, a cast-iron rule for every overlaid box): it keeps a
/// wide margin above and below. A dialog too tall for what's left scrolls its
/// content inside that space, its buttons fixed below (PixelDialog's footer).
struct Overlay<Content: View>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var dismiss: (() -> Void)? = nil
    @ViewBuilder var content: Content
    var body: some View {
        ZStack {
            theme.ink.opacity(0.7).ignoresSafeArea()
                .onTapGesture { dismiss?() }
            content
            .safeAreaPadding()
            .padding(.horizontal, px * Space.screen)
            .padding(.vertical, px * Space.dialogMargin)
        }
        .transition(.opacity)
    }
}

/// A yes/no: the question in the tab, one line on what it means, Keep on
/// the left and the deed, in red, on the right.
struct ConfirmDialog: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let title: String
    let message: String
    var keep = "Keep it"
    let deed: String
    var icon: String? = nil
    /// Anything the choice needs between the message and the buttons (a tickbox).
    var extra: AnyView? = nil
    let cancel: () -> Void
    let confirm: () -> Void

    var body: some View {
        Overlay(dismiss: cancel) {
            PixelDialog(title: title, footer: AnyView(
                HStack(spacing: px * Space.gap) {
                    PixelButton(keep, style: .secondary, fullWidth: true, action: cancel)
                    PixelButton(deed, icon: icon, style: .danger, fullWidth: true, action: confirm)
                })) {
                VStack(alignment: .leading, spacing: px * Space.header) {
                    PixelText(message, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                    if let extra { extra }
                }
            }
        }
    }
}

/// The app's own scroll bar, in place of iOS's (15 Nov 2026): a pixel
/// track down the right edge with the accent for where you are, there for as
/// long as there's more than fits (never fading away), so it always says
/// there's more below.
struct PixelScrollBar: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    private struct Geo: Equatable { var offset: CGFloat = 0; var content: CGFloat = 0; var visible: CGFloat = 0 }
    @State private var geo = Geo()

    func body(content: Content) -> some View {
        content
            .scrollIndicators(.hidden)
            .onScrollGeometryChange(for: Geo.self) { s in
                Geo(offset: s.contentOffset.y + s.contentInsets.top, content: s.contentSize.height, visible: s.containerSize.height)
            } action: { _, now in geo = now }
            .overlay(alignment: .trailing) {
                if geo.content > geo.visible + 1 { bar }
            }
    }

    private var bar: some View {
        GeometryReader { box in
            let track = box.size.height
            let thumb = max(px * Space.screen, (track * geo.visible / geo.content / px).rounded() * px)
            let along = min(max(geo.offset / (geo.content - geo.visible), 0), 1)
            let y = ((track - thumb) * along / px).rounded() * px      // on the pixel grid
            ZStack(alignment: .top) {
                Rectangle().fill(theme.edgeDark)
                Rectangle().fill(theme.amber).frame(height: thumb).offset(y: y)
            }
        }
        .frame(width: px * Space.tight)
        .padding(.vertical, px * Space.gap)
        .padding(.trailing, px * Space.line)
        .allowsHitTesting(false)
    }
}

extension View {
    /// A vertical ScrollView's bar, the app's own (PixelScrollBar).
    func pixelScrollBar() -> some View { modifier(PixelScrollBar()) }
}

/// Classic dialogue-box style frame with a title tab.
struct PixelDialog<Content: View>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let title: String
    /// Every dialog is this wide (the screen less its margins, if narrower); the hint screen is wider.
    var width: CGFloat = Space.dialog
    /// A short note at the right of the title bar, always in view (the hint screen's free count).
    var note: String? = nil
    /// A mark before the note (the hint screen's gold ticket, its pass held).
    var mark: AnyView? = nil
    /// A small action after the note, in the bar (the hint screen's "Unlock hints").
    var action: (label: String, run: () -> Void)? = nil
    /// The buttons (Done, Keep / the deed): always in view below the content,
    /// which scrolls on its own when the screen is short (15 Nov 2026).
    var footer: AnyView? = nil
    @ViewBuilder var content: Content
    /// The content's own height (nil until it has been laid out once), and the room it was given.
    @State private var contentHeight: CGFloat?
    @State private var visibleHeight: CGFloat = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            PixelHStack(alignment: .center) {
                PixelText(title.uppercased(), face: .display, color: theme.ink)
                Spacer(minLength: 0)
                if let mark { mark }
                if let note { PixelText(note, face: .small, color: theme.ink) }
                if let action {
                    Button(action: action.run) {
                        PixelText(action.label, face: .small, color: theme.ink)
                            .padding(.horizontal, px * Space.tight)
                            .padding(.vertical, px * Space.line)
                            .pixelPanel(fill: theme.cream)
                    }
                    .buttonStyle(.plain)
                }
            }
                .padding(.horizontal, px * Space.header)
                .padding(.vertical, px * Space.row)
                .frame(maxWidth: .infinity, alignment: .leading)
                // A bare Color background spills into safe-area insets; keep it to the bar.
                .background(theme.amber, ignoresSafeAreaEdges: [])
            // The content at its own height while there's room, scrolling in the room there is when
            // there isn't (measured, not ViewThatFits: on a phone whose pixel is a fraction of a
            // point, an iPhone 16e's 5/3, that took content that fitted exactly for too tall).
            ScrollView {
                content.padding(px * Space.panel)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
            }
            .frame(maxHeight: contentHeight)
            .scrollBounceBehavior(.basedOnSize)
            .pixelScrollBar()
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { visibleHeight = $0 }
            // Scrolling: the content ends at a rule with a row's space under it, so a line cut
            // by the scroll never runs into the footer's buttons (the hint offer's small print
            // sat under the way out, 29 Nov 2026). Content that fits brings its own padding.
            if footer != nil, let contentHeight, contentHeight > visibleHeight + 1 {
                PixelRule(theme.edgeDark).padding(.bottom, px * Space.row)
            }
            if let footer {
                footer.padding([.horizontal, .bottom], px * Space.panel)
            }
        }
        .pixelPanel(fill: theme.panel)
        .pixelShadow(depth: 2)
        .pixels(maxWidth: width)
    }
}

/// One way to buy on an offer (the hint sheet's: a game's Hint Pass, PointyClicky+): its
/// name and price, what it gives, how it's paid for, and its button at the foot. Two side
/// by side are the same width and height, with the same button: neither is the lesser one.
/// Just bought (`yours`), the button gives way to the words that say so, with the gold
/// ticket for a pass and a sparkle (Yours), in the button's own room so nothing moves.
struct OfferCard: View {
    @Environment(\.theme) private var theme
    let label: String
    let what: String
    var how: String? = nil
    let button: String
    var icon: String? = nil
    var yours: (words: String, ticket: Bool)? = nil
    let action: () -> Void

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.line) {
            PixelText(label, face: .small, color: theme.amber)
            PixelText(what, color: theme.cream).fixedSize(horizontal: false, vertical: true)
            if let how { PixelText(how, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true) }
            PixelSpacer(Space.line)
            PixelButton(button, icon: icon, style: .primary, fullWidth: true, action: action)
                .opacity(yours == nil ? 1 : 0)
                .disabled(yours != nil)
                .accessibilityHidden(yours != nil)
                .overlay { if let yours { Yours(words: yours.words, ticket: yours.ticket) } }
        }
        .pad(Space.tight)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .pixelPanel()
    }
}

/// Row with a label on the left and a value on the right.
struct PixelRow: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let label: String
    let value: String
    var body: some View {
        HStack {
            PixelText(label, color: theme.muted)
            Spacer()
            PixelText(value, color: theme.cream)
        }
        .padding(.vertical, px)
    }
}
