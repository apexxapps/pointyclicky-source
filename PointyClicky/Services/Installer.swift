// Android: services/Installer.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UniformTypeIdentifiers
import Foundation
import Synchronization
import UIKit

/// Gets game data onto the device: one-tap download for the free classics,
/// GOG, and Check a folder (FolderCheck) for files the player already has.
/// All end in the game's own folder, <Title>/Game/, with its saves and
/// journal beside it.
@MainActor
enum Installer {
    enum InstallError: LocalizedError {
        case notRecognised(String), missingFiles(String), notTheCopy(String), missingPart(String), partOnly(String), notInstaller(String)
        case incomplete(String), noSpace(Int64), noRoom(need: Int64, free: Int64), cantOpen(String), tooBig(String), failed(String), diskImage
        case discPart(String), unreadImage(String), damagedImage(String)
        /// GOG kept refusing the download (fresh links and all), or the account has gone: what came down is kept.
        case notHandedOver(String)
        /// The finished download failed its check twice (Downloader): thrown away, never installed.
        case damagedDownload(String)
        /// A game on several discs, with only some of them (Installer.onDiscs): the title and how many it comes on.
        case otherDiscs(String, Int)
        /// In place, but ScummVM's own detection doesn't recognise the copy, so it could never start (verified).
        case notPlayable(String)
        /// Recognised in place, but without a file its engine opens as it starts (`startNeeds`): the game, the file.
        case cantStart(String, String)
        /// A game ScummVM knows that isn't on our list (its vote, AskList): its title. Never another game's name
        /// (King's Quest VII, 12 Dec 2026). Its vote is cast before it's said (Installer.take), and the words
        /// follow the vote's answer: `counted` only when it reached the server (Roadmap.ask).
        case notYet(Askable, counted: Bool)
        var errorDescription: String? {
            switch self {
            case .notYet(let game, counted: true): return "PointyClicky doesn't play \(game.title) yet, so nothing was added. We've counted your vote for it. We add the games with the most votes first."
            case .notYet(let game, counted: false): return "PointyClicky doesn't play \(game.title) yet, so nothing was added. We couldn't send your vote for it. You can vote in All games on the Add tab. Adding the files again when you're online sends it too. We add the games with the most votes first."
            case .notRecognised(let n): return "\(n) doesn't look like a game PointyClicky knows."
            case .missingFiles(let f): return "Some of the game is missing (\(f)). Download it again."
            // A download that unpacked whole but holds another edition (GOG's Space Quest pack installer):
            // downloading it again can't help, so it doesn't say to.
            case .notTheCopy(let g): return "The download is whole, but PointyClicky didn't find the copy of \(g) it plays, so the game wasn't installed. Downloading again won't change that."
            case .missingPart(let f): return "Part of the installer is missing (\(f)). Keep all of GOG's files for the game together and try again."
            case .partOnly(let n): return "\(n) is one part of a Windows installer. Add the setup .exe that came with it."
            case .notInstaller(let n): return "\(n) isn't a game installer PointyClicky can open."
            case .incomplete(let n): return "\(n) didn't finish downloading. Download it again."
            case .noSpace(let b): return "Not enough space. Free up \(Format.bytes(b)) and try again."
            case .noRoom(let need, let free): return "Not enough room for these games. They need \(Format.bytes(need)) and your phone has \(Format.bytes(free)) free."
            case .cantOpen(let n): return "Can't open \(n). It may be a newer installer format."
            case .tooBig(let n): return "\(n) is too big to open here. Unzip it in Files, then add the folder."
            case .failed(let n): return "Couldn't add \(n). Try again."
            case .diskImage: return "That's a disk image (.dmg), which PointyClicky can't open. On GOG, download the offline installer instead: Mac, Windows or Linux all work."
            case .discPart(let f): return "The .cue file needs \(f) with it. Pick them together and try again."
            case .unreadImage(let n): return "PointyClicky can't read disc images like \(n) yet. An .iso works, and so does a .bin with its .cue."
            case .damagedImage(let n): return "\(n) is damaged or cut short, so nothing was added. Copy the disc again."
            case .otherDiscs(let g, let n): return "\(g) comes on \(n) discs, and PointyClicky needs them all. Nothing was added. Try again and pick the files from every disc in one go. Each .cue goes with its .bin."
            case .notPlayable(let g): return "PointyClicky found \(g), but not every file it needs to play it. It wasn't added. Try again with the game's complete files."
            case .cantStart(let g, let f): return "PointyClicky found \(g), but not \(f), which the game needs to start. Nothing was added. Pick every file from the disc or folder and try again."
            case .notHandedOver(let g): return "GOG didn't hand over \(g). Try again."
            case .damagedDownload(let g): return "\(g) arrived damaged twice, so it wasn't installed. Try again."
            }
        }
    }

    // MARK: Free games, installed for you

    /// The free games: Beneath a Steel Sky (Revolution's freeware release),
    /// Flight of the Amazon Queen (John Passfield and Steve Stamatiadis's
    /// freeware talkie) and Lure of the Temptress (Revolution's freeware
    /// release; held back 5 Dec 2026 until its walkthrough was done, back in
    /// 1.6.0), readmes intact. Never downloaded without a tap (    /// 8 Nov 2026): a new player's Home offers a pick of one, and getting it
    /// shows the steps any game you bring goes through. Each stays free on
    /// All games (Steel Sky and Amazon Queen on the Hall of Fame wall too). Not in the app bundle, so the app stays small and a
    /// game can be updated or withdrawn from the server.
    static let freeOffer = ["sky", "queen", "lure"]
    private static let welcomeKey = "freePickDone"

    /// What a brand-new player's Home offers: the free games, until they've
    /// picked one or said no thanks, and only while their library is empty.
    @MainActor static func welcomeOffer(_ library: Library) -> [Game] {
        // Dev: `-welcome` shows the pick once per launch even with games in the library
        // (to try it on a used phone); after a pick or a no-thanks it behaves like the real thing.
        // `-welcome-pick <game>` keeps it, to show the pick coming in.
        let forced = DevArgs.has("-welcome") && (!welcomeUsed || DevArgs.has("-welcome-pick"))
        guard forced || (!UserDefaults.standard.bool(forKey: welcomeKey) && library.games.isEmpty) else { return [] }
        return freeOffer.compactMap(Catalog.game)
    }

    /// A free game picked (Home's welcome, THE END's first card): the offer is used up, and it starts coming in.
    @MainActor static func pick(_ game: Game, into library: Library) {
        endWelcome()
        Task { await download(game, into: library) }
    }

    /// The offer is used up: a game was picked, or no thanks.
    @MainActor static func endWelcome() { UserDefaults.standard.set(true, forKey: welcomeKey); welcomeUsed = true }
    @MainActor static var welcomeOver: Bool { UserDefaults.standard.bool(forKey: welcomeKey) }
    @MainActor private static var welcomeUsed = false
    /// Reset to a fresh install: the offer is back as on a first launch.
    @MainActor static func forgetWelcome() { welcomeUsed = false }

    /// What the Files picker lets you choose: a folder, a zip, any of
    /// GOG's installers: Mac (.pkg), Windows (.exe, and the .bin parts a big
    /// one comes with) or Linux (.sh), or a disc image (DiscImage: an .iso, a
    /// .bin with its .cue, and the kinds it knows by name and says it can't read).
    static let importTypes: [UTType] = [.zip, .folder, UTType("com.apple.installer-package-archive") ?? .package,
                                        UTType("com.microsoft.windows-executable") ?? .data, .shellScript]
        + DiscImage.named.sorted().compactMap { UTType(filenameExtension: $0) }

    /// "Free download" on a game's page.
    static func download(_ game: Game, into library: Library) async {
        guard case .freeware(let url, let expected) = game.source else {
            // No longer free (withdrawn or held back) after a launch's carry-on: its job is
            // forgotten, so what it kept goes with the 14-day sweep instead of being carried on for ever.
            if jobs[game.id]?.route == .free { forgetJob(game.id) }
            return
        }
        guard Installs.shared.stage[game.id] == nil else { return }      // already on its way (a tap and a launch's carry-on)
        expect(InstallOrigin(route: .free), for: game.id)
        record(game.id, Job(route: .free))
        await download(game, fetch: hosted(game, url), expected: expected, into: library)
    }

    /// A game from our own server (a free one, the private collection's): its
    /// ETag is the file's md5 (R2's, for a file uploaded whole), checked before it's unpacked.
    static func hosted(_ game: Game, _ url: URL, headers: [String: String] = [:]) -> Downloader.Fetch {
        let ext = url.pathExtension.isEmpty ? "zip" : url.pathExtension.lowercased()
        return Downloader.Fetch(id: game.id, url: url, headers: headers, md5InETag: true,
                                room: { Int64(Double($0) * unpackFactor(ext)) })
    }

    /// The same path for any archive of a known game: the free ones from our
    /// storage, a granted extra with its password in a header, GOG's installer.
    /// `already`: bytes of the same download fetched before this file (a split
    /// installer's parts), with `expected` the whole: the bar goes on from there.
    static func download(_ game: Game, fetch: Downloader.Fetch, expected: Int64 = 0, already: Int64 = 0, into library: Library) async {
        begin(game.id)
        let start = expected > 0 ? Double(already) / Double(expected) : 0
        Installs.shared.stage[game.id] = .downloading(start)
        do {
            let file = try await Downloader.shared.download(fetch) { written, total in
                let size = already + (total > 0 ? total : max(expected - already, 1))
                Task { @MainActor in Installs.shared.downloading(game.id, Double(already + written) / Double(size)) }
            }
            try await fileDownload(file, as: game.id, into: library)
            finish(game.id, .installed)
        } catch {
            finish(game.id, .failed(error))
        }
    }

    /// Games being filed from a finished download, so one file is never taken twice.
    private static var filing: Set<String> = []

    /// A download that finished with nobody waiting for it: iOS relaunched the
    /// app for it, or it finished in an earlier run and wasn't filed (see Downloader).
    static func takeArrived(_ file: URL, gameID: String, into library: Library) async {
        guard FileManager.default.fileExists(atPath: file.path), !filing.contains(gameID) else { return }
        begin(gameID)
        do {
            try await fileDownload(file, as: gameID, into: library)
            finish(gameID, .installed)
        } catch {
            finish(gameID, .failed(error))
        }
    }

    // MARK: The end of every install

    /// How an install ended, for `finish`.
    enum End {
        /// The game is in place.
        case installed
        /// It isn't: the reason is said (quietly for a transfer that was cancelled).
        case failed(Error)
        /// It isn't, and the caller has its own word for why (GOG had no file we can open).
        case quiet
    }

    /// A route has taken a game's install in hand (a download, a file that
    /// arrived, GOG's files or installer): until its `finish`, a stop winds it
    /// down rather than being over at once (Installs.stop).
    static func begin(_ gameID: String) { Installs.shared.begin(gameID) }

    /// The one end of every install, whichever route it came by: a download,
    /// takeArrived, GOG's files or installer, or a download that failed after a
    /// relaunch with nobody waiting (Downloader). In this order: the bar goes and
    /// the stop is forgotten; then one word.
    /// - Stopped, and not in: "Stopped. X wasn't installed."
    /// - In: the blip and "X is ready", even when the stop came after the game
    ///   was placed (it is in, so that's what's said).
    /// - Failed: the error blip and why. A cancelled transfer says nothing.
    /// Returns whether it ended as a stop (nothing placed).
    @discardableResult static func finish(_ gameID: String, _ end: End) -> Bool {
        let game = Catalog.game(gameID)
        let stopped = Installs.shared.end(gameID)
        forgetJob(gameID)               // ended, however: nothing carries it on at the next launch
        if case .installed = end {
            Sfx.play(.download)
            Toast.ready(gameID, title: game?.title ?? "Your game")
            return false
        }
        forgetExpected(gameID)          // the next copy of the game is from files again
        // What came down is kept for the next tap where that tap can carry on from it (no room,
        // GOG refusing, the connection); a stop, a damaged file, or a file that came whole and
        // didn't make the game (whose next try needs it fetched again) take it all (docs/DOWNLOADS.md).
        if stopped || !keepsDownload(end) { Downloader.clear(gameID) }
        if stopped {
            Toast.say("Stopped. \(game?.shortTitle ?? "The game") wasn't installed.")
            return true
        }
        guard case .failed(let error) = end else { return false }
        if (error as NSError).domain == NSURLErrorDomain, (error as NSError).code == NSURLErrorCancelled { return false }
        Sfx.play(.error)
        Toast.say(error.localizedDescription, good: false)
        return false
    }

    /// The one "the game didn't come out of it" rule, for every route that brings
    /// a game's files in for one game (a download's file, GOG's files): nil when
    /// the game was found, else the import's own error or "not the copy".
    static func absent(_ gameID: String, from found: [Game], error: InstallError?) -> InstallError? {
        guard !found.contains(where: { $0.id == gameID }) else { return nil }
        let notThis = InstallError.notTheCopy(Catalog.game(gameID)?.shortTitle ?? "the game")
        // Another game we don't play, where this one was meant to be: it isn't this game's copy.
        if let error, case .notYet = error { return notThis }
        return error ?? notThis
    }

    /// A downloaded archive, filed as its game and then removed (with its folder).
    private static func fileDownload(_ file: URL, as gameID: String, into library: Library) async throws {
        filing.insert(gameID)
        // A split Windows installer's .bin parts came down first, each in its own folder (GOGAccount).
        let partFolders = Downloader.partFolders(for: gameID)
        let parts = partFolders.flatMap { (try? FileManager.default.contentsOfDirectory(at: $0, includingPropertiesForKeys: nil)) ?? [] }
        var placed = false
        defer {
            filing.remove(gameID)
            // In: the file's own folder (Arrived/<game>), the parts and what's in Partial go. Not in: `finish` decides.
            if placed { Downloader.clear(gameID) }
        }
        Installs.shared.stage[gameID] = .unpacking(0)
        // The one import path, as a zip from the Files app: off the screen's
        // thread, free space checked, recognised by ScummVM's own detection.
        // Only while the install is still showing: nothing brings back a finished one.
        // The language asked of GOG, for an installer that holds several (a zip of them, a setup with a choice).
        let language = expecting(gameID)?.language.flatMap(GameLanguage.of) ?? .english
        let (found, error) = await take(file, consume: true, parts: parts, language: language, vote: false, into: library) { s in
            if Installs.shared.stage[gameID] != nil { Installs.shared.stage[gameID] = s }
        }
        if let absent = absent(gameID, from: found, error: error) { throw absent }
        placed = true
    }

    // MARK: Files the player picked

    /// "Import a zip": a zip, folder, installer or disc image chosen in the
    /// Files picker, or handed to the app by iOS. The original is left where it is.
    /// `parts`: what was picked with it (a Windows installer's .bin parts, a cue sheet's files).
    /// `stage` hears how it's going (unpacking, recognising), for a screen that shows it.
    @discardableResult
    static func importItem(at url: URL, parts: [URL] = [], into library: Library,
                           stage: @escaping @MainActor @Sendable (Installs.Stage) -> Void = { _ in }) async -> [Game] {
        let scoped = ([url] + parts).filter { $0.startAccessingSecurityScopedResource() }
        defer { for u in scoped { u.stopAccessingSecurityScopedResource() } }
        _ = takeAfterWord()
        // A .bin is a disc image or an installer's part: its bytes say which (unpack).
        if url.pathExtension.lowercased() == "dmg" { fail(.diskImage, into: library); return [] }
        let (found, error) = await take(url, consume: false, parts: parts, into: library, stage: stage)
        if found.isEmpty {
            fail(error ?? .notRecognised(url.lastPathComponent), into: library)
        } else if let error {
            Sfx.play(.error)
            Toast.say("Installed \(found.map(\.shortTitle).joined(separator: ", ")). \(error.localizedDescription)", good: false)
        } else if let word = takeAfterWord() {
            // In, with something the player should know: that is the word, not a plain "Installed".
            Sfx.play(.download)
            Toast.say(found.count == 1 ? word : "Installed \(found.count) games. \(word)", good: false, arrived: found.count == 1 ? found[0].id : nil)
        } else {
            Sfx.play(.download)
            Toast.say(found.count == 1 ? "Installed \(found[0].title)" : "Installed \(found.count) games", arrived: found.count == 1 ? found[0].id : nil)
        }
        return found
    }

    /// Opens one zip or folder, files every game inside it, and returns them.
    /// `consume` deletes a zip and moves a folder; otherwise the item is copied.
    /// The list screen's import: one item, copied or consumed, no toast.
    static func takeIn(_ item: URL, consume: Bool, parts: [URL] = [], into library: Library,
                       stage: @escaping @MainActor @Sendable (Installs.Stage) -> Void = { _ in }) async -> (games: [Game], error: InstallError?) {
        let scoped = item.startAccessingSecurityScopedResource()
        defer { if scoped { item.stopAccessingSecurityScopedResource() } }
        return await take(item, consume: consume, parts: parts, into: library, stage: stage)
    }

    /// A game's own files, picked one by one in Files: copied together into
    /// a folder of their own, then taken in as that folder. The originals stay.
    static func takeIn(files: [URL], into library: Library,
                       stage: @escaping @MainActor @Sendable (Installs.Stage) -> Void = { _ in }) async -> (games: [Game], error: InstallError?) {
        let fm = FileManager.default
        let folder = Paths.staging.appendingPathComponent("picked-" + UUID().uuidString)
        defer { try? fm.removeItem(at: folder) }
        do {
            try fm.createDirectory(at: folder, withIntermediateDirectories: true)
            for f in files { try fm.copyItem(at: f, to: folder.appendingPathComponent(f.lastPathComponent)) }
        } catch {
            return ([], .failed(files.first?.lastPathComponent ?? "the files"))
        }
        return await take(folder, consume: true, into: library, stage: stage)
    }

    /// Files picked together on a game's page: the one to open (a cue sheet
    /// before the image it names, a setup .exe before its parts), the rest with it.
    @discardableResult
    static func importPicked(_ urls: [URL], into library: Library) async -> [Game] {
        func ext(_ u: URL) -> String { u.pathExtension.lowercased() }
        guard let main = urls.first(where: { ext($0) == "cue" }) ?? urls.first(where: { ext($0) == "exe" })
                ?? urls.first(where: { ext($0) != "bin" && !DiscImage.sheets.contains(ext($0)) }) ?? urls.first else { return [] }
        return await importItem(at: main, parts: urls.filter { $0 != main }, into: library)
    }

    private static func fail(_ error: InstallError, into library: Library) {
        Sfx.play(.error)
        Toast.say(error.localizedDescription, good: false)
    }

    /// The unpacking and copying run away from the screen (a GOG installer is
    /// gigabytes); only the library update comes back to it.
    /// `stage` hears the unpacking's percentage as it climbs, then recognising
    /// once the files are out. Its news goes through the main queue, in order,
    /// so it all arrives before this returns and never out of turn.
    /// `vote`: a game we don't play, in what a player picked, is their vote for it (not in a download for one of ours).
    private static func take(_ item: URL, consume: Bool, parts: [URL] = [], language: GameLanguage = .english, vote: Bool = true, into library: Library,
                             stage: @escaping @MainActor @Sendable (Installs.Stage) -> Void = { _ in }) async -> (games: [Game], error: InstallError?) {
        // A big installer takes a while: ask iOS for time to finish if the player leaves the app (Grace).
        let grace = Grace("import")
        defer { grace.end() }
        let tell: @Sendable (Installs.Stage) -> Void = { s in DispatchQueue.main.async { MainActor.assumeIsolated { stage(s) } } }
        let result = await onItsOwnThread { unpack(item, consume: consume, parts: parts, language: language, tell: tell) }
        let games = result.ids.compactMap(Catalog.game)
        // A game we don't play yet, picked by a player who has it: that's their vote for it (Roadmap),
        // sent before it's said, so the words say whether it was counted.
        var error = result.error
        if vote, case .notYet(let game, _) = error { error = .notYet(game, counted: await Roadmap.shared.ask(game)) }
        for game in games { library.markInstalled(game, folder: game.folderName, origin: takeExpected(game.id)) }
        for game in games { warnIfFontsMissing(game) }
        for game in games where !game.addons.isEmpty { Task { await Addons.fetch(for: game) } }
        // Which copy each one is, as ScummVM sees it in place (Your version on its page).
        if !games.isEmpty { await library.identifyCopies() }
        // A disc image that brought no music for a game that plays it from the disc.
        if let music = result.music { for game in games { warnIfMusicMissing(game, music, in: library) } }
        // MT-32 files that came with it, offered for every game (an install that went all the way only).
        if !games.isEmpty, error == nil { MT32Harvest.shared.look() }
        return (games, error)
    }

    // MARK: Unpacking beside a game

    /// A game is being played (RootView): unpacking gives way to it, at
    /// utility priority, so the game never stutters; otherwise the player is
    /// waiting for it, user-initiated (14 Nov 2026: "keep going even
    /// while another game is played"). Downloads aren't touched: iOS runs them.
    nonisolated private static let givingWay = Atomic<Bool>(false)
    static func yield(_ playing: Bool) { givingWay.store(playing, ordering: .relaxed) }

    /// The unpacking thread's priority, set from `givingWay` each time it
    /// reports (every megabyte or so), so a game started mid-unpack slows it
    /// from then on and leaving the game speeds it up again.
    nonisolated private static func followPriority() {
        let want = givingWay.load(ordering: .relaxed) ? QOS_CLASS_UTILITY : QOS_CLASS_USER_INITIATED
        if qos_class_self() != want { pthread_set_qos_class_self_np(want, 0) }
    }

    /// Runs the unpacking on a thread of its own: Swift's shared pool's
    /// threads aren't ours to change the priority of, and an unpack is long.
    nonisolated private static func onItsOwnThread<T: Sendable>(_ work: @escaping @Sendable () -> T) async -> T {
        await withCheckedContinuation { c in
            let thread = Thread { followPriority(); c.resume(returning: work()) }
            thread.name = "unpack"
            thread.stackSize = 8 << 20      // the installer readers recurse; as roomy as the main thread
            thread.start()
        }
    }

    // MARK: Where a copy came from

    private static let expectedKey = "installOrigins"

    /// A download is starting for this game from the private collection or
    /// GOG: the copy that lands is recorded as coming from there (with the
    /// private collection's master version), even if it lands after a relaunch.
    static func expect(_ origin: InstallOrigin, for gameID: String) {
        var all = UserDefaults.standard.dictionary(forKey: expectedKey) as? [String: Data] ?? [:]
        all[gameID] = try? JSONEncoder().encode(origin)
        UserDefaults.standard.set(all, forKey: expectedKey)
    }

    /// Where a download under way comes from (nil: files you brought), without
    /// using it up: InstallBar's caption quotes that route's size.
    static func expecting(_ gameID: String) -> InstallOrigin? {
        (UserDefaults.standard.dictionary(forKey: expectedKey) as? [String: Data])?[gameID]
            .flatMap { try? JSONDecoder().decode(InstallOrigin.self, from: $0) }
    }

    /// The origin a download said to expect, used once; anything else came from files.
    private static func takeExpected(_ gameID: String) -> InstallOrigin {
        var all = UserDefaults.standard.dictionary(forKey: expectedKey) as? [String: Data] ?? [:]
        defer { all[gameID] = nil; UserDefaults.standard.set(all, forKey: expectedKey) }
        return all[gameID].flatMap { try? JSONDecoder().decode(InstallOrigin.self, from: $0) } ?? InstallOrigin(route: .files)
    }

    /// The download didn't come: the next copy of the game is from files again.
    static func forgetExpected(_ gameID: String) {
        var all = UserDefaults.standard.dictionary(forKey: expectedKey) as? [String: Data] ?? [:]
        all[gameID] = nil
        UserDefaults.standard.set(all, forKey: expectedKey)
    }

    /// The private collection's copy of a game, recorded as such with the
    /// master the server names now (Extras), through the one download path.
    static func downloadPrivate(_ game: Game, into library: Library) async {
        guard Installs.shared.stage[game.id] == nil else { return }      // already on its way
        let extras = Extras.shared
        expect(InstallOrigin(route: .privateCollection, master: extras.master(for: game)?.version), for: game.id)
        record(game.id, Job(route: .privateCollection))
        await download(game, fetch: hosted(game, extras.url(for: game), headers: extras.headers), into: library)
    }

    // MARK: Downloads carried on after the app ends (docs/DOWNLOADS.md)

    /// An install under way, from its route's start to its one end (`finish`):
    /// the route it came by and, from GOG, the language asked for. A launch
    /// carries on every one still here (`carryOn`), from what was kept.
    struct Job: Codable, Equatable {
        enum Route: String, Codable { case free, privateCollection, gog }
        let route: Route
        var language: String? = nil
    }
    private static let jobsKey = "downloadJobs"

    static var jobs: [String: Job] {
        (UserDefaults.standard.data(forKey: jobsKey)).flatMap { try? JSONDecoder().decode([String: Job].self, from: $0) } ?? [:]
    }
    static func record(_ gameID: String, _ job: Job) {
        var all = jobs
        all[gameID] = job
        UserDefaults.standard.set(try? JSONEncoder().encode(all), forKey: jobsKey)
    }
    static func forgetJob(_ gameID: String) {
        var all = jobs
        guard all.removeValue(forKey: gameID) != nil else { return }
        UserDefaults.standard.set(try? JSONEncoder().encode(all), forKey: jobsKey)
    }

    /// At launch, once the game list is here: every download the app ended
    /// in the middle of goes on by its own route, which finds what was kept.
    /// Not a copy being replaced (an upgrade, another language): that waits
    /// for the player's tap, which carries on from the same bytes (Upgrades
    /// deals with the saves around the install, which a launch can't).
    static func carryOn(into library: Library) {
        for (id, job) in jobs {
            // A game gone from the list (withdrawn, or held back as coming) can't be installed: its
            // job is forgotten, and what it kept goes with the 14-day sweep (Downloader.sweepAbandoned).
            guard let game = Catalog.game(id) else { forgetJob(id); continue }
            guard Installs.shared.stage[id] == nil else { continue }
            guard !library.isOnDevice(game) else { forgetJob(id); continue }
            NSLog("install: carrying on %@ (%@)", id, job.route.rawValue)
            switch job.route {
            case .free: Task { await download(game, into: library) }
            case .privateCollection: Task { await downloadPrivate(game, into: library) }
            case .gog:
                Task {
                    let gog = GOGAccount.shared
                    if let l = GameLanguage.of(job.language) { gog.choose(l, for: game) }
                    await gog.install(game, into: library)
                }
            }
        }
    }

    /// Whether an install's end leaves what came down for the next try: only
    /// where that try can carry on from it (no room, GOG refusing, the
    /// connection, a link that's gone). A stop, a damaged file, and a whole
    /// file that didn't make the game take it all.
    static func keepsDownload(_ end: End) -> Bool {
        guard case .failed(let error) = end else { return false }
        switch error {
        case InstallError.noSpace, InstallError.noRoom, InstallError.notHandedOver: return true
        case let s as Downloader.DownloadError: if case .status(let c) = s { return c != 404 }; return false
        default: return Downloader.passing(error)
        }
    }

    /// How much room unpacking a file of each kind takes, beyond the file, as a
    /// share of its size: a Mac installer unpacks through a temporary file (about
    /// three times its size); a Windows or Linux one streams straight out (about
    /// half again). The one rule, for an import (`shortfall`) and a download's room (Downloader).
    nonisolated static func unpackFactor(_ ext: String) -> Double {
        ext == "pkg" ? 3 : ext == "zip" ? 2.2 : ext == "exe" || ext == "sh" ? 1.6 : 1.1
    }

    /// The Longest Journey draws its text with fonts from its own Fonts folder;
    /// some installs leave that folder out, and ScummVM then falls back to a
    /// small plain font (we can't ship the originals: they're commercial).
    /// Said once, after the import (10 Nov 2026).
    private static func warnIfFontsMissing(_ game: Game) {
        guard game.engineID == "stark" else { return }
        let folder = Paths.game(for: game)
        let names = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        guard !names.contains(where: { $0.lowercased() == "fonts" }) else { return }
        Toast.say("\(game.shortTitle) came without its Fonts folder, so its text will look plain. Copy the Fonts folder from the game's CD or install folder and add it again.", good: false)
    }

    // MARK: Music on the disc

    /// The games that play their music from the disc's audio tracks, each
    /// with the copies that do (an edition's kind of `match`, against what
    /// ScummVM's detection says of the copy; empty: every copy). From the
    /// engines' own code (ScummVM 2026.4: every call to the audio CD manager
    /// in the engines we build) and the supported list, 29 Nov 2026:
    /// SCUMM's variants marked GF_AUDIOTRACKS (scumm/detection_tables.h; the
    /// Special Editions and GOG's Loom bring the music as files of their own
    /// and are other variants), Gob's CD releases (gob/sound/cdrom.cpp),
    /// King's Quest VI on CD (sci/sound/audio.cpp) and The 7th Guest
    /// (groovie/music.cpp). Discworld's and Simon the Sorcerer's `track`
    /// files are not a disc's: they are the ScummVM Music Enhancement
    /// Project's, numbered its own way, so a disc's tracks are never
    /// written for them. (Loom for the PC Engine plays tracks too, but its
    /// disc has no file system to read.)
    /// The matches are parts of ScummVM's description of the copy, as it
    /// names the real ones (each imported 29 Nov 2026): "(CD/DOS/English)",
    /// "(FM-TOWNS/English)", "(CD v1.02/DOS/English (US))".
    nonisolated static let cdAudio: [String: [String: String]] = [
        "monkey": ["description": "(cd/|fm-towns|sega"], "loom": ["description": "(vga/|fm-towns"],
        "indy3": ["description": "fm-towns"], "zak": ["description": "fm-towns"],
        "gob1": ["description": "(cd"], "gob2": ["description": "(cd"], "gob3": ["description": "(cd"], "lit": ["description": "(cd"],
        "kq6": ["description": "(cd"], "t7g": [:],
    ]

    /// Whether a folder already has a track ScummVM would play (DiscImage.isTrack), or Loom's CDDA.SOU.
    nonisolated static func hasTracks(_ folder: URL) -> Bool {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: folder.path))?.map { $0.lowercased() } ?? []
        return names.contains { $0 == "cdda.sou" || DiscImage.isTrack($0) }
    }

    /// What an import that worked still has to tell the player (a game in
    /// without its music). A toast holds one line and the last one said wins,
    /// so these wait here for whoever says how the import went (importItem,
    /// FolderCheck.add) to say them in place of a plain "Installed".
    private static var afterWords: [String] = []
    static func takeAfterWord() -> String? {
        defer { afterWords = [] }
        return afterWords.isEmpty ? nil : afterWords.joined(separator: " ")
    }

    /// A game that plays its music from the disc's audio tracks came from an
    /// image that gave none: said after the import, never a silent game
    /// without a word (29 Nov 2026).
    private static func warnIfMusicMissing(_ game: Game, _ music: DiscImage.Music, in library: Library) {
        guard music != .tracks, let match = cdAudio[game.id], let copy = library.copy(of: game), GameEdition.fits(match, copy),
              !hasTracks(Paths.game(for: game)) else { return }
        afterWords.append(music == .needsCue
                  ? "\(game.shortTitle) is in, but it has no music. That lives on the disc's audio tracks, and PointyClicky needs the .cue file to find them. Pick the image and its .cue together."
                  : "\(game.shortTitle) is in, but it has no music. That lives on the disc's audio tracks, and this image doesn't hold them. Copy the disc as a .bin with its .cue and add those.")
    }

    /// Opens one zip, installer or folder and files every game inside it.
    /// A game is only filed once its required files are all there. On any
    /// failure nothing is lost: a consumed folder goes back where it was, an
    /// installed copy being replaced stays until the new one is in place.
    /// `tell` hears the unpacking's percentage, a few times a second at most
    /// (the readers report every megabyte, far more often than anyone reads),
    /// then recognising.
    /// `music`: for a disc image, what it gave of the disc's audio tracks.
    nonisolated private static func unpack(_ item: URL, consume: Bool, parts: [URL] = [], language: GameLanguage = .english, tell: (Installs.Stage) -> Void) -> (ids: [String], error: InstallError?, music: DiscImage.Music?) {
        let fm = FileManager.default
        let staging = Paths.staging.appendingPathComponent(UUID().uuidString)
        // A disc's audio tracks, out of the image and not yet any game's.
        let tracks = Paths.staging.appendingPathComponent(UUID().uuidString)
        let ext = item.pathExtension.lowercased()
        // A disc image by its name; its bytes decide when it is opened (a .bin is also an installer's part).
        let isImage = DiscImage.named.contains(ext)
        let isArchive = ["zip", "pkg", "exe", "sh"].contains(ext) || isImage      // consumed by deleting, never moved
        // A Windows installer's .bin parts: chosen with it, or beside it. A cue sheet's files: chosen with it (DiscImage looks beside it).
        let parts = ext == "exe" ? parts + Downloads.parts(of: item).filter { p in !parts.contains { $0.lastPathComponent == p.lastPathComponent } } : isImage ? parts : []
        let name = item.lastPathComponent
        var moved = false, ids: [String] = [], music: DiscImage.Music?
        defer {
            // A folder moved in and not used goes back where it was.
            if moved, ids.isEmpty, !fm.fileExists(atPath: item.path) { try? fm.moveItem(at: staging, to: item) }
            try? fm.removeItem(at: staging)
            try? fm.removeItem(at: tracks)
        }
        if let short = shortfall(for: item, ext: ext, parts: parts, moving: consume && !isArchive) { return ([], .noSpace(short), nil) }
        var shown = 0, last = DispatchTime.now().uptimeNanoseconds
        func progress(_ f: Double) {
            followPriority()
            let pct = Int(min(1, max(0, f)) * 100), now = DispatchTime.now().uptimeNanoseconds
            guard pct > shown, now - last >= 250_000_000 else { return }
            shown = pct; last = now
            tell(.unpacking(f))
        }
        tell(.unpacking(0))
        do {
            try fm.createDirectory(at: Paths.staging, withIntermediateDirectories: true)
            if ext == "zip" || ext == "sh" {                                           // a zip, or GOG's Linux download
                let zip = try ZipArchive(url: item)
                let names = ext == "zip" ? zip.entries.filter { !$0.isDirectory && !$0.isLink }.map(\.name) : []
                if let inner = installerChoice(names, language: language) {
                    try openInstaller(inner, in: zip, to: staging, language: language, progress: progress)
                } else if let inner = DiscImage.choice(names), let gave = try openImage(inner, in: zip, to: staging, tracks: tracks, progress: progress) {
                    music = gave
                } else {
                    try zip.extract(to: staging, progress: progress)
                }
            }
            else if ["pkg", "exe"].contains(ext) { try openInstaller(item, parts: parts, to: staging, language: language, progress: progress) }   // GOG's Mac or Windows download
            else if isImage {                                                           // a disc image, read where it is
                let discs = DiscImage.discs([item] + parts)
                if discs.count > 1 {                                                    // a game on several discs, picked together
                    music = try openDiscs(discs, to: staging, tracks: tracks, progress: progress)
                } else {
                    let disc = try DiscImage(url: item, parts: parts)
                    try disc.extract(to: staging, audio: tracks, progress: progress)
                    music = disc.music
                }
            }
            else if consume { try fm.moveItem(at: item, to: staging); moved = true }
            else { try fm.copyItem(at: item, to: staging) }
        } catch {
            return ([], explain(error, name), nil)
        }
        followPriority()
        // What came read-only is made ours before anything moves it (unlock).
        unlock(staging)
        tell(.recognising)
        var problem: InstallError?
        let found = identify(in: staging)
        // One game, from a disc or a copy of one: its files kept in other folders come into its own.
        if found.hits.count == 1 { gather(found.hits[0].game, into: found.hits[0].folder, from: staging) }
        for hit in found.hits {
            // Stopped by the player while it unpacked: nothing is placed (Installs.stop).
            if Installs.isStopped(hit.game.id) { continue }
            if let gone = missing(for: hit.game, in: hit.folder) { problem = .missingFiles(gone); continue }
            if let discs = onDiscs[hit.game.id], missingDisc(for: hit.game, in: hit.folder) != nil { problem = .otherDiscs(hit.game.shortTitle, discs.count); continue }
            do {
                // The disc's audio tracks go in with a game that plays them, and with no other.
                if cdAudio[hit.game.id] != nil, !hasTracks(hit.folder) {
                    for track in (try? fm.contentsOfDirectory(at: tracks, includingPropertiesForKeys: nil)) ?? [] {
                        try fm.copyItem(at: track, to: hit.folder.appendingPathComponent(track.lastPathComponent))
                    }
                }
                try place(hit.folder, as: hit.game); ids.append(hit.game.id)
            }
            catch { problem = explain(error, hit.game.shortTitle) }
        }
        // Nothing of ours, but ScummVM knows the game: which one, and that we don't play it yet.
        if ids.isEmpty, problem == nil, let other = found.notOurs.lazy.compactMap(AskList.asking).first { problem = .notYet(other, counted: false) }   // take() casts the vote
        if consume, isArchive, !ids.isEmpty {
            try? fm.removeItem(at: item)
            for part in parts where part.deletingLastPathComponent() == item.deletingLastPathComponent() { try? fm.removeItem(at: part) }
        }
        return (ids, problem, music)
    }

    /// A Mac (.pkg), Windows (.exe with any .bin parts) or Linux (.sh) installer, unpacked into `staging`.
    /// `progress`: how much is written out, 0…1.
    nonisolated private static func openInstaller(_ url: URL, parts: [URL] = [], to staging: URL, language: GameLanguage = .english, progress: (Double) -> Void) throws {
        switch url.pathExtension.lowercased() {
        case "pkg": try PkgArchive(url: url).extract(to: staging, progress: progress)
        case "exe":
            var setup = try InnoSetup(url: url)
            setup.extraParts = parts
            setup.language = language
            try setup.extract(to: staging, progress: progress)
        default: try ZipArchive(url: url).extract(to: staging, progress: progress)
        }
    }

    /// GOG's legacy goodies are a zip around installers (Simon the Sorcerer's
    /// "Legacy version": a Mac .pkg per language, each with an .xml beside it,
    /// or one Windows setup .exe). Of a zip's entries, the installer to open,
    /// where there are several the one in `language` (English when there is none
    /// in it), then an .exe's .bin parts; nil when the
    /// zip holds anything else (a game's own files, which may include programs).
    nonisolated static func installerChoice(_ names: [String], language: GameLanguage = .english) -> [String]? {
        func ext(_ n: String) -> String { (n as NSString).pathExtension.lowercased() }
        func base(_ n: String) -> String { (n as NSString).lastPathComponent.lowercased() }
        let files = names.filter { !$0.hasPrefix("__MACOSX") && !base($0).hasPrefix(".") && ext($0) != "xml" }
        guard !files.isEmpty, files.allSatisfy({ ["pkg", "exe", "sh", "bin"].contains(ext($0)) }) else { return nil }
        let mains = files.filter { ext($0) != "bin" }
        guard let main = mains.first(where: language.named) ?? mains.first(where: GameLanguage.english.named) ?? mains.sorted().first else { return nil }
        guard ext(main) == "exe" else { return [main] }
        return [main] + files.filter { Downloads.isPart(base($0), of: base(main)) }.sorted()
    }

    /// The chosen installer (and parts) out of the zip into a folder of their
    /// own, opened into `staging`, then gone: the other languages never leave the zip.
    /// `progress`, 0…1: taking the installer out of the zip is the first
    /// third (by bytes; it's mostly a copy), opening it the rest.
    nonisolated private static func openInstaller(_ names: [String], in zip: ZipArchive, to staging: URL, language: GameLanguage = .english, progress: (Double) -> Void) throws {
        let holder = Paths.staging.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: holder) }
        let entries = names.compactMap { name in zip.entries.first { $0.name == name } }
        let total = Double(max(1, entries.reduce(0) { $0 + $1.uncompressedSize }))
        var done = 0
        var files: [URL] = []
        for entry in entries {
            let file = holder.appendingPathComponent((entry.name as NSString).lastPathComponent)
            try zip.extract(entry, to: file) { progress((Double(done) + $0 * Double(entry.uncompressedSize)) / total / 3) }
            done += entry.uncompressedSize
            files.append(file)
        }
        guard let main = files.first else { throw ZipArchive.ZipError.corrupt }
        try openInstaller(main, parts: Array(files.dropFirst()), to: staging, language: language) { progress(1.0 / 3 + 2.0 / 3 * $0) }
    }

    /// Several discs picked together (DiscImage.discs), each read into a folder of its own, then
    /// made one game's folder in `staging` (DiscImage.merge). Every disc is opened before any is
    /// written, so one that is missing or damaged fails first. A game on several discs plays its
    /// music from the first: that disc's audio tracks go to `tracks`, the others' are dropped.
    nonisolated private static func openDiscs(_ discs: [(image: URL, parts: [URL])], to staging: URL, tracks: URL, progress: (Double) -> Void) throws -> DiscImage.Music {
        let opened = try discs.map { try DiscImage(url: $0.image, parts: $0.parts) }
        let holder = Paths.staging.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: holder) }
        let total = Double(max(1, opened.reduce(Int64(0)) { $0 + $1.bytes }))
        var done: Int64 = 0, folders: [URL] = []
        for (i, disc) in opened.enumerated() {
            let folder = holder.appendingPathComponent("disc\(i + 1)")
            try disc.extract(to: folder, audio: i == 0 ? tracks : holder.appendingPathComponent("audio\(i + 1)")) {
                progress((Double(done) + $0 * Double(disc.bytes)) / total)
            }
            done += disc.bytes
            folders.append(folder)
        }
        try DiscImage.merge(folders, into: staging)
        return opened[0].music
    }

    /// A disc image out of a zip into a folder of its own, read into `staging`
    /// (its audio tracks into `tracks`), then gone. Nil when what the zip held
    /// wasn't a disc image after all (a lone .bin of some other kind): nothing
    /// was written, and the zip is opened as any other.
    /// `progress`, 0…1: taking the image out of the zip is the first half, reading it the rest.
    nonisolated private static func openImage(_ names: [String], in zip: ZipArchive, to staging: URL, tracks: URL, progress: (Double) -> Void) throws -> DiscImage.Music? {
        let holder = Paths.staging.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: holder) }
        let entries = names.compactMap { name in zip.entries.first { $0.name == name } }
        let bytes = entries.reduce(0) { $0 + $1.uncompressedSize }
        // The image out of the zip, then its files out of the image: both are on the phone for a moment.
        if let no = noRoom(for: Int64(bytes) * 2) { throw NoRoom(short: no.need - no.free) }
        let total = Double(max(1, bytes))
        var done = 0
        var files: [URL] = []
        for entry in entries {
            let file = holder.appendingPathComponent((entry.name as NSString).lastPathComponent)
            try zip.extract(entry, to: file) { progress((Double(done) + $0 * Double(entry.uncompressedSize)) / total / 2) }
            done += entry.uncompressedSize
            files.append(file)
        }
        guard let main = files.first else { return nil }
        do {
            let disc = try DiscImage(url: main, parts: Array(files.dropFirst()))
            try disc.extract(to: staging, audio: tracks) { progress(0.5 + $0 / 2) }
            return disc.music
        } catch DiscImage.DiscError.notADisc {
            return nil
        }
    }

    /// An import that found, part-way, that it won't fit.
    private struct NoRoom: Error { let short: Int64 }

    /// What went wrong, in the player's words.
    nonisolated private static func explain(_ error: Error, _ name: String) -> InstallError {
        switch error {
        case let no as NoRoom: return .noSpace(no.short)
        case is NotPlayable: return .notPlayable(name)
        case let need as CantStart: return .cantStart(name, need.file)
        case DiscImage.DiscError.damaged: return .damagedImage(name)
        case DiscImage.DiscError.unread: return .unreadImage(name)
        case DiscImage.DiscError.missingFile(let file): return .discPart(file)
        // A .bin that isn't a disc image is what it always was here: an installer's part on its own.
        case DiscImage.DiscError.notADisc: return name.lowercased().hasSuffix(".bin") ? .partOnly(name) : .unreadImage(name)
        case PkgArchive.PkgError.incomplete, ZipArchive.ZipError.incomplete, InnoSetup.InnoError.incomplete: return .incomplete(name)
        case InnoSetup.InnoError.missingPart(let part): return .missingPart(part)
        case InnoSetup.InnoError.notInno: return .notInstaller(name)
        case ZipArchive.ZipError.notAZip where name.lowercased().hasSuffix(".sh"): return .notInstaller(name)
        case ZipArchive.ZipError.zip64: return .tooBig(name)
        case is PkgArchive.PkgError, is ZipArchive.ZipError, is Cpio.CpioError, is InnoSetup.InnoError: return .cantOpen(name)
        default:
            let ns = error as NSError
            if ns.code == NSFileWriteOutOfSpaceError || (ns.domain == NSPOSIXErrorDomain && ns.code == Int(ENOSPC))
                || (ns.userInfo[NSUnderlyingErrorKey] as? NSError)?.code == Int(ENOSPC) { return .noSpace(0) }
            return .failed(name)
        }
    }

    /// How many more bytes an import needs than the device has free, if any (`unpackFactor`).
    nonisolated private static func shortfall(for item: URL, ext: String, parts: [URL], moving: Bool) -> Int64? {
        let size = byteSize(of: item) + parts.reduce(Int64(0)) { $0 + byteSize(of: $1) }
        let factor: Double = moving ? 0.05 : unpackFactor(ext)
        return noRoom(for: Int64(Double(size) * factor)).map { $0.need - $0.free }
    }

    /// What every install keeps spare beyond its own bytes (an import, a GOG
    /// fetch, the tick-lists' check).
    nonisolated static let headroom: Int64 = 50 << 20

    /// The phone's free space for games, if it says (the one place it's read).
    nonisolated static func freeSpace() -> Int64? {
        guard let free = try? Paths.staging.deletingLastPathComponent()
                .resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
                .volumeAvailableCapacityForImportantUsage, free > 0 else { return nil }
        return free
    }

    /// The one "will it fit?": what these bytes need, with the headroom, and
    /// what's free, when they won't fit. Nil when they fit or the phone
    /// doesn't say. An import (`shortfall`), a GOG fetch (GOGContent) and the
    /// tick-lists all ask it.
    nonisolated static func noRoom(for bytes: Int64) -> (need: Int64, free: Int64)? {
        guard let free = freeSpace() else { return nil }
        let need = bytes + headroom
        return need > free ? (need, free) : nil
    }

    nonisolated private static func byteSize(of url: URL) -> Int64 {
        let keys: Set<URLResourceKey> = [.fileSizeKey, .isDirectoryKey]
        guard let v = try? url.resourceValues(forKeys: keys) else { return 0 }
        if v.isDirectory != true { return Int64(v.fileSize ?? 0) }
        guard let e = FileManager.default.enumerator(at: url, includingPropertiesForKeys: Array(keys)) else { return 0 }
        return e.reduce(Int64(0)) { sum, u in sum + Int64(((u as? URL).flatMap { try? $0.resourceValues(forKeys: [.fileSizeKey]) }?.fileSize) ?? 0) }
    }

    /// Files a game can't start without, beyond the one that recognised it.
    /// `a|b` means either. From ScummVM's own detection tables.
    nonisolated static let required: [String: [String]] = [
        "sky": ["sky.dsk", "sky.dnr"], "queen": ["queen.1|queen.1c"], "drascula": ["packet.001"],
        "lure": ["disk2.vga", "disk3.vga", "disk4.vga"],
        // (Discworld for the PlayStation: index.dat where the PC has index, or the one archive its German and Japanese discs keep everything in.)
        "dreamweb": ["dreamweb.r00"], "dw": ["dw.scn|dw.gra|index.dat|discwld.lfd"], "dw2": ["dw2.scn"],
        "sword1": ["swordres.rif", "scripts.clu|scripts.clm", "text.clu|text.clm"], "sword2": ["general.clu"],
        // (The Curse of Monkey Island: the first line spoken opens the font and the voices (nut_renderer.cpp,
        // dimuse_bndmgr.cpp); a copy without them played its opening and stopped there. The demos' voices are voice.bun.)
        "comi": ["font1.nut", "voxdisk1.bun|voice.bun"],
    ]

    /// Games that come on several discs, with a file each disc brings once they are one folder
    /// (DiscImage.merge names it with the disc's number; `a|b` means either, by language). From
    /// ScummVM's detection tables: Discworld II's CD copies need english1.smp, its engine asks
    /// for the second disc's english2.smp when the story moves there. Without one, the game would
    /// stop at the disc change, so it isn't filed: the player is asked for every disc together.
    nonisolated static let onDiscs: [String: [String]] = [
        "dw2": ["english1.smp|us1.smp|french1.smp|german1.smp|japanese1.smp", "english2.smp|us2.smp|french2.smp|german2.smp|japanese2.smp"],
    ]

    /// The first disc (from 1) whose file is absent or empty, for a game in `onDiscs`.
    nonisolated static func missingDisc(for game: Game, in folder: URL) -> Int? {
        guard let discs = onDiscs[game.id] else { return nil }
        let sizes = fileSizes(in: folder)
        return discs.firstIndex { lacks($0, sizes) }.map { $0 + 1 }
    }

    /// Files an engine opens as the game starts, beyond what its detection checks, for the copies
    /// that open them (an edition's kind of `match`, against what detection says of the copy):
    /// without one, detection says yes and the start fails ("This game won't start"). `a|b` means
    /// either, found anywhere in the game's folder. From the engines' own code (ScummVM 2026.4):
    /// Discworld on DOS plays its music through Miles AdLib and stops with "timbre file not found"
    /// without one of its timbre files (tinsel/music.cpp); its CD keeps them in DRIVERS\, beside
    /// the game's DISCWLD\ (a player's ISO, 12 Dec 2026). The Mac, PlayStation and Saturn copies
    /// have none and need none.
    nonisolated static let startNeeds: [String: [(match: [String: String], files: String)]] = [
        "dw": [(["platform": "pc"], "sample.ad|sample.opl|fat.opl|midpak.ad")],
    ]

    /// The first start need (`startNeeds`) of a recognised copy that's absent or empty, if any.
    nonisolated static func startNeed(for game: Game, copies: [DetectedCopy], in folder: URL) -> String? {
        let needs = (startNeeds[game.id] ?? []).filter { need in copies.contains { GameEdition.fits(need.match, $0) } }
        guard !needs.isEmpty else { return nil }
        let sizes = fileSizes(in: folder)
        return needs.first { lacks($0.files, sizes) }
            .map { $0.files.split(separator: "|").first.map { String($0).uppercased() } ?? $0.files }
    }

    /// A disc keeps a game's files in more than one folder: Discworld's CD has its game in
    /// DISCWLD\ and the timbres its music needs in DRIVERS\ beside it, and a player's ISO of it
    /// came in without them (12 Dec 2026). The game's folder is the one its identifying file is
    /// in (`identify`), so for an import that holds one game, every file elsewhere in it that the
    /// game plays (its `keep` list, as Trim reads it) and that the folder hasn't got, under any
    /// name or folder, is moved in: where the folders part, as it sat beside the game's folder
    /// (DRIVERS\FAT.OPL as drivers/fat.opl), or as near the top as the list allows (SAMPLE.AD).
    /// Nothing in the game's folder is replaced, junk stays out, and a game without a keep list
    /// takes nothing. Trim and the start's check (`place`) then see the game whole.
    nonisolated static func gather(_ game: Game, into folder: URL, from root: URL) {
        guard !game.keep.isEmpty else { return }
        let fm = FileManager.default
        let base = folder.standardizedFileURL.path + "/", top = root.standardizedFileURL.path + "/"
        guard base != top, base.hasPrefix(top) else { return }
        var have = Set(fileSizes(in: folder).keys)
        // The folders from the top down to the game's: a file beside any of them is placed from where they part.
        let chain = String(base.dropFirst(top.count)).split(separator: "/").map(String.init)
        guard let e = fm.enumerator(at: root, includingPropertiesForKeys: [.isDirectoryKey]) else { return }
        var moves: [(from: URL, to: String)] = []
        for case let url as URL in e {
            let path = url.standardizedFileURL.path
            if path.hasPrefix(base) || path + "/" == base { e.skipDescendants(); continue }
            guard (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) != true else { continue }
            let rel = String(path.dropFirst(top.count))
            let name = url.lastPathComponent.lowercased()
            guard !have.contains(name), !Trim.isJunk(rel) else { continue }
            // Where the file's folders leave the game's: the rest is its place beside the game.
            let parts = rel.split(separator: "/").map(String.init)
            var shared = 0
            while shared < parts.count - 1, shared < chain.count, parts[shared].lowercased() == chain[shared].lowercased() { shared += 1 }
            let beside = Array(parts[shared...])
            // The longest tail of that the keep list names.
            guard let place = beside.indices.lazy.map({ beside[$0...].joined(separator: "/") })
                    .first(where: { tail in game.keep.contains { Trim.matches(tail, $0) } }) else { continue }
            have.insert(name)
            moves.append((url, place))
        }
        for move in moves {
            let to = folder.appendingPathComponent(move.to)
            guard !fm.fileExists(atPath: to.path) else { continue }
            try? fm.createDirectory(at: to.deletingLastPathComponent(), withIntermediateDirectories: true)
            if (try? fm.moveItem(at: move.from, to: to)) != nil { NSLog("install: %@ gathered %@", game.id, move.to) }
        }
    }

    /// The first required file that's absent or empty, if any. SCUMM games
    /// come as pairs: monkey.000 needs monkey.001, ft.la0 needs ft.la1.
    nonisolated static func missing(for game: Game, in folder: URL) -> String? {
        let sizes = fileSizes(in: folder)
        var needs = required[game.id] ?? []
        for sig in game.signatureFiles where sizes[sig] != nil {
            if sig.hasSuffix(".000") { needs.append(String(sig.dropLast(3)) + "001") }
            if sig.hasSuffix(".la0") { needs.append(String(sig.dropLast(1)) + "1") }
        }
        return needs.first { lacks($0, sizes) }
            .map { $0.replacingOccurrences(of: "|", with: " or ") }
    }

    /// Whether none of a need's names (`a|b`) is there with something in it.
    nonisolated private static func lacks(_ need: String, _ sizes: [String: Int]) -> Bool {
        !need.split(separator: "|").contains { (sizes[String($0)] ?? 0) > 0 }
    }

    /// Every file under a folder, by its name in lower case, with its size (`missing`, `missingDisc`, `startNeed`).
    nonisolated private static func fileSizes(in folder: URL) -> [String: Int] {
        var sizes: [String: Int] = [:]
        if let e = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: [.fileSizeKey]) {
            for case let url as URL in e { sizes[url.lastPathComponent.lowercased()] = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0 }
        }
        return sizes
    }

    /// Every game inside an unpacked import: file names first (fast, and how
    /// most games are told apart), then ScummVM's own detection, which reads
    /// the files themselves. Detection is what tells one Sierra or Coktel game
    /// from another (they share file names like resource.map and intro.stk),
    /// so where it recognises a folder, it wins. `notOurs`: the games detection
    /// found that aren't on the list (ScummVM's ids), for saying so.
    nonisolated static func identify(in folder: URL) -> (hits: [(game: Game, folder: URL)], notOurs: [String]) {
        var hits = locate(in: folder)
        let dirs = candidateFolders(in: folder)
        var detected: [(id: String, folder: URL)] = []
        for (dir, copies) in zip(dirs, ScummVMDetection.detect(dirs)) {
            for copy in copies where !detected.contains(where: { $0.id == copy.game }) { detected.append((copy.game, dir)) }
        }
        // A name match in a folder ScummVM says holds a different game (or inside one: Toonstruck's
        // MISC/ONETIME.PAK, Kyrandia 3's signature) was a shared file name.
        hits.removeAll { hit in
            let path = hit.folder.standardizedFileURL.path + "/"
            return detected.contains { $0.id != hit.game.id && path.hasPrefix($0.folder.standardizedFileURL.path + "/") }
                && !detected.contains { $0.id == hit.game.id }
        }
        // Where both agree, ScummVM's folder is the game's root: it knows a game whose
        // data sits beside its identifying file's folder (Tony Tough: Roasted/ with Music/ and Voices/ beside it).
        hits = hits.map { hit in
            guard let d = detected.first(where: { $0.id == hit.game.id }),
                  hit.folder.standardizedFileURL.path.hasPrefix(d.folder.standardizedFileURL.path) else { return hit }
            return (hit.game, d.folder)
        }
        var notOurs: [String] = []
        for d in detected where !hits.contains(where: { $0.game.id == d.id }) {
            if let game = Catalog.game(d.id) { hits.append((game, d.folder)) } else { notOurs.append(d.id) }
        }
        return (hits, notOurs)
    }

    /// The folder and every folder under it, shallowest first, a few levels
    /// deep (a game's root is rarely further down than an installer's app/ or Data/).
    nonisolated private static func candidateFolders(in root: URL, depth: Int = 4) -> [URL] {
        var out = [root], level = [root]
        for _ in 0..<depth {
            level = level.flatMap { dir in
                ((try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.isDirectoryKey])) ?? [])
                    .filter { (try? $0.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true }
            }
            out += level
            if out.count > 80 { break }
        }
        return Array(out.prefix(80))
    }

    /// Every game inside a folder, however deep: the folder holding a game's
    /// signature file is that game's Game/ folder.
    nonisolated static func locate(in folder: URL) -> [(game: Game, folder: URL)] {
        guard let e = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: [.isDirectoryKey]) else { return [] }
        var hits: [(Game, URL)] = []
        var seen: Set<String> = []
        for case let url as URL in e {
            let name = url.lastPathComponent.lowercased()
            for game in Catalog.all where !seen.contains(game.id) && game.signed(by: [name]) {
                seen.insert(game.id)
                var folder = url.deletingLastPathComponent()
                // Already laid out the way the game expects (clusters/swordres.rif): the game is the folder above.
                if game.layout.contains(where: { $0.into.lowercased() == folder.lastPathComponent.lowercased() }) {
                    folder = folder.deletingLastPathComponent()
                }
                hits.append((game, folder))
            }
        }
        return hits.map { (game: $0.0, folder: $0.1) }
    }

    /// Moves a found Game folder into place, replacing any Game files already
    /// there and leaving Saves/ and Journal/ alone.
    /// A copy already there is set aside first and only deleted once the new
    /// one is in, so a failed re-import never leaves the game half gone.
    /// The copy, laid out and trimmed, must be one ScummVM's detection recognises as the game
    /// (a start with any other opens no game), with every file its engine opens as it starts
    /// (`startNeeds`): the one test of "it can start", so "ready" is never said of a copy that
    /// can't. One that fails is taken out again, the copy before it back, and `NotPlayable`
    /// (or `CantStart`, naming the file) thrown.
    /// The one exception: `Library.rescan` adopts a folder put in through Files by its signature
    /// and `missing` alone, without detection or `startNeeds`, so such a copy can be listed and then
    /// not start (held.md, "rescan asks place's question").
    nonisolated private static func place(_ folder: URL, as game: Game) throws {
        let fm = FileManager.default
        let dest = Paths.game(for: game)
        try fm.createDirectory(at: Paths.root(for: game), withIntermediateDirectories: true)
        let old = Paths.root(for: game).appendingPathComponent("Game.old")
        try? fm.removeItem(at: old)
        let replacing = fm.fileExists(atPath: dest.path)
        if replacing { try fm.moveItem(at: dest, to: old) }
        do { try fm.moveItem(at: folder, to: dest) }
        catch {
            if replacing { try? fm.moveItem(at: old, to: dest) }
            throw error
        }
        arrange(dest, for: game)
        // Only what the game plays stays on the phone, however it came (Trim).
        Trim.trim(dest, for: game)
        let copies = ScummVMDetection.copies(of: game.id, in: dest)
        let failure: Error? = copies?.isEmpty == true ? NotPlayable()
            : copies.flatMap { startNeed(for: game, copies: $0, in: dest) }.map { CantStart(file: $0) }
        if let failure {
            NSLog("install: %@ can't start from its folder as placed (%@); not filed", game.id, String(describing: failure))
            forceRemove(dest)
            if replacing { try? fm.moveItem(at: old, to: dest) }
            // A first copy that never went in leaves no empty folder behind (never one with saves in it).
            else if (try? fm.contentsOfDirectory(atPath: Paths.root(for: game).path))?.isEmpty == true { try? fm.removeItem(at: Paths.root(for: game)) }
            throw failure
        }
        try? fm.removeItem(at: old)
        Trim.noteTrimmed(game)
    }

    /// A copy ScummVM's detection doesn't recognise once it is in place (place).
    private struct NotPlayable: Error {}
    /// A copy detection recognises, without a file its engine opens as it starts (place, `startNeeds`).
    private struct CantStart: Error { let file: String }

    /// Unpacking left over from an import the app didn't finish (it was
    /// closed mid-way): cleared at launch. A copy set aside to be replaced
    /// (place) goes back if iOS ended the app before the new one was in, so
    /// a game is never left half gone; the download it came from is still in
    /// Arrived and goes in again from the start (Downloader.start).
    nonisolated static func sweepStaging() {
        let fm = FileManager.default
        forceRemove(Paths.staging)
        for root in (try? fm.contentsOfDirectory(at: Paths.games, includingPropertiesForKeys: nil)) ?? [] {
            let old = root.appendingPathComponent("Game.old"), game = root.appendingPathComponent(Paths.gameFolder)
            guard fm.fileExists(atPath: old.path) else { continue }
            if fm.fileExists(atPath: game.path) { try? fm.removeItem(at: old) } else { try? fm.moveItem(at: old, to: game) }
        }
    }

    /// Removes a folder of unpacking, read-only parts and all (a GOG
    /// installer's files can come out read-only, and removeItem leaves those).
    /// Only for staging: never for the player's files.
    nonisolated static func forceRemove(_ url: URL) {
        let fm = FileManager.default
        guard fm.fileExists(atPath: url.path) else { return }
        if (try? fm.removeItem(at: url)) != nil { return }
        unlock(url)
        try? fm.removeItem(at: url)
    }

    /// Everything in a folder made the app's own to change (owner read, write and open): files
    /// that came read-only (a copy off a disc, a locked folder) can't be moved into the game's
    /// place, arranged, trimmed or removed otherwise. A read-only folder can't even move to
    /// another parent: King's Quest VII's folder never went in (1.6.9's proof).
    nonisolated static func unlock(_ url: URL) {
        let fm = FileManager.default
        try? fm.setAttributes([.posixPermissions: 0o755], ofItemAtPath: url.path)
        if let all = fm.enumerator(at: url, includingPropertiesForKeys: nil) {
            for case let sub as URL in all { try? fm.setAttributes([.posixPermissions: 0o755], ofItemAtPath: sub.path) }
        }
    }

    /// Moves files into the folders the game expects (the game's layout rules).
    nonisolated static func arrange(_ dest: URL, for game: Game) {
        let fm = FileManager.default
        for rule in game.layout {
            let target = dest.appendingPathComponent(rule.into)
            guard let e = fm.enumerator(at: dest, includingPropertiesForKeys: [.isDirectoryKey]) else { continue }
            for case let url as URL in e {
                let rel = url.path.replacingOccurrences(of: dest.path + "/", with: "")
                guard (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) != true,
                      !rel.lowercased().hasPrefix(rule.into.lowercased() + "/"),
                      rule.match.contains(where: { NSPredicate(format: "SELF LIKE[c] %@", $0).evaluate(with: rel) }) else { continue }
                try? fm.createDirectory(at: target, withIntermediateDirectories: true)
                try? fm.moveItem(at: url, to: target.appendingPathComponent(url.lastPathComponent))
            }
        }
    }

    /// What an installed copy brings: the badges on the detail page, and the
    /// promise that whatever is there gets used. Voice and CD music are read
    /// from its files (`fileFeatures`, a walk of the whole folder, so Library
    /// keeps the answer: Library.features); MT-32 when it plays for this game
    /// (MT32.status: Setup's pair or the game's own).
    enum Feature: String, CaseIterable { case voice = "Voice", cdMusic = "CD music", mt32 = "MT-32" }
    nonisolated static func fileFeatures(of game: Game) -> [Feature] {
        let names = Set(allFiles(in: Paths.game(for: game)).map { $0.lowercased() })
        var out: [Feature] = []
        let voice = ["monster.sof", "monster.sou", "monster.so3", "monster.sog", "monster.soa", "simon2.fla", "simon.fla", "simon2.voc", "simon.voc", "simon2.wav", "simon.wav", "english.smp", "english1.smp", "digvoice.bun",
                     "speech.xwb",                            // the Monkey Island Special Editions' speech (audio/, beside the pack: the pack alone has none)
                     "tenta.cle",                             // Day of the Tentacle Remastered: the talkie inside
                     "voxdisk1.bun", "voxdisk2.bun",          // The Curse of Monkey Island
                     "speech.clu", "speech1.clu", "speech2.clu"]   // Broken Sword 1 and 2
        if voice.contains(where: names.contains) || names.contains(where: { $0.hasSuffix(".smp") }) { out.append(.voice) }
        // CD tracks, The Dig's music file, or the Monkey Island Special Editions' original score.
        if names.contains(where: DiscImage.isTrack) || names.contains("digmusic.bun") || names.contains("musicoriginal.xwb") { out.append(.cdMusic) }
        return out
    }

    /// Match the files in a folder against the catalog's signature files.
    /// `games`: only among these (the games that shared a folder's name: Library.rescan).
    nonisolated static func detect(in folder: URL, among games: [Game] = Catalog.all) -> Game? {
        let names = Set(allFiles(in: folder).map { $0.lowercased() })
        return games.first { $0.signed(by: names) }
    }

    nonisolated private static func allFiles(in folder: URL) -> [String] {
        guard let e = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: nil) else { return [] }
        return e.compactMap { ($0 as? URL)?.lastPathComponent }
    }
}

/// Time from iOS to finish an unpack or a fetch if the player leaves the app.
/// When it runs out the time is handed back, as iOS requires (keeping it ends
/// the app): the app is suspended with the work frozen where it was, and it
/// carries on from there when the app comes back (14 Nov 2026). If iOS
/// ends the app meanwhile, a finished download is still in Arrived and is
/// unpacked again from the start at the next launch, and one still coming
/// (a GOG fetch's files too) is carried on from what was kept
/// (Installer.carryOn); half-unpacked files are swept (Installer.sweepStaging).
@MainActor
final class Grace {
    private var id = UIBackgroundTaskIdentifier.invalid
    init(_ name: String) {
        id = UIApplication.shared.beginBackgroundTask(withName: name) { [weak self] in
            MainActor.assumeIsolated { self?.end() }
        }
    }
    /// Done, or out of time: once only.
    func end() {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id)
        id = .invalid
    }
}
