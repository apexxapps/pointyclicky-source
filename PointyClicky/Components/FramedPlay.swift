// Android: components/PlayChrome.kt (PlayButton, PlayButtons alone; the framed chrome waits for the wide layouts through Twin, later: docs/ipad/PLAN.md, step 13)
import SwiftUI

// Play on an iPad on its side (docs/ipad/PLAN.md, step 8; docs/ipad/wireframes, frames 7 and 8):
// the game framed at Simon's 75% (PixelScale.framed), nothing over it, the iPhone's glow round it
// and its buttons in the border. Immersive: Menu and Controls down the left, Actions and Hint
// down the right, level with the picture's top and bottom. Assisted (NudgeAI open): the game a
// crisp size down on the left, Menu, Controls, Type and Actions in a row under it, NudgeAI's
// panel beside it. Everything else (what each button does, the trackpad, the hints) is the
// iPhone's PlayView, which asks PlayStage where things go.

/// Where play's pieces go in a window: the picture's scale and frame, and whether this is the
/// framed play (an iPad on its side) or the phone's (the game filling the height, PixelScale.fill).
struct PlayStage {
    let window: CGSize
    /// Points per game pixel.
    let scale: CGFloat
    let picture: CGRect
    let framed: Bool
    let assisted: Bool
    /// A big screen upright: the Adventure Deck (docs/ipad/wireframes, frame 10;
    /// Components/Deck.swift), the game in the upper half and the deck in the lower.
    var deck = false
    /// The deck: the upper half (the game's, where Menu and Controls open), the housing in the
    /// lower, its strip of buttons, and the surface under them (the trackpad, or a job in its place).
    var upper: CGRect = .zero
    var housing: CGRect = .zero
    var strip: CGRect = .zero
    var deckArea: CGRect = .zero
    /// Assisted: NudgeAI's panel, its top level with the picture's, as tall as the game and its row.
    var panel: CGRect = .zero
    /// Assisted: the row of buttons under the game.
    var row: CGRect = .zero
    /// The space either side of the picture (the phone's corner buttons sit centred in it).
    var gutter: CGFloat { (window.width - picture.width) / 2 }
    /// A big screen's play, framed or over the deck: NudgeAI is a companion beside the running
    /// game (it never pauses it), and the trackpad has the phone's speed (TouchLayer.speed).
    var bigScreen: Bool { framed || deck }
}

/// PlayView's reader: the window, laid out as a PlayStage. Framed when the window is a big
/// screen's (PixelScale.isBig) and as wide as the wide layout; over the Adventure Deck when it's
/// a big screen's held upright with room for the deck; otherwise the phone's, as ever.
struct PlayStageReader<Content: View>: View {
    @Environment(\.px) private var px
    @Environment(\.layout) private var layout
    @Environment(\.displayScale) private var displayScale
    let native: CGSize
    /// NudgeAI is open: beside the game when framed.
    let assisted: Bool
    /// Told whether play is a big screen's (PlayStage.bigScreen), as it starts and whenever that
    /// changes (turning the iPad).
    var bigScreen: (Bool) -> Void = { _ in }
    @ViewBuilder let content: (PlayStage) -> Content

    var body: some View {
        GeometryReader { geo in
            let stage = stage(in: geo.size)
            content(stage)
                .background(HingeWatcher())     // the Duo's fold, for the deck's band (Fold)
                .onChange(of: stage.bigScreen, initial: true) { _, now in bigScreen(now) }
        }
    }

    private func stage(in window: CGSize) -> PlayStage {
        func centred(_ size: CGSize) -> CGRect {
            CGRect(origin: CGPoint(x: snap((window.width - size.width) / 2), y: snap((window.height - size.height) / 2)), size: size)
        }
        if layout != .wide, PixelScale.isBig(window), window.height > window.width, let deck = deck(in: window) { return deck }
        guard layout == .wide, PixelScale.isBig(window) else {
            // The phone's: filling the height, a crisp step down where that leaves no room beside it
            // for the corner buttons (PixelScale.besideButtons).
            let s = PixelScale.besideButtons(PixelScale.fill(native: native, in: window), native: native, in: window,
                                             room: px * (Space.hudButton + 2 * Space.tight), displayScale: displayScale)
            return PlayStage(window: window, scale: s, picture: centred(sized(s)), framed: false, assisted: false)
        }
        let s = PixelScale.framed(native: native, in: window, displayScale: displayScale, stepsDown: assisted ? 1 : 0)
        let size = sized(s)
        guard assisted else { return PlayStage(window: window, scale: s, picture: centred(size), framed: true, assisted: false) }
        let margin = px * Wide.playMargin
        let rowHeight = px * Wide.playButton
        let block = size.height + px * Wide.playRowGap + rowHeight
        let top = snap((window.height - block) / 2)
        let picture = CGRect(origin: CGPoint(x: margin, y: top), size: size)
        return PlayStage(window: window, scale: s, picture: picture, framed: true, assisted: true,
                         panel: CGRect(x: picture.maxX + margin, y: top, width: window.width - picture.maxX - 2 * margin, height: block),
                         row: CGRect(x: picture.minX, y: top + block - rowHeight, width: size.width, height: rowHeight))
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
        let surfaceHeight = min(room - stripHeight - step * 3, (TouchLayer.phoneReach * Wide.deckReach).rounded())
        guard surfaceHeight >= px * Wide.deckLeast else { return nil }
        let housingHeight = snap(stripHeight + surfaceHeight + step * 3)
        let housing = CGRect(x: x, y: snap(window.height - half + step + (room - housingHeight) / 2), width: size.width, height: housingHeight)
        let inside = housing.insetBy(dx: step, dy: step)
        let strip = CGRect(x: inside.minX, y: inside.minY, width: inside.width, height: stripHeight)
        let surface = CGRect(x: inside.minX, y: strip.maxY + step, width: inside.width, height: inside.maxY - strip.maxY - step)
        return PlayStage(window: window, scale: s, picture: picture, framed: false, assisted: false, deck: true,
                         upper: CGRect(x: 0, y: 0, width: window.width, height: half), housing: housing, strip: strip, deckArea: surface)
    }

    private func sized(_ s: CGFloat) -> CGSize { CGSize(width: native.width * s, height: native.height * s) }
    /// On a whole screen pixel, so the picture's pixels stay crisp.
    private func snap(_ v: CGFloat) -> CGFloat { (v * displayScale).rounded(.down) / displayScale }
}

/// One of play's buttons in the border: what it shows, what it's called, what it does.
/// Play's buttons, as PlayView.playButtons lists them once for every screen.
struct PlayButtons {
    let menu: PlayButton
    let controls: PlayButton?
    let type: PlayButton
    let actions: PlayButton
    let hint: PlayButton?
    /// The actions' tray: Quicksave, Quickload, Skip, where the game has them.
    let tray: [PlayButton]
}

struct PlayButton: Identifiable {
    var id: String { label }
    let icon: String
    let label: String
    /// Lit in the game's accent (the open tray's close; the bulb when you seem stuck).
    var active = false
    /// Lit and blinking slowly, like a cursor (the bulb when you seem stuck; steady with Reduce Motion).
    var blink = false
    /// Said out loud, when it's more than the label.
    var spoken: String? = nil
    let action: () -> Void
}

/// The buttons round the framed game, and NudgeAI's panel beside it when assisted. Lays itself
/// out over the whole window; only the buttons and the panel take touches (the rest is the trackpad).
struct FramedPlayChrome<Panel: View>: View {
    @Environment(\.px) private var px
    let stage: PlayStage
    let menu: PlayButton
    let controls: PlayButton?
    let type: PlayButton
    let actions: PlayButton
    let hint: PlayButton?
    /// The actions' tray (Quicksave, Quickload, Skip), shown while it's open. Type is its own
    /// button: the tray's last immersive, in the row assisted.
    let tray: [PlayButton]
    let trayOpen: Bool
    @ViewBuilder let panel: Panel

    var body: some View {
        let p = stage.picture
        ZStack(alignment: .topLeading) {
            if stage.assisted {
                let row = [menu] + (controls.map { [$0] } ?? []) + [type, actions] + (trayOpen ? tray : [])
                HStack(alignment: .top, spacing: 0) {
                    ForEach(row) { PlayKey(button: $0).frame(maxWidth: .infinity) }
                }
                .frame(width: stage.row.width, height: stage.row.height, alignment: .top)
                .offset(x: stage.row.minX, y: stage.row.minY)
                panel
                    .frame(width: stage.panel.width, height: stage.panel.height, alignment: .top)
                    .offset(x: stage.panel.minX, y: stage.panel.minY)
                    .transition(.move(edge: .trailing).combined(with: .opacity))
            } else {
                column(top: [menu], bottom: controls)
                    .frame(width: p.minX, height: p.height)
                    .offset(x: 0, y: p.minY)
                column(top: [actions] + (trayOpen ? tray + [type] : []), bottom: hint)
                    .frame(width: stage.window.width - p.maxX, height: p.height)
                    .offset(x: p.maxX, y: p.minY)
            }
        }
        .frame(width: stage.window.width, height: stage.window.height, alignment: .topLeading)
        .animation(.easeOut(duration: 0.18), value: trayOpen)
    }

    /// One side's buttons: from the picture's top down, and one standing on its bottom edge.
    private func column(top: [PlayButton], bottom: PlayButton?) -> some View {
        PixelVStack(spacing: Space.row) {
            ForEach(top) { PlayKey(button: $0).transition(.move(edge: .top).combined(with: .opacity)) }
            Spacer(minLength: 0)
            if let bottom { PlayKey(button: bottom) }
        }
    }
}

/// A play button as the wireframe draws it: a raised key, its icon, its name under it.
struct PlayKey: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let button: PlayButton

    var body: some View {
        PixelVStack(spacing: Space.row) {
            PhaseAnimator(button.blink && !reduceMotion ? [true, false] : [button.active || button.blink]) { lit in
                Button(action: { Sfx.play(.tap); button.action() }) {
                    PixelIcon(button.icon, color: lit ? theme.ink : theme.cream)
                        .pixels(width: Wide.playKey, height: Wide.playKey)
                }
                .buttonStyle(PixelKey(fill: lit ? theme.amber : theme.raised, shadow: theme.edgeDark))
            } animation: { _ in .linear(duration: 0.8) }
            PixelText(button.label, face: .small, color: theme.cream)
                .lineLimit(1)
                .fixedSize()
                .pixels(height: Wide.playLabel, alignment: .top)
        }
        // The key and its name are one button, touched as at least 44 points.
        .contentShape(Rectangle().inset(by: -px * Space.panel))
        .onTapGesture { Sfx.play(.tap); button.action() }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(button.spoken ?? button.label)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { button.action() }
    }
}
