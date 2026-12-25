// Android: play/PointerSurface.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UIKit
import GameController

/// What a real mouse over the picture does to the game, as pure rules (Android's MouseRules, whose
/// PointerSurfaceTest holds them). The game's cursor goes where the pointer is; the left and right
/// buttons are the game's, one at a time, each half sent as it happens; off the picture the game's
/// cursor goes, so there's never two. `minHold`: the least a click holds the button down, in ms
/// (ScummVMEngine.tapHold): a quick click on a real mouse can be shorter than a game polls.
/// (Android's `back` has no twin: no iPad says a right click as Back.)
struct MouseRules {
    enum Act: Equatable {
        case hover(CGPoint)
        case press(PointerButton, CGPoint)
        /// Let go, `after` ms from now.
        case release(PointerButton, CGPoint, after: Int)
        /// The game's cursor hidden (the pointer is off the picture) or back.
        case away(Bool)
    }

    let minHold: Int
    private var held: (button: PointerButton, since: Date)?
    /// Every button has been up since the last press: only then does one go down again.
    private var armed = true
    /// The pointer is over the picture (the last word on it: a finger's touch takes it back).
    private var over = false
    /// The game's cursor is hidden for the pointer's being elsewhere.
    private(set) var away = false
    /// Where the pointer last was over the picture, in game pixels.
    private var at = CGPoint.zero

    init(minHold: Int) { self.minHold = minHold }

    /// The button the mouse is holding down.
    var holding: PointerButton? { held?.button }

    /// The mouse moved, or a button did: where it is (game pixels), whether that's over the picture,
    /// and which buttons are down. `fresh`: the first button of a press has just gone down.
    mutating func event(_ p: CGPoint, inside: Bool, left: Bool = false, right: Bool = false, fresh: Bool = false, now: Date = .now) -> [Act] {
        var acts: [Act] = []
        let any = left || right, was = held
        if fresh || !any { armed = true }
        if let was {
            at = p; acts.append(.hover(p))                       // a drag
            if !(was.button == .right ? right : left) { letGo(now, &acts); if any { armed = false } }
        }
        guard held == nil else { return acts }
        if inside {
            over = true
            if was == nil { at = p; acts.append(.hover(p)) }
            show(true, &acts)
            if any, armed {
                let b: PointerButton = right ? .right : .left
                held = (b, now); armed = false
                acts.append(.press(b, at))
            }
        } else if over || was != nil { over = false; show(false, &acts) }
        return acts
    }

    /// The mouse stops playing (a menu opens, play ends): nothing stays held, and the game's cursor
    /// goes with the pointer.
    mutating func leave(now: Date = .now) -> [Act] {
        var acts: [Act] = []
        letGo(now, &acts)
        if over { over = false; show(false, &acts) }
        return acts
    }

    /// A finger takes over: nothing stays held, and the game's cursor is back for it.
    mutating func finger(now: Date = .now) -> [Act] {
        var acts: [Act] = []
        letGo(now, &acts)
        over = false; show(true, &acts)
        return acts
    }

    private mutating func letGo(_ now: Date, _ acts: inout [Act]) {
        guard let h = held else { return }
        held = nil; armed = false
        acts.append(.release(h.button, at, after: max(0, minHold - Int(now.timeIntervalSince(h.since) * 1000))))
    }
    private mutating func show(_ shown: Bool, _ acts: inout [Act]) {
        guard away == shown else { return }
        away = !shown; acts.append(.away(away))
    }
}

/// The mouse of one play screen: the rules above, their answers sent to the game, and the game's
/// cursor, which the finger's trackpad (TouchLayer) and the mouse move alike, so each carries on
/// from where the other left it. The one writer of whether the game's cursor is kept off the screen
/// (a mouse off the picture; a fight, where every touch is the keypad's); otherwise it shows or
/// not as the game has it (pt_cursor.h).
@MainActor
final class PlayMouse {
    private let engine: any GameEngine
    private var rules: MouseRules
    /// Where the game's cursor is, in game pixels.
    var cursor = CGPoint(x: 160, y: 100)
    var fighting = false { didSet { hide() } }
    /// A quick click's button, still to be let go (`minHold`): till then the pointer's moves wait, so
    /// the click ends where it was made and the cursor goes on from there, never back to it.
    private var letGo: DispatchWorkItem?

    init(engine: any GameEngine, minHold: Int) { self.engine = engine; rules = MouseRules(minHold: minHold) }

    /// A mouse's move or button, `p` in game pixels (MouseRules.event).
    func event(_ p: CGPoint, inside: Bool, left: Bool = false, right: Bool = false, fresh: Bool = false) {
        act(rules.event(p, inside: inside, left: left, right: right, fresh: fresh))
    }
    func leave() { act(rules.leave()) }
    func finger() { act(rules.finger()) }
    var holding: PointerButton? { rules.holding }
    /// The least a click holds its button down, ms (MouseRules.minHold; Direct Touch's too).
    var minHold: Int { rules.minHold }

    /// The game in play: whether its cursor is kept off the screen, said once whatever was said before
    /// (the bridge forgets each session's hiding as it ends: pt::cursorSessionEnded).
    func boot() { hide() }

    private func hide() { engine.setCursorHidden(fighting || rules.away) }

    private func act(_ acts: [MouseRules.Act]) {
        for a in acts {
            switch a {
            case .hover(let p): cursor = p; if letGo == nil { engine.hover(at: p) }
            case .press(let b, let p):
                if let up = letGo { up.perform(); up.cancel() }       // the click before, first
                engine.press(b, down: true, at: p)
            case .release(let b, let p, let after):
                let up = DispatchWorkItem { [self] in
                    letGo = nil
                    engine.press(b, down: false, at: p)
                    if cursor != p { engine.hover(at: cursor) }
                }
                letGo = up
                if after > 0 { DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(after), execute: up) } else { up.perform() }
            case .away: hide()
            }
        }
    }
}

#if DEBUG
extension PlayMouse {
    /// `mouse:in:160/100:left` (`-steps-live`): the pointer over the picture there, left held; with no
    /// button named, none is held; `out`: beside the picture. What PointerSurface tells for a real one.
    func step(_ line: String) {
        let p = line.split(separator: ":").map(String.init)
        let v = p.count > 2 ? p[2].split(separator: "/").compactMap { Double($0) } : []
        guard v.count == 2 else { AppLog.note("mouse step: ? %@", line); return }
        let b = p.count > 3 ? p[3] : ""
        event(CGPoint(x: v[0], y: v[1]), inside: p[1] == "in", left: b == "left", right: b == "right", fresh: !b.isEmpty && holding == nil)
    }
}
#endif

/// A real pointer over the game (a mouse or trackpad on an iPad: Bluetooth, the Magic Keyboard):
/// the game's own cursor goes where it is, its left and right buttons are the game's (/// 19 Dec 2026). The same two-button mouse as the on-screen trackpad (TouchLayer), held in the
/// hand; the system's pointer is hidden over the picture, so there's one cursor, the game's. Lies
/// over the picture alone and takes only the pointer: a finger goes on through to the trackpad
/// under it. An iPhone has no pointer of its own (a mouse there is an accessibility setting's
/// taps), so there this is never reached.
struct PointerSurface: UIViewRepresentable {
    let mouse: PlayMouse
    let native: CGSize

    func makeUIView(context: Context) -> PointerView { PointerView(mouse: mouse, native: native) }
    func updateUIView(_ v: PointerView, context: Context) {}

    final class PointerView: UIView, UIPointerInteractionDelegate {
        private let mouse: PlayMouse
        private let native: CGSize

        init(mouse: PlayMouse, native: CGSize) {
            self.mouse = mouse; self.native = native
            super.init(frame: .zero)
            backgroundColor = .clear
            addGestureRecognizer(UIHoverGestureRecognizer(target: self, action: #selector(hovered(_:))))
            addInteraction(UIPointerInteraction(delegate: self))
        }
        required init?(coder: NSCoder) { fatalError() }

        /// The pointer's events only (hovering, a button pressed): a finger's pass through.
        override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
            let mine = event.map { $0.type == .hover || !$0.buttonMask.isEmpty } ?? false
            #if DEBUG
            if DevArgs.has("-pointer-log") { AppLog.note("pointer: hit %@ type=%d mask=%d at %.0f,%.0f in %.0fx%.0f", mine ? "MINE" : "pass", event?.type.rawValue ?? -1, event?.buttonMask.rawValue ?? -1, point.x, point.y, bounds.width, bounds.height) }
            #endif
            guard mine else { return nil }
            return super.hitTest(point, with: event)
        }

        func pointerInteraction(_ interaction: UIPointerInteraction, styleFor region: UIPointerRegion) -> UIPointerStyle? { .hidden() }

        /// A point in this view, in the game's pixels, never past its edges.
        private func game(_ p: CGPoint) -> CGPoint {
            guard bounds.width > 0, bounds.height > 0 else { return mouse.cursor }
            return CGPoint(x: min(max(0, p.x / bounds.width * native.width), native.width - 1),
                           y: min(max(0, p.y / bounds.height * native.height), native.height - 1))
        }

        /// The pointer moving with no button held (with one, it's the touch's: `told`).
        @objc private func hovered(_ g: UIHoverGestureRecognizer) {
            let at = g.location(in: self), inside = (g.state == .began || g.state == .changed) && bounds.contains(at)
            #if DEBUG
            if DevArgs.has("-pointer-log") { AppLog.note("pointer: hover state=%d at %.0f,%.0f %@", g.state.rawValue, at.x, at.y, inside ? "in" : "out") }
            #endif
            if mouse.holding == nil { mouse.event(game(at), inside: inside) }
        }

        /// A button's touch: where it is and what's down, as MouseRules hears it.
        private func told(_ touches: Set<UITouch>, _ event: UIEvent?, fresh: Bool = false, up: Bool = false) {
            guard let t = touches.first, t.type == .indirectPointer else { return }
            let p = t.location(in: self), mask = up ? [] : event?.buttonMask ?? []
            // A drag that names no button is still the one it began with; a press, the left.
            let silent = !up && mask.isEmpty, was = mouse.holding
            mouse.event(game(p), inside: bounds.contains(p),
                        left: mask.contains(.primary) || silent && was != .right, right: mask.contains(.secondary) || silent && was == .right,
                        fresh: fresh)
        }
        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) { told(touches, event, fresh: true) }
        override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) { told(touches, event) }
        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { told(touches, event, up: true) }
        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { told(touches, event, up: true) }
    }
}

/// ScummVM's own iOS backend steers its cursor from any GCMouse too (ios7_mouse_controller.mm: relative
/// moves and the buttons, from the mouse's connect notification on). Two hands on one cursor: ours
/// went where the pointer is, its own drifted by the mouse's moves, and while play was paused its
/// stream of moves buried the resume (19 Dec 2026). PointerSurface is the one way a mouse plays, so
/// its handlers are taken off each mouse, after it has set them.
@MainActor
enum EngineMouse {
    private static var watching: NSObjectProtocol?

    /// From play's start: every mouse there is now, and each that connects later.
    static func quiet() {
        GCMouse.mice().forEach(silence)
        guard watching == nil else { return }
        watching = NotificationCenter.default.addObserver(forName: .GCMouseDidConnect, object: nil, queue: .main) { n in
            // The backend's observer has set its handlers by now, or does on this turn: take them off after it.
            MainActor.assumeIsolated { DispatchQueue.main.async { (n.object as? GCMouse).map(silence) } }
        }
    }

    private static func silence(_ mouse: GCMouse) {
        guard let input = mouse.mouseInput else { return }
        input.mouseMovedHandler = nil
        input.leftButton.valueChangedHandler = nil
        input.rightButton?.valueChangedHandler = nil
        input.middleButton?.valueChangedHandler = nil
        input.scroll.valueChangedHandler = nil
    }
}
