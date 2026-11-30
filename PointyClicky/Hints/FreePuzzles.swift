// Android: hints/FreePuzzles.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// NudgeAI's free puzzles (29 Nov 2026, from 1.5.0): without
/// PointyClicky+ or the game's Hint Pass, three puzzles in each game, for good.
/// Nothing comes back with time. A puzzle is one walkthrough step: its Nudge,
/// Hint and Just Tell Me count once, and asking again about one already
/// counted is free, always.
///
/// The server keeps the count (per device, under `Ledger.id`, so a reinstall
/// goes on where it was); this is the phone's copy of what it last said, so
/// the sheet can show what's left in this game and, once the three are used,
/// the offer without asking. See docs/GAME-PASS.md. (Before 1.5.0 it was three
/// a week: FreeWeek, whose saved copy is dropped here.)
@MainActor @Observable
final class FreePuzzles {
    static let shared = FreePuzzles()

    /// Free puzzles in each game, until the server says otherwise.
    private(set) var of = 3
    /// What the server last said of each game asked about: how many are left there, and the puzzles counted (step ids).
    private var games: [String: Count] = [:]
    private struct Count: Codable { var left: Int; var counted: Set<String> }

    private let store = "freePuzzles"
    /// The copy says which ledger it was counted under: one from another phone (a backup restored
    /// to a new iPhone, whose Keychain ledger is new) is dropped, as the server starts that phone at three.
    private struct Saved: Codable { var of: Int; var games: [String: Count]; var ledger: String? }

    #if DEBUG
    /// Dev: `-free-left N` shows every game as if the server had said N were left there (0: the offer).
    private let pretend = DevArgs.value("-free-left").flatMap { Int($0) }
    #endif

    private init() {
        UserDefaults.standard.removeObject(forKey: "freeWeek")   // the week's copy (before 1.5.0): every game starts at three, clean
        if let data = UserDefaults.standard.data(forKey: store), let s = try? JSONDecoder().decode(Saved.self, from: data), s.ledger == Ledger.id {
            of = s.of; games = s.games
        }
        #if DEBUG
        // Dev: a pretended count starts from what it says, not from this install's copy.
        if pretend != nil { games = [:] }
        #endif
    }

    /// Free puzzles left in this game (all of them, for a game never asked about).
    func left(in game: String) -> Int {
        #if DEBUG
        if let pretend, games[game] == nil { return pretend }
        #endif
        return games[game]?.left ?? of
    }

    /// No free puzzle left in this game for this step (it isn't one already counted).
    func spent(_ game: String, _ step: String) -> Bool { left(in: game) == 0 && !isCounted(game, step) }

    func isCounted(_ game: String, _ step: String) -> Bool { games[game]?.counted.contains(step) ?? false }

    /// The server answered from this game's free puzzles.
    func heard(game: String, left: Int, of: Int, step: String) {
        self.of = of
        games[game, default: Count(left: left, counted: [])].left = left
        games[game]?.counted.insert(step)
        save()
    }

    /// The server said this game's free puzzles are used up.
    func usedUp(game: String, of: Int?) {
        self.of = of ?? self.of
        games[game, default: Count(left: 0, counted: [])].left = 0
        save()
    }

    private func save() {
        UserDefaults.standard.set(try? JSONEncoder().encode(Saved(of: of, games: games, ledger: Ledger.id)), forKey: store)
    }
}

/// This iPhone's name for its free count on the server: a random number made
/// once and kept in the Keychain, where deleting the app doesn't reach, so a
/// reinstall goes on where it was instead of starting every game at three
/// again. It says nothing about the player or the phone, never leaves for
/// another device, and is gone when the phone is erased. Sent with each hint
/// inside the body App Attest signs; the server keeps only a hash of it
/// (docs/GAME-PASS.md, "Where the free count lives").
enum Ledger {
    private static let item = KeychainItem(service: "app.apexx.pointyclicky.ledger", account: "free")

    /// Nil only when the Keychain refuses (the server then counts on the App Attest key, as the free week was).
    static let id: String? = {
        #if DEBUG
        if let name = DevArgs.value("-ledger") { return name }   // dev: another phone's count, or the same one after a "reinstall"
        #endif
        if let kept = item.read().flatMap({ String(data: $0, encoding: .utf8) }), !kept.isEmpty { return kept }
        let made = UUID().uuidString
        item.write(Data(made.utf8))
        return item.read() == Data(made.utf8) ? made : nil
    }()
}
