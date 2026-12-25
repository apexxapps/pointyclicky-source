// Android: models/Paths.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// On-disk layout (decided 26 Nov 2026, "if we were building it from scratch"):
/// the player's data is the app's own, kept in Application Support and never
/// shown in the Files app (UIFileSharingEnabled is off). The phone's backup
/// still carries all of it, and saves also go to iCloud (SaveSync, its own
/// container). One folder is one game and holds everything the game is. Games
/// come in from GOG, from a zip opened with PointyClicky, or from wherever the
/// player picks (Add › Got the files? › Check a folder).
///
///     Application Support/PointyClicky/     appSupport, and ScummVM's root (PTScummVM.filesRoot)
///         Games/
///             Monkey Island 2/
///                 Game/       the data files, exactly as imported
///                 Saves/      monkey2.s01, .s06, .s11 ... and their pictures (see SaveFiles); in a
///                             Quest for Glory, the earlier games' heroes too (pt::carryHeroes)
///                 Journal/    live.json for the session, j01/j06/j11.json per save
///         MT-32/              Setup's MT-32 ROMs (MT32)
///         Imports/            unpacking, emptied at launch (staging)
///         Trash/ History/ Sync/ Upgrades/ Arrived/ Fetching/ Feed/ Hints/ Maps/ library.json
///         scummvm.ini         rewritten before every game (the bridge)
///
/// Documents holds nothing of the player's. In a release build it stays empty
/// but for Inbox, where iOS may put a zip handed to the app (RootView's
/// onOpenURL takes it in and removes it). Debug builds also use Documents as
/// the dev tools' mailbox: sync-test.txt, matcher-test.txt, signoff*.json,
/// shot-ready, wtlab/, vmstate logs, coming.json, theme-*.json, scummvm.log,
/// the files named by DevArgs' relative paths (-detect, -import, -mt32-add).
/// Everything that writes or reads those is DEBUG-only or behind DevArgs
/// (empty in release). Nothing a release build keeps goes in Documents.
///
/// Up to 1.4.6 the game folders, `.MT-32` and `.Imports` lived in Documents
/// (the PointyClicky folder in Files); `migrate()` moves them here at launch.
enum Paths {
    nonisolated static let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    nonisolated static let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("PointyClicky")
    /// Every game's folder.
    nonisolated static let games = appSupport.appendingPathComponent("Games")
    /// Where imports unpack before they're filed; emptied at launch. Inside
    /// appSupport because ScummVM's game detection reads the unpacked files,
    /// and the engine's filesystem sees only appSupport (PTScummVM.filesRoot).
    nonisolated static let staging = appSupport.appendingPathComponent("Imports")
    /// Reset games' saves, kept a week (see Library.resetProgress).
    static let trash = appSupport.appendingPathComponent("Trash")
    static func trash(for game: Game) -> URL { trash.appendingPathComponent(game.id) }

    /// Empties trash older than a week. At launch.
    static func emptyOldTrash() {
        let fm = FileManager.default
        let week = Date.now.addingTimeInterval(-7 * 86_400)
        for bin in (try? fm.contentsOfDirectory(at: trash, includingPropertiesForKeys: [.contentModificationDateKey])) ?? [] {
            let when = (try? bin.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast
            if when < week { try? fm.removeItem(at: bin) }
        }
    }

    /// The three folders in every game's folder (and, Saves and Journal, in
    /// its iCloud copy and its reset trash).
    nonisolated static let gameFolder = "Game", savesFolder = "Saves", journalFolder = "Journal"

    nonisolated static func root(for game: Game) -> URL { games.appendingPathComponent(game.folderName) }
    nonisolated static func game(for game: Game) -> URL { root(for: game).appendingPathComponent(gameFolder) }
    nonisolated static func saves(for game: Game) -> URL { root(for: game).appendingPathComponent(savesFolder) }
    nonisolated static func journal(for game: Game) -> URL { root(for: game).appendingPathComponent(journalFolder) }

    /// A game's folder holds its three folders and, while a copy is replaced, Game.old
    /// (Installer.place); a file beside them is left from an install before 1.4.7 moved the
    /// folder out of Files (the zip a player put in with the game: Monkey.zip, 1.39 GiB on
    /// the studio's phone, 6 Dec 2026), where no one can reach it. Such files go, logged; folders
    /// are never touched (Game/, Saves/, Journal/ and whatever else, the player's things).
    /// Only for a game whose files are in Game/ (Library.rescan).
    @discardableResult
    nonisolated static func sweepLoose(_ root: URL) -> Int64 {
        let fm = FileManager.default, keys: Set<URLResourceKey> = [.isDirectoryKey, .fileSizeKey]
        var bytes: Int64 = 0
        for item in (try? fm.contentsOfDirectory(at: root, includingPropertiesForKeys: Array(keys))) ?? [] {
            let v = try? item.resourceValues(forKeys: keys)
            guard v?.isDirectory != true else { continue }
            if (try? fm.removeItem(at: item)) != nil {
                bytes += Int64(v?.fileSize ?? 0)
                AppLog.note("Paths: %@/%@ beside the game's folders: deleted", root.lastPathComponent, item.lastPathComponent)
            }
        }
        return bytes
    }

    /// Every folder in Games that is a game: it has a Game/ inside.
    nonisolated static var gameRoots: [URL] {
        let all = (try? FileManager.default.contentsOfDirectory(at: games, includingPropertiesForKeys: [.isDirectoryKey])) ?? []
        return all.filter { FileManager.default.fileExists(atPath: $0.appendingPathComponent(gameFolder).path) }
    }

    /// A file iOS copied into Documents/Inbox to hand it over (Open in, AirDrop,
    /// Mail): removed once it's been taken in, and the Inbox with it when empty.
    /// A file anywhere else is never touched.
    static func removeFromInbox(_ url: URL) {
        let inbox = documents.appendingPathComponent("Inbox").resolvingSymlinksInPath()
        guard url.isFileURL, url.resolvingSymlinksInPath().path.hasPrefix(inbox.path + "/") else { return }
        let fm = FileManager.default
        try? fm.removeItem(at: url)
        if (try? fm.contentsOfDirectory(atPath: inbox.path))?.isEmpty == true { try? fm.removeItem(at: inbox) }
    }

    static func ensure() {
        try? FileManager.default.createDirectory(at: games, withIntermediateDirectories: true)
    }

    /// Before anything reads or writes the player's data (the library, iCloud,
    /// the engine, MT-32, the trash): the folders exist, anything an older
    /// version left in Documents is moved in, and the engine is told its root.
    /// Once per launch; safe to call again.
    static func prepare() {
        guard !prepared else { return }
        prepared = true
        ensure()
        migrate()
        migrateLegacy()
        PTScummVM.filesRoot = appSupport.path
    }
    private static var prepared = false

    // MARK: Out of Documents (1.4.7: the layout up to 1.4.6)

    /// Moves what 1.4.6 and earlier kept in Documents to its place in
    /// appSupport: every game folder (one with Game/, Saves/ or Journal/ in
    /// it), the MT-32 ROMs and a DropZone left with something in it. Moves
    /// by rename (one volume: atomic), never copy-then-delete. A folder whose
    /// name is already taken here is merged file by file, and a file that is
    /// already here stays where it is in Documents, untouched and logged:
    /// nothing is overwritten or deleted. Killed halfway, the next launch
    /// carries on from where it stopped; once Documents has none of these it
    /// does nothing. Unpacking left in Documents/.Imports is only ever a
    /// half-done import (emptied at every launch, as before) and goes.
    static func migrate() {
        let fm = FileManager.default
        let marks = [gameFolder, savesFolder, journalFolder, "Game.old"]
        for item in (try? fm.contentsOfDirectory(at: documents, includingPropertiesForKeys: [.isDirectoryKey])) ?? [] {
            let name = item.lastPathComponent
            guard !name.hasPrefix("."), isDirectory(item),
                  marks.contains(where: { fm.fileExists(atPath: item.appendingPathComponent($0).path) }) else { continue }
            adopt(item, as: games.appendingPathComponent(name))
        }
        adopt(documents.appendingPathComponent(".MT-32"), as: MT32.folder)
        // The DropZone went on 10 Nov 2026; an empty one goes, one with
        // something in it is the player's and comes along (as it stood).
        let drop = documents.appendingPathComponent("DropZone")
        if (try? fm.contentsOfDirectory(atPath: drop.path))?.isEmpty == true { try? fm.removeItem(at: drop) }
        adopt(drop, as: appSupport.appendingPathComponent("DropZone"))
        Installer.forceRemove(documents.appendingPathComponent(".Imports"))
        #if !DEBUG
        // The engine's own files of old (its settings and suspend state are
        // rewritten in appSupport; its log moves there in release builds).
        for name in ["scummvm.ini", "scummvm.state"] { try? fm.removeItem(at: documents.appendingPathComponent(name)) }
        adopt(documents.appendingPathComponent("scummvm.log"), as: appSupport.appendingPathComponent("scummvm.log"))
        #endif
    }

    /// Moves `source` to `dest`: a rename when `dest` isn't there; when both
    /// are folders, each item inside the same way, then the emptied folders
    /// go. Anything that would land on something already there stays in
    /// `source`, logged. Returns whether all of `source` moved.
    @discardableResult
    nonisolated static func adopt(_ source: URL, as dest: URL) -> Bool {
        let fm = FileManager.default
        guard fm.fileExists(atPath: source.path) || isSymlink(source) else { return true }
        if !fm.fileExists(atPath: dest.path) && !isSymlink(dest) {
            do {
                try fm.createDirectory(at: dest.deletingLastPathComponent(), withIntermediateDirectories: true)
                try fm.moveItem(at: source, to: dest)
                return true
            } catch {
                AppLog.note("Paths: couldn't move %@ to %@ (%@); left where it is", source.path, dest.path, error.localizedDescription)
                return false
            }
        }
        guard isDirectory(source), isDirectory(dest) else {
            AppLog.note("Paths: %@ is already at %@; left where it is", source.path, dest.path)
            return false
        }
        var all = true
        for child in (try? fm.contentsOfDirectory(at: source, includingPropertiesForKeys: nil)) ?? [] {
            all = adopt(child, as: dest.appendingPathComponent(child.lastPathComponent)) && all
        }
        if all, (try? fm.contentsOfDirectory(atPath: source.path))?.isEmpty == true { try? fm.removeItem(at: source) }
        return all
    }

    nonisolated private static func isDirectory(_ url: URL) -> Bool {
        (try? url.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true && !isSymlink(url)
    }
    nonisolated private static func isSymlink(_ url: URL) -> Bool {
        (try? url.resourceValues(forKeys: [.isSymbolicLinkKey]))?.isSymbolicLink == true
    }

    // MARK: One folder is one game (up to 1.4.7 games with the same short title shared one)

    /// Up to 1.4.7 games whose short titles are the same (the three Kyrandias,
    /// the two Indiana Joneses) were filed in one folder: each install replaced
    /// the last one's Game files, their saves sat together, and at the next
    /// launch the library kept one of them by chance. `root` is such a folder,
    /// `game` the one its Game files are and `sharers` every game that had its
    /// name (Library.rescan): each game's things go to its own folder
    /// (`folder`), by rename, nothing overwritten or deleted (adopt).
    /// Saves and their pictures carry their game's name. Journals and the
    /// edition stamp don't: they go with the game whose files are here, unless
    /// it has no save here and exactly one other game has (then they're that one's).
    nonisolated static func separate(_ root: URL, holding game: Game, sharers: [Game], folder: (Game) -> URL = Paths.root(for:)) {
        let saves = root.appendingPathComponent(savesFolder)
        func same(_ a: URL, _ b: URL) -> Bool { a.standardizedFileURL.path.lowercased() == b.standardizedFileURL.path.lowercased() }
        func own(_ g: Game) -> [String] {
            SaveFiles.files(gameID: g.id, in: saves).flatMap { slot, file in
                [savesFolder + "/" + file.lastPathComponent, SaveFiles.picture(slot, gameID: g.id)]
            }
        }
        let mine = own(game)
        let others = sharers.filter { $0.id != game.id }.map { (game: $0, files: own($0)) }.filter { !$0.files.isEmpty }
        let journalsOf = mine.isEmpty && others.count == 1 ? others[0].game : game
        let journals = [journalFolder, savesFolder + "/" + Edition.file]
        func move(_ paths: [String], to g: Game) {
            let dest = folder(g)
            guard !same(dest, root) else { return }
            for path in paths { adopt(root.appendingPathComponent(path), as: dest.appendingPathComponent(path)) }
            AppLog.note("Paths: %@ had %@'s things in it; moved to %@", root.lastPathComponent, g.id, dest.lastPathComponent)
        }
        for other in others { move(other.files + (journalsOf.id == other.game.id ? journals : []), to: other.game) }
        // The game's own: the whole folder, unless another's saves live on in it (this is that game's folder).
        if others.contains(where: { same(folder($0.game), root) }) {
            move([gameFolder] + mine + (journalsOf.id == game.id ? journals : []), to: game)
        } else if !same(folder(game), root) {
            adopt(root, as: folder(game))
        }
    }

    // MARK: The first layout (before 4 Nov 2026): Games/<id>, one Saves/, journals in App Support.

    static let legacyGames = documents.appendingPathComponent("Games")
    static let legacySaves = documents.appendingPathComponent("Saves")

    /// Moves everything from the first layout into per-game folders. Safe to
    /// run every launch: it does nothing once the old folders are gone. Since
    /// 26 Nov 2026 anything whose place is already taken stays where it is
    /// (until then it was deleted, which could lose a save).
    static func migrateLegacy() {
        let fm = FileManager.default
        if let subs = try? fm.contentsOfDirectory(at: legacyGames, includingPropertiesForKeys: nil) {
            for sub in subs {
                guard let g = Installer.detect(in: sub) else { continue }
                adopt(sub, as: game(for: g))
            }
            if (try? fm.contentsOfDirectory(atPath: legacyGames.path))?.isEmpty == true { try? fm.removeItem(at: legacyGames) }
        }
        if let files = try? fm.contentsOfDirectory(at: legacySaves, includingPropertiesForKeys: nil) {
            for f in files {
                let name = f.lastPathComponent
                // monkey2.s03, or monkey2-3.png for a thumbnail
                let id = name.contains("-") ? String(name.split(separator: "-")[0]) : String(name.split(separator: ".")[0])
                guard let g = Catalog.game(id) else { continue }
                adopt(f, as: saves(for: g).appendingPathComponent(name))
            }
            if (try? fm.contentsOfDirectory(atPath: legacySaves.path))?.isEmpty == true { try? fm.removeItem(at: legacySaves) }
        }
        if let files = try? fm.contentsOfDirectory(at: appSupport, includingPropertiesForKeys: nil) {
            for f in files where f.lastPathComponent.hasPrefix("journal-") && f.pathExtension == "json" {
                let id = String(f.deletingPathExtension().lastPathComponent.dropFirst("journal-".count))
                guard let g = Catalog.game(id) else { continue }
                adopt(f, as: journal(for: g).appendingPathComponent("live.json"))
            }
        }
    }
}
