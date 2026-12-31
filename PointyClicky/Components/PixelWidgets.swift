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

/// The one CONTINUE / PLAY button (Home, a game's page, THE END's first card): big, full width,
/// with the caret blinking on the button in its ink (12 Nov 2026; back on 10 Dec:
/// "feels dynamic and alive"). PLAY AGAIN once the playthrough has reached its ending, with no caret.
/// A free game not here yet (`bringIn`): PLAY brings it in first (Installer.pick).
struct ContinueButton: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    /// Starts the game: from the save Continue loads (Library.continueSave), or fresh (nil).
    let play: (Game, Int?) -> Void
    /// Once this playthrough has reached its ending the button is Play again, and this asks
    /// (StartAgainDialog: a new game, every save kept; THE END).
    var again: (() -> Void)? = nil
    /// A free game not on the device: PLAY starts it coming in instead of playing it. Both closures
    /// are passed by their labels: a trailing closure would match the last (Swift's backward match).
    var bringIn: (() -> Void)? = nil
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
        } else if let bringIn, !library.isOnDevice(game) {
            caret(PixelButton("PLAY", trailing: "chevron-right", style: .primary, fullWidth: true, big: true, action: bringIn))
        } else {
            let save = library.continueSave(for: game)
            caret(PixelButton(save != nil ? "CONTINUE" : "PLAY", trailing: "chevron-right", style: .primary, fullWidth: true, big: true) { play(game, save?.slot) })
        }
    }

    private func caret(_ button: PixelButton) -> some View {
        button.overlay(alignment: .leading) {
            BlinkCursor(color: theme.ink).pad(.leading, Space.header).allowsHitTesting(false)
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

    /// The caret: four wide, a line of text tall.
    private static let size = CGSize(width: 4, height: 7)

    var body: some View {
        Rectangle()
            .fill(color ?? theme.amber)
            .frame(width: px * Self.size.width, height: px * Self.size.height)
            .blinking()
            .accessibilityHidden(true)
    }
}

/// On and off, hard, like a prompt's caret (BlinkCursor) or a lamp waiting (TVButton): one blink for
/// everything that blinks. Steady with Reduce Motion, and in a store shot (Shot), so every take shows it lit.
struct Blinking: ViewModifier {
    var active = true
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var on = true
    private var still: Bool {
        #if DEBUG
        if Shot.name != nil { return true }
        #endif
        return reduceMotion || !active
    }

    func body(content: Content) -> some View {
        content
            .opacity(on ? 1 : 0)
            // Restarted whenever stillness changes, and lit first: Reduce Motion coming on mid-blink
            // never leaves it dark (EndStamp's shape).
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

extension View {
    func blinking(_ active: Bool = true) -> some View { modifier(Blinking(active: active)) }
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
/// game from the top, always in the Overlay law's room (`OverlayRoom`'s `edge`: clear of the safe
/// area and its margins on every side, as every box is). The icon says how it went.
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
        .uiScanlines()
    }
}

/// Filing-cabinet tabs, the one look for every set of tabs in the app (docs/STYLE.md, "Tabs"; Simon,
/// 14 Dec 2026, B with a 2 px gap): a `tight` step below the top of what they sit in, every tab the
/// same height and its own word's width, each word centred on its tab by cap height; the open tab
/// is the page it opens onto come up into the row (the page's fill, a light edge on its top and sides,
/// nothing at its foot: one piece with the page); the others sit back in the surface the row stands
/// on (that surface a shade darker, no edge). A pane's, a dialog's (as its title, in its bar), the
/// in-game Settings' (Options | Controls) on every screen; the tray (PixelTabBar) is the only other row of
/// tabs, and it is not these. Where
/// the row and the page are the same colour (a screen's, a panel's), a light rule along the row's
/// foot, broken under the open tab, says where the page begins; in a title bar the bar's foot does.
struct PixelTabs<T: Hashable>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let items: [(T, String)]
    @Binding var selection: T
    /// The tab that wears the small gold star after its word (GoldStar):
    /// Library's PERFECTION once earned (13 Nov 2026).
    var star: T? = nil
    /// The Adventure Deck's: the words in the display capitals, at the deck's own size.
    var big = false
    @Environment(\.layout) private var layout
    /// Set by the box the tabs sit in (PixelDialog): the row's surface and the page below.
    @Environment(\.tabsSurface) private var surface

    /// One tab graphic on every screen (7 Dec 2026). Each tab is its own word's width
    /// (15 Dec 2026: "I prefer the tabs to fit the text across the board"). The tabs never
    /// wrap: where the roomy tabs don't fit the width they're given (a big screen's side panel at
    /// its least, PlayRules.panelLeast), they draw at a phone's room. In a title bar, as tall as its row.
    var body: some View {
        if surface?.bar == true {
            tabs(roomy: false)
        } else if layout == .compact {
            tabs(roomy: false)
        } else {
            ViewThatFits(in: .horizontal) { tabs(roomy: true); tabs(roomy: false) }
        }
    }

    /// A tab's word (and Perfection's star), the colours of open or closed.
    private func label(_ item: (T, String), on: Bool = false, inBar: Bool = false) -> some View {
        HStack(spacing: px * Space.tight) {
            PixelText(item.1.uppercased(), face: big || inBar ? .display : .small,
                      color: on ? theme.amber : inBar ? theme.ink : theme.muted)
            if star == item.0 { GoldStar(size: .small) }
        }
    }

    /// How much darker than its surface a tab that isn't open is.
    static var recess: Double { 0.25 }
    /// In a title bar, the half pixel that puts the display capitals' centre on the tab's own centre
    /// (One optical centre): a tab an odd number of pixels tall centres the eight-row line on a half
    /// pixel, the seven-row capitals a half pixel above it; lowered, both are whole and centred.
    private func capNudge(_ height: CGFloat) -> CGFloat {
        Int((height / px).rounded()) % 2 == 1 ? Space.half : 0
    }
    @State private var tabHeight: CGFloat = 0

    private func tabs(roomy: Bool) -> some View {
        let inBar = surface?.bar == true
        // The page the open tab opens onto: the surface the tabs are drawn in says, else the screen's ink.
        let page = surface?.page ?? theme.ink
        let ground = surface?.ground ?? theme.ink
        return HStack(alignment: .bottom, spacing: px) {
            ForEach(items, id: \.0) { item in
                let on = item.0 == selection
                Button {
                    if !on { Sfx.play(.tap); selection = item.0 }
                } label: {
                    label(item, on: on, inBar: inBar)
                        .lineLimit(1)
                        .fixedSize()
                        // Roomier on a big screen, the word the same size (7 Dec 2026). The display
                        // capitals leave their font's bottom row empty, so they get that pixel more on top.
                        .padding(.horizontal, px * (roomy ? Space.screen : Space.header))
                        .padding(.top, inBar ? 0 : px * ((roomy ? Space.panel : Space.row) + (big ? Space.line : 0)))
                        // In a bar, the label on the title's row (the bar's centre): the tab's reach into
                        // the foot padding, and a closed tab's lower top, given back under it.
                        .padding(.bottom, inBar ? 0 : px * (roomy ? Space.panel : Space.row))
                        .frame(maxHeight: inBar ? .infinity : nil)
                        .offset(y: inBar ? px * capNudge(tabHeight) : 0)
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { if inBar { tabHeight = $0 } }
                        // One shape whose colours change, never one view swapped for another: nothing to
                        // fade or slide when the open tab changes.
                        // The open tab's edge is open at its foot (TabShape(open:), no line drawn there to be
                        // covered), and its fill reaches a pixel past the row's foot over the row's rule: no
                        // seam between tab and page at any pixel size (14 Dec 2026: a faint line at an
                        // iPad's fractional pixel).
                        .background {
                            ZStack(alignment: .bottom) {
                                TabShape(notch: px).fill(on ? page : ground)
                                    .overlay(TabShape(notch: px).fill(Color.black.opacity(on ? 0 : Self.recess)))
                                    .padding(.bottom, on ? -px : 0)
                                TabShape(notch: px, open: true).stroke(theme.edgeLight.opacity(on ? 1 : 0), lineWidth: px)
                                    .padding([.horizontal, .top], px / 2)
                            }
                        }

                        // The row's rule runs on across a closed tab's foot.
                        .overlay(alignment: .bottom) {
                            Rectangle().fill(theme.edgeLight.opacity(!inBar && !on ? 1 : 0)).frame(height: px)
                        }
                        .contentShape(TapArea())
                }
                // No pressed dimming (the plain style's fades back in after the switch, and took the tab's
                // fill with it, detached, while the box resized: 14 Dec 2026).
                .buttonStyle(TabPress())
                .accessibilityAddTraits(on ? .isSelected : [])
            }
            if !inBar { Spacer(minLength: 0) }
        }
        // Every row a `tight` step below the top of what it sits in (a title bar does it for its own).
        .padding(.top, inBar ? 0 : px * Space.tight)
        // The row's rule (the page's top edge), where the row and the page are one colour: the open
        // tab, drawn over it, breaks it.
        .background(alignment: .bottom) {
            if !inBar { Rectangle().fill(theme.edgeLight).frame(height: px) }
        }
        // The open tab changes at once, in no animation of anyone else's (the box resizing round it).
        .animation(nil, value: selection)
        .transaction { $0.animation = nil }
        .sensoryFeedback(.selection, trigger: selection)
    }
}

/// A tab's press: the label as it is (no dimming, nothing to fade back); the row's own haptic says it.
/// A button's release comes in an animation of its own, inside the button, which took the newly open
/// tab's colours with it (a fade, the fill sliding as the box resized): stopped here, at the label.
private struct TabPress: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.transaction { $0.animation = nil }
    }
}

extension View {
    /// The small face on a title bar's (or a heading's) optical centre: raised half a pixel
    /// (`Space.half`), back on the grid with its capitals' centre on the display title's.
    func smallOnBarCentre() -> some View { modifier(SmallLift()) }
}

private struct SmallLift: ViewModifier {
    @Environment(\.px) private var px
    func body(content: Content) -> some View { content.offset(y: -px * Space.half) }
}

/// Where a row of tabs is drawn (PixelTabs): the surface it stands on, the page its open tab opens
/// onto, and whether it is a title bar (the tabs as tall as its row, the bar's foot the page's edge).
struct TabsSurface {
    var ground: Color
    var page: Color
    var bar = false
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
/// (PixelSteps). On: raised, with a light edge; off: muted on the dark edge colour;
/// lit: the accent, as a lit step is (a step's end when it's the chosen level).
private struct FilterBox: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let word: String
    let on: Bool
    /// The iPad's filters (docs/ipad/wireframes): smaller chips under the tabs, the picked word amber.
    var small = false
    var lit = false
    /// The Adventure Deck's steps: roomier, as tall as they're given.
    var big = false

    var body: some View {
        let word = PixelText(word.uppercased(), face: .small,
                             color: lit ? theme.ink : on ? (small ? theme.amber : theme.cream) : theme.muted)
        let fill = lit ? theme.amber : on ? theme.raised : theme.edgeDark
        let edge = lit || on ? theme.edgeLight : theme.raised
        let vertical = big || small ? Space.tight : Space.row
        word
            .padding(.horizontal, px * (big ? Space.panel : small ? Space.panel : Space.header))
            .padding(.vertical, px * vertical)
            .frame(maxWidth: big ? .infinity : nil, maxHeight: big ? .infinity : nil)
            .background(NotchedRect(notch: px).fill(fill))
            .overlay(NotchedRect(notch: px).stroke(edge, lineWidth: px).padding(px / 2))
    }
}

/// A touch area of at least 44 points each way round whatever it's on, centred: the steps and
/// the tickboxes drawn small at a phone's pixel stay easy to hit (13 Dec 2026). Where
/// neighbours sit closer than that their areas meet halfway (`Space.step` tiles them on an iPhone).
struct TapArea: Shape {
    static let least: CGFloat = 44
    func path(in r: CGRect) -> Path {
        let w = max(r.width, Self.least), h = max(r.height, Self.least)
        return Path(CGRect(x: r.midX - w / 2, y: r.midY - h / 2, width: w, height: h))
    }
}

/// A setting in steps between two words (Behind the game: Black ▮▮▮ Glow; the mixer's
/// Off ▮▮▮ Full; Simon, 6 and 13 Dec 2026): the words are the two ends, the cells between
/// them the steps, lit up to the pick, and an end lit when it is the pick, so the top reads
/// as the top of the scale and the bottom as the bottom. A tap picks; the ends are the
/// filters' boxes (FilterBox), no slider. Every cell and end is a 44-point target (TapArea).
/// Every stepped control has exactly `middle` steps between its ends (13 Dec 2026: five
/// levels, 0, 25, 50, 75 and 100%, so the half is always there); a two-way switch (Subtitles'
/// Off | On) is the same ends with none between (`pair`), and a few named choices (Scanlines'
/// Off | Game | Everywhere) are the ends' boxes in a row, one per word (`choice`).
struct PixelSteps: View {
    /// The steps between the ends of every stepped control, the one number for all of them.
    static let middle = 3
    /// The top of every stepped control's range: low is 0, high is `top`.
    static let top = middle + 1

    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let low: String
    let high: String
    @Binding var level: Int
    /// Dimmed and untappable (Speech in a game without voices).
    var enabled = true
    /// The Adventure Deck's: the cells stretched across the width like a mixer's faders, the
    /// row `Wide.deckStep` tall, the words in the display capitals.
    var big = false
    /// Standing upright in a column, the high end at the top (fight mode's Fight keys beside the game).
    var upright = false
    /// A two-way switch: the two ends alone (`pair`).
    private var steps = Self.top
    /// Named choices (`choice`): every level a word in an end's box, no cells.
    private var words: [String]?

    init(low: String, high: String, level: Binding<Int>, enabled: Bool = true, big: Bool = false, upright: Bool = false) {
        self.low = low; self.high = high; self._level = level; self.enabled = enabled; self.big = big; self.upright = upright
    }

    /// A two-way switch in the steps' family: the two ends, no steps between (Subtitles: Off | On).
    static func pair(low: String, high: String, on: Binding<Int>, enabled: Bool = true, big: Bool = false) -> PixelSteps {
        choice([low, high], pick: on, enabled: enabled, big: big)
    }

    /// Named choices in the steps' family, one box per word, the pick lit (Scanlines: Off | Game |
    /// Everywhere); `pick` is the word's place, from 0.
    static func choice(_ words: [String], pick: Binding<Int>, enabled: Bool = true, big: Bool = false) -> PixelSteps {
        var s = PixelSteps(low: words.first ?? "", high: words.last ?? "", level: pick, enabled: enabled, big: big)
        s.steps = max(words.count - 1, 1)
        s.words = words
        return s
    }

    var body: some View {
        let layout = upright ? AnyLayout(VStackLayout(spacing: px * Space.gap)) : AnyLayout(HStackLayout(spacing: px * (big ? Space.header : Space.gap)))
        layout {
            if let words {
                ForEach(Array(words.enumerated()), id: \.offset) { i, word in end(word, at: i) }
            } else {
                cells
            }
            if !big && !upright { Spacer(minLength: 0) }
        }
        .frame(height: big ? px * Wide.deckStep : nil)
        .fixedSize(horizontal: upright, vertical: !big)
        .disabled(!enabled)
        .opacity(enabled ? 1 : Self.dimmed)
        .saturation(enabled ? 1 : 0)
        .sensoryFeedback(.selection, trigger: level)
        .accessibilityElement(children: .ignore)
        .accessibilityValue(words.map { $0[min(max(level, 0), $0.count - 1)] } ?? (level == 0 ? low : level == steps ? high : "\(level) of \(steps)"))
        .accessibilityAdjustableAction { d in
            guard enabled else { return }
            switch d {
            case .increment: pick(min(steps, level + 1))
            case .decrement: pick(max(0, level - 1))
            @unknown default: break
            }
        }
    }

    /// The ends and the cells between them, lit up to the level.
    @ViewBuilder private var cells: some View {
        end(upright ? high : low, at: upright ? steps : 0)
        ForEach(upright ? Array((1..<steps).reversed()) : Array(1..<steps), id: \.self) { i in
            Button { pick(i) } label: {
                NotchedRect(notch: px).fill(i <= level ? theme.amber : theme.edgeDark)
                    .overlay(NotchedRect(notch: px).stroke(i <= level ? theme.edgeLight : theme.raised, lineWidth: px).padding(px / 2))
                    // Narrower where a column is short of room (a big screen's Setup), never past Space.step;
                    // upright, as tall as a step is wide.
                    .frame(minWidth: upright ? px * Space.step : big ? nil : px * Space.screen, idealWidth: big ? nil : px * Space.step,
                           maxWidth: big ? .infinity : px * Space.step, minHeight: upright ? px * Space.step : nil,
                           maxHeight: upright ? px * Space.step : .infinity)
                    .contentShape(TapArea())
            }
            .buttonStyle(.plain)
        }
        end(upright ? low : high, at: upright ? 0 : steps)
    }

    /// A control that can't be used here, drawn faded (and grey): the steps, the tickboxes
    /// (PixelCheckbox), the settings' names (SettingName). The one dimming of a control.
    static let dimmed = 0.35

    private func end(_ word: String, at value: Int) -> some View {
        Button { pick(value) } label: {
            FilterBox(word: word, on: false, lit: level == value, big: big)
                .fixedSize(horizontal: true, vertical: false)
                .contentShape(TapArea())
        }
        .buttonStyle(.plain)
    }

    private func pick(_ value: Int) {
        guard enabled, value != level else { return }
        Sfx.play(.tap); level = value
    }
}

/// A tab: notched at the top two corners, square and open at the bottom.
struct TabShape: Shape {
    var notch: CGFloat
    /// Its outline without the foot (for an edge: a tab open into its page).
    var open = false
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
        if !open { p.closeSubpath() }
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

/// The dimmed backdrop every dialog sits on. A box with a ✕ (CloseButton) also closes by a tap
/// on the dim, and by nothing else (no swipe: STYLE.md, "One close"); a box without one is asking something
/// and waits for its answer. The ✕ is the one source: nothing passes the Overlay a dismiss of its own.
///
/// The Overlay law (15 Nov 2026; all four sides, 13 Dec 2026): a box never goes past the
/// screen and never comes near its edges. It keeps clear of the safe area on every side (the
/// Dynamic Island or notch, the home bar, the rounded corners: `ScreenEdges`, read from the
/// window, so it holds over play too, which ignores the safe area) by `dialogMargin` above and
/// below and `screen` at the sides, and never nearer a side of the screen than `dialogMargin`.
/// Upright over the Adventure Deck (`upstairs`) its foot is the band, a `screen` step from it.
/// What's in the room left is one of the two kinds (`OverlayKind`, PixelDialog's `kind`).
struct Overlay<Content: View>: View {
    @Environment(\.theme) private var theme
    @ViewBuilder var content: Content

    var body: some View {
        OverlayRoom { content }
        // The dim closes the box as its ✕ does: what the placed ✕ says (OverlayCloseKey), read here
        // and stopped here, so an Overlay further out never hears it.
        .backgroundPreferenceValue(OverlayCloseKey.self) { close in
            theme.ink.opacity(0.7).ignoresSafeArea()
                .onTapGesture { close?() }
        }
        .transformPreference(OverlayCloseKey.self) { $0 = nil }
        .transition(.opacity)
    }
}

/// The Overlay law's room without the dim: the box in it centred (Overlay), or at its top or its foot
/// (`edge`: a toast, PixelToast, which asks nothing and takes no tap). The one place a box is placed.
struct OverlayRoom<Content: View>: View {
    @Environment(\.px) private var px
    @Environment(\.screen) private var screen
    var edge: VerticalEdge? = nil
    @ViewBuilder var content: Content

    var body: some View {
        // The room reaches into the safe area (the dim to the glass), but a page's own bar there (a
        // pushed page's Back, the tab bar: a safe-area inset, drawn over it) is never under its box.
        GeometryReader { page in
            let within = page.frame(in: .global)
            GeometryReader { g in
                OverlayPlace(room: Self.clear(of: g.frame(in: .global), screen: screen, px: px, within: within), edge: edge) { content }
                    .frame(width: g.size.width, height: g.size.height)
            }
            .ignoresSafeArea(.container)
        }
    }

    /// How far in from each side of `frame` (the overlay, in the window) a box must keep: the safe
    /// area and its margin where the frame reaches the screen's edge, a `screen` step from the
    /// frame's own edge where it doesn't (upstairs: the band across the middle).
    /// `within` is the page inside its safe area: where a bar of the page's own sits above or below
    /// it (more than the screen's safe area), the box keeps a `screen` step clear of that bar too.
    static func clear(of frame: CGRect, screen: ScreenEdges, px: CGFloat, within: CGRect? = nil) -> EdgeInsets {
        let s = screen.insets, end = px * Space.dialogMargin, side = px * Space.screen
        func edge(_ safe: CGFloat, _ margin: CGFloat, _ reach: CGFloat) -> CGFloat { max(safe + margin, end) - reach }
        /// A page's bar on one side: how far in the page starts, if that's past the screen's safe area.
        func bar(_ inset: CGFloat, _ safe: CGFloat, _ reach: CGFloat) -> CGFloat { inset > max(0, safe - reach) + 1 ? inset + side : 0 }
        // Across, the two sides keep the same room (the wider's), so a box as wide as the room is
        // still centred where the safe area isn't even (the closed Duo's status strip, down one side).
        let across = max(max(edge(s.leading, side, frame.minX), side), max(edge(s.trailing, side, screen.size.width - frame.maxX), side))
        let page = within ?? frame
        return EdgeInsets(
            top: max(edge(s.top, end, frame.minY), side, bar(page.minY - frame.minY, s.top, frame.minY)),
            leading: across,
            bottom: max(edge(s.bottom, end, screen.size.height - frame.maxY), side,
                        bar(frame.maxY - page.maxY, s.bottom, screen.size.height - frame.maxY)),
            trailing: across)
    }
}

/// Where an Overlay's box sits: sized in the law's room, then centred on the overlay itself (the
/// whole screen, or upstairs the game's half), moved only as far as it must to stay in the room.
/// Centring in the room put the box off-centre wherever the safe area isn't even: the closed Duo's
/// cover, its status strip down one side and its home bar below (22 Dec 2026: "too high and
/// to the right"). A box that fills the room is where it always was.
private struct OverlayPlace: SwiftUI.Layout {
    let room: EdgeInsets
    /// At the room's top or foot (a toast) rather than centred.
    var edge: VerticalEdge? = nil
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        proposal.replacingUnspecifiedDimensions()
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let inside = CGRect(x: bounds.minX + room.leading, y: bounds.minY + room.top,
                            width: max(0, bounds.width - room.leading - room.trailing),
                            height: max(0, bounds.height - room.top - room.bottom))
        for view in subviews {
            let size = view.sizeThatFits(ProposedViewSize(inside.size))
            func at(_ mid: CGFloat, _ length: CGFloat, _ lo: CGFloat, _ hi: CGFloat) -> CGFloat {
                min(max(mid - length / 2, lo), max(lo, hi - length))
            }
            let origin = CGPoint(x: at(bounds.midX, size.width, inside.minX, inside.maxX).rounded(),
                                 y: (edge == .top ? inside.minY : edge == .bottom ? max(inside.minY, inside.maxY - size.height)
                                     : at(bounds.midY, size.height, inside.minY, inside.maxY)).rounded())
            view.place(at: origin, proposal: ProposedViewSize(size))
        }
    }
}

/// The two kinds of box an Overlay holds (13 Dec 2026), one rule each, both inside the
/// Overlay law's room. PixelDialog draws both.
enum OverlayKind {
    /// A fixed card (the pause menu, a yes/no, the type box): a fixed layout, as wide as its
    /// measure (`width`) and as tall as its content. Its buttons are its footer. On a screen too
    /// short for it (the law's net, never its design) its content scrolls as a sheet's does.
    case card
    /// A scrolling sheet, for content that can grow (the in-game Settings, the hint sheet, a
    /// readme, a list, a long message): never wider than `Space.sheet`, its body scrolling with our
    /// scroll bar, a ✕ in its title bar, and any buttons that act (Install) in a fixed bar at its foot that never scrolls away.
    case sheet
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
        Overlay {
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
/// that teaches or explains (Settings, the pause menu, Why it's the best) is drawn a size up on a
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
    /// Every dialog is this wide (the room the Overlay leaves, if narrower); the hint screen is
    /// wider. A sheet's is capped at `Space.sheet`.
    var width: CGFloat = Space.dialog
    /// A fixed card or a scrolling sheet (OverlayKind: the two kinds, one rule each).
    var kind = OverlayKind.card
    /// A short note at the right of the title bar, always in view (the hint screen's free count).
    var note: String? = nil
    /// A mark before the note (the hint screen's gold ticket, its pass held).
    var mark: AnyView? = nil
    /// What NudgeAI's answer had behind it (SourceDots), at the bar's right end: the recap, a hint.
    var source: AnswerSource? = nil
    /// The header chip (STYLE.md, "The header chip"): at most one per title bar, the one deed about
    /// the box's own subject, after the note; never a close (that is the ✕, the bar's section gap
    /// after it). Today only the hint screen's "Unlock hints".
    var action: (label: String, run: () -> Void)? = nil
    /// The buttons (Install, Keep / the deed): always in view below the content, which scrolls on
    /// its own when the screen is short (15 Nov 2026). Never one that only closes: that is `close`.
    var footer: AnyView? = nil
    /// A box you opened: its one way to close, the ✕ at the right of the title bar (CloseButton;
    /// STYLE.md, "Panels, dialogs, toasts"). The note and action stay in the bar beside it where
    /// they fit, and take their own line under the bar where they don't (a narrow panel, a phone).
    var close: (() -> Void)? = nil
    /// With `close`: a tap on the dim closes it too (STYLE.md, "One close"); false while closing would
    /// lose something typed and not yet sent (the type box with words in its field).
    var outsideCloses = true
    /// The bar in NudgeAI's purple (its panel beside the game), not the game's own accent.
    var nudge = false
    /// A box whose content switches between views (the in-game Settings: Options | Controls): its
    /// PixelTabs are its title (14 Dec 2026): the box's icon, then the tabs in the bar, filing
    /// cabinet, a `tight` step below the bar's top and standing on its foot, the open one running into
    /// the page; the title's word goes. Where the bar has no room for them (a narrow panel), the title
    /// stays and the tabs take their own line under the bar.
    var tabs: AnyView? = nil
    /// The box's icon, before its tabs when they are its title (the gear for Settings).
    var icon: String? = nil
    /// The side panel beside the framed game (PlayRules G5): as tall as it's given, whatever is in it,
    /// so Hint and Settings are the same box; its content stacks from the top at its own spacing, never
    /// spread to fill (room left at the foot stays empty).
    var fills = false
    /// A mode in the Adventure Deck's surface (NudgeAI there), not a dialog: no title bar, no
    /// close, no frame of its own; as tall as it's given, the content's room growing.
    var chromeless = false
    @ViewBuilder var content: Content
    /// The content's own height (nil until it has been laid out once), and the room it was given.
    @State private var contentHeight: CGFloat?
    @State private var visibleHeight: CGFloat = 0

    var body: some View {
        let words = nudge ? theme.cream : theme.ink
        let inside = reading ? Wide.dialogPad : Space.panel
        VStack(alignment: .leading, spacing: 0) {
            if !chromeless { header(words, inside: inside) }
            // The content at its own height while there's room, scrolling in the room there is when
            // there isn't (measured, not ViewThatFits: on a phone whose pixel is a fraction of a
            // point, an iPhone 16e's 5/3, that took content that fitted exactly for too tall).
            ScrollView {
                content.padding(px * inside)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
            }
            .frame(maxHeight: chromeless || fills ? .infinity : contentHeight, alignment: .top)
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
        // Nothing inside is ever drawn outside the box (14 Dec 2026): its content scrolls in the
        // room it's given, and whatever still overreaches is clipped to the box before its frame is drawn.
        .clipped()
        .if(!chromeless) { $0.pixelPanel(fill: theme.panel).pixelShadow(depth: 2) }
        .pixels(maxWidth: reading ? Wide.readingDialog : kind == .sheet ? min(width, Space.sheet) : width)
        .uiScanlines()
    }

    /// The title bar, and with a close the line under it for the note and action where the bar
    /// has no room for them beside the ✕.
    @ViewBuilder private func header(_ words: Color, inside: CGFloat) -> some View {
        if let tabs {
            ViewThatFits(in: .horizontal) {
                titleBar(words, inside: inside, notes: true, tabs: true)
                VStack(alignment: .leading, spacing: 0) {
                    titleBar(words, inside: inside, notes: true)
                    tabs.environment(\.tabsSurface, TabsSurface(ground: theme.panel, page: theme.panel))
                        .padding([.horizontal, .top], px * Space.panel)
                }
            }
        } else if close != nil, mark != nil || note != nil || action != nil {
            ViewThatFits(in: .horizontal) {
                titleBar(words, inside: inside, notes: true)
                VStack(alignment: .leading, spacing: 0) {
                    titleBar(words, inside: inside, notes: false)
                    underBar
                }
            }
        } else {
            titleBar(words, inside: inside, notes: true)
        }
    }

    /// The note and action on their own line under the bar: on one line if they fit, the action under it if not.
    private var underBar: some View {
        let words = nudge ? Palette.nudgeLight : theme.amber
        return ViewThatFits(in: .horizontal) {
            PixelHStack(alignment: .center) { bar(words, under: true) }
            PixelVStack(alignment: .leading, spacing: Space.row) {
                if let mark { mark }
                if let note { PixelText(note, face: .small, color: words).fixedSize(horizontal: false, vertical: true) }
                actionButton
            }
        }
        .padding([.horizontal, .top], px * Space.panel)
    }

    /// The title bar: the title, its tabs (`tabs`), the note and action (`notes`), and the ✕ of a box you opened.
    private func titleBar(_ words: Color, inside: CGFloat, notes: Bool, tabs inBar: Bool = false) -> some View {
        let down = reading ? Space.panel : Space.row
        return PixelHStack(alignment: .center) {
            if inBar, let tabs {
                // The tabs are the title: the box's icon, then the tabs (PixelTabs' title-bar form), from a
                // `tight` step below the bar's top (through its padding) to its foot, the open one joined
                // to the page; the bar's section gap after the icon.
                if let icon { PixelIcon(icon, color: words).padding(.trailing, px * Space.barGap) }
                tabs.environment(\.tabsSurface, TabsSurface(ground: nudge ? Palette.nudge : theme.amber, page: theme.panel, bar: true))
                    .fixedSize(horizontal: true, vertical: false)
                    // As tall as the bar's row, never taller: the tabs never set the bar's height.
                    .frame(minHeight: 0, idealHeight: 0, maxHeight: .infinity, alignment: .bottom)
                    .padding(.bottom, -px * down)
                    .padding(.top, -px * (down + Space.line - Space.tight))
            } else {
                PixelText(title.uppercased(), face: .display, color: words)
            }
            Spacer(minLength: 0)
            if notes { bar(words, under: false) }
            if let source { SourceDots(source: source, color: words) }
            if let close { CloseButton(color: words, outside: outsideCloses, action: close) }
        }
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, px * (reading ? inside : Space.header))
            // One pixel more above than below: the display capitals fill the top seven rows of their
            // eight, so this puts their cap height on the bar's centre (STYLE.md, "One optical centre").
            .padding(.top, px * (down + Space.line))
            .padding(.bottom, px * down)
            .frame(maxWidth: .infinity, alignment: .leading)
            // A bare Color background spills into safe-area insets; keep it to the bar.
            .background(nudge ? Palette.nudge : theme.amber, ignoresSafeAreaEdges: [])
    }

    /// The bar's note and its action: in the title bar, or on the line under it (`under`). In the bar
    /// the small face is raised half a pixel (One optical centre): its line is an odd number of
    /// pixels, so centred in the bar's even row it lands on a half pixel, its capitals' centre half a
    /// pixel below the title's; raised, it is back on the grid and on the bar's centre.
    @ViewBuilder private func bar(_ words: Color, under: Bool) -> some View {
        if let mark { mark }
        // Kept whole beside a ✕, so ViewThatFits can tell when it won't fit there.
        if let note {
            PixelText(note, face: .small, color: words).if(close != nil) { $0.fixedSize() }
                .offset(y: under ? 0 : -px * Space.half)
        }
        if under { Spacer(minLength: 0) }
        actionButton.offset(y: under ? 0 : -px * Space.half)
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

/// What closes the box an Overlay holds: its ✕'s action, said by the CloseButton as a preference
/// (nothing written while drawing), for the tap on the dim. Only a ✕ that is placed says it: of a
/// title bar's two forms (PixelDialog's `header`) only the one ViewThatFits shows; nil while the ✕
/// is off or the dim mustn't close (`outside`).
struct OverlayCloseKey: PreferenceKey {
    static let defaultValue: (() -> Void)? = nil
    static func reduce(value: inout (() -> Void)?, nextValue: () -> (() -> Void)?) {
        value = value ?? nextValue()
    }
}

/// The one way to close a box you opened (STYLE.md, "One close"): the ✕ at the right of its title
/// bar, the side panel's look, everywhere, and the same everywhere: the 12-pixel icon at the one
/// pixel, the bar's section gap (`Space.barGap`, with the row's own `Space.gap` a `Space.screen` in all)
/// between it and whatever is beside it, a 44-point target (TapArea).
/// Its colour follows the bar (ink on the accent, cream on a dark panel or NudgeAI's purple). The ✕
/// means close and nothing else (leaving a game is the door). VoiceOver says "Close".
struct CloseButton: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.isEnabled) private var enabled
    /// The bar's own words' colour (ink on amber, cream on NudgeAI's purple or a panel).
    var color: Color? = nil
    /// A tap on the dim closes the box as this does (off while that would lose typed words).
    var outside = true
    let action: () -> Void

    var body: some View {
        Button(action: press) { PixelIcon("close", color: color ?? theme.cream).contentShape(TapArea()) }
            .buttonStyle(.plain)
            .padding(.leading, px * Space.barGap)
            .accessibilityLabel("Close")
            // On an Overlay, a tap on the dim closes it too, as this does (and not while it can't).
            .preference(key: OverlayCloseKey.self, value: enabled && outside ? press : nil)
    }

    private func press() { Sfx.play(.back); action() }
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

/// Row with a label on the left and a value on the right (PixelPair).
struct PixelRow: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let label: String
    let value: String
    var body: some View {
        PixelPair {
            PixelText(label, color: theme.muted)
        } value: {
            PixelText(value, color: theme.cream)
        }
        .padding(.vertical, px)
    }
}

/// Words and their value: on one row, the value at its end, only while both fit whole; where
/// they don't, the value goes under the words. Never the words squeezed until they break
/// mid-word (the closed Duo's Rewind card: "KEPT / MOMEN / T" beside "1% COMPLETE", 15 Dec 2026).
/// Every label-and-value row is one: PixelRow, SaveCard's heading.
struct PixelPair<Words: View, Value: View>: View {
    @ViewBuilder var words: Words
    @ViewBuilder var value: Value
    var body: some View {
        ViewThatFits(in: .horizontal) {
            PixelHStack(alignment: .top, spacing: 0) {
                words.fixedSize()
                PixelSpacer(Space.gap)
                value.fixedSize()
            }
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                words.fixedSize(horizontal: false, vertical: true)
                value.fixedSize(horizontal: false, vertical: true)
            }
        }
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

/// Parts side by side while each gets `least` pixels, else one under another (13 Dec 2026:
/// rules, not screens): the controls guide's parts in a phone's sheet beside, in an iPad's side panel
/// stacked. Beside, they share the width `Space.panel` apart; stacked, `Space.screen` apart.
struct BesideOrStacked<Content: View>: View {
    @Environment(\.px) private var px
    let parts: Int
    let least: CGFloat
    @ViewBuilder let content: Content
    @State private var width: CGFloat = 0

    var body: some View {
        let n = CGFloat(max(parts, 1))
        let beside = width == 0 || (width / px - Space.panel * (n - 1)) / n >= least
        let layout = beside ? AnyLayout(HStackLayout(alignment: .top, spacing: px * Space.panel))
                            : AnyLayout(VStackLayout(alignment: .leading, spacing: px * Space.screen))
        layout { content }
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
    }
}
