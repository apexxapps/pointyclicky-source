// Android: components/Deck.kt, the casting deck only (DeckFeel, DeckSurface, DeckActions; android/DECISIONS.md, 31 Dec 2026); the wide layouts reach Android through Twin later (docs/ipad/PLAN.md, step 13)
import SwiftUI

// Play on a big screen upright: the Adventure Deck (docs/ipad/PLAN.md, step 8; docs/ipad/wireframes,
// frames 10 and 28), a little retro computer (Simon, 9 and 10 Dec 2026). A strict 50/50 split
// (PlayStageReader.deck): the game alone in the upper half, a clear band across the middle (the
// opened iPhone Duo's fold), and in the lower half one housing, the base of a laptop: the
// toolbar, and under it the surface. Its language (frame 28): dialogs interrupt the adventure, so
// they open upstairs over the game, dimmed, with a purple title bar and a way out (the pause
// menu, confirmations, Rewind: PlayView.upstairs); modes help you play, so they take
// the surface's place downstairs with no window chrome, the game in full view: the trackpad
// (the iPhone's two-button trackpad given its own place: TouchLayer covers the surface alone, the
// only way to point and click; the game's half, the band and the toolbar's gaps take no touch,
// Simon 11 Dec 2026; the surface only draws what the fingers do), Settings (the cog: the mixer,
// the screen and Controls, at the deck's own size; wireframe 31, frame e), the keyboard (Type),
// NudgeAI (Hint) and the actions. The toolbar says which is which: Menu on the left (lit while
// its menu is up, tapped again it resumes: it toggles as the rest do, Simon 13 Dec 2026), a separator, Settings, Type, Actions and Hint toggles on the right, lit while on, tapped again
// back to the trackpad. The halves keep their own state: a dialog over a mode leaves the mode as
// it was, though the deck takes no game input while the dialog is up. The game never moves.

/// What the deck is for at the moment.
enum DeckJob: Equatable { case pad, settings, hint, type, actions, fight }

/// The fingers on the deck, as the trackpad tells them (TouchLayer.contact), kept apart from
/// PlayView so a moving finger redraws the deck alone. Places are in the pad's own space (the
/// trackpad's TouchLayer covers the pad alone, so it reports them there). Besides the fingers it
/// keeps the buttons the GAME got (docs/DESIGN.md, "Each button felt and seen"): each click's ring
/// (either button; a double click two clicks, so two rings), and whether a button is held (a glow
/// under the finger).
@Observable @MainActor
final class DeckFeel {
    /// The pad, in the window's space (DeckChrome sets it; its size bounds the fingers).
    var area: CGRect = .zero
    /// The fingers down on the pad now.
    private(set) var fingers: [CGPoint] = []
    /// The dimple left as the finger lifted, fading.
    private(set) var lifted: Moment?
    /// The clicks' rings still spreading, one per click, either button (they look the same).
    private(set) var ripples: [Moment] = []
    /// A button held down: a glow under the finger, moving with it.
    private(set) var held = false
    /// Touches that ended on the pad (the first-use line goes after a few).
    private(set) var touches = 0
    /// Dev (`deck:<look>` in -steps-live): the looks drawn as at this moment, held still for a screenshot.
    private(set) var frozen: Date?
    private var onPad = false

    /// Where the mouse's effects are drawn: one finger's place, or two fingers' midpoint (the mouse,
    /// not the fingers: a two-finger tap is one right click, a two-finger hold one glow).
    var point: CGPoint? {
        guard let a = fingers.first else { return nil }
        guard fingers.count >= 2 else { return a }
        let b = fingers[1]
        return CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
    }

    struct Moment { let at: CGPoint; let when: Date }

    /// Something is showing or on its way out (the timeline runs only then: nothing loops).
    var moving: Bool { lifted != nil || !ripples.isEmpty || held }

    func take(_ contact: TouchLayer.TouchContact) {
        switch contact {
        case .fingers(let all):
            fingers = all.filter(onSurface)
            if point != nil { onPad = true; lifted = nil }
        case .lifted:
            if fingers.count == 1, let f = fingers.first { lifted = Moment(at: f, when: .now); clearLifted() }
            if onPad { touches += 1 }
            fingers = []; onPad = false
        case .click(_, let places):
            // One ring per click, either button; two fingers' right click one ring, at their midpoint.
            let inside = places.filter(onSurface)
            guard !inside.isEmpty else { return }
            let mid = CGPoint(x: inside.map(\.x).reduce(0, +) / CGFloat(inside.count), y: inside.map(\.y).reduce(0, +) / CGFloat(inside.count))
            ripples.append(Moment(at: mid, when: .now))
            clearRipples()
        case .down:
            held = true
        case .up:
            held = false
        }
    }

    #if DEBUG
    /// Dev: a look held at the pad's middle for a screenshot: `dimple` (a finger), `ripple` (a click's
    /// ring), `double` (a double click's two rings), `right` (a hold that right-clicked: the finger and
    /// the ring), `held` (a button held: the glow), or `rest`.
    func hold(_ what: String) {
        let mid = CGPoint(x: area.width / 2, y: area.height / 2), now = Date.now
        let ago = { (steps: Int) in Moment(at: mid, when: now.addingTimeInterval(-Double(steps) * Wide.deckRippleStep)) }
        fingers = []; ripples = []; held = false; lifted = nil
        frozen = now
        switch what {
        case "dimple": fingers = [mid]
        case "ripple": ripples = [ago(2)]
        case "double": ripples = [ago(4), ago(1)]
        case "right": fingers = [mid]; ripples = [ago(2)]
        case "held": fingers = [mid]; held = true
        default: frozen = nil
        }
    }
    #endif

    /// A finger still on the pad (one that slid off it keeps steering, but isn't drawn).
    private func onSurface(_ p: CGPoint) -> Bool { CGRect(origin: .zero, size: area.size).contains(p) }

    /// The lifted dimple goes once it has faded, unless a newer one has taken its place.
    private func clearLifted() {
        let mine = lifted?.when
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(DeckSurface.fade))
            guard let self, frozen == nil, lifted?.when == mine else { return }
            lifted = nil
        }
    }

    /// Each ring goes once it has spread out.
    private func clearRipples() {
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(DeckSurface.rippleTime))
            guard let self, frozen == nil else { return }
            ripples.removeAll { Date.now.timeIntervalSince($0.when) >= DeckSurface.rippleTime }
        }
    }
}

/// The deck as the trackpad: a sunken surface with a field of single-pixel dots. Under the
/// finger the dots grow (a pixel, a cross, a square, a rounded blob), never brighter, and shrink
/// back on lift (9 Dec 2026, from Grok's working field: "dots, not lines, and no change in
/// brightness and glow, just a change in dot size"). In the same field and colour, its shapes and
/// sizes alone saying which (30 Dec 2026: "subtle"), exactly four things (docs/DESIGN.md,
/// "Each button felt and seen"): a finger's dimple, following it; a click's ring spreading out in
/// `deckRippleSteps` steps (a double click two, one per click); the same ring for a right click; and
/// while a button is held a glow under the finger, moving with it. Nothing loops or blinks; with
/// Reduce Motion the rings are skipped (the haptic, TouchLayer's, stays). The first time, a line
/// says how it works, until a few touches.
struct DeckSurface: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let feel: DeckFeel
    /// The keyboard or the actions are in the trackpad's place: the surface's rim stays, its dots
    /// and its first-use line don't.
    var busy = false
    /// Its round corners, in pixels (the deck's own, casting too).
    var corner = Wide.deckCorner
    /// The game's Hold action (HoldAction), watched: the first-use line says what a hold does in it.
    @AppStorage private var holdLeft: Bool
    init(feel: DeckFeel, busy: Bool = false, corner: CGFloat = Wide.deckCorner, game: String) {
        self.feel = feel; self.busy = busy; self.corner = corner; _holdLeft = HoldActionSteps.stored(game)
    }
    /// The first-use line has gone for good.
    @AppStorage(DeckSurface.learntKey) private var learnt = false
    static let learntKey = "deckLearnt"
    /// After this many touches on the pad the first-use line fades.
    static let learnAfter = 3
    /// The steps a lifted dimple fades in.
    static let fadeSteps = 3
    /// How long it takes to fade, in `fadeSteps` steps.
    static let fade: Double = Double(fadeSteps) * Wide.deckRippleStep
    static let rippleTime: Double = Double(Wide.deckRippleSteps) * Wide.deckRippleStep

    var body: some View {
        TimelineView(.animation(minimumInterval: Wide.deckRippleStep, paused: busy || !feel.moving || feel.frozen != nil)) { timeline in
            Canvas { ctx, size in if !busy { draw(&ctx, size: size, now: feel.frozen ?? timeline.date) } }
        }
        .padding(px * Space.line)
        .background(RoundPanel(radius: Int(corner), fill: theme.ink))
        .clipShape(PixelRoundRect(radius: Int(corner), px: px))
        .overlay(alignment: .bottom) {
            if !learnt, !busy {
                PixelText("Slide to move · Tap to click · " + HoldActionSteps.holdShort(left: holdLeft), face: .small, color: theme.muted)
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
        // Each touch's swell at a distance d (in pixels): 0 (a plain dot) to 1 (the biggest), all in
        // the field's colour.
        var field: [(CGPoint, (CGFloat) -> Double)] = []
        let r = Wide.deckDimple
        let band = Double(Wide.deckRingBand)
        let under = { (strength: Double, radius: CGFloat) in { (d: CGFloat) in strength * exp(-Double(d * d) / (2 * Double(radius * radius) / 3.5)) } }
        let ring = { (strength: Double, radius: CGFloat) in { (d: CGFloat) in let off = Double(d - radius); return strength * exp(-off * off / (2 * band * band)) } }
        // A button held: a glow under the finger (two fingers', at their midpoint), wider and softer
        // than the dimple, moving with it on a drag.
        if feel.held, let p = feel.point {
            field.append((p, under(Wide.deckGlow, r * Wide.deckGlowWide)))
        } else if feel.fingers.count == 1, let f = feel.fingers.first {
            // One finger's dimple; two fingers (a right button, or a pinch) leave no mark of their own.
            field.append((f, under(1, r)))
        }
        if let l = feel.lifted, feel.fingers.isEmpty {
            field.append((l.at, under(fading(since: l.when, now: now), r)))
        }
        // A click, either button: a ring spreading out, one per click.
        if !reduceMotion {
            for rip in feel.ripples {
                let step = max(0, Int(now.timeIntervalSince(rip.when) / Wide.deckRippleStep))
                guard step < Wide.deckRippleSteps else { continue }
                let last = CGFloat(max(Wide.deckRippleSteps - 1, 1))
                field.append((rip.at, ring(0.75 * (1 - Double(step) / Double(Wide.deckRippleSteps)), r * (0.4 + CGFloat(step) / last))))
            }
        }
        let scale = { (s: [(CGPoint, (CGFloat) -> Double)]) in s.map { (CGPoint(x: $0.0.x / px, y: $0.0.y / px), $0.1) } }
        dots(&ctx, size: size, swells: scale(field))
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

    /// The field: a dot every few pixels, each as big as the strongest swell on it says, all in the
    /// field's one colour, never brighter.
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
    /// The game in play: the trackpad's first-use line follows its Hold action.
    let game: String
    /// The toolbar: Menu, whose dialog opens upstairs (lit while it's up), then the mode toggles.
    let push: [PlayButton]
    let modes: [PlayButton]
    let job: DeckJob
    /// A dialog is up: the deck keeps its mode but takes no game input.
    let held: Bool
    /// The toolbar takes no touch either: every dialog but the one its own button opens (PlayView.toolbarHeld).
    let toolbarHeld: Bool
    let feel: DeckFeel
    /// The mode's own view, in the surface's place, filling it (nothing for the trackpad).
    @ViewBuilder let content: Mode

    var body: some View {
        let surface = stage.deckArea
        let inside = surface.insetBy(dx: px * Space.line, dy: px * Space.line)     // within the surface's rim
        let corner = Wide.deckCorner
        ZStack(alignment: .topLeading) {
            RoundPanel(radius: Int(Wide.deckHousingCorner), fill: theme.panel, sunken: false)
                .frame(width: stage.housing.width, height: stage.housing.height)
                .offset(x: stage.housing.minX, y: stage.housing.minY)
                .allowsHitTesting(false)
            // A phone casting (`stage.keys`): the same keys (Menu, then the modes: PlayButtons.deckModes) in
            // `stage.strip`'s four corners instead of across it (top left, top right, bottom left, bottom
            // right). Where the keys sit is the only difference: every key, its states and the modes are the deck's.
            if stage.keys == .corners {
                let keys = push + modes
                let key = { (i: Int) -> AnyView in
                    if i < keys.count { return AnyView(PlayKey(button: keys[i], named: false)) }
                    return AnyView(Color.clear.frame(width: px * Wide.playKey, height: px * Wide.playKey))
                }
                VStack(spacing: 0) {
                    HStack(alignment: .top, spacing: 0) { key(0); Spacer(minLength: 0); key(1) }
                    Spacer(minLength: 0)
                    HStack(alignment: .bottom, spacing: 0) { key(2); Spacer(minLength: 0); key(3) }
                }
                .padding(.vertical, px * PlayRules.cornerIn)          // a step in, where thumbs rest (as the closed Duo's)
                .frame(width: stage.strip.width, height: stage.strip.height)
                .allowsHitTesting(!toolbarHeld)
                .offset(x: stage.strip.minX, y: stage.strip.minY)
            } else {
            // The keys across, evenly; between the push buttons and the toggles one quiet rule with
            // its own room each side (PlayRules.dividerRoom), like a Mac's Dock.
            HStack(alignment: .top, spacing: 0) {
                ForEach(push) { PlayKey(button: $0).frame(maxWidth: .infinity) }
                if !push.isEmpty, !modes.isEmpty {
                    Rectangle().fill(theme.edgeLight)
                        .frame(width: px * Space.line, height: px * Wide.playKey)
                        .padding(.horizontal, px * PlayRules.dividerRoom)
                }
                ForEach(modes) { PlayKey(button: $0).frame(maxWidth: .infinity) }
            }
            .frame(width: stage.strip.width, height: stage.strip.height, alignment: .top)
            .allowsHitTesting(!toolbarHeld)
            .offset(x: stage.strip.minX, y: stage.strip.minY)
            }
            DeckSurface(feel: feel, busy: job != .pad, corner: corner, game: game)
                .frame(width: surface.width, height: surface.height)
                .offset(x: surface.minX, y: surface.minY)
            if job != .pad {
                // Every page inside the surface's rim (14 Dec 2026: Subtitles spilled over it):
                // laid out in the room inside the rim and clipped to the rim's inner curve, so nothing,
                // a page's foot or a scroll's, is ever drawn on the surround.
                content
                    .pad(job == .hint || job == .settings ? 0 : job == .type ? Space.row : Space.panel)
                    .frame(width: inside.width, height: inside.height)
                    .clipShape(PixelRoundRect(radius: Int(corner - Space.line), px: px))
                    .offset(x: inside.minX, y: inside.minY)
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

/// The deck as the tray's actions (Quicksave, Quickload, Skip, where the game has them): equal
/// tiles sharing the page's width, the row's gap apart (PlayRules G8), each a key with the icon at
/// the one pixel over its name in the small face, as tall as that and the deck's rhythm round it,
/// the row centred top to bottom. Made for the space, never stretched to fill it (13 Dec 2026).
struct DeckActions: View {
    @Environment(\.theme) private var theme
    let actions: [PlayButton]

    var body: some View {
        PixelHStack(spacing: PlayRules.actionsGap) {
            ForEach(actions) { a in
                Button { Sfx.play(.tap); a.action() } label: {
                    PixelVStack(spacing: Space.row) {
                        PixelIcon(a.icon, color: theme.cream)
                        PixelText(a.label, face: .small, color: theme.cream).lineLimit(1).fixedSize()
                    }
                    .frame(maxWidth: .infinity)
                    .pad(.vertical, Wide.deckRhythm)
                }
                .buttonStyle(PixelKey(fill: theme.raised, shadow: theme.edgeDark))
                .accessibilityLabel(a.spoken ?? a.label)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
