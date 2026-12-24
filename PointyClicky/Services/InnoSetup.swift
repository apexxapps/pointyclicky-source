// Android: services/InnoSetup.kt (the decoders through cpp/pc_decode_jni.c) (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A reader for Inno Setup installers, which is what GOG's Windows downloads
/// are (setup_<game>.exe, sometimes with setup_<game>-1.bin parts beside it).
/// Nothing in the installer is ever run: the .exe is read as data. Its
/// headers say which files it holds and where; the files themselves sit in
/// LZMA, LZMA2 or zlib "chunks" after the setup program or in the .bin parts.
///
/// The layout follows innoextract by Daniel Scharrer (zlib licence), whose
/// source is the format's best description; this is a port of the parts
/// PointyClicky needs, for Inno Setup 4.1.6 and later (GOG's installers are
/// 5.2 to 6.x), not a copy. GOG's newer installers split big files into
/// zlib-packed parts named in the headers ("GOG Galaxy" parts); those are
/// joined back up here as innoextract does.
struct InnoSetup {
    enum InnoError: Error {
        case notInno, unsupported(String), corrupt(String), missingPart(String), incomplete, encrypted
    }

    // MARK: Versions

    /// Inno's data version as one number, a.b.c.d → 0xAABBCCDD, plus whether
    /// strings are UTF-16 (the "(u)" builds; every build from 6.0 on).
    struct Version: CustomStringConvertible {
        var value: UInt32
        var unicode: Bool
        static func v(_ a: UInt32, _ b: UInt32, _ c: UInt32, _ d: UInt32 = 0) -> UInt32 { a << 24 | b << 16 | c << 8 | d }
        static func >= (l: Version, r: UInt32) -> Bool { l.value >= r }
        static func < (l: Version, r: UInt32) -> Bool { l.value < r }
        static func == (l: Version, r: UInt32) -> Bool { l.value == r }
        var description: String {
            "\(value >> 24).\(value >> 16 & 0xff).\(value >> 8 & 0xff)" + (value & 0xff != 0 ? ".\(value & 0xff)" : "") + (unicode ? " (u)" : "")
        }

        /// "Inno Setup Setup Data (5.5.7) (u)": the highest a.b.c[.d] in brackets.
        static func parse(_ text: String) -> Version? {
            guard text.contains("Inno Setup") else { return nil }
            var best: UInt32 = 0
            let scanner = text as NSString
            var at = 0
            while true {
                let r = scanner.range(of: "(", range: NSRange(location: at, length: scanner.length - at))
                guard r.location != NSNotFound else { break }
                at = r.location + 1
                let rest = scanner.substring(from: at)
                let digits = rest.prefix { $0.isNumber || $0 == "." || $0 == "a" }
                let parts = digits.replacingOccurrences(of: "a", with: "").split(separator: ".").compactMap { UInt32($0) }
                if parts.count >= 3 {
                    best = max(best, v(parts[0], parts[1], parts[2], parts.count > 3 ? parts[3] : 0))
                }
            }
            guard best != 0 else { return nil }
            let unicode = best >= v(6, 3, 0) || text.contains("(u)") || text.contains("(U)")
            return Version(value: best, unicode: unicode)
        }

        /// Some Inno versions changed the format without changing the version
        /// string; the alternatives are tried in order until one reads cleanly.
        var candidates: [Version] {
            let alt: [UInt32: [UInt32]] = [
                Self.v(5, 3, 10): [Self.v(5, 3, 10, 1)],
                Self.v(5, 4, 2): [Self.v(5, 4, 2, 1)],
                Self.v(5, 5, 0): [Self.v(5, 5, 0, 1)],
                Self.v(5, 5, 7): [Self.v(5, 5, 7, 1), Self.v(5, 6, 0)],
            ]
            return [self] + (alt[value] ?? []).map { Version(value: $0, unicode: unicode) }
        }
    }

    enum Compression { case stored, zlib, bzip2, lzma1, lzma2, unknown }

    // MARK: What's inside

    struct FileEntry {
        var destination: String
        let location: Int
        let languages: String
        let check: String
        let beforeInstall: String
        let afterInstall: String
    }

    struct DataEntry {
        let firstSlice: Int
        let chunkOffset: UInt64
        let fileOffset: UInt64
        let fileSize: UInt64
        let chunkSize: UInt64
        let compressed: Bool
        let encrypted: Bool
        let callFilter: Bool
    }

    let url: URL
    let version: Version
    let compression: Compression
    let files: [FileEntry]
    let data: [DataEntry]
    let appName: String
    private let dataOffset: UInt64
    private let slicesPerDisk: Int
    private let baseNames: [String]
    /// .bin parts given by hand (chosen in Files alongside the .exe); otherwise
    /// they're looked for beside it.
    var extraParts: [URL] = []
    /// The language to take where the installer holds several (GameLanguage; English when it hasn't this one).
    var language = GameLanguage.english

    init(url: URL) throws {
        self.url = url
        let h = try FileHandle(forReadingFrom: url)
        defer { try? h.close() }
        let size = try h.seekToEnd()
        // Where the setup's headers and data are: a table the setup program
        // carries as a resource (5.1.5 on), or points to from offset 0x30.
        guard let table = try Self.loaderTable(h, size: size) else { throw InnoError.notInno }
        dataOffset = table.data
        try h.seek(toOffset: table.header)
        let stamp = h.readData(ofLength: 64)
        guard stamp.count == 64 else { throw InnoError.incomplete }
        let text = String(decoding: stamp.prefix { $0 != 0 }, as: UTF8.self)
        guard let listed = Version.parse(text) else { throw InnoError.unsupported(text) }
        // 6.5 (2025) reworked the headers again; GOG's installers are older.
        guard listed >= Version.v(4, 1, 6), listed < Version.v(6, 5, 0) else { throw InnoError.unsupported(text) }
        let main = try Self.readBlock(h)
        let second = try Self.readBlock(h)
        var lastError: Error = InnoError.corrupt("headers")
        for candidate in listed.candidates {
            do {
                var r = Reader(main, version: candidate)
                let header = try Header.load(&r)
                let files = try Self.loadEntries(&r, header)
                var d = Reader(second, version: candidate)
                var entries: [DataEntry] = []
                for _ in 0..<header.counts.data { entries.append(try Self.loadData(&d, compression: header.compression)) }
                guard d.atEnd else { throw InnoError.corrupt("data entries") }
                guard files.allSatisfy({ $0.location < entries.count || $0.location == Int(UInt32.max) }) else { throw InnoError.corrupt("locations") }
                version = candidate
                compression = header.compression
                self.files = files
                data = entries
                appName = header.appName
                slicesPerDisk = max(1, header.slicesPerDisk)
                let stem = url.deletingPathExtension().lastPathComponent
                baseNames = [stem, header.baseFilename].filter { !$0.isEmpty }
                return
            } catch {
                lastError = error
            }
        }
        throw lastError
    }

    // MARK: Finding the headers

    private struct Table { let header: UInt64; let data: UInt64 }

    private static let loaderMagics: [([UInt8], UInt32)] = [
        (Array("rDlPtS02".utf8) + [0x87, 0x65, 0x56, 0x78], Version.v(1, 2, 10)),
        (Array("rDlPtS04".utf8) + [0x87, 0x65, 0x56, 0x78], Version.v(4, 0, 0)),
        (Array("rDlPtS05".utf8) + [0x87, 0x65, 0x56, 0x78], Version.v(4, 0, 3)),
        (Array("rDlPtS06".utf8) + [0x87, 0x65, 0x56, 0x78], Version.v(4, 0, 10)),
        (Array("rDlPtS07".utf8) + [0x87, 0x65, 0x56, 0x78], Version.v(4, 1, 6)),
        (Array("rDlPtS".utf8) + [0xcd, 0xe6, 0xd7, 0x7b, 0x0b, 0x2a], Version.v(5, 1, 5)),
        (Array("nS5W7dT".utf8) + [0x83, 0xaa, 0x1b, 0x0f, 0x6a], Version.v(5, 1, 5)),
    ]

    /// Whether a file's bytes rule out an Inno Setup installer: a program a game
    /// runs (King's Quest VII's SIERRA.EXE, its INSTALL.EXE), never a setup to open.
    /// A file that can't be read isn't ruled out: the import's own reading decides.
    static func ruledOut(_ url: URL) -> Bool {
        guard let h = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? h.close() }
        guard let size = try? h.seekToEnd() else { return false }
        return (try? loaderTable(h, size: size)) == nil
    }

    private static func loaderTable(_ h: FileHandle, size: UInt64) throws -> Table? {
        // Before 5.1.5: "Inno" at 0x30, then the table's offset and its complement.
        try h.seek(toOffset: 0x30)
        let old = h.readData(ofLength: 12)
        if old.count == 12, old.u32(0) == 0x6f6e_6e49, old.u32(4) == ~old.u32(8),
           let t = try table(h, at: UInt64(old.u32(4)), size: size) { return t }
        // 5.1.5 on: resource 11111 of type RCDATA in the setup program.
        if let at = try peResource(h, name: 11111, type: 10), let t = try table(h, at: at, size: size) { return t }
        return nil
    }

    private static func table(_ h: FileHandle, at: UInt64, size: UInt64) throws -> Table? {
        guard at + 64 <= size else { return nil }
        try h.seek(toOffset: at)
        let b = h.readData(ofLength: 64)
        guard b.count == 64, let known = loaderMagics.first(where: { Array(b.prefix(12)) == $0.0 }) else { return nil }
        let v = known.1
        // Revision 2 (Inno Setup 6.5 on) widened the offsets to 64 bits.
        if v >= Version.v(5, 1, 5), b.u32(12) >= 2 {
            let header = b.u64(40), data = b.u64(48)
            guard header > 0, header < size, data < size else { return nil }
            return Table(header: header, data: data)
        }
        var i = 12
        if v >= Version.v(5, 1, 5) { i += 4 }          // revision
        i += 4                                          // total size
        i += 4                                          // setup program's offset
        if v < Version.v(4, 1, 6) { i += 4 }           // its compressed size
        i += 4 + 4                                      // its size, its checksum
        if v < Version.v(4, 0, 0) { i += 4 }           // messages
        let header = UInt64(b.u32(i)), data = UInt64(b.u32(i + 4))
        guard header > 0, header < size, data < size else { return nil }
        return Table(header: header, data: data)
    }

    /// A resource's file offset in a PE program: type → name → first language.
    private static func peResource(_ h: FileHandle, name: UInt32, type: UInt32) throws -> UInt64? {
        func read(_ at: UInt64, _ n: Int) throws -> Data? {
            try h.seek(toOffset: at)
            let d = h.readData(ofLength: n)
            return d.count == n ? d : nil
        }
        guard let mz = try read(0, 64), mz.u16(0) == 0x5a4d else { return nil }
        let pe = UInt64(mz.u32(0x3c))
        guard let coff = try read(pe, 24), coff.u32(0) == 0x0000_4550 else { return nil }
        let sections = Int(coff.u16(6))
        let optionalSize = UInt64(coff.u16(20))
        let optionalAt = pe + 24
        guard let opt = try read(optionalAt, Int(optionalSize)), opt.count >= 2 else { return nil }
        let dirsAt = opt.u16(0) == 0x20b ? 108 : 92          // PE32+ or PE32: count of data directories
        guard opt.count >= dirsAt + 4 + 24, opt.u32(dirsAt) >= 3 else { return nil }
        let rsrcVA = opt.u32(dirsAt + 4 + 16)
        guard rsrcVA != 0, let table = try read(optionalAt + optionalSize, sections * 40) else { return nil }
        func fileOffset(_ va: UInt32) -> UInt64? {
            for s in 0..<sections {
                let vsize = table.u32(s * 40 + 8), vaddr = table.u32(s * 40 + 12), raw = table.u32(s * 40 + 20)
                if va >= vaddr, va < vaddr &+ max(vsize, 1) { return UInt64(va - vaddr) + UInt64(raw) }
            }
            return nil
        }
        guard let root = fileOffset(rsrcVA) else { return nil }
        /// The entry for `id` (or the first, for nil) in the directory at `dir`.
        func entry(_ dir: UInt64, _ id: UInt32?) throws -> UInt32? {
            guard let head = try read(dir, 16) else { return nil }
            let named = Int(head.u16(12)), ids = Int(head.u16(14))
            guard named + ids > 0, let list = try read(dir + 16, (named + ids) * 8) else { return nil }
            if id == nil { return list.u32(4) }
            for k in named..<(named + ids) where list.u32(k * 8) == id! { return list.u32(k * 8 + 4) }
            return nil
        }
        guard let t = try entry(root, type), t & 0x8000_0000 != 0,
              let n = try entry(root + UInt64(t & 0x7fff_ffff), name), n & 0x8000_0000 != 0,
              let l = try entry(root + UInt64(n & 0x7fff_ffff), nil), l & 0x8000_0000 == 0,
              let leaf = try read(root + UInt64(l), 8) else { return nil }
        return fileOffset(leaf.u32(0))
    }

    /// One compressed header block: CRC, size, a compressed flag, then the
    /// size in 4 KB pieces each led by its own CRC; LZMA inside.
    private static func readBlock(_ h: FileHandle) throws -> Data {
        let head = h.readData(ofLength: 9)
        guard head.count == 9 else { throw InnoError.incomplete }
        guard pc_crc32(0, head.bytes(4, 5), 5) == head.u32(0) else { throw InnoError.corrupt("block header") }
        let stored = Int(head.u32(4))
        let compressed = head[head.startIndex + 8] != 0
        guard stored < 256 << 20 else { throw InnoError.corrupt("block size") }
        let raw = h.readData(ofLength: stored)
        guard raw.count == stored else { throw InnoError.incomplete }
        var body = Data(capacity: stored)
        var at = 0
        while at < stored {
            guard at + 4 < stored else { throw InnoError.corrupt("block") }
            let n = min(4096, stored - at - 4)
            guard pc_crc32(0, raw.bytes(at + 4, n), n) == raw.u32(at) else { throw InnoError.corrupt("block CRC") }
            body.append(raw.subdata(in: (raw.startIndex + at + 4)..<(raw.startIndex + at + 4 + n)))
            at += 4 + n
        }
        guard compressed else { return body }
        guard body.count > 5 else { throw InnoError.corrupt("block") }
        var out = Data()
        let decoder = try Decoder(.lzma1, props: body.prefix(5))
        try decoder.decodeAll(body.dropFirst(5)) { out.append($0) }
        return out
    }

    // MARK: The headers

    /// The setup's main header: only what the rest needs is kept.
    private struct Header {
        var appName = "", baseFilename = ""
        var counts = (languages: 0, messages: 0, permissions: 0, types: 0, components: 0, tasks: 0,
                      directories: 0, files: 0, data: 0, icons: 0, ini: 0, registry: 0, deletes: 0,
                      uninstallDeletes: 0, runs: 0, uninstallRuns: 0)
        var compression = Compression.lzma1
        var encryptionUsed = false
        var slicesPerDisk = 1

        static func load(_ r: inout Reader) throws -> Header {
            let v = r.version
            var h = Header()
            h.appName = try r.string()                                  // app name
            try r.skipStrings(5)                                        // versioned name, id, copyright, publisher, publisher URL
            if v >= Version.v(5, 1, 13) { try r.skipStrings(1) }        // support phone
            try r.skipStrings(5)                                        // support URL, updates URL, version, default dir, default group
            h.baseFilename = try r.string()
            if v < Version.v(5, 2, 5) { try r.skipStrings(3) }          // licence, info before, info after
            try r.skipStrings(4)                                        // uninstall files dir, uninstall name, uninstall icon, mutex
            try r.skipStrings(2)                                        // default user name, organisation
            try r.skipStrings(1)                                        // default serial
            if v < Version.v(5, 2, 5) { try r.skipStrings(1) }          // compiled code
            if v >= Version.v(4, 2, 4) { try r.skipStrings(4) }         // readme, contact, comments, modify path
            if v >= Version.v(5, 3, 8) { try r.skipStrings(1) }
            if v >= Version.v(5, 3, 10) { try r.skipStrings(1) }
            if v >= Version.v(5, 5, 0) { try r.skipStrings(1) }
            if v >= Version.v(5, 5, 6) { try r.skipStrings(1) }
            if v >= Version.v(5, 6, 1) { try r.skipStrings(2) }
            if v >= Version.v(6, 3, 0) { try r.skipStrings(2) }        // architecture expressions
            if v >= Version.v(6, 4, 2) { try r.skipStrings(1) }        // close-applications exclusions
            if v >= Version.v(5, 2, 5) { try r.skipStrings(3) }
            if v >= Version.v(5, 2, 1) && v < Version.v(5, 3, 10) { try r.skipStrings(1) }
            if v >= Version.v(5, 2, 5) { try r.skipStrings(1) }         // compiled code
            if !v.unicode { try r.skip(32) }                            // lead bytes
            h.counts.languages = try r.count()
            if v >= Version.v(4, 2, 1) { h.counts.messages = try r.count() }
            if v >= Version.v(4, 1, 0) { h.counts.permissions = try r.count() }
            h.counts.types = try r.count(); h.counts.components = try r.count(); h.counts.tasks = try r.count()
            h.counts.directories = try r.count(); h.counts.files = try r.count(); h.counts.data = try r.count()
            h.counts.icons = try r.count(); h.counts.ini = try r.count(); h.counts.registry = try r.count()
            h.counts.deletes = try r.count(); h.counts.uninstallDeletes = try r.count()
            h.counts.runs = try r.count(); h.counts.uninstallRuns = try r.count()
            try r.skip(20)                                              // Windows versions (min, only below)
            if v < Version.v(6, 4, 0, 1) { try r.skip(8) }              // back colours
            if v < Version.v(5, 5, 7) { try r.skip(4) }                 // image back colour
            if v < Version.v(5, 0, 4) { try r.skip(4) }                 // small image back colour
            if v >= Version.v(6, 0, 0) { try r.skip(1 + 4 + 4) }        // wizard style, resize x, y
            if v >= Version.v(5, 5, 7) { try r.skip(1) }                // image alpha format
            if v >= Version.v(6, 4, 0) { try r.skip(4) }                // password check
            else if v >= Version.v(5, 3, 9) { try r.skip(20) }
            else if v >= Version.v(4, 2, 0) { try r.skip(16) }
            else { try r.skip(4) }
            if v >= Version.v(6, 4, 0) { try r.skip(44) }               // password salt
            else if v >= Version.v(4, 2, 2) { try r.skip(8) }
            try r.skip(8)                                               // extra disk space
            h.slicesPerDisk = Int(try r.u32())
            if v < Version.v(5, 0, 0) { try r.skip(1) }                 // install mode
            try r.skip(1)                                               // uninstall log mode
            if v < Version.v(5, 0, 0) { try r.skip(1) }                 // uninstall style
            try r.skip(1)                                               // dir exists warning
            try r.skip(1)                                               // privileges required
            if v >= Version.v(5, 7, 0) { try r.skip(1) }                // privileges override flags (2)
            if v >= Version.v(4, 0, 10) { try r.skip(2) }               // language dialog, detection
            let method = try r.u8()
            let methods: [Compression]
            if v >= Version.v(5, 3, 9) { methods = [.stored, .zlib, .bzip2, .lzma1, .lzma2] }
            else if v >= Version.v(4, 2, 6) { methods = [.stored, .zlib, .bzip2, .lzma1] }
            else if v >= Version.v(4, 2, 5) { methods = [.stored, .bzip2, .lzma1] }
            else { methods = [.zlib, .bzip2, .lzma1] }
            h.compression = Int(method) < methods.count ? methods[Int(method)] : .unknown
            if v < Version.v(6, 3, 0) && v >= Version.v(5, 1, 0) { try r.skip(2) }   // architectures
            if v >= Version.v(5, 2, 1) && v < Version.v(5, 3, 10) { try r.skip(8) }  // signed uninstaller
            if v >= Version.v(5, 3, 3) { try r.skip(2) }                // dir page, group page
            if v >= Version.v(5, 5, 0) { try r.skip(8) }                // uninstall display size
            else if v >= Version.v(5, 3, 6) { try r.skip(4) }
            if v == Version.v(5, 3, 10, 1) || v == Version.v(5, 4, 2, 1) || v == Version.v(5, 5, 0, 1) { try r.skip(1) }
            // The option flags: their number depends on the version; one matters here.
            var flags: [String] = ["DisableStartupPrompt"]
            if v < Version.v(5, 3, 10) { flags.append("Uninstallable") }
            flags.append("CreateAppDir")
            if v < Version.v(5, 3, 3) { flags.append("DisableDirPage") }
            if v < Version.v(5, 3, 3) { flags.append("DisableProgramGroupPage") }
            flags += ["AllowNoIcons", "AlwaysRestart", "AlwaysUsePersonalGroup"]
            if v < Version.v(6, 4, 0, 1) { flags += ["WindowVisible", "WindowShowCaption", "WindowResizable", "WindowStartMaximized"] }
            flags.append("EnableDirDoesntExistWarning")
            if v < Version.v(4, 1, 2) { flags.append("DisableAppendDir") }
            flags += ["Password", "AllowRootDirectory", "DisableFinishedPage"]
            if v < Version.v(5, 6, 1) { flags.append("ChangesAssociations") }
            if v < Version.v(5, 3, 8) { flags.append("CreateUninstallRegKey") }
            flags.append("UsePreviousAppDir")
            if v < Version.v(6, 4, 0, 1) { flags.append("BackColorHorizontal") }
            flags += ["UsePreviousGroup", "UpdateUninstallLogAppName", "UsePreviousSetupType",
                      "DisableReadyMemo", "AlwaysShowComponentsList", "FlatComponentsList", "ShowComponentSizes",
                      "UsePreviousTasks", "DisableReadyPage", "AlwaysShowDirOnReadyPage", "AlwaysShowGroupOnReadyPage"]
            if v < Version.v(4, 1, 5) { flags.append("BzipUsed") }
            flags += ["AllowUNCPath", "UserInfoPage", "UsePreviousUserInfo", "UninstallRestartComputer",
                      "RestartIfNeededByRun", "ShowTasksTreeLines"]
            if v < Version.v(4, 0, 10) { flags.append("ShowLanguageDialog") }
            if v >= Version.v(4, 0, 1) && v < Version.v(4, 0, 10) { flags.append("DetectLanguageUsingLocale") }
            if v >= Version.v(4, 0, 9) { flags.append("AllowCancelDuringInstall") }
            if v >= Version.v(4, 1, 3) { flags.append("WizardImageStretch") }
            if v >= Version.v(4, 1, 8) { flags += ["AppendDefaultDirName", "AppendDefaultGroupName"] }
            if v >= Version.v(4, 2, 2) { flags.append("EncryptionUsed") }
            if v >= Version.v(5, 0, 4) && v < Version.v(5, 6, 1) { flags.append("ChangesEnvironment") }
            if v >= Version.v(5, 1, 7) && !v.unicode { flags.append("ShowUndisplayableLanguages") }
            if v >= Version.v(5, 1, 13) { flags.append("SetupLogging") }
            if v >= Version.v(5, 2, 1) { flags.append("SignedUninstaller") }
            if v >= Version.v(5, 3, 8) { flags.append("UsePreviousLanguage") }
            if v >= Version.v(5, 3, 9) { flags.append("DisableWelcomePage") }
            if v >= Version.v(5, 5, 0) { flags += ["CloseApplications", "RestartApplications", "AllowNetworkDrive"] }
            if v >= Version.v(5, 5, 7) { flags.append("ForceCloseApplications") }
            if v >= Version.v(6, 0, 0) { flags += ["AppNameHasConsts", "UsePreviousPrivileges", "WizardResizable"] }
            if v >= Version.v(6, 3, 0) { flags.append("UninstallLogging") }
            let set = try r.flags(flags.count)
            if let i = flags.firstIndex(of: "EncryptionUsed") { h.encryptionUsed = set[i] }
            return h
        }
    }

    /// Everything between the main header and the data entries, read in order
    /// (each kind's size depends on the version); the file entries are kept.
    private static func loadEntries(_ r: inout Reader, _ h: Header) throws -> [FileEntry] {
        let v = r.version
        func winver() throws { try r.skip(20) }
        func condition() throws -> (languages: String, check: String, after: String, before: String) {
            try r.skipStrings(2)                                       // components, tasks
            let languages = v >= Version.v(4, 0, 1) ? try r.string() : ""
            let check = try r.string()
            var after = "", before = ""
            if v >= Version.v(4, 1, 0) { after = try r.string(); before = try r.string() }
            return (languages, check, after, before)
        }
        for _ in 0..<h.counts.languages {
            try r.skipStrings(2)                                       // name, language name
            if v == Version.v(5, 5, 7, 1) { try r.skipStrings(1) }
            try r.skipStrings(5)                                       // four fonts, data
            if v >= Version.v(4, 0, 1) { try r.skipStrings(3) }
            try r.skip(4)                                              // language id
            if v >= Version.v(4, 2, 2) && (!v.unicode || v < Version.v(5, 3, 0)) { try r.skip(4) }  // codepage
            try r.skip(4)                                              // dialog font size
            if v < Version.v(4, 1, 0) { try r.skip(4) }
            try r.skip(12)                                             // title, welcome, copyright font sizes
            if v == Version.v(5, 5, 7, 1) { try r.skip(4) }
            if v >= Version.v(5, 2, 3) { try r.skip(1) }               // right to left
        }
        for _ in 0..<h.counts.messages { try r.skipStrings(2); try r.skip(4) }
        for _ in 0..<h.counts.permissions { try r.skipStrings(1) }
        for _ in 0..<h.counts.types {
            try r.skipStrings(2)
            if v >= Version.v(4, 0, 1) { try r.skipStrings(1) }
            try r.skipStrings(1)                                       // check
            try winver()
            _ = try r.flags(1)
            if v >= Version.v(4, 0, 3) { try r.skip(1) }
            try r.skip(8)
        }
        for _ in 0..<h.counts.components {
            try r.skipStrings(3)
            if v >= Version.v(4, 0, 1) { try r.skipStrings(1) }
            try r.skipStrings(1)
            try r.skip(8 + 4 + 1)                                      // extra space, level, used
            try winver()
            _ = try r.flags(v >= Version.v(4, 2, 3) ? 5 : 4)
            try r.skip(8)
        }
        for _ in 0..<h.counts.tasks {
            try r.skipStrings(4)
            if v >= Version.v(4, 0, 1) { try r.skipStrings(1) }
            try r.skipStrings(1)
            try r.skip(4 + 1)
            try winver()
            _ = try r.flags(v >= Version.v(4, 2, 3) ? 5 : 4)
        }
        for _ in 0..<h.counts.directories {
            try r.skipStrings(1)
            _ = try condition()
            if v >= Version.v(4, 0, 11) && v < Version.v(4, 1, 0) { try r.skipStrings(1) }
            try r.skip(4)                                              // attributes
            try winver()
            if v >= Version.v(4, 1, 0) { try r.skip(2) }
            _ = try r.flags(v >= Version.v(5, 2, 0) ? 5 : 3)
        }
        var files: [FileEntry] = []
        for _ in 0..<h.counts.files {
            try r.skipStrings(1)                                       // source
            let destination = try r.string()
            try r.skipStrings(1)                                       // font name
            if v >= Version.v(5, 2, 5) { try r.skipStrings(1) }        // assembly name
            let c = try condition()
            try winver()
            let location = Int(try r.u32())
            try r.skip(4 + 8)                                          // attributes, external size
            if v >= Version.v(4, 1, 0) { try r.skip(2) }
            var n = 20
            if v >= Version.v(4, 0, 5) { n += 1 }
            if v >= Version.v(4, 1, 8) { n += 1 }
            if v >= Version.v(4, 2, 1) { n += 1 }
            if v >= Version.v(4, 2, 5) { n += 1 }
            if v >= Version.v(5, 0, 3) { n += 1 }
            if v >= Version.v(5, 1, 0) { n += 1 }
            if v >= Version.v(5, 1, 2) { n += 2 }
            if v >= Version.v(5, 2, 0) { n += 3 }
            if v >= Version.v(5, 2, 5) { n += 1 }
            _ = try r.flags(n)
            try r.skip(1)                                              // file type
            files.append(FileEntry(destination: destination, location: location, languages: c.languages,
                                   check: c.check, beforeInstall: c.before, afterInstall: c.after))
        }
        for _ in 0..<h.counts.icons {
            try r.skipStrings(6)
            _ = try condition()
            if v >= Version.v(5, 3, 5) { try r.skipStrings(1) }
            if v >= Version.v(6, 1, 0) { try r.skip(16) }
            try winver()
            try r.skip(4 + 4 + 1 + 2)                                  // icon index, show command, close on exit, hotkey
            var n = 3
            if v >= Version.v(5, 0, 3) && v < Version.v(6, 3, 0) { n += 1 }
            if v >= Version.v(5, 4, 2) { n += 1 }
            if v >= Version.v(5, 5, 0) { n += 1 }
            if v >= Version.v(6, 1, 0) { n += 1 }
            _ = try r.flags(n)
        }
        for _ in 0..<h.counts.ini {
            try r.skipStrings(4)
            _ = try condition()
            try winver()
            _ = try r.flags(5)
        }
        for _ in 0..<h.counts.registry {
            try r.skipStrings(3)
            _ = try condition()
            if v >= Version.v(4, 0, 11) && v < Version.v(4, 1, 0) { try r.skipStrings(1) }
            try winver()
            try r.skip(4)                                              // hive
            if v >= Version.v(4, 1, 0) { try r.skip(2) }
            try r.skip(1)                                              // type
            _ = try r.flags(v >= Version.v(5, 1, 0) ? 12 : 10)
        }
        for _ in 0..<(h.counts.deletes + h.counts.uninstallDeletes) {
            try r.skipStrings(1)
            _ = try condition()
            try winver()
            try r.skip(1)
        }
        for _ in 0..<(h.counts.runs + h.counts.uninstallRuns) {
            try r.skipStrings(5)                                       // name, parameters, working dir, run once id, status
            if v >= Version.v(5, 1, 13) { try r.skipStrings(1) }       // verb
            try r.skipStrings(1)                                       // description
            _ = try condition()
            try winver()
            try r.skip(4 + 1)                                          // show command, wait
            var n = 7
            if v >= Version.v(5, 1, 10) { n += 2 }
            if v >= Version.v(5, 2, 0) { n += 1 }
            if v >= Version.v(6, 1, 0) { n += 1 }
            if v >= Version.v(6, 3, 0) { n += 1 }
            _ = try r.flags(n)
        }
        // Wizard images, small images, then the decompressor and decryption DLLs.
        for _ in 0..<2 {
            let count = v >= Version.v(5, 6, 0) ? Int(try r.u32()) : 1
            try r.skipStrings(count)
        }
        if h.compression == .bzip2 || (h.compression == .zlib && v >= Version.v(4, 2, 6)) { try r.skipStrings(1) }
        if h.encryptionUsed && v < Version.v(6, 4, 0) { try r.skipStrings(1) }
        // A clean read ends exactly at the block's end: that's how a version guess is proved.
        guard r.atEnd else { throw InnoError.corrupt("main header") }
        return files
    }

    private static func loadData(_ r: inout Reader, compression: Compression) throws -> DataEntry {
        let v = r.version
        let first = Int(try r.u32())
        _ = try r.u32()                                                // last slice
        let chunkOffset = UInt64(try r.u32())
        let fileOffset = v >= Version.v(4, 0, 1) ? try r.u64() : 0
        let fileSize = try r.u64()
        let chunkSize = try r.u64()
        if v >= Version.v(6, 4, 0) { try r.skip(32) }
        else if v >= Version.v(5, 3, 9) { try r.skip(20) }
        else if v >= Version.v(4, 2, 0) { try r.skip(16) }
        else { try r.skip(4) }
        try r.skip(8 + 8)                                              // file time, file version
        var names = ["VersionInfoValid", "VersionInfoNotValid"]
        // 6.4.3 trimmed the set to five and dropped the signing mode (issrc's Shared.Struct.pas).
        if v >= Version.v(6, 4, 3) { names = ["VersionInfoValid", "TimeStampInUTC", "CallInstructionOptimized", "ChunkEncrypted", "ChunkCompressed"] }
        else {
        if v >= Version.v(4, 0, 10) { names.append("TimeStampInUTC") }
        if v >= Version.v(4, 1, 0) { names.append("IsUninstallerExe") }
        if v >= Version.v(4, 1, 8) { names.append("CallInstructionOptimized") }
        if v >= Version.v(4, 2, 0) { names.append("Touch") }
        if v >= Version.v(4, 2, 2) { names.append("ChunkEncrypted") }
        if v >= Version.v(4, 2, 5) { names.append("ChunkCompressed") }
        if v >= Version.v(5, 1, 13) { names.append("SolidBreak") }
        if v >= Version.v(5, 5, 7) && v < Version.v(6, 3, 0) { names += ["Sign", "SignOnce"] }
        }
        let set = try r.flags(names.count)
        if v >= Version.v(6, 3, 0) && v < Version.v(6, 4, 3) { try r.skip(1) }   // sign mode
        func has(_ n: String) -> Bool { names.firstIndex(of: n).map { set[$0] } ?? false }
        return DataEntry(firstSlice: first, chunkOffset: chunkOffset, fileOffset: fileOffset, fileSize: fileSize,
                         chunkSize: chunkSize, compressed: v < Version.v(4, 2, 5) || has("ChunkCompressed"),
                         encrypted: has("ChunkEncrypted"), callFilter: has("CallInstructionOptimized"))
    }

    // MARK: Which files to write

    /// One file to write: where, and which data entries make it up (more than
    /// one for a GOG Galaxy file split into zlib-packed parts).
    struct Planned {
        let path: String
        let parts: [(location: Int, inflatedSize: UInt64?)]
    }

    /// The files of the game itself: everything installed under the game's
    /// own folder ({app}); where the installer holds several languages, `language`'s
    /// files (English's when it has none for that one, else the one it has).
    func plan() -> [Planned] {
        var out: [Planned] = []
        // GOG Galaxy parts: the first part's before_install names the real file
        // and the part count; each part's after_install gives its sizes.
        var i = 0
        var kept: [(file: FileEntry, parts: [(Int, UInt64?)])] = []
        while i < files.count {
            var f = files[i]
            if let start = Self.call(f.beforeInstall, ["before_install", "before_install_dependency"]),
               let count = start.count >= 3 ? Int(start[2]) : 1 {
                if start.count >= 2, !start[1].isEmpty { f.destination = start[1] }
                var parts: [(Int, UInt64?)] = []
                var j = i
                while j < files.count, parts.count < max(count, 1),
                      let info = Self.call(files[j].afterInstall, ["after_install", "after_install_dependency"]),
                      info.count >= 3, let inflated = UInt64(info[2]) {
                    parts.append((files[j].location, inflated))
                    j += 1
                }
                if parts.isEmpty { parts = [(f.location, nil)]; j = i + 1 }
                kept.append((f, parts))
                i = j
            } else {
                kept.append((f, [(f.location, nil)]))
                i += 1
            }
        }
        // The game's own files ({app}); the installer's temporary ones are never the game's.
        let own: [(path: String, file: FileEntry, parts: [(Int, UInt64?)])] = kept.compactMap { f, parts in
            // A GOG part's real name may come without the {app} prefix: it's still the game's.
            let named = f.destination.hasPrefix("{") ? f.destination : "{app}\\" + f.destination
            return Self.appPath(named).map { ($0, f, parts) }
        }
        let marks = own.map { o in Set(GameLanguage.all.filter { Self.mentions(o.file, $0) }) }
        let (named, counting, taken) = Self.language(asked: language, marks: marks)
        if !named.isEmpty { AppLog.note("InnoSetup: the game's files name \(named.map(\.code)), their own \(counting.map(\.code)); \(language.code) asked, \(taken?.code ?? "all") taken") }
        for (rel, f, parts) in own {
            if let taken, !Self.wanted(f, in: taken) { continue }
            guard parts.allSatisfy({ $0.0 < data.count }) else { continue }
            out.append(Planned(path: rel, parts: parts.map { (location: $0.0, inflatedSize: $0.1) }))
        }
        return out
    }

    /// The language whose files are taken, from the languages each of the game's files names
    /// (`marks`, one set a file). A language counts where a file is its own: marked for it and not
    /// for every language the files name. GOG's one-language installers mark the files every
    /// language shares with all five ('de-DE#it-IT#es-ES#fr-FR#en-US#'), so English is named in the
    /// Spanish one too; taking it dropped every Spanish file, voices and all (The Curse of Monkey
    /// Island, picked from Files, a player's report in 1.6.9). The one asked for if it counts, else
    /// English, else the first that does; when none does, the one asked for or English if any file
    /// names it; nil when no file names either (every file is taken). `-sync-test`'s disc-test holds the cases.
    static func language(asked: GameLanguage, marks: [Set<GameLanguage>])
        -> (named: [GameLanguage], counting: [GameLanguage], taken: GameLanguage?) {
        let named = GameLanguage.all.filter { l in marks.contains { $0.contains(l) } }
        let counting = named.filter { l in marks.contains { $0.contains(l) && !named.allSatisfy($0.contains) } }
        let taken = [asked, .english].first(where: counting.contains) ?? counting.first ?? [asked, .english].first(where: named.contains)
        return (named, counting, taken)
    }

    /// "{app}\DATA\Resource.map" → "DATA/Resource.map"; anything installed
    /// elsewhere (Windows' folders, {tmp}) is nil.
    static func appPath(_ destination: String) -> String? {
        let d = destination.replacingOccurrences(of: "\\", with: "/")
        guard d.lowercased().hasPrefix("{app}") else { return nil }
        let rel = d.dropFirst(5).drop { $0 == "/" }
        return rel.isEmpty ? nil : String(rel)
    }

    /// The languages a file is for: Inno's own Languages: list ("english
    /// german"), or GOG's check_if_install('en-US#de-DE#', …) list.
    private static func languages(_ f: FileEntry) -> [(name: String, negated: Bool)] {
        var out = f.languages.split(whereSeparator: { $0 == " " || $0 == "," }).map { (name: String($0).lowercased(), negated: false) }
        if let check = call(f.check, ["check_if_install"]), let first = check.first {
            for token in first.split(separator: "#") {
                let t = token.trimmingCharacters(in: .whitespaces)
                guard !t.isEmpty else { continue }
                out.append(t.hasPrefix("!") ? (String(t.dropFirst()).lowercased(), true) : (t.lowercased(), false))
            }
        }
        return out
    }
    /// The file names this language (GameLanguage.says: the table decides which word is which).
    private static func mentions(_ f: FileEntry, _ l: GameLanguage) -> Bool { languages(f).contains { l.says($0.name) } }
    /// A file is for this language: marked for none, for it, or only against others.
    private static func wanted(_ f: FileEntry, in language: GameLanguage) -> Bool {
        let l = languages(f)
        if l.isEmpty { return true }
        if l.contains(where: { language.says($0.name) && !$0.negated }) { return true }
        return l.allSatisfy(\.negated) && !l.contains { language.says($0.name) }
    }

    /// The arguments of a Pascal call like before_install('abc', 'name.dat', 3).
    static func call(_ code: String, _ names: [String]) -> [String]? {
        let s = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let paren = s.firstIndex(of: "("), names.contains(s[..<paren].trimmingCharacters(in: .whitespaces)),
              let close = s.lastIndex(of: ")"), close > paren else { return nil }
        var args: [String] = [], cur = "", quoted = false
        var k = s.index(after: paren)
        while k < close {
            let ch = s[k]
            if quoted {
                if ch == "'" {
                    let next = s.index(after: k)
                    if next < close, s[next] == "'" { cur.append("'"); k = next } else { quoted = false }
                } else { cur.append(ch) }
            } else if ch == "'" { quoted = true }
            else if ch == "," { args.append(cur.trimmingCharacters(in: .whitespaces)); cur = "" }
            else { cur.append(ch) }
            k = s.index(after: k)
        }
        args.append(cur.trimmingCharacters(in: .whitespaces))
        return args
    }

    // MARK: Extracting

    /// Writes the game's files under `destination`, streaming: each chunk is
    /// decoded once, front to back, and nothing is held whole in memory.
    /// `progress`: the files' bytes written over all of them, 0…1. By bytes,
    /// not chunks: a GOG installer is often one solid chunk, which would sit
    /// at 0% and then jump to the end.
    func extract(to destination: URL, progress: (Double) -> Void = { _ in }) throws {
        let fm = FileManager.default
        try fm.createDirectory(at: destination, withIntermediateDirectories: true)
        let planned = plan()
        // Where each data entry goes: a whole file, or one part of one.
        struct Target { let url: URL; let offset: UInt64; let inflate: Bool }
        var targets: [Int: [Target]] = [:]
        var seen: Set<String> = []
        for p in planned.reversed() {             // a later entry for the same path wins, as when installing
            guard !seen.contains(p.path.lowercased()), let url = destination.inside(p.path) else { continue }
            seen.insert(p.path.lowercased())
            try fm.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            fm.createFile(atPath: url.path, contents: nil)
            var at: UInt64 = 0
            for part in p.parts {
                targets[part.location, default: []].append(Target(url: url, offset: at, inflate: part.inflatedSize != nil))
                at += part.inflatedSize ?? 0
            }
        }
        // Chunks in the order they sit in the installer; files in each by offset.
        var chunks: [ChunkKey: [Int]] = [:]
        for loc in targets.keys { chunks[ChunkKey(data[loc]), default: []].append(loc) }
        let order = chunks.keys.sorted { ($0.slice, $0.offset) < ($1.slice, $1.offset) }
        let total = Double(max(1, targets.keys.reduce(UInt64(0)) { $0 + data[$1].fileSize }))
        var done: UInt64 = 0
        let slices = try Slices(self)
        defer { slices.close() }
        for key in order {
            let locs = chunks[key]!.sorted { data[$0].fileOffset < data[$1].fileOffset }
            let first = data[locs[0]]
            if first.encrypted { throw InnoError.encrypted }
            try slices.seek(slice: first.firstSlice, offset: first.chunkOffset)
            guard try slices.read(4) == Data("zlb\u{1a}".utf8) else { throw InnoError.corrupt("chunk") }
            let stream = try ChunkStream(slices, size: first.chunkSize, method: first.compressed ? compression : .stored)
            var position: UInt64 = 0
            for loc in locs {
                let entry = data[loc]
                if entry.fileOffset < position { throw InnoError.corrupt("overlapping files") }
                try stream.skip(entry.fileOffset - position)
                position = entry.fileOffset
                let sinks = try targets[loc]!.map { try Sink($0.url, at: $0.offset, inflate: $0.inflate, callFilter: entry.callFilter ? (version >= Version.v(5, 3, 9)) : nil) }
                defer { sinks.forEach { $0.close() } }
                if entry.callFilter && version < Version.v(5, 2, 0) { throw InnoError.unsupported("old call filter") }
                try stream.read(entry.fileSize) { piece in
                    for s in sinks { try s.write(piece) }
                    done += UInt64(piece.count)
                    progress(Double(done) / total)
                }
                for s in sinks { try s.finish() }
                position += entry.fileSize
            }
        }
    }

    private struct ChunkKey: Hashable {
        let slice: Int, offset: UInt64
        init(_ d: DataEntry) { slice = d.firstSlice; offset = d.chunkOffset }
    }

    static func sliceName(_ base: String, _ slice: Int, _ perDisk: Int) -> String {
        perDisk <= 1 ? "\(base)-\(slice + 1).bin"
            : "\(base)-\(slice / perDisk + 1)\(Character(UnicodeScalar(UInt8(97 + slice % perDisk)))).bin"
    }

    /// A slice's .bin part (any case): one given by hand, or one beside the installer.
    func partURL(_ slice: Int) -> URL? {
        let wants = baseNames.map { Self.sliceName($0, slice, slicesPerDisk).lowercased() }
        if let given = extraParts.first(where: { wants.contains($0.lastPathComponent.lowercased()) }) { return given }
        let dir = url.deletingLastPathComponent()
        let names = ((try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? [])
        for want in wants {
            if let n = names.first(where: { $0.lowercased() == want }) { return dir.appendingPathComponent(n) }
        }
        return nil
    }

    /// The data, as one stream across the installer or its .bin parts.
    private final class Slices {
        let setup: InnoSetup
        var handle: FileHandle?
        var current = -1
        var size: UInt64 = 0
        var position: UInt64 = 0

        init(_ setup: InnoSetup) throws { self.setup = setup }

        func close() { try? handle?.close(); handle = nil }

        func open(_ slice: Int) throws {
            if slice == current, handle != nil { return }
            close()
            if setup.dataOffset != 0 {
                guard slice == 0 else { throw InnoError.corrupt("slice") }
                let h = try FileHandle(forReadingFrom: setup.url)
                size = try h.seekToEnd()
                handle = h; current = 0
                return
            }
            guard let part = setup.partURL(slice) else {
                throw InnoError.missingPart(Self.name(setup, slice))
            }
            let h = try FileHandle(forReadingFrom: part)
            let fileSize = try h.seekToEnd()
            try h.seek(toOffset: 0)
            let head = h.readData(ofLength: 12)
            guard head.count == 12, head.prefix(5) == Data("idska".utf8) else { throw InnoError.corrupt("part") }
            size = UInt64(head.u32(8))
            guard size <= fileSize else { throw InnoError.incomplete }
            position = 12
            handle = h; current = slice
        }

        static func name(_ s: InnoSetup, _ slice: Int) -> String { sliceName(s.baseNames[0], slice, s.slicesPerDisk) }

        func seek(slice: Int, offset: UInt64) throws {
            try open(slice)
            let at = offset + setup.dataOffset
            guard at <= size else { throw InnoError.incomplete }
            try handle!.seek(toOffset: at)
            position = at
        }

        /// Up to `count` bytes, moving to the next part at a part's end.
        func read(_ count: Int) throws -> Data {
            var out = Data()
            while out.count < count {
                if position >= size {
                    guard setup.dataOffset == 0 else { break }
                    try open(current + 1)
                }
                let n = Int(min(UInt64(count - out.count), size - position))
                let piece = handle!.readData(ofLength: n)
                if piece.isEmpty { throw InnoError.incomplete }
                out.append(piece)
                position += UInt64(piece.count)
            }
            return out
        }
    }

    /// One chunk's bytes decoded, read front to back.
    private final class ChunkStream {
        let slices: Slices
        var left: UInt64
        let decoder: Decoder?
        var buffer = Data()
        var used = 0                    // how much of `buffer` has been handed out
        var ended = false

        init(_ slices: Slices, size: UInt64, method: Compression) throws {
            self.slices = slices
            left = size
            switch method {
            case .stored: decoder = nil
            case .zlib: decoder = try Decoder(.zlib, props: Data())
            case .lzma1:
                let props = try slices.read(5); left -= 5
                decoder = try Decoder(.lzma1, props: props)
            case .lzma2:
                let props = try slices.read(1); left -= 1
                decoder = try Decoder(.lzma2, props: props)
            case .bzip2, .unknown: throw InnoError.unsupported("compression")
            }
        }

        /// More decoded bytes into `buffer`; false at the end.
        private func fill() throws -> Bool {
            while used == buffer.count {
                if ended { return false }
                used = 0
                let input = left > 0 ? try slices.read(Int(min(left, 256 << 10))) : Data()
                left -= UInt64(input.count)
                guard let decoder else {
                    if input.isEmpty { return false }
                    buffer = input
                    return true
                }
                let (out, end) = try decoder.decode(input, final: left == 0)
                buffer = out
                if end { ended = true }
                if out.isEmpty && input.isEmpty && left == 0 { return false }
            }
            return true
        }

        func skip(_ n: UInt64) throws {
            try read(n) { _ in }
        }

        func read(_ n: UInt64, into sink: (Data) throws -> Void) throws {
            var want = n
            while want > 0 {
                guard try fill() else { throw InnoError.incomplete }
                let take = Int(min(UInt64(buffer.count - used), want))
                try sink(buffer.subdata(in: (buffer.startIndex + used)..<(buffer.startIndex + used + take)))
                used += take
                want -= UInt64(take)
            }
        }
    }

    /// Where one data entry's bytes go: a file, at an offset (a GOG part),
    /// through zlib (GOG parts) or Inno's call-address filter (programs).
    private final class Sink {
        let handle: FileHandle
        let inflater: Decoder?
        var filter: CallFilter?

        init(_ url: URL, at offset: UInt64, inflate: Bool, callFilter flip: Bool?) throws {
            handle = try FileHandle(forWritingTo: url)
            try handle.seek(toOffset: offset)
            inflater = inflate ? try Decoder(.zlib, props: Data()) : nil
            filter = flip.map { CallFilter(flip: $0) }
        }

        func write(_ piece: Data) throws {
            var bytes = piece
            if filter != nil { bytes = filter!.decode(bytes) }
            if let inflater {
                let (out, _) = try inflater.decode(bytes, final: false)
                if !out.isEmpty { try handle.write(contentsOf: out) }
            } else {
                try handle.write(contentsOf: bytes)
            }
        }

        func finish() throws {
            if filter != nil { let tail = filter!.flush(); if !tail.isEmpty { try handle.write(contentsOf: tail) } }
            if let inflater {
                let (out, _) = try inflater.decode(Data(), final: true)
                if !out.isEmpty { try handle.write(contentsOf: out) }
            }
        }

        func close() { try? handle.close() }
    }

    /// Inno Setup 5.2+'s filter for programs: CALL/JMP targets were stored
    /// relative to make them pack better; this puts them back.
    struct CallFilter {
        let flip: Bool
        var offset: UInt32 = 0
        var pending: [UInt8] = []       // an opcode's address bytes still to come
        var held: [UInt8] = []

        init(flip: Bool) { self.flip = flip }

        mutating func decode(_ input: Data) -> Data {
            var out = [UInt8]()
            out.reserveCapacity(input.count + 4)
            for b in input {
                offset &+= 1
                if !held.isEmpty || pendingAddress {
                    held.append(b)
                    if held.count == 4 { out += transform(held); held = []; pendingAddress = false }
                    continue
                }
                out.append(b)
                if b == 0xe8 || b == 0xe9 {
                    let left = 0x10000 - ((offset - 1) % 0x10000)
                    if left >= 5 { pendingAddress = true }
                }
            }
            return Data(out)
        }

        var pendingAddress = false

        mutating func flush() -> Data { defer { held = []; pendingAddress = false }; return Data(held) }

        private func transform(_ a: [UInt8]) -> [UInt8] {
            var b = a
            guard b[3] == 0x00 || b[3] == 0xff else { return b }
            let addr = offset & 0xffffff
            var rel = UInt32(b[0]) | UInt32(b[1]) << 8 | UInt32(b[2]) << 16
            rel = rel &- addr
            b[0] = UInt8(rel & 0xff); b[1] = UInt8(rel >> 8 & 0xff); b[2] = UInt8(rel >> 16 & 0xff)
            if flip, rel & 0x800000 != 0 { b[3] = ~b[3] }
            return b
        }
    }

    // MARK: Decoding

    /// LZMA1, LZMA2 or zlib, through the C decoders (Vendor/Decode).
    final class Decoder {
        enum Kind: Int32 { case lzma1 = 1, lzma2 = 2, zlib = 3 }
        private let d: OpaquePointer
        private var out = [UInt8](repeating: 0, count: 1 << 20)

        init(_ kind: Kind, props: Data) throws {
            let p = [UInt8](props)
            guard let d = p.withUnsafeBufferPointer({ pc_decoder_new(kind.rawValue, $0.baseAddress, $0.count) }) else {
                throw InnoError.corrupt("decoder")
            }
            self.d = d
        }

        deinit { pc_decoder_free(d) }

        /// Everything `input` decodes to; whether the stream ended.
        func decode(_ input: Data, final: Bool) throws -> (Data, Bool) {
            var result = Data()
            var ended = false
            let src = [UInt8](input)
            var at = 0
            try src.withUnsafeBufferPointer { s in
                try out.withUnsafeMutableBufferPointer { o in
                    while true {
                        var used = 0, wrote = 0
                        let r = pc_decoder_run(d, s.baseAddress.map { $0 + at }, s.count - at, &used, o.baseAddress!, o.count, &wrote)
                        if r < 0 { throw InnoError.corrupt("compressed data") }
                        at += used
                        if wrote > 0 { result.append(o.baseAddress!, count: wrote) }
                        if r == 1 { ended = true; break }
                        // Done when the input is used and the output didn't fill (nothing left buffered).
                        if at >= s.count && wrote < o.count { break }
                        if used == 0 && wrote == 0 { break }
                    }
                }
            }
            _ = final
            return (result, ended)
        }

        func decodeAll(_ input: Data, _ sink: (Data) -> Void) throws {
            let (out, _) = try decode(input, final: true)
            sink(out)
        }
    }

    // MARK: Reading the headers' fields

    private struct Reader {
        let d: [UInt8]
        var at = 0
        let version: Version
        init(_ data: Data, version: Version) { d = [UInt8](data); self.version = version }

        var atEnd: Bool { at == d.count }

        mutating func skip(_ n: Int) throws {
            guard n >= 0, at + n <= d.count else { throw InnoError.corrupt("short header") }
            at += n
        }
        mutating func u8() throws -> UInt8 { try skip(1); return d[at - 1] }
        mutating func u32() throws -> UInt32 {
            try skip(4)
            return UInt32(d[at - 4]) | UInt32(d[at - 3]) << 8 | UInt32(d[at - 2]) << 16 | UInt32(d[at - 1]) << 24
        }
        mutating func u64() throws -> UInt64 { let lo = UInt64(try u32()); return lo | UInt64(try u32()) << 32 }
        /// A count, sanity-checked so a wrong version guess fails fast.
        mutating func count() throws -> Int {
            let n = try u32()
            guard n < 1_000_000 else { throw InnoError.corrupt("count") }
            return Int(n)
        }
        /// A length-prefixed string: UTF-16 in Unicode builds, Windows-1252 before.
        mutating func string() throws -> String {
            let n = Int(try u32())
            guard n <= d.count - at else { throw InnoError.corrupt("string") }
            let bytes = Data(d[at..<(at + n)])
            at += n
            if version.unicode { return String(data: bytes, encoding: .utf16LittleEndian) ?? "" }
            return String(data: bytes, encoding: .windowsCP1252) ?? String(decoding: bytes, as: UTF8.self)
        }
        mutating func skipStrings(_ n: Int) throws {
            for _ in 0..<n {
                let len = Int(try u32())
                try skip(len)
            }
        }
        /// A set of `count` flags, one bit each; three bytes are padded to four.
        mutating func flags(_ count: Int) throws -> [Bool] {
            let bytes = (count + 7) / 8
            try skip(bytes)
            let raw = Array(d[(at - bytes)..<at])
            if bytes == 3 { try skip(1) }
            return (0..<count).map { raw[$0 / 8] & (1 << ($0 % 8)) != 0 }
        }
    }
}

private extension Data {
    /// A pointer to `n` bytes at `i`, for the C checksum (valid only for the call).
    func bytes(_ i: Int, _ n: Int) -> [UInt8] { [UInt8](self[(startIndex + i)..<(startIndex + i + n)]) }
}
