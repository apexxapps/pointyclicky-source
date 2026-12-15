// Android: components/FightPad.kt (android/app/src/main/java/app/apexx/pointyclicky/)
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
    /// Over the game, how strongly the keys show while fight mode is on, by the player's level
    /// (FightKeysLevel, OFF ■■■ FULL beside the game): OFF hides them (the flash still answers a tap).
    static let levels: [Double] = [0, 0.1, 0.18, 0.3, 0.5]
    static let levelKey = "fightKeysLevel"
    static let levelStandard = 2
    static let levelWord = "Fight keys"
    /// A tapped key's flash over that: a light confirmation, gone in `flashFade`.
    static let flash = 0.45
    static let flashFade = 0.35
    // The words (through the copy editor with the wireframe's, 13 Dec 2026).
    static let word = "Fight"
    /// What VoiceOver says for the keys; Settings › Controls explains them (content/controls.json, "fight").
    static let keysLabel = "Hold a square to fight"
}

/// The nine keys of the keypad as play keys, one component: over the game's picture they show
/// faintly, ethereal, while fight mode is on (`solid` false); on the Adventure Deck they fill the
/// surface, solid. A tap pushes its key down and gives it a light flash and a haptic tick, not in
/// your face; holding a key holds it in the game; sliding to another lets the first go.
struct FightPad: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let solid: Bool
    /// Over the game, how strongly the keys show (Fight.levels).
    var faint = Fight.levels[Fight.levelStandard]
    let press: (_ key: Int, _ down: Bool) -> Void
    @State private var held: Int?
    /// The key flashing, and how brightly (Fight.flash, fading to 0).
    @State private var flashed: Int?
    @State private var glow = 0.0

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width / 3, h = geo.size.height / 3
            ZStack(alignment: .topLeading) {
                ForEach(Array(Fight.keys.enumerated()), id: \.offset) { i, k in
                    PixelKeyFace(label: PixelIcon("pad-\(k)", color: theme.cream).frame(maxWidth: .infinity, maxHeight: .infinity),
                                 pressed: held == k, fill: theme.raised, shadow: theme.edgeDark)
                        .opacity(solid ? 1 : faint)
                        .overlay {
                            // The flash: the key's face in the game's accent, light and brief.
                            PixelKeyFace(label: Color.clear, pressed: held == k, fill: theme.amber)
                                .opacity(flashed == k ? glow : 0)
                        }
                        .padding(px * Space.row)
                        .frame(width: w, height: h)
                        .offset(x: CGFloat(i % 3) * w, y: CGFloat(i / 3) * h)
                }
            }
            // The whole surface takes the touch (the keys are placed by offset, which moves their
            // drawing, not the stack's frame), and the touch's place says which key.
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { v in
                    let col = min(2, max(0, Int(v.location.x / w))), row = min(2, max(0, Int(v.location.y / h)))
                    let k = Fight.keys[row * 3 + col]
                    guard k != held else { return }
                    if let old = held { press(old, false) }
                    held = k
                    press(k, true)
                    flashed = k
                    glow = Fight.flash
                    withAnimation(.easeOut(duration: Fight.flashFade)) { glow = 0 }
                }
                .onEnded { _ in
                    if let old = held { press(old, false) }
                    held = nil
                })
            .sensoryFeedback(.impact(weight: .light), trigger: held) { _, now in now != nil }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Fight.keysLabel)
    }
}

/// Fight mode's level beside the game (13 Dec 2026): how strongly the nine keys show, in
/// the column between Actions and Hint, the stepped control standing upright (OFF ■■■ FULL), to turn
/// down or up mid-fight. Remembered for every fight.
struct FightKeysLevel: View {
    @AppStorage(Fight.levelKey) private var level = Fight.levelStandard
    var body: some View {
        PixelSteps(low: SoundRows.offWord, high: SoundRows.fullWord, level: $level, upright: true)
            .accessibilityLabel(Fight.levelWord)
    }
}
