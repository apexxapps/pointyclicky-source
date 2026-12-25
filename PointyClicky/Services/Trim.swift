// Android: services/Trim.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A phone holds only the files PointyClicky plays, whatever route a game
/// came in by (11 Nov 2026): a GOG installer, a zip, a folder, a
/// per-file GOG download. Two rules, run on every import (Installer.place)
/// and once on games already installed (Library.rescan):
///
/// 1. Junk, for every game: the table below. Other platforms' and other
///    programs' files that no engine reads.
/// 2. The game's `keep` list, from the game list (content/details*.json):
///    glob patterns, any case, relative to the game's root, `*` within a
///    folder, `**` across folders, `a|b` either. The FIRST pattern names the
///    file that says this is the edition the list was written for (Monkey
///    Island's monkey1.pak): the folder it sits in is the game's root.
///    A copy without it (the CD version of the same game) keeps everything
///    but the junk. Everything outside the root, or not matched, goes.
///
/// Never removed, by either rule: the game's signature and required files
/// (they identify it and its saves' edition), MT-32 ROMs (by ScummVM's names,
/// or any file MT32's fingerprints know, so MT32Harvest can offer them), and
/// the files an engine reads that look like junk (`Junk.engineReads`).
///
/// 3. A Double Fine pack (`Pack`: Day of the Tentacle's, Monkey Island 1 and
///    2's) is cut after the last entry ScummVM reads.
///
/// 4. The game's manual, a PDF the junk rule would take, stays beside it as
///    Manual.pdf (`manual`), for the manual reader.
enum Trim {
    /// The junk rule, in one place. Names are matched in any case.
    enum Junk {
        /// Folders dropped whole, wherever they are.
        static let folders: Set<String> = ["__macosx", "__redist", "__support", "__installer", "dosbox", "commonappdata"]
        /// Files dropped by name (globs): Mac and Windows litter, GOG's own
        /// files and installer leftovers, DOSBox's settings, programs and
        /// libraries for Windows, readme pages, and PDFs but the game's manual (`manual`).
        static let files: [String] = [
            "._*", ".ds_store", "thumbs.db", "desktop.ini",
            "goggame-*", "goggame.sdb", "webcache.zip", "gog.ico", "support.ico", "unins000.*", "unins*.exe", "unins*.dat",
            "dosbox*.conf", "*.lnk", "*.url",
            "configfile", "scummvm.ini",                 // the ScummVM settings GOG's Mac wrapper ships
            "*.exe", "*.dll", "*.ocx",
            "*.ico", "*.icns",
            "*.pdf", "*.htm", "*.html", "*.chm",
        ]
        /// Programs and libraries an engine reads (ScummVM 2026.4 source,
        /// checked 11 Nov 2026): data inside, or detection needs them.
        static let engineReads: Set<String> = [
            "gfupd101.exe",                                  // Grim Fandango's patch (grim/resource.cpp)
            "game.exe", "game.dll",                          // The Longest Journey's strings (stark/stark.cpp)
            "sky.exe",                                       // Steel Sky's Chinese text (sky/sky.cpp)
            "dreamweb.exe",                                  // detection (dreamweb/detection_tables.h)
            "cursor.dll", "cursor32.dll",                    // Coktel cursors (gob/draw_v7.cpp)
            "95blade.dll",                                   // detection (bladerunner/detection_tables.h)
            "sciwv.exe", "pengin16.dll",                     // Sierra Windows portraits (sci/graphics/portrait.cpp)
            "loom.exe", "the dig.exe", "dott.exe",           // SCUMM's Steam and Remastered editions (scumm/detection_tables.h)
            "indiana jones and the fate of atlantis.exe", "indiana jones and the last crusade.exe",
            "monkey4.exe", "riven.exe",
        ]
    }

    // MARK: Matching

    /// A glob as a regular expression: `**/` any folders (or none), `**` anything, `*` and `?` within a name.
    static func regex(_ glob: String) -> NSRegularExpression? {
        var out = "^", chars = Array(glob.lowercased()), i = 0
        while i < chars.count {
            let c = chars[i]
            if c == "*" {
                if i + 1 < chars.count, chars[i + 1] == "*" {
                    if i + 2 < chars.count, chars[i + 2] == "/" { out += "(?:.*/)?"; i += 3 } else { out += ".*"; i += 2 }
                    continue
                }
                out += "[^/]*"
            } else if c == "?" {
                out += "[^/]"
            } else {
                out += NSRegularExpression.escapedPattern(for: String(c))
            }
            i += 1
        }
        return try? NSRegularExpression(pattern: out + "$")
    }

    /// Whether a path (relative, `/`-separated) matches a pattern; `a|b` matches either.
    static func matches(_ path: String, _ pattern: String) -> Bool {
        let p = path.lowercased()
        return pattern.split(separator: "|").contains { alt in
            guard let r = cache(String(alt)) else { return false }
            return r.firstMatch(in: p, range: NSRange(p.startIndex..., in: p)) != nil
        }
    }
    private static let regexes = NSCache<NSString, NSRegularExpression>()
    private static func cache(_ glob: String) -> NSRegularExpression? {
        if let r = regexes.object(forKey: glob as NSString) { return r }
        let r = regex(glob)
        if let r { regexes.setObject(r, forKey: glob as NSString) }
        return r
    }

    /// Junk by the table (a path relative to anything).
    static func isJunk(_ path: String) -> Bool {
        let parts = path.lowercased().split(separator: "/").map(String.init)
        guard let name = parts.last else { return false }
        if parts.dropLast().contains(where: Junk.folders.contains) { return true }
        if Junk.engineReads.contains(name) { return false }
        return Junk.files.contains { matches(name, $0) }
    }

    /// The game's root inside a set of paths: the folder holding the anchor
    /// (the keep list's first pattern), shallowest first, alternatives in
    /// order. "" is the top; nil when no path matches.
    static func root(of paths: [String], anchor: String) -> String? {
        for alt in anchor.split(separator: "|").map(String.init) {
            var best: String?
            for path in paths {
                var prefix = "", rest = path[...]
                while true {
                    if matches(String(rest), alt), best == nil || prefix.count < best!.count { best = prefix }
                    guard let slash = rest.firstIndex(of: "/") else { break }
                    prefix += rest[...slash]
                    rest = rest[rest.index(after: slash)...]
                }
            }
            if let best { return best }
        }
        return nil
    }

    /// Names never removed for this game.
    static func protected(for game: Game) -> Set<String> {
        var names = Set(game.signatureFiles.map { $0.lowercased() })
        names.formUnion(game.addons.map { $0.file.lowercased() })
        for need in game.required { for n in need.split(separator: "|") { names.insert(String(n).lowercased()) } }
        return names.union(MT32.romNames)
    }

    // MARK: The manual

    /// The game's own manual, kept beside it as `Manual.pdf` (the manual reader, 24 Dec 2026), the
    /// one PDF the junk rule spares: of a copy's PDFs, never a readme, licence or copy-protection
    /// sheet, the one named as a manual (the largest such), else the largest. `sizes` by path (a
    /// path without one counts as nothing). Nil when there's none.
    static func manual(in paths: [String], sizes: [String: Int64] = [:]) -> String? {
        func name(_ p: String) -> String { (p.split(separator: "/").last.map(String.init) ?? p).lowercased() }
        let pdfs = paths.filter { p in
            let n = name(p)
            return n.hasSuffix(".pdf") && !n.hasPrefix(".") && !notManual.contains { n.contains($0) }
        }
        let named = pdfs.filter { name($0).contains("manual") }
        return (named.isEmpty ? pdfs : named).max { (sizes[$0] ?? 0, $1) < (sizes[$1] ?? 0, $0) }
    }
    /// Words in a PDF's name that say it isn't the manual.
    static let notManual = ["readme", "read me", "licen", "eula", "terms", "agreement", "protect", "warranty"]
    /// The manual's name beside the game, where Manual.url(for:) looks after our own collection's.
    static let manualName = "Manual.pdf"
    /// The name a manual passes through on its way to `manualName` (never a manual itself: a dot file).
    static let manualPassing = ".manual-moving.pdf"

    /// Which of these paths (relative to the game's folder or the download's
    /// top) a game keeps. Paths outside the anchor's folder go when the game
    /// has a keep list that fits; `root` is that folder ("" for the top).
    /// The game's manual stays too, where it sits inside the root (`manual`).
    static func kept(_ paths: [String], for game: Game, sizes: [String: Int64] = [:]) -> (keep: [String], root: String?) {
        let safe = protected(for: game)
        let root = game.keep.first.flatMap { root(of: paths, anchor: $0) }
        let manual = manual(in: paths.filter { root.map($0.hasPrefix) ?? true }, sizes: sizes)
        let keep = paths.filter { path in
            if path == manual { return true }
            let name = (path.split(separator: "/").last.map(String.init) ?? path).lowercased()
            let rel = root.flatMap { path.hasPrefix($0) ? String(path.dropFirst($0.count)) : nil }
            // Protected, except a copy in a folder under the root (another language's simon2.gme).
            if safe.contains(name), rel?.contains("/") != true { return true }
            if isJunk(path) { return false }
            guard root != nil else { return true }
            guard let rel else { return false }
            return game.keep.contains { matches(rel, $0) }
        }
        return (keep, root)
    }

    // MARK: On disk

    struct Result { var removed: [String] = []; var bytes: Int64 = 0 }

    /// Removes everything in a game's folder it doesn't keep, then the folders left empty.
    @discardableResult
    static func trim(_ folder: URL, for game: Game) -> Result {
        let fm = FileManager.default
        let base = folder.standardizedFileURL.path + "/"
        var files: [String: Int64] = [:], dirs: [String] = []
        if let e = fm.enumerator(at: folder, includingPropertiesForKeys: [.isDirectoryKey, .fileSizeKey, .isSymbolicLinkKey]) {
            for case let url as URL in e {
                let v = try? url.resourceValues(forKeys: [.isDirectoryKey, .fileSizeKey, .isSymbolicLinkKey])
                let rel = String(url.standardizedFileURL.path.dropFirst(base.count))
                if v?.isDirectory == true, v?.isSymbolicLink != true {
                    dirs.append(rel)
                } else {
                    files[rel] = Int64(v?.fileSize ?? 0)
                }
            }
        }
        let (kept, _) = kept(Array(files.keys), for: game, sizes: files)
        var keep = Set(kept)
        // The manual, beside the game under the one name the reader looks for (Manual.url), exactly:
        // an iPhone's disk minds case. Through a passing name, so a disk that doesn't (a Mac's) never
        // takes manual.pdf and Manual.pdf for two files and removes the one it's moving.
        if let manual = manual(in: kept, sizes: files), manual != Self.manualName {
            let to = folder.appendingPathComponent(Self.manualName), passing = folder.appendingPathComponent(Self.manualPassing)
            if (try? fm.moveItem(at: folder.appendingPathComponent(manual), to: passing)) != nil {
                try? fm.removeItem(at: to)
                if (try? fm.moveItem(at: passing, to: to)) != nil {
                    keep.remove(manual); keep.remove(Self.manualName); keep.insert(Self.manualName)
                    files.removeValue(forKey: Self.manualName); files[Self.manualName] = files.removeValue(forKey: manual)
                } else { try? fm.moveItem(at: passing, to: folder.appendingPathComponent(manual)) }
            }
        }
        // Another ScummVM's settings under the game's own name (GOG's Mac
        // wrapper leaves samnmax.ini): told by what's in it, never read here.
        for rel in keep where rel.lowercased().hasSuffix(".ini") && (files[rel] ?? 0) < 65_536 {
            if let head = try? FileHandle(forReadingFrom: folder.appendingPathComponent(rel)).read(upToCount: 16),
               String(decoding: head, as: UTF8.self).hasPrefix("[scummvm]") { keep.remove(rel) }
        }
        // MT-32 ROMs under any name, or split chip dumps: told by their fingerprints (MT32Harvest offers them).
        for (rel, size) in files where !keep.contains(rel) {
            if MT32.recognise(at: folder.appendingPathComponent(rel), size: Int(size)) != nil { keep.insert(rel) }
        }
        var out = Result()
        for (rel, size) in files where !keep.contains(rel) {
            if (try? fm.removeItem(at: folder.appendingPathComponent(rel))) != nil { out.removed.append(rel); out.bytes += size }
        }
        for rel in keep {
            let name = (rel.split(separator: "/").last.map(String.init) ?? rel).lowercased()
            if let layout = Pack.files[name] { out.bytes += Pack.cut(folder.appendingPathComponent(rel), layout: layout) }
        }
        // Deepest first, so a folder whose folders went goes too.
        for rel in dirs.sorted(by: { $0.count > $1.count }) {
            let url = folder.appendingPathComponent(rel)
            if (try? fm.contentsOfDirectory(atPath: url.path))?.isEmpty == true { try? fm.removeItem(at: url) }
        }
        if !out.removed.isEmpty { AppLog.note("Trim: \(game.id) dropped \(out.removed.count) files, \(out.bytes / 1_000_000) MB") }
        return out
    }

    // MARK: Packs

    /// The Special Editions' packs (12 Nov 2026: cut only if every
    /// player's copy is cut the same way, so it happens here, on every import
    /// and once on copies already installed). A pack holds the classic game
    /// (and Day of the Tentacle's remastered audio, which ScummVM plays) and
    /// the remaster's own art, which it never reads. ScummVM indexes only some
    /// folders (`read`, engines/scumm/file_engine.cpp ScummPAKFile::readIndex)
    /// and recognises the pack by the md5 of its first megabyte, not its size.
    /// So the pack is cut after the last entry ScummVM reads: the header,
    /// index and every entry it reads stay byte for byte, and the cut point
    /// comes from the pack's own index, the same for every copy. What sits
    /// between entries it reads stays: moving it would rewrite the index the
    /// md5 covers. Measured on GOG's packs (recce 6 Dec 2026): tenta.cle loses
    /// 328 MB of 2,729 MB (12 Nov), monkey2.pak 496 MB of 506 MB, Monkey1.pak
    /// 213 MB of 1,243 MB (the Monkey Islands' speech is in audio/, beside the
    /// pack, so ScummVM reads only the classic game from it).
    enum Pack {
        /// Packs cut, by file name: their layout. `ft` (Full Throttle's pack, 64-bit
        /// offsets) is read but cut nowhere yet: a pack is cut only when every copy
        /// of it can be cut the same way (12 Nov 2026), and that's his call.
        enum Layout { case dott, ft }
        static let files: [String: Layout] = ["tenta.cle": .dott, "monkey1.pak": .dott, "monkey2.pak": .dott]
        /// The folders ScummVM indexes (ScummPAKFile::readIndex), in any case.
        static let read = ["classic/", "maniac/", "data/", "video/", "audio/", "en/data/", "en/video/"]

        /// Where the last entry ScummVM reads ends, from the pack's index; nil if it isn't one.
        static func end(of url: URL, layout: Layout) -> UInt64? {
            guard let h = try? FileHandle(forReadingFrom: url) else { return nil }
            defer { try? h.close() }
            guard let head = try? h.read(upToCount: 36), head.count == 36, head.prefix(4) == Data("KAPL".utf8) else { return nil }
            // KAPL, version, then (Day of the Tentacle) start of index, entries,
            // or (Full Throttle) entries, start of index; then names, data, index size, entries' length.
            let ft = layout == .ft
            let entries = Int(head.u32(ft ? 8 : 12)), names = Int(head.u32(16)), data = UInt64(head.u32(20)), length = Int(head.u32(28))
            let record = ft ? 24 : 20
            guard length > 0, length % record == 0, names > entries, UInt64(names) < data, data < 64 << 20,
                  (try? h.seek(toOffset: UInt64(entries))) != nil,
                  let index = try? h.read(upToCount: length), index.count == length,
                  (try? h.seek(toOffset: UInt64(names))) != nil,
                  let nameBytes = try? h.read(upToCount: Int(data) - names), nameBytes.count == Int(data) - names else { return nil }
            var last: UInt64 = 0, at = nameBytes.startIndex
            for i in 0..<(length / record) {
                let o = i * record
                let start = ft ? index.u64(o) : UInt64(index.u32(o))
                let size = UInt64(index.u32(o + (ft ? 12 : 8)))
                guard let zero = nameBytes[at...].firstIndex(of: 0) else { return nil }
                let name = String(decoding: nameBytes[at..<zero], as: UTF8.self).lowercased()
                at = zero + 1
                if read.contains(where: name.hasPrefix) { last = max(last, data + start + size) }
            }
            return last > 0 ? last : nil
        }

        /// Cuts the pack after the last entry ScummVM reads; the bytes saved.
        /// Never into the first megabyte (detection's md5).
        @discardableResult
        static func cut(_ url: URL, layout: Layout) -> Int64 {
            guard let end = end(of: url, layout: layout), end >= 1 << 20,
                  let size = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.intValue, UInt64(size) > end,
                  let h = try? FileHandle(forWritingTo: url) else { return 0 }
            defer { try? h.close() }
            guard (try? h.truncate(atOffset: end)) != nil else { return 0 }
            AppLog.note("Trim: \(url.lastPathComponent) cut after the last entry ScummVM reads, \(size - Int(end)) bytes")
            return Int64(size) - Int64(end)
        }
    }

    /// The rules a game was last trimmed by: when they change (a new keep
    /// list, more junk, a pack cut), installed games are trimmed again, once.
    static let version = 4
    static func stamp(for game: Game) -> String { "\(version)\n" + game.keep.joined(separator: "\n") }
    private static func key(_ game: Game) -> String { "trimmed." + game.id }

    /// An installed game, trimmed if the rules changed since it last was.
    static func onceForInstalled(_ game: Game) {
        let stamp = stamp(for: game)
        guard UserDefaults.standard.string(forKey: key(game)) != stamp else { return }
        trim(Paths.game(for: game), for: game)
        UserDefaults.standard.set(stamp, forKey: key(game))
    }

    /// Just trimmed on import: no need to again at launch.
    static func noteTrimmed(_ game: Game) { UserDefaults.standard.set(stamp(for: game), forKey: key(game)) }
}
