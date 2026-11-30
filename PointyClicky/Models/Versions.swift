// Android: models/Game.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// What ScummVM's detection said about one copy of a game, as the bridge
/// passes it through (PTScummVM detectGames): the variant ("SE", "CD",
/// "Floppy", "Remastered", "" for a game's plain release), platform and
/// language codes, the description ScummVM shows ("Monkey Island 2:
/// LeChuck's Revenge (SE/DOS/English)"), the preferred target ("monkey2",
/// "gk1-cd") and the GUI options. Kept per installed game in the library.
struct DetectedCopy: Codable, Hashable, Sendable {
    var engine = "", game = "", extra = "", platform = "", language = ""
    var description = "", target = "", options = ""

    init(_ d: [String: String]) {
        engine = d["engine"] ?? ""; game = d["game"] ?? ""; extra = d["extra"] ?? ""
        platform = d["platform"] ?? ""; language = d["language"] ?? ""
        description = d["description"] ?? ""; target = d["target"] ?? ""; options = d["options"] ?? ""
    }

    /// A field by the game list's name for it (an edition's `match`).
    func value(_ key: String) -> String? {
        switch key {
        case "engine": engine
        case "game": game
        case "extra": extra
        case "platform": platform
        case "language": language
        case "description": description
        case "target": target
        case "options": options
        default: nil
        }
    }

    /// "(SE/DOS/English)": the bracket ScummVM puts after the title, or the whole description.
    var variantLabel: String {
        // The bracket that closes the description, nested ones included ("English (GB)").
        guard description.hasSuffix(")") else { return description }
        var depth = 0
        for i in description.indices.reversed() {
            if description[i] == ")" { depth += 1 }
            if description[i] == "(" { depth -= 1; if depth == 0 { return String(description[i...]) } }
        }
        return description
    }
}

/// `versions` in the game list (content/details*.json): what to get, and the
/// editions ScummVM tells apart, so a game's page can say which copy you
/// brought and what it lacks against the best (11 Nov 2026: "players
/// should know exactly what they're playing").
struct GameVersions: Codable, Hashable, Sendable {
    /// The advice, as the page shows it: "Best version: the Special Edition
    /// from GOG. We play the original 1990 game inside it, with its voices and the CD soundtrack."
    var best: String
    /// Every edition we know of, the best first.
    var editions: [GameEdition] = []
    /// Which edition GOG's download gives (an edition id), where GOG sells the game:
    /// what a connected GOG account that owns it would install.
    var gog: String? = nil
    /// Where GOG's copy in another language is another edition (a GameLanguage code -> an
    /// edition id; `gog_in` in the list): GOG's German, French, Italian and Spanish Fate of
    /// Atlantis is the floppy game, without the CD's voices. A language not named is `gog`'s.
    var gogIn: [String: String]? = nil
    /// What we haven't confirmed: a note for us, never shown.
    var unconfirmed: String? = nil
    /// Why this edition is the best, for this game, in a fan's words (Game.why):
    /// the page's best-version note for a game you don't have, and behind WHY?
    /// on the best-version line for one you do (13 Nov 2026).
    var why: String? = nil

    func edition(_ id: String) -> GameEdition? { editions.first { $0.id == id } }
    /// GOG's edition when it is the best there is (`gog` marked best): the star on
    /// the game page's GOG button and the GOG upgrade (Upgrades) both ask this.
    var gogBest: GameEdition? { gog.flatMap(edition).flatMap { $0.best ? $0 : nil } }
    /// The same for GOG's copy in a language: the star is the edition's to earn, never the
    /// language's (28 Nov 2026: a copy without voices isn't the best in any language).
    func gogBest(in language: GameLanguage) -> GameEdition? {
        (gogIn?[language.code] ?? gog).flatMap(edition).flatMap { $0.best ? $0 : nil }
    }
    /// The edition a detected copy is, if the list knows it: the first whose match fits.
    func edition(of copy: DetectedCopy) -> GameEdition? { editions.first { $0.matches(copy) } }

    private enum Keys: String, CodingKey { case best, editions, gog, gogIn = "gog_in", unconfirmed, why }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Keys.self)
        best = try c.decode(String.self, forKey: .best)
        editions = try c.decodeIfPresent([GameEdition].self, forKey: .editions) ?? []
        gog = try c.decodeIfPresent(String.self, forKey: .gog)
        gogIn = try c.decodeIfPresent([String: String].self, forKey: .gogIn)
        unconfirmed = try c.decodeIfPresent(String.self, forKey: .unconfirmed)
        why = try c.decodeIfPresent(String.self, forKey: .why)
    }
}

/// One edition of a game: how ScummVM's detection names it, and, for any
/// but the best, what it lacks against the best.
struct GameEdition: Codable, Hashable, Sendable {
    /// Short and ours: "se", "cd", "floppy".
    var id: String
    /// What the page calls it: "Special Edition", "CD", "Floppy".
    var name: String
    /// Fields of the detected copy, all of which must fit: `extra`, `platform`,
    /// `language`, `game` and `engine` exactly (any case; "" means empty;
    /// "a|b" either), `target`, `description` and `options` as a part of it.
    /// An empty match fits any copy (a game with one edition).
    var match: [String: String] = [:]
    var best = false
    /// For any but the best: what this copy lacks, in a line ("Floppy: no
    /// speech. The CD version adds full voices.").
    var lacks: String? = nil
    /// Editions (ids) whose data loads this edition's saves, tested: an
    /// upgrade to one of them keeps them in play. The same edition always does.
    var saves: [String] = []

    private enum Keys: String, CodingKey { case id, name, match, best, lacks, saves }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Keys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        match = try c.decodeIfPresent([String: String].self, forKey: .match) ?? [:]
        best = try c.decodeIfPresent(Bool.self, forKey: .best) ?? false
        lacks = try c.decodeIfPresent(String.self, forKey: .lacks)
        saves = try c.decodeIfPresent([String].self, forKey: .saves) ?? []
    }

    func matches(_ copy: DetectedCopy) -> Bool { Self.fits(match, copy) }

    /// A `match` against a detected copy (also the game list's `mt32` when it names copies).
    static func fits(_ match: [String: String], _ copy: DetectedCopy) -> Bool {
        match.allSatisfy { key, want in
            guard let have = copy.value(key)?.lowercased() else { return false }
            let options = want.lowercased().split(separator: "|", omittingEmptySubsequences: false).map(String.init)
            switch key {
            case "target", "description", "options": return options.contains { $0.isEmpty ? have.isEmpty : have.contains($0) }
            default: return options.contains(have)
            }
        }
    }

    /// Saves made with this edition load in `other`'s data.
    func savesCarry(to other: GameEdition) -> Bool { other.id == id || saves.contains(other.id) }
}

/// Where an installed copy came from, so an upgrade can tell whether the
/// private collection's copy has been replaced since (its `version`).
struct InstallOrigin: Codable, Hashable, Sendable {
    enum Route: String, Codable, Sendable { case privateCollection = "private", gog, free, files }
    var route: Route
    /// The private collection's master version, as the server's grant named it at the time.
    var master: String? = nil
    /// The language asked of GOG for this copy (a GameLanguage code), when one was; the
    /// library keeps what the copy turned out to be (Library.language).
    var language: String? = nil
}
