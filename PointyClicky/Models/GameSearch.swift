// Android: models/GameSearch.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Finding a game by what a player types (Add › All games), and the shelf's
/// alphabetical order: "monkey 2", "kings quest" and "sam and max" find their game.
/// This is the rule; the site's search is written from it (site/build.py
/// `search_words`, `search_name`, and its page's script), and both are held to
/// content/search-cases.json: here by `-sync-test` (MatcherTest, matcher-test.txt),
/// there by `site/build.py --check-search` and every build of the site.
enum GameSearch {
    /// Lower case with the accents off: "deja vu" finds "Déjà Vu".
    static func fold(_ text: String) -> String {
        text.lowercased().folding(options: .diacriticInsensitive, locale: nil).replacingOccurrences(of: "ł", with: "l")
    }

    private static let roman = ["i": "1", "ii": "2", "iii": "3", "iv": "4", "v": "5", "vi": "6", "vii": "7", "viii": "8", "ix": "9", "x": "10"]

    /// The words as players type them: no apostrophes, "&" as "and", any other
    /// punctuation a space.
    private static func typed(_ folded: String) -> [String] {
        let plain = folded.replacingOccurrences(of: "'", with: "").replacingOccurrences(of: "’", with: "")
            .replacingOccurrences(of: "&", with: " and ")
        return plain.split(whereSeparator: { !($0.isLetter || $0.isNumber) }).map(String.init)
    }

    /// What a game is searched by: its title and other names, folded; then the
    /// same as typed, once with its Roman numerals and once with them as digits
    /// ("King's Quest V" is also "kings quest v" and "kings quest 5").
    static func name(_ title: String, also: String = "") -> String {
        let folded = fold(title + " " + also), words = typed(folded)
        return [folded, words.joined(separator: " "), words.map { roman[$0] ?? $0 }.joined(separator: " ")].joined(separator: " ")
    }

    /// What was typed, as words to look for (none: nothing to search by).
    static func words(_ query: String) -> [String] { typed(fold(query)) }

    /// Every word typed is somewhere in the name, in any order.
    static func matches(_ name: String, _ words: [String]) -> Bool {
        !words.isEmpty && words.allSatisfy { name.contains($0) }
    }

    /// A game's other names (askable.json's `aliases`, the site's own list).
    static func name(of game: Game) -> String { name(game.title, also: (AskList.aliases[game.id] ?? "") + " " + game.id) }

    /// A to Z as a shelf has it: by the name under the box, a leading "The",
    /// "A" or "An" set aside, numbers in counting order ("Gobliins 2" before "Goblins Quest 3").
    static func shelfOrder(_ games: [Game]) -> [Game] {
        func key(_ g: Game) -> String {
            let t = fold(g.shortTitle)
            for article in ["the ", "an ", "a "] where t.hasPrefix(article) { return String(t.dropFirst(article.count)) }
            return t
        }
        return games.map { ($0, key($0)) }
            .sorted { a, b in
                let order = a.1.compare(b.1, options: [.numeric])
                return order == .orderedSame ? a.0.title < b.0.title : order == .orderedAscending
            }
            .map(\.0)
    }
}

/// A game PointyClicky doesn't play yet that a player can ask for: one on
/// ScummVM's compatibility list. `id` is the vote's name, the site's own, so
/// the app's votes and the site's add up (server: /v1/add-request).
struct Askable: Decodable, Identifiable, Hashable {
    let id: String
    /// Its id in ScummVM (the game list's id, once we support it).
    let game: String
    let title: String
    var also: String? = nil
}

/// The games a vote can name, and the other names supported games are searched
/// by: Resources/Games/askable.json, written by tools/feed/askable.py from the
/// site's lists (run it when the supported list changes; docs/RELEASE.md).
enum AskList {
    private struct File: Decodable { var aliases: [String: String]; var games: [Askable] }
    private static let file: File = {
        guard let url = Bundle.main.url(forResource: "askable", withExtension: "json"), let data = try? Data(contentsOf: url),
              let file = try? JSONDecoder().decode(File.self, from: data) else { return File(aliases: [:], games: []) }
        return file
    }()
    static var aliases: [String: String] { file.aliases }
    /// Each game with its search name, in the file's order (A to Z).
    private static let named: [(game: Askable, name: String)] = file.games.map { ($0, GameSearch.name($0.title, also: ($0.also ?? "") + " " + $0.game)) }

    /// The games matching what was typed that we don't play: a game the list
    /// has gained since this file was written is left out.
    static func find(_ words: [String]) -> [Askable] {
        named.filter { GameSearch.matches($0.name, words) && Catalog.game($0.game.game) == nil }.map(\.game)
    }

    /// Games a player can vote for whose engine the app doesn't carry (ScummVMKit/engines.sh), so
    /// ScummVM's detection here can't name them: by the file names that tell each apart (every one
    /// of them, anywhere in what was added, in lower case), from its engine's own detection and
    /// start (ScummVM 2026.4). Adding one is its vote, as for any game we don't play
    /// (Installer.identify, then `asking`). The one home for these; a game gains a line when a
    /// player's files for it met "doesn't look like a game PointyClicky knows".
    static let unbuilt: [String: [String]] = [
        "dragons": ["bigfile.dat", "dtspeech.xa"],      // Blazing Dragons (PlayStation): its data, and the speech its start checks
    ]

    /// The vote for a game by its ScummVM id (what detection names), for a game we don't play.
    static func asking(_ game: String) -> Askable? {
        Catalog.game(game) == nil ? file.games.first { $0.game == game } : nil
    }
}
