// Android: models/Perfection.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Where one installed copy stands against the best there is (13 Nov/// 2026): the one test for the gold star, read by the game's page and
/// Library › Perfection alike, so the two can never disagree. It is a
/// checklist (QualityChecklist draws it): the edition, the MT-32 sound for a
/// game whose music was written for it, and each add-on the game list gives
/// the game; the star is every line ticked. Behind-the-scenes engine fixes
/// aren't on it: nobody collects those.
struct VersionStanding: Equatable {
    /// The edition on this device, if the game list knows it.
    let edition: GameEdition?
    /// Whether and how MT-32 plays for this copy (MT32.status).
    let mt32: MT32.Status
    /// The game's add-ons (Addons), one line each, and whether they're in its folder.
    let addons: [AddonLine]

    struct AddonLine: Equatable, Identifiable {
        /// Short, for a checklist line: "English subtitles".
        let label: String
        let present: Bool
        var id: String { label }
    }

    /// We can judge it: the game list knows the edition this copy is. A game
    /// without versions, or a copy no edition matches, is "Not checked".
    var checked: Bool { edition != nil }
    /// The edition line: the best edition.
    var bestEdition: Bool { edition?.best == true }
    /// The MT-32 line, for a game whose music was written for it: Setup's gold-standard pair plays it.
    var mt32Counts: Bool { mt32 != .none }
    var mt32Best: Bool { mt32 == .best }

    // The lines still unticked: the star is none of them, and each is a way
    // there under the checklist (QualityChecklist), so the two can't disagree.
    /// A known edition that isn't the best.
    var editionShort: Bool { edition.map { !$0.best } ?? false }
    /// The MT-32 line, unticked.
    var mt32Short: Bool { mt32Counts && !mt32Best }
    /// An add-on not in the game's folder.
    var addonsShort: Bool { addons.contains { !$0.present } }
    /// The star: every line ticked.
    var star: Bool { bestEdition && !mt32Short && !addonsShort }
}

extension Library {
    /// The copy here against the best (VersionStanding).
    @MainActor func standing(of game: Game) -> VersionStanding {
        _ = Addons.Watch.shared.written        // a fetched add-on ticks its line
        let missing = Set(Addons.missing(for: game).map(\.file))
        let addons = Addons.groups(for: game).map { group in
            VersionStanding.AddonLine(label: group.label, present: group.files.allSatisfy { !missing.contains($0.file) })
        }
        return VersionStanding(edition: edition(of: game), mt32: MT32.status(game, copy: copy(of: game)), addons: addons)
    }
}

/// Perfection, the collection's star (13 Nov 2026): every installed
/// game we can judge earns its own star (every line of its checklist), and when any installed game plays
/// MT-32, Setup's pair is the gold standard. A helper, never a nag: it lives
/// on Library's PERFECTION tab and nowhere else.
@MainActor
struct Perfection {
    /// Games we can judge with their star, in the shelf's order.
    let best: [Game]
    /// Games we can judge without it.
    let toDo: [Game]
    /// Games we can't judge: not counted either way.
    let notChecked: [Game]
    /// Each game's standing, read once here for the buckets and the rows alike.
    let standings: [Game.ID: VersionStanding]
    /// Some installed game's music was written for the MT-32.
    let mt32Counts: Bool
    /// Setup's pair is the CM-32L gold standard.
    let mt32Gold: Bool

    init(_ library: Library) {
        var best: [Game] = [], toDo: [Game] = [], notChecked: [Game] = []
        var standings: [Game.ID: VersionStanding] = [:]
        // A game coming in isn't judged, either way, until it's in (14 Nov 2026).
        for game in library.games where !Installs.shared.isArriving(game, library) {
            let s = library.standing(of: game)
            standings[game.id] = s
            if !s.checked { notChecked.append(game) } else if s.star { best.append(game) } else { toDo.append(game) }
        }
        self.best = best; self.toDo = toDo; self.notChecked = notChecked; self.standings = standings
        mt32Counts = standings.values.contains(where: \.mt32Counts)
        mt32Gold = MT32.shared.goldStandard
    }

    /// The games that count: the ones we can judge.
    var judged: Int { best.count + toDo.count }
    /// The MT-32 still stands between the collection and its star.
    var mt32Short: Bool { mt32Counts && !mt32Gold }
    /// Earned: something to judge, every judged game starred, the MT-32 gold where it counts.
    var earned: Bool { judged > 0 && toDo.isEmpty && !mt32Short }

    /// The tab's word: "Perfection 7/9", "Perfection" and the small gold star
    /// once earned (the tab draws it), plain "Perfection" with nothing to judge.
    var tabLabel: String { judged == 0 || earned ? "Perfection" : Format.score("Perfection", best.count, of: judged) }

    /// The scoreboard's line, until it's earned: "7 of 9 games are set up to perfection."
    var scoreLine: String {
        // "1 of 2 games is set up to perfection." (13 Nov 2026); the verb agrees with the count of best ones.
        "\(best.count) of \(judged) \(judged == 1 ? "game" : "games") \(best.count == 1 ? "is" : "are") set up to perfection."
    }

    /// The celebration's line, once it's earned.
    var earnedLine: String {
        mt32Counts
            ? "Every game is the best version there is, with the gold-standard MT-32 sound."
            : "Every game is the best version there is."
    }

    /// The edition line when it isn't the best: what you have against the best
    /// ("You have the Floppy. The best is the Special Edition.").
    static func gap(_ game: Game, _ edition: GameEdition, offer: Upgrades.Offer?) -> String {
        let target = offer?.to ?? game.versions?.gogBest ?? game.versions?.editions.first(where: \.best)
        guard let target else { return "You have the \(edition.name)." }
        return "You have the \(edition.name). The best is the \(plain(target.name))."
    }

    /// An edition's name in a sentence: without its bracket ("Remastered (the original game inside)").
    static func plain(_ name: String) -> String {
        guard let cut = name.range(of: " (") else { return name }
        return String(name[..<cut.lowerBound])
    }
}
