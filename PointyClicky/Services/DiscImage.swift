// Android: services/DiscImage.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A CD or DVD image, read where it lies (docs/DESIGN.md, "Disc images"): the
/// game's files come straight out of it into the import's staging folder,
/// and a disc's audio tracks become the `track<N>` files ScummVM plays.
/// Nothing of the image is copied or held in memory: sectors are read from
/// the file a few hundred at a time.
///
/// What it reads:
/// - `.iso`: ISO 9660 in plain 2048-byte sectors, with Joliet or Rock Ridge
///   names where the disc has them.
/// - `.bin` (with or without its `.cue`), `.img`, `.mdf`: raw sectors of 2352
///   bytes (2448 with subchannels, 2336 without the sync), Mode 1 and Mode 2
///   (Form 1 and Form 2, as PlayStation discs are). The data track comes from
///   the cue sheet, or is found by its sync pattern when there is none.
/// - A cue sheet naming one file for the whole disc or one per track, with
///   audio as raw samples or as sound files (WAVE, MP3, ...).
///
/// What a file is, is told by its bytes (`sniff`), never by its name: `.bin`
/// is also a part of a GOG Windows installer.
struct DiscImage {
    enum DiscError: Error, Equatable {
        /// Not a disc image at all (a Windows installer's .bin part, any other file).
        case notADisc
        /// A disc image, of a kind or with a file system this reader doesn't do (`unread`).
        case unread
        /// Cut short, or its structure doesn't hold together.
        case damaged
        /// A cue sheet names a file that isn't with it.
        case missingFile(String)
    }

    /// The file names a disc image goes by that this reader opens.
    static let read: Set<String> = ["iso", "cue", "bin", "img", "mdf"]
    /// Kinds of image known by name and not read (compressed or wrapped,
    /// each needing a decoder of its own): an import says so in its own words
    /// rather than "not recognised". A `.chd` or `.ecm` under another name is
    /// still told by its first bytes.
    static let unread: Set<String> = ["chd", "ecm", "nrg", "cdi", "isz", "daa", "uif", "cso", "pbp", "b5t", "b6t", "bwt", "gdi", "toast"]
    /// Sheets that describe an image beside them and are not read (CloneCD's
    /// and Alcohol's): never a row or a game's file on their own.
    static let sheets: Set<String> = ["ccd", "sub", "mds"]
    /// Every name a disc image or its sheet goes by: what the picker offers and the importer sends here.
    static let named = read.union(unread).union(sheets)
    /// Sound files a cue sheet may name for a track, which ScummVM plays as they are.
    static let sounds: Set<String> = ["wav", "ogg", "mp3", "flac", "fla"]
    /// A file ScummVM would play as a CD track, by its name in lower case: any of the names it
    /// tries (backends/audiocd/default: track1, track01, track_1, track_01) in a sound format
    /// it reads. The one rule for "this copy has its CD music" (Installer.hasTracks, fileFeatures).
    static func isTrack(_ name: String) -> Bool {
        let n = name as NSString
        return name.hasPrefix("track") && sounds.union(["m4a"]).contains(n.pathExtension)
            && n.deletingPathExtension.dropFirst(5).allSatisfy { $0.isNumber || $0 == "_" }
    }

    static let sectorSize = 2048
    static let rawSize = 2352
    /// A raw sector with its subchannels after it, and one kept without its sync and header.
    static let subSize = 2448
    static let bareSize = 2336
    /// Every size a sector comes in, in the order they are tried.
    static let strides = [rawSize, subSize, bareSize, sectorSize]
    /// Where a sector's user data starts, by the bytes a sector takes in the file: the one
    /// table. A raw sector has two answers, by its mode byte: after the sync and header
    /// (Mode 1), or after the subheader too (Mode 2).
    static func userOffsets(stride: Int) -> [Int] {
        switch stride {
        case sectorSize: [0]
        case bareSize: [8]
        default: [16, 24]
        }
    }
    /// The twelve bytes that open every raw data sector.
    static let sync = Data([0] + [UInt8](repeating: 0xFF, count: 10) + [0])

    // MARK: Tracks

    struct Track: Equatable {
        var number: Int
        var audio: Bool
        var file: URL
        /// Where its first sector (the cue's INDEX 01) sits in the file.
        var start: Int64
        /// The bytes one sector takes in the file: 2048, 2336, 2352 or 2448.
        var stride: Int
        var sectors: Int
        /// Audio stored high byte first (a cue's MOTOROLA).
        var swapped = false
        /// A sound file of its own (a cue's WAVE or MP3): copied as it is.
        var sound = false
    }

    /// What an import can say about the disc's music afterwards.
    enum Music: Equatable, Sendable {
        /// The audio tracks were written out.
        case tracks
        /// The image holds none (an .iso never does).
        case none
        /// A raw image with more after its data track and no cue sheet to say what: audio that can't be told apart.
        case needsCue
    }

    let tracks: [Track]
    /// The track with the file system.
    let data: Track
    let files: [File]
    let music: Music
    private let handles = Handles()

    /// A file on the disc.
    struct File: Equatable {
        var path: String
        /// Where it lies: sectors of the data track, and the bytes it has there.
        var extents: [Extent]
        /// A Mode 2 Form 2 file (a PlayStation stream): written as raw
        /// 2352-byte sectors, which is how ScummVM's PlayStation decoders read it.
        var raw = false
        var bytes: Int64 { extents.reduce(0) { $0 + Int64(raw ? $1.sectors * DiscImage.rawSize : $1.bytes) } }
    }
    struct Extent: Equatable {
        var lba: Int, bytes: Int
        var sectors: Int { (bytes + DiscImage.sectorSize - 1) / DiscImage.sectorSize }
    }

    /// The audio tracks, with the number ScummVM asks for each by: it leaves
    /// the data track out of the count ("considers track 2 to be track 1",
    /// engines/sci/sound/audio.cpp; SCUMM, Gob and Groovie ask the same way),
    /// so the disc's second track is `track1`.
    var audio: [(track: Track, name: String)] {
        let dataFirst = tracks.first.map { !$0.audio } ?? false
        return tracks.filter(\.audio).map { t in
            let n = dataFirst ? t.number - 1 : t.number
            let ext = t.sound ? t.file.pathExtension.lowercased() : "wav"
            return (t, "track\(n).\(ext)")
        }
    }

    /// Everything `extract` writes.
    var bytes: Int64 {
        files.reduce(0) { $0 + $1.bytes } + audio.reduce(0) { $0 + Self.audioBytes($1.track) }
    }
    private static func audioBytes(_ t: Track) -> Int64 {
        t.sound ? Int64(t.sectors) : Int64(t.sectors) * Int64(rawSize) + 44
    }

    // MARK: Telling what a file is

    enum Kind: Equatable {
        /// A file system in sectors of `stride` bytes, the user data `offset` bytes into each.
        case disc(stride: Int)
        case cue
        /// A disc image this reader doesn't do: compressed (CHD, ECM), or a disc without ISO 9660 (a Mac or console disc).
        case unread
        case none
    }

    /// What a file's own bytes say it is.
    static func sniff(_ url: URL) -> Kind {
        guard let h = try? FileHandle(forReadingFrom: url) else { return .none }
        defer { try? h.close() }
        func bytes(_ at: Int, _ count: Int) -> Data {
            guard (try? h.seek(toOffset: UInt64(at))) != nil, let d = try? h.read(upToCount: count), d.count == count else { return Data() }
            return d
        }
        let head = bytes(0, 16)
        if head.starts(with: Data("MComprHD".utf8)) || head.starts(with: Data([0x45, 0x43, 0x4D, 0x00])) { return .unread }
        func volume(_ d: Data) -> Bool { d.count >= 6 && d.dropFirst().prefix(5) == Data("CD001".utf8) }
        // Sector 16 opens the volume descriptors, whatever a sector's size.
        for stride in [rawSize, subSize] {
            let s = bytes(16 * stride, 32), offsets = userOffsets(stride: stride)
            guard s.count == 32, s.prefix(12) == sync else { continue }
            let mode = Int(s[15])
            if offsets.indices.contains(mode - 1), volume(s.dropFirst(offsets[mode - 1])) { return .disc(stride: stride) }
        }
        if volume(bytes(16 * bareSize + userOffsets(stride: bareSize)[0], 8)) { return .disc(stride: bareSize) }
        let plain = bytes(16 * sectorSize, 16)
        if volume(plain) { return .disc(stride: sectorSize) }
        // Raw sectors with no ISO 9660 in them (a Mac disc, a console's own format), a UDF-only DVD, a High Sierra disc.
        if head.prefix(12) == sync { return .unread }
        if plain.count >= 6, [Data("BEA01".utf8), Data("NSR02".utf8), Data("NSR03".utf8)].contains(plain.dropFirst().prefix(5)) { return .unread }
        if plain.count == 16, plain.dropFirst(9).prefix(5) == Data("CDROM".utf8) { return .unread }
        if Cue.looksLike(url) { return .cue }
        return .none
    }

    // MARK: Opening

    /// Opens an image: a cue sheet with the files it names (`parts`: picked
    /// with it; otherwise looked for beside it), or an image file on its own
    /// (a cue sheet beside it with its name is used when it can be read).
    init(url: URL, parts: [URL] = []) throws {
        let ext = url.pathExtension.lowercased()
        var kind = Self.sniff(url)
        if ext == "cue", kind == .none { kind = .cue }
        var found: [Track]
        var cueless = false
        switch kind {
        case .cue:
            found = try Self.tracks(ofCue: url, parts: parts)
        case .disc(let stride):
            // An image picked without its sheet, where the sheet can be read anyway (a folder the app may look in).
            let sheet = url.deletingPathExtension().appendingPathExtension("cue")
            if stride != Self.sectorSize, FileManager.default.isReadableFile(atPath: sheet.path),
               let fromSheet = try? Self.tracks(ofCue: sheet, parts: [url] + parts), fromSheet.contains(where: { !$0.audio && $0.file.lastPathComponent == url.lastPathComponent }) {
                found = fromSheet
            } else {
                let size = Self.size(of: url)
                found = [Track(number: 1, audio: false, file: url, start: 0, stride: stride, sectors: Int(size / Int64(stride)))]
                cueless = stride != Self.sectorSize
            }
        case .unread: throw DiscError.unread
        case .none: throw Self.unread.contains(ext) || Self.sheets.contains(ext) || ["iso", "img", "mdf"].contains(ext) ? DiscError.unread : DiscError.notADisc
        }
        guard var dataTrack = found.first(where: { !$0.audio }) else { throw DiscError.unread }
        // A sheet can be wrong about the sector size; the track's own bytes aren't.
        if kind == .cue {
            guard let stride = Self.stride(of: dataTrack) else { throw DiscError.unread }
            if stride != dataTrack.stride, let i = found.firstIndex(of: dataTrack) {
                dataTrack.sectors = dataTrack.sectors * dataTrack.stride / stride
                dataTrack.stride = stride
                found[i] = dataTrack
            }
        }
        tracks = found
        data = dataTrack
        let listing = try Self.list(dataTrack, handles)
        files = listing.files
        if found.contains(where: \.audio) { music = .tracks }
        // More than a couple of seconds after the file system's end, and nothing to say what it is.
        else if cueless, dataTrack.sectors > listing.volumeSectors + 300 { music = .needsCue }
        else { music = .none }
    }

    private static func size(of url: URL) -> Int64 {
        Int64((try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.int64Value ?? 0)
    }

    /// The sector size a data track really has, from its sixteenth sector.
    private static func stride(of track: Track) -> Int? {
        guard let h = try? FileHandle(forReadingFrom: track.file) else { return nil }
        defer { try? h.close() }
        func volume(_ stride: Int, _ offset: Int) -> Bool {
            guard (try? h.seek(toOffset: UInt64(track.start) + UInt64(16 * stride + offset + 1))) != nil,
                  let d = try? h.read(upToCount: 5) else { return false }
            return d == Data("CD001".utf8)
        }
        // As the sheet says first, then every size a sector comes in.
        for stride in [track.stride] + strides {
            if userOffsets(stride: stride).contains(where: { volume(stride, $0) }) { return stride }
        }
        return nil
    }

    // MARK: Cue sheets

    enum Cue {
        struct Entry: Equatable {
            var file: String, type: String
            var tracks: [CueTrack]
        }
        struct CueTrack: Equatable {
            var number: Int, mode: String
            /// INDEX 00 and INDEX 01, in sectors from the file's start.
            var index0: Int?, index1: Int
        }

        /// Whether a file is a cue sheet: small, text, with a FILE and a TRACK in it.
        static func looksLike(_ url: URL) -> Bool {
            guard DiscImage.size(of: url) < 1 << 20, let text = text(of: url) else { return false }
            return !parse(text).isEmpty
        }

        static func text(of url: URL) -> String? {
            guard let d = try? Data(contentsOf: url), d.count < 1 << 20 else { return nil }
            return String(data: d, encoding: .utf8) ?? String(data: d, encoding: .isoLatin1)
        }

        /// The sheet's files and their tracks. Lines it doesn't know (REM, TITLE, FLAGS, ...) are passed over.
        static func parse(_ text: String) -> [Entry] {
            var out: [Entry] = []
            for raw in text.components(separatedBy: .newlines) {
                let line = raw.trimmingCharacters(in: CharacterSet.whitespaces.union(["\u{FEFF}"]))
                let word = line.prefix { !$0.isWhitespace }.uppercased()
                let rest = line.dropFirst(word.count).trimmingCharacters(in: .whitespaces)
                switch word {
                case "FILE":
                    var name = rest, type = "BINARY"
                    if rest.hasPrefix("\""), let close = rest.dropFirst().firstIndex(of: "\"") {
                        name = String(rest[rest.index(after: rest.startIndex)..<close])
                        let after = rest[rest.index(after: close)...].trimmingCharacters(in: .whitespaces)
                        if !after.isEmpty { type = after.uppercased() }
                    } else if let space = rest.lastIndex(of: " ") {
                        name = String(rest[..<space]); type = rest[rest.index(after: space)...].uppercased()
                    }
                    out.append(Entry(file: name, type: type, tracks: []))
                case "TRACK":
                    let f = rest.split(separator: " ")
                    guard !out.isEmpty, f.count >= 2, let n = Int(f[0]) else { continue }
                    out[out.count - 1].tracks.append(CueTrack(number: n, mode: f[1].uppercased(), index0: nil, index1: 0))
                case "INDEX":
                    let f = rest.split(separator: " ")
                    guard !out.isEmpty, !out[out.count - 1].tracks.isEmpty, f.count >= 2, let n = Int(f[0]), let at = frames(String(f[1])) else { continue }
                    let t = out[out.count - 1].tracks.count - 1
                    if n == 0 { out[out.count - 1].tracks[t].index0 = at }
                    if n == 1 { out[out.count - 1].tracks[t].index1 = at }
                default: break
                }
            }
            return out.filter { !$0.tracks.isEmpty }
        }

        /// "mm:ss:ff" in sectors: 75 a second.
        static func frames(_ msf: String) -> Int? {
            let p = msf.split(separator: ":").map { Int($0) }
            guard p.count == 3, let m = p[0], let s = p[1], let f = p[2], m >= 0, (0..<60).contains(s), (0..<75).contains(f) else { return nil }
            return (m * 60 + s) * 75 + f
        }

        /// A track's sector size in the file, by its mode; nil for a mode that isn't a disc's.
        static func stride(_ mode: String) -> Int? {
            switch mode {
            case "AUDIO", "MODE1/2352", "MODE2/2352", "CDI/2352": return rawSize
            case "MODE1/2048", "MODE2/2048": return sectorSize
            case "MODE2/2336", "CDI/2336": return bareSize
            case "CDG", "MODE1/2448", "MODE2/2448": return subSize
            default: return nil
            }
        }

        /// A name in a sheet as a bare file name: sheets written on Windows carry whole paths.
        static func bare(_ name: String) -> String {
            (name.replacingOccurrences(of: "\\", with: "/") as NSString).lastPathComponent
        }
    }

    /// The files a sheet or image goes with, among `files` (what was picked
    /// with it, or the folder it sits in): a cue sheet's tracks, and beside
    /// any image the sheets that aren't read. They travel with it as an
    /// installer's parts do: not rows, counted in its size, deleted with it.
    static func companions(of url: URL, among files: [URL]) -> [URL] {
        let stem = url.deletingPathExtension().lastPathComponent.lowercased()
        var out = files.filter { $0 != url && sheets.contains($0.pathExtension.lowercased()) && $0.deletingPathExtension().lastPathComponent.lowercased() == stem }
        guard url.pathExtension.lowercased() == "cue", let text = Cue.text(of: url) else { return out }
        let entries = Cue.parse(text)
        let named = Set(entries.map { Cue.bare($0.file).lowercased() })
        out += files.filter { $0 != url && named.contains($0.lastPathComponent.lowercased()) }
        // A sheet whose one file was renamed since: the image with the sheet's own name.
        if entries.count == 1, !out.contains(where: { named.contains($0.lastPathComponent.lowercased()) }),
           let same = files.first(where: { $0 != url && $0.deletingPathExtension().lastPathComponent.lowercased() == stem && ["bin", "img", "iso"].contains($0.pathExtension.lowercased()) }) {
            out.append(same)
        }
        return out
    }

    /// A cue sheet's tracks, each placed in its file.
    static func tracks(ofCue url: URL, parts: [URL]) throws -> [Track] {
        guard let text = Cue.text(of: url) else { throw DiscError.damaged }
        let entries = Cue.parse(text)
        guard !entries.isEmpty else { throw DiscError.damaged }
        let folder = url.deletingLastPathComponent()
        let beside = ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [])
        let near = companions(of: url, among: parts) + companions(of: url, among: beside)
        var out: [Track] = []
        for entry in entries {
            let name = Cue.bare(entry.file)
            guard let file = near.first(where: { $0.lastPathComponent.lowercased() == name.lowercased() })
                    ?? (entries.count == 1 ? near.first { !sheets.contains($0.pathExtension.lowercased()) } : nil),
                  FileManager.default.isReadableFile(atPath: file.path) else { throw DiscError.missingFile(name) }
            let size = size(of: file)
            // A sound file per track: the track is the file.
            if entry.type != "BINARY", entry.type != "MOTOROLA" {
                guard sounds.contains(file.pathExtension.lowercased()) else { throw DiscError.unread }
                for t in entry.tracks where t.mode == "AUDIO" {
                    out.append(Track(number: t.number, audio: true, file: file, start: 0, stride: 1, sectors: Int(size), sound: true))
                }
                continue
            }
            // Sector sizes can differ from track to track in one file (cooked data, then audio):
            // each track's bytes start where the one before ended.
            var at: Int64 = 0, lastFrame = 0, lastStride = rawSize
            for (i, t) in entry.tracks.enumerated() {
                guard let stride = Cue.stride(t.mode) else { throw DiscError.unread }
                if i == 0 { lastStride = stride }
                let first = t.index0 ?? t.index1
                at += Int64(first - lastFrame) * Int64(lastStride)
                let start = at + Int64(t.index1 - first) * Int64(stride)
                let end: Int64
                if i + 1 < entry.tracks.count {
                    let next = entry.tracks[i + 1]
                    end = at + Int64((next.index0 ?? next.index1) - first) * Int64(stride)
                } else {
                    end = size
                }
                guard first >= lastFrame, start <= end, start <= size else { throw DiscError.damaged }
                out.append(Track(number: t.number, audio: t.mode == "AUDIO", file: file, start: start, stride: stride,
                                 sectors: Int((min(end, size) - start) / Int64(stride)), swapped: entry.type == "MOTOROLA"))
                lastFrame = first; lastStride = stride
            }
        }
        return out.sorted { $0.number < $1.number }
    }

    // MARK: Sectors

    /// Open files, one handle each, for as long as the image is in use.
    private final class Handles: @unchecked Sendable {
        private var open: [URL: FileHandle] = [:]
        func read(_ url: URL, at: Int64, count: Int) throws -> Data {
            let h: FileHandle
            if let have = open[url] { h = have } else {
                guard let new = try? FileHandle(forReadingFrom: url) else { throw DiscError.damaged }
                open[url] = new; h = new
            }
            guard at >= 0, (try? h.seek(toOffset: UInt64(at))) != nil, let d = try? h.read(upToCount: count), d.count == count else { throw DiscError.damaged }
            return d
        }
        deinit { for h in open.values { try? h.close() } }
    }

    /// Sectors of a track as they lie in the file. Past the track's end is a cut-short image.
    private static func raw(_ track: Track, _ handles: Handles, _ lba: Int, _ count: Int) throws -> Data {
        guard lba >= 0, count >= 0, lba + count <= track.sectors else { throw DiscError.damaged }
        return try handles.read(track.file, at: track.start + Int64(lba) * Int64(track.stride), count: count * track.stride)
    }

    /// Where a raw sector's user data starts: after the sync and header
    /// (Mode 1), or after the subheader too (Mode 2).
    static func userOffset(in sector: Data, stride: Int) throws -> Int {
        let offsets = userOffsets(stride: stride)
        if offsets.count == 1 { return offsets[0] }
        guard sector.count >= rawSize, sector.prefix(12) == sync else { throw DiscError.damaged }
        let mode = Int(sector[sector.startIndex + 15])
        guard offsets.indices.contains(mode - 1) else { throw DiscError.damaged }
        return offsets[mode - 1]
    }

    /// The user data of `count` sectors: 2048 bytes each.
    private static func user(_ track: Track, _ handles: Handles, _ lba: Int, _ count: Int) throws -> Data {
        let raw = try raw(track, handles, lba, count)
        if track.stride == sectorSize { return raw }
        var out = Data(capacity: count * sectorSize)
        for i in 0..<count {
            let sector = raw[(raw.startIndex + i * track.stride)..<(raw.startIndex + (i + 1) * track.stride)]
            let at = sector.startIndex + (try userOffset(in: sector, stride: track.stride))
            out.append(sector[at..<(at + sectorSize)])
        }
        return out
    }

    /// `count` sectors whole, 2352 bytes each, for a Form 2 file. An image
    /// kept without the sync and header (2336) gets them back: the sync, the
    /// sector's address and the mode are all they hold.
    private static func whole(_ track: Track, _ handles: Handles, _ lba: Int, _ count: Int) throws -> Data {
        guard track.stride != sectorSize else { throw DiscError.damaged }
        let raw = try raw(track, handles, lba, count)
        if track.stride == rawSize { return raw }
        var out = Data(capacity: count * rawSize)
        for i in 0..<count {
            let sector = raw[(raw.startIndex + i * track.stride)..<(raw.startIndex + (i + 1) * track.stride)]
            if track.stride == bareSize {
                let frame = lba + i + 150
                func bcd(_ v: Int) -> UInt8 { UInt8((v / 10) << 4 | v % 10) }
                out.append(sync)
                out.append(contentsOf: [bcd(frame / 4500), bcd(frame / 75 % 60), bcd(frame % 75), 2])
                out.append(sector)
            } else {
                out.append(sector.prefix(rawSize))
            }
        }
        return out
    }

    // MARK: The file system

    /// Limits on what a directory tree may ask of the reader: a damaged or
    /// hostile image can loop or name the world.
    private enum Limit {
        static let directory = 8 << 20, entries = 200_000, depth = 24
    }

    private struct Record {
        var name: String, lba: Int, bytes: Int, directory: Bool, more: Bool, raw: Bool
    }

    /// The disc's files, from the Joliet tree when there is one (long names),
    /// else the ISO 9660 tree with its Rock Ridge names where it has them.
    private static func list(_ track: Track, _ handles: Handles) throws -> (files: [File], volumeSectors: Int) {
        var primary: Data?, joliet: Data?
        for i in 16..<48 {
            let d = try user(track, handles, i, 1)
            guard d.dropFirst().prefix(5) == Data("CD001".utf8) else { throw i == 16 ? DiscError.unread : DiscError.damaged }
            if d[0] == 255 { break }
            if d[0] == 1, primary == nil { primary = d }
            // A supplementary descriptor whose escape sequence says UCS-2: Joliet.
            if d[0] == 2, joliet == nil, d[88] == 0x25, d[89] == 0x2F, [0x40, 0x43, 0x45].contains(d[90]) { joliet = d }
        }
        guard let primary else { throw DiscError.unread }
        let volume = joliet ?? primary
        let rootLBA = Int(volume.u32(156 + 2)), rootBytes = Int(volume.u32(156 + 10))
        var files: [File] = [], seen: Set<Int> = [rootLBA], count = 0
        var queue: [(lba: Int, bytes: Int, path: String, depth: Int)] = [(rootLBA, rootBytes, "", 0)]
        while let dir = queue.popLast() {
            guard dir.bytes > 0, dir.bytes <= Limit.directory, dir.depth <= Limit.depth else { throw DiscError.damaged }
            let block = try user(track, handles, dir.lba, (dir.bytes + sectorSize - 1) / sectorSize)
            var pending: (name: String, extents: [Extent], raw: Bool)?
            for r in try records(in: block.prefix(dir.bytes), joliet: joliet != nil, track, handles) {
                count += 1
                guard count <= Limit.entries else { throw DiscError.damaged }
                // A name is one step of a path: nothing that climbs out or starts again from the top.
                guard !r.name.isEmpty, r.name != ".", r.name != "..", !r.name.contains("/"), !r.name.contains("\0") else { continue }
                let path = dir.path + r.name
                if r.directory {
                    guard seen.insert(r.lba).inserted else { continue }
                    queue.append((r.lba, r.bytes, path + "/", dir.depth + 1))
                    continue
                }
                // A file in several pieces (over 4 GB on a DVD): its records follow one another.
                var extents = pending?.name == r.name ? pending!.extents : []
                extents.append(Extent(lba: r.lba, bytes: r.bytes))
                if r.more { pending = (r.name, extents, r.raw); continue }
                pending = nil
                files.append(File(path: path, extents: extents, raw: r.raw && track.stride != sectorSize))
            }
        }
        // Everything the tree names must be in the image before any of it is written.
        for f in files { for e in f.extents where e.lba < 0 || e.lba + e.sectors > track.sectors { throw DiscError.damaged } }
        return (files, Int(primary.u32(80)))
    }

    /// One directory's records.
    private static func records(in block: Data, joliet: Bool, _ track: Track, _ handles: Handles) throws -> [Record] {
        var out: [Record] = [], p = 0
        let d = Data(block)     // from index 0
        while p + 34 <= d.count {
            let len = Int(d[p])
            // Records don't cross sectors: a zero length is the rest of this one.
            if len == 0 { p = (p / sectorSize + 1) * sectorSize; continue }
            guard len >= 34, p + len <= d.count else { throw DiscError.damaged }
            let nameLen = Int(d[p + 32])
            guard 33 + nameLen <= len else { throw DiscError.damaged }
            let flags = d[p + 25]
            var record = Record(name: "", lba: Int(d.u32(p + 2)) + Int(d[p + 1]), bytes: Int(d.u32(p + 10)),
                                directory: flags & 0x02 != 0, more: flags & 0x80 != 0, raw: false)
            let nameBytes = d[(p + 33)..<(p + 33 + nameLen)]
            let special = nameLen == 1 && (nameBytes.first == 0 || nameBytes.first == 1)       // the folder itself, and the one above
            // (After the name's padding byte, where the record has room for one: a record cut to its name has none.)
            var use = d[min(p + 33 + nameLen + (nameLen % 2 == 0 ? 1 : 0), p + len)..<(p + len)]
            p += len
            // An associated file (a Mac resource fork) or an interleaved one: not a file a game reads.
            if special || flags & 0x04 != 0 || d[p - len + 26] != 0 { continue }
            var plain = !joliet       // a name as ISO 9660 itself spells it
            if joliet {
                var units: [UInt16] = []
                var i = nameBytes.startIndex
                while i + 1 < nameBytes.endIndex { units.append(UInt16(nameBytes[i]) << 8 | UInt16(nameBytes[i + 1])); i += 2 }
                record.name = String(decoding: units, as: UTF16.self)
            } else {
                record.name = String(data: nameBytes, encoding: .isoLatin1) ?? ""
                // CD-ROM XA's mark (a PlayStation disc): the file's form. Its "XA" sits six bytes in;
                // a Rock Ridge entry opens with two capitals and a version of 1, and may spell XA there by chance.
                let capitals = use.count >= 4 && use.prefix(2).allSatisfy { (0x41...0x5A).contains($0) } && use[use.startIndex + 3] == 1
                if use.count >= 14, !capitals, use[use.startIndex + 6] == 0x58, use[use.startIndex + 7] == 0x41 {
                    let attributes = UInt16(use[use.startIndex + 4]) << 8 | UInt16(use[use.startIndex + 5])
                    // Form 2 or interleaved (video and sound in turn): only whole sectors make sense of it.
                    record.raw = attributes & 0x3000 != 0
                    use = use.dropFirst(14)
                }
                let ridge = try rockRidge(use, track, handles)
                if ridge.skip { continue }
                if let name = ridge.name { record.name = name; plain = false }
                if let child = ridge.child {
                    // A folder moved out of a deep tree: it is where the link says, as long as its own first record says.
                    let first = try user(track, handles, child, 1)
                    record.lba = child; record.bytes = Int(first.u32(10)); record.directory = true
                }
            }
            if !record.directory {
                // "NAME.EXT;1": the version goes, and the dot a name without an extension ends in.
                if let semi = record.name.lastIndex(of: ";"), record.name[record.name.index(after: semi)...].allSatisfy(\.isNumber) { record.name = String(record.name[..<semi]) }
                if plain, record.name.hasSuffix(".") { record.name.removeLast() }
            }
            out.append(record)
        }
        return out
    }

    /// Rock Ridge's say on a record: its real name (NM), a folder moved
    /// elsewhere (CL), or a record to pass over (RE: the moved folder's own
    /// listing; SL: a link).
    private static func rockRidge(_ use: Data, _ track: Track, _ handles: Handles) throws -> (name: String?, child: Int?, skip: Bool) {
        var name: Data?, child: Int?, skip = false
        var area = Data(use), hops = 0, p = 0
        while p + 4 <= area.count {
            let length = Int(area[p + 2])
            guard length >= 4, p + length <= area.count, area[p] >= 0x41, area[p] <= 0x5A else { break }
            let sig = String(decoding: area[p..<(p + 2)], as: UTF8.self)
            let body = area[(p + 4)..<(p + length)]
            switch sig {
            case "NM" where body.count >= 1:
                // Flags 2 and 4 are "this folder" and "the one above": no name of their own.
                if body[body.startIndex] & 0x06 == 0 { name = (name ?? Data()) + body.dropFirst() }
            case "CL" where body.count >= 4: child = Int(Data(body).u32(0))
            case "RE", "SL": skip = true
            case "CE" where body.count >= 24:
                // The rest is elsewhere on the disc: a sector, an offset in it, a length.
                let b = Data(body)
                let lba = Int(b.u32(0)), offset = Int(b.u32(8)), size = Int(b.u32(16))
                hops += 1
                guard hops <= 8, offset >= 0, size >= 0, offset + size <= sectorSize * 4 else { throw DiscError.damaged }
                let block = try user(track, handles, lba, (offset + size + sectorSize - 1) / sectorSize)
                area = Data(block.dropFirst(offset).prefix(size)); p = 0
                continue
            case "ST": p = area.count
            default: break
            }
            p += length
        }
        return (name.flatMap { String(data: $0, encoding: .utf8) ?? String(data: $0, encoding: .isoLatin1) }, child, skip)
    }

    // MARK: Writing it out

    /// The disc's files into `folder`, then its audio tracks into `audio`
    /// (a folder of their own, until a game that plays them claims them).
    /// A file named to land outside `folder` is left on the disc.
    /// `progress`: bytes written over everything there is to write, 0…1.
    func extract(to folder: URL, audio audioFolder: URL, progress: (Double) -> Void = { _ in }) throws {
        let fm = FileManager.default
        let total = Double(max(1, bytes))
        var done: Int64 = 0
        try fm.createDirectory(at: folder, withIntermediateDirectories: true)
        for file in files {
            guard let target = folder.inside(file.path) else { continue }
            try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            fm.createFile(atPath: target.path, contents: nil)
            let out = try FileHandle(forWritingTo: target)
            defer { try? out.close() }
            for extent in file.extents {
                var lba = extent.lba, left = extent.bytes
                while left > 0 {
                    let n = min(256, (left + Self.sectorSize - 1) / Self.sectorSize)
                    try autoreleasepool {
                        var chunk = try file.raw ? Self.whole(data, handles, lba, n) : Self.user(data, handles, lba, n)
                        if !file.raw, chunk.count > left { chunk = chunk.prefix(left) }
                        try out.write(contentsOf: chunk)
                        done += Int64(chunk.count)
                    }
                    lba += n; left -= n * Self.sectorSize
                    progress(Double(done) / total)
                }
            }
        }
        guard !audio.isEmpty else { return }
        try fm.createDirectory(at: audioFolder, withIntermediateDirectories: true)
        for (track, name) in audio {
            let target = audioFolder.appendingPathComponent(name)
            if track.sound {
                try fm.copyItem(at: track.file, to: target)
                done += Int64(track.sectors); progress(Double(done) / total)
                continue
            }
            fm.createFile(atPath: target.path, contents: nil)
            let out = try FileHandle(forWritingTo: target)
            defer { try? out.close() }
            try out.write(contentsOf: Self.wavHeader(samples: track.sectors * Self.rawSize))
            done += 44
            var at = 0
            while at < track.sectors {
                let n = min(256, track.sectors - at)
                try autoreleasepool {
                    var chunk = try Self.raw(track, handles, at, n)
                    if track.stride != Self.rawSize {
                        // Subchannels after each sector's samples: left behind.
                        var only = Data(capacity: n * Self.rawSize)
                        for i in 0..<n { only.append(chunk[(chunk.startIndex + i * track.stride)..<(chunk.startIndex + i * track.stride + Self.rawSize)]) }
                        chunk = only
                    }
                    if track.swapped { Self.swapPairs(&chunk) }
                    try out.write(contentsOf: chunk)
                    done += Int64(chunk.count)
                }
                at += n
                progress(Double(done) / total)
            }
        }
    }

    /// A WAV header for CD audio: 16 bits, two channels, 44,100 a second, low byte first.
    static func wavHeader(samples bytes: Int) -> Data {
        func le32(_ v: Int) -> [UInt8] { (0..<4).map { UInt8(truncatingIfNeeded: v >> (8 * $0)) } }
        func le16(_ v: Int) -> [UInt8] { (0..<2).map { UInt8(truncatingIfNeeded: v >> (8 * $0)) } }
        var d = Data("RIFF".utf8)
        d.append(contentsOf: le32(36 + bytes)); d.append(Data("WAVEfmt ".utf8))
        d.append(contentsOf: le32(16) + le16(1) + le16(2) + le32(44_100) + le32(44_100 * 4) + le16(4) + le16(16))
        d.append(Data("data".utf8)); d.append(contentsOf: le32(bytes))
        return d
    }

    private static func swapPairs(_ d: inout Data) {
        d.withUnsafeMutableBytes { (b: UnsafeMutableRawBufferPointer) in
            var i = 0
            while i + 1 < b.count { b.swapAt(i, i + 1); i += 2 }
        }
    }

    // MARK: A game on several discs

    /// Where a name says which disc it is: "Disc 2", "CD2", "disk_02", "(Disc 1 of 2)".
    private static func discWord(_ name: String) -> (stem: String, range: Range<String.Index>)? {
        let stem = ((name as NSString).lastPathComponent as NSString).deletingPathExtension
        guard let r = stem.range(of: #"(?i)(disc|disk|cd)[ _.\-]*0*([0-9]{1,2})(?![0-9])"#, options: .regularExpression) else { return nil }
        return (stem, r)
    }
    /// A disc's number, by its name. Nil when it names none.
    static func discNumber(_ name: String) -> Int? { discWord(name).flatMap { w in Int(w.stem[w.range].filter(\.isNumber)) } }
    /// The name a set of discs shares: a disc's name without its number, in lower case
    /// ("discworld ii ()" for "Discworld II (Disc 2).cue"). Nil when it names no disc.
    static func setName(_ name: String) -> String? {
        discWord(name).map { w in w.stem.replacingCharacters(in: w.range, with: "").lowercased() }
    }

    /// The discs among files picked together: each image (a cue sheet, an .iso, a raw image
    /// no sheet names) with the files it goes with, disc 1 first (by the number in its name,
    /// else by name). A .bin that is no disc image (an installer's part) is none of them.
    static func discs(_ files: [URL]) -> [(image: URL, parts: [URL])] {
        func ext(_ u: URL) -> String { u.pathExtension.lowercased() }
        let cues = files.filter { ext($0) == "cue" }
        let named = Set(cues.flatMap { companions(of: $0, among: files) })
        let bare = files.filter { !named.contains($0) && ["iso", "bin", "img", "mdf"].contains(ext($0)) && sniff($0) != .none }
        return (cues + bare)
            .sorted { (discNumber($0.lastPathComponent) ?? .max, $0.lastPathComponent) < (discNumber($1.lastPathComponent) ?? .max, $1.lastPathComponent) }
            .map { ($0, companions(of: $0, among: files)) }
    }

    /// Several discs' files, each disc read into a folder of its own (disc 1 first), made one
    /// game's folder by ScummVM's rule for a game on several discs (docs.scummvm.org, "Game
    /// files"): a file the discs share whole is kept once; one that differs from disc to disc
    /// is kept from each, its disc's number before its extension (Discworld II's ENGLISH.SMP:
    /// ENGLISH1.SMP and ENGLISH2.SMP, the names its engine and its detection ask for). Names
    /// are told apart without case, as a disc's are. The disc folders are emptied into `folder`.
    static func merge(_ discs: [URL], into folder: URL) throws {
        let fm = FileManager.default
        var copies: [String: [(disc: Int, rel: String, url: URL)]] = [:], order: [String] = []
        for (i, root) in discs.enumerated() {
            let base = root.standardizedFileURL.path + "/"
            guard let e = fm.enumerator(at: root, includingPropertiesForKeys: [.isDirectoryKey]) else { continue }
            for case let url as URL in e where (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) != true {
                let rel = String(url.standardizedFileURL.path.dropFirst(base.count))
                if copies[rel.lowercased()] == nil { order.append(rel.lowercased()) }
                copies[rel.lowercased(), default: []].append((i + 1, rel, url))
            }
        }
        func size(_ u: URL) -> Int { (try? u.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? -1 }
        func put(_ url: URL, at rel: String) throws {
            let target = folder.appendingPathComponent(rel)
            try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            try fm.moveItem(at: url, to: target)
        }
        for key in order {
            guard let all = copies[key], let first = all.first else { continue }
            let same = all.dropFirst().allSatisfy { size($0.url) == size(first.url) && fm.contentsEqual(atPath: $0.url.path, andPath: first.url.path) }
            if same { try put(first.url, at: first.rel); continue }
            for c in all {
                let n = c.rel as NSString, ext = n.pathExtension
                let numbered = n.deletingPathExtension + "\(c.disc)" + (ext.isEmpty ? "" : "." + ext)
                try put(c.url, at: numbered)
            }
        }
    }

    // MARK: A zip around an image

    /// Of a zip's entries, the disc image to open, its sheet first: nil when
    /// the zip holds anything else (a game's own files, which may include
    /// .bin and .img files of their own) or more than one disc. Notes and
    /// pictures beside the image don't count.
    static func choice(_ names: [String]) -> [String]? {
        func ext(_ n: String) -> String { (n as NSString).pathExtension.lowercased() }
        func base(_ n: String) -> String { (n as NSString).lastPathComponent.lowercased() }
        let beside: Set<String> = ["txt", "nfo", "diz", "sfv", "md5", "jpg", "jpeg", "png", "pdf", "url", "xml"]
        let all = names.filter { !$0.hasPrefix("__MACOSX") && !base($0).hasPrefix(".") && !beside.contains(ext($0)) }
        let cues = all.filter { ext($0) == "cue" }
        let allowed = read.union(sheets).union(cues.isEmpty ? [] : sounds)
        guard !all.isEmpty, all.allSatisfy({ allowed.contains(ext($0)) }), cues.count <= 1 else { return nil }
        let files = all.filter { !sheets.contains(ext($0)) }
        if let cue = cues.first { return [cue] + files.filter { $0 != cue }.sorted() }
        return files.count == 1 ? files : nil
    }
}
