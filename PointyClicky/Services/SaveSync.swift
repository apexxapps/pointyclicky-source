// Android: (no file of its own: saves don't sync between Android devices, android/DECISIONS.md Q2; the folder checks are FoldersTest)
import Foundation
import os

/// Saves between your devices, through iCloud (part of PointyClicky+). Only a
/// game's Saves/ and its per-save journals (Journal/jNN.json) travel; game
/// files never do, nor this device's live journal or edition stamp, nor a save the
/// engine is still writing (<name>.tmp, saves_atomic.patch; one left by a write cut short),
/// nor a save cut short (SaveFiles.cutShort): its slot is left as it is on both sides, never
/// copied over the other side's save and never taken for a removal, until a whole save is there.
///
/// Each device keeps a manifest of how every file looked at the last sync, so
/// it can tell who changed what:
/// - changed here only: upload; changed there only: download;
/// - changed on both (two devices saved the same slot): keep both. The newer
///   stays in the slot, the other moves to a free slot with its journal and picture;
/// - gone there but unchanged here since (a reset on the other device): moved
///   to this device's trash, so it can still be brought back for a week;
/// - gone here but unchanged there (a reset here): removed from iCloud.
/// Nothing is ever simply overwritten or deleted.
enum SaveSync {
    static let container = "iCloud.app.apexx.pointyclicky"

    struct Report: Equatable {
        var up = 0, down = 0, trashed = 0, removed = 0
        var moved: [Int: Int] = [:]          // conflicting slot -> the free slot the other copy went to
        var changedLocally: Bool { down > 0 || trashed > 0 || !moved.isEmpty }
    }

    /// iCloud's folder for saves: inside the app's container, outside its
    /// Documents, so it isn't shown as a folder in iCloud Drive. nil without
    /// iCloud (signed out, or the capability not on). Can block: call off the main thread.
    nonisolated static func cloudRoot() -> URL? {
        FileManager.default.url(forUbiquityContainerIdentifier: container)?.appendingPathComponent("Saves", isDirectory: true)
    }

    /// "Also reset iCloud" (Setup › Start over): every game's saves and
    /// journals leave iCloud. Other devices follow at their next sync: their
    /// copies go to their trash (kept a week), as with any save removed elsewhere.
    /// Can block: call off the main thread.
    nonisolated static func eraseCloud() {
        guard let root = cloudRoot() else { return }
        if let completions = Completion.Store.cloudURL() { remove(completions, coordinated: true) }   // THE END's record too
        for item in (try? FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? [] {
            remove(item, coordinated: true)
        }
    }

    // MARK: The sync

    /// One game: `local` is its folder (with Saves/ and Journal/), `cloud` its
    /// folder in iCloud, `manifest` what each file looked like last time.
    nonisolated static func sync(local: URL, cloud: URL, manifest: inout [String: String],
                                 trash: URL, coordinated: Bool = true, gameID: String = "") -> Report {
        let fm = FileManager.default
        var report = Report()
        try? fm.createDirectory(at: cloud, withIntermediateDirectories: true)
        let (here, cutHere) = listing(in: local), (there, cutThere) = listing(in: cloud, cloud: coordinated)
        let held = cutHere.union(cutThere)
        var used = Set((Array(here.keys) + Array(there.keys)).compactMap { SaveFiles.slot(ofSavePath: $0) })

        // Saves before journals: a conflicting save takes its journal along before the journal pass touches it.
        let paths = Set(here.keys).union(there.keys).sorted { ($0.hasPrefix("Saves/") ? 0 : 1, $0) < ($1.hasPrefix("Saves/") ? 0 : 1, $1) }
        var settled: Set<String> = []        // pictures a conflict already put right this pass
        for path in paths where !settled.contains(path) && !held.contains(path) {
            let l = here[path], c = there[path], m = manifest[path]
            let lu = local.appendingPathComponent(path), cu = cloud.appendingPathComponent(path)
            switch (l, c) {
            case let (l?, nil):
                if m == l {                                   // removed there, untouched here: follow, into the trash
                    move(lu, toTrash: trash, path: path); manifest[path] = nil; report.trashed += 1
                } else if copy(lu, to: cu, coordinated: coordinated) { manifest[path] = l; report.up += 1 }
            case let (nil, c?):
                if m == c {                                   // removed here, untouched there: remove there too
                    remove(cu, coordinated: coordinated); manifest[path] = nil; report.removed += 1
                } else if copy(cu, to: lu, coordinated: coordinated) { manifest[path] = c; report.down += 1 }
            case let (l?, c?):
                if l == c { manifest[path] = l }
                else if l == m { if copy(cu, to: lu, coordinated: coordinated) { manifest[path] = c; report.down += 1 } }
                else if c == m { if copy(lu, to: cu, coordinated: coordinated) { manifest[path] = l; report.up += 1 } }
                else if path.hasPrefix("Journal/") {
                    // Journals follow their save; newer wins (the save's own conflict moves its copy).
                    if date(l) >= date(c) { if copy(lu, to: cu, coordinated: coordinated) { manifest[path] = l; report.up += 1 } }
                    else if copy(cu, to: lu, coordinated: coordinated) { manifest[path] = c; report.down += 1 }
                } else if let n = SaveFiles.slot(ofSavePath: path), let free = SaveFiles.freeSlot(notIn: used, gameID: gameID) {
                    // Two devices saved the same slot. Newer stays; the other moves to a free slot
                    // here with its journal and picture (SaveFiles.bundle).
                    used.insert(free)
                    let localNewer = date(l) >= date(c)
                    let olderRoot = localNewer ? cloud : local
                    let from = SaveFiles.bundle(savePath: path, slot: n, gameID: gameID)
                    let to = SaveFiles.bundle(savePath: SaveFiles.renamed(path, slot: free), slot: free, gameID: gameID)
                    for (i, (f, t)) in zip(from, to).enumerated() {
                        let src = olderRoot.appendingPathComponent(f), dst = local.appendingPathComponent(t)
                        if i == 0 || fm.fileExists(atPath: src.path) { _ = copy(src, to: dst, coordinated: coordinated) }
                        else { try? fm.removeItem(at: dst) }     // a stale one there mustn't attach to this save
                    }
                    if localNewer { _ = copy(lu, to: cu, coordinated: coordinated); manifest[path] = l; report.up += 1 }
                    else { _ = copy(cu, to: lu, coordinated: coordinated); manifest[path] = c; report.down += 1 }
                    // The slot's picture follows the save that stays (journals settle by date below).
                    let pic = SaveFiles.picture(n, gameID: gameID)
                    if let stamp = localNewer ? here[pic] : there[pic],
                       copy((localNewer ? local : cloud).appendingPathComponent(pic),
                            to: (localNewer ? cloud : local).appendingPathComponent(pic), coordinated: coordinated) {
                        manifest[pic] = stamp; settled.insert(pic)
                    } else if (localNewer ? there[pic] : here[pic]) != nil {
                        // The newer has none: the older's (already carried to the free slot) leaves the slot.
                        remove((localNewer ? cloud : local).appendingPathComponent(pic), coordinated: coordinated)
                        manifest[pic] = nil; settled.insert(pic)
                    }
                    report.moved[n] = free
                    // The moved copy goes up on the next pass, like any new save.
                }
            case (nil, nil): break
            }
        }
        return report
    }

    // MARK: Files

    /// What travels, by path under the game's folder, with a stamp (size and whole-second date).
    nonisolated static func files(in root: URL, cloud: Bool = false) -> [String: String] { listing(in: root, cloud: cloud).files }

    /// The same, and apart from it the saves cut short there (SaveFiles.cutShort), by path: they don't travel.
    nonisolated private static func listing(in root: URL, cloud: Bool = false) -> (files: [String: String], cutShort: Set<String>) {
        let fm = FileManager.default
        var out: [String: String] = [:], cut: Set<String> = []
        for (folder, keep) in [(Paths.savesFolder, { (n: String) in n != Edition.file && !n.hasPrefix(".") && !n.hasSuffix(".tmp") }),
                               (Paths.journalFolder, SaveFiles.isSaveJournal)] {
            let dir = root.appendingPathComponent(folder)
            for name in (try? fm.contentsOfDirectory(atPath: dir.path)) ?? [] {
                // iCloud lists a file not yet on this device as ".name.icloud": ask for it, take it next time.
                if cloud, name.hasPrefix("."), name.hasSuffix(".icloud") {
                    try? fm.startDownloadingUbiquitousItem(at: dir.appendingPathComponent(name)); continue
                }
                guard keep(name) else { continue }
                let url = dir.appendingPathComponent(name)
                guard let v = try? url.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey, .isDirectoryKey]),
                      v.isDirectory != true else { continue }
                let path = "\(folder)/\(name)"
                if SaveFiles.slot(ofSavePath: path) != nil, SaveFiles.cutShort(url) { cut.insert(path); continue }
                out[path] = "\(v.fileSize ?? 0):\(Int((v.contentModificationDate ?? .distantPast).timeIntervalSince1970))"
            }
        }
        return (out, cut)
    }

    nonisolated private static func date(_ stamp: String) -> Int { Int(stamp.split(separator: ":").last ?? "") ?? 0 }

    /// A temp file a killed sync left behind (".sync-…"): cleared at the next sync.
    nonisolated static func sweepTemps(in root: URL) {
        let fm = FileManager.default
        for folder in [Paths.savesFolder, Paths.journalFolder] {
            let dir = root.appendingPathComponent(folder)
            for name in (try? fm.contentsOfDirectory(atPath: dir.path)) ?? [] where name.hasPrefix(".sync-") {
                try? fm.removeItem(at: dir.appendingPathComponent(name))
            }
        }
    }

    /// Copies keeping the date, so the stamp on both sides matches.
    nonisolated private static func copy(_ from: URL, to: URL, coordinated: Bool) -> Bool {
        let fm = FileManager.default
        let date = (try? from.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
        var ok = false
        let work = { (src: URL, dst: URL) in
            try? fm.createDirectory(at: dst.deletingLastPathComponent(), withIntermediateDirectories: true)
            let tmp = dst.deletingLastPathComponent().appendingPathComponent(".sync-\(UUID().uuidString)")
            do {
                try fm.copyItem(at: src, to: tmp)
                if fm.fileExists(atPath: dst.path) { _ = try fm.replaceItemAt(dst, withItemAt: tmp) } else { try fm.moveItem(at: tmp, to: dst) }
                if let date { try? fm.setAttributes([.modificationDate: date], ofItemAtPath: dst.path) }
                ok = true
            } catch { try? fm.removeItem(at: tmp) }
        }
        if coordinated {
            var err: NSError?
            NSFileCoordinator().coordinate(readingItemAt: from, options: [], writingItemAt: to, options: .forReplacing, error: &err) { work($0, $1) }
        } else { work(from, to) }
        return ok
    }

    nonisolated private static func remove(_ url: URL, coordinated: Bool) {
        if coordinated {
            var err: NSError?
            NSFileCoordinator().coordinate(writingItemAt: url, options: .forDeleting, error: &err) { try? FileManager.default.removeItem(at: $0) }
        } else { try? FileManager.default.removeItem(at: url) }
    }

    nonisolated private static func move(_ url: URL, toTrash trash: URL, path: String) {
        let dst = trash.appendingPathComponent(path)
        try? FileManager.default.createDirectory(at: dst.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? FileManager.default.removeItem(at: dst)
        try? FileManager.default.moveItem(at: url, to: dst)
    }
}

/// The switch and the schedule: when to sync, for which games, and telling
/// the library when saves arrived.
@MainActor @Observable
final class CloudSaves {
    static let shared = CloudSaves()

    /// The player's choice (Setup), on by default.
    var on: Bool {
        get { choice }
        set { choice = newValue; UserDefaults.standard.set(newValue, forKey: Self.onKey) }
    }
    nonisolated private static let onKey = "cloudSaves"
    /// The switch as stored, readable from anywhere (THE END's record obeys it too: Library.syncCompletions).
    nonisolated static var stored: Bool { UserDefaults.standard.object(forKey: onKey) as? Bool ?? true }
    private var choice = CloudSaves.stored
    /// iCloud is there to use (signed in, capability on). Found once, off the main thread.
    private(set) var available = false
    private(set) var lastSync: Date?
    private var running = false
    /// Games asked for while a sync was running (nil inside: every game); synced straight after.
    private var pending: Set<String?> = []
    /// Bumped by a reset: a sync that began before it stops at its next game
    /// and keeps nothing (no manifests written, no results told to the library).
    nonisolated private static let generation = OSAllocatedUnfairLock(initialState: 0)
    /// A reset is under way: no sync starts until it's done.
    private var resetting = false

    /// Part of PointyClicky+.
    var allowed: Bool { available && Plus.shared.entitled }
    var active: Bool { allowed && on }

    private init() {
        Task.detached { let root = SaveSync.cloudRoot(); await MainActor.run { CloudSaves.shared.available = root != nil } }
    }

    /// Every game in the library, or one. Quietly does nothing when off.
    func sync(_ library: Library, only game: Game? = nil) {
        guard active, !resetting else { return }
        // A save made during a sync must still travel: remember it and go again after.
        guard !running else { pending.insert(game?.id); return }
        running = true
        let games = game.map { [$0] } ?? library.games
        let jobs = games.map { (id: $0.id, local: Paths.root(for: $0), trash: Paths.trash(for: $0)) }
        let gen = Self.generation.withLock { $0 }
        Task {
            let reports = await Task.detached(priority: .utility) { () -> [String: SaveSync.Report] in
                guard let root = SaveSync.cloudRoot() else { return [:] }
                var out: [String: SaveSync.Report] = [:]
                for job in jobs {
                    guard CloudSaves.current(gen) else { break }
                    SaveSync.sweepTemps(in: job.local)
                    var manifest = CloudSaves.manifest(job.id)
                    out[job.id] = SaveSync.sync(local: job.local, cloud: root.appendingPathComponent(job.id),
                                                manifest: &manifest, trash: job.trash, gameID: job.id)
                    // A reset meanwhile: this game's record went with everything else; don't write it back.
                    guard CloudSaves.current(gen) else { break }
                    CloudSaves.store(manifest, job.id)
                }
                return out
            }.value
            running = false
            // A reset came in while this ran: what it found belongs to a library that's gone.
            guard Self.current(gen) else { return }
            lastSync = .now
            let changed = reports.filter { $0.value.changedLocally }
            if !changed.isEmpty { await library.refreshSaves(); library.rescore() }
            if let (id, r) = reports.first(where: { !$0.value.moved.isEmpty }), let g = Catalog.game(id), let (from, to) = r.moved.first {
                Toast.say("Two devices saved \(g.shortTitle) in slot \(from). Both kept: the older is now slot \(to).", good: true)
            }
            AppLog.note("cloud saves: %@", reports.map { "\($0.key) up \($0.value.up) down \($0.value.down)" }.joined(separator: ", "))
            // Anything asked for meanwhile: once more (everything, if a full sync was asked for).
            if !pending.isEmpty {
                let ids = pending; pending = []
                if ids.contains(nil) { sync(library) }
                else { for id in ids { if let id, let g = Catalog.game(id) { sync(library, only: g) } } }
            }
        }
    }

    nonisolated private static func current(_ gen: Int) -> Bool { generation.withLock { $0 } == gen }

    /// Reset to a fresh install (Library.resetToFreshInstall). A sync still
    /// running is told to stop and given up to ten seconds to finish the game
    /// it's on (whatever it finds is dropped). With `eraseCloud`, iCloud is
    /// emptied and waited for. Then `wipe` runs, with no sync able to start
    /// until it's done, and the switch is back as a new install has it.
    func reset(eraseCloud: Bool, wipe: () -> Void) async {
        resetting = true
        Self.generation.withLock { $0 += 1 }
        pending = []
        let asked = Date.now
        while running, Date.now.timeIntervalSince(asked) < 10 { try? await Task.sleep(for: .milliseconds(100)) }
        if eraseCloud { await Task.detached(priority: .userInitiated) { SaveSync.eraseCloud() }.value }
        wipe()
        choice = true
        lastSync = nil
        resetting = false
    }

    nonisolated private static func manifestURL(_ id: String) -> URL {
        Paths.appSupport.appendingPathComponent("Sync").appendingPathComponent("\(id).json")
    }
    nonisolated static func manifest(_ id: String) -> [String: String] {
        (try? Data(contentsOf: manifestURL(id))).flatMap { try? JSONDecoder().decode([String: String].self, from: $0) } ?? [:]
    }
    nonisolated static func store(_ m: [String: String], _ id: String) {
        let url = manifestURL(id)
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? JSONEncoder().encode(m).write(to: url, options: .atomic)
    }
}
