// Android: play/DirectTouch.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Direct Touch (25 Dec 2026), the standard way to play for a new player, beside the trackpad
/// (ControlsSetting): the game's pointer goes where a finger taps, and a slide still moves it the
/// trackpad's way. One set for every game (flipped in a few: below), the trackpad's grammar (TrackpadTouch) at the finger:
///
///   tap                       a left click AT the finger (the pointer goes there; near the picture's
///                             edge, on it: DirectPad.pixel)
///   tap tap                   a double-click there
///   tap, then touch and hold  the left button held there: slide on to drag, lift to let go (the
///                             first tap's click is sent as it lifts, never kept back to wait for a second)
///   hold (still)              a right click at the finger, felt
///   slide                     the pointer moved from where it is, nothing pressed (the trackpad's
///                             slide); once a slide, no hold for the rest of that touch; lifting does nothing
///   a second finger, while the first stays down: the same at the POINTER: tap a left click, tap tap a
///   double-click, tap then hold the left held, hold a right click
///   two fingers together      the right button at the pointer (TwoTap): tap a right click, double tap
///                             two, hold the right held till they lift; never flipped. After a slide
///                             (Precision) the sliding finger is no part of it: two further fingers are
///
/// Flipped (the game's Hold action at Left hold: the feed's default where the held button is the game's
/// main verb, or the player's choice), the first finger's hold and tap then hold swap: a hold is the left button held at
/// the finger (slide on to drag, lift to let go), a tap then hold a right click where the tap was, a tap
/// tap still the double-click (its second click sent as it lifts), and a tap then a slide only points.
/// The second finger's set is the same either way, and so is Grim's coat while it's open.
///
/// The play layouts' pinch is TouchLayer's, before these, and only while `mayPinch` (never once a
/// second finger is the button, or two hold the right). A tap's click, a pair's press
/// and the second finger's click all go by the game's look as they're sent (DirectLook): mid-line
/// the game's skip, with Grim's coat open its third of the screen. While the coat is open
/// (`pairs` off) no touch is the second of a pair.
///
/// Pure rules, in the touch's own points: TouchLayer gives them each finger's down, move and up and
/// the hold's moment (`holdAt`), DirectPad does what they answer. The timings and the slop are the
/// trackpad's (TouchFeel), and so are the feels (TouchHaptic: a held button's thunk comes once it is
/// clearly held, still or dragging, never on a double-click's second tap). `-sync-test` runs DirectTouchTest over them.
struct DirectTouch<ID: Hashable> {
    typealias Feel = TouchHaptic

    enum Act: Equatable {
        /// The pointer to this place (the touch's points).
        case point(CGPoint)
        /// The pointer moved by this much (points), from wherever it is.
        case nudge(CGPoint)
        /// One finger's tap, at the pointer: a left click, or mid-line the game's skip (DirectLook).
        case tap
        case click(PointerButton)
        case press(PointerButton)
        case release(PointerButton)
        case feel(Feel)
        /// Every finger is up; `dragged`: one finger alone slid (Grim's flick reads it).
        case lifted(dragged: Bool)
    }

    /// How far a finger may wander and still be still (TouchFeel.slop), points.
    var slop: CGFloat
    /// A touch soon after a tap may be the second of a pair (off while Grim's coat is open: each
    /// tap there is a coat tap of its own); set between touches.
    var pairs = true
    /// The game's Hold action is Left hold (HoldAction); set between touches.
    var flipped = false

    private enum Phase: Equatable {
        case idle
        /// One finger down, still, before the hold.
        case pending
        /// The first finger is the pointer's: it moved, or a second finger landed beside it.
        case pointer
        /// Tap, then touch and hold: the left button held, following the finger.
        case held
        /// This touch has done its one thing (the hold's right click): the rest of it does nothing.
        case spent
    }
    private struct Finger { var start: CGPoint; var last: CGPoint }

    private var phase = Phase.idle
    private var fingers: [ID: Finger] = [:]
    private var primary: ID?
    private var most = 0
    private var dragged = false
    private var lastTap: (at: CGPoint, when: Date)?
    // The second finger while the first is the pointer's: the button, at the pointer.
    private var button: ID?
    private var buttonMoved = false
    private var buttonSpent = false
    private var buttonHeld = false
    private var lastButtonTap: Date?
    /// The second finger landed while the first was resting, or with it (`TouchFeel.together`):
    /// the two may yet be a pinch (`mayPinch`).
    private var pinchable = false
    /// When this touch's first finger landed.
    private var landed = Date.distantPast
    /// The held left button has been felt grabbing (held still, or dragged), so its let go is felt too.
    private var grabbed = false
    /// Flipped: this touch landed as the second of a pair (`pending`, where the tap was), so its hold
    /// is a right click there and a quick lift the double-click's second click.
    private var paired: CGPoint?
    /// Two fingers, the right button (TwoTap): this touch's fingers, all but Precision's sliding one.
    private var two = TwoTap<ID>()
    /// Two fingers held: the right button is down.
    private var rightHeld = false

    /// When the hold falls due (nil: none can now): TouchLayer calls `holdDue` then.
    private(set) var holdAt: Date?

    init(slop: CGFloat) { self.slop = slop }

    var isIdle: Bool { phase == .idle }

    /// Two fingers that may still become the play layouts' pinch (TouchLayer): the second landed
    /// while the first was resting, or with it (within `TouchFeel.together`, however far the first
    /// had already spread: a pinch's fingers move as they land, past a tap's slop of a few points),
    /// not after a slide (that's Precision); it is no button yet (no
    /// hold, no held left), and both have moved off where they landed. A finger resting while the
    /// other slides is the button, never half a pinch.
    var mayPinch: Bool {
        guard pinchable, !buttonSpent, !buttonHeld, !rightHeld, let p = primary, let b = button,
              let fp = fingers[p], let fb = fingers[b] else { return false }
        return distance(fp.start, fp.last) > slop && distance(fb.start, fb.last) > slop
    }

    mutating func down(_ id: ID, at p: CGPoint, now: Date = .now) -> [Act] {
        guard !fingers.isEmpty else { return first(id, p, now) }
        fingers[id] = Finger(start: p, last: p); most = max(most, fingers.count)
        let resting = phase == .pending
        let together = now.timeIntervalSince(landed) < TouchFeel.together
        // After a slide (Precision), the sliding finger is no part of a two-finger tap: the others are.
        if dragged, !together, button == nil { two = TwoTap() }
        two.land(id, at: p, now: now)
        if two.live { holdAt = now.addingTimeInterval(TouchFeel.hold) }    // the pair's hold, from the second's landing
        if resting { phase = .pointer; holdAt = nil }    // a finger resting is the pointer's now
        guard phase == .pointer, button == nil else { return [] }   // a third finger, or after a hold: nothing
        button = id; buttonMoved = false; buttonSpent = false; pinchable = resting || together
        // Tap, then at once touch and hold: the left held at the pointer (a quick lift: the double-click).
        if pairs, let t = lastButtonTap, now.timeIntervalSince(t) < TouchFeel.again {
            buttonHeld = true; lastButtonTap = nil; pinchable = false; grabbed = false
            holdAt = now.addingTimeInterval(TouchFeel.hold)     // the grab's feel, if it stays
            return [.press(.left), .feel(.click)]
        }
        holdAt = now.addingTimeInterval(TouchFeel.hold)
        return []
    }

    private mutating func first(_ id: ID, _ p: CGPoint, _ now: Date) -> [Act] {
        fingers = [id: Finger(start: p, last: p)]; primary = id; landed = now
        two = TwoTap(); two.land(id, at: p, now: now)
        most = 1; dragged = false
        button = nil; buttonHeld = false; lastButtonTap = nil; pinchable = false; grabbed = false; paired = nil
        if pairs, let t = lastTap, now.timeIntervalSince(t.when) < TouchFeel.again, distance(p, t.at) < TouchFeel.againReach {
            if flipped {
                // Flipped: nothing pressed yet; the hold (a right click) or the lift (the double-click) says which.
                phase = .pending; holdAt = now.addingTimeInterval(TouchFeel.hold); lastTap = nil; paired = t.at
                return []
            }
            // Tap, then at once touch and hold: the left button held, where the tap was. A quick lift
            // lets go at once: the game's double-click, its second click never kept back.
            phase = .held; holdAt = now.addingTimeInterval(TouchFeel.hold); lastTap = nil   // the grab's feel, if it stays
            return [.point(t.at), .press(.left), .feel(.click)]
        }
        phase = .pending; holdAt = now.addingTimeInterval(TouchFeel.hold)
        return []
    }

    mutating func move(_ id: ID, to p: CGPoint, now: Date = .now) -> [Act] {
        guard var f = fingers[id] else { return [] }
        let step = CGPoint(x: p.x - f.last.x, y: p.y - f.last.y)
        let travel = CGPoint(x: p.x - f.start.x, y: p.y - f.start.y)
        f.last = p; fingers[id] = f
        two.move(id, to: p)
        switch phase {
        case .pending:
            guard distance(f.start, p) > slop else { return [] }
            phase = .pointer; dragged = true; holdAt = nil
            return [.nudge(travel)]          // the whole way from the landing: nothing inside the slop is lost
        case .pointer:
            if id == primary {
                if !dragged { guard distance(f.start, p) > slop else { return [] }; dragged = true; return grab() + [.nudge(travel)] }
                return grab() + [.nudge(step)]      // the second finger's held button, dragged: its thunk
            }
            if id == button, !buttonMoved, distance(f.start, p) > slop {
                buttonMoved = true
                if !buttonHeld, !two.live { holdAt = nil }
            }
            return []
        case .held:
            guard id == primary else { return [] }
            return (distance(f.start, p) > slop ? grab() : []) + [.point(p)]
        case .spent, .idle:
            return []
        }
    }

    mutating func up(_ id: ID, now: Date = .now) -> [Act] {
        guard let f = fingers.removeValue(forKey: id) else { return [] }
        var acts: [Act] = []
        let precision = primary.map { !two.has($0) } ?? false
        switch two.lift(id, now: now) {
        case .tap where phase == .pointer && !buttonHeld && !buttonSpent:
            // A two-finger tap: a right click at the pointer, as the first of the two lifts. With
            // Precision's finger still sliding the pointer, it steers on; otherwise the touch is done.
            acts = [.click(.right), .feel(.rightClick)]
            holdAt = nil; lastButtonTap = nil
            if precision { buttonSpent = true; if id == button { button = nil } } else { phase = .spent; button = nil }
            if fingers.isEmpty { acts += finish() }
            return acts
        case .letGo where rightHeld:
            // The held pair's last finger: the right button let go.
            rightHeld = false
            acts = [.release(.right), .feel(.letGo)]
            if id == button { button = nil }
            if fingers.isEmpty { acts += finish() }
            return acts
        default: break
        }
        switch phase {
        case .pending:
            if let at = paired {
                // Flipped, a pair's quick lift: the double-click's second click, where the first was.
                acts = [.point(at), .press(.left), .release(.left), .feel(.click)]
            } else {
                // A tap: a click where it landed.
                acts = [.point(f.start), .tap, .feel(.click)]
                lastTap = (f.start, now)
            }
            phase = .idle
        case .pointer:
            if id == button {
                acts = buttonLifted(now)
            } else if id == primary {
                // The pointer's finger lifted: the button's steers on (a held button stays held till the last lifts).
                primary = button ?? fingers.keys.first
                if button != nil { button = nil; if !buttonHeld { holdAt = nil } }
            }
        case .held:
            if fingers.isEmpty { acts = letGo(); lastTap = nil }
            else if id == primary { primary = fingers.keys.first }
        case .spent, .idle:
            break
        }
        if fingers.isEmpty { acts += finish() }
        return acts
    }

    /// The hold's moment (`holdAt`): whatever is still and down then is held.
    mutating func holdDue(now: Date = .now) -> [Act] {
        guard let due = holdAt, now >= due.addingTimeInterval(-0.01) else { return [] }
        holdAt = nil
        switch phase {
        case .pending:
            let at = paired ?? primary.flatMap { fingers[$0]?.start } ?? .zero
            lastTap = nil
            if flipped, paired == nil {
                // Flipped, held still: the left button held where it is, following the finger.
                phase = .held; grabbed = true
                return [.point(at), .press(.left), .feel(.grab)]
            }
            // Held still (flipped: a tap then hold): a right click there, and nothing more from this touch.
            phase = .spent
            return [.point(at), .click(.right), .feel(.rightClick)]
        case .pointer:
            if buttonHeld { return grab() }
            if two.holdDue(now: now) {
                // Two fingers held still: the right button held at the pointer till they lift (never flipped).
                rightHeld = true; buttonSpent = true; lastButtonTap = nil
                return [.press(.right), .feel(.grab)]
            }
            guard button != nil, !buttonMoved, !buttonSpent else { return [] }
            buttonSpent = true; lastButtonTap = nil; two.spoil()
            return [.click(.right), .feel(.rightClick)]
        case .held:
            return grab()
        case .spent, .idle:
            return []
        }
    }

    /// Everything let go (a pinch took the touch, play stopped): nothing stays held.
    mutating func cancel() -> [Act] {
        var acts: [Act] = []
        if phase == .held || buttonHeld { acts.append(.release(.left)) }
        if rightHeld { acts.append(.release(.right)); rightHeld = false }
        phase = .idle; fingers = [:]; primary = nil; button = nil; buttonHeld = false; pinchable = false; grabbed = false
        holdAt = nil; lastTap = nil; lastButtonTap = nil; paired = nil; two = TwoTap()
        return acts
    }

    /// The second finger has lifted: its tap, or the end of its held button.
    private mutating func buttonLifted(_ now: Date) -> [Act] {
        button = nil; holdAt = nil; pinchable = false
        if buttonHeld { buttonHeld = false; return letGo() }
        guard !buttonMoved, !buttonSpent else { return [] }
        lastButtonTap = now
        return [.click(.left), .feel(.click)]
    }

    private mutating func finish() -> [Act] {
        var acts: [Act] = []
        if buttonHeld { acts += letGo(); buttonHeld = false }
        if rightHeld { acts += [.release(.right), .feel(.letGo)]; rightHeld = false }
        let alone = dragged && most == 1
        phase = .idle; primary = nil; button = nil; holdAt = nil; paired = nil
        acts.append(.lifted(dragged: alone))
        return acts
    }

    /// The held left button, felt as it grabs (once: held still, or dragged; with the second finger
    /// held, the first's slide); nothing while no button is held.
    private mutating func grab() -> [Act] {
        guard phase == .held || buttonHeld, !grabbed else { return [] }
        grabbed = true
        return [.feel(.grab)]
    }

    /// The held left button let go: a faint tick only if its grab was felt (a quick double-click's isn't).
    private mutating func letGo() -> [Act] {
        defer { grabbed = false }
        return grabbed ? [.release(.left), .feel(.letGo)] : [.release(.left)]
    }

    private func distance(_ a: CGPoint, _ b: CGPoint) -> CGFloat { hypot(a.x - b.x, a.y - b.y) }
}

/// Direct Touch's left button as the game's look has it when it's sent, the trackpad's tap rule
/// (GameEngine.tap) for every left click and press: mid-line (`.talking`) the game's skip-line input,
/// with Grim's coat open (`.coat`) a coat tap; otherwise the button itself. A press it took for a
/// skip or a coat tap takes its release with it, so a quick tap tap to skip two lines never picks
/// a dialogue choice with a real click (docs/SKIPLINE.md). Pure, for DirectTouchTest.
struct DirectLook {
    enum Kind { case click, press, release }
    enum Send: Equatable { case button, skipLine, coat, drop }
    private var took = false

    mutating func left(_ kind: Kind, talking: Bool, coat: Bool) -> Send {
        switch kind {
        case .release:
            defer { took = false }
            return took ? .drop : .button
        case .click, .press:
            let send: Send = coat ? .coat : talking ? .skipLine : .button
            if kind == .press { took = send != .button }
            return send
        }
    }
}

/// Direct Touch's hands on the game: the rules' answers sent to it, in the order they came. A left
/// click or press waits on the game's look (DirectLook: mid-line it's a skip), so every answer goes
/// through one chain, and a press never lands inside the click before it (`ScummVMEngine.tapHold`).
@MainActor
final class DirectPad {
    private let engine: any GameEngine
    private let mouse: PlayMouse
    private var rules: DirectTouch<AnyHashable>
    private var look = DirectLook()
    /// The picture, in the touch's points: a place there is a place in the game.
    var picture: CGRect = .zero
    /// Points per game pixel the pointer moves for a slide (the trackpad's speed, TouchLayer.speed).
    var scale: CGFloat = 1
    /// The play screen's: a haptic (TouchLayer's, TouchHaptic), Grim's coat taps.
    var felt: (TouchHaptic) -> Void = { _ in }
    /// One finger's tap while Grim's coat is open, where it landed (it goes by the screen's thirds, not the pointer).
    var coatTap: (CGPoint) -> Void = { _ in }
    /// The pointer stays still (Grim's coat is open).
    var still = false
    /// The game's Hold action is Left hold (HoldAction), as TouchLayer read it when this touch landed.
    var flipped = false
    /// Every finger is up: how the touch went (Grim's flick reads it).
    var lifted: (Touch) -> Void = { _ in }
    struct Touch {
        /// One finger alone slid.
        var dragged = false
        /// The first finger's start and end, in the touch's points; quick enough for a flick (TouchFeel.flick).
        var start: CGPoint, end: CGPoint
        var quick = false
        /// Where the pointer was as it began.
        var before: CGPoint
    }
    /// This touch so far (the first finger's), and its first finger.
    private var touch = Touch(start: .zero, end: .zero, before: .zero)
    private var first: AnyHashable?
    private var began = Date.distantPast

    private var chain: Task<Void, Never>?
    private var holdTask: Task<Void, Never>?
    /// When the last click went down: a press waits till it is let go.
    private var clickedAt = Date.distantPast
    private var pressedAt = Date.distantPast
    /// When the pointer last jumped to a finger: a button waits a frame or two after it, so the game
    /// has seen the pointer there first (Tony opens its verbs only over a thing it has named).
    private var pointedAt = Date.distantPast
    static let settle: TimeInterval = 0.06

    init(engine: any GameEngine, mouse: PlayMouse) {
        self.engine = engine; self.mouse = mouse
        rules = DirectTouch(slop: TouchFeel.slop)
    }

    /// A new touch: no pairs, and no flip, while the coat is open.
    private func fresh() { if rules.isIdle { rules.pairs = !still; rules.flipped = flipped && !still } }

    /// The two fingers may still be the play layouts' pinch (DirectTouch.mayPinch).
    var mayPinch: Bool { rules.mayPinch }

    func down(_ id: AnyHashable, at p: CGPoint) {
        if rules.isIdle { first = id; began = .now; touch = Touch(start: p, end: p, before: mouse.cursor) }
        fresh(); run(rules.down(id, at: p))
    }
    func move(_ id: AnyHashable, to p: CGPoint) {
        if id == first { touch.end = p }
        run(rules.move(id, to: p))
    }
    func up(_ id: AnyHashable) {
        touch.quick = Date.now.timeIntervalSince(began) < TouchFeel.flick
        run(rules.up(id))
    }
    func cancel() { run(rules.cancel()) }

    /// A place in the touch's points, as a game pixel (DirectPad.pixel).
    func game(_ p: CGPoint) -> CGPoint {
        guard picture.width > 0, picture.height > 0 else { return mouse.cursor }
        return Self.pixel(p, picture: picture, native: engine.nativeSize)
    }

    /// A place, as a game pixel of a picture `native` big drawn at `picture`: never past the picture (a
    /// tap in the glow beside it is its edge), and a tap within `TouchFeel.edge` of an edge is ON it, the
    /// outermost row or column (Simon's law, 29 Dec 2026): a room's exit is often its very last row (a
    /// Sierra room's south edge: King's Quest VI's catacombs), a pixel or two of the screen at its very
    /// edge, where no fingertip lands exactly. The trackpad's pointer gets there by sliding past it.
    nonisolated static func pixel(_ p: CGPoint, picture: CGRect, native n: CGSize) -> CGPoint {
        func axis(_ v: CGFloat, _ lo: CGFloat, _ length: CGFloat, _ pixels: CGFloat) -> CGFloat {
            if v - lo < TouchFeel.edge { return 0 }
            if lo + length - v < TouchFeel.edge { return pixels - 1 }
            return min(max(0, (v - lo) / length * pixels), pixels - 1)
        }
        return CGPoint(x: axis(p.x, picture.minX, picture.width, n.width), y: axis(p.y, picture.minY, picture.height, n.height))
    }

    private func run(_ acts: [DirectTouch<AnyHashable>.Act]) {
        schedule()
        guard !acts.isEmpty else { return }
        let before = chain, t = touch       // this touch as it is now: the next may begin before these are done
        chain = Task { [weak self] in
            await before?.value
            guard let self else { return }
            for a in acts { await self.act(a, t) }
        }
    }

    /// The hold's moment, as the rules have it now.
    private func schedule() {
        holdTask?.cancel()
        guard let due = rules.holdAt else { return }
        holdTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(max(0, due.timeIntervalSinceNow)))
            guard !Task.isCancelled, let self else { return }
            self.run(self.rules.holdDue())
        }
    }

    /// A left click or press, by the game's look now (DirectLook): true to send the button itself;
    /// otherwise the skip or the coat tap is done here.
    private func looked(_ kind: DirectLook.Kind, _ t: Touch) async -> Bool {
        let state = await engine.touchState()
        switch look.left(kind, talking: state.contains(.talking), coat: state.contains(.coat)) {
        case .button: return true
        case .skipLine: clickedAt = .now; engine.skipLine()
        case .coat: coatTap(t.start)
        case .drop: break
        }
        return false
    }

    private func settled() async {
        let wait = Self.settle - Date.now.timeIntervalSince(pointedAt)
        if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
    }

    private func act(_ a: DirectTouch<AnyHashable>.Act, _ t: Touch) async {
        let hold = mouse.minHold
        switch a {
        case .point(let p):
            guard !still else { return }
            mouse.cursor = game(p); engine.hover(at: mouse.cursor); pointedAt = .now
        case .nudge(let d):
            guard !still else { return }
            let c = mouse.cursor, n = engine.nativeSize
            mouse.cursor = CGPoint(x: min(max(c.x + d.x / scale, 0), n.width - 1), y: min(max(c.y + d.y / scale, 0), n.height - 1))
            engine.hover(at: mouse.cursor)
        case .tap, .click(.left):
            await settled()
            guard await looked(.click, t) else { return }
            clickedAt = .now
            engine.click(.left, at: mouse.cursor)
        case .click(let b):
            await settled()
            clickedAt = .now
            engine.click(b, at: mouse.cursor)
        case .press(let b):
            // Never inside the click before (its own release would let this go too soon).
            let wait = Double(hold + 10) / 1000 - Date.now.timeIntervalSince(clickedAt)
            if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
            await settled()
            if b == .left, await !looked(.press, t) { return }
            pressedAt = .now
            engine.press(b, down: true, at: mouse.cursor)
        case .release(let b):
            if b == .left, look.left(.release, talking: false, coat: false) == .drop { return }   // its press was a skip or a coat tap
            // A quick tap-and-hold's lift is the game's second click: held long enough to be seen.
            let wait = Double(hold) / 1000 - Date.now.timeIntervalSince(pressedAt)
            if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
            engine.press(b, down: false, at: mouse.cursor)
        case .feel(let f): felt(f)
        case .lifted(let dragged): var t = t; t.dragged = dragged; lifted(t)
        }
    }
}

#if DEBUG
extension DirectPad {
    /// `touch:down:<id>:<x>/<y>`, `touch:move:<id>:<x>/<y>`, `touch:up:<id>`, `touch:cancel`
    /// (`-steps-live`): a finger as TouchLayer tells it, `x`/`y` in game pixels (placed on the
    /// picture), for watching what reaches the game with `-pointer-log`. `touch:wait:<ms>` pauses.
    func step(_ line: String) async {
        let p = line.split(separator: ":").map(String.init)
        guard p.count >= 2 else { return }
        func at() -> CGPoint? {
            guard p.count > 3 else { return nil }
            let v = p[3].split(separator: "/").compactMap { Double($0) }
            guard v.count == 2, picture.width > 0 else { return nil }
            let n = engine.nativeSize
            return CGPoint(x: picture.minX + v[0] / n.width * picture.width, y: picture.minY + v[1] / n.height * picture.height)
        }
        let id = AnyHashable(p.count > 2 ? p[2] : "")
        switch p[1] {
        case "down": if let q = at() { down(id, at: q) }
        case "move": if let q = at() { move(id, to: q) }
        case "up": up(id)
        case "cancel": cancel()
        case "wait": try? await Task.sleep(for: .milliseconds(Int(p.count > 2 ? p[2] : "") ?? 100))
        default: AppLog.note("touch step: ? %@", line)
        }
    }
}
#endif

#if DEBUG
/// Direct Touch's rules, case by case (`-sync-test`, in sync-test.txt): every gesture of the one set.
enum DirectTouchTest {
    static func run(_ check: (String, Bool) -> Void) {
        typealias T = DirectTouch<String>
        let t0 = Date(timeIntervalSince1970: 1_800_000_000)
        func at(_ s: Double) -> Date { t0.addingTimeInterval(s) }
        let a = CGPoint(x: 100, y: 100), b = CGPoint(x: 200, y: 150), far = CGPoint(x: 160, y: 100)
        func presses(_ acts: [T.Act]) -> [T.Act] { acts.filter { switch $0 { case .click, .press, .release, .tap: true; default: false } } }

        // Tap: a left click at the finger.
        var r = T(slop: 4)
        var acts = r.down("1", at: a, now: at(0)) + r.up("1", now: at(0.1))
        check("direct: a tap clicks where it lands", acts.prefix(2) == [.point(a), .tap] && presses(acts) == [.tap])

        // Tap tap: the first tap's click at once, then the second's press and release there (a double-click).
        r = T(slop: 4)
        acts = r.down("1", at: a, now: at(0)) + r.up("1", now: at(0.1))
        let second = r.down("2", at: CGPoint(x: 104, y: 102), now: at(0.25)) + r.up("2", now: at(0.3))
        check("direct: tap tap is a double-click at the first tap", presses(acts) == [.tap]
              && second.first == .point(a) && presses(second) == [.press(.left), .release(.left)])
        check("direct: a double-click is felt as two light taps, no grab", (acts + second).filter { if case .feel = $0 { true } else { false } } == [.feel(.click), .feel(.click)])

        // Tap, then touch and hold: the left held, following the finger, let go on the lift.
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1))
        acts = r.down("2", at: a, now: at(0.2))
        let dragTo = r.move("2", to: b, now: at(0.8)), let1 = r.up("2", now: at(1))
        check("direct: tap then hold drags with the left held", presses(acts) == [.press(.left)] && dragTo == [.feel(.grab), .point(b)]
              && presses(let1) == [.release(.left)] && r.holdAt == nil)
        check("direct: a held button's feels: a light tap as it lands, a thunk as it drags, a tick as it lets go",
              acts.contains(.feel(.click)) && let1.contains(.feel(.letGo)))
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1))
        let still = r.down("2", at: a, now: at(0.2)) + r.holdDue(now: at(0.6)) + r.up("2", now: at(0.9))
        check("direct: tap then hold held still: grabbed, felt, let go", presses(still) == [.press(.left), .release(.left)]
              && still.filter { $0 == .feel(.grab) || $0 == .feel(.letGo) } == [.feel(.grab), .feel(.letGo)])

        // A second touch far from the tap, or too late: a tap of its own.
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1))
        acts = r.down("2", at: CGPoint(x: 300, y: 300), now: at(0.2)) + r.up("2", now: at(0.25))
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1))
        let late = r.down("2", at: a, now: at(0.9)) + r.up("2", now: at(0.95))
        check("direct: a second touch far away or late is its own tap", presses(acts) == [.tap] && presses(late) == [.tap])

        // Hold still: a right click at the finger, felt; the rest of the touch does nothing.
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0))
        let due = r.holdAt
        acts = r.holdDue(now: at(0.4))
        let after = r.move("1", to: b, now: at(0.6)) + r.up("1", now: at(0.7))
        check("direct: a hold right-clicks at the finger, felt firmer", due == at(TouchFeel.hold) && acts == [.point(a), .click(.right), .feel(.rightClick)]
              && presses(after).isEmpty)
        check("direct: a tap after a hold is a tap, not a tap-hold", presses(r.down("2", at: a, now: at(0.8)) + r.up("2", now: at(0.85))) == [.tap])

        // Slide: the pointer nudged from where it is, nothing pressed, no hold, nothing on the lift.
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0))
        acts = r.move("1", to: CGPoint(x: 102, y: 100), now: at(0.05))
        let started = r.move("1", to: far, now: at(0.1)), more = r.move("1", to: CGPoint(x: 170, y: 110), now: at(0.2))
        let noHold = r.holdAt == nil && r.holdDue(now: at(1)).isEmpty
        let lift = r.up("1", now: at(1.1))
        check("direct: a slide inside the slop is still", acts.isEmpty)
        check("direct: a slide nudges the pointer the whole way from the landing (the slop is caught up), nothing pressed", started == [.nudge(CGPoint(x: 60, y: 0))] && more == [.nudge(CGPoint(x: 10, y: 10))])
        check("direct: once a slide, no hold", noHold)
        check("direct: a slide's lift clicks nothing", presses(lift).isEmpty && lift.last == .lifted(dragged: true))

        // A second finger while the first slides: the same set at the pointer.
        func sliding() -> T { var d = T(slop: 4); _ = d.down("1", at: a, now: at(0)); _ = d.move("1", to: far, now: at(0.1)); return d }
        r = sliding()
        acts = r.down("2", at: b, now: at(0.5)) + r.up("2", now: at(0.6))
        check("direct: second finger: a tap is a left click at the pointer", presses(acts) == [.click(.left)] && !acts.contains { if case .point = $0 { true } else { false } })
        let again = r.down("3", at: b, now: at(0.75)) + r.up("3", now: at(0.8))
        check("direct: second finger: tap tap is a double-click", presses(again) == [.press(.left), .release(.left)])
        r = sliding()
        _ = r.down("2", at: b, now: at(0.5)); _ = r.up("2", now: at(0.6))
        acts = r.down("3", at: b, now: at(0.7))
        let slid = r.move("1", to: CGPoint(x: 190, y: 120), now: at(1.0)), released = r.up("3", now: at(1.5))
        check("direct: second finger: tap then hold holds the left while the first slides",
              presses(acts) == [.press(.left)] && slid == [.feel(.grab), .nudge(CGPoint(x: 30, y: 20))] && presses(released) == [.release(.left)])
        r = sliding()
        _ = r.down("2", at: b, now: at(0.5))
        acts = r.holdDue(now: at(0.9)) + r.up("2", now: at(1.0))
        check("direct: second finger: a hold is a right click at the pointer", presses(acts) == [.click(.right)] && acts.contains(.feel(.rightClick)))
        r = sliding()
        _ = r.down("2", at: b, now: at(0.5)); _ = r.move("2", to: CGPoint(x: 260, y: 150), now: at(0.6))
        acts = r.holdDue(now: at(0.9)) + r.up("2", now: at(1.0))
        check("direct: second finger: one that moves clicks nothing", presses(acts).isEmpty)

        // A finger resting still, then a second's tap (later than together): the button at the pointer, the rest's hold gone.
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0))
        acts = r.down("2", at: b, now: at(0.25)) + r.up("2", now: at(0.35)) + r.up("1", now: at(0.45))
        check("direct: a finger resting, then a second's tap, is a left click at the pointer",
              presses(acts) == [.click(.left)] && !acts.contains(.click(.right)) && acts.last == .lifted(dragged: false))

        // The two-finger tap (1.10.0): two fingers landing together and lifting soon, a right click at
        // the pointer as the first lifts, felt as a hold's; never a left click first, never the finger's place.
        func twoTap(_ r: inout T, firstUp: String = "1") -> [T.Act] {
            r.down("1", at: a, now: at(0)) + r.down("2", at: b, now: at(0.05)) + r.move("1", to: CGPoint(x: 103, y: 101), now: at(0.1))
                + r.up(firstUp, now: at(0.2)) + r.up(firstUp == "1" ? "2" : "1", now: at(0.23))
        }
        r = T(slop: 4)
        acts = twoTap(&r)
        check("direct: a two-finger tap is one right click at the pointer, no left click first",
              presses(acts) == [.click(.right)] && acts.contains(.feel(.rightClick)) && !acts.contains { if case .point = $0 { true } else { false } }
              && acts.last == .lifted(dragged: false))
        r = T(slop: 4)
        acts = twoTap(&r, firstUp: "2")
        check("direct: a two-finger tap whose second finger lifts first is the same right click", presses(acts) == [.click(.right)])
        r = T(slop: 4); r.flipped = true
        acts = twoTap(&r)
        check("direct flipped: a two-finger tap is still a right click at the pointer", presses(acts) == [.click(.right)])
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.down("2", at: b, now: at(0.05))
        _ = r.move("1", to: CGPoint(x: 70, y: 100), now: at(0.1)); _ = r.move("2", to: CGPoint(x: 240, y: 160), now: at(0.12))
        let spreading = r.mayPinch
        acts = r.up("1", now: at(0.2)) + r.up("2", now: at(0.22))
        check("direct: a pair that spreads is the pinch's, no click", spreading && presses(acts).isEmpty)
        // Two fingers are the whole right button: a double tap two right clicks, a hold the right held.
        r = T(slop: 4)
        acts = twoTap(&r)
        let again2 = r.down("3", at: a, now: at(0.28)) + r.down("4", at: b, now: at(0.3)) + r.up("3", now: at(0.36)) + r.up("4", now: at(0.38))
        check("direct: a two-finger double tap is two right clicks, inside the double-click time, no left",
              presses(acts) == [.click(.right)] && presses(again2) == [.click(.right)] && 0.36 - 0.2 < TouchFeel.again)
        func twoHeld(_ r: inout T) -> (held: [T.Act], slid: [T.Act], firstUp: [T.Act], lastUp: [T.Act]) {
            _ = r.down("1", at: a, now: at(0)); _ = r.down("2", at: b, now: at(0.05))
            let held = r.holdDue(now: at(0.45)), pinch = r.mayPinch
            let slid = r.move("1", to: CGPoint(x: 140, y: 120), now: at(0.6)) + r.move("2", to: CGPoint(x: 240, y: 170), now: at(0.6))
            return (held + (pinch ? [.tap] : []), slid, r.up("1", now: at(0.8)), r.up("2", now: at(0.9)))
        }
        r = T(slop: 4)
        var h = twoHeld(&r)
        check("direct: a two-finger hold is the right button held at the pointer, a thunk", h.held == [.press(.right), .feel(.grab)])
        check("direct: sliding on with the right held moves the pointer (a right drag), no pinch, nothing let go",
              h.slid.contains(.nudge(CGPoint(x: 40, y: 20))) && presses(h.slid).isEmpty)
        check("direct: the right button is let go only as the last of the two lifts", presses(h.firstUp).isEmpty
              && presses(h.lastUp) == [.release(.right)] && h.lastUp.contains(.feel(.letGo)))
        r = T(slop: 4); r.flipped = true
        h = twoHeld(&r)
        check("direct flipped: a two-finger hold is still the right button held (two fingers never flip)",
              presses(h.held) == [.press(.right)] && presses(h.lastUp) == [.release(.right)])
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.down("2", at: b, now: at(0.05)); _ = r.holdDue(now: at(0.45))
        check("direct: a cancel lets the held right button go", r.cancel() == [.release(.right)] && r.isIdle)
        r = sliding()
        _ = r.down("2", at: b, now: at(0.5)); _ = r.down("3", at: CGPoint(x: 240, y: 150), now: at(0.55))
        acts = r.holdDue(now: at(0.95)) + r.up("3", now: at(1.1)) + r.up("2", now: at(1.2))
        let steers = r.move("1", to: CGPoint(x: 190, y: 120), now: at(1.3))
        check("direct: Precision, two further fingers held are the right held, let go as they lift, the slide steering on",
              presses(acts) == [.press(.right), .release(.right)] && steers == [.nudge(CGPoint(x: 30, y: 20))])
        // Precision: the sliding finger is no part of it; two further fingers' tap is the right click, and the slide steers on.
        r = sliding()
        acts = r.down("2", at: b, now: at(0.5)) + r.down("3", at: CGPoint(x: 240, y: 150), now: at(0.55))
            + r.up("3", now: at(0.65)) + r.up("2", now: at(0.68))
        let steersOn = r.move("1", to: CGPoint(x: 190, y: 120), now: at(0.8))
        check("direct: Precision, two further fingers' tap is a right click at the pointer, the slide steers on",
              presses(acts) == [.click(.right)] && steersOn == [.nudge(CGPoint(x: 30, y: 20))])
        r = sliding()
        acts = r.down("2", at: b, now: at(0.5)) + r.up("2", now: at(0.6)) + r.down("3", at: b, now: at(1.0)) + r.holdDue(now: at(1.4)) + r.up("3", now: at(1.5))
        check("direct: Precision unchanged: the second finger's tap a left click, its hold a right click", presses(acts) == [.click(.left), .click(.right)])

        // Let go of everything: nothing stays held.
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1)); _ = r.down("2", at: a, now: at(0.2))
        check("direct: a cancel lets a held button go", r.cancel() == [.release(.left)] && r.isIdle)

        // Mid-line, quick taps skip line after line: the pair's press is a skip too, its release
        // dropped, so no real click lands on a dialogue choice (DirectLook; the trackpad's tap rule).
        func sent(_ acts: [T.Act], _ look: inout DirectLook, talking: Bool, coat: Bool = false) -> [DirectLook.Send] {
            acts.compactMap { a in
                switch a {
                case .tap, .click(.left): look.left(.click, talking: talking, coat: coat)
                case .press(.left): look.left(.press, talking: talking, coat: coat)
                case .release(.left): look.left(.release, talking: talking, coat: coat)
                default: nil
                }
            }
        }
        var look = DirectLook()
        r = T(slop: 4)
        acts = r.down("1", at: a, now: at(0)) + r.up("1", now: at(0.1)) + r.down("2", at: a, now: at(0.2)) + r.up("2", now: at(0.25))
        check("direct: mid-line, tap tap skips two lines and clicks nothing", sent(acts, &look, talking: true) == [.skipLine, .skipLine, .drop])
        r = sliding()
        acts = r.down("2", at: b, now: at(0.5)) + r.up("2", now: at(0.6)) + r.down("3", at: b, now: at(0.7)) + r.up("3", now: at(0.75))
        check("direct: mid-line, the second finger's taps skip too", sent(acts, &look, talking: true) == [.skipLine, .skipLine, .drop])
        r = T(slop: 4)
        acts = r.down("1", at: a, now: at(0)) + r.up("1", now: at(0.1)) + r.down("2", at: a, now: at(0.2)) + r.up("2", now: at(0.25))
        check("direct: not mid-line, tap tap is the double-click", sent(acts, &look, talking: false) == [.button, .button, .button])
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1))
        acts = r.down("2", at: a, now: at(0.2)) + r.cancel()
        check("direct: a cancel after a pair's skip lets nothing go", sent(acts, &look, talking: true) == [.skipLine, .drop])

        // Grim's coat open: each tap a coat tap of its own, never a pair's press.
        r = T(slop: 4); r.pairs = false
        acts = r.down("1", at: a, now: at(0)) + r.up("1", now: at(0.1)) + r.down("2", at: a, now: at(0.2)) + r.up("2", now: at(0.25))
        check("direct: coat open, tap tap is two coat taps", presses(acts) == [.tap, .tap] && sent(acts, &look, talking: false, coat: true) == [.coat, .coat])

        // Flipped (Hold action at Left hold): the first finger's hold and tap then hold swap; nothing else changes.
        func flip() -> T { var f = T(slop: 4); f.flipped = true; return f }
        r = flip()
        _ = r.down("1", at: a, now: at(0))
        acts = r.holdDue(now: at(0.4))
        let flipDrag = r.move("1", to: b, now: at(0.6)), flipLet = r.up("1", now: at(0.8))
        check("direct flipped: a hold holds the left button at the finger, a thunk", acts == [.point(a), .press(.left), .feel(.grab)])
        check("direct flipped: slide on to drag, lift lets go with a tick", flipDrag == [.point(b)]
              && presses(flipLet) == [.release(.left)] && flipLet.contains(.feel(.letGo)))
        r = flip()
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1))
        acts = r.down("2", at: CGPoint(x: 104, y: 102), now: at(0.2))
        let flipRight = r.holdDue(now: at(0.6)), flipAfter = r.move("2", to: b, now: at(0.7)) + r.up("2", now: at(0.8))
        check("direct flipped: tap then hold right-clicks where the tap was", presses(acts).isEmpty
              && flipRight == [.point(a), .click(.right), .feel(.rightClick)] && presses(flipAfter).isEmpty)
        r = flip()
        acts = r.down("1", at: a, now: at(0)) + r.up("1", now: at(0.1))
        let flipSecond = r.down("2", at: CGPoint(x: 104, y: 102), now: at(0.25)) + r.up("2", now: at(0.3))
        check("direct flipped: tap and tap tap unchanged", presses(acts) == [.tap] && acts.first == .point(a)
              && flipSecond.first == .point(a) && presses(flipSecond) == [.press(.left), .release(.left)])
        r = flip()
        _ = r.down("1", at: a, now: at(0)); _ = r.up("1", now: at(0.1)); _ = r.down("2", at: a, now: at(0.2))
        acts = r.move("2", to: far, now: at(0.3)) + r.holdDue(now: at(0.7)) + r.up("2", now: at(0.8))
        check("direct flipped: a tap then a slide only points", presses(acts).isEmpty && acts.contains { if case .nudge = $0 { true } else { false } })
        r = flip()
        _ = r.down("1", at: a, now: at(0)); _ = r.holdDue(now: at(0.4))
        check("direct flipped: a cancel lets a held button go", r.cancel() == [.release(.left)] && r.isIdle)
        r = flip()
        _ = r.down("1", at: a, now: at(0)); _ = r.move("1", to: far, now: at(0.1))
        acts = r.down("2", at: b, now: at(0.5)) + r.holdDue(now: at(0.9)) + r.up("2", now: at(1.0))
        check("direct flipped: the second finger's hold is still a right click", presses(acts) == [.click(.right)])

        // The pinch never takes Precision: a second finger resting while the first slides is the button.
        r = sliding()
        _ = r.down("2", at: b, now: at(0.5))
        _ = r.move("1", to: CGPoint(x: 60, y: 100), now: at(0.6))
        check("direct: no pinch while the second finger rests as the button", !r.mayPinch)
        _ = r.move("2", to: CGPoint(x: 260, y: 150), now: at(0.7))
        check("direct: no pinch after a slide, even when both move", !r.mayPinch)
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.down("2", at: b, now: at(0.05))
        _ = r.move("1", to: CGPoint(x: 60, y: 100), now: at(0.1))
        check("direct: a resting second finger and one sliding is no pinch", !r.mayPinch)
        _ = r.move("2", to: CGPoint(x: 240, y: 160), now: at(0.15))
        check("direct: two fingers landing together and both moving may be a pinch", r.mayPinch)
        r = T(slop: 4)
        _ = r.down("1", at: a, now: at(0)); _ = r.down("2", at: b, now: at(0.05))
        _ = r.holdDue(now: at(0.5))
        _ = r.move("1", to: CGPoint(x: 60, y: 100), now: at(0.6)); _ = r.move("2", to: CGPoint(x: 240, y: 160), now: at(0.65))
        check("direct: once the second finger has held (a right click), no pinch", !r.mayPinch)
        // A real pinch out on a big screen (XB5732, 29 Dec 2026): the first finger is already spreading,
        // past a slop (then two game pixels: under 2 points in a 640 x 480 game; now TouchFeel.slop, but a fast spread can pass it),
        // before the second lands a frame or two later. Still a pinch; a slide then a finger is Precision.
        r = T(slop: 1.7)
        _ = r.down("1", at: a, now: at(0)); _ = r.move("1", to: CGPoint(x: 96, y: 100), now: at(0.016))
        _ = r.down("2", at: CGPoint(x: 110, y: 100), now: at(0.04))
        _ = r.move("1", to: CGPoint(x: 70, y: 100), now: at(0.06)); _ = r.move("2", to: CGPoint(x: 150, y: 100), now: at(0.06))
        check("direct: a pinch whose first finger spread before the second landed is a pinch", r.mayPinch)
        r = T(slop: 1.7)
        _ = r.down("1", at: a, now: at(0)); _ = r.move("1", to: far, now: at(0.1))
        _ = r.down("2", at: b, now: at(0.1 + TouchFeel.together))
        _ = r.move("1", to: CGPoint(x: 60, y: 100), now: at(0.4)); _ = r.move("2", to: CGPoint(x: 260, y: 150), now: at(0.4))
        check("direct: a slide, then a second finger later than together, is no pinch", !r.mayPinch)

        // Where a tap lands (DirectPad.pixel): an iPhone's 320 x 200 picture, 2 points a pixel.
        let pic = CGRect(x: 100, y: 0, width: 640, height: 400), n = CGSize(width: 320, height: 200)
        func px(_ x: CGFloat, _ y: CGFloat) -> CGPoint { DirectPad.pixel(CGPoint(x: x, y: y), picture: pic, native: n) }
        check("direct: a tap mid-picture is the pixel under it", px(420, 202) == CGPoint(x: 160, y: 101))
        check("direct: a tap near the bottom edge is on the last row (a room's south exit)",
              px(420, 400 - TouchFeel.edge + 1).y == 199 && px(420, 399).y == 199)
        check("direct: a tap near the top or a side edge is on the outermost row or column",
              px(420, TouchFeel.edge - 1).y == 0 && px(100 + TouchFeel.edge - 1, 200).x == 0 && px(740 - TouchFeel.edge + 1, 200).x == 319)
        check("direct: just inside the band's reach, a tap is still the pixel under it",
              px(420, 400 - TouchFeel.edge - 2).y == (400 - TouchFeel.edge - 2) / 2)
        check("direct: a tap in the glow beside the picture is its edge", px(50, 500) == CGPoint(x: 0, y: 199))
    }
}
#endif
