// Android: none yet (a mouse, trackpad or keyboard of the player's own is iOS only for now: android/DECISIONS.md, 20 Dec 2026)
import GameController

/// A keyboard of the player's own (Bluetooth, a Magic Keyboard, an iPad's keyboard case): its keys
/// straight to the game, as on the computers these games were made for (19 Dec 2026). Not
/// while anything of ours is in front (`live`): the type box then has the keys as typing, as the
/// system gives them it. GCKeyboard reads keys by where they are, not by layout, so a shifted key
/// types what a US keyboard's would; letters, digits, Return, Escape, the arrows and the function
/// keys are what these games ask for. With Command held, nothing: those are the system's.
@MainActor
final class HardKeys {
    private let engine: any GameEngine
    private let live: () -> Bool
    private var held: Set<GCKeyCode> = []
    private var observer: NSObjectProtocol?

    init(engine: any GameEngine, live: @escaping () -> Bool) {
        self.engine = engine; self.live = live
        GCKeyboard.coalesced.map(attach)
        observer = NotificationCenter.default.addObserver(forName: .GCKeyboardDidConnect, object: nil, queue: .main) { [weak self] n in
            MainActor.assumeIsolated { (n.object as? GCKeyboard).map { self?.attach($0) } }
        }
    }

    func stop() {
        observer.map(NotificationCenter.default.removeObserver)
        GCKeyboard.coalesced?.keyboardInput?.keyChangedHandler = nil
        for code in held { send(code, down: false) }
        held = []
    }

    private func attach(_ keyboard: GCKeyboard) {
        keyboard.keyboardInput?.keyChangedHandler = { [weak self] _, _, code, pressed in
            Task { @MainActor in self?.changed(code, pressed) }
        }
    }

    private var modifiers: Int {
        var m = 0
        if held.contains(.leftControl) || held.contains(.rightControl) { m |= GameShortcut.ctrl }
        if held.contains(.leftAlt) || held.contains(.rightAlt) { m |= GameShortcut.alt }
        if held.contains(.leftShift) || held.contains(.rightShift) { m |= GameShortcut.shift }
        return m
    }
    private var command: Bool { held.contains(.leftGUI) || held.contains(.rightGUI) }

    private func changed(_ code: GCKeyCode, _ pressed: Bool) {
        if pressed {
            held.insert(code)
            guard live(), !command else { return }
            send(code, down: true)
        } else if held.remove(code) != nil {
            send(code, down: false)       // a key let go is always told, so none sticks
        }
    }

    private func send(_ code: GCKeyCode, down: Bool) {
        guard let k = Self.key(code, shifted: modifiers & GameShortcut.shift != 0) else { return }
        engine.key(k.code, ascii: k.ascii, down: down, modifiers: modifiers)
    }

    /// ScummVM's Common::KeyCode and the character for a key (USB HID usage, which GCKeyCode is).
    static func key(_ code: GCKeyCode, shifted: Bool) -> GameKey? {
        let u = Int(code.rawValue)
        switch u {
        case 0x04...0x1D:                                   // a to z
            let c = 97 + u - 0x04
            return GameKey(code: c, ascii: shifted ? c - 32 : c)
        case 0x1E...0x27:                                   // 1 to 9, then 0
            let d = u == 0x27 ? 48 : 49 + u - 0x1E
            let symbols = Array(")!@#$%^&*(").map { Int($0.asciiValue!) }
            return GameKey(code: d, ascii: shifted ? symbols[d - 48] : d)
        case 0x28: return .enter                             // Return
        case 0x29: return GameKey(code: 27, ascii: 27)       // Escape
        case 0x2A: return .backspace
        case 0x2B: return GameKey(code: 9, ascii: 9)         // Tab
        case 0x2C: return GameKey(code: 32, ascii: 32)       // Space
        case 0x4C: return GameKey(code: 127, ascii: 127)     // Delete
        case 0x3A...0x45:                                   // F1 to F12
            let f = u - 0x3A
            return GameKey(code: Int(PTScummVMKey.keyF1.rawValue) + f, ascii: Int(PTScummVMKey.asciiF1.rawValue) + f)
        case 0x4F: return GameKey(code: 275, ascii: 0)       // right
        case 0x50: return GameKey(code: 276, ascii: 0)       // left
        case 0x51: return GameKey(code: 274, ascii: 0)       // down
        case 0x52: return GameKey(code: 273, ascii: 0)       // up
        case 0x4A: return GameKey(code: 278, ascii: 0)       // Home
        case 0x4D: return .end
        case 0x4B: return GameKey(code: 280, ascii: 0)       // Page Up
        case 0x4E: return GameKey(code: 281, ascii: 0)       // Page Down
        default:
            // The punctuation, as a US keyboard has it: plain, then shifted.
            let marks: [Int: (Character, Character)] = [0x2D: ("-", "_"), 0x2E: ("=", "+"), 0x2F: ("[", "{"), 0x30: ("]", "}"),
                0x31: ("\\", "|"), 0x33: (";", ":"), 0x34: ("'", "\""), 0x35: ("`", "~"), 0x36: (",", "<"), 0x37: (".", ">"), 0x38: ("/", "?")]
            guard let (plain, shift) = marks[u] else { return nil }
            return GameKey(code: Int(plain.asciiValue!), ascii: Int((shifted ? shift : plain).asciiValue!))
        }
    }
}
