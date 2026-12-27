// Android: models/Game.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import UIKit
import SwiftUI

/// Where a game comes from. In catalog.json: {"kind": "shop", "store", "url", "gog": <product id>},
/// {"kind": "freeware", "url", "bytes"}, {"kind": "unavailable"}, {"kind": "imported"}.
enum GameSource: Codable, Hashable {
    /// Legally free, redistributed with the ScummVM team's permission.
    case freeware(url: URL, bytes: Int64)
    /// Sold by a store; we link out and import the purchased files. The price
    /// is never stored: GOG's is asked for live (StorePrices) by product id.
    case shop(store: String, url: URL, gogID: Int?)
    /// Brought in by the player from Files, AirDrop or iCloud Drive.
    case imported
    /// Not sold anywhere at the moment (rights in limbo); bring your own copy.
    case unavailable

    private enum Keys: String, CodingKey { case kind, url, bytes, store, gog }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Keys.self)
        switch try c.decode(String.self, forKey: .kind) {
        case "freeware": self = .freeware(url: try c.decode(URL.self, forKey: .url), bytes: try c.decode(Int64.self, forKey: .bytes))
        case "shop": self = .shop(store: try c.decode(String.self, forKey: .store), url: try c.decode(URL.self, forKey: .url), gogID: try c.decodeIfPresent(Int.self, forKey: .gog))
        case "unavailable": self = .unavailable
        default: self = .imported
        }
    }
    func encode(to e: Encoder) throws {
        var c = e.container(keyedBy: Keys.self)
        switch self {
        case .freeware(let url, let bytes): try c.encode("freeware", forKey: .kind); try c.encode(url, forKey: .url); try c.encode(bytes, forKey: .bytes)
        case .shop(let store, let url, let gogID): try c.encode("shop", forKey: .kind); try c.encode(store, forKey: .store); try c.encode(url, forKey: .url); try c.encodeIfPresent(gogID, forKey: .gog)
        case .unavailable: try c.encode("unavailable", forKey: .kind)
        case .imported: try c.encode("imported", forKey: .kind)
        }
    }
}

/// Files matching any pattern (relative to the game folder, `*` and `?`,
/// any case) are moved into the folder `into`.
struct LayoutRule: Codable, Hashable {
    let into: String
    let match: [String]
}

/// One GOG product that gives a game (Game.gogProducts): its id and which of its downloads to
/// install from (`gog_files`, as Game.gogFiles: empty is GOG's installers).
struct GOGProduct: Codable, Hashable {
    let id: Int
    var files: [String] = []
    /// Its installers are the wrong game and no goodie is named (the game's `store_how` with
    /// no `gog_files`): nothing of it installs from GOG. Never in the list: Game.gogProducts sets it.
    var closed = false

    private enum Keys: String, CodingKey { case id, files = "gog_files" }
    init(id: Int, files: [String] = [], closed: Bool = false) { self.id = id; self.files = files; self.closed = closed }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Keys.self)
        id = try c.decode(Int.self, forKey: .id)
        files = try c.decodeIfPresent([String].self, forKey: .files) ?? []
    }
    func encode(to e: Encoder) throws {
        var c = e.container(keyedBy: Keys.self)
        try c.encode(id, forKey: .id)
        if !files.isEmpty { try c.encode(files, forKey: .files) }
    }
}

struct Game: Identifiable, Codable, Hashable {
    /// catalog.json: keys with sensible defaults (cover = "cover-<id>", engine, nativeSize as [w, h]).
    private enum Keys: String, CodingKey { case id, title, year, developer, synopsis, hook, cover, source, signatureFiles, engine, hasVoice, hours, buyNote, savesNote, storeHow = "store_how", layout, nativeSize, saves, ownMenuUntilEngineSaves, continueMode = "continue", skip, awardString, gogFiles = "gog_files", gogAlso = "gog_also", experimental, gog, youGet = "you_get", versions, adds, addsOnly = "adds_only", renderer, keep, required, discs, addons, mt32, critic, room, endFrame, manual }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Keys.self)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decode(String.self, forKey: .title)
        year = try c.decodeIfPresent(Int.self, forKey: .year) ?? 0
        developer = try c.decodeIfPresent(String.self, forKey: .developer) ?? ""
        synopsis = try c.decodeIfPresent(String.self, forKey: .synopsis) ?? ""
        hook = try c.decodeIfPresent(String.self, forKey: .hook)
        cover = try c.decodeIfPresent(String.self, forKey: .cover) ?? "cover-\(id)"
        source = try c.decodeIfPresent(GameSource.self, forKey: .source) ?? .imported
        signatureFiles = try c.decodeIfPresent([String].self, forKey: .signatureFiles) ?? []
        engineID = try c.decodeIfPresent(String.self, forKey: .engine) ?? ""
        hasVoice = try c.decodeIfPresent(Bool.self, forKey: .hasVoice) ?? false
        hours = try c.decodeIfPresent(String.self, forKey: .hours) ?? ""
        buyNote = try c.decodeIfPresent(String.self, forKey: .buyNote) ?? ""
        savesNote = try c.decodeIfPresent(String.self, forKey: .savesNote) ?? ""
        storeHow = try c.decodeIfPresent(String.self, forKey: .storeHow)
        layout = try c.decodeIfPresent([LayoutRule].self, forKey: .layout) ?? []
        if let wh = try c.decodeIfPresent([Int].self, forKey: .nativeSize), wh.count == 2 { nativeSize = CGSize(width: wh[0], height: wh[1]) }
        room = try c.decodeIfPresent(CGFloat.self, forKey: .room) ?? 1
        let saves = try c.decodeIfPresent(String.self, forKey: .saves)
        ownMenu = saves == "own-menu"
        ownMenuUntilEngineSaves = try c.decodeIfPresent(Bool.self, forKey: .ownMenuUntilEngineSaves) ?? false
        continueMode = (try c.decodeIfPresent(String.self, forKey: .continueMode)).flatMap(ContinueMode.init) ?? .afterBoot
        // A game list from before these fields (cached, or not yet republished) says
        // what the app used to: no Skip in Broken Sword, Atlantis's awards in string 30.
        skipAllowed = try c.decodeIfPresent(Bool.self, forKey: .skip) ?? !["sword1", "sword2"].contains(engineID)
        awardString = try c.decodeIfPresent(Int.self, forKey: .awardString) ?? (id == "atlantis" ? 30 : nil)
        gogFiles = try c.decodeIfPresent([String].self, forKey: .gogFiles) ?? []
        gogAlso = (try? c.decodeIfPresent([GOGProduct].self, forKey: .gogAlso)) ?? []
        freeOnGOG = try c.decodeIfPresent(Int.self, forKey: .gog)
        youGet = try c.decodeIfPresent(String.self, forKey: .youGet)
        versions = try c.decodeIfPresent(GameVersions.self, forKey: .versions)
        adds = try c.decodeIfPresent([String].self, forKey: .adds) ?? []
        addsOnly = try c.decodeIfPresent([[String]?].self, forKey: .addsOnly) ?? []
        renderer = try c.decodeIfPresent(String.self, forKey: .renderer)
        experimental = try c.decodeIfPresent(Bool.self, forKey: .experimental) ?? false
        // `true`, or the copies it holds for, as an edition's match: {"platform": "pc"}.
        if let only = try? c.decodeIfPresent([String: String].self, forKey: .mt32) { mt32 = true; mt32Match = only }
        else { mt32 = (try? c.decodeIfPresent(Bool.self, forKey: .mt32)) ?? false }
        keep = try c.decodeIfPresent([String].self, forKey: .keep) ?? []
        required = try c.decodeIfPresent([String].self, forKey: .required) ?? []
        discs = try c.decodeIfPresent([String].self, forKey: .discs) ?? []
        addons = try c.decodeIfPresent([Addons.Addon].self, forKey: .addons) ?? []
        critic = try? c.decodeIfPresent(Int.self, forKey: .critic)
        endFrame = try? c.decodeIfPresent(String.self, forKey: .endFrame)
        manual = try? c.decodeIfPresent(Manual.Listing.self, forKey: .manual)
    }
    func encode(to e: Encoder) throws {
        var c = e.container(keyedBy: Keys.self)
        try c.encode(id, forKey: .id); try c.encode(title, forKey: .title); try c.encode(year, forKey: .year)
        try c.encode(developer, forKey: .developer); try c.encode(synopsis, forKey: .synopsis); try c.encodeIfPresent(hook, forKey: .hook); try c.encode(cover, forKey: .cover)
        try c.encode(source, forKey: .source); try c.encode(signatureFiles, forKey: .signatureFiles)
        try c.encode(engineID, forKey: .engine); try c.encode(hasVoice, forKey: .hasVoice); try c.encode(hours, forKey: .hours)
        try c.encode(buyNote, forKey: .buyNote); if !savesNote.isEmpty { try c.encode(savesNote, forKey: .savesNote) }; try c.encodeIfPresent(storeHow, forKey: .storeHow); if !layout.isEmpty { try c.encode(layout, forKey: .layout) }; try c.encode([Int(nativeSize.width), Int(nativeSize.height)], forKey: .nativeSize); if room < 1 { try c.encode(room, forKey: .room) }
        if ownMenu { try c.encode("own-menu", forKey: .saves) }
        if ownMenuUntilEngineSaves { try c.encode(true, forKey: .ownMenuUntilEngineSaves) }
        if continueMode != .afterBoot { try c.encode(continueMode.rawValue, forKey: .continueMode) }
        try c.encode(skipAllowed, forKey: .skip); try c.encodeIfPresent(awardString, forKey: .awardString)
        if !gogFiles.isEmpty { try c.encode(gogFiles, forKey: .gogFiles) }
        if !gogAlso.isEmpty { try c.encode(gogAlso, forKey: .gogAlso) }
        try c.encodeIfPresent(freeOnGOG, forKey: .gog)
        try c.encodeIfPresent(youGet, forKey: .youGet)
        try c.encodeIfPresent(versions, forKey: .versions)
        if !adds.isEmpty { try c.encode(adds, forKey: .adds) }
        if !addsOnly.isEmpty { try c.encode(addsOnly, forKey: .addsOnly) }
        try c.encodeIfPresent(renderer, forKey: .renderer)
        if experimental { try c.encode(true, forKey: .experimental) }
        if !mt32Match.isEmpty { try c.encode(mt32Match, forKey: .mt32) } else if mt32 { try c.encode(true, forKey: .mt32) }
        if !keep.isEmpty { try c.encode(keep, forKey: .keep) }
        if !required.isEmpty { try c.encode(required, forKey: .required) }
        if !discs.isEmpty { try c.encode(discs, forKey: .discs) }
        if !addons.isEmpty { try c.encode(addons, forKey: .addons) }
        try c.encodeIfPresent(critic, forKey: .critic)
        try c.encodeIfPresent(endFrame, forKey: .endFrame)
        try c.encodeIfPresent(manual, forKey: .manual)
    }
    init(id: String, title: String, year: Int, developer: String, synopsis: String, cover: String, source: GameSource,
         signatureFiles: [String], engineID: String = "", hasVoice: Bool = false, hours: String = "",
         buyNote: String = "", nativeSize: CGSize = CGSize(width: 320, height: 200)) {
        self.id = id; self.title = title; self.year = year; self.developer = developer; self.synopsis = synopsis; self.cover = cover
        self.source = source; self.signatureFiles = signatureFiles; self.engineID = engineID
        self.hasVoice = hasVoice; self.hours = hours; self.buyNote = buyNote; self.nativeSize = nativeSize
    }
    let id: String            // ScummVM game id: "sky", "monkey2"...
    let title: String
    let year: Int
    let developer: String
    let synopsis: String
    /// One line on what the game is, for a card with room for no more (the first launch's
    /// free games; the game list's `hook`, through the copy editor). nil where none is written.
    var hook: String? = nil
    let cover: String         // image asset name
    /// A still from the game's ending (15 Dec 2026: "an iconic frame from the end scene of
    /// each game", curated by us and served like a cover: content/endframes, tools/feed/build.py),
    /// shown only in THE END's cabinet, to a player who has finished the game. nil until chosen.
    var endFrame: String? = nil
    /// Our own collection's manual of the game, when the server has one (content/manuals.json, published
    /// by tools/manuals.py; the game list's `manual`): fetched for a copy on the device (Manuals).
    var manual: Manual.Listing? = nil
    /// The 28×39 cover for rows: pixelated from the raw art at that size, so
    /// it is real pixels rather than the big one shrunk.
    var smallCover: String { Feed.image(named: cover + "-half") != nil ? cover + "-half" : "cover-generic-half" }
    let source: GameSource
    /// Files whose presence identifies this game in a folder (lowercased).
    /// Alternatives: any one of them is enough (monkey.000 or monkey1.000...).
    let signatureFiles: [String]
    /// These file names (lowercased) hold the game's signature: the one rule for
    /// Installer.detect and locate, FolderCheck and GOGContent.holdsSignature.
    func signed(by names: Set<String>) -> Bool { signatureFiles.contains(where: names.contains) }
    var engineID: String = "" // ScummVM engine
    var hasVoice = false
    var hours: String = ""
    /// A line under the store button when the store's edition needs explaining.
    var buyNote: String = ""
    /// A line about how this game saves, where the usual page would mislead (the game list's
    /// `savesNote`; Gobliiins: a save is a level, docs/gob-saves.md). Shown in the game page's
    /// saves section once the app's saves work for the copy; empty for nearly every game.
    var savesNote: String = ""
    /// The GOG screen's step 2 when the usual one is wrong for this game (Broken Sword 1: the original is under Extras).
    var storeHow: String? = nil
    /// Where ScummVM expects this game's files, when copies often arrive laid
    /// out differently (Broken Sword 1: the .clu files in clusters/, the
    /// videos in smackshi/). Applied by the installer after unpacking.
    var layout: [LayoutRule] = []
    /// The game's own frame. Nearly everything is 320×200; the late-90s ones are 640×480.
    var nativeSize = CGSize(width: 320, height: 200)
    /// The share of a save's picture that is the room, the verbs and inventory under it left
    /// off where a scene is shown (HeroCard, DetailsHeader): `room` in the game list (SCUMM's
    /// 0.72, Amazon Queen's 0.75, Simon 2's 0.66); 1, the whole picture.
    var room: CGFloat = 1

    /// What each game needs, from the game list (content/details*.json), so a
    /// quirk the sign-off finds is fixed on the server, not in an app update:
    /// `saves: "own-menu"` the game saves only from its own menu (a Sierra game
    /// where the app's saves weren't proven; the Coktel games in 1.4.7 and earlier): the app says so
    /// instead of offering buttons that can't work.
    /// `ownMenuUntilEngineSaves: true` with it: only until this app's engine
    /// says it saves the game during play (`engineSaves`, learned the first
    /// time the game runs and kept by Library, where the views watch: ask
    /// `library.savesInOwnMenu(game)`). The Feeble Files: the engine of 1.4.5
    /// and earlier can't, so the list keeps "own-menu" for them (they ignore this key).
    /// The six Coktel games the same (docs/gob-saves.md): the engine of 1.4.7 and
    /// earlier can't, and this one only for the copies whose scripts it knows.
    func savesInOwnMenu(engineSaves: Bool) -> Bool { ownMenu && !(ownMenuUntilEngineSaves && engineSaves) }
    private var ownMenu = false
    private var ownMenuUntilEngineSaves = false
    /// Continue can open a save: false for own-menu games whose engine can't
    /// load from outside either. Those show PLAY and you load from the
    /// game's own menu (9 Nov 2026). Own-menu games that open a save at
    /// start-up (`continue: "at-boot"`) still continue. Asked as `library.canContinue(game)`.
    func canContinue(engineSaves: Bool) -> Bool { !savesInOwnMenu(engineSaves: engineSaves) || continueMode == .atBoot }
    /// `continue`: how Continue opens a save (absent: after boot, the usual way).
    var continueMode = ContinueMode.afterBoot
    /// `skip: false`: no Skip (Escape) in the play tray. Broken Sword: a click
    /// already skips speech and video, and Escape opens its save panel.
    var skipAllowed = true
    /// `awardString`: the string resource where the game records each puzzle's
    /// award (Atlantis: 30, the Indy Quotient), read for the Book's q<id> evidence.
    var awardString: Int? = nil
    /// `gog_files`: which of GOG's downloads to install from with a connected
    /// account, in order (GOGAccount.choose): "mac" is the Mac installer,
    /// anything else a goodie's exact name. Empty means ["mac"].
    var gogFiles: [String] = []
    /// `gog_also`: further GOG products that give the game we play, after the one the list
    /// sells (`source.gog`): [{"id": 1207658699}], each with its own `gog_files` where its
    /// downloads need naming (absent: GOG's installers, as for any game). The delisted
    /// originals of Simon the Sorcerer 1 and 2 and The 7th Guest, still owned by those who
    /// bought them before the 25th Anniversary Editions took their place. An account that owns
    /// any of a game's products owns the game, and installs from the one it holds
    /// (GOGAccount.held; `gogProducts` is the list in order). An app from before it ignores the key.
    var gogAlso: [GOGProduct] = []
    /// `gog`: a free game that GOG also gives away (Steel Sky, Amazon Queen, Lure),
    /// by its GOG product id, so it shows in the player's GOG library and
    /// installs from GOG's own download there, like any GOG game (10 Nov 2026).
    var freeOnGOG: Int? = nil
    /// `you_get`: the line before `versions` (10 Nov 2026), read only from a
    /// game list that predates it: what PointyClicky plays when the store
    /// sells something that looks different.
    var youGet: String? = nil
    /// `versions`: the best version and where to get it, the editions
    /// ScummVM tells apart, what each lacks against the best, and whose saves
    /// load in which (GameVersions). Every player knows exactly what they're
    /// playing (11 Nov 2026).
    var versions: GameVersions? = nil
    /// `adds`: what PointyClicky does on top of the files you bring, one line
    /// each (Blade Runner's subtitles, Monkey Island's sound fixes, Steel
    /// Sky's newer game data, the Grim touch controls…). Shown on the page.
    var adds: [String] = []
    /// `adds_only`: beside `adds`, line for line, the editions a line is true
    /// for (`["se"]`), or null for every copy (14 Nov 2026: Monkey
    /// Island's sound fixes are the Special Edition's). Older apps ignore it.
    var addsOnly: [[String]?] = []

    /// The `adds` lines true for this copy (its edition), or, before a copy is
    /// in, for the best edition: they're part of why it's the best.
    func adds(for edition: GameEdition?, onDevice: Bool) -> [String] {
        let id = onDevice ? edition?.id : versions?.editions.first(where: \.best)?.id
        return adds.enumerated().compactMap { i, line in
            guard i < addsOnly.count, let only = addsOnly[i] else { return line }
            return id.map(only.contains) == true ? line : nil
        }
    }
    /// The advice line: `versions.best`, else an older game list's `you_get`.
    var bestVersion: String? { versions?.best ?? youGet }
    /// Why its best edition is the best, in the game's own words (`versions.why`).
    var why: String? { versions?.why }
    /// The one best-version text a game shows (13 Nov 2026: one text per
    /// game): its own note, what to get and why, else the advice line.
    var bestNote: String? { why ?? bestVersion }
    /// `renderer`: how ScummVM draws a 3D game. "software" draws it at the
    /// game's own resolution (Grim's 640x480), scaled up with hard pixels like
    /// every other game, instead of the phone's GPU at full screen sharpness.
    var renderer: String? = nil
    /// The critics' score out of 100 (the game list's `critic`, from the master list's own
    /// column: MobyGames' critics average, the number the list's 70% rule is checked
    /// against). Nil from a game list without it: the page then shows no critics' score.
    var critic: Int? = nil
    /// `experimental: true`: it runs, but not yet the way the list's games do
    /// (Grim Fandango while its PointyClicky Edition is finished). Its box and
    /// page carry an EXPERIMENTAL badge. (The list's old `controls: "tank"` for
    /// Grim is only for apps before 1.4.1; this one has no tank controls.)
    var experimental = false
    /// `mt32: true`: the best edition's music was arranged for the Roland
    /// MT-32, and ScummVM plays that arrangement when the ROMs are in place
    /// (MT32; the evidence per game is in docs/DESIGN.md › MT-32 sound).
    var mt32 = false
    /// When `mt32` names copies ({"platform": "pc"}): only those (MT32.uses).
    var mt32Match: [String: String] = [:]
    /// `keep`: the only files this game needs (Trim): glob patterns relative
    /// to the game's root, the first naming the edition's own file. Absent:
    /// everything but the junk. Also what a GOG download fetches (GOGContent).
    var keep: [String] = []
    /// `required`: files the game can't start without, beyond the one that recognised it
    /// (`a|b` means either), from ScummVM's own detection tables. Installer.missing refuses a
    /// copy without one and the library flags an installed copy that lost one (Upgrades).
    /// The Curse of Monkey Island's first spoken line opens its font and voices
    /// (nut_renderer.cpp, dimuse_bndmgr.cpp): a copy without them played its opening and stopped.
    /// In the game list, beside `keep` (which must keep every one: tools/feed/build.py checks),
    /// so a missing file is mended by publishing the feed, for iOS and Android alike.
    var required: [String] = []
    /// `discs`: for a game on several discs, the file each disc brings once they are one folder
    /// (DiscImage.merge names it with the disc's number; `a|b` means either, by language).
    /// Without one the game would stop at the disc change, so the player is asked for every
    /// disc together (Installer.missingDisc). Discworld II's engine asks for english2.smp when
    /// the story moves to the second disc; The Curse of Monkey Island's second voice file
    /// speaks from Part Three on (Jon, 19 Dec 2026).
    var discs: [String] = []
    /// `addons`: official free extras the app adds to every copy (Addons):
    /// Blade Runner's subtitles from the ScummVM project.
    var addons: [Addons.Addon] = []

    /// The game's accent, from its theme (authored or derived from the cover).
    @MainActor var accentColor: Color { Theme.for(self).amber }
    /// The game's folder's name (Paths.games): "Monkey Island 2", "Beneath a Steel Sky".
    /// One folder is one game: games whose short titles are the same (the three
    /// Kyrandias, the two Indiana Joneses) each take their whole title
    /// (Catalog.sharedFolders): "The Legend of Kyrandia Hand of Fate".
    var folderName: String { folderName(shared: Catalog.sharedFolders) }
    func folderName(shared: Set<String>) -> String {
        shared.contains(shortFolderName.lowercased()) ? Game.folderName(title) : shortFolderName
    }
    /// The short title as a folder's name: every game's folder up to 1.4.7, when
    /// games that share it were filed over each other (Paths.separate).
    /// From the cut title, never shortTitle: folders were named before shortTitle looked at the
    /// other games, and the list's own building (Catalog) asks this.
    var shortFolderName: String { Game.folderName(Self.cut(title)) }
    /// A title as a folder's name.
    static func folderName(_ title: String) -> String {
        title.replacingOccurrences(of: "/", with: "-").replacingOccurrences(of: ":", with: "").trimmingCharacters(in: .whitespaces)
    }

    /// The title before any colon or "and the", for places with one line:
    /// "Monkey Island 2", "Sam & Max". Unless another game on the list cuts to the same
    /// words: then the whole title, so two games never share a name (the three Kyrandias were
    /// all "The Legend of Kyrandia", both Indys "Indiana Jones"; 24 Dec 2026).
    var shortTitle: String {
        let t = Self.cut(title)
        return Catalog.all.contains { $0.id != id && Self.cut($0.title) == t } ? title : t
    }
    static func cut(_ title: String) -> String {
        var t = title
        if let r = t.range(of: ":") { t = String(t[..<r.lowerBound]) }
        if let r = t.range(of: " and the ") { t = String(t[..<r.lowerBound]) }
        if let r = t.range(of: " Hit the ") { t = String(t[..<r.lowerBound]) }
        return t
    }

    /// The title as a main title and its subtitle, apart (the iPad's details): split at
    /// ": " ("Monkey Island 2" / "LeChuck's Revenge") or before " and the " ("Indiana
    /// Jones" / "and the Fate of Atlantis"); a title with neither stays whole.
    var titleParts: (main: String, sub: String?) {
        if let r = title.range(of: ": ") { return (String(title[..<r.lowerBound]), String(title[r.upperBound...])) }
        if let r = title.range(of: " and the ") {
            return (String(title[..<r.lowerBound]), String(title[title.index(after: r.lowerBound)...]))
        }
        return (title, nil)
    }

    /// The game's own scene (the site's header scenes, in the feed): its name for Feed.image and SceneCrop.
    var scene: String { "scene-" + id }

    var isFree: Bool { if case .freeware = source { return true } else { return false } }
}

/// One save slot, as ScummVM writes it (description, play time, date, thumbnail).
struct SaveSlot: Identifiable, Codable, Hashable {
    var id: Int { slot }
    let slot: Int
    var gameID: String
    var description: String      // in-game location or player's label
    var date: Date
    var playTime: TimeInterval   // how far into its run, 0 when not known (the card then shows no time)
    var progress: Double         // 0...1, estimated
    var thumbnail: String?       // file name under Saves/, nil = none yet
    var story: SaveStory? = nil  // its card: progress, chapter, place, story line (SaveStory, from its journal)
    /// `playTime` is this run's (the engine's own, else the save journal's clock),
    /// never the game's total. Nil in caches from before (12 Nov 2026), whose
    /// times may be the total: Library.rescore clears those once.
    var runTime: Bool? = nil
    // (Older library.json files also carry `isAutosave`; it's ignored: the kind says it.)

    /// Quicksave, kept moment or autosave (SaveFiles has the rules).
    var kind: SaveFiles.Kind { SaveFiles.kind(slot: slot, name: description) }
    /// The place kept before a rewind: Rewind's seam. Its journal says so; a seam saved in
    /// play also carries the name, which holds when its journal never arrived.
    var isSeam: Bool { kind == .kept && (story?.seam == true || description == SaveFiles.seamName) }

    var progressPercent: Int { Format.percent(Completion.shown(progress, finished: story?.ended == true)) }   // 100% only past THE END
}

/// A game you own, while its files are on this device (removing a game takes
/// it out of the library). `onDevice` is kept for older library files; it is
/// always true now.
struct InstalledGame: Codable, Hashable {
    let gameID: String
    var installedAt: Date
    var folder: String           // the game's folder name in Paths.games
    var lastPlayed: Date?
    var totalPlayTime: TimeInterval
    var onDevice: Bool
    var hintProgress: Double? = nil   // the live journal's progress when play last stopped (walkthrough or room map)
    /// Which copy this is, as ScummVM identified it once it was in place
    /// (nil until then: a game installed before "Your version" is identified at the next launch).
    var copy: DetectedCopy? = nil
    /// How it got here; nil for a copy installed before then (or found in its folder).
    var origin: InstallOrigin? = nil
    /// When the files now here were put in place (an import or download since "Your version").
    var placedAt: Date? = nil
    /// The language chosen for this copy (a GameLanguage code): the player's choice among
    /// those it holds, or the one asked of GOG. nil: as the copy comes (Library.language).
    var language: String? = nil
    /// `language` is the player's choice on the game's page (Library.setLanguage), so it stands
    /// over the preferred language; nil for one asked of GOG, and for a choice made before this
    /// was kept, which counts as one unless the copy came from GOG (Library.chosen).
    var chose: Bool? = nil
    /// The languages this copy can be played in, as ScummVM tells them and in its own
    /// codes ("gb", "de": GameLanguage.playable): nil until asked (identifyCopies); two
    /// or more languages is a choice on its page.
    var languages: [String]? = nil
}

/// How Continue opens a save, per game (the game list's `continue`).
enum ContinueMode: String {
    /// The usual: load once the engine is up, while the boot card covers the opening.
    case afterBoot = "after-boot"
    /// Boot straight into the save (ScummVM's --save-slot): engines that ignore,
    /// or crash on, a load during their intro (Steel Sky, Kyrandia), or that can
    /// only load that way (DreamWeb).
    case atBoot = "at-boot"
    /// The engine refuses a load in its intro and cutscenes, as the original's
    /// own quick load did (Simon the Sorcerer): skip ahead and ask again.
    case whenAllowed = "when-allowed"
    /// Skip the opening first, then load: an engine that takes the load but
    /// lets its opening cutscene carry on over it (Sam & Max).
    case afterSkip = "after-skip"
}
