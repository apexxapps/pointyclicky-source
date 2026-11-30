// Android: services/Roadmap.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// What players ask us for (Add › All games; 28 Nov 2026): a vote to
/// add a game, and the searches that found nothing. The server's own two
/// routes, the ones the site's /games/ page uses (server/api: /v1/add-request,
/// /v1/search-miss): a vote is the game's id and a random number made here
/// (not the usage ping's install number: the two are never joined), kept by
/// the server only as a salted hash, so asking twice is one vote; a missed
/// search is only its words. No email, nothing about the player.
/// A debug build sends only to a `-server`, so testing never votes.
@MainActor @Observable
final class Roadmap {
    static let shared = Roadmap()
    private static let askedKey = "addAsked", voterKey = "roadmapVoter"
    /// The shortest search worth keeping as missed (the server's own floor).
    static let shortest = 3

    /// The games this install has asked for (the vote ids).
    private(set) var asked: Set<String> = Set(UserDefaults.standard.stringArray(forKey: askedKey) ?? [])
    /// Votes on their way.
    private(set) var sending: Set<String> = []
    /// Searches already sent as missed, since launch.
    private var sentMisses: Set<String> = []

    /// The number a vote is counted by, made once (the form the server takes: a lower-case UUID).
    /// A game's rating is counted by the same one (Ratings): it is this install's voter, for
    /// votes of every kind and nothing else.
    var voter: String {
        if let id = UserDefaults.standard.string(forKey: Self.voterKey) { return id }
        let id = UUID().uuidString.lowercased()
        UserDefaults.standard.set(id, forKey: Self.voterKey)
        return id
    }

    /// Whether this build sends votes at all: a debug build only to a `-server` (Ratings asks too).
    var sends: Bool {
        #if DEBUG
        DevArgs.value("-server") != nil
        #else
        true
        #endif
    }

    /// One vote to add `game`. False when it couldn't be sent (nothing is kept: ask again).
    func ask(_ game: Askable) async -> Bool {
        guard !asked.contains(game.id) else { return true }
        guard sending.insert(game.id).inserted else { return false }
        defer { sending.remove(game.id) }
        if sends {
            guard let (_, status) = try? await Server.post("v1/add-request", ["game": game.id, "voter": voter]), status == 200 else { return false }
        }
        asked.insert(game.id)
        UserDefaults.standard.set(asked.sorted(), forKey: Self.askedKey)
        return true
    }

    /// A search that found nothing, once per search: its words, as the server
    /// keeps them (lower case, 60 characters at most, three at least).
    func missed(_ query: String) {
        let q = String(query.split(whereSeparator: \.isWhitespace).joined(separator: " ").lowercased().prefix(60))
        guard q.count >= Self.shortest, sentMisses.insert(q).inserted, sends else { return }
        Task { _ = try? await Server.post("v1/search-miss", ["q": q]) }
    }
}
