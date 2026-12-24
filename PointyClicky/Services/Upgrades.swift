// Android: services/Upgrades.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A better copy than the one on this device, by a route the player has
/// (11 Nov 2026): the private collection, when its copy of the game
/// has been replaced by a better master since this one came down, or a
/// connected GOG account that owns the game, when GOG's edition is the best
/// and this copy isn't (a floppy brought in by hand, the Special Edition
/// owned on GOG). A quiet notice on the game's page, and once on Home.
///
/// The upgrade is the ordinary download, in the background; the game's
/// folder keeps its saves. Saves are never lost to it: they are copied
/// aside first (Application Support/Upgrades/<game>/), and when the game
/// list hasn't proved that the old edition's saves load in the new one
/// (`versions.editions[].saves`), they are moved aside instead, so Continue
/// never opens a save the new copy may not read. "Bring back your old saves"
/// on the page puts them back.
@MainActor
enum Upgrades {
    struct Offer: Equatable {
        enum Route { case privateCollection, gog }
        let route: Route
        /// The edition here now (nil: not known to the game list).
        let from: GameEdition?
        let to: GameEdition
        /// The private collection's master version being offered.
        let master: String?
        /// Saves made with the copy here load in the new one: the same
        /// edition, or a path the game list records as tested.
        let savesCarry: Bool
        /// The same edition, re-made (a new master in the private collection).
        var sameEdition: Bool { from?.id == to.id }
        /// The copy here lacks a file it needs (Library.missingParts): the offer mends it.
        var mends: String? = nil
    }

    /// The upgrade on offer for a game on this device, if any.
    static func offer(for game: Game, in library: Library) -> Offer? {
        guard library.isOnDevice(game), let versions = game.versions else { return nil }
        let here = library.edition(of: game)
        // A copy missing a file it needs, by the route that can bring it whole: GOG's own copy
        // if the player owns it there, else the private collection's (Jon, 19 Dec 2026: The
        // Curse of Monkey Island had come in without its voices before 1.7.0 checked for them).
        let part = library.missingParts[game.id]
        if let part {
            /// Saves carry to the same edition, or by a path the game list records; with no edition known here, they're kept.
            func carries(to: GameEdition) -> Bool { here.map { $0.id == to.id || $0.savesCarry(to: to) } ?? true }
            if GOGAccount.shared.canInstall(game), let to = versions.gogBest ?? here {
                return Offer(route: .gog, from: here, to: to, master: nil, savesCarry: carries(to: to), mends: part)
            }
            if let master = Extras.shared.master(for: game), let to = versions.edition(master.edition) {
                return Offer(route: .privateCollection, from: here, to: to, master: master.version, savesCarry: carries(to: to), mends: part)
            }
        }
        // Any better copy on offer brings the whole game too, so it says what it mends.
        var better = betterCopy(for: game, here: here, versions: versions, in: library)
        better?.mends = part
        return better
    }

    /// A better copy than the one here, by the player's routes (the private collection, GOG).
    private static func betterCopy(for game: Game, here: GameEdition?, versions: GameVersions, in library: Library) -> Offer? {
        // The private collection, only to those who have it.
        if let master = Extras.shared.master(for: game), let to = versions.edition(master.edition) {
            let origin = library.origin(of: game)
            let fromCollection = origin?.route == .privateCollection
            if !(fromCollection && origin?.master == master.version), let here {
                if to.best, !here.best {
                    return Offer(route: .privateCollection, from: here, to: to, master: master.version, savesCarry: here.savesCarry(to: to))
                }
                // The same edition, but the collection's master has been replaced since this one came down.
                if fromCollection, let had = origin?.master, had != master.version, here.id == to.id {
                    return Offer(route: .privateCollection, from: here, to: to, master: master.version, savesCarry: true)
                }
            }
        }
        // GOG, only to those connected who own it, and only for GOG's best. Never over a copy
        // that came from GOG in another language: that copy was the player's choice (GOG's
        // German Fate of Atlantis has no voices; its English one does), and the language
        // button under Your version is the way to the others.
        let gog = GOGAccount.shared
        let chosenCopy = library.origin(of: game)?.route == .gog && library.language(of: game) != .english
        if gog.canInstall(game), let to = versions.gogBest, let here, !here.best, !chosenCopy {
            return Offer(route: .gog, from: here, to: to, master: nil, savesCarry: here.savesCarry(to: to))
        }
        return nil
    }

    /// What the notice says: what's better, and what happens to the saves.
    static func message(_ offer: Offer, for game: Game, in library: Library) -> String {
        let what: String
        if let part = offer.mends {
            let from = offer.route == .gog ? "You own it on GOG, so we can download a complete copy again." : "The private collection has a complete copy."
            return [missingWords(game, part), from, savesLine(offer, for: game, in: library)]
                .compactMap { $0 }.joined(separator: " ")
        }
        switch offer.route {
        case .privateCollection:
            what = offer.sameEdition
                ? "The private collection has a newer copy of \(game.shortTitle)."
                : "The private collection's copy of \(game.shortTitle) is now the \(offer.to.name)."
        case .gog:
            what = "You own the \(offer.to.name) on GOG."
        }
        return [what, savesLine(offer, for: game, in: library)].compactMap { $0 }.joined(separator: " ")
    }

    /// A copy missing a file it needs, said one way wherever it's said (the mending offer, the page's own notice).
    static func missingWords(_ game: Game, _ part: String) -> String {
        "Your copy of \(game.shortTitle) is missing \(part), a file the game needs. Without it, parts of the game won't play."
    }
    /// The missing file's notice title, the offer's and the page's alike.
    static func missingTitle(_ game: Game) -> String { "Part of \(game.shortTitle) is missing" }
    /// With no route of ours to bring the copy whole: the player's own files again (the page's picker).
    static func addAgainWords(_ game: Game, _ part: String) -> String {
        missingWords(game, part) + " Add the game again from its download or discs. Your saves stay."
    }

    /// What happens to the saves, if there are any: the one wording wherever an
    /// upgrade is offered (the page's notice, Home, Perfection's install button).
    static func savesLine(_ offer: Offer, for game: Game, in library: Library) -> String? {
        guard hasSaves(game, in: library) else { return nil }
        return offer.savesCarry
            ? "Your saves carry over."
            : "Your saves are from the old version. Finish this play-through first, or start fresh. Your old saves are kept either way."
    }

    private static func hasSaves(_ game: Game, in library: Library) -> Bool {
        !library.saves(for: game).isEmpty || !SaveFiles.files(for: game).isEmpty
    }

    /// The upgrade, through the download the route always uses. Only once the
    /// new copy is in place are the saves dealt with; a download that fails
    /// leaves everything as it was.
    static func start(_ offer: Offer, for game: Game, in library: Library) async {
        guard Installs.shared.stage[game.id] == nil else { return }
        let started = Date.now
        switch offer.route {
        case .privateCollection: await Installer.downloadPrivate(game, into: library)
        case .gog: await GOGAccount.shared.install(game, into: library)
        }
        guard let placed = library.placedAt(game), placed >= started else { return }
        let label = offer.from?.name ?? "older copy"
        if offer.savesCarry {
            OldSaves.keep(game, edition: label, move: false)
            // A new fingerprint, so the page doesn't warn about saves this copy is known to read.
            try? FileManager.default.removeItem(at: Paths.saves(for: game).appendingPathComponent(Edition.file))
            if !SaveFiles.files(for: game).isEmpty { Edition.stamp(game) }
        } else if hasSaves(game, in: library) {
            OldSaves.keep(game, edition: label, move: true)
            await library.refreshSaves()
            Toast.say("\(game.shortTitle) is now the \(offer.to.name). Your \(label) saves are kept aside.")
        }
    }

    /// Another language's copy from GOG in place of the one here (the page's Language
    /// button, after its question). The saves get an upgrade's care: a save made with one
    /// copy may stop the other dead (Fate of Atlantis's English CD saves do, in GOG's
    /// German copy: ScummVM gives up on them), so once the new copy is in place they are
    /// moved aside, whole, for "Bring back your … saves". A download that fails, or that
    /// brought the same language after all, leaves everything as it was.
    static func otherLanguage(_ game: Game, in library: Library) async {
        guard Installs.shared.stage[game.id] == nil else { return }
        let started = Date.now, from = library.language(of: game)
        await GOGAccount.shared.install(game, into: library)
        guard let placed = library.placedAt(game), placed >= started, library.language(of: game) != from,
              hasSaves(game, in: library) else { return }
        OldSaves.keep(game, edition: from.name, move: true)
        await library.refreshSaves()
        Toast.say(LanguageWords.savesAside(game, from: from, to: library.language(of: game)))
    }

    // MARK: Home: once

    private static let shownKey = "upgradeShown"
    private static func key(_ game: Game, _ offer: Offer) -> String { "\(game.id):\(offer.to.id):\(offer.master ?? "")" + (offer.mends.map { ":mends:\($0)" } ?? "") }

    /// The first upgrade on offer that Home hasn't shown yet.
    static func forHome(_ library: Library) -> (game: Game, offer: Offer)? {
        var shown = Set(UserDefaults.standard.stringArray(forKey: shownKey) ?? [])
        #if DEBUG
        // Dev (`-home-upgrades`): from the first look, before the launch options have run.
        if DevArgs.has("-home-upgrades") { shown = [] }
        #endif
        for game in library.games {
            guard let offer = offer(for: game, in: library), !shown.contains(key(game, offer)) else { continue }
            return (game, offer)
        }
        return nil
    }

    /// Dev (`-home-upgrades`): Home may say each one again.
    static func forgetShownOnHome() { UserDefaults.standard.removeObject(forKey: shownKey) }

    /// Home has shown it (it stayed on screen, or was tapped or dismissed): never again there.
    static func shownOnHome(_ game: Game, in library: Library) {
        guard let offer = offer(for: game, in: library) else { return }
        var shown = Set(UserDefaults.standard.stringArray(forKey: shownKey) ?? [])
        shown.insert(key(game, offer))
        UserDefaults.standard.set(Array(shown), forKey: shownKey)
    }
}

/// Saves put aside by an upgrade: Application Support/Upgrades/<game>/<time>/,
/// each with the game's Saves/ and Journal/ as they were and a note of the
/// edition that made them. Outside the game's folder, not synced, never
/// deleted by the app.
enum OldSaves {
    struct Note: Codable { var edition: String; var date: Date; var moved: Bool }

    static func folder(_ game: Game) -> URL { Paths.appSupport.appendingPathComponent("Upgrades").appendingPathComponent(game.id) }

    /// Copies (or, with `move`, moves) the game's saves and journals aside.
    @discardableResult
    static func keep(_ game: Game, edition: String, move: Bool) -> URL? {
        let fm = FileManager.default
        let dest = folder(game).appendingPathComponent(String(Int(Date.now.timeIntervalSince1970)))
        guard (try? fm.createDirectory(at: dest, withIntermediateDirectories: true)) != nil else { return nil }
        for (from, name) in [(Paths.saves(for: game), Paths.savesFolder), (Paths.journal(for: game), Paths.journalFolder)]
        where fm.fileExists(atPath: from.path) {
            let to = dest.appendingPathComponent(name)
            if move { try? fm.moveItem(at: from, to: to) } else { try? fm.copyItem(at: from, to: to) }
        }
        if let data = try? JSONEncoder().encode(Note(edition: edition, date: .now, moved: move)) {
            try? data.write(to: dest.appendingPathComponent("note.json"))
        }
        AppLog.note("upgrade: %@ saves %@ aside to %@", game.id, move ? "moved" : "copied", dest.path)
        return dest
    }

    /// The newest set an upgrade moved aside (the one "Bring back" restores).
    static func newestMoved(_ game: Game) -> (url: URL, note: Note)? {
        let sets = ((try? FileManager.default.contentsOfDirectory(at: folder(game), includingPropertiesForKeys: nil)) ?? [])
            .compactMap { url -> (URL, Note)? in
                guard let data = try? Data(contentsOf: url.appendingPathComponent("note.json")),
                      let note = try? JSONDecoder().decode(Note.self, from: data), note.moved else { return nil }
                return (url, note)
            }
        return sets.max { $0.1.date < $1.1.date }.map { (url: $0.0, note: $0.1) }
    }

    /// Puts the newest moved-aside saves back; whatever saves are there now
    /// go aside in their place (never deleted).
    static func bringBack(_ game: Game, current edition: String) {
        guard let old = newestMoved(game) else { return }
        let fm = FileManager.default
        if fm.fileExists(atPath: Paths.saves(for: game).path) || fm.fileExists(atPath: Paths.journal(for: game).path) {
            keep(game, edition: edition, move: true)
        }
        try? fm.createDirectory(at: Paths.root(for: game), withIntermediateDirectories: true)
        for name in [Paths.savesFolder, Paths.journalFolder] {
            let from = old.url.appendingPathComponent(name)
            guard fm.fileExists(atPath: from.path) else { continue }
            try? fm.moveItem(at: from, to: Paths.root(for: game).appendingPathComponent(name))
        }
        // Brought back: a copy stays as it was (never moved again).
        var note = old.note
        note.moved = false
        if let data = try? JSONEncoder().encode(note) { try? data.write(to: old.url.appendingPathComponent("note.json")) }
    }
}
