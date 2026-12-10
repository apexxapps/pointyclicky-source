// Android: play/TouchLayer.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The screen is a trackpad and the game's own cursor is the pointer: a
/// two-button mouse, the way these games were made to be played (decided
/// 4 Nov 2026; touch-where-you-point is gone).
///
///   slide                     move the cursor
///   tap / double tap          left click / double-click, at the cursor
///   hold (still, 0.4 s)       left button held; slide on to drag, lift to let go
///   two fingers: tap, double tap, hold    the same with the right button
///
/// Nothing else: no gestures of ours inside the picture; the rest is the
/// corner buttons (pause, the actions tray with Skip, the controls guide,
/// hints). Two exceptions: Grim's coat, while open, goes by where the finger
/// lands, not where the pointer is; and while a line is being said and the
/// player can't act, a one-finger tap skips the line, with the game's own
/// skip-line input (GameEngine.touchState, docs/SKIPLINE.md).
struct TouchLayer: View {
    let engine: any GameEngine
    let scale: CGFloat             // points per game pixel the pointer moves (TouchLayer.speed)
    var onTouch: () -> Void = {}   // first contact: the HUD folds its tray away
    /// Where the fingers are and what they did, for a surface that draws them (the Adventure
    /// Deck, an iPad upright: DeckFeel). In this layer's own space, which is the window's.
    var contact: (TouchLayer.TouchContact) -> Void = { _ in }
    /// The deck's haptics: a right click feels a little different from a left (the phone's are one).
    var twoClicks = false

    @State private var cursor = CGPoint(x: 160, y: 100)   // in game pixels
    @State private var tracking = false
    @State private var fingers = 0                        // most fingers down at once in this touch
    @State private var primary: SpatialEventCollection.Event.ID?
    @State private var last: CGPoint?                     // primary finger's previous location, points
    @State private var travelled: CGFloat = 0             // points the primary finger has moved
    @State private var moved = false                      // past the tap threshold: this touch is pointing
    @State private var down: PointerButton?               // a held button
    @State private var holdTask: Task<Void, Never>?

    // Haptics: a click is a light tap, a held button a firmer one, and while
    // pointing a tick each time the cursor crosses onto something the game names.
    @State private var clickTick = 0
    @State private var lastClick = PointerButton.left
    /// Where the fingers were when most were down (a two-finger tap's two places).
    @State private var spread: [CGPoint] = []
    @State private var holdTick = 0
    @State private var hoverTick = 0
    @State private var hoverTask: Task<Void, Never>?
    @State private var lastSentence = ""
    // Grim's coat (the PointyClicky Edition's inventory, Simon 14 Nov 2026): while it's
    // open a tap goes by where the finger lands (left, middle, right of the screen),
    // two fingers look, and a swipe up puts it back; there's no pointer to steer.
    @State private var coatOpen = false
    @State private var start: CGPoint?
    /// When the touch began and where the pointer was: a quick flick up while Manny holds
    /// something puts it away (15 Nov 2026), and the pointer goes back where it was.
    @State private var startedAt = Date.distantPast
    @State private var cursorAtStart = CGPoint.zero
    @State private var size: CGSize = .zero

    var body: some View {
        Color.clear.touchable()
            .gesture(trackpad)
            .onAppear {
                // Start with the cursor in sight, mid-picture.
                cursor = CGPoint(x: engine.nativeSize.width / 2, y: engine.nativeSize.height / 2)
                engine.hover(at: cursor)
            }
            // As big as it's given: the whole screen (PlayView), so a finger landing in
            // the glow beside the picture moves the pointer too (14 Nov 2026).
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
            .sensoryFeedback(trigger: clickTick) { _, _ in
                guard twoClicks else { return .impact(weight: .light) }
                return lastClick == .right ? .impact(flexibility: .rigid, intensity: 0.55) : .impact(flexibility: .soft, intensity: 0.75)
            }
            .sensoryFeedback(.impact(weight: .medium), trigger: holdTick)
            .sensoryFeedback(.selection, trigger: hoverTick)
    }

    /// How far the pointer goes for a finger's travel, in points per game pixel. On a phone the
    /// picture's own scale (the game fills the screen's height, so a swipe as tall as the screen
    /// crosses it). On a big screen (an iPad framed on its side, or upright over the Adventure Deck)
    /// the picture is taller, so the speed is the phone's instead (23 Nov 2026): a swipe of
    /// `phoneReach` crosses the game top to bottom, the same share of the game for the same swipe
    /// as on a phone, however big the picture.
    static func speed(picture scale: CGFloat, native: CGSize, bigScreen: Bool) -> CGFloat {
        bigScreen ? min(scale, phoneReach / native.height) : scale
    }
    /// An iPhone 17's screen height in landscape, in points: the phone the trackpad's feel was set on.
    static let phoneReach: CGFloat = 402

    // MARK: The trackpad

    private var trackpad: some Gesture {
        SpatialEventGesture(coordinateSpace: .local)
            .onChanged { events in
                let active = events.filter { $0.phase == .active }
                if !tracking {
                    guard let first = active.first else { return }
                    tracking = true; onTouch()
                    primary = first.id; last = first.location; start = first.location
                    startedAt = .now; cursorAtStart = cursor
                    // Grim's coat only (to keep the pointer still while it's open): no other game is asked as a finger lands.
                    if engine.hasCoat { Task { coatOpen = await engine.touchState().contains(.coat) } } else { coatOpen = false }
                    fingers = 0; travelled = 0; moved = false; down = nil
                    holdTask = Task {
                        try? await Task.sleep(for: .milliseconds(400))
                        guard !Task.isCancelled, tracking, !moved, down == nil else { return }
                        let b: PointerButton = fingers >= 2 ? .right : .left
                        down = b; engine.press(b, down: true, at: cursor); holdTick += 1
                    }
                }
                if active.count >= fingers { spread = active.map(\.location) }
                fingers = max(fingers, active.count)
                contact(.fingers(active.map(\.location)))
                // The first finger steers; if it lifts, whichever is left takes over.
                guard let finger = active.first(where: { $0.id == primary }) ?? active.first else { return }
                if finger.id != primary { primary = finger.id; last = finger.location; return }
                let p = finger.location
                if let l = last {
                    let d = CGPoint(x: p.x - l.x, y: p.y - l.y)
                    travelled += hypot(d.x, d.y)
                    if !moved, travelled > 2 * scale {             // two game pixels: pointing, not a tap
                        moved = true
                        if down == nil { holdTask?.cancel() }
                        watchHover()
                    }
                    if moved, !coatOpen {
                        cursor = clamp(CGPoint(x: cursor.x + d.x / scale, y: cursor.y + d.y / scale))
                        engine.hover(at: cursor)
                    }
                }
                last = p
            }
            .onEnded { _ in
                holdTask?.cancel(); hoverTask?.cancel()
                contact(.lifted)
                defer { tracking = false; primary = nil; last = nil; down = nil; moved = false; fingers = 0; start = nil }
                if let b = down { engine.press(b, down: false, at: cursor); return }   // the end of a hold or a drag
                // Asked as the finger lifts, so the answer is about now (the coat may just have shut).
                let gesture = Lift(moved: moved, fingers: fingers, start: start, end: last)
                let at = cursor
                let places = fingers >= 2 ? spread : last.map { [$0] } ?? []
                let quick = Date.now.timeIntervalSince(startedAt) < 0.3
                let before = cursorAtStart
                Task {
                    let look = await engine.touchState()                               // one look, as the finger lifts
                    if look.contains(.coat) { coatTap(gesture); return }
                    if gesture.moved, quick, gesture.fingers == 1, isFlickUp(gesture), look.contains(.holding) {
                        cursor = before; engine.hover(at: before)                      // the flick wasn't pointing
                        engine.grimPutAway()
                        return
                    }
                    if gesture.moved { return }                                        // just pointing
                    let b: PointerButton = gesture.fingers >= 2 ? .right : .left
                    if b == .right { engine.click(.right, at: at) }
                    else { engine.tap(at: at, look) }                                  // a second tap soon after is the game's double-click; a tap mid-line skips it
                    lastClick = b; clickTick += 1
                    contact(.click(b, places))
                }
            }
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
    /// of the picture (the engine turns thirds into the coat's own keys); two
    /// fingers look (E, any place).
    private func coatTap(_ g: Lift) {
        if g.moved {
            if isFlickUp(g) { engine.skip() }
            return
        }
        let w = engine.nativeSize.width, mid = engine.nativeSize.height / 2
        if g.fingers >= 2 { engine.click(.right, at: CGPoint(x: w / 2, y: mid)); clickTick += 1; return }
        let x = (g.start?.x ?? size.width / 2) / max(size.width, 1)
        let third = x < 1 / 3 ? w / 6 : x < 2 / 3 ? w / 2 : 5 * w / 6
        engine.click(.left, at: CGPoint(x: third, y: mid))
        clickTick += 1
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
