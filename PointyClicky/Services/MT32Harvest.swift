// Android: services/MT32Harvest.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// MT-32 files that come with a game (13 Nov 2026): "If a game is
/// imported which has the MT files, offer to add them into PointyClicky's
/// settings; if a better version is seen by a later install, offer to
/// upgrade." Many copies carry the Roland ROMs in their folder (Trim keeps
/// them), where they play for that one game only.
///
/// After every install that went through (any route: Installer.take), and
/// once on the games already here (`sweepVersion`), every installed game's
/// folder is looked through, subfolders too. Files are told by their
/// fingerprints (MT32's table), never their names. What every game brought
/// is pooled with Setup's pair and the best is chosen the way Setup chooses
/// (MT32.choose), so halves from two games make a pair and several games
/// with files make one offer. It is offered only when it helps: a playable
/// pair of one family that isn't the one Setup has (nothing yet, half a
/// pair, or a worse one). Otherwise nothing is said.
///
/// The offer waits for the shelf (RootView: never over a game, never over
/// an install's own toast). "Keep" goes through Setup's own Add MT-32 files
/// (written, read back and fingerprinted before anything else moves); only
/// then do the games' copies go, each read again first, so every game plays
/// the one best pair from Setup. "Not now" changes nothing and that pair is
/// never offered again; a better one still is. Nothing is ever sent anywhere.
///
/// Setup › MT-32 sound shows the same pick (`inGames`, declined or not) with
/// "Use them for every game", which is Keep. And whichever way Setup gains a
/// pair (Keep, Add MT-32 files, the private collection), MT32 then calls
/// `tidy`: every game's copies that pair covers go, so no game goes on
/// playing a worse pair of its own. Every look after an install clears
/// those first, in the same one walk, so a game that brings a worse pair plays Setup's.
@MainActor @Observable
final class MT32Harvest {
    static let shared = MT32Harvest()
    private init() {}

    /// An MT-32 or CM-32L file in a game's folder.
    struct Seen: Equatable, Sendable {
        let url: URL
        let sha1: String
        /// The game's short title, for the offer's words.
        let game: String
        /// The game's folder: a subfolder the files leave empty goes too, never this.
        let root: URL
    }

    struct Offer: Equatable, Identifiable {
        let control: MT32.ROM
        let pcm: MT32.ROM
        /// The games the pair came with, by short title.
        let games: [String]
        /// Setup already plays a pair: this one replaces it.
        let swap: Bool
        /// Every MT-32 file found in the games' folders (they go once the pair is kept, if no better).
        let seen: [Seen]
        /// The one game whose files make the pair by themselves (with Setup's), if one does.
        let source: String?
        var id: String { control.sha1 + "|" + pcm.sha1 }

        /// "Loom came with MT-32 files. Keep them for every game?"
        var message: String {
            let who = Self.list(games)
            return swap ? "\(who) came with a better MT-32 pair (\(control.name)). Swap it in?"
                        : "\(who) came with MT-32 files. Keep them for every game?"
        }
        var keep: String { swap ? "Swap it in" : "Keep for every game" }

        /// Setup's line: "Loom came with MT-32 files.", or "Your games came
        /// with MT-32 files." when the pair is split across games.
        var setupLine: String {
            let who = source ?? "Your games"
            return swap ? "\(who) came with a better MT-32 pair (\(control.name))."
                        : "\(who) came with MT-32 files."
        }

        /// "Loom", "Loom and Zak", "Loom, Zak and Indy 3".
        static func list(_ names: [String]) -> String {
            guard names.count > 1 else { return names.first ?? "A game" }
            return names.dropLast().joined(separator: ", ") + " and " + names.last!
        }
    }

    /// The pair on offer, waiting for the shelf. One at a time.
    private(set) var offer: Offer?
    /// What the games hold that beats Setup's pair, declined or not: Setup's
    /// line and its "Use them for every game". Nil when nothing would help.
    private(set) var inGames: Offer?
    @ObservationIgnored private var pending: Task<Void, Never>?
    /// The installed games, to look through: given once, as the app starts
    /// (PointyClickyApp), so a tidy is never skipped for want of it.
    @ObservationIgnored private weak var library: Library?
    func attach(_ library: Library) { self.library = library }

    /// One MT-32 file found in a game's folder, with its bytes (for MT32.choose).
    typealias Found = (seen: Seen, data: Data)

    // MARK: Looking

    /// An install went through: look again, a moment later (a folder check
    /// files several games in a row; one look after the last).
    func look() {
        pending?.cancel()
        pending = Task {
            try? await Task.sleep(for: .seconds(1))
            guard !Task.isCancelled else { return }
            await run()
        }
    }

    /// Raised when the look changes (it now reaches every installed game):
    /// the games already here are looked through once more.
    static let sweepVersion = 1
    private static let sweptKey = "mt32Harvest.swept"
    private static let declinedKey = "mt32Harvest.declined"

    /// At launch: once after this update (the games already installed), and
    /// whenever games turned up that no install brought (`found`).
    func launch(found: Bool) {
        let swept = UserDefaults.standard.integer(forKey: Self.sweptKey) >= Self.sweepVersion
        guard !swept || found else { return }
        UserDefaults.standard.set(Self.sweepVersion, forKey: Self.sweptKey)
        look()
    }

    /// One walk through the games' folders: the copies Setup's pair covers
    /// go first (a game that brought the same pair, or a worse one, plays
    /// Setup's), then what's left is weighed against Setup's.
    private func run() async {
        let mt32 = MT32.shared
        guard offer == nil, !mt32.busy else { return }
        var found = await scanGames()
        if mt32.ready { found = await clearCovered(found) }
        // The gold standard already in Setup (the private collection's pair): nothing can beat it.
        guard offer == nil, !mt32.goldStandard, !mt32.busy else { return }
        let here = setupPair
        let declined = Set(UserDefaults.standard.stringArray(forKey: Self.declinedKey) ?? [])
        let best = await best(of: found)
        inGames = best
        // Setup may have changed meanwhile (a pick in Files, the private collection).
        guard let best, !declined.contains(best.id), offer == nil, setupPair == here else { return }
        AppLog.note("MT-32 harvest: offering %@ + %@ from %@", best.control.name, best.pcm.name, best.games.joined(separator: ", "))
        offer = best
    }

    /// Setup › MT-32 sound opened, or its pair changed: what the games hold, again.
    func refresh() async { await refresh(from: await scanGames()) }

    private func refresh(from found: [Found]) async {
        let here = setupPair
        let best = await best(of: found)
        if setupPair == here { inGames = best }
    }

    private var setupPair: [String?] { [MT32.shared.control?.sha1, MT32.shared.pcm?.sha1] }

    /// Every MT-32 file in every installed game's folder, read once, off the main thread.
    private func scanGames() async -> [Found] {
        guard let library else { return [] }
        let folders = library.games.map { (url: Paths.game(for: $0), game: $0.shortTitle) }
        return await Task.detached(priority: .utility) { Self.scan(folders) }.value
    }

    /// The best pair the games' files make with Setup's, when it beats
    /// Setup's (a playable pair of one family that isn't Setup's: the pooled
    /// choice only differs from Setup's when it is better). Declined or not.
    private func best(of found: [Found]) async -> Offer? {
        let mt32 = MT32.shared
        guard !mt32.goldStandard, !found.isEmpty else { return nil }
        let here = (mt32.control?.sha1, mt32.pcm?.sha1)
        let swap = mt32.ready
        return await Task.detached(priority: .utility) { () -> Offer? in
            let best = MT32.choose(from: MT32.stored() + found.map(\.data))
            guard let c = best.control?.rom, let p = best.pcm?.rom, c.family == p.family,
                  c.sha1 != here.0 || p.sha1 != here.1 else { return nil }
            // The games whose files make the pair (whole, or a half of one).
            let pair: Set<String> = [c.sha1, p.sha1]
            let needed = pair.subtracting([here.0, here.1].compactMap { $0 })
            var games: [String] = []
            var holds: [String: Set<String>] = [:]
            for s in found.map(\.seen) {
                guard let whole = MT32.whole(s.sha1)?.sha1, pair.contains(whole) else { continue }
                if !games.contains(s.game) { games.append(s.game) }
                holds[s.game, default: []].insert(whole)
            }
            let source = games.first { needed.isSubset(of: holds[$0] ?? []) }
            return Offer(control: c, pcm: p, games: games, swap: swap, seen: found.map(\.seen), source: source)
        }.value
    }

    /// Every file of a ROM's size in the games' folders, all the way down, that
    /// MT32's table knows (whole or half: MT32.recognise). Read only.
    nonisolated static func scan(_ folders: [(url: URL, game: String)]) -> [Found] {
        var out: [Found] = []
        for folder in folders {
            let walk = FileManager.default.enumerator(at: folder.url, includingPropertiesForKeys: [.isRegularFileKey, .fileSizeKey])
            while let f = walk?.nextObject() as? URL {
                guard let v = try? f.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey]), v.isRegularFile == true,
                      let size = v.fileSize, let known = MT32.recognise(at: f, size: size) else { continue }
                out.append((seen: Seen(url: f, sha1: known.sha1, game: folder.game, root: folder.url), data: known.data))
            }
        }
        return out
    }

    // MARK: The answer

    /// "Keep for every game" / "Swap it in": the files into Setup, checked,
    /// and only then out of the games' folders (MT32.add tidies them).
    func keep() async {
        guard let o = offer else { return }
        offer = nil
        await take(o)
    }

    /// Setup's "Use them for every game": the same as Keep.
    func useInGames() async {
        guard let o = inGames else { return }
        offer = nil; inGames = nil
        await take(o)
    }

    private func take(_ o: Offer) async {
        let outcome = await MT32.shared.add(o.seen.map(\.url))
        // What Setup holds is read back from its folder and fingerprinted (MT32.reload): the check.
        guard MT32.shared.control?.sha1 == o.control.sha1, MT32.shared.pcm?.sha1 == o.pcm.sha1 else {
            if outcome == .notKept, let problem = outcome.problem { Sfx.play(.error); Toast.say(problem, good: false) }
            return
        }
        AppLog.note("MT-32 harvest: kept %@ + %@", o.control.name, o.pcm.name)
        Toast.say(o.swap ? "Swapped in the \(o.control.name)" : "MT-32 sound is on for every game")
    }

    /// "Not now": nothing moves, and this pair isn't offered again.
    func notNow() {
        guard let o = offer else { return }
        offer = nil
        var declined = UserDefaults.standard.stringArray(forKey: Self.declinedKey) ?? []
        if !declined.contains(o.id) { declined.append(o.id) }
        UserDefaults.standard.set(declined, forKey: Self.declinedKey)
    }

    /// Setup gained a pair (MT32.consider, after its files are written and
    /// read back): every installed game's copies that pair covers go, so
    /// every game plays Setup's. A game's better file stays (that is an
    /// offer, not a tidy). Then what's left in the games is weighed again.
    func tidy() async {
        let left = await clearCovered(await scanGames())
        await refresh(from: left)
        // An offer still waiting for the shelf that no longer beats Setup goes with them.
        if let o = offer, inGames?.id != o.id { offer = nil }
    }

    /// The found files Setup's pair covers, removed (`clear`); what's left.
    private func clearCovered(_ found: [Found]) async -> [Found] {
        let mt32 = MT32.shared
        guard let c = mt32.control, let p = mt32.pcm, c.family == p.family, !found.isEmpty else { return found }
        let gone = await Task.detached(priority: .utility) { Self.clear(found.map(\.seen), kept: c, p) }.value
        if !gone.isEmpty { AppLog.note("MT-32: Setup has %@ + %@, %d copies cleared from game folders", c.name, p.name, gone.count) }
        return found.filter { !gone.contains($0.seen.url) }
    }

    /// The games' copies that Setup's pair now covers: the pair itself (whole
    /// or halves), and anything worse (a lower control; an MT-32 sound file,
    /// which is the CM-32L's first half). A better file of the other family
    /// stays: it may make a better pair one day. Each is read again and
    /// removed only if it is still the file that was seen; a folder that
    /// can't be written keeps it (the game then plays its own copy). A
    /// subfolder left empty goes too. The files removed.
    nonisolated static func clear(_ seen: [Seen], kept control: MT32.ROM, _ pcm: MT32.ROM) -> Set<URL> {
        var removed: Set<URL> = []
        for s in seen {
            guard let rom = MT32.whole(s.sha1) else { continue }
            let covered = rom.slot == .control ? rom.rank >= control.rank : (rom.family == pcm.family || rom.family == .mt32)
            guard covered, let data = try? Data(contentsOf: s.url), MT32.sha1(data) == s.sha1,
                  (try? FileManager.default.removeItem(at: s.url)) != nil else { continue }
            removed.insert(s.url)
            // A subfolder that held only ROMs ("Roland/") goes with them.
            var dir = s.url.deletingLastPathComponent().standardizedFileURL
            while dir.path.hasPrefix(s.root.standardizedFileURL.path + "/"),
                  (try? FileManager.default.contentsOfDirectory(atPath: dir.path))?.isEmpty == true,
                  (try? FileManager.default.removeItem(at: dir)) != nil {
                dir = dir.deletingLastPathComponent()
            }
        }
        return removed
    }

    #if DEBUG
    /// `-mt32-plant`: forget what was swept and declined, so the next look offers again.
    static func forget() {
        UserDefaults.standard.removeObject(forKey: sweptKey)
        UserDefaults.standard.removeObject(forKey: declinedKey)
    }
    #endif
}
