// Android: none yet (a mouse, trackpad or keyboard of the player's own is iOS only for now: android/DECISIONS.md, 20 Dec 2026)
import SwiftUI
import UIKit
import GameController

/// A real pointer over the game (a mouse or trackpad on an iPad: Bluetooth, the Magic Keyboard):
/// the game's own cursor goes where it is, its left and right buttons are the game's (/// 19 Dec 2026). The same two-button mouse as the on-screen trackpad (TouchLayer), held in the
/// hand; the system's pointer is hidden over the picture, so there's one cursor, the game's. Lies
/// over the picture alone and takes only the pointer: a finger goes on through to the trackpad
/// under it. An iPhone has no pointer of its own (a mouse there is an accessibility setting's
/// taps), so there this is never reached.
struct PointerSurface: UIViewRepresentable {
    let engine: any GameEngine
    /// The least a click holds the button down, in ms (ScummVMEngine.tapHold): a quick click on a
    /// real mouse can be shorter than a game polls.
    let minHold: Int

    func makeUIView(context: Context) -> PointerView {
        let v = PointerView()
        v.engine = engine; v.minHold = minHold
        return v
    }
    func updateUIView(_ v: PointerView, context: Context) { v.engine = engine; v.minHold = minHold }

    final class PointerView: UIView, UIPointerInteractionDelegate {
        var engine: (any GameEngine)?
        var minHold = 60
        private var down: (button: PointerButton, at: Date)?
        /// The game's cursor shown for the pointer (hidden while the pointer is off the picture).
        private var showing = true

        override init(frame: CGRect) {
            super.init(frame: frame)
            backgroundColor = .clear
            addGestureRecognizer(UIHoverGestureRecognizer(target: self, action: #selector(hovered(_:))))
            addInteraction(UIPointerInteraction(delegate: self))
        }
        required init?(coder: NSCoder) { fatalError() }

        /// The pointer's events only (hovering, a button pressed): a finger's pass through.
        override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
            let mine = event.map { $0.type == .hover || !$0.buttonMask.isEmpty } ?? false
            #if DEBUG
            if DevArgs.has("-pointer-log") { NSLog("pointer: hit %@ type=%d mask=%d at %.0f,%.0f in %.0fx%.0f", mine ? "MINE" : "pass", event?.type.rawValue ?? -1, event?.buttonMask.rawValue ?? -1, point.x, point.y, bounds.width, bounds.height) }
            #endif
            guard mine else { return nil }
            return super.hitTest(point, with: event)
        }

        func pointerInteraction(_ interaction: UIPointerInteraction, styleFor region: UIPointerRegion) -> UIPointerStyle? { .hidden() }

        /// A point in this view, in the game's pixels.
        private func game(_ p: CGPoint) -> CGPoint {
            guard let size = engine?.nativeSize, bounds.width > 0, bounds.height > 0 else { return .zero }
            return CGPoint(x: min(max(0, p.x / bounds.width * size.width), size.width - 1),
                           y: min(max(0, p.y / bounds.height * size.height), size.height - 1))
        }

        /// In over the picture: the game's cursor is the pointer. Out: it goes, so there's never two (the
        /// iPad's own is back over everything else), and it isn't left on the picture's edge.
        @objc private func hovered(_ g: UIHoverGestureRecognizer) {
            let at = g.location(in: self), inside = bounds.contains(at)
            #if DEBUG
            if DevArgs.has("-pointer-log") { NSLog("pointer: hover state=%d at %.0f,%.0f %@", g.state.rawValue, at.x, at.y, inside ? "in" : "out") }
            #endif
            if (g.state == .began || g.state == .changed) && inside {
                if !showing { engine?.setCursorHidden(false); showing = true }
                engine?.hover(at: game(at))
            } else if showing, down == nil {
                engine?.setCursorHidden(true); showing = false
            }
        }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
            guard let t = touches.first, t.type == .indirectPointer, down == nil, let event else { return }
            let button: PointerButton = event.buttonMask.contains(.secondary) ? .right : .left
            let p = game(t.location(in: self))
            engine?.hover(at: p)
            engine?.press(button, down: true, at: p)
            down = (button, .now)
        }
        override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
            guard let t = touches.first, t.type == .indirectPointer else { return }
            engine?.hover(at: game(t.location(in: self)))        // a drag
        }
        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { release(touches) }
        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { release(touches) }

        private func release(_ touches: Set<UITouch>) {
            guard let held = down, let t = touches.first else { return }
            down = nil
            let p = game(t.location(in: self)), engine = engine
            let wait = max(0, minHold - Int(Date.now.timeIntervalSince(held.at) * 1000))
            Task { @MainActor in
                if wait > 0 { try? await Task.sleep(for: .milliseconds(wait)) }
                engine?.press(held.button, down: false, at: p)
            }
        }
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
