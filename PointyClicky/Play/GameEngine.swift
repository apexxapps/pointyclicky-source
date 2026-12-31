// Android: play/GameEngine.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// What the touch layer sends to whatever is running the game.
/// Points are in the game's own pixel space (320×200 for the classics).
enum PointerButton { case left, right }

/// A save the engine itself wrote. The library mirrors these so the shelf can
/// say where you left off without the engine running.
struct EngineSave: Identifiable, Hashable {
    let slot: Int
    let name: String
    let date: Date?
    let playTime: TimeInterval
    let thumbnail: UIImage?
    var id: Int { slot }

    /// The same save under another name (one the library already knew).
    func named(_ name: String) -> EngineSave {
        EngineSave(slot: slot, name: name, date: date, playTime: playTime, thumbnail: thumbnail)
    }

    static func == (a: EngineSave, b: EngineSave) -> Bool { a.slot == b.slot && a.name == b.name && a.date == b.date }
    func hash(into h: inout Hasher) { h.combine(slot); h.combine(name) }
}

/// A save the app had the engine write. `picture`: the game screen at its own resolution, taken on
/// the engine thread as the save was asked for (the moment the save holds); nil if it couldn't be read.
struct SaveWritten {
    let picture: UIImage?
}

/// A read of the engine with a limit (the boot card's state read, PlayView): its answer, or nil if it
/// hasn't come within `limit`. A read is a job the engine runs at its next poll; one not yet answered is
/// the one waited on next time, never a second beside it (recce 18 Dec 2026, C4); once it answers, late
/// or not, the next asks afresh.
@MainActor
final class BoundedRead<T: Sendable> {
    private var pending: Task<T, Never>?

    func answer(within limit: Duration, _ work: @escaping @MainActor () async -> T) async -> T? {
        let job = pending ?? Task { @MainActor [weak self] in
            let v = await work()
            self?.pending = nil
            return v
        }
        pending = job
        let once = AnswerOnce()
        return await withCheckedContinuation { (c: CheckedContinuation<T?, Never>) in
            Task { @MainActor in let v = await job.value; if !once.done { once.done = true; c.resume(returning: v) } }
            Task { @MainActor in try? await Task.sleep(for: limit); if !once.done { once.done = true; c.resume(returning: nil) } }
        }
    }
}

/// BoundedRead's flag: the first of the answer and the limit resumes, the other does nothing (touched
/// on the main actor only).
private final class AnswerOnce: @unchecked Sendable { var done = false }

@MainActor
protocol GameEngine: AnyObject, Observable {
    var nativeSize: CGSize { get }

    /// The game's own Save (true) or Restore (false) button, where the engine
    /// would open a save screen of its own that the app never shows (Sierra's
    /// games, Drascula, DreamWeb, The 7th Guest): the game writes and reads
    /// nothing, and the play screen does its Quicksave or Quickload. nil: the
    /// engine does what it did before (PTScummVM.h, gameAskedHandler).
    var onGameAsked: ((_ save: Bool) -> Void)? { get set }

    func hover(at p: CGPoint)
    func click(_ button: PointerButton, at p: CGPoint)
    /// Press or release a button without the other half (a held button).
    func press(_ button: PointerButton, down: Bool, at p: CGPoint)
    /// One half of a key press (ScummVM's Common::KeyCode, the character it types or 0, and the
    /// modifier keys held: Common::KeyState's flags, GameShortcut.ctrl/alt/shift, for a game's own shortcut,
    /// GameShortcut). The type box sends none (`key(_:ascii:down:)`; Typing.swift paces the halves).
    func key(_ code: Int, ascii: Int, down: Bool, modifiers: Int)
    /// Lets go of every key held down (the dev rig's keys, a key the type box
    /// has down): the game paused or the app left the front.
    func releaseKeys()
    /// One look as a finger lifts (TouchLayer): Grim's coat open (a tap goes by
    /// where the finger lands), something in Manny's hand (a quick flick up puts
    /// it away), a line being said that the player can't act through (a tap skips it).
    func touchState() async -> PTTouchState
    /// Grim Fandango: the only game whose coat can be open as a finger lands, so the only one
    /// asked for a look then (TouchLayer); every game is asked as the finger lifts.
    var hasCoat: Bool { get }
    /// The game's own skip-line input (by engine: pt::engine::lineSkip,
    /// docs/SKIPLINE.md); nothing if no line is up by then.
    func skipLine()
    /// The game's cursor kept off the screen (PlayMouse), or as the game itself has it.
    func setCursorHidden(_ hidden: Bool)
    /// Grim Fandango: puts away what Manny holds (the 1998 game's P).
    func grimPutAway()
    var canSkip: Bool { get }
    func skip()
    func pause(_ paused: Bool)
    /// Subtitles on or off from the game's next line (Subtitles, Setup and the in-game Settings).
    func setSubtitles(_ on: Bool)
    /// The player's mixer (SoundSetting) to the running game at once, and Subtitles with it
    /// (on while Speech is at Off: SubtitlesSetting.shown).
    func applySound()

    /// The current frame (palette applied), for the ambient backdrop and save thumbnails.
    func screenshot() async -> UIImage?

    /// Where the player is and what they carry, for hints. nil when the engine can't say.
    var supportsState: Bool { get }
    func captureState() async -> GameState?
    /// Just the verb line ("Use monkey with pump"), cheaply (the -vmsentence dev check).
    func currentSentence() async -> String?
    /// The room the game is in, for every engine (-1: can't say yet). Feeds the journal where captureState can't.
    func currentRoom() async -> Int

    /// Saving through the engine's own slots, drawn with our UI.
    var supportsSaves: Bool { get }
    /// The engine's highest save slot (SaveFiles lays its slots out under it; 0: none).
    var maxSaveSlot: Int { get }
    /// What the engine can do (supportsSaves, maxSaveSlot, supportsState) is known: false until it is in play.
    var featuresKnown: Bool { get }
    func listSaves() async -> [EngineSave]
    func canSaveNow() async -> Bool
    /// Would the game take a load now? Some scenes refuse every load while you're in them
    /// (Monkey Island 2's coffin): Rewind asks before it keeps anything.
    func canLoadNow() async -> Bool
    /// Writes a save; nil if it wasn't written. Its picture comes with it (SaveWritten).
    func save(slot: Int, name: String) async -> SaveWritten?
    /// `force`: past a start screen that switches loading off (Continue at boot, MI2's "Check one").
    func load(slot: Int, force: Bool) async -> Bool
    /// The save the engine booted straight into (a game whose `continue` is
    /// at-boot), so Continue doesn't load it twice; nil otherwise.
    var bootSlot: Int? { get }

    /// The view the engine draws into. It starts once that view is on screen
    /// (it needs a real frame to size its render buffer): EngineSurface.
    var gameView: UIView { get }
    func start()
    /// Set when the engine stops by itself (0: the game's own Quit); nil while it runs.
    var exitCode: Int32? { get }
}

extension GameEngine {
    func load(slot: Int) async -> Bool { await load(slot: slot, force: false) }

    /// A one-finger tap, given the look taken as it lifted: while a line is being
    /// said and the player can't act, the game's own skip-line; otherwise the
    /// left button, as always (TouchLayer, and the dev rig's `tap` step).
    func tap(at p: CGPoint, _ state: PTTouchState) {
        if state.contains(.talking) { skipLine() } else { click(.left, at: p) }
    }
}

/// Puts the engine's view into SwiftUI, and starts the engine on first layout
/// (which is why `start()` is called here and not in the engine's init).
struct EngineSurface: UIViewRepresentable {
    let engine: any GameEngine

    func makeUIView(context: Context) -> UIView {
        // A fresh container each time: the engine's view is a process-wide
        // singleton that simply moves to whichever PlayView is current.
        let host = UIView()
        let game = engine.gameView
        game.frame = host.bounds
        game.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        host.addSubview(game)
        engine.start()
        return host
    }

    func updateUIView(_ view: UIView, context: Context) {}
}

/// Every game runs in ScummVM (ScummVMKit/). One factory so the play screen
/// never needs to know which engine a game id maps to.
enum EngineFactory {
    @MainActor
    static func make(for game: Game, continuing slot: Int? = nil, copy: DetectedCopy? = nil, language: String? = nil) -> any GameEngine { ScummVMEngine(game: game, continuing: slot, copy: copy, language: language) }

    /// Whether the files are actually there to run.
    static func canPlay(_ game: Game) -> Bool {
        FileManager.default.fileExists(atPath: Paths.game(for: game).path)
    }
}

extension GameEngine {
    /// A key with no modifiers held: the type box's.
    func key(_ code: Int, ascii: Int, down: Bool) { key(code, ascii: ascii, down: down, modifiers: 0) }
}
