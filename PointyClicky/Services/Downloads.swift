// Android: services/Downloads.kt (no folder watch: android/DECISIONS.md, Q5) (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// The player's Downloads folder, watched: that is where a browser puts a
/// GOG installer, so once it is granted (one tap in the Files picker, ever)
/// the app can see a game land and offer to grab it. Nothing in Downloads
/// is ever moved or deleted; a grabbed file is remembered so it isn't
/// offered twice.
@MainActor @Observable
final class Downloads {
    static let shared = Downloads()

    /// What a file is: GOG's Mac installer (.pkg), its Windows one (an Inno
    /// Setup .exe, perhaps with .bin parts beside it) or its Linux one (.sh),
    /// or a disc image (DiscImage: an .iso, a cue sheet with its files, a raw image).
    enum Kind {
        case zip, pkg, folder, windows, linux, disc, other
        var label: String {
            switch self {
            case .disc: return "disc image"
            case .pkg: return "Mac installer"
            case .windows: return "Windows installer"
            case .linux: return "Linux installer"
            case .zip: return "zip"
            case .folder: return "folder"
            case .other: return "file"
            }
        }
    }

    struct Candidate: Identifiable {
        let url: URL
        let name: String
        let bytes: Int64
        let kind: Kind
        var game: Game?          // guessed from the name; the files decide on import
        let growing: Bool        // still being written
        let modified: Date
        var taken = false        // already grabbed from here once
        var inCloud = false      // only in iCloud: not fetched until it's chosen
        var parts: [URL] = []    // a Windows installer's .bin parts or a cue sheet's files, picked with it (Check a folder)
        var files: [URL] = []    // loose game files picked together: one row, one game (Check a folder)
        var id: String { name }
        var sizeLabel: String { Format.bytes(bytes) }
        /// A file still landing: what's here so far, never a percentage, as
        /// its final size isn't known until it stops growing (14 Nov        /// 2026: every other install line has its %, this is the honest exception).
        var arrivingLabel: String { growing ? "\(sizeLabel) so far" : sizeLabel }
    }

    private(set) var granted = false

    /// The watched folder as a person would say it: "iCloud Drive › Downloads".
    var folderLabel: String {
        guard let path = folder?.path else { return "" }
        let name = folder?.lastPathComponent ?? ""
        if path.contains("com~apple~CloudDocs") { return "iCloud Drive › \(name)" }
        if path.contains("File Provider Storage") || path.contains("LocalStorage") { return "On My iPhone › \(name)" }
        return name
    }
    private(set) var candidates: [Candidate] = []
    private var folder: URL?
    private var lastSizes: [String: Int64] = [:]
    private let bookmarkKey = "downloadsBookmark"
    private let takenKey = "downloadsTaken"

    init() {
        if let data = UserDefaults.standard.data(forKey: bookmarkKey) { resolve(data) }
    }

    /// The folder the player picked. Kept as a bookmark so it survives relaunches.
    func grant(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? url.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil) else { return }
        UserDefaults.standard.set(data, forKey: bookmarkKey)
        resolve(data)
        refresh()
    }

    /// Dev: `-watch-downloads <path>` watches any folder the simulator can reach.
    func grantPath(_ path: String) {
        folder = URL(fileURLWithPath: path); granted = true; refresh()
    }

    private func resolve(_ data: Data) {
        var stale = false
        guard let url = try? URL(resolvingBookmarkData: data, options: [], relativeTo: nil, bookmarkDataIsStale: &stale) else { return }
        _ = url.startAccessingSecurityScopedResource()     // held for the app's life
        folder = url
        granted = true
        // iOS says a bookmark is stale when the folder moved or was renamed:
        // write a fresh one while this one still works.
        if stale, let fresh = try? url.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil) {
            UserDefaults.standard.set(fresh, forKey: bookmarkKey)
        }
    }

    func forget() {
        UserDefaults.standard.removeObject(forKey: bookmarkKey)
        folder = nil; granted = false; candidates = []
    }

    /// Looks again. Cheap: one directory listing.
    func refresh() {
        guard let folder else { candidates = []; return }
        let items = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: Array(Self.keys), options: [.skipsHiddenFiles])) ?? []
        let taken = Set(UserDefaults.standard.stringArray(forKey: takenKey) ?? [])
        var found: [Candidate] = []
        var sizes: [String: Int64] = [:]
        for item in items {
            guard var c = Self.describe(item, lastSize: lastSizes[item.lastPathComponent], watchGrowth: true) else { continue }
            sizes[c.name] = c.bytes
            c.taken = taken.contains("\(c.name)|\(c.bytes)")
            found.append(c)
        }
        lastSizes = sizes
        candidates = found
    }

    private static let keys: Set<URLResourceKey> = [.isDirectoryKey, .fileSizeKey, .ubiquitousItemDownloadingStatusKey, .ubiquitousItemIsDownloadingKey, .isHiddenKey, .contentModificationDateKey]

    /// One file or folder, named in our terms: what it is, which game it
    /// sounds like, how big, whether it's still arriving. Unpacks nothing (a
    /// .bin's first bytes are read for what it is, an .exe's for whether it's an installer).
    static func describe(_ item: URL, lastSize: Int64? = nil, watchGrowth: Bool = false) -> Candidate? {
        let v = try? item.resourceValues(forKeys: keys)
        let isDir = v?.isDirectory == true
        let ext = item.pathExtension.lowercased()
        // Listing never downloads: a file only in iCloud stays there until
        // someone chooses it (Check a folder's list, or the GOG screen for its game).
        let notHere = (v?.ubiquitousItemDownloadingStatus).map { $0 != .current } ?? false
        // A disc image by its name. A .bin is one only if its bytes say so (a file that's here:
        // two short reads), since a Windows installer's .bin parts go with its .exe.
        let disc = ext == "bin" ? !isDir && !notHere && DiscImage.sniff(item) != .none
                                : !isDir && DiscImage.read.union(DiscImage.unread).contains(ext)
        // Written to in the last few seconds: it may still be landing.
        let fresh = !notHere && Date().timeIntervalSince(v?.contentModificationDate ?? .distantPast) < 4
        var kind: Kind = isDir ? .folder : ext == "zip" ? .zip : ext == "pkg" ? .pkg : ext == "exe" ? .windows : ext == "sh" ? .linux : disc ? .disc : .other
        // An .exe is an installer only if its bytes can be one (GOG's are Inno Setup's): a game's
        // own programs (King's Quest VII's SIERRA.EXE and INSTALL.EXE) are its files, not rows, so
        // the folder they sit in is offered whole. One still landing or in iCloud is taken at its name.
        if kind == .windows, !notHere, !fresh, InnoSetup.ruledOut(item) { kind = .other }
        guard kind != .other else { return nil }
        let fetching = v?.ubiquitousItemIsDownloading == true
        var bytes = isDir ? folderSize(item) : Int64(v?.fileSize ?? 0)
        // A split Windows installer is its .exe and its .bin parts: one row,
        // counted whole, arriving until every part has landed.
        let parts = kind == .windows ? Self.parts(of: item) : []
        var partsArriving = false, partsInCloud = false
        for p in parts {
            let pv = try? p.resourceValues(forKeys: keys)
            bytes += Int64(pv?.fileSize ?? 0)
            if pv?.ubiquitousItemIsDownloading == true || Date().timeIntervalSince(pv?.contentModificationDate ?? .distantPast) < 4 { partsArriving = true }
            if (pv?.ubiquitousItemDownloadingStatus).map({ $0 != .current }) ?? false { partsInCloud = true }
        }
        // Growing only if we've seen it before at a different size: a first look proves nothing.
        // Nor is a fresh file (above).
        let growing = fetching || fresh || partsArriving || (!notHere && watchGrowth && (lastSize.map { $0 != bytes } ?? false))
        var c = Candidate(url: item, name: item.lastPathComponent, bytes: bytes, kind: kind, game: guess(item.lastPathComponent),
                          growing: growing, modified: v?.contentModificationDate ?? .distantPast)
        c.inCloud = (notHere || partsInCloud) && !fetching
        return c
    }

    /// A Windows installer's .bin part, by the two files' names: "setup_x.exe" → "setup_x-1.bin",
    /// "setup_x-2.bin", … The one rule, wherever the parts are looked for (the folder beside it,
    /// a pick in Files, a zip's entries).
    nonisolated static func isPart(_ name: String, of exe: String) -> Bool {
        let n = name.lowercased()
        return n.hasSuffix(".bin") && n.hasPrefix((exe.lowercased() as NSString).deletingPathExtension + "-")
    }

    /// The .bin parts beside a Windows installer.
    nonisolated static func parts(of exe: URL) -> [URL] {
        let dir = exe.deletingLastPathComponent()
        let names = (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []
        return names.filter { isPart($0, of: exe.lastPathComponent) }.sorted().map { dir.appendingPathComponent($0) }
    }

    /// Asks iCloud for a file without waiting (a screen that's watching for it),
    /// with a Windows installer's parts.
    static func startFetching(_ url: URL) {
        for u in [url] + (url.pathExtension.lowercased() == "exe" ? parts(of: url) : []) {
            try? FileManager.default.startDownloadingUbiquitousItem(at: u)
        }
    }

    /// Brings a file down from iCloud and waits until it's all here.
    /// Only ever called for a file someone chose.
    static func fetch(_ url: URL, timeout: TimeInterval = 1800) async -> Bool {
        startFetching(url)
        let all = [url] + (url.pathExtension.lowercased() == "exe" ? parts(of: url) : [])
        let start = Date()
        while Date().timeIntervalSince(start) < timeout {
            let here = all.allSatisfy { f in
                var u = f; u.removeAllCachedResourceValues()
                let status = (try? u.resourceValues(forKeys: [.ubiquitousItemDownloadingStatusKey]))?.ubiquitousItemDownloadingStatus
                return status == nil || status == .current
            }
            if here { return true }
            try? await Task.sleep(for: .seconds(1))
        }
        return false
    }

    /// Ready to grab: landed.
    var ready: [Candidate] { candidates.filter { !$0.growing && !$0.inCloud } }

    /// The player deleted a file from a list.
    func delete(_ c: Candidate) {
        let parts = c.kind == .windows ? Self.parts(of: c.url) + c.parts : c.parts      // an installer's parts, a cue sheet's files
        for f in parts + (c.files.isEmpty ? [c.url] : c.files) { try? FileManager.default.removeItem(at: f) }
        candidates.removeAll { $0.id == c.id }
    }

    func markTaken(_ c: Candidate) {
        var taken = UserDefaults.standard.stringArray(forKey: takenKey) ?? []
        taken.append("\(c.name)|\(c.bytes)")
        UserDefaults.standard.set(taken, forKey: takenKey)
        candidates.removeAll { $0.id == c.id }
    }

    /// Which game a file name is talking about: GOG names its downloads after
    /// the game ("indiana_jones_and_the_fate_of_atlantis_1_0.pkg"). Sequels
    /// share their other words, so numbers decide: a title's number (2 to 7,
    /// "II" or "2") must be in the name, a name that spells out a numeral
    /// ("Simon the Sorcerer II") is never a title without one, and a matching
    /// number wins a tie. Plain digits alone can be a version ("_1_4_"), so
    /// they never rule a game out, and a dotted version ("2.00b") is no number
    /// at all. A number is never a match on its own, nor is a little word
    /// ("the"): King's Quest VII (2.00b) was Broken Sword II by its "the" and
    /// its version's 2 (12 Dec 2026). No game is the answer for a game we don't
    /// play. The cases: content/guess-cases.json (MatcherTest, against the
    /// checkout's game list: `among`).
    static func guess(_ name: String, among games: [Game] = Catalog.all) -> Game? {
        let n = parse(name)
        var best: (Game, Int)?
        for game in games {
            let t = parse(game.title)
            let titleNumber = t.numbers.first
            if let tn = titleNumber, !n.numbers.contains(tn) { continue }
            if titleNumber == nil, n.roman { continue }
            let words = t.words.filter { $0.count > 2 && !little.contains($0) }
            let shared = n.words.intersection(words).count
            guard shared > 0 else { continue }
            // The number counts as a matching word ("Discworld 2" is Discworld II: Missing Presumed).
            let hit = shared + (titleNumber != nil ? 1 : 0)
            guard hit >= 2 || words.count == 1 else { continue }
            let score = hit * 10 + (titleNumber != nil ? 5 : 0)
            if best == nil || score > best!.1 { best = (game, score) }
        }
        return best?.0
    }

    /// Words in every other title, never a match.
    private static let little: Set<String> = ["the", "and", "for", "with"]

    /// A name's words (lowercased, split where letters meet digits: GOG's
    /// "island2"), the sequel numbers among them, and whether it spells a
    /// roman numeral ("V" only on its own: "v2" is a version).
    private static func parse(_ name: String) -> (words: Set<String>, numbers: Set<Int>, roman: Bool) {
        let romans = ["ii": 2, "iii": 3, "iv": 4, "v": 5, "vi": 6, "vii": 7]
        var words: Set<String> = [], numbers: Set<Int> = [], roman = false
        let unversioned = name.lowercased().replacingOccurrences(of: #"\d+(\.\d+)+"#, with: " ", options: .regularExpression)
        for chunk in unversioned.split(whereSeparator: { !$0.isLetter && !$0.isNumber }) {
            var piece = "", pieces: [String] = []
            for ch in chunk {
                if let last = piece.last, last.isNumber != ch.isNumber { pieces.append(piece); piece = "" }
                piece.append(ch)
            }
            pieces.append(piece)
            for (i, w) in pieces.enumerated() {
                if let r = romans[w], w != "v" || pieces.count == 1 { numbers.insert(r); roman = true }
                else if let d = Int(w) {
                    // "v2" is a version, not a sequel ("Discworld 1 (CD DOS v2)").
                    if (2...7).contains(d), !(i > 0 && pieces[i - 1] == "v") { numbers.insert(d) }
                }
                else { words.insert(w) }
            }
        }
        return (words, numbers, roman)
    }

    static func folderSize(_ url: URL) -> Int64 {
        var total: Int64 = 0
        if let e = FileManager.default.enumerator(at: url, includingPropertiesForKeys: [.fileSizeKey]) {
            for case let f as URL in e { total += Int64((try? f.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0) }
        }
        return total
    }
}
