// Android: waits for /twin (docs/revamp/held.md, 13 Dec 2026).
import SwiftUI

/// Fist fights (13 Dec 2026; wireframe 40). Last Crusade and Fate of Atlantis fight on the
/// numeric keypad: the left column steps back, the middle blocks, the right punches; the top row
/// is high, the middle the body, the bottom low (the game swaps the sides when Indy is on the right;
/// the keys never move). A Fight key beside Type in their Actions turns fight mode on and off.
enum Fight {
    /// The games that fight on the keypad (ScummVM ids).
    static let games: Set<String> = ["indy3", "atlantis"]
    /// The keypad, top row first.
    static let keys = [7, 8, 9, 4, 5, 6, 1, 2, 3]
    /// What a key sends: ScummVM's keypad keycode (KEYCODE_KP0 is 256) and its digit, which both
    /// games read (Fate of Atlantis remaps the digits itself).
    static func keycode(_ k: Int) -> Int { 256 + k }
    static func ascii(_ k: Int) -> Int { Int(Character("0").asciiValue!) + k }
    /// Over the game, how faintly the keys show while a thumb is down.
    static let faint = 0.35
    /// UserDefaults: the first-time line has been shown.
    static let learntKey = "fightLearnt"
    // The words (through the copy editor with the wireframe's, 13 Dec 2026).
    static let word = "Fight"
    static let firstTimeLine = "Hold a square to fight"
}

/// The nine keys of the keypad as play keys, one component: over the game's picture they show
/// faintly only while a thumb is down, the held one lit and pressed (`solid` false); on the
/// Adventure Deck they fill the surface, always there (`solid`). Holding a key holds it in the
/// game; sliding to another lets the first go.
struct FightPad: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let solid: Bool
    let press: (_ key: Int, _ down: Bool) -> Void
    @State private var held: Int?

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width / 3, h = geo.size.height / 3
            ZStack(alignment: .topLeading) {
                ForEach(Array(Fight.keys.enumerated()), id: \.offset) { i, k in
                    PixelKeyFace(label: PixelIcon("pad-\(k)", color: held == k ? theme.ink : theme.cream)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity),
                                 pressed: held == k, fill: held == k ? theme.amber : theme.raised, shadow: theme.edgeDark)
                        .padding(px * Space.row)
                        .frame(width: w, height: h)
                        .offset(x: CGFloat(i % 3) * w, y: CGFloat(i / 3) * h)
                }
            }
            .opacity(solid ? 1 : held == nil ? 0 : Fight.faint)
            .animation(.easeOut(duration: 0.15), value: held)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { v in
                    let col = min(2, max(0, Int(v.location.x / w))), row = min(2, max(0, Int(v.location.y / h)))
                    let k = Fight.keys[row * 3 + col]
                    guard k != held else { return }
                    if let old = held { press(old, false) }
                    held = k
                    press(k, true)
                }
                .onEnded { _ in
                    if let old = held { press(old, false) }
                    held = nil
                })
            .sensoryFeedback(.impact(weight: .light), trigger: held) { _, now in now != nil }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Fight.firstTimeLine)
    }
}
