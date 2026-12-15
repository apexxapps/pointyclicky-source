// Android: services/FolderCheck.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import UniformTypeIdentifiers

/// Check a folder (Add › Got the files?): whatever the player picked in
/// Files, as rows to tick. A folder is looked inside: its zips, installers
/// and game folders, each a row (the Downloads folder, a USB stick, a pile
/// of games). A folder that is itself a game is one row. Picked files are
/// rows of their own; a game's loose files picked together are one row.
/// A disc image is one row with the files it goes with (a cue sheet's .bin).
/// Nothing is unpacked to build the list (a cue sheet is read for the files
/// it names, a .bin's first bytes for what it is, an .exe's for whether it's an
/// installer: a game's own programs leave its folder one row); the game's own files decide on import.
@MainActor
enum FolderCheck {
    /// What the picker offers: a folder, or any file (a game's own files have no type of their own).
    static let pickable: [UTType] = [.folder] + Installer.importTypes + [.data]

    /// The rows for what was picked. Cheap enough to run every few seconds:
    /// directory listings, and a shallow look for a game's signature files.
    static func scan(_ picked: [URL]) -> [Downloads.Candidate] {
        var rows: [Downloads.Candidate] = [], loose: [URL] = []
        let bins = picked.filter { $0.pathExtension.lowercased() == "bin" }
        let claimed = withImages(picked)
        for url in picked where claimed[url] == nil {
            if isFolder(url) {
                rows += inside(url)
            } else if var c = Downloads.describe(url) {
                // Files only lets the app read what was picked, so a Windows installer's parts come from the pick.
                if c.kind == .windows {
                    c.parts = bins.filter { Downloads.isPart($0.lastPathComponent, of: url.lastPathComponent) }
                }
                rows.append(with(c, parts: claimed))
            } else if !url.lastPathComponent.hasPrefix("."), url.pathExtension.lowercased() != "bin" {
                // (A .bin that is no disc image is an installer's part: never a game's loose file.)
                loose.append(url)
            }
        }
        if !loose.isEmpty { rows.append(group(loose)) }
        return rows
    }

    /// The files that go with a disc image among these, each with the image
    /// it belongs to: a cue sheet's .bin and sound files, the sheets beside an
    /// image that aren't read, and a game's other discs (named as the first is,
    /// but for the disc's number) with theirs: one game, one row, read as one
    /// (DiscImage.discs). They are the image's row, not rows of their own.
    private static func withImages(_ files: [URL]) -> [URL: URL] {
        var out: [URL: URL] = [:]
        // A cue sheet's claim comes first: the .bin it names is its, whatever else shares the name. Disc 1 before disc 2.
        func rank(_ u: URL) -> (Int, Int, String) {
            (u.pathExtension.lowercased() == "cue" ? 0 : 1, DiscImage.discNumber(u.lastPathComponent) ?? .max, u.lastPathComponent)
        }
        let images = files.filter { DiscImage.read.contains($0.pathExtension.lowercased()) }.sorted { rank($0) < rank($1) }
        for image in images where out[image] == nil {
            for part in DiscImage.companions(of: image, among: files) where out[part] == nil { out[part] = image }
            guard let set = DiscImage.setName(image.lastPathComponent) else { continue }
            for other in images where other != image && out[other] == nil && DiscImage.setName(other.lastPathComponent) == set {
                out[other] = image
                for part in DiscImage.companions(of: other, among: files) where out[part] == nil { out[part] = image }
            }
        }
        return out
    }

    /// A disc image's row with its files: counted in its size, in iCloud if any of them is.
    private static func with(_ row: Downloads.Candidate, parts claimed: [URL: URL]) -> Downloads.Candidate {
        guard row.kind == .disc else { return row }
        let parts = claimed.filter { $0.value == row.url }.map(\.key).sorted { $0.path < $1.path }
        guard !parts.isEmpty else { return row }
        var bytes = row.bytes, inCloud = row.inCloud
        for p in parts {
            let v = try? p.resourceValues(forKeys: [.fileSizeKey, .ubiquitousItemDownloadingStatusKey])
            bytes += Int64(v?.fileSize ?? 0)
            if (v?.ubiquitousItemDownloadingStatus).map({ $0 != .current }) ?? false { inCloud = true }
        }
        var c = Downloads.Candidate(url: row.url, name: row.name, bytes: bytes, kind: row.kind, game: row.game, growing: row.growing, modified: row.modified)
        c.inCloud = inCloud; c.taken = row.taken
        c.parts = parts
        return c
    }

    /// One picked folder's rows.
    private static func inside(_ dir: URL) -> [Downloads.Candidate] {
        let kids = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil, options: [.skipsHiddenFiles])) ?? []
        // The folder is a game: one row for the lot. So is a folder already laid out the way its
        // game expects, its signature in a folder the game's layout names (Toonstruck's MISC/LOCAL.PAK
        // beside ACT1 and ACT2), as Installer.locate reads it: not MISC alone.
        let laidOut = kids.lazy.filter(isFolder).compactMap { kid in
            game(in: kid, depth: 0).flatMap { g in g.layout.contains { $0.into.lowercased() == kid.lastPathComponent.lowercased() } ? g : nil }
        }.first
        if let g = game(in: dir, depth: 0) ?? laidOut, var c = Downloads.describe(dir) { c.game = g; return [c] }
        var rows: [Downloads.Candidate] = []
        let claimed = withImages(kids)
        for kid in kids where claimed[kid] == nil {
            if isFolder(kid) {
                // A folder in a folder is only a row if a game is in it: Downloads is full of other things.
                // (Looked at before it's measured: measuring is the slow part.)
                guard let g = game(in: kid, depth: 3) ?? Downloads.guess(kid.lastPathComponent), var c = Downloads.describe(kid) else { continue }
                c.game = g
                rows.append(c)
            } else if let c = Downloads.describe(kid) {
                rows.append(with(c, parts: claimed))
            }
        }
        // One game's folder with loose files beside it that the game keeps (Toonstruck's
        // SUBTITLES.PAK next to its folder): one row for the lot, so they go in together and the
        // files are gathered into the game (Installer.gather).
        let gameRows = rows.filter { $0.game != nil }
        let loose = kids.filter { !isFolder($0) && !Trim.isJunk($0.lastPathComponent) }
        if gameRows.count == 1, rows.count == gameRows.count + rows.filter({ r in loose.contains(r.url) }).count,
           let g = gameRows[0].game, !g.keep.isEmpty, !loose.isEmpty,
           loose.allSatisfy({ file in g.keep.contains { Trim.matches(file.lastPathComponent, $0) } }),
           var c = Downloads.describe(dir) {
            c.game = g
            return [c]
        }
        // Nothing we know by name, but there are files: the folder itself, to try.
        if rows.isEmpty, kids.contains(where: { !isFolder($0) }), let c = Downloads.describe(dir) { return [c] }
        return rows
    }

    /// Loose files picked together: one row, named for the game if they say which.
    private static func group(_ files: [URL]) -> Downloads.Candidate {
        let names = Set(files.map { $0.lastPathComponent.lowercased() })
        let g = Catalog.all.first { $0.signed(by: names) }
        var bytes: Int64 = 0, inCloud = false, newest = Date.distantPast
        for f in files {
            let v = try? f.resourceValues(forKeys: [.fileSizeKey, .ubiquitousItemDownloadingStatusKey, .contentModificationDateKey])
            bytes += Int64(v?.fileSize ?? 0)
            if (v?.ubiquitousItemDownloadingStatus).map({ $0 != .current }) ?? false { inCloud = true }
            newest = max(newest, v?.contentModificationDate ?? .distantPast)
        }
        let name = files.count == 1 ? files[0].lastPathComponent : "\(files.count) files"
        var c = Downloads.Candidate(url: files[0], name: name, bytes: bytes, kind: .folder, game: g, growing: false, modified: newest)
        c.inCloud = inCloud
        c.files = files
        return c
    }

    /// The game whose signature file sits in this folder, or up to `depth` folders down.
    private static func game(in dir: URL, depth: Int) -> Game? {
        if let hit = known[dir.path] { return hit }     // a folder found to be a game stays one
        var level = [dir], found: Game?
        for d in 0...depth where found == nil {
            var next: [URL] = []
            for folder in level {
                let items = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.isDirectoryKey], options: [.skipsHiddenFiles])) ?? []
                let names = Set(items.map { $0.lastPathComponent.lowercased() })
                // Two games' signatures in one folder (Toonstruck's MISC holds ONETIME.PAK, Kyrandia 3's):
                // the one whose layout puts its files in a folder of this name is the one laid out here.
                let signed = Catalog.all.filter { $0.signed(by: names) }
                let here = folder.lastPathComponent.lowercased()
                if let g = signed.first(where: { $0.layout.contains { $0.into.lowercased() == here } }) ?? signed.first { found = g; break }
                if d < depth { next += items.filter(isFolder) }
            }
            level = Array(next.prefix(60))
        }
        if let found { known[dir.path] = found }
        return found
    }
    private static var known: [String: Game] = [:]

    private static func isFolder(_ url: URL) -> Bool {
        (try? url.resourceValues(forKeys: [.isDirectoryKey]))?.isDirectory == true
    }

    // MARK: Adding

    struct Outcome { var games: [Game] = [], failed: [String] = [], problem: Installer.InstallError? }

    /// Adds the chosen rows to the library, one by one: an iCloud file is
    /// fetched first (`fetching` names it while it comes down). The originals
    /// stay where they are unless `tidy`. Says how it went, in a toast.
    /// `stage`: each one's unpacking and recognising as it goes in (Installer.takeIn).
    static func add(_ chosen: [Downloads.Candidate], tidy: Bool, into library: Library,
                    fetching: (String?) -> Void = { _ in },
                    stage: @escaping @MainActor @Sendable (Installs.Stage) -> Void = { _ in }) async -> Outcome {
        var out = Outcome(), words: [String] = []
        _ = Installer.takeAfterWord()
        for c in chosen {
            if c.inCloud {
                fetching(c.game?.shortTitle ?? c.name)
                var ok = true
                for f in c.files.isEmpty ? [c.url] + c.parts : c.files { if !(await Downloads.fetch(f)) { ok = false } }
                fetching(nil)
                if !ok { out.failed.append(c.name); continue }
            }
            let (found, error) = c.files.isEmpty
                ? await Installer.takeIn(c.url, consume: false, parts: c.parts, into: library, stage: stage)
                : await Installer.takeIn(files: c.files, into: library, stage: stage)
            if let error { out.problem = error }
            if let word = Installer.takeAfterWord() { words.append(word) }
            if found.isEmpty { out.failed.append(c.name); continue }
            out.games += found
            if tidy { Downloads.shared.delete(c) }
        }
        if !out.games.isEmpty { Sfx.play(.download) } else { Sfx.play(.error) }
        switch (out.games.count, out.failed.count) {
        case (0, _) where out.problem != nil: Toast.say(out.problem!.localizedDescription, good: false)
        case (0, _): Toast.say("Didn't recognise \(out.failed.joined(separator: ", "))", good: false)
        // In, with something the player should know (a game without its music): that is the word.
        case (let n, 0) where !words.isEmpty:
            Toast.say((n == 1 ? "" : "Installed \(n) games. ") + words.joined(separator: " "), good: false, arrived: n == 1 ? out.games[0].id : nil)
        case (let n, 0): Toast.say(n == 1 ? "Installed \(out.games[0].title)" : "Installed \(n) games", arrived: n == 1 ? out.games[0].id : nil)
        default: Toast.say("Installed \(out.games.map(\.shortTitle).joined(separator: ", ")); didn't recognise \(out.failed.joined(separator: ", "))", good: false)
        }
        return out
    }

    /// The rows ticked to start with: ready to come in, not in the library yet.
    static func startsTicked(_ c: Downloads.Candidate, in library: Library) -> Bool {
        guard !c.growing, !(c.game.map(library.isOnDevice) ?? false) else { return false }
        return c.game != nil || [.pkg, .windows, .linux, .disc].contains(c.kind)
    }

    #if DEBUG
    /// Dev: `-import <path>` (absolute, or inside Documents) checks that file
    /// or folder and adds everything it recognises, nobody ticking: how the
    /// sign-off and smoke tools bring a game in (tools/signoff/signoff.py).
    static func importAll(_ path: String, into library: Library) async {
        let url = path.hasPrefix("/") ? URL(fileURLWithPath: path) : Paths.documents.appendingPathComponent(path)
        var rows = scan([url])
        // A file copied in just now reads as still arriving: give it a moment, as the list would.
        for _ in 0..<60 where rows.contains(where: \.growing) {
            try? await Task.sleep(for: .seconds(1))
            rows = scan([url])
        }
        // A zip, installer or folder the names don't give away is tried too, as a player's tick
        // would: the files decide (King's Quest VII's own folder: its only signature is GOG's
        // .info, so a copy without one is the "to try" row, never ticked to start with).
        let chosen = rows.filter { startsTicked($0, in: library) || $0.game == nil }
        if chosen.isEmpty { Toast.say("Nothing to add in \(url.lastPathComponent)", good: false); return }
        _ = await add(chosen, tidy: false, into: library)
    }
    #endif
}
