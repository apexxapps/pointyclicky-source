// Android: play/Typing.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

// Typing into a game (28 Nov 2026; docs/DESIGN.md, "Typing into a game").
// Nothing in a game is a dead end: where one asks for a name, a code or a save
// title, the player types on OUR keyboard into OUR field (Components/TypeBox),
// and Send passes the text on as key presses. The system keyboard never appears
// over a game. Here: the keys, the field, and how text reaches the engine.

/// A key of our keyboard (TypeBox draws them, Typist acts on them).
enum TypeKey: Hashable {
    /// A letter, a digit, the space, the apostrophe or the full stop: into our field.
    case char(Character)
    /// The cursor, within our field. Never sent to the game.
    case left, right
    case backspace
    case clear, send
}

/// Our own one-line field: what's typed and where the cursor is.
struct TypeField: Equatable {
    /// As many as the field shows on one line in the display face, and more than
    /// any of these games keeps of a save's name.
    static let limit = 32

    private(set) var text = ""
    /// How many characters sit before the cursor.
    private(set) var cursor = 0

    var beforeCursor: String { String(text.prefix(cursor)) }
    var afterCursor: String { String(text.dropFirst(cursor)) }

    mutating func insert(_ c: Character) {
        guard text.count < Self.limit else { return }
        text.insert(c, at: text.index(text.startIndex, offsetBy: cursor))
        cursor += 1
    }

    mutating func backspace() {
        guard cursor > 0 else { return }
        text.remove(at: text.index(text.startIndex, offsetBy: cursor - 1))
        cursor -= 1
    }

    mutating func left() { cursor = max(0, cursor - 1) }
    mutating func right() { cursor = min(text.count, cursor + 1) }
    mutating func clear() { text = ""; cursor = 0 }
}

/// A key as the game hears it: ScummVM's Common::KeyCode and the character it types.
struct GameKey: Equatable {
    let code: Int
    let ascii: Int

    static let enter = GameKey(code: 13, ascii: 13)
    static let backspace = GameKey(code: 8, ascii: 8)
    /// End: the cursor to the end of the game's own field, where it has one, so
    /// the backspaces that follow take the whole name (Clear).
    static let end = GameKey(code: 279, ascii: 0)

    /// The key that types `c`: only what our keyboard has. A letter is the
    /// letter's key (ScummVM's codes are the lower-case letters') typing the
    /// capital the keyboard shows: every one of these games' fonts has
    /// capitals, not all have lower case, and what arrives is what the box showed.
    init?(_ c: Character) {
        guard let a = c.asciiValue else { return nil }
        switch c {
        case "A"..."Z": self.init(code: Int(a) + 32, ascii: Self.lowerCase ? Int(a) + 32 : Int(a))
        case "0"..."9", " ", "'", ".", "-": self.init(code: Int(a), ascii: Int(a))
        default: return nil
        }
    }

    init(code: Int, ascii: Int) { self.code = code; self.ascii = ascii }

    /// Dev: `-type-lower` sends lower-case letters, to see what a game does with them.
    static let lowerCase = DevArgs.has("-type-lower")
    /// Dev: `-type-log` logs each key as it goes to the game ("type: key 13"), to prove what a shut box stopped.
    static let logged = DevArgs.has("-type-log")

    /// A key is held this long, and this long passes before the next: a game
    /// reads its keyboard once a frame and keeps only the last key it saw, so a
    /// burst drops letters (SCUMM's frame is up to a tenth of a second).
    static let hold = Duration.milliseconds(DevArgs.value("-type-hold").flatMap { Int($0) } ?? 60)
    static let gap = Duration.milliseconds(DevArgs.value("-type-gap").flatMap { Int($0) } ?? 60)
    /// Clear: as many backspaces as the longest name any of these games' own fields holds.
    static let wipe = 40
}

extension GameEngine {
    /// One key pressed and let go, at the pace a game can follow. Straight to
    /// the game as a key (the event manager's own event, past ScummVM's key
    /// mapper), so no letter is ever taken for a game's shortcut. Not pressed
    /// at all once its task is cancelled (the type box shut: Typist.stop); a
    /// key already down is still let go.
    func tap(_ key: GameKey) async {
        guard !Task.isCancelled else { return }
        if GameKey.logged { AppLog.note("type: key %d", key.code) }
        self.key(key.code, ascii: key.ascii, down: true)
        try? await Task.sleep(for: GameKey.hold)
        self.key(key.code, ascii: key.ascii, down: false)
        try? await Task.sleep(for: GameKey.gap)
    }

    /// The text as key presses, in order.
    func type(_ text: String) async {
        for c in text { if let key = GameKey(c) { await tap(key) } }
    }

    /// Empties the game's own field (a save screen that fills in a name): to
    /// its end, then backspaces.
    func wipeField() async {
        await tap(.end)
        for _ in 0..<GameKey.wipe { await tap(.backspace) }
    }
}

/// The type box at work: our field, and the one queue everything bound for the
/// game goes through, so a Clear's backspaces always land before the Send that
/// follows it. Made when the box opens; when it shuts it is stopped (`stop`:
/// nothing still on its way reaches the game) and dropped.
@MainActor @Observable
final class Typist {
    private(set) var field = TypeField()
    /// Send is on its way to the game: the keys wait, the box shuts when it's all there.
    private(set) var sending = false

    @ObservationIgnored private let engine: any GameEngine
    @ObservationIgnored private let shut: () -> Void
    @ObservationIgnored private var last: Task<Void, Never>?

    init(engine: any GameEngine, shut: @escaping () -> Void) {
        self.engine = engine
        self.shut = shut
    }

    func press(_ key: TypeKey) {
        guard !sending else { return }
        switch key {
        case .char(let c): field.insert(c)
        case .left: field.left()
        case .right: field.right()
        case .backspace: field.backspace()
        case .clear:
            field.clear()
            queue { await $0.wipeField() }
        case .send:
            // An empty field sends just Enter.
            sending = true
            let text = field.text
            AppLog.typed(text)      // never in a problem report
            queue { [shut] engine in
                await engine.type(text)
                await engine.tap(.enter)
                if !Task.isCancelled { shut() }
            }
        }
    }

    /// Its ✕ (and the dev steps' `close`): the box goes, nothing sent. Not while a Send is on its
    /// way (the box shuts itself when it's all there; the ✕ is off meanwhile).
    func close() {
        guard !sending else { return }
        shut()
    }

    /// After whatever is still on its way to the game.
    private func queue(_ work: @escaping (any GameEngine) async -> Void) {
        let before = last, engine = engine
        last = Task {
            // Stopped while waiting its turn: what's before it stops too.
            await withTaskCancellationHandler { await before?.value } onCancel: { before?.cancel() }
            await work(engine)
        }
    }

    /// The box is shut (its ✕, a paused game, the app left the front, the game quit):
    /// whatever hasn't reached the game yet never does, a Send's closing Enter included.
    func stop() { last?.cancel() }

    /// Everything sent so far has reached the game (the dev steps wait on it).
    func settled() async { await last?.value }
}
