// Android: services/GOGContent.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import CryptoKit
import UIKit

/// A GOG game fetched file by file: only the files its `keep` list names
/// (11 Nov 2026: "when we grabbed the game from manually downloaded
/// files we'd harvest only what we need anyway, so the end result would be
/// identical"). GOG Galaxy's content system, as heroic-gogdl and
/// lgogdownloader read it (checked against both, and GOG's live answers,
/// 11 Nov 2026):
///
/// - builds: content-system.gog.com/products/<id>/os/<os>/builds?generation=2
///   (public). The public build is the first with no branch. Generation 2
///   is chunked; generation 1 (Monkey Island 2 SE's only build) is one big
///   main.bin read by byte ranges.
/// - gen 2: the build's manifest (zlib JSON) lists depots; each depot's
///   manifest (gog-cdn-fastly.gog.com/content-system/v2/meta/aa/bb/<hash>,
///   public) lists files and their chunks. A chunk is fetched by its
///   compressedMd5 through a secure link (signed in), checked, inflated
///   (zlib), checked again, and written in order; the file's md5 at the end.
/// - gen 1: repository.json, then each depot's file list
///   (…/content-system/v1/manifests/<game>/<os>/<timestamp>/<depot>.json):
///   each file is a byte range of main.bin, checked by its md5.
///
/// Files are written straight into the game's layout (relative to the keep
/// list's root) in Application Support/Fetching/<game>, then the folder goes
/// through the importer like any other (ScummVM's recognition, Trim).
/// A fetch that stops for any reason takes the folder with it, and a launch
/// sweeps away one a killed app left: an install works or it doesn't, never
/// carried on from parts (27 Nov 2026). A pack's games come from the pack's game that is theirs (plan).
/// Any trouble before the first byte (no build, the build lacks the keep
/// list's files, no secure link) and GOGAccount uses the installer as before.
enum GOGContent {
    enum Outcome { case installed, failed, unavailable(String) }

    struct Chunk: Equatable { let md5: String; let size: Int64; let compressedMd5: String; let compressedSize: Int64 }
    struct File: Equatable {
        let path: String          // as in the build, `/`-separated
        let size: Int64
        let md5: String?          // the whole file's, when GOG gives one
        var chunks: [Chunk] = []  // gen 2
        var offset: Int64 = 0     // gen 1: where it sits in main.bin
        /// What fetching it costs: the compressed chunks, or the bytes.
        var download: Int64 { chunks.isEmpty ? size : chunks.reduce(0) { $0 + $1.compressedSize } }
    }
    struct Plan {
        let productID: Int
        let os: String
        let generation: Int
        let timestamp: String     // gen 1's build timestamp (its secure link's path)
        let root: String          // the keep list's root in the build ("" at the top)
        let files: [File]         // only those kept
        /// The language these files are in (English when the build hasn't the one asked for),
        /// and every language the build has files of its own for (English first; none: no choice).
        var language = GameLanguage.english
        var languages: [GameLanguage] = []
        var bytes: Int64 { files.reduce(0) { $0 + $1.size } }
        var download: Int64 { files.reduce(0) { $0 + $1.download } }
    }

    enum Problem: LocalizedError {
        case http(Int), notJSON, noBuild, noFiles, badChunk(String), badFile(String), noLink
        var errorDescription: String? {
            switch self {
            case .http(let c): return "GOG answered \(c)"
            case .notJSON: return "GOG's manifest didn't read"
            case .noBuild: return "no public build"
            case .noFiles: return "the build hasn't the files the keep list names"
            case .badChunk(let m): return "a piece of \(m) arrived damaged"
            case .badFile(let p): return "\(p) didn't check out"
            case .noLink: return "GOG didn't hand over a download link"
            }
        }
    }

    /// Games fetched this way from one of their GOG products (Game.gogProducts): a keep
    /// list, and the product's own game (not a goodie, as Broken Sword's original or the
    /// 25th Anniversary Editions' legacy versions are: those stay on the installer route,
    /// while Simon's and The 7th Guest's delisted originals come this way).
    static func suits(_ game: Game, _ product: GOGProduct) -> Bool {
        guard !game.keep.isEmpty, !product.closed else { return false }
        if let first = product.files.first, !GOGAccount.installers.contains(first) { return false }
        return true
    }

    // MARK: Small pure pieces (GOGContentTest checks them)

    /// GOG's store path for a hash: "ab/cd/abcd…".
    static func galaxyPath(_ hash: String) -> String {
        guard hash.count > 4 else { return hash }
        return "\(hash.prefix(2))/\(hash.dropFirst(2).prefix(2))/\(hash)"
    }

    static func metaURL(_ hash: String) -> URL { URL(string: "https://gog-cdn-fastly.gog.com/content-system/v2/meta/\(galaxyPath(hash))")! }
    static func buildsURL(_ product: Int, os: String) -> URL {
        URL(string: "https://content-system.gog.com/products/\(product)/os/\(os)/builds?generation=2")!
    }
    static func secureLinkURL(_ product: Int, generation: Int, os: String, timestamp: String) -> URL {
        generation == 2
            ? URL(string: "https://content-system.gog.com/products/\(product)/secure_link?_version=2&generation=2&path=/")!
            : URL(string: "https://content-system.gog.com/products/\(product)/secure_link?_version=2&type=depot&path=/\(os)/\(timestamp)/")!
    }

    /// One of a secure link's CDNs: a URL with `{key}` holes, and what fills them.
    struct Endpoint: Equatable {
        let name: String
        let format: String
        var parameters: [String: String]
        let priority: Int
        let fallbackOnly: Bool

        /// The URL for something under this endpoint: the path goes inside the
        /// `path` parameter (the token may come after it), then every hole is filled.
        func url(appending sub: String) -> URL? {
            var p = parameters
            p["path"] = (p["path"] ?? "") + "/" + sub
            var s = format
            for (k, v) in p { s = s.replacingOccurrences(of: "{\(k)}", with: v) }
            return URL(string: s)
        }
    }

    /// A secure link's answer, best CDN first (not fallback-only, then highest priority).
    static func endpoints(from data: Data) -> [Endpoint] {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let urls = root["urls"] as? [[String: Any]] else { return [] }
        let all = urls.compactMap { u -> Endpoint? in
            guard let format = u["url_format"] as? String else { return nil }
            var params: [String: String] = [:]
            for (k, v) in (u["parameters"] as? [String: Any]) ?? [:] { params[k] = "\(v)" }
            return Endpoint(name: u["endpoint_name"] as? String ?? "", format: format, parameters: params,
                            priority: (u["priority"] as? Int) ?? 0, fallbackOnly: (u["fallback_only"] as? Bool) ?? false)
        }
        return all.sorted { ($0.fallbackOnly ? 1 : 0, -$0.priority) < ($1.fallbackOnly ? 1 : 0, -$1.priority) }
    }

    static func md5(_ data: Data) -> String { Insecure.MD5.hash(data: data).map { String(format: "%02x", $0) }.joined() }

    /// zlib (with its header), of a size not known ahead: a buffer that grows until it fits.
    static func inflate(_ z: Data, expected: Int? = nil) throws -> Data {
        if let expected { return try PkgArchive.inflateZlib(z, expected: expected) }
        var cap = max(z.count * 8, 1 << 16)
        for _ in 0..<6 {
            let out = try PkgArchive.inflateZlib(z, expected: cap)
            if out.count < cap { return out }
            cap *= 4
        }
        throw Problem.notJSON
    }

    /// A downloaded chunk, checked before and after inflating.
    static func open(_ body: Data, _ c: Chunk) throws -> Data {
        guard md5(body) == c.compressedMd5 else { throw Problem.badChunk(c.compressedMd5) }
        let raw = try PkgArchive.inflateZlib(body, expected: Int(c.size))
        guard raw.count == Int(c.size), md5(raw) == c.md5 else { throw Problem.badChunk(c.compressedMd5) }
        return raw
    }

    /// A manifest: zlib JSON, or plain JSON (gen 1).
    static func json(_ data: Data) throws -> [String: Any] {
        if let j = try? JSONSerialization.jsonObject(with: data) as? [String: Any] { return j }
        guard let j = try JSONSerialization.jsonObject(with: try inflate(data)) as? [String: Any] else { throw Problem.notJSON }
        return j
    }

    /// A depot's files are for this language: GOG names it, or the depot is for every language.
    static func speaks(_ langs: [String], _ language: GameLanguage) -> Bool {
        GameLanguage.everyone(langs) || language.among(langs)
    }

    /// The languages a build offers as a choice, from its depots' language lists (GOG's own
    /// depots left out): each one whose depots differ from English's, English first. A build
    /// with one copy for every language (Beneath a Steel Sky's: one depot naming seven)
    /// offers none: that copy's languages are switched in the game (Library.languages).
    static func languages(ofDepots depots: [[String]]) -> [GameLanguage] {
        func set(_ l: GameLanguage) -> [Int] { depots.indices.filter { speaks(depots[$0], l) } }
        let english = set(.english)
        let others = GameLanguage.all.filter { l in
            l != .english && depots.contains { l.among($0) } && set(l) != english
        }
        return others.isEmpty ? [] : [.english] + others
    }

    /// The language a build is fetched in: the one asked for when it's on offer, else English.
    static func language(_ wanted: GameLanguage, ofDepots depots: [[String]]) -> GameLanguage {
        languages(ofDepots: depots).contains(wanted) ? wanted : .english
    }

    /// A gen 2 depot manifest's files (support files and directories left out).
    static func files(fromDepot j: [String: Any]) -> [File] {
        let items = ((j["depot"] as? [String: Any])?["items"] as? [[String: Any]]) ?? []
        return items.compactMap { i in
            guard i["type"] as? String == "DepotFile", let path = i["path"] as? String,
                  !((i["flags"] as? [String]) ?? []).contains("support") else { return nil }
            let chunks = ((i["chunks"] as? [[String: Any]]) ?? []).compactMap { c -> Chunk? in
                guard let m = c["md5"] as? String, let cm = c["compressedMd5"] as? String else { return nil }
                return Chunk(md5: m, size: (c["size"] as? NSNumber)?.int64Value ?? 0, compressedMd5: cm,
                             compressedSize: (c["compressedSize"] as? NSNumber)?.int64Value ?? 0)
            }
            // A one-chunk file's own md5 is its chunk's.
            let md5 = (i["md5"] as? String) ?? (chunks.count == 1 ? chunks[0].md5 : nil)
            return File(path: normal(path), size: chunks.reduce(0) { $0 + $1.size }, md5: md5, chunks: chunks)
        }
    }

    /// A gen 1 depot's files.
    static func files(fromV1Depot j: [String: Any]) -> [File] {
        let items = ((j["depot"] as? [String: Any])?["files"] as? [[String: Any]]) ?? []
        return items.compactMap { f in
            guard f["directory"] == nil, (f["support"] as? Bool) != true, let path = f["path"] as? String else { return nil }
            return File(path: normal(path), size: (f["size"] as? NSNumber)?.int64Value ?? 0, md5: f["hash"] as? String,
                        offset: (f["offset"] as? NSNumber)?.int64Value ?? 0)
        }
    }

    /// `\` or `/`, never a leading one.
    static func normal(_ p: String) -> String {
        var s = p.replacingOccurrences(of: "\\", with: "/")
        while s.hasPrefix("/") { s.removeFirst() }
        return s
    }

    // MARK: The plan (public: no sign-in needed)

    private static func fetch(_ url: URL) async throws -> Data {
        var req = URLRequest(url: url)
        req.timeoutInterval = 30
        let (data, response) = try await URLSession.shared.data(for: req)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard code == 200 else { throw Problem.http(code) }
        return data
    }

    /// What to fetch for a game: its public build's files that its keep list
    /// names. Windows first (the flattest layout), then Mac.
    ///
    /// A pack (Space Quest 1+2+3, sold as one product) has no build of its
    /// own: its games do. Then the plan comes from the included game that is
    /// this one: its goggame-<id>.info is the game's signature, or the files
    /// kept hold every signature file (the keep list's resource.map alone
    /// can't tell: every Sierra game in a pack has one).
    /// The game list's id (the pack's) stays the one owned; owning a pack is
    /// owning the games in it, which is what the secure link asks.
    ///
    /// `from`: which of the game's GOG products (GOGAccount.product(of:): the
    /// one the account holds).
    ///
    /// `language`: the copy asked for, where the build has one of its own
    /// (languages(ofDepots:)); English otherwise, and when that copy hasn't the
    /// keep list's files. The plan says which it is.
    static func plan(for game: Game, from: GOGProduct, language: GameLanguage = .english) async throws -> Plan {
        let product = from.id
        guard !game.keep.isEmpty else { throw Problem.noFiles }
        do { return try await plan(product: product, game: game, language: language) } catch {
            let included = (try? await includedGames(in: product)) ?? []
            guard !included.isEmpty else { throw error }
            for id in included.sorted(by: { names(game, $0) && !names(game, $1) }) {
                if let p = try? await plan(product: id, game: game, language: language), names(game, id) || holdsSignature(p, game) { return p }
            }
            throw error
        }
    }

    /// The game's plan in each language GOG has files of its own for: English first, then
    /// each other language whose kept files really differ from English's (depots that
    /// differ only in what the keep list leaves out are one copy: no choice).
    /// One plan, English's: no choice before the download.
    static func plans(for game: Game, from: GOGProduct) async throws -> [Plan] {
        let english = try await plan(for: game, from: from)
        var all = [english]
        for l in english.languages where l != .english {
            if let p = try? await plan(for: game, from: from, language: l), p.language == l, p.files != english.files { all.append(p) }
        }
        return all
    }

    private static func plan(product: Int, game: Game, language: GameLanguage) async throws -> Plan {
        var last: Error = Problem.noBuild
        for os in ["windows", "osx"] {
            do {
                // Another language's copy that hasn't the keep list's files is no reason to
                // leave the build: the English one, as before there was a choice.
                if language != .english, let p = try? await plan(product: product, os: os, game: game, language: language) { return p }
                return try await plan(product: product, os: os, game: game)
            } catch { last = error }
        }
        throw last
    }

    /// The games in a pack, as GOG's public catalogue lists them (none for a game).
    static func includedGames(in product: Int) async throws -> [Int] {
        guard let j = try JSONSerialization.jsonObject(with: try await fetch(gamesURL(product))) as? [String: Any] else { throw Problem.notJSON }
        return included(fromGame: j)
    }
    static func gamesURL(_ product: Int) -> URL { URL(string: "https://api.gog.com/v2/games/\(product)")! }

    /// api.gog.com/v2/games' `_links.includesGames`: links to each game ("…/v2/games/1207661413?locale=en-US").
    static func included(fromGame j: [String: Any]) -> [Int] {
        let links = ((j["_links"] as? [String: Any])?["includesGames"] as? [[String: Any]]) ?? []
        return links.compactMap { ($0["href"] as? String).flatMap(URL.init(string:)).flatMap { Int($0.lastPathComponent) } }
    }

    /// The game's signature is this product's own goggame-<id>.info.
    static func names(_ game: Game, _ product: Int) -> Bool { game.signatureFiles.contains("goggame-\(product).info") }

    /// The plan's files hold the game's signature (Game.signed).
    static func holdsSignature(_ plan: Plan, _ game: Game) -> Bool {
        game.signed(by: Set(plan.files.map { ($0.path.split(separator: "/").last.map(String.init) ?? $0.path).lowercased() }))
    }

    static func plan(product: Int, os: String, game: Game, language wanted: GameLanguage = .english) async throws -> Plan {
        let builds = try json(try await fetch(buildsURL(product, os: os)))
        let items = (builds["items"] as? [[String: Any]]) ?? []
        guard let build = items.first(where: { $0["branch"] is NSNull || $0["branch"] == nil }) ?? items.first,
              let link = (build["link"] as? String).flatMap(URL.init(string:)) else { throw Problem.noBuild }
        let generation = (build["generation"] as? Int) ?? 2
        let manifest = try json(try await fetch(link))
        var all: [File] = [], timestamp = ""
        // The game's own depots (not GOG's, not another product's), each with the languages GOG names for it.
        let depots: [[String: Any]]
        if generation == 2 {
            let base = "\(manifest["baseProductId"] ?? product)"
            depots = ((manifest["depots"] as? [[String: Any]]) ?? []).filter {
                ($0["isGogDepot"] as? Bool) != true && "\($0["productId"] ?? base)" == base && $0["manifest"] is String
            }
        } else {
            guard let p = manifest["product"] as? [String: Any] else { throw Problem.notJSON }
            timestamp = "\(p["timestamp"] ?? "")"
            depots = ((p["depots"] as? [[String: Any]]) ?? []).filter { $0["manifest"] is String && ($0["gameIDs"] as? [Any])?.first != nil }
        }
        let spoken = depots.map { ($0["languages"] as? [String]) ?? [] }
        let language = Self.language(wanted, ofDepots: spoken)
        for (d, langs) in zip(depots, spoken) where speaks(langs, language) {
            guard let name = d["manifest"] as? String else { continue }
            if generation == 2 {
                all += files(fromDepot: try json(try await fetch(metaURL(name))))
            } else if let game = (d["gameIDs"] as? [Any])?.first {
                let url = URL(string: "https://gog-cdn-fastly.gog.com/content-system/v1/manifests/\(game)/\(os)/\(timestamp)/\(name)")!
                all += files(fromV1Depot: try json(try await fetch(url)))
            }
        }
        let (kept, root) = Trim.kept(all.map(\.path), for: game)
        guard let root, !kept.isEmpty else { throw Problem.noFiles }
        let keep = Set(kept)
        let files = all.filter { keep.contains($0.path) && $0.path.hasPrefix(root) }
        guard !files.isEmpty else { throw Problem.noFiles }
        return Plan(productID: product, os: os, generation: generation, timestamp: timestamp, root: root, files: files,
                    language: language, languages: languages(ofDepots: spoken))
    }

    // MARK: Fetching

    /// Where a game's files gather before they're filed.
    static let fetching = Paths.appSupport.appendingPathComponent("Fetching")
    static func folder(for game: Game) -> URL { fetching.appendingPathComponent(game.id) }

    /// The whole thing, for GOGAccount.install. `.unavailable` means try the
    /// installer; every other outcome has been ended with Installer.finish.
    @MainActor static func install(_ game: Game, from: GOGProduct, into library: Library, account: GOGAccount, language: GameLanguage = .english) async -> Outcome {
        let plan: Plan
        do { plan = try await GOGContent.plan(for: game, from: from, language: language) } catch {
            return .unavailable(error.localizedDescription)
        }
        // The build has the game, but not in the language asked for: GOG's installers may (GOGAccount's own route).
        if plan.language != language, plan.languages.isEmpty, await account.hasInstaller(game, in: language) {
            return .unavailable("the build is \(plan.language.name) only")
        }
        Installer.expect(InstallOrigin(route: .gog, language: plan.language.code), for: game.id)    // the language that is coming, said by the plan
        NSLog("GOGContent: \(game.id) from build gen\(plan.generation) (\(plan.os)) in \(plan.language.code): \(plan.files.count) files, \(plan.bytes / 1_000_000) MB, download \(plan.download / 1_000_000) MB")
        account.measured(game, bytes: plan.download)
        // Room for the files; the importer's move after is on the same volume (no copy).
        if let short = Installer.noRoom(for: plan.bytes) {
            Installer.finish(game.id, .failed(Installer.InstallError.noSpace(short.need - short.free)))
            return .failed
        }
        guard let linkData = try? await account.secureLink(GOGContent.secureLinkURL(plan.productID, generation: plan.generation, os: plan.os, timestamp: plan.timestamp)) else {
            return .unavailable(Problem.noLink.localizedDescription)
        }
        let endpoints = endpoints(from: linkData)
        guard !endpoints.isEmpty else { return .unavailable(Problem.noLink.localizedDescription) }

        let grace = Grace("gog-files")
        defer { grace.end() }
        let dir = folder(for: game)
        try? FileManager.default.removeItem(at: dir)         // always from nothing
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let total = max(plan.download, 1)
        var done: Int64 = 0
        let id = game.id
        func show(_ extra: Int64) { Installs.shared.stage[id] = .downloading(Double(done + extra) / Double(total)) }
        do {
            for file in plan.files {
                if Installs.isStopped(id) { throw CancellationError() }     // stopped before or between files
                let rel = String(file.path.dropFirst(plan.root.count))
                let target = dir.appendingPathComponent(rel)
                try await fetch(file, to: target, gameID: id, generation: plan.generation, endpoints: endpoints,
                                progress: { show($0) })
                done += file.download; show(0)
            }
        } catch {
            NSLog("GOGContent: \(game.id) stopped: \(error.localizedDescription)")
            // Whatever came down goes: the next try starts from nothing.
            try? FileManager.default.removeItem(at: dir)
            Installer.finish(id, .failed(Installer.Said("The \(game.shortTitle) download stopped and none of it was kept. Tap \"Install from GOG\" to start it again from the beginning.")))
            return .failed
        }
        Installs.shared.stage[id] = .recognising
        let (found, error) = await Installer.takeIn(dir, consume: true, into: library)
        try? FileManager.default.removeItem(at: dir)
        if let absent = Installer.absent(game.id, from: found, error: error) {
            Installer.finish(id, .failed(absent))
            return .failed
        }
        Installer.finish(id, .installed)
        return .installed
    }

    /// A generation 1 file's pieces: its bytes within main.bin, in order, none left out, none twice.
    /// 8 MiB a piece, four in flight: each piece is held whole in memory, and the bar moves once
    /// per batch. At 64 MiB, Larry 6's 508 MB RESOURCE.AUD asked for 256 MB at once: more than an
    /// Android app's heap, and the install stood at 4% for good (a player, 29 Nov 2026).
    static let pieceSize: Int64 = 8 << 20
    static func ranges(of size: Int64, at offset: Int64) -> [ClosedRange<Int64>] {
        stride(from: Int64(0), to: size, by: Int64.Stride(pieceSize)).map { (offset + $0)...(offset + min($0 + pieceSize, size) - 1) }
    }

    /// One file: its chunks (gen 2) or its byte ranges (gen 1), in order,
    /// to `<name>.part`, checked, then renamed. Four pieces in flight.
    private static func fetch(_ file: File, to target: URL, gameID: String, generation: Int, endpoints: [Endpoint],
                              progress: @escaping @MainActor (Int64) -> Void) async throws {
        let fm = FileManager.default
        try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
        let part = target.appendingPathExtension("part")
        try? fm.removeItem(at: part)
        fm.createFile(atPath: part.path, contents: nil)
        let out = try FileHandle(forWritingTo: part)
        defer { try? out.close() }
        var hasher = Insecure.MD5()

        // The pieces: (what to ask for, how to check it, its download size).
        struct Piece { let sub: String; let range: ClosedRange<Int64>?; let chunk: Chunk?; let bytes: Int64 }
        var pieces: [Piece] = []
        if generation == 2 {
            pieces = file.chunks.map { Piece(sub: galaxyPath($0.compressedMd5), range: nil, chunk: $0, bytes: $0.compressedSize) }
        } else {
            pieces = ranges(of: file.size, at: file.offset).map { Piece(sub: "main.bin", range: $0, chunk: nil, bytes: Int64($0.count)) }
        }
        var written: Int64 = 0
        var index = 0
        let lanes = 4
        while index < pieces.count {
            let batch = Array(pieces[index..<min(index + lanes, pieces.count)])
                // A batch at a time, each piece on its own lane; written in order.
            let bodies: [Data] = try await withThrowingTaskGroup(of: (Int, Data).self) { group in
                for (n, piece) in batch.enumerated() {
                    group.addTask {
                        let lane = Downloader.laneID(gameID, n + 1)   // "monkey~cs1": never filed as a game
                        let data = try await get(piece.sub, range: piece.range, lane: lane, endpoints: endpoints)
                        return (n, data)
                    }
                }
                var got = [Data](repeating: Data(), count: batch.count)
                for try await (n, d) in group { got[n] = d }
                return got
            }
            for (piece, body) in zip(batch, bodies) {
                let raw = try piece.chunk.map { try open(body, $0) } ?? body
                if piece.chunk == nil, raw.count != Int(piece.bytes) { throw Problem.badFile(file.path) }
                try out.write(contentsOf: raw)
                hasher.update(data: raw)
                written += piece.bytes
            }
            let w = written
            await progress(w)
            index += batch.count
        }
        try out.close()
        let sum = hasher.finalize().map { String(format: "%02x", $0) }.joined()
        if let want = file.md5, want.lowercased() != sum { try? fm.removeItem(at: part); throw Problem.badFile(file.path) }
        try? fm.removeItem(at: target)
        try fm.moveItem(at: part, to: target)
    }

    /// One piece through the background download session (Downloader), from
    /// the best CDN, the next on failure (a link gone stale answers 401/403);
    /// three tries all told.
    private static func get(_ sub: String, range: ClosedRange<Int64>?, lane: String, endpoints: [Endpoint]) async throws -> Data {
        var last: Error = Problem.noLink
        for attempt in 0..<max(3, endpoints.count) {
            let e = endpoints[attempt % endpoints.count]
            guard let url = e.url(appending: sub) else { continue }
            var headers: [String: String] = [:]
            if let r = range { headers["Range"] = "bytes=\(r.lowerBound)-\(r.upperBound)" }
            do {
                let file = try await Downloader.shared.download(url, gameID: lane, headers: headers) { _, _ in }
                defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
                return try Data(contentsOf: file)
            } catch { last = error }
        }
        throw last
    }
}
