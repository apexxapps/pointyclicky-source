// Android: services/MT32.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import CryptoKit
import Observation

/// MT-32 sound (12 Nov 2026): the Roland ROMs, added once in Setup and
/// used by every game whose music was arranged for the MT-32 (the game list's
/// `mt32: true`). The files are Roland's: the app never carries them. The
/// player adds their own from Files, or, with the private collection
/// unlocked, they come from our server.
///
/// One input takes anything (files, folders, zips). Every file in it is
/// fingerprinted, by size and SHA-1, against munt's own table (ScummVM's
/// audio/softsynth/mt32/ROMInfo.cpp), split chip halves included; everything
/// else is ignored. The best complete pair of one family wins (`rank`), the
/// files already in place taking part, so a later import only ever upgrades.
/// Only the chosen two are kept, under the names ScummVM opens, in
/// Application Support/PointyClicky/MT-32/ (out of iCloud backup; inside
/// ScummVM's root, see Paths). The bridge puts that folder on
/// ScummVM's search path for an MT-32 game only. Nothing the player picked is
/// ever moved or deleted: the picks are only read. Once a pair is kept, the
/// games' own copies it covers go (MT32Harvest.tidy), so every game plays it.
@MainActor @Observable
final class MT32 {
    static let shared = MT32()

    enum Slot: CaseIterable, Sendable {
        case control, pcm
        /// The slot's word on its box in Setup.
        var label: String { self == .control ? "Control" : "Sounds" }
        /// The slot's file in a sentence: "the control file", "the sound file".
        var file: String { self == .control ? "control file" : "sound file" }
    }
    /// A pair must be one family's: munt sizes the PCM by the control ROM's machine.
    enum Family: Sendable {
        case mt32, cm32l
        var name: String { self == .mt32 ? "MT-32" : "CM-32L" }
        /// The file names ScummVM opens (MidiDriver_MT32::open): the CM-32L pair first, then the MT-32's.
        func file(_ slot: Slot) -> String {
            (self == .mt32 ? "MT32_" : "CM32L_") + (slot == .control ? "CONTROL.ROM" : "PCM.ROM")
        }
        static let all: [Family] = [.mt32, .cm32l]
    }

    /// Every ROM file name ScummVM opens, lower-cased: kept by Trim, looked for in a game's folder.
    nonisolated static let romNames: Set<String> = Set(Family.all.flatMap { f in Slot.allCases.map { f.file($0).lowercased() } })

    /// A whole ROM image munt knows.
    struct ROM: Sendable, Equatable {
        let slot: Slot
        let family: Family
        /// What the box says: "CM-32L 1.02", "MT-32 BlueRidge"; a PCM is its family.
        let name: String
        /// Lower is better (the studio's order); PCM images are all 0.
        let rank: Int
        let sha1: String
    }

    /// Both files in place and both the gold standard: the star.
    var goldStandard: Bool { [Slot.control, .pcm].allSatisfy { rom($0).map(Self.isBest) ?? false } }

    /// The gold standard for its slot: the CM-32L 1.02 control, the CM-32L sounds.
    nonisolated static func isBest(_ rom: ROM) -> Bool {
        rom.family == .cm32l && (rom.slot == .pcm || rom.rank == 0)
    }

    // MARK: munt's table (ROMInfo.cpp, ScummVM 2026.4)

    /// Full images, controls in the studio's order: CM-32L 1.02, 1.00; MT-32 1.07,
    /// 1.06, 1.05, 1.04, BlueRidge; the MT-32 2.0x; and last the CM-32LN
    /// (a CM-500's, not in his list), which plays with the CM-32L PCM.
    nonisolated static let full: [String: (size: Int, rom: ROM)] = {
        let controls: [(String, Int, Family, String)] = [
            ("a439fbb390da38cada95a7cbb1d6ca199cd66ef8", 65_536, .cm32l, "CM-32L 1.02"),
            ("73683d585cd6948cc19547942ca0e14a0319456d", 65_536, .cm32l, "CM-32L 1.00"),
            ("b083518fffb7f66b03c23b7eb4f868e62dc5a987", 65_536, .mt32, "MT-32 1.07"),
            ("a553481f4e2794c10cfe597fef154eef0d8257de", 65_536, .mt32, "MT-32 1.06"),
            ("e17a3a6d265bf1fa150312061134293d2b58288c", 65_536, .mt32, "MT-32 1.05"),
            ("5a5cb5a77d7d55ee69657c2f870416daed52dea7", 65_536, .mt32, "MT-32 1.04"),
            ("7b8c2a5ddb42fd0732e2f22b3340dcf5360edf92", 65_536, .mt32, "MT-32 BlueRidge"),
            ("47b52adefedaec475c925e54340e37673c11707c", 131_072, .mt32, "MT-32 2.07"),
            ("2869cf4c235d671668cfcb62415e2ce8323ad4ed", 131_072, .mt32, "MT-32 2.06"),
            ("2c16432b6c73dd2a3947cba950a0f4c19d6180eb", 131_072, .mt32, "MT-32 2.04"),
            ("5837064c9df4741a55f7c4d8787ac158dff2d3ce", 131_072, .mt32, "MT-32 2.03"),
            ("dc1c5b1b90a4646d00f7daf3679733c7badc7077", 65_536, .cm32l, "CM-32LN 1.00"),
        ]
        var t: [String: (Int, ROM)] = [:]
        for (i, c) in controls.enumerated() { t[c.0] = (c.1, ROM(slot: .control, family: c.2, name: c.3, rank: i, sha1: c.0)) }
        t["f6b1eebc4b2d200ec6d3d21d51325d5b48c60252"] = (524_288, ROM(slot: .pcm, family: .mt32, name: "MT-32", rank: 0, sha1: "f6b1eebc4b2d200ec6d3d21d51325d5b48c60252"))
        t["289cc298ad532b702461bfc738009d9ebe8025ea"] = (1_048_576, ROM(slot: .pcm, family: .cm32l, name: "CM-32L", rank: 0, sha1: "289cc298ad532b702461bfc738009d9ebe8025ea"))
        #if DEBUG
        for f in Fake.allCases where DevArgs.has("-mt32-fake") {
            let sha = sha1(f.data)
            t[sha] = (f.size, ROM(slot: f.slot, family: f.family, name: f.name, rank: f.rank, sha1: sha))
        }
        #endif
        return t
    }()

    #if DEBUG
    /// `-mt32-fake` (Debug only): stand-ins for the CM-32L 1.02 and MT-32 1.07
    /// pairs, the right sizes filled with one byte each, fingerprinted and
    /// ranked like the real ones. There are no Roland ROMs on a dev Mac; with
    /// these the harvest and Setup can be checked end to end.
    enum Fake: CaseIterable {
        case cm32lControl, cm32lPCM, mt32Control, mt32PCM
        var slot: Slot { self == .cm32lControl || self == .mt32Control ? .control : .pcm }
        var family: Family { self == .cm32lControl || self == .cm32lPCM ? .cm32l : .mt32 }
        var name: String {
            switch self { case .cm32lControl: "CM-32L 1.02"; case .mt32Control: "MT-32 1.07"; case .cm32lPCM: "CM-32L"; case .mt32PCM: "MT-32" }
        }
        var rank: Int { self == .mt32Control ? 2 : 0 }
        var size: Int { slot == .control ? 65_536 : family == .cm32l ? 1_048_576 : 524_288 }
        var data: Data {
            let fill: UInt8 = switch self { case .cm32lControl: 0xC1; case .cm32lPCM: 0xC2; case .mt32Control: 0xA1; case .mt32PCM: 0xA2 }
            return Data(repeating: fill, count: size)
        }
    }
    #endif

    /// The whole ROM a file is, or is half of (a split chip dump): nil if it's neither.
    nonisolated static func whole(_ sha: String) -> ROM? {
        if let rom = full[sha]?.rom { return rom }
        return splits.first { $0.first == sha || $0.second == sha }.flatMap { full[$0.full]?.rom }
    }

    /// Split chip dumps: the two halves of one full image and how they join
    /// (ROMImage::mergeROMImages). Control ROMs come as two byte-interleaved
    /// chips, `_a` the even bytes (Mux0) and `_b` the odd (Mux1); PCM ROMs as
    /// two halves end to end, `_l` then `_h`. The CM-32L's low PCM half is
    /// byte for byte the MT-32's whole PCM.
    struct Split: Sendable { let first: String, second: String, size: Int, interleaved: Bool, full: String }
    nonisolated static let splits: [Split] = [
        Split(first: "9cd4858014c4e8a9dff96053f784bfaac1092a2e", second: "fe8db469b5bfeb37edb269fd47e3ce6d91014652", size: 32_768, interleaved: true, full: "5a5cb5a77d7d55ee69657c2f870416daed52dea7"),
        Split(first: "57a09d80d2f7ca5b9734edbe9645e6e700f83701", second: "52e3c6666db9ef962591a8ee99be0cde17f3a6b6", size: 32_768, interleaved: true, full: "e17a3a6d265bf1fa150312061134293d2b58288c"),
        Split(first: "cc83bf23cee533097fb4c7e2c116e43b50ebacc8", second: "bf4f15666bc46679579498386704893b630c1171", size: 32_768, interleaved: true, full: "a553481f4e2794c10cfe597fef154eef0d8257de"),
        Split(first: "13f06b38f0d9e0fc050b6503ab777bb938603260", second: "c55e165487d71fa88bd8c5e9c083bc456c1a89aa", size: 32_768, interleaved: true, full: "b083518fffb7f66b03c23b7eb4f868e62dc5a987"),
        Split(first: "11a6ae5d8b6ee328b371af7f1e40b82125aa6b4d", second: "e0934320d7cbb5edfaa29e0d01ae835ef620085b", size: 32_768, interleaved: true, full: "7b8c2a5ddb42fd0732e2f22b3340dcf5360edf92"),
        Split(first: "3a1e19b0cd4036623fd1d1d11f5f25995585962b", second: "2cadb99d21a6a4a6f5b61b6218d16e9b43f61d01", size: 262_144, interleaved: false, full: "f6b1eebc4b2d200ec6d3d21d51325d5b48c60252"),
        Split(first: "f6b1eebc4b2d200ec6d3d21d51325d5b48c60252", second: "3ad889fde5db5b6437cbc2eb6e305312fec3df93", size: 524_288, interleaved: false, full: "289cc298ad532b702461bfc738009d9ebe8025ea"),
    ]
    /// Every size a known file has: anything else isn't read at all.
    nonisolated static let sizes: Set<Int> = Set(full.values.map(\.size)).union(splits.map(\.size))

    /// A file this table knows (a whole ROM, or half of a split one), told by
    /// its fingerprint, never its name; a file of any other size isn't read.
    /// The one test for what Trim keeps in a game's folder and what the
    /// harvest (MT32Harvest.scan) offers, so nothing is trimmed before it's seen.
    nonisolated static func recognise(at url: URL, size: Int) -> (sha1: String, rom: ROM, data: Data)? {
        guard sizes.contains(size), let data = try? Data(contentsOf: url) else { return nil }
        let sha = sha1(data)
        guard let rom = whole(sha) else { return nil }
        return (sha, rom, data)
    }

    nonisolated static func sha1(_ data: Data) -> String {
        Insecure.SHA1.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    nonisolated static func join(_ s: Split, _ a: Data, _ b: Data) -> Data {
        guard s.interleaved else { return a + b }
        var out = Data(count: a.count * 2)
        out.withUnsafeMutableBytes { o in
            a.withUnsafeBytes { ea in b.withUnsafeBytes { ob in
                for i in 0..<a.count { o[2 * i] = ea[i]; o[2 * i + 1] = ob[i] }
            } }
        }
        return out
    }

    // MARK: Choosing

    /// What a set of files holds, at its best: the full images found (halves
    /// joined, each join checked against the full image's SHA-1), and the pair
    /// to keep. A complete pair of one family if there is one, the best
    /// control first; otherwise the best of each that was found.
    struct Choice: Sendable {
        var control: (rom: ROM, data: Data)?
        var pcm: (rom: ROM, data: Data)?
        /// How many known files (whole or half) were among them.
        var recognised = 0
    }

    nonisolated static func choose(from files: [Data]) -> Choice {
        var whole: [String: Data] = [:]
        var bySha: [String: Data] = [:]
        var choice = Choice()
        for data in files where sizes.contains(data.count) {
            let sha = sha1(data)
            let known = full[sha].map { $0.size == data.count } ?? false
            let half = splits.contains { ($0.first == sha || $0.second == sha) && $0.size == data.count }
            guard known || half else { continue }
            choice.recognised += 1
            bySha[sha] = data
            if known { whole[sha] = data }
        }
        for s in splits where whole[s.full] == nil {
            guard let a = bySha[s.first], let b = bySha[s.second] else { continue }
            let joined = join(s, a, b)
            if sha1(joined) == s.full { whole[s.full] = joined }
        }
        let roms = whole.compactMap { sha, data in full[sha].map { ($0.rom, data) } }
        let controls = roms.filter { $0.0.slot == .control }.sorted { $0.0.rank < $1.0.rank }
        let pcms = roms.filter { $0.0.slot == .pcm }
        if let c = controls.first(where: { c in pcms.contains { $0.0.family == c.0.family } }) {
            choice.control = c
            choice.pcm = pcms.first { $0.0.family == c.0.family }
        } else {
            choice.control = controls.first
            choice.pcm = pcms.first { $0.0.family == controls.first?.0.family } ?? pcms.first
        }
        return choice
    }

    /// Every file of a known size in what was picked: a file, a folder (all the
    /// way down) or a zip (one level of zips inside a folder too). Only read.
    nonisolated static func gather(_ urls: [URL]) -> [Data] {
        var out: [Data] = []
        func file(_ url: URL) {
            if url.pathExtension.lowercased() == "zip" { zip(url); return }
            guard let size = (try? url.resourceValues(forKeys: [.fileSizeKey]))?.fileSize, sizes.contains(size),
                  let data = try? Data(contentsOf: url) else { return }
            out.append(data)
        }
        func zip(_ url: URL) {
            guard let archive = try? ZipArchive(url: url) else { return }
            for e in archive.entries where !e.isDirectory && !e.isLink && sizes.contains(e.uncompressedSize) {
                if let data = try? archive.contents(of: e) { out.append(data) }
            }
        }
        for url in urls {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            if (try? url.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true {
                let walk = FileManager.default.enumerator(at: url, includingPropertiesForKeys: [.isRegularFileKey, .fileSizeKey])
                while let f = walk?.nextObject() as? URL {
                    if (try? f.resourceValues(forKeys: [.isRegularFileKey]))?.isRegularFile == true { file(f) }
                }
            } else { file(url) }
        }
        return out
    }

    // MARK: The store

    nonisolated static let folder = Paths.appSupport.appendingPathComponent("MT-32")

    private(set) var control: ROM?
    private(set) var pcm: ROM?
    /// Reading what was picked, or fetching from the private collection.
    private(set) var busy = false

    func rom(_ slot: Slot) -> ROM? { slot == .control ? control : pcm }
    /// Both files, of one family: MT-32 sound is on.
    var ready: Bool { control != nil && control?.family == pcm?.family }

    /// Plain words for what's missing, nil when nothing is (or nothing's there).
    var missing: String? {
        switch (control, pcm) {
        case (nil, nil): nil
        case (.some, nil): "Found the \(Slot.control.file), still need the \(Slot.pcm.file)."
        case (nil, .some): "Found the \(Slot.pcm.file), still need the \(Slot.control.file)."
        case (.some(let c), .some(let p)):
            c.family == p.family ? nil
                : "The \(Slot.control.file) is a \(c.family.name)'s and the \(Slot.pcm.file) a \(p.family.name)'s. They need to come from the same model."
        }
    }

    private init() { reload() }

    /// What's in the folder, fingerprinted again (1.2 MB at most: instant).
    func reload() {
        let c = Self.choose(from: Self.stored())
        control = c.control?.rom; pcm = c.pcm?.rom
    }

    /// The files under the names ScummVM opens: what plays is what's read.
    nonisolated static func stored() -> [Data] {
        Family.all.flatMap { f in Slot.allCases.map(f.file) }
            .compactMap { try? Data(contentsOf: folder.appendingPathComponent($0)) }
    }

    enum Outcome: Equatable {
        /// Nothing in it is an MT-32 or CM-32L file.
        case nothing
        /// Something was recognised; `better` if the kept pair changed.
        case found(better: Bool)
        /// Recognised, but the files couldn't be written (a full phone): the old pair stays.
        case notKept
        case offline

        /// What went wrong, in the words Setup and the harvest's toast both use; nil when it went through.
        var problem: String? {
            switch self {
            case .nothing: "No MT-32 or CM-32L files found there."
            case .offline: "Can't reach the server."
            case .notKept: "Couldn't keep the MT-32 files. Is your phone full?"
            case .found: nil
            }
        }
    }

    /// Anything picked in Files: read off the main thread, then the best pair kept.
    func add(_ urls: [URL]) async -> Outcome {
        busy = true
        defer { busy = false }
        let files = await Task.detached(priority: .userInitiated) { Self.gather(urls) }.value
        return await consider(files)
    }

    private func consider(_ files: [Data]) async -> Outcome {
        let incoming = await Task.detached(priority: .userInitiated) { Self.choose(from: files) }.value
        guard incoming.recognised > 0 else { return .nothing }
        let before = (control, pcm)
        let best = await Task.detached(priority: .userInitiated) { Self.choose(from: Self.stored() + files) }.value
        let kept = keep(best)
        reload()
        // The one tidy, whichever way the pair came (a pick, the private
        // collection, a game's files): the games' copies it covers go.
        if kept { await MT32Harvest.shared.tidy() }
        return kept ? .found(better: before.0 != control || before.1 != pcm) : .notKept
    }

    /// Only the chosen two stay, under ScummVM's names. Each is written beside
    /// the old under a temporary name and read back against its fingerprint
    /// first; only when both are safely there do they take the names, and only
    /// then does everything else in the folder go. A failed write (a full
    /// phone) leaves the old pair as it was. What's in place is then read from
    /// the folder (reload), never assumed.
    private func keep(_ c: Choice) -> Bool {
        let fm = FileManager.default
        try? fm.createDirectory(at: Self.folder, withIntermediateDirectories: true)
        var folder = Self.folder
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        try? folder.setResourceValues(values)
        var staged: [(temp: URL, name: String)] = []
        func discard() { for s in staged { try? fm.removeItem(at: s.temp) } }
        for (slot, pick) in [(Slot.control, c.control), (.pcm, c.pcm)] {
            guard let pick else { continue }
            let name = pick.rom.family.file(slot)
            let temp = Self.folder.appendingPathComponent(".incoming-" + name)
            staged.append((temp, name))
            guard (try? pick.data.write(to: temp, options: .atomic)) != nil,
                  let back = try? Data(contentsOf: temp), Self.sha1(back) == pick.rom.sha1 else { discard(); return false }
        }
        var wanted: Set<String> = []
        for s in staged {
            let dest = Self.folder.appendingPathComponent(s.name)
            let placed = fm.fileExists(atPath: dest.path)
                ? (try? fm.replaceItemAt(dest, withItemAt: s.temp)) != nil
                : (try? fm.moveItem(at: s.temp, to: dest)) != nil
            guard placed else { discard(); return false }
            wanted.insert(s.name)
        }
        for name in (try? fm.contentsOfDirectory(atPath: Self.folder.path)) ?? [] where !wanted.contains(name) {
            try? fm.removeItem(at: Self.folder.appendingPathComponent(name))
        }
        return true
    }

    func remove(_ slot: Slot) {
        for family in Family.all {
            try? FileManager.default.removeItem(at: Self.folder.appendingPathComponent(family.file(slot)))
        }
        reload()
    }

    // MARK: Games

    /// The one answer to "does MT-32 play here?", read by the badge
    /// (Library.features), the page's version note and the engine's launch.
    enum Status: Equatable {
        /// The game's music wasn't arranged for it, or this copy doesn't offer it.
        case none
        /// It would, but no pair of one family is in Setup or the game's folder.
        case missing
        /// It plays from a pair in the game's own folder (the bridge prefers that
        /// pair, so Setup's makes no difference to this game).
        case own
        /// It plays from Setup's pair, not the gold standard.
        case on
        /// It plays from Setup's gold-standard pair: the star.
        case best

        var plays: Bool { self == .own || self == .on || self == .best }
    }

    /// Whether and how this game's music plays through the MT-32 here: the game
    /// list says its music was arranged for it, the copy is an edition that
    /// offers it, and both files of one family are in the game's folder (the
    /// bridge's own first choice) or in Setup.
    static func status(_ game: Game, copy: DetectedCopy?) -> Status {
        guard uses(game, copy: copy) else { return .none }
        if pairIn(Paths.game(for: game)) { return .own }
        guard shared.ready else { return .missing }
        return shared.goldStandard ? .best : .on
    }

    /// Whether Setup's folder goes to the engine for this game: only when it is
    /// Setup's pair that plays (a pair in the game's folder plays by itself).
    static func playsFromSetup(_ game: Game, copy: DetectedCopy?) -> Bool {
        let s = status(game, copy: copy)
        return s == .on || s == .best
    }

    /// Both files of one family at the top of a folder, as the bridge looks
    /// for them in a game's folder (any case).
    nonisolated static func pairIn(_ folder: URL) -> Bool {
        let names = Set(((try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []).map { $0.lowercased() })
        return Family.all.contains { f in Slot.allCases.allSatisfy { names.contains(f.file($0).lowercased()) } }
    }

    /// The game list's word, narrowed to the copy: `mt32` may name the copies
    /// it holds for (Simon 2: `{"platform": "pc"}`, the DOS CD; the Windows CD
    /// is General MIDI only), matched as an edition's `match` is; and a copy
    /// whose detection says it has no MIDI, or lists MIDI devices without the
    /// MT-32 (an FM Towns or Amiga release), never gets it.
    nonisolated static func uses(_ game: Game, copy: DetectedCopy?) -> Bool {
        guard game.mt32 else { return false }
        if !game.mt32Match.isEmpty {
            guard let copy, GameEdition.fits(game.mt32Match, copy) else { return false }
        }
        let options = (copy?.options ?? "").lowercased().split(separator: " ")
        if options.contains("sndnomidi") { return false }
        let midi = options.filter { $0.hasPrefix("midi") }
        return midi.isEmpty || midi.contains("midimt32")
    }

    // MARK: The private collection

    /// Both files from our server, into the same store, chosen the same way.
    func downloadFromPrivateCollection() async -> Outcome {
        guard !busy else { return .found(better: false) }
        busy = true
        defer { busy = false }
        var files: [Data] = []
        for part in ["control", "pcm"] {
            var req = Extras.shared.request("mt32/\(part)")
            req.timeoutInterval = 60
            guard let (data, response) = try? await URLSession.shared.data(for: req),
                  (response as? HTTPURLResponse)?.statusCode == 200 else { return .offline }
            files.append(data)
        }
        return await consider(files)
    }
}
