// Android: services/Ratings.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// What a game is rated (29 Nov 2026; a player asked to rate the games,
/// "so people get an overview of games they might want to try next"). Two
/// numbers: the critics' score, which every game on the list has (Game.critic,
/// from the game list), and the players' average, which our server gives out
/// only once enough players have rated a game for it to mean something (the
/// bar is the server's: server/api/src/ratings.ts). The app shows what the
/// server's list holds and nothing else.
///
/// A player rates any game on the list, one to five stars, from its page, and
/// can change it. A rating is the game's id, the stars and the random number
/// the "add it" votes use (Roadmap.voter), kept by the server only as a salted
/// hash: no account, no name, nothing about the player. The stars are kept
/// here too, so the page shows them at once; one that couldn't be sent waits
/// and goes with the next load. Nothing here ever shows an error or holds a
/// page up: without the list there is simply no players' average.
/// A debug build sends only to a `-server` (as Roadmap), so testing never rates.
@MainActor @Observable
final class Ratings {
    static let shared = Ratings()
    private static let mineKey = "myRatings", unsentKey = "ratingsUnsent"
    /// The server's list is asked for again no sooner than this (it keeps one answer as long).
    private static let fresh: TimeInterval = 60
    /// A star is sent once the player has stopped tapping (three taps on the way to five are one rating).
    private static let settle = Duration.milliseconds(1500)

    /// A game's players' rating, as the server gives it once it is showable.
    struct Players: Decodable, Equatable { let n: Int; let avg: Double }
    private struct List: Decodable { let games: [String: Players] }

    /// The games with a players' average to show, by id.
    private(set) var players: [String: Players] = [:]
    /// This player's own stars, by game id.
    private(set) var mine: [String: Int] = (UserDefaults.standard.dictionary(forKey: mineKey) as? [String: Int]) ?? [:]
    /// The games whose stars the server hasn't had yet.
    private var unsent: Set<String> = Set(UserDefaults.standard.stringArray(forKey: unsentKey) ?? [])
    private var loaded: Date?
    private var loading = false
    private var sending: [String: Task<Void, Never>] = [:]

    /// The server's list, at launch and when All games opens; then any stars still waiting to go.
    func load() async {
        guard !loading, loaded.map({ Date().timeIntervalSince($0) > Self.fresh }) ?? true else { return }
        loading = true
        defer { loading = false }
        if let (data, status) = try? await Server.get("v1/ratings"), status == 200,
           let list = try? JSONDecoder().decode(List.self, from: data) {
            players = list.games
            loaded = Date()
        }
        for game in unsent where sending[game] == nil { await send(game) }
    }

    /// The player's stars for `game`, shown at once and sent when the tapping stops.
    func rate(_ game: Game, stars: Int) {
        guard (1...5).contains(stars), mine[game.id] != stars else { return }
        mine[game.id] = stars
        UserDefaults.standard.set(mine, forKey: Self.mineKey)
        unsent.insert(game.id)
        keepUnsent()
        sending[game.id]?.cancel()
        sending[game.id] = Task {
            try? await Task.sleep(for: Self.settle)
            guard !Task.isCancelled else { return }
            await send(game.id)
            sending[game.id] = nil
        }
    }

    /// One game's stars to the server; kept as unsent until it says yes.
    private func send(_ game: String) async {
        guard let stars = mine[game] else { return }
        if Roadmap.shared.sends {
            guard let (_, status) = try? await Server.post("v1/rating", ["game": game, "stars": stars, "voter": Roadmap.shared.voter]) else { return }
            // Yes, or a no that asking again won't change (a game the list has dropped): done either way.
            guard status == 200 || status == 400 else { return }
        }
        if mine[game] == stars { unsent.remove(game); keepUnsent() }
    }

    private func keepUnsent() { UserDefaults.standard.set(unsent.sorted(), forKey: Self.unsentKey) }

    // MARK: What a game is rated

    /// The one number "top rated" sorts by, out of 100: the players' average
    /// where the server shows one (five stars are 100), else the critics' score.
    /// Nil for a game with neither, which sorts last.
    func score(of game: Game) -> Double? {
        if let p = players[game.id] { return p.avg * 20 }
        return game.critic.map(Double.init)
    }

    /// Top rated first: by `score`, the critics' score settling a tie, then the shelf's A to Z
    /// (`games` arrive in it, and the sort keeps their order).
    func topRated(_ games: [Game]) -> [Game] {
        games.enumerated().sorted { a, b in
            let (x, y) = (score(of: a.element) ?? -1, score(of: b.element) ?? -1)
            if x != y { return x > y }
            let (c, d) = (a.element.critic ?? -1, b.element.critic ?? -1)
            return c != d ? c > d : a.offset < b.offset
        }.map(\.element)
    }

    /// "85%": a critics' score as it is written everywhere.
    nonisolated static func percent(_ critic: Int) -> String { "\(critic)%" }
    /// "4.3": a players' average as it is written everywhere (one decimal, as the server rounds it).
    nonisolated static func average(_ avg: Double) -> String { String(format: "%.1f", avg) }
}
