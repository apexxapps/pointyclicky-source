// Android: play/GameShortcut.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A game's own key shortcut that matters to play, with no key of ours to reach it
/// (Typing into a game: nothing is a dead end; docs/DESIGN.md). It sits in the Actions
/// tray for its game alone, and a tap presses it as the original's keyboard did.
/// Jon, 19 Dec 2026: Leisure Suit Larry's Alt+X skips its age quiz, and our Type box
/// has no Alt.
struct GameShortcut: Equatable {
    let label: String
    let icon: String
    /// ScummVM's Common::KeyCode, the character it types, and the modifiers held: Common::KBD_* (common/keyboard.h).
    let code: Int
    let ascii: Int
    let modifiers: Int

    /// Common::KBD_CTRL, KBD_ALT, KBD_SHIFT (19 Dec 2026: these were 1 Shift, 4 Alt, which ScummVM reads as Ctrl and Shift).
    static let ctrl = 1, alt = 2, shift = 4

    /// By the game list's id.
    static let all: [String: [GameShortcut]] = [
        // The age quiz's way past: Alt+X (players remember Alt+Shift+X; Shift held too covers
        // both, as the game reads Alt+letter as its IBM scancode whatever the case: ScummVM's
        // sci/event.cpp, altify).
        "lsl1sci": [GameShortcut(label: "Skip quiz", icon: "keys", code: 120, ascii: 120, modifiers: alt | shift)],
    ]

    static func of(_ gameID: String) -> [GameShortcut] { all[gameID] ?? [] }
}

extension GameEngine {
    /// Presses a shortcut: down with its modifiers, then up a beat later, as a hand would.
    func press(_ s: GameShortcut) {
        key(s.code, ascii: s.ascii, down: true, modifiers: s.modifiers)
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(80))
            key(s.code, ascii: s.ascii, down: false, modifiers: s.modifiers)
        }
    }
}
