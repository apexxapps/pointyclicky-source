// Android: components/PixelWidgets.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Segmented progress bar, the kind you watched fill while a floppy loaded.
struct PixelProgressBar: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var progress: Double            // 0...1
    var color: Color? = nil
    var height: CGFloat = standard  // in pixels
    static let standard: CGFloat = 6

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
            // Filled from the whole percentage printed beside it (Format.percent), so the two always
            // agree: 100% is every block, 99% never is; anything from 1% shows its first block (Fill.lit).
            let lit = Fill.lit(of: count, fill: Double(Format.percent(progress)) / 100)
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
/// with the caret blinking on the button in its ink (12 Nov 2026; back on 10 Dec:
/// "feels dynamic and alive"). PLAY AGAIN once the playthrough has reached its ending, with no caret.
struct ContinueButton: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    /// Starts the game: from the save Continue loads (Library.continueSave), or fresh (nil).
    let play: (Game, Int?) -> Void
    /// Once this playthrough has reached its ending the button is Play again, and this asks
    /// (StartAgainDialog: a new game, every save kept; THE END).
    var again: (() -> Void)? = nil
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

    @ViewBuilder private var button: some View {
        if let again, library.playthroughFinished(game) {
            PixelButton(EndWords.playAgain.uppercased(), icon: "play", style: .primary, fullWidth: true, big: true, action: again)
        } else {
            let save = library.continueSave(for: game)
            PixelButton(save != nil ? "CONTINUE" : "PLAY", trailing: "chevron-right", style: .primary, fullWidth: true, big: true) { play(game, save?.slot) }
                .overlay(alignment: .leading) {
                    BlinkCursor(color: theme.ink).pad(.leading, Space.header).allowsHitTesting(false)
                }
        }
    }
}

/// A game coming in: the amber bar and its one caption (Installs.Stage.caption),
/// wherever an install shows (ContinueButton, a game's page, Home's rows and cards,
/// the first launch's hero). The caption quotes the download's own size, by the route it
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
            // Restarted whenever stillness changes, and lit first: Reduce Motion coming on mid-blink
            // never leaves the caret dark (EndStamp's shape).
            .task(id: still) {
                on = true
                guard !still else { return }
                while !Task.isCancelled {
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
    /// The title in amber: Home heads its hero so (Playing now), and a big screen's Add and Setup their panes.
    var accent = false
    /// A quiet word at the leader's end (when it was last played).
    var note: String? = nil
    /// The action in amber, as Home draws its Library link.
    var actionAccent = false

    var body: some View {
        HStack(alignment: .bottom, spacing: px * Space.gap) {
            // The title takes its width first; the leader fills what's left. A title wider than
            // its row wraps (Setup's "Game language" on an iPhone 17): held to one
            // line it widened the whole page past the screen's edges (Twin, 28 Nov 2026).
            PixelText(title.uppercased(), face: .display, color: accent ? theme.amber : theme.cream)
                .fixedSize(horizontal: false, vertical: true)
                .layoutPriority(1)
            DottedLeader().frame(height: px).padding(.bottom, px)
            if let note { PixelText(note, face: .small, color: theme.muted).fixedSize() }
            if let action {
                Button(action: { Sfx.play(.tap); action() }) {
                    PixelText(actionTitle, color: actionAccent ? theme.amber : theme.cyan).fixedSize()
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
    @Environment(\.layout) private var layout

    /// One tab graphic on every screen (7 Dec 2026: "the tab graphics should be the same
    /// between iPhone and iPad"). The iPad's open tab says its word in amber; whether the
    /// iPhone's does too is a take-back to decide on its own (docs/ipad/PLAN.md, step 12).
    var body: some View { tabs }

    @ViewBuilder private var tabs: some View {
        let open = fill ?? theme.panel
        HStack(alignment: .bottom, spacing: px) {
            ForEach(items, id: \.0) { item in
                let on = item.0 == selection
                Button {
                    if !on { Sfx.play(.tap); selection = item.0 }
                } label: {
                    HStack(spacing: px * Space.tight) {
                        PixelText(item.1.uppercased(), face: .small, color: on ? (layout == .compact ? theme.cream : theme.amber) : theme.muted)
                        if star == item.0 { GoldStar(size: .small) }
                    }
                        // The iPad's tabs roomier than its filters, the word the same size
                        // (7 Dec 2026: "somewhere between the two").
                        .padding(.horizontal, px * (layout == .compact ? Space.header : Space.screen))
                        .padding(.top, px * (layout == .compact ? Space.row : Space.panel))
                        .padding(.bottom, (on ? px : 0) + px * (layout == .compact ? Space.row : Space.panel))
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
    @Environment(\.layout) private var layout

    var body: some View {
        HStack(spacing: px * (layout == .compact ? Space.gap : Space.header)) {
            ForEach(items, id: \.0) { item in
                let on = item.0 == selection
                Button {
                    if !on { Sfx.play(.tap); selection = item.0 }
                } label: {
                    FilterBox(word: item.1, on: on, small: layout != .compact)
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
    /// The iPad's filters (docs/ipad/wireframes): smaller chips under the tabs, the picked word amber.
    var small = false

    var body: some View {
        PixelText(word.uppercased(), face: .small, color: on ? (small ? theme.amber : theme.cream) : theme.muted)
            .padding(.horizontal, px * (small ? Space.panel : Space.header))
            .padding(.vertical, px * (small ? Space.tight : Space.row))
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
    @Environment(\.upstairs) private var upstairs
    var dismiss: (() -> Void)? = nil
    @ViewBuilder var content: Content
    var body: some View {
        ZStack {
            theme.ink.opacity(0.7).ignoresSafeArea()
                .onTapGesture { dismiss?() }
            content
            .safeAreaPadding()
            .padding(.horizontal, px * Space.screen)
            .padding(.top, px * Space.dialogMargin)
            .padding(.bottom, px * (upstairs ? Space.screen : Space.dialogMargin))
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

/// The modal sizing rule (docs/STYLE.md, "Big screens"; Simon's review, 9 Dec 2026): a dialog
/// that teaches or explains (Controls, the pause menu, Why it's the best) is drawn a size up on a
/// big screen, at `PixelScale.reading`, with more room inside (`Wide.dialogPad`) and a reading
/// width (`Wide.readingDialog`): never the iPhone's dimensions floating on the canvas. On a phone
/// it is the phone's dialog, untouched. Short ones (a yes/no, the rating sheet) stay as they are.
struct ReadingSize: ViewModifier {
    @Environment(\.bigScreen) private var big
    func body(content: Content) -> some View {
        if big {
            content.environment(\.px, PixelScale.reading).environment(\.readingDialog, true)
        } else {
            content
        }
    }
}

/// The standalone pages rule (docs/STYLE.md, "Big screens"): a page opened on its own (MT-32
/// sound, Licences, a readme) is never wider than a reading measure (`Wide.reading`), at the
/// page's left margin; never a narrow column beside an empty one, never stretched. The iPhone's
/// page as it is.
struct StandalonePage: ViewModifier {
    @Environment(\.layout) private var layout
    func body(content: Content) -> some View {
        if layout == .compact {
            content
        } else {
            content.pixels(maxWidth: Wide.reading, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

extension View {
    /// A dialog that teaches or explains: a size up on a big screen (ReadingSize).
    func readingSize() -> some View { modifier(ReadingSize()) }
    /// A page opened on its own: a reading width at the left margin on a big screen (StandalonePage).
    func standalonePage() -> some View { modifier(StandalonePage()) }
}

/// Cards in two columns that flow (Setup upright): each card in turn goes to the shorter column,
/// so the columns stay level without being balanced by hand or stretched. Top-aligned, each as
/// tall as it is. Its spaces are named ones, as PixelColumns'.
struct FlowColumns<Content: View>: View {
    @Environment(\.px) private var px
    var spacing: CGFloat
    var rowSpacing: CGFloat
    @ViewBuilder var content: Content
    var body: some View { FlowLayout(spacing: px * spacing, rowSpacing: px * rowSpacing) { content } }
}

private struct FlowLayout: SwiftUI.Layout {
    var spacing: CGFloat
    var rowSpacing: CGFloat

    private func place(_ subviews: Subviews, width: CGFloat) -> (frames: [CGRect], height: CGFloat) {
        let column = max(0, (width - spacing) / 2)
        var heights: [CGFloat] = [0, 0], frames: [CGRect] = []
        for view in subviews {
            let c = heights[1] < heights[0] ? 1 : 0
            let size = view.sizeThatFits(ProposedViewSize(width: column, height: nil))
            let y = heights[c] == 0 ? 0 : heights[c] + rowSpacing
            frames.append(CGRect(x: CGFloat(c) * (column + spacing), y: y, width: column, height: size.height))
            heights[c] = y + size.height
        }
        return (frames, heights.max() ?? 0)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 0
        return CGSize(width: width, height: place(subviews, width: width).height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, frame) in zip(subviews, place(subviews, width: bounds.width).frames) {
            view.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                       proposal: ProposedViewSize(width: frame.width, height: frame.height))
        }
    }
}

/// Classic dialogue-box style frame with a title tab.
struct PixelDialog<Content: View>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.readingDialog) private var reading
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
    /// NudgeAI's panel beside the game (an iPad on its side): the bar in NudgeAI's purple with a
    /// close at its end, and the note and action on their own line under it (the bar is narrow).
    var close: (() -> Void)? = nil
    /// A mode in the Adventure Deck's surface (NudgeAI there), not a dialog: no title bar, no
    /// close, no frame of its own; as tall as it's given, the content's room growing.
    var chromeless = false
    @ViewBuilder var content: Content
    /// The content's own height (nil until it has been laid out once), and the room it was given.
    @State private var contentHeight: CGFloat?
    @State private var visibleHeight: CGFloat = 0

    var body: some View {
        let words = close == nil ? theme.ink : theme.cream
        let inside = reading ? Wide.dialogPad : Space.panel
        VStack(alignment: .leading, spacing: 0) {
            if !chromeless { titleBar(words, inside: inside) }
            if close != nil, note != nil || action != nil {
                // The note on one line with the action beside it if they fit, the action under it if not.
                ViewThatFits(in: .horizontal) {
                    PixelHStack(alignment: .center) { bar(Palette.nudgeLight) }
                    PixelVStack(alignment: .leading, spacing: Space.row) {
                        if let mark { mark }
                        if let note { PixelText(note, face: .small, color: Palette.nudgeLight).fixedSize(horizontal: false, vertical: true) }
                        actionButton
                    }
                }
                .padding([.horizontal, .top], px * Space.panel)
            }
            // The content at its own height while there's room, scrolling in the room there is when
            // there isn't (measured, not ViewThatFits: on a phone whose pixel is a fraction of a
            // point, an iPhone 16e's 5/3, that took content that fitted exactly for too tall).
            ScrollView {
                content.padding(px * inside)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
            }
            .frame(maxHeight: chromeless ? .infinity : contentHeight, alignment: .top)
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
                footer.padding([.horizontal, .bottom], px * inside)
            }
        }
        .if(!chromeless) { $0.pixelPanel(fill: theme.panel).pixelShadow(depth: 2) }
        .pixels(maxWidth: reading ? Wide.readingDialog : width)
    }

    /// The title bar: the title, and the close (NudgeAI's purple) or the note and action (amber).
    private func titleBar(_ words: Color, inside: CGFloat) -> some View {
        PixelHStack(alignment: .center) {
            PixelText(title.uppercased(), face: .display, color: words)
            Spacer(minLength: 0)
            if let close {
                Button(action: { Sfx.play(.tap); close() }) { PixelIcon("close", color: words) }
                    .buttonStyle(.plain)
                    .contentShape(Rectangle().inset(by: -px * Space.panel))
                    .accessibilityLabel("Close")
            } else {
                bar(words)
            }
        }
            .padding(.horizontal, px * (reading ? inside : Space.header))
            .padding(.vertical, px * (reading ? Space.panel : Space.row))
            .frame(maxWidth: .infinity, alignment: .leading)
            // A bare Color background spills into safe-area insets; keep it to the bar.
            .background(close == nil ? theme.amber : Palette.nudge, ignoresSafeAreaEdges: [])
    }

    /// The bar's note and its action: in the title bar, or (the panel) on the line under it.
    @ViewBuilder private func bar(_ words: Color) -> some View {
        if let mark { mark }
        // The panel's line keeps the note whole, so ViewThatFits can tell when the action won't fit beside it.
        if let note { PixelText(note, face: .small, color: words).if(close != nil) { $0.fixedSize() } }
        if close != nil { Spacer(minLength: 0) }
        actionButton
    }

    @ViewBuilder private var actionButton: some View {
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

/// The chosen thing's outline (a box on the shelf, a moment on Rewind's timeline; dashed for
/// NOW): `Wide.chosenLine` wide, a pixel clear of what it rings. Drawn only while `on`.
private struct ChosenOutline: ViewModifier {
    @Environment(\.px) private var px
    let color: Color
    let on: Bool
    let dash: [CGFloat]
    func body(content: Content) -> some View {
        content.overlay {
            if on {
                Rectangle().stroke(color, style: StrokeStyle(lineWidth: px * Wide.chosenLine, dash: dash.map { px * $0 }))
                    .padding(-px * (Wide.chosenLine / 2 + Space.line))
            }
        }
    }
}

extension View {
    /// The chosen thing's outline (ChosenOutline): `dash` in UI pixels, none for a solid line.
    func chosenOutline(_ color: Color, on: Bool = true, dash: [CGFloat] = []) -> some View {
        modifier(ChosenOutline(color: color, on: on, dash: dash))
    }
}
