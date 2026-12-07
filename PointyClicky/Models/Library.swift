// Android: models/Library.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation
import UIKit

/// The player's library: the games they own, which are on this device, their
/// saves, and where they left off. Persisted as one small JSON file; game data
/// lives in the app's own folder, Application Support/PointyClicky/Games (Paths).
@Observable
final class Library {
    private(set) var owned: [String: InstalledGame] = [:]
    private(set) var saves: [SaveSlot] = []

    private let store = LibraryStore()

    /// Games whose engine said, the last time they ran here, that it saves the
    /// game during play (Game.savesInOwnMenu's `engineSaves`). Kept here, where
    /// the views watch, because it can flip in the middle of a session.
    private(set) var engineSaves: Set<String> = Set(UserDefaults.standard.dictionaryRepresentation()
        .filter { $0.key.hasPrefix(Library.engineSavesKey) && ($0.value as? Bool) == true }
        .map { String($0.key.dropFirst(Library.engineSavesKey.count)) })
    private static let engineSavesKey = "engineSaves."

    /// The game saves only from its own menu (Game.savesInOwnMenu, with what its engine said).
    func savesInOwnMenu(_ game: Game) -> Bool { game.savesInOwnMenu(engineSaves: engineSaves.contains(game.id)) }
    /// Continue can open a save (Game.canContinue, with what its engine said).
    func canContinue(_ game: Game) -> Bool { game.canContinue(engineSaves: engineSaves.contains(game.id)) }
    /// Noted once the engine is up (`maxSlot` 0: not known yet): where its slots
    /// end (SaveFiles.keptSlots), and whether it saves the game during play.
    func remember(maxSlot: Int, engineSaves saves: Bool, for gameID: String) {
        guard maxSlot > 0 else { return }
        SaveFiles.remember(maxSlot: maxSlot, for: gameID)
        UserDefaults.standard.set(saves, forKey: Library.engineSavesKey + gameID)
        if saves { engineSaves.insert(gameID) } else { engineSaves.remove(gameID) }
    }

    init() {
        Paths.prepare()
        if let state = store.load() {
            // A game is in the library only while its files are here; anything
            // remembered from the old remove-and-keep days is let go.
            owned = state.installed.filter { $0.value.onDevice }
            saves = state.saves
        }
        rescan()
    }

    /// The folders are the truth: every top-level folder with a Game/ inside
    /// is in the library, and nothing else is. A folder with the wrong name
    /// is renamed to the game's own. Returns the games newly found.
    @discardableResult
    func rescan() -> [Game] {
        // Without a catalogue nothing can be recognised; don't mistake that for games gone.
        guard !Catalog.isEmpty else { return [] }
        var found: [Game] = []
        var present: Set<String> = []
        // Folders the library already filed keep their game: the import used
        // ScummVM's own detection, while the file-name guess below can't tell
        // games that share files apart (Broken Sword 1 became Broken Sword 2 on
        // the next launch, and so could Sierra's and Coktel's games).
        let filed = Dictionary(owned.values.map { ($0.folder, $0.gameID) }, uniquingKeysWith: { a, _ in a })
        for root in Paths.gameRoots {
            let name = root.lastPathComponent, files = root.appendingPathComponent(Paths.gameFolder)
            let known = filed[name].flatMap(Catalog.game)
            // A folder games with the same short title were all filed in, up to 1.4.7 (the
            // three Kyrandias, the two Indiana Joneses: each install replaced the last one's
            // files, and the record names any of them): its files say whose it is, and each
            // game's saves go to its own folder (Paths.separate).
            let sharers = Catalog.sharers(ofFolder: name)
            guard let game = Installer.detect(in: files, among: sharers) ?? known ?? Installer.detect(in: files) else { continue }
            if !sharers.isEmpty {
                Paths.separate(root, holding: game, sharers: sharers)
            } else if name != game.folderName {
                // A folder under another name takes the game's own; what is already there stays (adopt).
                Paths.adopt(root, as: Paths.root(for: game))
            }
            present.insert(game.id)
            // Files laid out before a game had layout rules get moved where it expects them (does nothing once in place).
            if !game.layout.isEmpty { Installer.arrange(Paths.game(for: game), for: game) }
            // Games installed before the keep lists (or before a list changed): trimmed once.
            Trim.onceForInstalled(game)
            // Its files in Game/: anything left beside the game's folders goes (Paths.sweepLoose).
            let own = Paths.game(for: game)
            if Installer.detect(in: own, among: [game]) != nil, Installer.missing(for: game, in: own) == nil,
               Paths.sweepLoose(Paths.root(for: game)) > 0 { sizeCache[game.id] = nil }
            if !Addons.missing(for: game).isEmpty { Task { await Addons.fetch(for: game) } }
            let new = !isOnDevice(game)
            // (A folder that took its game's name is recorded under it: `filed` goes by the record.)
            if new || owned[game.id]?.folder != game.folderName { markInstalled(game, folder: game.folderName) }
            if new { found.append(game) }
        }
        let gone = owned.keys.filter { !present.contains($0) }
        if !gone.isEmpty { for id in gone { owned[id] = nil }; persist() }
        return found
    }

    // MARK: Queries

    /// In the library means on this device; there is no other kind of owning.
    func isOnDevice(_ game: Game) -> Bool { owned[game.id]?.onDevice == true }

    /// Everything in the library, most recently touched first.
    var games: [Game] {
        owned.values
            .filter { $0.onDevice }
            .sorted { ($0.lastPlayed ?? $0.installedAt) > ($1.lastPlayed ?? $1.installedAt) }
            .compactMap { Catalog.game($0.gameID) ?? importedGame($0) }
    }

    /// Started: played here, or with a save. A game back after Remove game, or
    /// saves come from iCloud to a new phone, has saves and no play record yet:
    /// started all the same (13 Nov 2026). The one test for the game
    /// page (its story or yours, Reset progress), PlayStats and Home's lists.
    func started(_ game: Game) -> Bool { lastActive(game) != nil }

    /// When you last played: the play record, else the newest save's date.
    func lastActive(_ game: Game) -> Date? { lastPlayed(game) ?? latestSave(for: game)?.date }

    /// Every game you've started, the one you touched last first.
    private var startedGames: [Game] {
        games.compactMap { g in lastActive(g).map { (g, $0) } }.sorted { $0.1 > $1.1 }.map(\.0)
    }

    /// The game on the Continue card: the one you touched last.
    var nowPlaying: Game? { startedGames.first }

    /// Every other game you've started, most recent first.
    var inProgress: [Game] { Array(startedGames.dropFirst()) }

    func saves(for game: Game) -> [SaveSlot] {
        saves.filter { $0.gameID == game.id }.sorted { $0.date > $1.date }
    }

    func latestSave(for game: Game) -> SaveSlot? { saves(for: game).first }
    /// The save Continue loads: whichever is newest, quick, kept or auto.
    /// nil where Continue can't open a save (canContinue) or there is none
    /// yet: PLAY instead. The one answer for the button (ContinueButton), the
    /// lines under it on Home and the game page's "Continue from here" card.
    func continueSave(for game: Game) -> SaveSlot? { canContinue(game) ? latestSave(for: game) : nil }
    /// The slot of `continueSave`, for loading it.
    func newestSlot(for game: Game) -> Int? { continueSave(for: game)?.slot }

    /// A save's picture, if it has one (SaveFiles.picture names the file).
    func picture(of save: SaveSlot) -> UIImage? {
        guard let name = save.thumbnail, let game = Catalog.game(save.gameID) else { return nil }
        return UIImage(contentsOfFile: Paths.saves(for: game).appendingPathComponent(name).path)
    }

    /// What Rewind and the game page show: quicksaves and kept moments, newest
    /// first. Autosaves stay behind the scenes (Continue only).
    func moments(for game: Game) -> [SaveSlot] { saves(for: game).filter { $0.kind != .auto } }

    /// What Quickload loads: the newest quicksave, by time (never by slot number).
    func newestQuicksave(for game: Game) -> SaveSlot? { saves(for: game).first { $0.kind == .quick } }

    /// What the app named each save it made, by game and slot, for engines
    /// that don't report the name back (see syncSaves).
    private var givenNames: [String: [Int: String]] = [:]
    func noteName(_ name: String, slot: Int, of game: Game) { givenNames[game.id, default: [:]][slot] = name }

    // MARK: The rotations (autosaves 1-5, quicksaves 6-10), self-healing

    /// Where the next autosave or quicksave goes, made ready: an empty slot of
    /// its five, else the oldest of its own kind there. A save of another kind
    /// found there (a manual save from before this layout) is moved to a free
    /// kept slot first: never written over. Nil only if there's nowhere left.
    func nextSlot(_ kind: SaveFiles.Kind, for game: Game) -> Int? {
        let range = SaveFiles.slots(kind, gameID: game.id)
        let here = Dictionary(saves(for: game).map { ($0.slot, $0) }, uniquingKeysWith: { a, _ in a })
        if let empty = range.first(where: { here[$0] == nil && SaveFiles.files(for: game)[$0] == nil }) { return empty }
        if let stranger = range.compactMap({ here[$0] }).first(where: { $0.kind != kind }) {
            return moveToKept(stranger, of: game) ? stranger.slot : nil
        }
        return range.compactMap { here[$0] }.min { $0.date < $1.date }?.slot
    }

    /// After a rotation write: once all five of its slots hold that kind, any
    /// older save of the same kind outside them (the old autosave in 0, the old
    /// quicksave in 99) has had its day and goes. Kept moments never do.
    func tidy(_ kind: SaveFiles.Kind, for game: Game) {
        guard kind != .kept else { return }
        let range = SaveFiles.slots(kind, gameID: game.id)
        let mine = saves(for: game).filter { $0.kind == kind }
        let inRange = mine.filter { range.contains($0.slot) }
        guard inRange.count == range.count, let oldest = inRange.map(\.date).min() else { return }
        for stray in mine where !range.contains(stray.slot) && stray.date < oldest {
            NSLog("saves: %@ %@ slot %d tidied away (older than its rotation)", game.id, SaveFiles.label(kind), stray.slot)
            remove(stray, of: game)
        }
    }

    /// The lowest kept-moment slot that is free both on disk and in the list
    /// (a file the list hasn't met yet, or an entry whose file is on its way, both count as taken).
    func freeKeptSlot(for game: Game) -> Int? {
        SaveFiles.freeSlot(notIn: Set(SaveFiles.files(for: game).keys).union(saves(for: game).map(\.slot)), gameID: game.id)
    }

    /// The picture's file name under Saves/, if the slot has one.
    private func pictureName(_ slot: Int, of game: Game) -> String? {
        FileManager.default.fileExists(atPath: SaveFiles.picture(slot: slot, game: game).path) ? SaveFiles.pictureName(slot: slot, gameID: game.id) : nil
    }

    /// A save, its journal and its picture, moved to the lowest free kept slot.
    private func moveToKept(_ save: SaveSlot, of game: Game) -> Bool {
        guard let to = freeKeptSlot(for: game), SaveFiles.carry(save.slot, to: to, of: game, copy: false) else { return false }
        if let i = saves.firstIndex(where: { $0.gameID == game.id && $0.slot == save.slot }) {
            let s = saves[i]
            saves[i] = SaveSlot(slot: to, gameID: s.gameID, description: s.description, date: s.date, playTime: s.playTime,
                                progress: s.progress, thumbnail: pictureName(to, of: game), story: s.story, runTime: s.runTime)
        }
        persist()
        NSLog("saves: %@ slot %d moved to kept slot %d", game.id, save.slot, to)
        return true
    }

    private func remove(_ save: SaveSlot, of game: Game) {
        SaveHistory.keep(slot: save.slot, of: game)     // never just gone
        SaveFiles.remove(save.slot, of: game)
        saves.removeAll { $0.gameID == game.id && $0.slot == save.slot }
        persist()
    }

    /// Where you are in the game: the save Continue would load (the newest),
    /// else the live journal's last reading. Not the furthest save: loading
    /// an older one takes you back.
    func progress(for game: Game) -> Double {
        latestSave(for: game)?.progress ?? owned[game.id]?.hintProgress ?? 0
    }

    /// `progress(for:)` as the whole percentage every screen shows (Format.percent).
    func percent(for game: Game) -> Int { Format.percent(progress(for: game)) }

    func setHintProgress(_ game: Game, _ value: Double) {
        guard var entry = owned[game.id] else { return }
        entry.hintProgress = value
        owned[game.id] = entry
        persist()
    }

    func playTime(for game: Game) -> TimeInterval { owned[game.id]?.totalPlayTime ?? 0 }

    // MARK: Storage

    private var sizeCache: [String: Int64] = [:]

    /// The game's files on this device, in bytes, measured once per launch.
    func sizeOnDevice(_ game: Game) -> Int64 {
        if let cached = sizeCache[game.id] { return cached }
        var total: Int64 = 0
        if let e = FileManager.default.enumerator(at: Paths.root(for: game), includingPropertiesForKeys: [.fileSizeKey]) {
            for case let url as URL in e { total += Int64((try? url.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0) }
        }
        sizeCache[game.id] = total
        return total
    }

    /// What the copy here brings, for its badges: the files' features, read
    /// once per placement (the walk is the whole folder; the page redraws on
    /// every progress tick), asked again when the folder's top changes (an
    /// add-on lands), and MT-32 as it stands now (MT32.status).
    @MainActor func features(of game: Game) -> [Installer.Feature] {
        let stamp = (try? FileManager.default.attributesOfItem(atPath: Paths.game(for: game).path)[.modificationDate]) as? Date
        let files: [Installer.Feature]
        if let cached = featureCache[game.id], cached.stamp == stamp { files = cached.features }
        else { files = Installer.fileFeatures(of: game); featureCache[game.id] = (stamp, files) }
        return files + (MT32.status(game, copy: copy(of: game)).plays ? [.mt32] : [])
    }
    @ObservationIgnored private var featureCache: [String: (stamp: Date?, features: [Installer.Feature])] = [:]

    func lastPlayed(_ game: Game) -> Date? { owned[game.id]?.lastPlayed }

    // MARK: Mutations

    /// `origin` is given when new files were just put in place (an import or
    /// download): the copy may be another edition now, so what ScummVM said
    /// about the old one is forgotten and asked again (identifyCopies).
    func markInstalled(_ game: Game, folder: String, origin: InstallOrigin? = nil) {
        sizeCache[game.id] = nil; featureCache[game.id] = nil
        if var entry = owned[game.id] {
            entry.onDevice = true; entry.folder = folder
            // New files: their language is the one asked of GOG, until ScummVM has looked (identifyCopies).
            if let origin { entry.origin = origin; entry.copy = nil; entry.placedAt = .now; entry.language = origin.language; entry.languages = nil }
            owned[game.id] = entry
        } else {
            owned[game.id] = InstalledGame(gameID: game.id, installedAt: .now, folder: folder,
                                           lastPlayed: nil, totalPlayTime: 0, onDevice: true, origin: origin,
                                           placedAt: origin == nil ? nil : .now, language: origin?.language)
        }
        persist()
    }

    // MARK: Your version

    /// What ScummVM said about the copy on this device, if it has been asked.
    func copy(of game: Game) -> DetectedCopy? { owned[game.id]?.copy }
    func origin(of game: Game) -> InstallOrigin? { owned[game.id]?.origin }
    func placedAt(_ game: Game) -> Date? { owned[game.id]?.placedAt }

    /// The edition on this device, if the game list knows it.
    func edition(of game: Game) -> GameEdition? { copy(of: game).flatMap { game.versions?.edition(of: $0) } }

    /// Every installed game ScummVM hasn't been asked about yet (new files,
    /// or installed before the library kept this) is identified from its
    /// folder: at launch and after each import. Never while a game runs (the
    /// engine is busy then; the next launch asks again).
    @MainActor func identifyCopies() async {
        guard !identifying else { return }
        identifying = true
        defer { identifying = false }
        // (A copy identified before the library kept its languages is asked once more, for those alone.)
        // And one whose language was just changed, for the copy ScummVM names in that language.
        let games = self.games.filter { owned[$0.id]?.copy == nil || owned[$0.id]?.languages == nil || relook.contains($0.id) }
        guard !games.isEmpty else { return }
        relook = []
        let folders = games.map { Paths.game(for: $0) }
        let found = await Task.detached(priority: .utility) { ScummVMDetection.detect(folders) }.value
        var changed = false
        for (game, copies) in zip(games, found) {
            // ScummVM sees the game it was filed as (a folder can hold a demo or an add-on too).
            let mine = copies.contains { $0.game == game.id } ? copies.filter { $0.game == game.id } : copies
            guard let first = mine.first, var entry = owned[game.id] else { continue }
            // The languages it can be played in: one of ScummVM's answers each, or the engine's own switch.
            let fresh = entry.copy == nil
            entry.languages = GameLanguage.playable(mine)
            let speaks = GameLanguage.ordered(entry.languages ?? []).map(\.code)
            if !fresh {
                // An identified copy stays as it was named, unless the player has chosen one of its languages since.
                if let chosen = entry.language, let match = mine.first(where: { GameLanguage.of($0.language)?.code == chosen }) { entry.copy = match }
                owned[game.id] = entry; changed = true; continue
            }
            // Newly placed files: the language asked of GOG holds if the copy has it; if ScummVM
            // names others and not that one, the copy is what it is (language(of:) reads it off).
            // (A copy ScummVM names no language for is taken at GOG's word.)
            if let asked = entry.language, !speaks.isEmpty, !speaks.contains(asked) { entry.language = nil }
            let copy = mine.first { GameLanguage.of($0.language)?.code == entry.language } ?? first
            entry.copy = copy
            owned[game.id] = entry
            changed = true
            NSLog("library: %@ is %@ (extra \"%@\", %@, %@) -> %@", game.id, copy.description, copy.extra, copy.platform, copy.language,
                  game.versions?.edition(of: copy)?.id ?? "no edition in the game list")
        }
        if changed { persist() }
    }
    @ObservationIgnored private var identifying = false
    @ObservationIgnored private var relook: Set<String> = []

    // MARK: Languages (docs/LANGUAGES.md)

    /// The language this game is played in here: the one chosen, else the copy's own as ScummVM
    /// names it, else English. What its page says, and what NudgeAI answers in.
    func language(of game: Game) -> GameLanguage {
        guard let entry = owned[game.id] else { return .english }
        return entry.language.flatMap(GameLanguage.of) ?? GameLanguage.of(entry.copy?.language) ?? .english
    }
    /// The languages the copy here can be played in, where there are two or more (English first when it has it).
    func languages(of game: Game) -> [GameLanguage] {
        let all = GameLanguage.ordered(owned[game.id]?.languages ?? [])
        return all.count > 1 ? all : []
    }
    /// The start's word for the language (ScummVM's `--language`, in the copy's own code):
    /// the one chosen among those a copy holds; or a copy's one language when that isn't
    /// English, which is what ScummVM's launcher sets for it (without it Broken Sword,
    /// Simon and Kyrandia put English text and letters over a German copy's speech).
    /// An English copy, and one ScummVM names no language for, starts as it always has.
    func startLanguage(of game: Game) -> String? {
        guard let entry = owned[game.id] else { return nil }
        if let chosen = entry.language, languages(of: game).count > 1,
           let own = entry.languages?.first(where: { GameLanguage.of($0)?.code == chosen }) { return own }
        if let own = entry.copy?.language, let l = GameLanguage.of(own), l != .english { return own }
        return nil
    }

    /// The player's choice among the languages the copy here holds: this game's alone (Setup's
    /// preferred language is not touched). Saves are not touched.
    /// ScummVM is asked again which copy this is, in that language (Your version).
    @MainActor func setLanguage(_ language: GameLanguage, for game: Game) {
        guard var entry = owned[game.id], languages(of: game).contains(language) else { return }
        entry.language = language.code
        owned[game.id] = entry
        persist()
        relook.insert(game.id)
        Task { await identifyCopies() }
    }

    /// Takes the game out of the library and frees the space: the Game files
    /// go, the folder with its saves and journal stays, so adding the game
    /// again picks up where it was.
    func removeFromDevice(_ game: Game) {
        guard owned[game.id] != nil else { return }
        owned[game.id] = nil
        sizeCache[game.id] = nil; featureCache[game.id] = nil
        let fm = FileManager.default
        try? fm.removeItem(at: Paths.game(for: game))
        // Nothing left to keep? Then no folder either.
        if (try? fm.contentsOfDirectory(atPath: Paths.root(for: game).path))?.isEmpty == true { try? fm.removeItem(at: Paths.root(for: game)) }
        persist()
    }

    // MARK: Journals follow saves

    /// A save was written to `slot`: the live journal is copied beside it,
    /// with its run clock at that moment (`run`).
    func journalSaved(_ game: Game, slot: Int, run: TimeInterval?) {
        Journal.snapshot(game: game.id, slot: slot, run: run)
        Edition.stamp(game)
        Task { @MainActor in CloudSaves.shared.sync(self, only: game) }
    }

    /// A save was loaded from `slot`: its journal becomes the live one, if it
    /// has one (a save from before journals keeps whatever is live).
    @discardableResult
    func journalLoaded(_ game: Game, slot: Int) -> Bool { Journal.restore(game: game.id, slot: slot) }

    /// Back to a fresh game: every save and thumbnail for it goes, the play
    /// record is zeroed and the hint journal forgotten. It stays in the
    /// library; it leaves Home until it is played again.
    /// The saves and journal aren't deleted: they wait a week in a hidden
    /// trash (Application Support/Trash/<id>), so a reset can be taken back.
    func resetProgress(_ game: Game) {
        let fm = FileManager.default
        let bin = Paths.trash(for: game)
        try? fm.removeItem(at: bin)
        try? fm.createDirectory(at: bin, withIntermediateDirectories: true)
        try? fm.moveItem(at: Paths.saves(for: game), to: bin.appendingPathComponent(Paths.savesFolder))
        try? fm.moveItem(at: Paths.journal(for: game), to: bin.appendingPathComponent(Paths.journalFolder))
        if let entry = owned[game.id] {
            let record: [String: Any] = ["played": entry.totalPlayTime, "hints": entry.hintProgress ?? 0,
                                         "last": entry.lastPlayed?.timeIntervalSince1970 ?? 0]
            try? JSONSerialization.data(withJSONObject: record).write(to: bin.appendingPathComponent("record.json"))
        }
        sizeCache[game.id] = nil; featureCache[game.id] = nil
        saves.removeAll { $0.gameID == game.id }
        if var entry = owned[game.id] {
            entry.lastPlayed = nil; entry.totalPlayTime = 0; entry.hintProgress = 0
            owned[game.id] = entry
        }
        persist()
    }

    /// Copies a save (with its journal and picture) into the lowest free
    /// kept-moment slot, so it can't be written over. Returns the slot, or nil if there's no room.
    @discardableResult
    func keepCopy(of slot: Int, for game: Game) -> Int? {
        guard let free = freeKeptSlot(for: game), SaveFiles.carry(slot, to: free, of: game, copy: true) else { return nil }
        Task { await refreshSaves() }
        return free
    }

    /// "Start a new game" (the game page, confirmed): nothing of the old run
    /// is lost. The place you were, the save Continue would load, is copied
    /// into a kept moment, so it stays on the page and in Rewind however many
    /// autosaves and quicksaves the new game makes. Those take over the
    /// rotation one slot at a time, and each one written over is copied to
    /// SaveHistory first; so is the live journal, before the new game's blank
    /// one replaces it (Recorder). Kept moments are never touched.
    /// Returns the kept slot, or nil when nothing needed keeping.
    @discardableResult
    func startNewGame(_ game: Game) -> Int? {
        guard !savesInOwnMenu(game), let newest = latestSave(for: game), newest.kind != .kept else { return nil }
        // Pressed twice without playing: the place is already kept.
        if saves(for: game).contains(where: { $0.kind == .kept && $0.date == newest.date }) { return nil }
        let slot = keepCopy(of: newest.slot, for: game)
        NSLog("saves: %@ new game; the place you were (slot %d) kept in slot %d", game.id, newest.slot, slot ?? -1)
        return slot
    }

    /// A reset can be taken back within the week, as long as no new save has been made since.
    func canUndoReset(_ game: Game) -> Bool {
        let fm = FileManager.default
        guard fm.fileExists(atPath: Paths.trash(for: game).appendingPathComponent(Paths.savesFolder).path) else { return false }
        return SaveFiles.files(for: game).isEmpty
    }

    func undoReset(_ game: Game) {
        let fm = FileManager.default
        let bin = Paths.trash(for: game)
        try? fm.createDirectory(at: Paths.root(for: game), withIntermediateDirectories: true)
        try? fm.removeItem(at: Paths.saves(for: game))
        try? fm.removeItem(at: Paths.journal(for: game))
        try? fm.moveItem(at: bin.appendingPathComponent(Paths.savesFolder), to: Paths.saves(for: game))
        try? fm.moveItem(at: bin.appendingPathComponent(Paths.journalFolder), to: Paths.journal(for: game))
        if let data = try? Data(contentsOf: bin.appendingPathComponent("record.json")),
           let r = try? JSONSerialization.jsonObject(with: data) as? [String: Any], var entry = owned[game.id] {
            entry.totalPlayTime = r["played"] as? Double ?? 0; entry.hintProgress = r["hints"] as? Double ?? 0
            if let last = r["last"] as? Double, last > 0 { entry.lastPlayed = Date(timeIntervalSince1970: last) }
            owned[game.id] = entry
        }
        try? fm.removeItem(at: bin)
        persist()
        Task { await refreshSaves() }
    }

    /// The moment a game starts it is "now playing", whether or not the
    /// player ever comes back through the menu to quit.
    func touch(_ game: Game) {
        guard var entry = owned[game.id] else { return }
        entry.lastPlayed = .now
        owned[game.id] = entry
        persist()
    }

    /// Looks at the save files on disk, no engine needed, so the shelf is
    /// right after a swipe-away, a reinstall or a save that arrived from
    /// another device. Names and thumbnails only come from the engine (at
    /// quit), so a save the library hasn't met yet gets a plain label. A game
    /// with saves but no play record is dated by its newest save.
    /// `only`: just that game's saves (its page, as it opens). library.json is
    /// written only when something changed.
    @MainActor
    func refreshSaves(only: Game? = nil) async {
        var arrived: [Game] = []
        var changed = false
        for game in only.map({ g in games.filter { $0.id == g.id } }) ?? games {
            let files = SaveFiles.files(for: game)
            // A save whose file has gone (deleted, or written by another device
            // and withdrawn) must not linger as the "newest" one.
            let before = saves.count
            saves.removeAll { $0.gameID == game.id && files[$0.slot] == nil }
            if saves.count != before { changed = true }
            var newest: Date?
            for (slot, file) in files {
                let date = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .now
                newest = max(newest ?? date, date)
                // The file's own time, to the second, decides which save is newest
                // (the engine's header only keeps the minute).
                if let i = saves.firstIndex(where: { $0.gameID == game.id && $0.slot == slot }) {
                    if saves[i].date != date { saves[i].date = date; changed = true }
                    if saves[i].thumbnail == nil, let picture = pictureName(slot, of: game) { saves[i].thumbnail = picture; changed = true }
                } else {
                    // A save the library hasn't met (another device's, copied in from Files or a
                    // computer) is scored from its own journal, and named by its engine below.
                    if arrived.last?.id != game.id { arrived.append(game) }
                    let kind = SaveFiles.kind(slot: slot, name: "")
                    let story = SaveStory.of(game.id, slot: slot, isAutosave: kind == .auto)
                    saves.append(SaveSlot(slot: slot, gameID: game.id, description: SaveFiles.label(kind), date: date,
                                          playTime: story?.run ?? 0, progress: story?.progress ?? 0,
                                          thumbnail: pictureName(slot, of: game), story: story, runTime: true))
                    changed = true
                }
            }
            if owned[game.id]?.lastPlayed == nil, let newest, var entry = owned[game.id] {
                entry.lastPlayed = newest
                owned[game.id] = entry
                changed = true
            }
        }
        if changed { persist() }
        // Saves that arrived from elsewhere get their own names and pictures from the
        // engine, with no game played first (15 Nov 2026: it should just work).
        // While a game runs the engine answers nothing (ScummVMEngine.listSaves); before the
        // first game of a run it can't list yet, so they keep a plain name until the game is next left.
        for game in arrived {
            let listed = await ScummVMEngine.listSaves(of: game)
            if !listed.isEmpty { syncSaves(game, with: listed) }
        }
    }

    func recordSession(_ game: Game, duration: TimeInterval) {
        guard var entry = owned[game.id] else { return }
        entry.lastPlayed = .now
        entry.totalPlayTime += duration
        owned[game.id] = entry
        persist()
    }

    /// Scores every save again from its journal: at launch, and whenever a
    /// walkthrough or room map arrives or changes, so it counts for saves
    /// made before it existed.
    @MainActor func rescore() {
        var changed = false
        for i in saves.indices {
            let s = saves[i]
            let story = SaveStory.of(s.gameID, slot: s.slot, isAutosave: s.kind == .auto)
            if story != s.story { saves[i].story = story; changed = true }
            // A time cached before it was always this run's may be the game's total: the
            // journal's run clock if it has one, else none (the engine's comes back when
            // the game's saves are next listed, at its quit).
            if s.runTime != true { saves[i].playTime = story?.run ?? 0; saves[i].runTime = true; changed = true }
            guard let p = story?.progress, p != s.progress else { continue }
            saves[i].progress = p; changed = true
        }
        if changed { persist() }
    }

    /// Mirrors the engine's own save slots so the library can show them with
    /// the engine off. Pictures are kept as PNGs under Saves/ (SaveFiles.picture).
    /// Each save's progress is scored from the journal copied beside it, so
    /// a walkthrough or map published later re-scores old saves too.
    @MainActor func syncSaves(_ game: Game, with engineSaves: [EngineSave]) {
        // Names the library already knows, and ones the app just gave: an engine
        // that keeps names in an index by slot (Steel Sky) has none for a save the
        // healing moved, and Simon the Sorcerer's lists its saves by file name.
        var known = Dictionary(saves.filter { $0.gameID == game.id }.map { ($0.slot, $0.description) }, uniquingKeysWith: { a, _ in a })
        for (slot, name) in givenNames[game.id] ?? [:] { known[slot] = name }
        saves.removeAll { $0.gameID == game.id }
        for var s in engineSaves {
            let usable = !s.name.isEmpty && s.name.range(of: #"^[\w-]+\.[0-9]{2,3}$"#, options: .regularExpression) == nil
            if !usable, let name = known[s.slot], !name.isEmpty { s = s.named(name) }
            // The engine's own thumbnail where it keeps one; else the picture the
            // play screen took as it saved (Steel Sky and others store none).
            var file = pictureName(s.slot, of: game)
            if let image = s.thumbnail, let data = image.pngData() {
                file = SaveFiles.pictureName(slot: s.slot, gameID: game.id)
                try? FileManager.default.createDirectory(at: Paths.saves(for: game), withIntermediateDirectories: true)
                try? data.write(to: SaveFiles.picture(slot: s.slot, game: game))
            }
            let written = SaveFiles.files(for: game)[s.slot].flatMap { (try? $0.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate }
            let kind = SaveFiles.kind(slot: s.slot, name: s.name)
            // Play time: the engine's own, kept in the save (it follows loads); else
            // the save journal's run clock; else none, never the game's total.
            let story = SaveStory.of(game.id, slot: s.slot, isAutosave: kind == .auto)
            saves.append(SaveSlot(slot: s.slot, gameID: game.id, description: s.name, date: written ?? s.date ?? .now,
                                  playTime: s.playTime > 0 ? s.playTime : story?.run ?? 0,
                                  progress: story?.progress ?? 0,
                                  thumbnail: file, story: story, runTime: true))
        }
        persist()
    }

    /// Wipes the library: every game folder, saves and journals.
    /// "Reset to a fresh install" (Setup › Start over): this device as if the
    /// app had just been installed. Every game, save, journal, the reset bin,
    /// save history, iCloud sync records and every setting go (the welcome
    /// offer, tips, the Downloads folder, the private collection). Kept: the
    /// PointyClicky+ subscription (the App Store holds it), the server's game
    /// list, walkthroughs and maps (a reinstall fetches the same), and saves in
    /// iCloud: with no sync records left they come back, as after a reinstall,
    /// and nothing is deleted on other devices.
    /// With `cloud`, PointyClicky's iCloud is emptied too (every device's saves).
    /// A sync still running is stopped first (CloudSaves.reset), so nothing
    /// it finds is written back after the wipe.
    @MainActor func resetToFreshInstall(cloud: Bool = false) async {
        await CloudSaves.shared.reset(eraseCloud: cloud) { wipeEverything() }
    }

    @MainActor private func wipeEverything() {
        owned = [:]
        saves = []
        sizeCache = [:]; featureCache = [:]
        let fm = FileManager.default
        // Documents too, as a fresh install has it (empty: a release build keeps nothing there).
        for item in (try? fm.contentsOfDirectory(at: Paths.documents, includingPropertiesForKeys: nil)) ?? [] {
            try? fm.removeItem(at: item)
        }
        // Every game, MT-32 and the rest, but the server's game list, walkthroughs
        // and maps, by their folders' own names (each sits in appSupport).
        let keep = Set([Feed.folder, Shelves.booksFolder, Shelves.mapsFolder].map(\.lastPathComponent))
        for item in (try? fm.contentsOfDirectory(at: Paths.appSupport, includingPropertiesForKeys: nil)) ?? []
        where !keep.contains(item.lastPathComponent) {
            try? fm.removeItem(at: item)
        }
        if let id = Bundle.main.bundleIdentifier { UserDefaults.standard.removePersistentDomain(forName: id) }
        Extras.shared.lock()
        MT32.shared.reload()      // its folder was in appSupport
        Downloads.shared.forget()
        Installer.forgetWelcome()
        Paths.ensure()
        persist()
        Feed.shared.redraw()      // every screen from the top, as on first launch
    }

    // MARK: Imported games

    private func importedGame(_ entry: InstalledGame) -> Game? {
        Game(id: entry.gameID, title: entry.folder, year: 0, developer: "Imported",
             synopsis: "", cover: "cover-generic",
             source: .imported, signatureFiles: [])
    }

    // MARK: Persistence

    private func persist() {
        store.save(.init(installed: owned, saves: saves))
    }
}

struct LibraryState: Codable {
    var installed: [String: InstalledGame]
    var saves: [SaveSlot]

    init(installed: [String: InstalledGame], saves: [SaveSlot]) {
        self.installed = installed; self.saves = saves
    }

    /// Entry by entry: one entry that won't read (a field from a newer
    /// version, a bad byte) is dropped, not the whole play record.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        installed = (try? c.decode([String: Lenient<InstalledGame>].self, forKey: .installed))?.compactMapValues(\.value) ?? [:]
        saves = (try? c.decode([Lenient<SaveSlot>].self, forKey: .saves))?.compactMap(\.value) ?? []
    }

    private struct Lenient<T: Decodable>: Decodable {
        let value: T?
        init(from decoder: Decoder) throws { value = try? T(from: decoder) }
    }
}

/// library.json, with the last good copy beside it as library.json.bak. A
/// file that won't read at all is set aside (library.bad.json) rather than
/// written over, and the backup is read instead.
struct LibraryStore {
    private var url: URL { Paths.appSupport.appendingPathComponent("library.json") }
    private var backup: URL { Paths.appSupport.appendingPathComponent("library.json.bak") }

    func load() -> LibraryState? {
        if let data = try? Data(contentsOf: url) {
            if let state = try? JSONDecoder().decode(LibraryState.self, from: data) { return state }
            NSLog("library: library.json won't read; set aside, reading the backup")
            let bad = Paths.appSupport.appendingPathComponent("library.bad.json")
            try? FileManager.default.removeItem(at: bad)
            try? FileManager.default.moveItem(at: url, to: bad)
        }
        return (try? Data(contentsOf: backup)).flatMap { try? JSONDecoder().decode(LibraryState.self, from: $0) }
    }

    func save(_ state: LibraryState) {
        let fm = FileManager.default
        try? fm.createDirectory(at: Paths.appSupport, withIntermediateDirectories: true)
        guard let data = try? JSONEncoder().encode(state) else { return }
        if fm.fileExists(atPath: url.path) {
            try? fm.removeItem(at: backup)
            try? fm.copyItem(at: url, to: backup)
        }
        try? data.write(to: url, options: .atomic)
    }
}
