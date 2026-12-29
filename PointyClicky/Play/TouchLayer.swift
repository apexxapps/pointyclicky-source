// Android: play/TouchLayer.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The screen is a trackpad and the game's own cursor is the pointer: a
/// two-button mouse, the way these games were made to be played (decided
/// 4 Nov 2026). Its buttons are the one grammar both ways to play share (TrackpadTouch; Simon,
/// 25 Dec 2026, 1.9.1: the two-finger tap is no right click any more):
///
///   slide                     move the cursor
///   tap / tap tap             left click / double-click, at the cursor
///   hold (still, 0.4 s)       right click, at the cursor
///   tap, then touch and hold  left button held; slide on to drag, lift to let go
///
/// One choice per game, the Hold action (HoldAction): at Left hold the hold and the tap then hold
/// swap; the feed's default where the held button is the game's main verb (the coin, a lever).
///
/// Nothing else: no gestures of ours inside the picture; the rest is the
/// corner buttons (pause, the actions tray with Skip, Settings,
/// hints). Two exceptions: Grim's coat, while open, goes by where the finger
/// lands, not where the pointer is; and while a line is being said and the
/// player can't act, a one-finger tap skips the line, with the game's own
/// skip-line input (GameEngine.touchState, docs/SKIPLINE.md). And where play has two layouts
/// (`pinch`; PixelScale.canImmerse): two fingers pinching move between Framed and Immersive (PlayPinch). A pinch is
/// one only once the fingers' span has changed by `Wide.pinchThreshold`: less is two fingers resting,
/// which click nothing; and from then that touch moves nothing and clicks nothing. While two fingers
/// are down and it isn't yet clear which, the pointer waits (a pinch never moves it).
///
/// Fingers only: a real mouse or trackpad plays over the picture alone (PointerSurface), and a
/// click of its beside it folds the tray and never reaches the game.
///
/// That is the trackpad. With Controls at Direct Touch (ControlsSetting; Simon,
/// 25 Dec 2026) and a `picture` to touch, the fingers go to DirectTouch instead: a tap clicks
/// where it lands, a slide moves the pointer as the slide here does. Grim's coat, its flick and the
/// pinch are the same in both, except that a Direct Touch pinch is only two fingers both moving
/// from the start (DirectTouch.mayPinch): a finger resting as the button while the other slides is
/// Precision, never a pinch. The Adventure Deck's pad has no picture under it: always the trackpad.
///
/// A touch the system takes without an end (an edge swipe out, a call, Control Center) ends here
/// anyway, clicking nothing and letting go of anything held: when the next change has no finger
/// down or only new ones, or as the app stops being active (`finish(cancelled:)`).
struct TouchLayer: View {
    let engine: any GameEngine
    let mouse: PlayMouse           // the game's cursor, a finger's and a real mouse's alike
    let scale: CGFloat             // points per game pixel the pointer moves (TouchLayer.speed)
    var onTouch: () -> Void = {}   // first contact: the HUD folds its tray away
    /// Where the fingers are and what they did, for a surface that draws them (the Adventure
    /// Deck, an iPad upright: DeckFeel). In this layer's own space, which is the window's.
    var contact: (TouchLayer.TouchContact) -> Void = { _ in }
    /// A finger is playing here (from its landing to the last lift): the HUD's buttons take no
    /// other finger meanwhile, so a second finger is the mouse's, never a button's (25 Dec 2026).
    var playing: (Bool) -> Void = { _ in }
    /// Where play has two layouts (PixelScale.canImmerse): pinches, told as they go (nil: there are none, two fingers do nothing).
    var pinch: ((TouchLayer.Pinch) -> Void)? = nil
    /// Direct Touch's hands (PlaySession.direct) and the picture in this layer's space; nil on the
    /// Adventure Deck, whose pad is only ever a trackpad.
    var direct: (pad: DirectPad, picture: CGRect)? = nil
    /// The game's Hold action is Left hold (HoldAction), read as each touch lands: a change waits for the next.
    var flipped: () -> Bool = { false }
    @AppStorage(ControlsSetting.key) private var controls = ControlsSetting.trackpad
    /// This touch is Direct Touch's (decided as it lands: a change mid-touch waits for the next).
    @State private var directTouch = false
    @State private var directIDs: Set<SpatialEventCollection.Event.ID> = []
    /// The fingers in this touch's last change: a change with none of them is a new touch.
    @State private var seen: Set<SpatialEventCollection.Event.ID> = []

    private var cursor: CGPoint { get { mouse.cursor } nonmutating set { mouse.cursor = newValue } }   // in game pixels
    @State private var clicked = false                    // a real mouse's button is down here
    @State private var tracking = false
    @State private var fingers = 0                        // most fingers down at once in this touch
    @State private var primary: SpatialEventCollection.Event.ID?
    @State private var last: CGPoint?                     // primary finger's previous location, points
    @State private var travelled: CGFloat = 0             // points the primary finger has moved
    @State private var moved = false                      // past the tap threshold: this touch is pointing
    /// The buttons: what a tap, a hold and a tap then hold do (the one grammar's rules).
    @State private var buttons = TrackpadTouch()
    @State private var holdTask: Task<Void, Never>?

    // Haptics: each button its own feel (TouchHaptic), and while pointing a tick each
    // time the cursor crosses onto something the game names.
    @State private var feltTick = 0
    @State private var lastFelt = TouchHaptic.click
    @State private var hoverTick = 0
    @State private var hoverTask: Task<Void, Never>?
    @State private var lastSentence = ""
    // Grim's coat (the PointyClicky Edition's inventory, Simon 14 Nov 2026): while it's
    // open a tap goes by where the finger lands (left, middle, right of the screen),
    // a hold looks, and a swipe up puts it back; there's no pointer to steer.
    @State private var coatOpen = false
    @State private var start: CGPoint?
    /// When the touch began and where the pointer was: a quick flick up while Manny holds
    /// something puts it away (15 Nov 2026), and the pointer goes back where it was.
    @State private var startedAt = Date.distantPast
    @State private var cursorAtStart = CGPoint.zero
    @State private var size: CGSize = .zero
    // The pinch (`pinch`): the span as the second finger landed, whether this touch is a pinch,
    // the pointer's travel held while two fingers are down and undecided, and the last few spans.
    @State private var span0: CGFloat?
    @State private var pinching = false
    @State private var held = CGPoint.zero
    @State private var heldTravel: CGFloat = 0
    @State private var spans: [(t: Date, ratio: CGFloat)] = []
    /// A finger of the pinch has lifted: its reading is final.
    @State private var settled = false

    var body: some View {
        Color.clear.touchable()
            .gesture(trackpad)
            .onChange(of: tracking) { _, t in playing(t) }
            // The play screen is in a controller of its own, where scenePhase never changes: the app's own word.
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.willResignActiveNotification)) { _ in finish(cancelled: true) }
            // Direct Touch's hands know the picture and the speed before any finger (`-steps-live`'s touch: lines too).
            .onChange(of: direct?.picture, initial: true) { _, p in if let p { direct?.pad.picture = p; direct?.pad.scale = scale } }
            .onAppear {
                // Start with the cursor in sight, mid-picture.
                cursor = CGPoint(x: engine.nativeSize.width / 2, y: engine.nativeSize.height / 2)
                engine.hover(at: cursor)
            }
            // As big as it's given: the whole screen (PlayView), so a finger landing in
            // the glow beside the picture moves the pointer too (14 Nov 2026).
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
            .sensoryFeedback(trigger: feltTick) { _, _ in lastFelt.feedback }
            .sensoryFeedback(.selection, trigger: hoverTick)
            #if DEBUG
            .onReceive(NotificationCenter.default.publisher(for: TouchLayer.stepNote)) { note in
                if let line = note.object as? String { step(line) }
            }
            #endif
    }

    /// How far the pointer goes for a finger's travel, in points per game pixel. On a phone the
    /// picture's own scale (the game fills the screen's height, so a swipe as tall as the screen
    /// crosses it). On a big screen (an iPad framed on its side, or upright over the Adventure Deck)
    /// the picture is taller, so the speed is the phone's instead (23 Nov 2026): a swipe of
    /// `phoneReach` crosses the game top to bottom, the same share of the game for the same swipe
    /// as on a phone, however big the picture. Over the Adventure Deck (`pad`, the trackpad's height)
    /// it is faster still where the pad is shorter than that: a swipe of `padReach` of the pad crosses
    /// the game (22 Dec 2026, the opened Duo: "close to a 1:1 movement speed").
    static func speed(picture scale: CGFloat, native: CGSize, bigScreen: Bool, pad: CGFloat? = nil) -> CGFloat {
        guard bigScreen else { return scale }
        let phone = min(scale, phoneReach / native.height)
        guard let pad, pad > 0 else { return phone }
        return min(phone, pad * padReach / native.height)
    }
    /// An iPhone 17's screen height in landscape, in points: the phone the trackpad's feel was set on.
    static let phoneReach: CGFloat = 402
    /// The share of the Adventure Deck's trackpad a swipe crosses the game's height in.
    static let padReach: CGFloat = 0.75

    // MARK: The trackpad

    private var trackpad: some Gesture {
        SpatialEventGesture(coordinateSpace: .local)
            .onChanged { events in
                let click = events.contains { $0.kind == .pointer && $0.phase == .active }
                if click, !clicked { onTouch() }
                clicked = click
                let touches = events.filter { $0.kind != .pointer }
                let active = touches.filter { $0.phase == .active }
                if tracking {
                    // Every finger is up, or these are all new: the last touch ended without onEnded (the system took it).
                    if active.isEmpty, !touches.isEmpty { finish(cancelled: touches.contains { $0.phase == .cancelled }); return }
                    if !active.isEmpty, seen.isDisjoint(with: touches.map(\.id)) { finish(cancelled: true) }
                }
                seen = Set(touches.map(\.id))
                if !tracking {
                    guard let first = active.first else { return }
                    land(at: first.location)
                    primary = first.id
                }
                if active.count >= 2, fingers < 2, !directTouch { apply(buttons.second()) }
                fingers = max(fingers, active.count)
                contact(.fingers(active.map(\.location)))
                if directTouch {
                    // The fingers to DirectPad first; a pinch only while they may still be one (mayPinch).
                    let was = pinching
                    if !pinching { directChanged(active) }
                    if pinchWatch(active, may: direct?.pad.mayPinch ?? false), !was { direct?.pad.cancel() }
                    return
                }
                if pinchWatch(active) { return }
                // The first finger steers; if it lifts, whichever is left takes over.
                guard let finger = active.first(where: { $0.id == primary }) ?? active.first else { return }
                if finger.id != primary { primary = finger.id; last = finger.location; return }
                slide(to: finger.location)
            }
            .onEnded { _ in
                clicked = false
                finish(cancelled: false)
            }
    }

    /// A touch lands (its first finger, at `p`): everything about the last one forgotten, and the
    /// trackpad's hold, or Direct Touch's hands, ready.
    private func land(at p: CGPoint) {
        tracking = true; onTouch(); mouse.finger()
        last = p; start = p
        startedAt = .now; cursorAtStart = cursor
        // Grim's coat only (to keep the pointer still while it's open): no other game is asked as a finger lands.
        if engine.hasCoat { Task { coatOpen = await engine.touchState().contains(.coat) } } else { coatOpen = false }
        fingers = 0; travelled = 0; moved = false
        span0 = nil; pinching = false; settled = false; held = .zero; heldTravel = 0; spans = []
        directTouch = direct != nil && controls == ControlsSetting.direct
        if directTouch { startDirect(); directIDs = []; holdTask = nil; return }
        // No touch is the second of a pair while Grim's coat is open: each tap there is a coat tap.
        buttons.pairs = !coatOpen
        buttons.flipped = flipped() && !coatOpen   // the coat's hold always looks
        apply(buttons.down(at: p))
        holdTask = Task {
            try? await Task.sleep(for: .seconds(TouchFeel.hold))
            guard !Task.isCancelled, tracking else { return }
            apply(buttons.holdDue())
        }
    }

    /// The trackpad's steering finger is now at `p`: past the slop it's pointing (or, a tap before,
    /// dragging), and the pointer follows.
    private func slide(to p: CGPoint) {
        if let l = last {
            let d = CGPoint(x: p.x - l.x, y: p.y - l.y)
            travelled += hypot(d.x, d.y)
            if !moved, travelled > TouchFeel.slop(scale) {  // pointing, not a tap
                moved = true
                apply(buttons.slid())                       // a tap then a slide: the drag begins where the pointer is
                watchHover()
            }
            if pinch != nil, fingers >= 2, span0 != nil, heldTravel < Wide.pinchThreshold {
                // Two fingers, not yet a pinch nor clearly a slide: the pointer waits.
                held.x += d.x; held.y += d.y; heldTravel += hypot(d.x, d.y)
            } else if moved, !coatOpen {
                cursor = clamp(CGPoint(x: cursor.x + (d.x + held.x) / scale, y: cursor.y + (d.y + held.y) / scale))
                held = .zero
                engine.hover(at: cursor)
            }
        }
        last = p
    }

    /// What the buttons answered, sent to the game at the pointer (a tap waits for the lift's look: `finish`).
    private func apply(_ acts: [TrackpadTouch.Act]) {
        for a in acts {
            switch a {
            case .press: engine.press(.left, down: true, at: cursor)
            case .release: engine.press(.left, down: false, at: cursor)
            case .rightClick: engine.click(.right, at: cursor); contact(.click(.right, last.map { [$0] } ?? []))
            case .tap: break
            case .feel(let h): felt(h)
            }
        }
    }

    /// A button felt (TouchHaptic), the trackpad's and Direct Touch's alike.
    private func felt(_ h: TouchHaptic) { lastFelt = h; feltTick += 1 }

    /// The touch is over: every finger lifted (`cancelled` false), or the system took it (true:
    /// nothing is clicked, anything held is let go, Direct Touch's hands start clean).
    private func finish(cancelled: Bool) {
        guard tracking else { return }           // a real mouse's click, or already over
        holdTask?.cancel(); hoverTask?.cancel()
        contact(.lifted)
        defer { tracking = false; primary = nil; last = nil; moved = false; fingers = 0; start = nil; span0 = nil; pinching = false; directTouch = false; seen = [] }
        if pinching { pinch?(.ended(spans.last?.ratio ?? 1, velocity: cancelled ? 0 : spanVelocity())); return }   // a pinch clicks nothing
        if directTouch {   // the rest of its lift is DirectPad's
            if cancelled { direct?.pad.cancel() } else { for id in directIDs { direct?.pad.up(id) } }
            directIDs = []; return
        }
        let acts = cancelled ? buttons.cancel() : buttons.up()
        apply(acts)                                                            // the end of a hold or a drag, let go
        let tapped = acts.contains(.tap)
        // A hold's right click, a drag, two fingers resting: nothing more. A tap, or a slide (the coat's swipe, Grim's flick), goes on.
        guard !cancelled, !acts.contains(.release), tapped || moved else { return }
        // Asked as the finger lifts, so the answer is about now (the coat may just have shut).
        let gesture = Lift(moved: moved, fingers: fingers, start: start, end: last)
        let at = cursor
        let places = last.map { [$0] } ?? []
        let quick = Date.now.timeIntervalSince(startedAt) < TouchFeel.flick
        let before = cursorAtStart
        Task {
            let look = await engine.touchState()                               // one look, as the finger lifts
            if look.contains(.coat) { coatTap(gesture); return }
            if putAway(gesture, quick: quick, look: look, before: before) { return }
            guard tapped else { return }                                       // just pointing
            engine.tap(at: at, look)                                           // a second tap soon after is the game's double-click; a tap mid-line skips it
            contact(.click(.left, places))
        }
    }

    /// Grim: a quick flick up while Manny holds something puts it away, and the pointer goes back
    /// where it was (the flick wasn't pointing). True if it did.
    private func putAway(_ g: Lift, quick: Bool, look: PTTouchState, before: CGPoint) -> Bool {
        guard g.moved, quick, g.fingers == 1, isFlickUp(g), look.contains(.holding) else { return false }
        cursor = before; engine.hover(at: before)
        engine.grimPutAway()
        return true
    }

    // MARK: Direct Touch

    /// A Direct Touch begins: its hands told the picture, the speed, and what the screen does for it.
    private func startDirect() {
        guard let (pad, picture) = direct else { return }
        pad.picture = picture; pad.scale = scale; pad.still = coatOpen; pad.flipped = flipped()
        pad.felt = { felt($0) }
        pad.pointing = { watchHover() }
        pad.coatTap = { at in coatTap(Lift(moved: false, fingers: 1, start: at, end: at)) }
        // A slide with the coat open is the coat's swipe (up puts the thing back), and the flick that
        // puts Manny's thing away: the same in both ways to play.
        pad.lifted = { t in
            hoverTask?.cancel()
            guard t.dragged, engine.hasCoat else { return }
            let g = Lift(moved: true, fingers: 1, start: t.start, end: t.end)
            Task {
                let look = await engine.touchState()
                if look.contains(.coat) { coatTap(g); return }
                _ = putAway(g, quick: t.quick, look: look, before: t.before)
            }
        }
    }

    /// The fingers as they are now, told to DirectPad as each lands, moves and lifts.
    private func directChanged(_ active: [SpatialEventCollection.Event]) {
        guard let pad = direct?.pad else { return }
        pad.still = coatOpen
        let now = Set(active.map(\.id))
        for id in directIDs.subtracting(now) { pad.up(id) }
        for e in active {
            if directIDs.contains(e.id) { pad.move(e.id, to: e.location) } else { pad.down(e.id, at: e.location) }
        }
        directIDs = now
        if let f = active.first(where: { $0.id == primary }) ?? active.first { last = f.location }
    }

    /// A pinch as it goes: the fingers' span as a share of what it was as the second landed.
    enum Pinch {
        case began
        case changed(CGFloat)
        /// Lifted: the last share, and how fast it was changing (a second).
        case ended(CGFloat, velocity: CGFloat)
    }

    /// Two fingers down on a surface that pinches: their span watched from the moment the
    /// second lands; past `Wide.pinchThreshold` this touch is a pinch, everything it was
    /// about to do (a hold, the pointer) undone. True while it is one (the trackpad stands aside).
    /// `may`: whether this touch may become a pinch now (Direct Touch's mayPinch; the trackpad's always).
    private func pinchWatch(_ active: [SpatialEventCollection.Event], may: Bool = true) -> Bool {
        guard let pinch else { return false }
        // Once a finger lifts the pinch is over: the reading stays where it was with two fingers
        // down (a lifting finger's last move must never read as a flick).
        guard active.count >= 2 else { if pinching { settled = true }; return pinching }
        if settled { return true }
        let a = active[0].location, b = active[1].location
        let span = hypot(a.x - b.x, a.y - b.y)
        guard let first = span0 else { span0 = max(span, 1); return pinching }
        if !pinching {
            guard may, abs(span - first) > Wide.pinchThreshold else { return false }
            pinching = true
            holdTask?.cancel(); hoverTask?.cancel()
            if !directTouch { apply(buttons.cancel()) }                      // a drag the pinch took is let go
            held = .zero
            // The live scale starts from the span as the pinch is recognised, never from where the
            // fingers landed: the threshold's travel is not stored up and spent in one go.
            span0 = max(span, 1)
            pinch(.began)
        }
        let ratio = span / (span0 ?? span)
        let now = Date.now
        spans.append((now, ratio))
        spans.removeAll { now.timeIntervalSince($0.t) > Wide.pinchFlickWindow * 4 }
        pinch(.changed(ratio))
        return true
    }

    /// As the fingers lift: the span's share changing a second over the last `Wide.pinchFlickWindow`
    /// with both fingers down, and only when every step in it went the same way (a clear,
    /// steady flick); fingers that slowed before lifting have none: a slow pinch is never a flick.
    private func spanVelocity() -> CGFloat {
        guard let end = spans.last else { return 0 }
        let recent = spans.filter { end.t.timeIntervalSince($0.t) <= Wide.pinchFlickWindow }
        guard let f = recent.first, recent.count >= 3 else { return 0 }
        let steps = zip(recent, recent.dropFirst()).map { $1.ratio - $0.ratio }
        guard steps.allSatisfy({ $0 >= 0 }) || steps.allSatisfy({ $0 <= 0 }) else { return 0 }
        let dt = end.t.timeIntervalSince(f.t)
        return dt > 0.02 ? (end.ratio - f.ratio) / dt : 0
    }

    /// What the fingers did, told to a surface that draws them (TouchLayer.contact).
    enum TouchContact {
        /// Every finger down, where it is now.
        case fingers([CGPoint])
        case lifted
        /// A click as the fingers lift: which button, and where its fingers were.
        case click(PointerButton, [CGPoint])
    }

    /// A finger's touch as it lifts: did it move, with how many fingers, from where to where.
    private struct Lift { let moved: Bool, fingers: Int, start: CGPoint?, end: CGPoint? }

    /// Mostly upward, and far enough to be meant (the coat's swipe uses the same test).
    private func isFlickUp(_ g: Lift) -> Bool {
        guard let s = g.start, let l = g.end else { return false }
        return s.y - l.y > 20 * scale && abs(l.x - s.x) < s.y - l.y
    }

    /// Grim's coat: a swipe up puts the thing back (the original's Esc); a tap
    /// is the left, middle or right of the screen, sent to the matching third
    /// of the picture (the engine turns thirds into the coat's own keys). A hold
    /// looks (E, any place), as a right click does everywhere. The tap's feel is the buttons' own.
    private func coatTap(_ g: Lift) {
        if g.moved {
            if isFlickUp(g) { engine.skip() }
            return
        }
        let w = engine.nativeSize.width, mid = engine.nativeSize.height / 2
        let x = (g.start?.x ?? size.width / 2) / max(size.width, 1)
        let third = x < 1 / 3 ? w / 6 : x < 2 / 3 ? w / 2 : 5 * w / 6
        engine.click(.left, at: CGPoint(x: third, y: mid))
    }

    /// While the cursor moves, read the game's sentence line a few times a
    /// second; a tick whenever it lands on a new thing.
    private func watchHover() {
        hoverTask?.cancel()
        guard engine.supportsState else { return }
        lastSentence = ""
        hoverTask = Task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(120))
                guard !Task.isCancelled, let sentence = await engine.currentSentence() else { continue }
                let s = sentence.trimmingCharacters(in: .whitespaces)
                if s != lastSentence {
                    if s.split(separator: " ").count > 2 { hoverTick += 1 }    // "Walk to" alone is nothing
                    lastSentence = s
                }
            }
        }
    }

    private func clamp(_ p: CGPoint) -> CGPoint {
        CGPoint(x: min(max(p.x, 0), engine.nativeSize.width - 1),
                y: min(max(p.y, 0), engine.nativeSize.height - 1))
    }
}

#if DEBUG
extension TouchLayer {
    /// `-steps-live`'s `pad:` lines go here (PlayView): a finger on the trackpad, through the same
    /// landing, slide and lift as a real one (all but the gesture's reading of the fingers).
    static let stepNote = Notification.Name("TouchLayer.step")

    /// `pad:down`, `pad:move:<dx>/<dy>` (points, in steps of a few), `pad:up`, `pad:cancel`: one
    /// finger on the trackpad (Controls at Trackpad, or the Adventure Deck's pad), for watching
    /// what reaches the game with `-pointer-log`. `pad:wait:<ms>` (PlayView) pauses between them.
    fileprivate func step(_ line: String) {
        let p = line.split(separator: ":").map(String.init)
        guard p.count >= 2 else { return }
        switch p[1] {
        case "down" where !tracking:
            land(at: CGPoint(x: size.width / 2, y: size.height / 2)); fingers = 1
        case "move" where tracking && !directTouch:
            let v = (p.count > 2 ? p[2] : "").split(separator: "/").compactMap { Double($0) }
            guard v.count == 2, let from = last else { return }
            let n = max(1, Int(max(abs(v[0]), abs(v[1])) / 4))
            for i in 1...n { slide(to: CGPoint(x: from.x + v[0] * Double(i) / Double(n), y: from.y + v[1] * Double(i) / Double(n))) }
        case "up": finish(cancelled: false)
        case "cancel": finish(cancelled: true)
        default: AppLog.note("pad step: ? %@", line)
        }
    }
}
#endif

/// The trackpad's buttons (TouchLayer), at the pointer wherever the finger is: the one grammar both
/// ways to play share (25 Dec 2026, 1.9.1; Direct Touch's the same at the finger: DirectTouch).
///
///   tap                       a left click (sent by the game's look as it lifts: mid-line a skip)
///   tap tap                   a double-click (the game's own, from two clicks close together)
///   hold (still)              a right click, felt; the rest of the touch only points
///   tap, then touch and hold  the left button held (held still, or sliding at once: a drag), let go on the lift
///
/// Flipped (the game's Hold action at Left hold: the feed's default where the held button is the game's
/// main verb, the coin's games and Myst's levers, or the player's choice), the hold and the tap then hold swap: a hold is the
/// left button held (slide on to drag, lift to let go), a tap then hold the right click, and a tap
/// then a slide only points. The rest is the same, and Grim's coat, while open, is never flipped (its hold looks).
///
/// Two fingers are no button: the two-finger tap that was the right click to 1.9.0 does nothing (and
/// where play has two layouts, two fingers moving are the pinch). The slide is TouchLayer's own.
/// Pure, in the touch's own points: `-sync-test` runs TrackpadTouchTest.
struct TrackpadTouch {
    enum Act: Equatable { case tap, rightClick, press, release, feel(TouchHaptic) }

    /// A touch soon after a tap may be the second of a pair (off while Grim's coat is open: each tap
    /// there is a coat tap of its own); set between touches.
    var pairs = true
    /// The game's Hold action is Left hold (HoldAction): a hold is the left button held, a tap then hold the
    /// right click; set between touches.
    var flipped = false
    /// When the hold falls due (nil: none can now): TouchLayer calls `holdDue` then.
    private(set) var holdAt: Date?
    private var lastTap: (at: CGPoint, when: Date)?
    private var start = CGPoint.zero
    /// This touch landed soon after a tap and near it: a tap then hold, or the double-click's second tap.
    private var pair = false
    private var moved = false, two = false, holding = false, spent = false

    mutating func down(at p: CGPoint, now: Date = .now) -> [Act] {
        start = p; moved = false; two = false; holding = false; spent = false
        if pairs, let t = lastTap { pair = now.timeIntervalSince(t.when) < TouchFeel.again && hypot(p.x - t.at.x, p.y - t.at.y) < TouchFeel.againReach }
        else { pair = false }
        lastTap = nil
        holdAt = now.addingTimeInterval(TouchFeel.hold)
        return []
    }

    /// A second finger is down: this touch is no button (a held one stays held).
    mutating func second() -> [Act] {
        two = true
        if !holding { holdAt = nil }
        return []
    }

    /// The steering finger has moved past the slop: pointing, or after a tap the drag's start.
    mutating func slid() -> [Act] {
        guard !moved else { return [] }
        moved = true
        if !holding { holdAt = nil }
        guard pair, !flipped, !two, !holding, !spent else { return [] }   // flipped, a tap then a slide only points
        return grab()
    }

    /// The hold's moment (`holdAt`): a still finger right-clicks, or after a tap takes the left button
    /// (flipped, the other way round).
    mutating func holdDue(now: Date = .now) -> [Act] {
        guard let due = holdAt, now >= due.addingTimeInterval(-0.01) else { return [] }
        holdAt = nil
        guard !moved, !two, !holding, !spent else { return [] }
        if pair != flipped { return grab() }
        spent = true
        return [.rightClick, .feel(.rightClick)]
    }

    /// Every finger is up.
    mutating func up(now: Date = .now) -> [Act] {
        holdAt = nil
        if holding { holding = false; return [.release, .feel(.letGo)] }
        guard !moved, !two, !spent else { return [] }
        if !pair { lastTap = (start, now) }           // a double-click's second tap starts no pair of its own
        return [.tap, .feel(.click)]
    }

    /// The system took the touch, or a pinch did: nothing is clicked, a held button is let go.
    mutating func cancel() -> [Act] {
        defer { holding = false; holdAt = nil; lastTap = nil; pair = false; spent = true }
        return holding ? [.release] : []
    }

    private mutating func grab() -> [Act] {
        holding = true; holdAt = nil
        return [.press, .feel(.grab)]
    }
}

/// What a finger feels for each button: one mapping, the trackpad's and Direct Touch's, on every
/// device (25 Dec 2026): a click a light, soft tap (a double-click is two), a right click
/// firmer and crisper, a held button a medium thunk as it grabs and a faint tick as it lets go.
enum TouchHaptic: Equatable {
    case click, rightClick, grab, letGo

    var feedback: SensoryFeedback {
        switch self {
        case .click: .impact(flexibility: .soft, intensity: 0.6)
        case .rightClick: .impact(flexibility: .rigid, intensity: 0.9)
        case .grab: .impact(weight: .medium)
        case .letGo: .impact(flexibility: .rigid, intensity: 0.3)
        }
    }
}

#if DEBUG
/// The trackpad's buttons, case by case (`-sync-test`, in sync-test.txt): the one grammar at the pointer.
enum TrackpadTouchTest {
    static func run(_ check: (String, Bool) -> Void) {
        typealias T = TrackpadTouch
        let t0 = Date(timeIntervalSince1970: 1_800_000_000)
        func at(_ s: Double) -> Date { t0.addingTimeInterval(s) }
        let a = CGPoint(x: 100, y: 100)
        func buttons(_ acts: [T.Act]) -> [T.Act] { acts.filter { if case .feel = $0 { false } else { true } } }
        func felt(_ acts: [T.Act]) -> [TouchHaptic] { acts.compactMap { if case .feel(let h) = $0 { h } else { nil } } }

        var r = T()
        var acts = r.down(at: a, now: at(0)) + r.up(now: at(0.1))
        check("trackpad: a tap clicks, felt light", buttons(acts) == [.tap] && felt(acts) == [.click])

        r = T()
        acts = r.down(at: a, now: at(0)) + r.up(now: at(0.1)) + r.down(at: CGPoint(x: 104, y: 98), now: at(0.25)) + r.up(now: at(0.3))
        check("trackpad: tap tap is two taps (the game's double-click), two light feels", buttons(acts) == [.tap, .tap] && felt(acts) == [.click, .click])

        r = T()
        _ = r.down(at: a, now: at(0))
        let due = r.holdAt
        acts = r.holdDue(now: at(0.4))
        let after = r.slid() + r.up(now: at(0.9))
        check("trackpad: a hold right-clicks, felt firmer", due == at(TouchFeel.hold) && acts == [.rightClick, .feel(.rightClick)])
        check("trackpad: after a hold's right click the touch only points", after.isEmpty)
        check("trackpad: a hold is never the left button held", !acts.contains(.press))

        r = T()
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1))
        _ = r.down(at: a, now: at(0.2))
        acts = r.holdDue(now: at(0.6))
        let slid = r.slid(), lift = r.up(now: at(1.2))
        check("trackpad: tap then hold holds the left button, a thunk as it grabs", acts == [.press, .feel(.grab)])
        check("trackpad: slide on to drag, lift lets go with a tick", slid.isEmpty && lift == [.release, .feel(.letGo)])

        r = T()
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1))
        _ = r.down(at: a, now: at(0.2))
        acts = r.slid() + r.up(now: at(0.5))
        check("trackpad: tap then a slide at once is a drag", buttons(acts) == [.press, .release])

        r = T()
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1))
        let late = r.down(at: a, now: at(0.9)) + r.holdDue(now: at(1.3))
        r = T()
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1))
        let far = r.down(at: CGPoint(x: 300, y: 300), now: at(0.2)) + r.holdDue(now: at(0.6))
        check("trackpad: a hold late or far from the tap is a right click", buttons(late) == [.rightClick] && buttons(far) == [.rightClick])

        r = T()
        _ = r.down(at: a, now: at(0))
        acts = r.slid() + r.holdDue(now: at(1)) + r.up(now: at(1.1))
        check("trackpad: a slide clicks nothing and never holds", acts.isEmpty)

        r = T()
        _ = r.down(at: a, now: at(0))
        acts = r.second() + r.holdDue(now: at(0.5)) + r.up(now: at(0.6))
        check("trackpad: no two-finger right click: two fingers tap or hold nothing", acts.isEmpty)

        r = T()
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1)); _ = r.down(at: a, now: at(0.2)); _ = r.holdDue(now: at(0.6))
        check("trackpad: a cancel lets a held button go", r.cancel() == [.release] && r.up(now: at(1)).isEmpty)

        r = T(); r.pairs = false
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1)); _ = r.down(at: a, now: at(0.2))
        check("trackpad: coat open, a tap then hold is a hold (no pair)", buttons(r.holdDue(now: at(0.6))) == [.rightClick])

        // Flipped (Hold action at Left hold): the hold and the tap then hold swap; nothing else changes.
        func flipped() -> T { var f = T(); f.flipped = true; return f }
        r = flipped()
        _ = r.down(at: a, now: at(0))
        acts = r.holdDue(now: at(0.4))
        let flipSlid = r.slid(), flipLift = r.up(now: at(1))
        check("trackpad flipped: a hold holds the left button, a thunk as it grabs", acts == [.press, .feel(.grab)])
        check("trackpad flipped: slide on to drag, lift lets go with a tick", flipSlid.isEmpty && flipLift == [.release, .feel(.letGo)])
        r = flipped()
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1)); _ = r.down(at: a, now: at(0.2))
        acts = r.holdDue(now: at(0.6))
        let flipAfter = r.slid() + r.up(now: at(0.9))
        check("trackpad flipped: tap then hold right-clicks, felt firmer", acts == [.rightClick, .feel(.rightClick)] && flipAfter.isEmpty)
        r = flipped()
        acts = r.down(at: a, now: at(0)) + r.up(now: at(0.1))
        let flipTap = buttons(acts)
        acts = r.down(at: CGPoint(x: 104, y: 98), now: at(0.25)) + r.up(now: at(0.3))
        check("trackpad flipped: tap and tap tap unchanged", flipTap == [.tap] && buttons(acts) == [.tap])
        r = flipped()
        _ = r.down(at: a, now: at(0)); _ = r.up(now: at(0.1)); _ = r.down(at: a, now: at(0.2))
        acts = r.slid() + r.holdDue(now: at(0.6)) + r.up(now: at(0.8))
        check("trackpad flipped: a tap then a slide only points", acts.isEmpty)
        r = flipped()
        _ = r.down(at: a, now: at(0))
        acts = r.slid() + r.holdDue(now: at(1)) + r.up(now: at(1.1))
        check("trackpad flipped: a slide clicks nothing and never holds", acts.isEmpty)
        r = flipped()
        _ = r.down(at: a, now: at(0)); _ = r.holdDue(now: at(0.4))
        check("trackpad flipped: a cancel lets a held button go", r.cancel() == [.release] && r.up(now: at(1)).isEmpty)
    }
}
#endif

/// How a touch is read, the trackpad's and Direct Touch's alike (TouchLayer, DirectTouch): the
/// one home of their timings and distances.
enum TouchFeel {
    /// A still finger becomes a hold after this long, seconds.
    static let hold: TimeInterval = 0.4
    /// How far a finger may wander and still be a tap, in points: two game pixels' travel.
    static func slop(_ scale: CGFloat) -> CGFloat { 2 * scale }
    /// A touch this quick, seconds, can be a flick (Grim's put away).
    static let flick: TimeInterval = 0.3
    /// Both ways to play (from 1.9.1): a touch landing this soon after a tap, seconds, and this near it,
    /// points, is the second of a pair (a double-click, or a tap then hold).
    static let again: TimeInterval = 0.3
    static let againReach: CGFloat = 30
}
