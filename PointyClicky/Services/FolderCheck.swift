// Android: services/FolderCheck.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import UniformTypeIdentifiers

/// Check a folder (Add › Got the files?): whatever the player picked in
/// Files, as rows to tick. A folder is looked inside: its zips, installers
/// and game folders, each a row (the Downloads folder, a USB stick, a pile
/// of games). A folder that is itself a game is one row. Picked files are
/// rows of their own; a game's loose files picked together are one row.
/// Nothing is opened to build the list; the game's own files decide on import.
@MainActor
enum FolderCheck {
    /// What the picker offers: a folder, or any file (a game's own files have no type of their own).
    static let pickable: [UTType] = [.folder] + Installer.importTypes + [.data]

    /// The rows for what was picked. Cheap enough to run every few seconds:
    /// directory listings, and a shallow look for a game's signature files.
    static func scan(_ picked: [URL]) -> [Downloads.Candidate] {
        var rows: [Downloads.Candidate] = [], loose: [URL] = []
        let bins = picked.filter { $0.pathExtension.lowercased() == "bin" }
        for url in picked where url.pathExtension.lowercased() != "bin" {
            if isFolder(url) {
                rows += inside(url)
            } else if var c = Downloads.describe(url) {
                // Files only lets the app read what was picked, so a Windows installer's parts come from the pick.
                if c.kind == .windows {
                    let stem = url.deletingPathExtension().lastPathComponent.lowercased() + "-"
                    c.parts = bins.filter { $0.lastPathComponent.lowercased().hasPrefix(stem) }
                }
                rows.append(c)
            } else if !url.lastPathComponent.hasPrefix(".") {
                loose.append(url)
            }
        }
        if !loose.isEmpty { rows.append(group(loose)) }
        return rows
    }

    /// One picked folder's rows.
    private static func inside(_ dir: URL) -> [Downloads.Candidate] {
        // The folder is a game: one row for the lot.
        if let g = game(in: dir, depth: 0), var c = Downloads.describe(dir) { c.game = g; return [c] }
        let kids = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil, options: [.skipsHiddenFiles])) ?? []
        var rows: [Downloads.Candidate] = []
        for kid in kids {
            if isFolder(kid) {
                // A folder in a folder is only a row if a game is in it: Downloads is full of other things.
                // (Looked at before it's measured: measuring is the slow part.)
                guard let g = game(in: kid, depth: 3) ?? Downloads.guess(kid.lastPathComponent), var c = Downloads.describe(kid) else { continue }
                c.game = g
                rows.append(c)
            } else if let c = Downloads.describe(kid) {
                rows.append(c)
            }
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
                if let g = Catalog.all.first(where: { $0.signed(by: names) }) { found = g; break }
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
        var out = Outcome()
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
            if found.isEmpty { out.failed.append(c.name); continue }
            out.games += found
            if tidy { Downloads.shared.delete(c) }
        }
        if !out.games.isEmpty { Sfx.play(.download) } else { Sfx.play(.error) }
        switch (out.games.count, out.failed.count) {
        case (0, _) where out.problem != nil: Toast.say(out.problem!.localizedDescription, good: false)
        case (0, _): Toast.say("Didn't recognise \(out.failed.joined(separator: ", "))", good: false)
        case (let n, 0): Toast.say(n == 1 ? "Installed \(out.games[0].title)" : "Installed \(n) games", arrived: n == 1 ? out.games[0].id : nil)
        default: Toast.say("Installed \(out.games.map(\.shortTitle).joined(separator: ", ")); didn't recognise \(out.failed.joined(separator: ", "))", good: false)
        }
        return out
    }

    /// The rows ticked to start with: ready to come in, not in the library yet.
    static func startsTicked(_ c: Downloads.Candidate, in library: Library) -> Bool {
        guard !c.growing, !(c.game.map(library.isOnDevice) ?? false) else { return false }
        return c.game != nil || [.pkg, .windows, .linux].contains(c.kind)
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
        // A zip or installer the name doesn't give away is tried too: the files decide.
        let chosen = rows.filter { startsTicked($0, in: library) || ($0.game == nil && $0.kind != .folder) }
        if chosen.isEmpty { Toast.say("Nothing to add in \(url.lastPathComponent)", good: false); return }
        _ = await add(chosen, tidy: false, into: library)
    }
    #endif
}
