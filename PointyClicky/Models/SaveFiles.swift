// Android: models/SaveFiles.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import os
import zlib

/// The rules for a game's saves and journals, in one place: which slot is
/// which, what each is called, how engines name their files, and where each
/// save's journal lives. Library, SaveSync, the play screen and the game page
/// all ask here.
///
/// Three kinds of save (decided 8 Nov 2026):
/// - **Autosave**: behind the scenes, on entering a new room, on quitting and on
///   leaving the app, rotating through five. Only Continue uses them.
/// - **Quicksave**: one tap in play, rotating through five. Quickload takes the newest.
/// - **Kept moment**: "Save this moment" in the pause menu. Never overwritten.
///   Before every rewind the place you were is kept this way too ("Before you went
///   back", the seam: its journal says `seam`, its name says so), so a rewind can
///   always be taken back. Seams rotate: the newest five stay; an older one is
///   copied to SaveHistory before its slot is freed (Library.makeKeptRoom), so
///   rewinding never fills the kept slots. The player's own kept moments are
///   never touched.
/// Rewind shows quicksaves and kept moments; autosaves never appear in a list.
///
/// Slots, the same in every game:
///     1…5    autosaves
///     6…10   quicksaves
///     11…98  kept moments (up to the engine's own last slot, at most 98; one lower when that
///            slot is the engine's autosave's: 23 in Sanitarium and Groovie's games)
///     99     never written now (the old quicksave sat there: a save found there keeps its name's kind)
///     0      never written (some engines reserve it: Steel Sky refuses it)
///
/// What a save IS comes from its name ("Autosave", "Quicksave - …", anything
/// else is the player's own), not its slot, so saves from before this layout
/// (the old autosave in 0, the old quicksave in 99, manual saves from 1 up)
/// keep their meaning wherever they sit. The layout heals itself as you play:
/// a save of another kind found in a rotating slot is moved to a kept slot
/// first (never written over), and old autosaves or quicksaves outside the
/// new slots are cleared once their kind's five slots are full of newer ones.
/// The files:
///     <game folder>/Saves/monkey2.s06     a save (each engine names its own files)
///     <game folder>/Saves/monkey2-6.png   the picture the app took as it saved
///     <game folder>/Journal/live.json     this session's journal (never synced)
///     <game folder>/Journal/j06.json      each save's journal, copied when it was made
enum SaveFiles {
    enum Kind { case quick, kept, auto }

    static let autoSlots = 1...5
    static let quickSlots = 6...10
    /// The first kept-moment slot.
    static let keptFrom = 11
    /// The last a kept moment can ever have: one bound for handing slots out (keptSlots)
    /// and for calling a save kept by its slot (kind).
    static let keptTo = 98
    /// The seams ("Before you went back") a game keeps: the newest five.
    static let seamsKept = 5

    /// Kept moments: from 11 up to the engine's last slot (learned the first
    /// time the game runs; 98 until then, and never above 98). The bridge's
    /// maximumSaveSlot already leaves out an engine's autosave slot at its end.
    nonisolated static func keptSlots(for gameID: String) -> ClosedRange<Int> {
        let max = UserDefaults.standard.object(forKey: "saveSlots.\(gameID)") as? Int ?? keptTo
        return keptFrom...Swift.max(keptFrom, Swift.min(max, keptTo))
    }
    /// Where the engine's slots end, noted once it is up (Library.remember).
    nonisolated static func remember(maxSlot: Int, for gameID: String) {
        UserDefaults.standard.set(maxSlot, forKey: "saveSlots.\(gameID)")
    }

    static let quickName = "Quicksave"
    static let autoName = "Autosave"
    static let keptName = "Kept moment"
    /// The kept moment saved before a rewind (the seam on Rewind's timeline): what the
    /// engine is told to call it, and what the app calls it (through the copy editor, 9 Dec 2026).
    static let seamName = "Before you went back"

    /// What a save is, from its name. Unnamed (a file the library hasn't seen
    /// the engine describe yet), from where it sits.
    /// A save in a kept slot (11…98) is a kept moment whatever its name: a
    /// copy kept from an autosave or quicksave (the place you were when you
    /// started a new game, the save that wouldn't open) still carries the
    /// engine's "Autosave" inside it, and must never be taken back into a
    /// rotation and tidied away. 99 is left out: the old quicksave sat there.
    nonisolated static func kind(slot: Int, name: String) -> Kind {
        if (keptFrom...keptTo).contains(slot) { return .kept }
        if name.hasPrefix(autoName) { return .auto }
        if name.hasPrefix(quickName) { return .quick }
        if !name.isEmpty { return .kept }
        if slot == 0 || autoSlots.contains(slot) { return .auto }
        return quickSlots.contains(slot) ? .quick : .kept
    }

    nonisolated static func slots(_ kind: Kind, gameID: String) -> ClosedRange<Int> {
        switch kind { case .auto: autoSlots; case .quick: quickSlots; case .kept: keptSlots(for: gameID) }
    }

    static func label(_ kind: Kind) -> String {
        switch kind { case .quick: quickName; case .kept: keptName; case .auto: autoName }
    }
    /// A save's own name in a list: its kind's, or the seam's.
    static func label(_ save: SaveSlot) -> String { save.isSeam ? seamName : label(save.kind) }
    /// A save's word on Rewind's timeline tile (through the copy editor, 14 Dec 2026). The tile rule:
    /// the kind in one or two words, each at most 6 characters (a phone's tile is 32 pixels), never "you".
    static func tileLabel(_ save: SaveSlot) -> String {
        if save.isSeam { return "Before rewind" }
        switch save.kind { case .auto: return "Auto"; case .quick: return "Quick"; case .kept: return "Kept" }
    }
    /// How each kind is drawn in a list: its icon.
    static func icon(_ kind: Kind) -> String { kind == .kept ? "star" : "disk" }

    /// The lowest kept-moment slot not in `used`.
    nonisolated static func freeSlot(notIn used: Set<Int>, gameID: String) -> Int? {
        keptSlots(for: gameID).first { !used.contains($0) }
    }

    /// Every save file of a game by slot. Engines name them differently:
    /// LucasArts and Queen `<game>.s05`; Simon, Discworld, Broken Sword,
    /// Drascula and most others `<game>.005`; Steel Sky `SKY-VM.005`;
    /// DreamWeb `DREAMWEB.D05` (from each engine's metaengine in ScummVM 2026.4).
    nonisolated static func files(for game: Game) -> [Int: URL] { files(gameID: game.id, in: Paths.saves(for: game)) }
    /// The same in any Saves folder (a folder two games were filed in: Paths.separate).
    nonisolated static func files(gameID: String, in saves: URL) -> [Int: URL] {
        let files = (try? FileManager.default.contentsOfDirectory(at: saves, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
        let id = NSRegularExpression.escapedPattern(for: gameID.lowercased())
        // Bud Tucker writes "tucker.6" (no padding); Myst "myst-006.mys"; The Longest
        // Journey "tlj-006.tlj"; Grim Fandango "grim06.gsv".
        let patterns = ["^\(id)\\.s(\\d{2})$", "^\(id)\\.(\\d{1,3})$", "^sky-vm\\.(\\d{3})$", "^dreamweb\\.d(\\d{2})$", "^myst-(\\d{3})\\.mys$",
                        "^\(id)-(\\d{3})\\.tlj$", "^\(id)(\\d{2})\\.gsv$"]
        let regexes = patterns.compactMap { try? NSRegularExpression(pattern: $0) }
        var out: [Int: URL] = [:]
        for file in files {
            let name = file.lastPathComponent.lowercased()
            let range = NSRange(name.startIndex..., in: name)
            for re in regexes {
                if let m = re.firstMatch(in: name, range: range), let r = Range(m.range(at: 1), in: name), let slot = Int(name[r]) {
                    out[slot] = file; break
                }
            }
        }
        // Steel Sky and DreamWeb name saves without the game id: only theirs count.
        if gameID != "sky" { out = out.filter { !$0.value.lastPathComponent.lowercased().hasPrefix("sky-vm.") } }
        if gameID != "dreamweb" { out = out.filter { !$0.value.lastPathComponent.lowercased().hasPrefix("dreamweb.d") } }
        if !gameID.hasPrefix("myst") { out = out.filter { !$0.value.lastPathComponent.lowercased().hasPrefix("myst-") } }
        return out
    }


    // MARK: By file name (sync works on names, not games)

    /// The slot a save file holds, from its trailing digits (monkey2.s05, sword1.005, SKY-VM.005, tlj-005.tlj, grim05.gsv).
    nonisolated static func slot(ofSavePath path: String) -> Int? {
        guard path.hasPrefix("Saves/") else { return nil }
        let name = (path as NSString).lastPathComponent
        guard let r = name.range(of: "[0-9]{1,3}(?=(\\.mys|\\.tlj|\\.gsv)?$)", options: .regularExpression) else { return nil }
        return Int(name[r])
    }

    /// The same save file's name for another slot, keeping the engine's digit count.
    nonisolated static func renamed(_ path: String, slot: Int) -> String {
        let name = (path as NSString).lastPathComponent
        guard let r = name.range(of: "[0-9]{1,3}(?=(\\.mys|\\.tlj|\\.gsv)?$)", options: .regularExpression) else { return path }
        let digits = name.distance(from: r.lowerBound, to: r.upperBound)
        return "Saves/" + name.replacingCharacters(in: r, with: String(format: "%0\(digits)d", slot))
    }

    // MARK: Whole or cut short

    /// A save file no engine can read: empty, or a compressed save (ScummVM gzips most engines'
    /// saves) whose stream stops before its end or fails its own check (CRC and length). An
    /// uncompressed save can't be judged here and counts as whole. A save cut short is never
    /// handed to its engine (PlaySession.load, ScummVMEngine's boot) and never chosen (`openable`):
    /// a King's Quest VII autosave cut off at 64 KiB as the game stopped mid-save ate the phone's
    /// memory each time Continue loaded it (a player's report, 28 Dec 2026). Since saves_atomic.patch
    /// the engine writes a save whole or not at all; this check holds for saves from before it and
    /// from anywhere else. Remembered by the file's size and date, so asking again is free; only a
    /// compressed save is read whole (its first two bytes say so), and the shelves ask Library, which
    /// judges each game's saves where it syncs them (Library.openable), never in a view's body.
    nonisolated static func cutShort(_ url: URL) -> Bool {
        // The file's attributes as they are now (a URL's resource values are cached with it).
        guard let a = try? FileManager.default.attributesOfItem(atPath: url.path) else { return false }
        let stamp = Judged(size: (a[.size] as? Int) ?? 0, date: (a[.modificationDate] as? Date) ?? .distantPast, cutShort: false)
        if let known = judged.withLock({ $0[url.path] }), known.size == stamp.size, known.date == stamp.date { return known.cutShort }
        guard let file = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? file.close() }
        let head: Data
        do { head = try file.read(upToCount: 2) ?? Data() } catch { return false }   // nil at once: an empty file
        let verdict: Bool
        if head.count == 2, isGzip(head) {
            guard let rest = try? file.readToEnd() else { return false }
            verdict = cutShort(head + rest)
        } else {
            verdict = cutShort(head)        // empty, or not compressed: the first bytes decide
        }
        judged.withLock { $0[url.path] = Judged(size: stamp.size, date: stamp.date, cutShort: verdict) }
        return verdict
    }

    /// The same for a game's save in `slot`: false with no file there.
    static func cutShort(slot: Int, of game: Game) -> Bool { files(for: game)[slot].map(cutShort) ?? false }

    /// The rule itself, on a save's bytes: nothing at all, or a gzip stream that doesn't inflate to its end.
    nonisolated static func cutShort(_ data: Data) -> Bool {
        if data.isEmpty { return true }
        guard isGzip(data) else { return false }
        var z = z_stream()
        guard inflateInit2_(&z, 16 + MAX_WBITS, zlibVersion(), Int32(MemoryLayout<z_stream>.size)) == Z_OK else { return false }
        defer { inflateEnd(&z) }
        var out = [UInt8](repeating: 0, count: 1 << 16)
        return data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) -> Bool in
            z.next_in = UnsafeMutablePointer(mutating: raw.bindMemory(to: Bytef.self).baseAddress)
            z.avail_in = uInt(raw.count)
            while true {
                let r = out.withUnsafeMutableBufferPointer { o -> Int32 in
                    z.next_out = o.baseAddress; z.avail_out = uInt(o.count)
                    return inflate(&z, Z_NO_FLUSH)
                }
                if r == Z_STREAM_END { return false }    // the end reached, its CRC and length right
                if r != Z_OK { return true }             // input gone before the end (Z_BUF_ERROR), or bad data
            }
        }
    }

    /// A game's slots whose files are cut short (Library judges each game's saves with it as it syncs them).
    nonisolated static func cutShortSlots(_ files: [Int: URL]) -> Set<Int> { Set(files.filter { cutShort($0.value) }.keys) }

    /// A gzip stream's first two bytes.
    nonisolated private static func isGzip(_ data: Data) -> Bool {
        data.count >= 2 && data[data.startIndex] == 0x1f && data[data.startIndex + 1] == 0x8b
    }

    /// The saves an engine can be given, in the order given: none whose file is cut short. A save
    /// whose file isn't there (the list not yet caught up) is left in, as it always was.
    nonisolated static func openable(_ saves: [SaveSlot], files: [Int: URL]) -> [SaveSlot] {
        saves.filter { files[$0.slot].map { !cutShort($0) } ?? true }
    }

    private struct Judged: Sendable { var size: Int; var date: Date; var cutShort: Bool }
    nonisolated private static let judged = OSAllocatedUnfairLock<[String: Judged]>(initialState: [:])

    // MARK: Journals

    static let liveJournal = "live.json"
    /// A save's journal, relative to the game's folder.
    nonisolated static func journal(_ slot: Int) -> String { String(format: "Journal/j%02d.json", slot) }
    /// Is this a save's journal (one that travels), not the live one?
    nonisolated static func isSaveJournal(_ name: String) -> Bool { name.hasPrefix("j") && name.hasSuffix(".json") && name != liveJournal }

    // MARK: Pictures

    /// A save's picture, by file name under Saves/: the game screen at its own resolution, taken
    /// as the app made the save (PlaySession.write); for a save the app didn't make, or made
    /// before it took its own, the engine's thumbnail (Library.syncSaves).
    nonisolated static func pictureName(slot: Int, gameID: String) -> String { "\(gameID)-\(slot).png" }
    /// The same, relative to the game's folder.
    nonisolated static func picture(_ slot: Int, gameID: String) -> String { Paths.savesFolder + "/" + pictureName(slot: slot, gameID: gameID) }
    static func picture(slot: Int, game: Game) -> URL { Paths.saves(for: game).appendingPathComponent(pictureName(slot: slot, gameID: game.id)) }

    /// Is the slot's picture its save's own: there, and written no earlier than the save (a
    /// picture follows its save; the two-second grace is the clock's rounding). A save written
    /// since, from the game's own menu, makes it stale, and the engine's thumbnail takes over.
    static func pictureIsCurrent(slot: Int, of game: Game) -> Bool {
        func written(_ url: URL) -> Date? { (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate }
        guard let save = files(for: game)[slot].flatMap(written), let picture = written(picture(slot: slot, game: game)) else { return false }
        return picture >= save.addingTimeInterval(-2)
    }

    // MARK: A save is three files

    /// A save's three files, relative to the game's folder: the save itself
    /// (`savePath`, named by its engine), its journal and its picture. Whatever
    /// moves or copies a save carries all three, in this order.
    nonisolated static func bundle(savePath: String, slot: Int, gameID: String) -> [String] {
        [savePath, journal(slot), picture(slot, gameID: gameID)]
    }

    /// Moves (or copies) a save with its journal and picture from one slot to
    /// another, inside one game's folder. The save must make it or nothing
    /// changes; the journal and picture follow where there is one, and a stale
    /// one already at the new slot is cleared so it can't attach to this save.
    @discardableResult
    nonisolated static func carry(_ slot: Int, to dest: Int, savePath: String, in root: URL, gameID: String, copy: Bool) -> Bool {
        let fm = FileManager.default
        let from = bundle(savePath: savePath, slot: slot, gameID: gameID)
        let to = bundle(savePath: renamed(savePath, slot: dest), slot: dest, gameID: gameID)
        for (i, (f, t)) in zip(from, to).enumerated() {
            let src = root.appendingPathComponent(f), dst = root.appendingPathComponent(t)
            if i > 0 { try? fm.removeItem(at: dst) }
            guard fm.fileExists(atPath: src.path) else { if i == 0 { return false }; continue }
            try? fm.createDirectory(at: dst.deletingLastPathComponent(), withIntermediateDirectories: true)
            let ok = (try? copy ? fm.copyItem(at: src, to: dst) : fm.moveItem(at: src, to: dst)) != nil
            if i == 0, !ok { return false }
        }
        // Steel Sky names its saves in an index of its own: the copy takes the name with it.
        if gameID == "sky" {
            let saves = root.appendingPathComponent(Paths.savesFolder)
            SkyIndex.set(SkyIndex.name(slot: slot, in: saves), slot: dest, in: saves, gameID: gameID)
            if !copy { SkyIndex.set(nil, slot: slot, in: saves, gameID: gameID) }
        }
        return true
    }

    /// The same for a game in the library: false if the slot has no save.
    @discardableResult
    static func carry(_ slot: Int, to dest: Int, of game: Game, copy: Bool) -> Bool {
        guard let file = files(for: game)[slot] else { return false }
        return carry(slot, to: dest, savePath: Paths.savesFolder + "/" + file.lastPathComponent,
                     in: Paths.root(for: game), gameID: game.id, copy: copy)
    }

    /// A save's three files, gone.
    static func remove(_ slot: Int, of game: Game) {
        let fm = FileManager.default, root = Paths.root(for: game)
        if let file = files(for: game)[slot] { try? fm.removeItem(at: file) }
        for path in bundle(savePath: "", slot: slot, gameID: game.id).dropFirst() { try? fm.removeItem(at: root.appendingPathComponent(path)) }
        if game.id == "sky" { SkyIndex.set(nil, slot: slot, in: Paths.saves(for: game), gameID: game.id) }
    }
}

/// Steel Sky's own index of save names, Saves/SKY-VM.SAV: 999 names, each ended by a zero byte,
/// slot N's the Nth (ScummVM's sky engine, Control::saveDescriptions; the engine lists a save by
/// its file and names it from here). A save the app copies, moves or removes outside the engine
/// has its entry changed as the engine would change it, so the copy is named (and a freed slot
/// carries no stale name) in our lists and in the game's own. Every other entry stays as it is,
/// and the index as it was is copied to SaveHistory first. ScummVM writes it gzipped; it reads
/// either, so it is written back plain.
enum SkyIndex {
    nonisolated static let file = "SKY-VM.SAV"
    nonisolated static let count = 999
    /// The engine takes names up to 79 bytes (MAX_TEXT_LEN less its zero).
    nonisolated static let longest = 79

    nonisolated static func name(slot: Int, in saves: URL) -> String? {
        let names = read(saves)
        guard (1...count).contains(slot), slot <= names.count, !names[slot - 1].isEmpty else { return nil }
        return names[slot - 1]
    }

    /// Slot `slot`'s entry set to `name` (nil: none). Nothing written if it already says so.
    nonisolated static func set(_ name: String?, slot: Int, in saves: URL, gameID: String) {
        guard (1...count).contains(slot) else { return }
        let url = saves.appendingPathComponent(file)
        var names = read(saves)
        names += Array(repeating: "", count: max(0, count - names.count))
        var value = name ?? ""
        while value.utf8.count > longest { value.removeLast() }
        guard names[slot - 1] != value else { return }
        let fm = FileManager.default
        if fm.fileExists(atPath: url.path) {
            let history = Paths.appSupport.appendingPathComponent("History").appendingPathComponent(gameID)
            try? fm.createDirectory(at: history, withIntermediateDirectories: true)
            try? fm.copyItem(at: url, to: history.appendingPathComponent("\(Int(Date.now.timeIntervalSince1970 * 1000))-\(file)"))
            prune(history)
        }
        names[slot - 1] = value
        var data = Data()
        for n in names.prefix(count) { data.append(contentsOf: Array(n.utf8)); data.append(0) }
        try? data.write(to: url, options: .atomic)
    }

    /// The names as the engine reads them: the file (un-gzipped) cut at each zero byte.
    nonisolated static func read(_ saves: URL) -> [String] {
        guard var data = try? Data(contentsOf: saves.appendingPathComponent(file)) else { return [] }
        if let plain = gunzip(data) { data = plain }
        return data.split(separator: 0, omittingEmptySubsequences: false).prefix(count).map { String(decoding: $0, as: UTF8.self) }
    }

    /// A gzip member's contents (ScummVM's compressed save streams), else nil.
    nonisolated static func gunzip(_ data: Data) -> Data? {
        let b = [UInt8](data)
        guard b.count > 18, b[0] == 0x1f, b[1] == 0x8b, b[2] == 8 else { return nil }
        let flags = b[3]
        var i = 10
        if flags & 4 != 0, i + 2 <= b.count { i += 2 + Int(b[i]) | Int(b[i + 1]) << 8 }   // FEXTRA
        if flags & 8 != 0 { while i < b.count, b[i] != 0 { i += 1 }; i += 1 }            // FNAME
        if flags & 16 != 0 { while i < b.count, b[i] != 0 { i += 1 }; i += 1 }           // FCOMMENT
        if flags & 2 != 0 { i += 2 }                                                      // FHCRC
        guard i < b.count - 8 else { return nil }
        return try? (Data(b[i..<(b.count - 8)]) as NSData).decompressed(using: .zlib) as Data
    }

    /// The index's older copies: the newest ten, and any from the last 30 days.
    nonisolated private static func prune(_ dir: URL) {
        let fm = FileManager.default
        let month = Date.now.addingTimeInterval(-30 * 86_400).timeIntervalSince1970 * 1000
        let copies = ((try? fm.contentsOfDirectory(atPath: dir.path)) ?? []).filter { $0.hasSuffix("-" + file) }
            .sorted { (Double($0.split(separator: "-").first ?? "") ?? 0) > (Double($1.split(separator: "-").first ?? "") ?? 0) }
        for old in copies.dropFirst(10) where (Double(old.split(separator: "-").first ?? "") ?? 0) < month {
            try? fm.removeItem(at: dir.appendingPathComponent(old))
        }
    }
}


/// Which copy of a game the saves were made with: the names and sizes of its
/// identifying files, kept as Saves/edition.txt beside the saves. A different
/// edition (another language, floppy instead of CD) may not read them, so the
/// game page warns instead of letting a load fail mysteriously. A pack Trim
/// cuts (`Trim.Pack.files`) is its name alone: the cut changes its size, not
/// the game, so a stamp written before the cut still matches (`mismatch`).
enum Edition {
    nonisolated static func fingerprint(_ game: Game) -> String {
        let keys = Set(game.signatureFiles + game.required.flatMap { $0.split(separator: "|").map(String.init) })
        var out: [String] = []
        if let e = FileManager.default.enumerator(at: Paths.game(for: game), includingPropertiesForKeys: [.fileSizeKey]) {
            for case let url as URL in e where keys.contains(url.lastPathComponent.lowercased()) {
                out.append("\(url.lastPathComponent.lowercased()) \((try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0)")
            }
        }
        return packsByName(out.joined(separator: "\n"))
    }

    /// A stamp with every cut pack's size dropped, its lines sorted: how a stamp is compared.
    nonisolated static func packsByName(_ stamp: String) -> String {
        stamp.split(separator: "\n").map { line in
            guard let space = line.lastIndex(of: " "), Trim.Pack.files[String(line[..<space])] != nil else { return String(line) }
            return String(line[..<space])
        }.sorted().joined(separator: "\n")
    }

    /// The stamp's name, in Saves/.
    nonisolated static let file = "edition.txt"
    private static func url(_ game: Game) -> URL { Paths.saves(for: game).appendingPathComponent(file) }

    /// Written with the first save; kept after, so it names the copy that made them.
    static func stamp(_ game: Game) {
        guard !FileManager.default.fileExists(atPath: url(game).path) else { return }
        let print = fingerprint(game)
        guard !print.isEmpty else { return }
        try? print.write(to: url(game), atomically: true, encoding: .utf8)
    }

    /// True when there are saves from a different copy than the one installed now: a file both
    /// name differs. A file only one names isn't a different copy: one that came in later (a
    /// mended copy: Library.missingParts), or one the game list has named since (`required`
    /// comes with the feed). Nothing in common at all is a different copy.
    static func mismatch(_ game: Game) -> Bool {
        guard let saved = try? String(contentsOf: url(game), encoding: .utf8) else { return false }
        let now = fingerprint(game)
        guard !now.isEmpty else { return false }
        let was = byName(packsByName(saved)), has = byName(now)
        let both = Set(was.keys).intersection(has.keys)
        return both.isEmpty || both.contains { was[$0] != has[$0] }
    }

    /// A compared stamp's lines by file name ("name size", or a cut pack's name alone).
    nonisolated private static func byName(_ stamp: String) -> [String: String] {
        var out: [String: String] = [:]
        for line in stamp.split(separator: "\n").map(String.init) {
            if let space = line.lastIndex(of: " "), line[line.index(after: space)...].allSatisfy(\.isNumber) {
                out[String(line[..<space])] = String(line[line.index(after: space)...])
            } else { out[line] = "" }
        }
        return out
    }
}


/// Every save the app writes over is kept first: the slot's old file and its
/// journal go to Application Support/History/<game>/, named with the time.
/// The last 10 per slot are kept, and anything newer than 30 days. Outside
/// the game's folder, and not synced (each device keeps its own).
enum SaveHistory {
    static func folder(_ game: Game) -> URL { Paths.appSupport.appendingPathComponent("History").appendingPathComponent(game.id) }

    static func keep(slot: Int, of game: Game) {
        let fm = FileManager.default
        guard let file = SaveFiles.files(for: game)[slot] else { return }
        let dir = folder(game)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        let stamp = Int(((try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .now).timeIntervalSince1970)
        try? fm.copyItem(at: file, to: dir.appendingPathComponent("\(stamp)-\(file.lastPathComponent)"))
        let journal = Paths.root(for: game).appendingPathComponent(SaveFiles.journal(slot))
        if fm.fileExists(atPath: journal.path) {
            try? fm.copyItem(at: journal, to: dir.appendingPathComponent("\(stamp)-" + journal.lastPathComponent))
        }
        prune(dir, name: file.lastPathComponent)
    }

    /// Start a new game: the live journal (what the old run had done, hints
    /// told) is copied here before the new game's blank one replaces it.
    static func keepLiveJournal(of game: Game) {
        let fm = FileManager.default
        let live = Paths.root(for: game).appendingPathComponent(Paths.journalFolder).appendingPathComponent(SaveFiles.liveJournal)
        guard fm.fileExists(atPath: live.path) else { return }
        let dir = folder(game)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        try? fm.copyItem(at: live, to: dir.appendingPathComponent("\(Int(Date.now.timeIntervalSince1970))-\(SaveFiles.liveJournal)"))
        prune(dir, name: SaveFiles.liveJournal)
    }

    /// Older copies of one slot's file: ten kept, plus any from the last 30 days.
    private static func prune(_ dir: URL, name: String) {
        let fm = FileManager.default
        let month = Date.now.addingTimeInterval(-30 * 86_400).timeIntervalSince1970
        let copies = ((try? fm.contentsOfDirectory(atPath: dir.path)) ?? [])
            .filter { $0.hasSuffix("-" + name) }
            .sorted { (Int($0.split(separator: "-").first ?? "") ?? 0) > (Int($1.split(separator: "-").first ?? "") ?? 0) }
        for old in copies.dropFirst(10) where Double(Int(old.split(separator: "-").first ?? "") ?? 0) < month {
            try? fm.removeItem(at: dir.appendingPathComponent(old))
        }
    }
}
