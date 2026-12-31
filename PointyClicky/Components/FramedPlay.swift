// Android: components/PlayChrome.kt (PlayButton, PlayButtons, PlayKey, ActionsRow: the phone's; the framed chrome waits for the wide layouts through Twin, later: docs/ipad/PLAN.md, step 13)
import SwiftUI

// Play on an iPad on its side (docs/ipad/PLAN.md, step 8): the game framed at Simon's 75%
// (PixelScale.framed), nothing over it, the iPhone's glow round it and its four buttons always in
// the corners beside it. With NudgeAI or Settings open, one side panel slides in from the right and
// the game steps down and left once, the buttons riding on its corners. Every place and size comes
// from the rules (PlayRules, G1–G10; docs/STYLE.md, "Play on its side: the rules"). Everything else
// (what each button does, the trackpad, the hints) is the iPhone's PlayView, which asks PlayStage
// where things go.
// Pinch to immersive (11 Dec 2026): wherever play shows the game smaller than it could be
// (PixelScale.canImmerse: framed with the panel shut, the closed Duo's cover, the iPhone SE) there are two layouts,
// Framed (as it is) and Immersive (the game scaled to fit the screen exactly, nothing else on
// screen), and a pinch on the play surface is the only way between them (PlayPinch, TouchLayer.pinch).

/// Where play's pieces go in a window: the picture's scale and frame, and whether this is the
/// framed play (an iPad on its side) or the phone's (the game filling the height, PixelScale.fill).
struct PlayStage {
    let window: CGSize
    /// Points per game pixel.
    let scale: CGFloat
    let picture: CGRect
    let framed: Bool
    /// The side panel (NudgeAI or Settings) is open: framed, the game beside it (PlayRules G5).
    let panelOpen: Bool
    /// A big screen upright: the Adventure Deck (docs/ipad/wireframes, frame 10;
    /// Components/Deck.swift), the game in the upper half and the deck in the lower.
    var deck = false
    /// The deck: the upper half (the game's, where Menu's dialogs open), the housing in the
    /// lower, its strip of buttons, and the surface under them (the trackpad, or a job in its place).
    var upper: CGRect = .zero
    var housing: CGRect = .zero
    var strip: CGRect = .zero
    var deckArea: CGRect = .zero
    /// The game is on a TV (docs/tv/POC.md): the screen is the Adventure Deck alone, the housing
    /// filling it inside its margins (PlayStageReader.castDeck).
    var cast = false
    /// Where the deck's buttons sit (PlayStageReader.deckInside): across the top of the housing (a big
    /// screen, the Adventure Deck as it is), or in its four corners (a phone casting, the iPhone's four keys).
    enum DeckKeys { case row, corners }
    var keys: DeckKeys = .row
    /// Framed: where the side panel (NudgeAI or Settings, the one panel; PlayRules G5) sits when
    /// it's open (open or not: shut, it waits off the right edge), and whether its stepped controls
    /// go under their names (PlayRules.namesBeside, G7).
    var panel: CGRect = .zero
    var panelStacked = false
    /// Where the pinch exists (PixelScale.canImmerse; framed with the panel shut, or the phone's
    /// play on a squarer screen): the two zooms it moves between (PlayPinch). `scale` and `picture`
    /// are the layout at rest; `framedPicture` is where the game sits Framed, which the buttons go
    /// by in either (`chromePicture`).
    var zooms: PlayPinch.Zooms? = nil
    var framedPicture: CGRect = .zero
    /// Where the buttons go by: the Framed picture, whichever layout is at rest.
    var chromePicture: CGRect { zooms == nil ? picture : framedPicture }
    /// The space either side of the picture (the phone's corner buttons sit centred in it).
    var gutter: CGFloat { (window.width - chromePicture.width) / 2 }
    /// A big screen's play, framed or on the deck (its buttons in a row; never the casting phone's
    /// corners): its layouts are a big screen's (Rewind's board).
    var bigScreen: Bool { framed || (deck && keys == .row) }
    /// Framed or on a deck (the casting phone's too): NudgeAI and the Settings are a companion beside
    /// the running game, never over it (on the deck its modes), and the game never pauses for them.
    var companion: Bool { framed || deck }
}

extension View {
    /// The game's picture while the game is on a TV (30 Dec 2026: the phone shows no game; the
    /// engine draws nothing then, PTScummVM.drawsPicture; docs/tv/POC.md, round 12): kept where it comes
    /// back to, never taken away (making its surface again would start the game again), but not shown.
    func hiddenWhileCasting(_ stage: PlayStage) -> some View { opacity(stage.cast ? 0 : 1) }
}

/// PlayView's reader: the window, laid out as a PlayStage. Framed when the window is a big
/// screen's (PixelScale.isBig) and as wide as the wide layout; over the Adventure Deck when it's
/// a big screen's held upright with room for the deck; otherwise the phone's, as ever.
struct PlayStageReader<Content: View>: View {
    @Environment(\.px) private var px
    @Environment(\.layout) private var layout
    @Environment(\.displayScale) private var displayScale
    @Environment(\.screen) private var screen
    let native: CGSize
    /// The side panel (NudgeAI or Settings) is open: beside the game when framed.
    let panelOpen: Bool
    /// Where the pinch exists (PixelScale.canImmerse), Immersive at rest (PlayPinch).
    var immersive = false
    /// Told whether NudgeAI and the Settings are a companion (PlayStage.companion), as it starts and
    /// whenever that changes (turning the iPad, a cast starting or ending).
    var companion: (Bool) -> Void = { _ in }
    /// The game is on a TV: the phone is the deck alone (castDeck).
    var casting = false
    @ViewBuilder let content: (PlayStage) -> Content

    var body: some View {
        GeometryReader { geo in
            let stage = stage(in: geo.size)
            content(stage)
                .onChange(of: stage.companion, initial: true) { _, now in companion(now) }
        }
    }

    private func stage(in window: CGSize) -> PlayStage {
        let own = playing(in: window)
        guard casting, let deck = castDeck(in: window, keeping: own) else { return own }
        return deck
    }

    /// Play on this screen: the deck upright, framed on its side, or the phone's.
    private func playing(in window: CGSize) -> PlayStage {
        if layout != .wide, PixelScale.isBig(window), window.height > window.width, let deck = deck(in: window) { return deck }
        guard layout == .wide, PixelScale.isBig(window) else {
            // The phone's: filling the height, a crisp step down where that leaves no room beside it
            // for the corner buttons (PixelScale.besideButtons).
            let s = PixelScale.besideButtons(PixelScale.fill(native: native, in: window), native: native, in: window,
                                             room: px * (Wide.playKey + 2 * Space.tight), displayScale: displayScale)
            return resting(s, framed: false, in: window)
        }
        // Framed (PlayRules G3, G4), and the panel's place open (G5): the game kept as big as leaves
        // the panel its least.
        let open = PlayRules.panelOpen(native: native, in: window, insets: screen.insets, px: px, displayScale: displayScale)
        let panel = CGRect(x: snap(open.panel.minX), y: snap(open.panel.minY), width: snap(open.panel.width), height: snap(open.panel.height))
        let stacked = !PlayRules.namesBeside(panelWidth: open.panel.width / px)
        guard panelOpen else {
            return resting(PlayRules.framedZoom(native: native, in: window, displayScale: displayScale), framed: true, in: window,
                           panel: panel, stacked: stacked)
        }
        let picture = CGRect(origin: CGPoint(x: snap(open.picture.minX), y: snap(open.picture.minY)), size: open.picture.size)
        return PlayStage(window: window, scale: open.zoom, picture: picture, framed: true, panelOpen: true,
                         panel: panel, panelStacked: stacked)
    }

    /// The game at `s`, centred, with nothing open: and where the pinch exists (PixelScale.canImmerse)
    /// its two zooms, the picture at rest in whichever layout the player left it in (PlayPinch).
    private func resting(_ s: CGFloat, framed: Bool, in window: CGSize, panel: CGRect = .zero, stacked: Bool = false) -> PlayStage {
        let at = centred(sized(s), in: window)
        guard PixelScale.canImmerse(s, native: native, in: window, displayScale: displayScale) else {
            return PlayStage(window: window, scale: s, picture: at, framed: framed, panelOpen: false, panel: panel, panelStacked: stacked)
        }
        let full = PixelScale.immersive(native: native, in: window), rest = immersive ? full : s
        return PlayStage(window: window, scale: rest, picture: centred(sized(rest), in: window), framed: framed, panelOpen: false,
                         panel: panel, panelStacked: stacked, zooms: PlayPinch.Zooms(framed: s, immersive: full), framedPicture: at)
    }

    private func centred(_ size: CGSize, in window: CGSize) -> CGRect {
        CGRect(origin: CGPoint(x: snap((window.width - size.width) / 2), y: snap((window.height - size.height) / 2)), size: size)
    }

    /// Upright: the Adventure Deck, a strict 50/50 split (9 Dec 2026). The upper half is
    /// the game alone, at the biggest crisp size that fits it, centred both ways; a band across
    /// the middle stays clear (an iPad's `Wide.deckBand`, the Duo's fold `Wide.foldBand`); the
    /// lower half is the deck's housing, the game's width (one inset), and in it the strip and
    /// the surface under it. One step (`Wide.deckRhythm`) everywhere: game to band, band to
    /// housing, housing to the foot, and round the strip and the surface inside. Nil if the
    /// surface would be too small.
    private func deck(in window: CGSize) -> PlayStage? {
        let band = px * (Fold.shared.open ? Wide.foldBand : Wide.deckBand)
        let step = px * Wide.deckRhythm
        let half = window.height / 2 - band / 2
        let k = min(((window.width - px * Wide.deckInset * 2) * displayScale / native.width).rounded(.down),
                    ((half - step * 2) * displayScale / native.height).rounded(.down))
        guard k >= 1 else { return nil }
        let s = k / displayScale, size = sized(s)
        let x = snap((window.width - size.width) / 2)
        let picture = CGRect(origin: CGPoint(x: x, y: snap((half - size.height) / 2)), size: size)
        // The housing: a step below the band and above the foot, the strip and the surface in it a
        // step from its rim and from each other; centred in the half when the reach rule caps the surface.
        let room = half - step * 2
        let stripHeight = px * Wide.playButton
        let surfaceHeight = min(room - stripHeight - step * 3, (TouchLayer.reach * Wide.deckReach).rounded())
        guard surfaceHeight >= px * Wide.deckLeast else { return nil }
        let housingHeight = snap(stripHeight + surfaceHeight + step * 3)
        let housing = CGRect(x: x, y: snap(window.height - half + step + (room - housingHeight) / 2), width: size.width, height: housingHeight)
        let (strip, surface) = deckInside(housing, keys: .row)
        return PlayStage(window: window, scale: s, picture: picture, framed: false, panelOpen: false, deck: true,
                         upper: CGRect(x: 0, y: 0, width: window.width, height: half), housing: housing, strip: strip, deckArea: surface)
    }

    /// The one deck (30 Dec 2026: one rule, the settled Adventure Deck's), inside whatever housing
    /// a place gives it (`deck`: the lower half, as wide as the game; `castDeck`: the whole screen). One
    /// step, `Wide.deckRhythm`, everywhere: the buttons a step in from the housing's rim, the surface a
    /// step from them, filling the rest; its corners `Wide.deckCorner`, a step inside the housing's, so
    /// the curves run together. The buttons in a row across the top (`row`, `Wide.playButton` tall), or
    /// in the corners (`corners`: `strip` is all the room inside the rim, the keys in its corners, the
    /// surface between them, the whole height).
    private func deckInside(_ housing: CGRect, keys: PlayStage.DeckKeys) -> (strip: CGRect, surface: CGRect) {
        let step = px * Wide.deckRhythm
        let inside = housing.insetBy(dx: step, dy: step)
        switch keys {
        case .row:
            let strip = CGRect(x: inside.minX, y: inside.minY, width: inside.width, height: px * Wide.playButton)
            return (strip, CGRect(x: inside.minX, y: strip.maxY + step, width: inside.width, height: inside.maxY - strip.maxY - step))
        case .corners:
            return (inside, inside.insetBy(dx: px * Wide.playKey + step, dy: 0))
        }
    }

    /// Casting to a TV (docs/tv/POC.md): the screen is the Adventure Deck alone (`deckInside`), its
    /// housing the whole screen a step from what bounds it, as the upright deck's is a step from the band
    /// and the foot: top and foot, the safe area, which a touch surface may run into by that step (the
    /// buttons inside it, a step in again, stay clear of it); each side, the screen's rounded corner, the
    /// housing's curve running with it (a side's safe area is a cutout midway along it, the island or the
    /// Duo's camera, which no corner key meets; round 10: "a bit more on the iPhone Pro, a fair bit
    /// more on the Duo closed"); never nearer a screen edge than a step; both sides alike. A phone's
    /// buttons in the corners, a big screen's in a row as its deck's always are (round 11: an opened Duo,
    /// an iPad), whichever way up.
    /// No game picture is drawn while casting (round 12: the engine draws nothing, PTScummVM.drawsPicture):
    /// its place is the one it has off the TV (`own`, unseen), so bringing the game back shows it at once
    /// with nothing laid out again. Dialogs open over the whole screen.
    private func castDeck(in window: CGSize, keeping own: PlayStage) -> PlayStage? {
        let i = screen.insets, step = px * Wide.deckRhythm
        func edge(_ a: CGFloat, _ b: CGFloat) -> CGFloat { snap(max(max(a, b) - step, step)) }
        let across = ScreenCorner.shared.radius.map { snap(max($0 - px * Wide.deckHousingCorner, step)) } ?? edge(i.leading, i.trailing)
        let down = edge(i.top, i.bottom)
        let housing = CGRect(x: across, y: down, width: window.width - 2 * across, height: window.height - 2 * down)
        let keys: PlayStage.DeckKeys = PixelScale.isBig(window) ? .row : .corners
        let (strip, surface) = deckInside(housing, keys: keys)
        // Casting, the deck stands however short the window (a small iPad window): the phone's own
        // layout would show a picture the engine no longer draws.
        guard surface.height > 0, surface.width > 0 else { return nil }
        return PlayStage(window: window, scale: own.scale, picture: own.picture, framed: false, panelOpen: false, deck: true,
                         upper: CGRect(origin: .zero, size: window), housing: housing, strip: strip, deckArea: surface, cast: true, keys: keys)
    }

    private func sized(_ s: CGFloat) -> CGSize { CGSize(width: native.width * s, height: native.height * s) }
    /// On a whole screen pixel, so the picture's pixels stay crisp.
    private func snap(_ v: CGFloat) -> CGFloat { (v * displayScale).rounded(.down) / displayScale }
}

/// Play's buttons, as PlayView.playButtons lists them once for every screen.
struct PlayButtons {
    let menu: PlayButton
    /// The cog: the in-game Settings (InGameSettings), in the Controls button's old place.
    let settings: PlayButton
    let type: PlayButton
    let actions: PlayButton
    let hint: PlayButton?
    /// Fight mode, in the games that fight on the keypad (Fight.games): beside Type in Actions.
    let fight: PlayButton?
    /// The actions' tray: Quicksave, Quickload, Skip, where the game has them.
    let tray: [PlayButton]
    /// The Actions row as it opens: the tray, Type, and Fight where the game has it.
    var row: [PlayButton] { tray + [type] + [fight].compactMap { $0 } }

    /// The Adventure Deck's modes after Menu (DeckChrome): Settings, Type, Fight where the game has it,
    /// Actions where there are any, Hint. `tucked` (casting, the iPhone's four keys in the body's corners,
    /// in their order after Menu: Actions, Settings, Hint): Type and Fight inside Actions (`inActions`).
    func deckModes(tucked: Bool) -> [PlayButton] {
        if tucked { return [actions, settings] + [hint].compactMap { $0 } }
        return [settings, type] + [fight].compactMap { $0 } + (tray.isEmpty ? [] : [actions]) + [hint].compactMap { $0 }
    }

    /// What the deck's Actions mode lays out: the tray, or with Type and Fight tucked in it the whole row.
    func inActions(tucked: Bool) -> [PlayButton] { tucked ? row : tray }
}

/// One of play's buttons: what it shows, what it's called, what it does.
struct PlayButton: Identifiable {
    var id: String { label }
    let icon: String
    let label: String
    /// Lit in the game's accent while what it opens is open.
    var active = false
    /// Said out loud, when it's more than the label.
    var spoken: String? = nil
    let action: () -> Void
}

/// What the one side panel holds (PlayRules G5): NudgeAI or the in-game Settings. Framed it is the
/// panel beside the game (SidePanelBox), upright the deck's mode, on a phone its own sheet; PlayView
/// keeps one `panel` and opens, shuts and switches it in one place (PlayView.show).
enum SidePanel: Equatable {
    case hint, settings
    /// Over a phone's game (not a big screen's companion) it waits for the player: the hint sheet
    /// covers the game. The Settings never pause it.
    var pausesOnPhone: Bool { self == .hint }
    /// The panel's way in and out, and the game's step aside with it: the one transaction
    /// PlayView.show runs every change in, so every key, the game and the box move as one.
    static let motion = Animation.easeOut(duration: 0.25)
}

/// The one side panel's box beside the framed game (PlayRules G5): always there, off the right edge
/// while shut; it slides in and out (Reduce Motion: fades in place), whatever is in it, and the
/// box alone moves. Switching Hint and Settings swaps what's inside, nothing moving or changing
/// size. Going, it keeps what it held until it's gone. What's inside stacks from the top at its
/// own spacing; room left at the foot stays empty.
private struct SidePanelBox<Content: View>: View {
    let open: SidePanel?
    let stage: PlayStage
    let fades: Bool
    @ViewBuilder let content: (SidePanel) -> Content
    @State private var last: SidePanel?

    var body: some View {
        let shown = open ?? last
        let out = open == nil
        ZStack(alignment: .top) {
            // What's inside never animates its own arrival or a swap (an identity transition): the
            // box's move is the only one.
            if let shown { content(shown).id(shown).transition(.identity) }
        }
            .frame(width: stage.panel.width, height: stage.panel.height, alignment: .top)
            .offset(x: stage.panel.minX, y: stage.panel.minY)
            .modifier(Aside(x: out && !fades ? stage.window.width - stage.panel.minX : 0))
            .opacity(out && fades ? 0 : 1)
            .allowsHitTesting(!out)
            .accessibilityHidden(out)
            .onChange(of: open) { _, now in if let now { last = now } }
    }
}

/// The box's slide: a move of the drawn box as one piece. Not `.offset`, which SwiftUI animates view
/// by view, so whatever is laid out inside mid-move (the panel's contents arriving with it, a line
/// ViewThatFits settles a moment later) would appear where it ends, not ride in with the box.
private struct Aside: GeometryEffect {
    var x: CGFloat
    var animatableData: CGFloat {
        get { x }
        set { x = newValue }
    }
    func effectValue(size: CGSize) -> ProjectionTransform { ProjectionTransform(CGAffineTransform(translationX: x, y: 0)) }
}

/// The buttons round the framed game, and the side panel beside it (NudgeAI or Settings,
/// SidePanelBox) when it's open. Lays itself out over the whole window; only the buttons and the panel take touches (the
/// rest is the trackpad). The four buttons are always in their corners (PlayRules G6): with the panel
/// open they ride on the game's new corners, one move; the Actions row runs left from Actions (G8).
struct FramedPlayChrome<Content: View>: View {
    @Environment(\.px) private var px
    let stage: PlayStage
    let menu: PlayButton
    let settings: PlayButton
    let actions: PlayButton
    let hint: PlayButton?
    /// The Actions row: Quicksave, Quickload, Skip (where the game has them) and Type, out while it's open.
    let row: [PlayButton]
    let rowOpen: Bool
    /// The buttons' way in or out (PlayPinch.Buttons): they slide from their own edges, or fade
    /// (Reduce Motion: `fades`).
    var buttons = PlayPinch.Buttons()
    var fades = false
    /// What the side panel holds, if it's open.
    let panel: SidePanel?
    @ViewBuilder let content: (SidePanel) -> Content

    var body: some View {
        // Always there, at rest off their edges in Immersive: coming back they slide in, never
        // appear or fade (11 Dec 2026).
        let c = PlayRules.columns(beside: stage.chromePicture)
        ZStack(alignment: .topLeading) {
            // The panel first, under the keys: the right-hand keys cross where it lands as the game
            // makes room, and they stay in sight all the way (G5).
            SidePanelBox(open: panel, stage: stage, fades: fades, content: content)
            column(top: menu, bottom: settings, edge: -1, order: (0, 2), width: c.left.width)
                .frame(width: c.left.width, height: c.left.height)
                .offset(x: c.left.minX, y: c.left.minY)
            column(top: actions, bottom: hint, edge: 1, order: (1, 3), width: stage.window.width - c.right.minX, row: true)
                .frame(width: c.right.width, height: c.right.height)
                .offset(x: c.right.minX, y: c.right.minY)
        }
        .frame(width: stage.window.width, height: stage.window.height, alignment: .topLeading)
        .allowsHitTesting(buttons.shown >= 1)
        .accessibilityHidden(buttons.shown < 1)
    }

    /// One side's buttons: one on the picture's top line, one standing on its bottom edge. `edge`:
    /// the side they slide out to (-1 left, 1 right); `order`: the top's and the bottom's place in
    /// the stagger. `row`: the Actions row behind the top key (G8).
    private func column(top: PlayButton, bottom: PlayButton?, edge: CGFloat, order: (Int, Int), width: CGFloat, row: Bool = false) -> some View {
        PixelVStack(spacing: 0) {
            PlayKey(button: top)
                .background(alignment: .topTrailing) {
                    if row { ActionsRow(keys: self.row, under: top, open: rowOpen ? 1 : 0) }
                }
                .modifier(slide(edge: edge, order: order.0, width: width))
            Spacer(minLength: 0)
            if let bottom { PlayKey(button: bottom).modifier(slide(edge: edge, order: order.1, width: width)) }
        }
    }

    private func slide(edge: CGFloat, order: Int, width: CGFloat) -> PinchSlide {
        PinchSlide(shown: buttons.at(order), distance: edge * (width + px * Wide.playKey), fades: fades)
    }
}

/// The Actions row (PlayRules G8): its play buttons running left from the Actions key, level with
/// it, or down from it (a phone's, where the column clears its Hint key: `downBeside`, PlayRules.actionsDown),
/// on a flat bubble that wraps them and Actions, PAD round them; every key named (under it across,
/// all on one pitch, the widest name and `actionsGap`; at its left down, PAD apart), the stand-in
/// as its corner key is. Drawn behind
/// the Actions key, its place Actions' own (a stand-in the key's size); `open` 0 to 1 slides each
/// key out from under Actions as the bubble grows.
struct ActionsRow: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let keys: [PlayButton]
    /// The Actions key, for its stand-in's size.
    let under: PlayButton
    /// 0 shut, 1 open: animated by the layout (RowLayout is Animatable), the row fading with it.
    var open: CGFloat
    /// A phone's (keys alone): the picture's height, in points, its corner keys stand within. The
    /// row goes down where the column clears the Hint key (PlayRules.actionsDown), else across.
    var downBeside: CGFloat? = nil

    private var down: Bool {
        guard let h = downBeside else { return false }
        // From the Actions key's top to the Hint key's: the picture less the corners' margins and a key.
        let room = h / px - 2 * Space.hud - (Wide.playKey + Space.line)
        return PlayRules.actionsDown(keys: keys.count + 1, room: room)
    }

    var body: some View {
        // The Actions stand-in as the corner key is (a phone's alone); the keys named, under them
        // across, at their left down.
        let corner = downBeside == nil
        RowLayout(gap: px * (down ? PlayRules.pad : PlayRules.actionsGap), pad: px * PlayRules.pad, open: open, down: down) {
            // The row is UI over the picture, marked once (STYLE.md, "Scanlines"): by its bubble, which
            // wraps every key and grows with them, and only while it shows; its keys mark nothing.
            PixelRoundRect(radius: PlayRules.actionsCorner, px: px).fill(theme.edgeDark.opacity(PlayRules.actionsShade))
                .uiScanlines(open > 0)
            if down { PlayKey(button: under, named: corner, marked: false).hidden() }
            ForEach(keys) { PlayKey(button: $0, nameLeading: down, marked: false) }
            if !down { PlayKey(button: under, named: corner, marked: false).hidden() }
        }
        .fixedSize()
        .offset(x: px * PlayRules.pad, y: -px * PlayRules.pad)
        .opacity(open)
        .allowsHitTesting(open >= 1)
        .accessibilityHidden(open < 1)
    }

    /// The bubble first, then the keys in order, Actions' stand-in at its end (last across, first
    /// down). Open, each key at its place; on the way, each between Actions' place and its own, the
    /// bubble growing from round Actions (leftward across, downward down).
    private struct RowLayout: SwiftUI.Layout {
        let gap: CGFloat
        let pad: CGFloat
        var open: CGFloat
        let down: Bool
        var animatableData: CGFloat {
            get { open }
            set { open = newValue }
        }

        func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
            let sizes = subviews.dropFirst().map { $0.sizeThatFits(.unspecified) }
            let along = gap * CGFloat(max(sizes.count - 1, 0)) + 2 * pad
            if down {
                return CGSize(width: (sizes.map(\.width).max() ?? 0) + 2 * pad, height: sizes.map(\.height).reduce(0, +) + along)
            }
            // Across, every key on one pitch (the widest name and the gap), Actions' centre the last.
            guard let last = sizes.last else { return .zero }
            let slot = sizes.dropLast().map(\.width).max() ?? last.width, n = CGFloat(sizes.count - 1)
            return CGSize(width: n * (slot + gap) + slot / 2 + last.width / 2 + 2 * pad,
                          height: (sizes.map(\.height).max() ?? 0) + 2 * pad)
        }

        func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
            let keys = Array(subviews.dropFirst()), sizes = keys.map { $0.sizeThatFits(.unspecified) }
            down ? placeDown(keys, sizes, in: bounds, subviews) : placeAcross(keys, sizes, in: bounds, subviews)
        }

        /// Across: Actions at the right, each other key centred a pitch (the widest name and the gap)
        /// further left than the one after it, so the centres are evenly spaced whatever the names.
        private func placeAcross(_ keys: [LayoutSubview], _ sizes: [CGSize], in bounds: CGRect, _ subviews: Subviews) {
            guard let last = sizes.last else { return }
            let home = bounds.maxX - pad - last.width / 2           // Actions' centre
            let slot = sizes.dropLast().map(\.width).max() ?? last.width, pitch = slot + gap
            let n = keys.count - 1
            var left = home - last.width / 2
            for (i, (k, size)) in zip(keys, sizes).enumerated() {
                let centre = home - CGFloat(n - i) * pitch * open
                left = min(left, centre - (i == n ? size.width : slot) / 2)
                k.place(at: CGPoint(x: centre, y: bounds.minY + pad), anchor: .top, proposal: ProposedViewSize(size))
            }
            let from = left - pad
            subviews.first?.place(at: CGPoint(x: from, y: bounds.minY), anchor: .topLeading,
                                  proposal: ProposedViewSize(width: bounds.maxX - from, height: bounds.height))
        }

        private func placeDown(_ keys: [LayoutSubview], _ sizes: [CGSize], in bounds: CGRect, _ subviews: Subviews) {
            let right = bounds.maxX - pad, home = bounds.minY + pad  // Actions' top, every key's right edge
            var y = home, foot = home, wide: CGFloat = 0
            for (k, size) in zip(keys, sizes) {
                let top = home + (y - home) * open
                foot = max(foot, top + size.height)
                wide = max(wide, size.width)
                k.place(at: CGPoint(x: right, y: top), anchor: .topTrailing, proposal: ProposedViewSize(size))
                y += size.height + gap
            }
            let lead = right - (sizes.first?.width ?? 0) - (wide - (sizes.first?.width ?? 0)) * open
            subviews.first?.place(at: CGPoint(x: lead - pad, y: bounds.minY), anchor: .topLeading,
                                  proposal: ProposedViewSize(width: bounds.maxX - lead + pad, height: foot + pad - bounds.minY))
        }
    }
}

/// A framed corner button on its way in or out (PlayPinch): `shown` 1 in place, 0 off its edge.
struct PinchSlide: ViewModifier {
    let shown: CGFloat
    let distance: CGFloat
    let fades: Bool
    func body(content: Content) -> some View {
        content
            .offset(x: fades ? 0 : distance * (1 - shown))
            .opacity(fades ? Double(shown) : 1)
    }
}

extension View {
    /// The phone's corner buttons on their way in or out (PlayPinch): the `order`th to move, off
    /// its `edge` (-1 left, 1 right) by half the window, which takes any corner button clear.
    func pinchSlide(_ buttons: PlayPinch.Buttons, order: Int, edge: CGFloat, window: CGSize, fades: Bool) -> some View {
        modifier(PinchSlide(shown: buttons.at(order), distance: edge * window.width / 2, fades: fades))
    }
}

/// Where play can pinch (PixelScale.canImmerse), until the player first has: the pinch out icon
/// and a line, centred in the band under the Framed game (never on the picture or the buttons).
struct PinchHint: View {
    @Environment(\.theme) private var theme
    let stage: PlayStage
    var body: some View {
        let p = stage.chromePicture
        PixelHStack(spacing: Space.gap) {
            PixelIcon("pinch-out", color: theme.amber)
            PixelText("Pinch out to fill the screen", face: .small, color: theme.cream)
                .lineLimit(1)
                .fixedSize()
        }
        .position(x: p.midX, y: (p.maxY + stage.window.height) / 2)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// VoiceOver's way between the pinch's two layouts (13 Dec 2026; wireframe 31, frame d):
/// where the pinch exists (PixelScale.canImmerse), a custom action on the game, "Fill the screen"
/// in Framed and "Show the buttons" in Immersive; `to` lands the layout as a pinch would. The
/// game is one element, named for the game, wherever it plays.
struct PinchActions: ViewModifier {
    let available: Bool
    let immersive: Bool
    var label = ""
    let to: (Bool) -> Void
    func body(content: Content) -> some View {
        content
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(label)
            .accessibilityActions {
                if available {
                    if immersive {
                        Button(Self.showButtonsWord) { to(false) }
                    } else {
                        Button(Self.fillWord) { to(true) }
                    }
                }
            }
    }

    // The words (the wireframe's, signed off 13 Dec 2026).
    static let fillWord = "Fill the screen"
    static let showButtonsWord = "Show the buttons"
}

/// Immersive's black: over the scene's glow behind the game, `amount` 0 (the glow as Behind the
/// game has it) to 1 (black).
struct PlayVeil: View {
    @Environment(\.theme) private var theme
    let amount: CGFloat
    var body: some View {
        theme.black.opacity(Double(min(max(amount, 0), 1))).ignoresSafeArea().allowsHitTesting(false)
    }
}

/// Pinch to immersive (11 Dec 2026): where PixelScale.canImmerse says so there are two
/// layouts, Framed and Immersive, and a pinch on the play surface is the only way between them (no button, not even
/// in the pause menu). `morph` runs 0 (Framed) to 1 (Immersive), a little past either while the
/// fingers push on; the picture scales live with it round the screen's centre, the buttons slide
/// and the glow fades with it, and on release it springs to a layout and lands crisp. The tunables
/// are `Wide.pinch…`.
enum PlayPinch {
    struct Zooms { let framed: CGFloat; let immersive: CGFloat }
    /// UserDefaults: the player's last layout on this device (Framed until they pinch out).
    static let immersiveKey = "playImmersive"
    /// UserDefaults: the player has pinched to the other layout once; the hint (PinchHint) is done.
    static let learntKey = "pinchLanded"

    /// The picture's scale at `morph`.
    static func scale(_ z: Zooms, morph: CGFloat) -> CGFloat { z.framed + (z.immersive - z.framed) * morph }

    /// Where a pinch that began at `from` has got to, its span now `ratio` of what it was as the
    /// pinch was recognised: the game's live size is its size then times `ratio`, so it stays
    /// under the fingers and reaches Immersive only when it really is that big; a little past
    /// either layout it stiffens.
    static func morph(from: CGFloat, ratio: CGFloat, _ z: Zooms) -> CGFloat {
        let reach = z.immersive - z.framed
        guard reach > 0 else { return from }
        let m = (scale(z, morph: from) * ratio - z.framed) / reach
        let k = Wide.pinchStretch
        if m > 1 { return 1 + k * tanh((m - 1) / k) }
        if m < 0 { return -k * tanh(-m / k) }
        return m
    }

    /// Where it lands as the fingers lift: the other layout once past `Wide.pinchCommit` of the
    /// way, or on a flick toward it; otherwise back where it began.
    static func lands(from immersive: Bool, morph: CGFloat, velocity: CGFloat) -> Bool {
        let toward = immersive ? 1 - morph : morph
        let flick = immersive ? -velocity : velocity
        if flick <= -Wide.pinchFlick { return immersive }
        if toward >= Wide.pinchCommit || (flick >= Wide.pinchFlick && toward >= Wide.pinchFlickLeast) { return !immersive }
        return immersive
    }

    /// How framed it is: 1 at Framed, 0 at Immersive.
    static func presence(_ morph: CGFloat) -> CGFloat { min(max(1 - morph, 0), 1) }

    /// The glow's black over the scene: eased at both ends, so it never starts or stops sharply.
    static func veil(_ morph: CGFloat) -> CGFloat {
        let t = min(max(morph, 0), 1)
        return t * t * (3 - 2 * t)
    }

    /// The buttons (11 Dec 2026). Out to Immersive they go with the game, tied to the
    /// fingers: `shown` is how framed the picture is, all four at its pace, gone as it reaches
    /// full size. Back to Framed they wait until the game has settled, then follow on: `shown`
    /// runs 0 to 1 over `Wide.pinchFollow`, each a step after the last and eased out.
    struct Buttons {
        var shown: CGFloat = 1
        var staggered = false
        /// The `order`th button's share of its way in (Menu, Actions, Settings, Hint).
        func at(_ order: Int) -> CGFloat {
            guard staggered else { return min(max(shown, 0), 1) }
            let lead = Wide.pinchStagger * CGFloat(order), span = 1 - Wide.pinchStagger * 3
            let t = min(max((shown - lead) / span, 0), 1)
            return 1 - (1 - t) * (1 - t) * (1 - t)
        }
    }
}

/// A play button as the wireframe draws it: a raised key, its icon, its name under it, or at its
/// left (`nameLeading`: a phone's Actions column), or none (`named` false: a phone's corners; Simon,
/// 13 Dec 2026), its name still spoken. The key and its name are one button (one tap path, touched
/// as at least 44 points); only the key goes down.
struct PlayKey: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let button: PlayButton
    var named = true
    var nameLeading = false
    /// Marked as UI over the picture (`uiScanlines`); not in the Actions row, whose bubble marks it.
    var marked = true
    @State private var pressed = false

    var body: some View {
        Button(action: { Sfx.play(.tap); button.action() }) {
            Group {
                if named && nameLeading {
                    PixelHStack(spacing: Space.gap) { name; key }
                } else {
                    PixelVStack(spacing: Space.row) {
                        key
                        if named { name }
                    }
                }
            }
            .contentShape(Rectangle().inset(by: -px * Space.panel))
        }
        .buttonStyle(PressTracking(pressed: $pressed))
        .accessibilityLabel(button.spoken ?? button.label)
        .uiScanlines(marked)
    }

    private var key: some View {
        PixelKeyFace(label: PixelIcon(button.icon, color: button.active ? theme.ink : theme.cream)
                        .pixels(width: Wide.playKey, height: Wide.playKey),
                     pressed: pressed, fill: button.active ? theme.amber : theme.raised, shadow: theme.edgeDark)
    }

    private var name: some View {
        PixelText(button.label, face: .small, color: theme.cream)
            .lineLimit(1)
            .fixedSize()
            .pixels(height: Wide.playLabel, alignment: nameLeading ? .center : .top)
    }
}

