// Android: none yet (the wide layouts reach Android through Twin, later: docs/ipad/PLAN.md, step 13)
import SwiftUI

// Play on a big screen upright: the Adventure Deck (docs/ipad/PLAN.md, step 8; docs/ipad/wireframes,
// frames 10 and 28), a little retro computer (Simon, 9 and 10 Dec 2026). A strict 50/50 split
// (PlayStageReader.deck): the game alone in the upper half, a clear band across the middle (the
// opened iPhone Duo's fold), and in the lower half one housing, the base of a laptop: the
// toolbar, and under it the surface. Its language (frame 28): dialogs interrupt the adventure, so
// they open upstairs over the game, dimmed, with a purple title bar and a way out (the pause
// menu, Controls, confirmations, Rewind: PlayView.upstairs); modes help you play, so they take
// the surface's place downstairs with no window chrome, the game in full view: the trackpad
// (the iPhone's two-button trackpad given its own place: TouchLayer covers the surface alone, the
// only way to point and click; the game's half, the band and the toolbar's gaps take no touch,
// Simon 11 Dec 2026; the surface only draws what the fingers do), the keyboard (Type), NudgeAI
// (Hint) and the actions. The toolbar says which is which: Menu and Controls push buttons on the
// left, a separator, Type, Actions and Hint toggles on the right, lit while on, tapped again
// back to the trackpad. The halves keep their own state: a dialog over a mode leaves the mode as
// it was, though the deck takes no game input while the dialog is up. The game never moves.

/// What the deck is for at the moment.
enum DeckJob: Equatable { case pad, hint, type, actions }

/// The fingers on the deck, as the trackpad tells them (TouchLayer.contact), kept apart from
/// PlayView so a moving finger redraws the deck alone. Places are in the pad's own space (the
/// trackpad's TouchLayer covers the pad alone, so it reports them there).
@Observable @MainActor
final class DeckFeel {
    /// The pad, in the window's space (DeckChrome sets it; its size bounds the fingers).
    var area: CGRect = .zero
    /// The fingers down on the pad now.
    private(set) var fingers: [CGPoint] = []
    /// The dimple left as the finger lifted, fading.
    private(set) var lifted: Moment?
    /// A left click's ring.
    private(set) var ripple: Moment?
    /// A right click's two small dimples.
    private(set) var pair: Moment?
    /// Touches that ended on the pad (the first-use line goes after a few).
    private(set) var touches = 0
    /// Dev (`deck:ripple` in -steps-live): the ripple held at a step, for a screenshot mid-ring.
    var heldStep: Int?
    private var onPad = false

    struct Moment { let at: [CGPoint]; let when: Date }

    /// Something is still on its way out (the timeline runs only then: nothing loops).
    var moving: Bool { lifted != nil || ripple != nil || pair != nil }

    func take(_ contact: TouchLayer.TouchContact) {
        switch contact {
        case .fingers(let all):
            fingers = all.filter(onSurface)
            if !fingers.isEmpty { onPad = true; lifted = nil }
        case .lifted:
            if let f = fingers.first { lifted = Moment(at: [f], when: .now); clear(\.lifted, after: DeckSurface.fade) }
            if onPad { touches += 1 }
            fingers = []; onPad = false
        case .click(let button, let places):
            let inside = places.filter(onSurface)
            guard !inside.isEmpty else { return }
            let m = Moment(at: inside, when: .now)
            if button == .right { pair = m; clear(\.pair, after: DeckSurface.fade) }
            else { ripple = m; clear(\.ripple, after: DeckSurface.rippleTime) }
        }
    }

    #if DEBUG
    /// Dev: a finger held at the pad's middle (`deck:dimple`), a click's ring held there
    /// (`deck:ripple`), or the pad at rest again (`deck:rest`).
    func hold(_ what: String) {
        let mid = CGPoint(x: area.width / 2, y: area.height / 2)
        fingers = []; ripple = nil; heldStep = nil
        switch what {
        case "dimple": fingers = [mid]
        case "ripple": heldStep = 2; ripple = Moment(at: [mid], when: .now)      // the ring alone, mid-spread
        default: lifted = nil
        }
    }
    #endif

    /// A finger still on the pad (one that slid off it keeps steering, but isn't drawn).
    private func onSurface(_ p: CGPoint) -> Bool { CGRect(origin: .zero, size: area.size).contains(p) }

    /// That moment goes once it has played, unless a newer one has taken its place.
    private func clear(_ key: ReferenceWritableKeyPath<DeckFeel, Moment?>, after seconds: Double) {
        let mine = self[keyPath: key]?.when
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard let self, heldStep == nil, self[keyPath: key]?.when == mine else { return }
            self[keyPath: key] = nil
        }
    }
}

/// The deck as the trackpad: a sunken surface with a field of single-pixel dots. Under the
/// finger the dots grow (a pixel, a cross, a square, a rounded blob), never brighter, and shrink
/// back on lift; a tap is a ring of bigger dots spreading out from where it was, then gone; a
/// two-finger tap two small swells (9 Dec 2026, from Grok's working field: "dots, not
/// lines, and no change in brightness and glow, just a change in dot size"). Nothing loops or
/// blinks; with Reduce Motion the ring is skipped (the haptic, TouchLayer's, stays). The first
/// time, a line says how it works, until a few touches.
struct DeckSurface: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let feel: DeckFeel
    /// The keyboard or the actions are in the trackpad's place: the surface's rim stays, its dots
    /// and its first-use line don't.
    var busy = false
    /// The first-use line has gone for good.
    @AppStorage(DeckSurface.learntKey) private var learnt = false
    static let learntKey = "deckLearnt"
    /// After this many touches on the pad the first-use line fades.
    static let learnAfter = 3
    /// The steps a lifted dimple and a two-finger tap's fade in.
    static let fadeSteps = 3
    /// How long they take to fade, in `fadeSteps` steps.
    static let fade: Double = Double(fadeSteps) * Wide.deckRippleStep
    static let rippleTime: Double = Double(Wide.deckRippleSteps) * Wide.deckRippleStep

    var body: some View {
        TimelineView(.animation(minimumInterval: Wide.deckRippleStep, paused: busy || !feel.moving || feel.heldStep != nil)) { timeline in
            Canvas { ctx, size in if !busy { draw(&ctx, size: size, now: timeline.date) } }
        }
        .padding(px * Space.line)
        .background(RoundPanel(radius: Int(Wide.deckCorner), fill: theme.ink))
        .clipShape(PixelRoundRect(radius: Int(Wide.deckCorner), px: px))
        .overlay(alignment: .bottom) {
            if !learnt, !busy {
                PixelText("Slide to move · Tap to click · Two-finger tap to right-click", face: .small, color: theme.muted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .padding(px * Space.screen)
                    .transition(.opacity)
            }
        }
        .animation(.easeOut(duration: 0.8), value: learnt)
        .onChange(of: feel.touches) { _, n in if n >= Self.learnAfter { learnt = true } }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    // MARK: Drawing, on the deck's own pixel grid

    private func draw(_ ctx: inout GraphicsContext, size: CGSize, now: Date) {
        // Each touch's swell at a distance d (in pixels): 0 (a plain dot) to 1 (the biggest).
        var swells: [(CGPoint, (CGFloat) -> Double)] = []
        let r = Wide.deckDimple
        let under = { (strength: Double, radius: CGFloat) in { (d: CGFloat) in strength * exp(-Double(d * d) / (2 * Double(radius * radius) / 3.5)) } }
        for f in feel.fingers { swells.append((f, under(1, r))) }
        if let l = feel.lifted, feel.fingers.isEmpty, let p = l.at.first {
            swells.append((p, under(fading(since: l.when, now: now), r)))
        }
        if let pair = feel.pair {
            let a = fading(since: pair.when, now: now)
            for p in pair.at { swells.append((p, under(a * 0.7, r / 2))) }
        }
        if let rip = feel.ripple, !reduceMotion, let p = rip.at.first {
            let step = feel.heldStep ?? max(0, Int(now.timeIntervalSince(rip.when) / Wide.deckRippleStep))
            if step < Wide.deckRippleSteps {
                let last = CGFloat(max(Wide.deckRippleSteps - 1, 1))
                let radius = r * (0.4 + CGFloat(step) / last)
                let strength = 0.75 * (1 - Double(step) / Double(Wide.deckRippleSteps))
                let band = Double(Wide.deckRingBand)
                swells.append((p, { d in let off = Double(d - radius); return strength * exp(-off * off / (2 * band * band)) }))
            }
        }
        dots(&ctx, size: size, swells: swells.map { (CGPoint(x: $0.0.x / px, y: $0.0.y / px), $0.1) })
    }

    /// 1, then down in `fadeSteps` steps to nothing.
    private func fading(since: Date, now: Date) -> Double {
        let step = max(0, Int(now.timeIntervalSince(since) / Wide.deckRippleStep))   // a paused timeline's date may be older
        return max(0, 1 - Double(step) / Double(DeckSurface.fadeSteps))
    }

    /// The dot shapes, smallest to biggest, in pixels round the dot's own pixel: one pixel,
    /// a cross, a square, a rounded blob. Odd sizes, so every dot stays centred on its place.
    private static let shapes: [[(Int, Int)]] = [
        [(0, 0)],
        [(0, -1), (-1, 0), (0, 0), (1, 0), (0, 1)],
        (-1...1).flatMap { i in (-1...1).map { (i, $0) } },
        (-2...2).flatMap { i in (-2...2).compactMap { abs(i) + abs($0) <= 3 ? (i, $0) : nil } },
    ]

    /// The field: a dot every few pixels, each as big as the strongest swell on it says; one
    /// colour throughout, never brighter.
    private func dots(_ ctx: inout GraphicsContext, size: CGSize, swells: [(CGPoint, (CGFloat) -> Double)]) {
        var path = Path()
        let step = Int(Wide.deckDots), w = Int(size.width / px), h = Int(size.height / px)
        let top = Double(Self.shapes.count - 1)
        for y in stride(from: step / 2, to: h, by: step) {
            for x in stride(from: step / 2, to: w, by: step) {
                var t = 0.0
                for (p, swell) in swells { t = max(t, swell(hypot(CGFloat(x) - p.x, CGFloat(y) - p.y))) }
                for (dx, dy) in Self.shapes[min(Int(top), Int((t * (top + 0.4)).rounded()))] {
                    path.addRect(CGRect(x: CGFloat(x + dx) * px, y: CGFloat(y + dy) * px, width: px, height: px))
                }
            }
        }
        ctx.fill(path, with: .color(theme.muted.opacity(0.55)))
    }
}

/// The deck, one housing in the lower half: the toolbar, and under it the surface, the trackpad
/// or a mode in its place, laid out over the whole window (only the buttons and the modes take
/// touches; the trackpad is TouchLayer's, over the surface alone).
struct DeckChrome<Mode: View>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let stage: PlayStage
    /// The toolbar: the push buttons that open a dialog (Menu, Controls), then the mode toggles.
    let push: [PlayButton]
    let modes: [PlayButton]
    let job: DeckJob
    /// A dialog is up: the deck keeps its mode but takes no game input.
    let held: Bool
    /// The toolbar takes no touch either: every dialog but the two its own buttons open (PlayView.toolbarHeld).
    let toolbarHeld: Bool
    let feel: DeckFeel
    /// The mode's own view, in the surface's place, filling it (nothing for the trackpad).
    @ViewBuilder let content: Mode

    var body: some View {
        let surface = stage.deckArea
        let count = CGFloat(push.count + modes.count)
        ZStack(alignment: .topLeading) {
            RoundPanel(radius: Int(Wide.deckHousingCorner), fill: theme.panel, sunken: false)
                .frame(width: stage.housing.width, height: stage.housing.height)
                .offset(x: stage.housing.minX, y: stage.housing.minY)
                .allowsHitTesting(false)
            // Five across, evenly; one quiet rule between the push buttons and the toggles.
            HStack(alignment: .top, spacing: 0) {
                ForEach(push + modes) { PlayKey(button: $0).frame(maxWidth: .infinity) }
            }
            .frame(width: stage.strip.width, height: stage.strip.height, alignment: .top)
            .allowsHitTesting(!toolbarHeld)
            .overlay(alignment: .topLeading) {
                if !push.isEmpty, !modes.isEmpty {
                    Rectangle().fill(theme.edgeLight)
                        .frame(width: px * Space.line, height: px * Wide.playKey)
                        .offset(x: (stage.strip.width * CGFloat(push.count) / count).rounded(), y: 0)
                }
            }
            .offset(x: stage.strip.minX, y: stage.strip.minY)
            DeckSurface(feel: feel, busy: job != .pad)
                .frame(width: surface.width, height: surface.height)
                .offset(x: surface.minX, y: surface.minY)
            if job != .pad {
                content
                    .pad(job == .hint ? 0 : job == .type ? Space.row : Space.panel)
                    .frame(width: surface.width, height: surface.height)
                    .clipped()              // the surface's footprint: never over the band or the game
                    .offset(x: surface.minX, y: surface.minY)
                    .allowsHitTesting(!held)
                    .transition(.opacity)
            }
        }
        .frame(width: stage.window.width, height: stage.window.height, alignment: .topLeading)
        .animation(.easeOut(duration: 0.15), value: job)
        .onChange(of: surface, initial: true) { _, now in feel.area = now }
    }
}

/// The deck as the Type keyboard: TypeBox's field and keys across the whole surface, a real
/// alternative to the trackpad: the keys as wide as ten across allow (a whole pixel, odd or even)
/// and the rows as tall as the surface allows up to Wide.deckKeyTallest, no panel of their own.
struct DeckKeyboard: View {
    @Environment(\.px) private var px
    let field: TypeField
    var busy = false
    let press: (TypeKey) -> Void

    var body: some View {
        GeometryReader { geo in
            let key = ((geo.size.width / px) / TypeBox.keysAcross).rounded(.down)
            let high = (geo.size.height / px).rounded(.down) - Space.row
            let row = min((high / CGFloat(TypeKeys.rowCount + 1)).rounded(.down), Wide.deckKeyTallest)
            let keys = TypeKeys(field: field, busy: busy, key: key, row: row, press: press)
            VStack(spacing: px * Space.row) {
                keys.fieldRow
                keys.keyRows
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
    }
}

/// The deck as the tray's actions: three equal, substantial keys filling the surface
/// (Quicksave, Quickload, Skip, where the game has them), each the app's own pixel icon in one
/// colour over its name.
struct DeckActions: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let actions: [PlayButton]
    /// The longest name's width in the display capitals (measured), to choose one face for all three.
    @State private var longest: CGFloat = 0

    var body: some View {
        GeometryReader { geo in
            let gap = px * Space.panel
            let key = ((geo.size.width - gap * CGFloat(actions.count - 1)) / CGFloat(max(actions.count, 1)) / px).rounded(.down) * px
            // The display capitals where every name fits with room either side, the small ones on all
            // three where not (a mini, a Duo): one face across the row.
            let face: PixelFace = longest + gap * 2 <= key ? .display : .ui
            HStack(spacing: gap) {
                ForEach(actions) { a in
                    Button { Sfx.play(.tap); a.action() } label: {
                        PixelVStack(spacing: Space.panel) {
                            PixelIcon(a.icon, color: theme.cream, scale: 2)
                            PixelText(a.label.uppercased(), face: face, color: theme.cream).fixedSize()
                        }
                        .frame(width: key, height: geo.size.height - px * Space.line)
                    }
                    .buttonStyle(PixelKey(fill: theme.raised, shadow: theme.edgeDark))
                    .accessibilityLabel(a.spoken ?? a.label)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .top)
        }
        .background {
            let name = actions.map(\.label).max { $0.count < $1.count } ?? ""
            PixelText(name.uppercased(), face: .display).fixedSize().hidden()
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { longest = $0 }
        }
    }
}
