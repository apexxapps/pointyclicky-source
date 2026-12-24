// Android: services/Addons.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import CryptoKit
import Foundation
import Observation

/// Official, free extras a game is better with, fetched by the app so every
/// copy gets them however it came in (11 Nov 2026: Blade Runner is
/// the original game with ScummVM's subtitles). The game list names them
/// (`addons` in content/details*.json): the file the game folder gets, where
/// it comes from, its SHA-256, for a zip the member inside it, and optionally
/// a short `label` for the game's checklist (Library › Perfection).
///
/// Fetched after an import and at launch for games already installed; a
/// failed fetch is tried again next launch. A file is only written once its
/// download matches the list's hash.
enum Addons {
    struct Addon: Codable, Hashable {
        let file: String          // its name in the game's folder (SUBTITLES.MIX)
        let url: URL              // the download (a zip, or the file itself)
        let sha256: String        // of the download
        var member: String?       // inside a zip: the entry to take
        var label: String?        // short, for the checklist: "English subtitles"
    }

    /// One add-on as the player sees it: every file from one download, with
    /// its short name (Broken Sword's four subtitle files are one line).
    struct Group {
        let label: String
        let files: [Addon]
    }

    /// The game's add-ons by download, each with its short name: the entry's
    /// `label`, written in the game list for every add-on (14 Nov 2026:
    /// named, never guessed from the `adds` lines); the file's name only if a
    /// list somehow lacks one.
    nonisolated static func groups(for game: Game) -> [Group] {
        var order: [URL] = [], byURL: [URL: [Addon]] = [:]
        for addon in game.addons {
            if byURL[addon.url] == nil { order.append(addon.url) }
            byURL[addon.url, default: []].append(addon)
        }
        return order.map { url in
            let files = byURL[url] ?? []
            return Group(label: files.compactMap(\.label).first ?? files.first?.file ?? "", files: files)
        }
    }

    /// Bumped when a fetch writes a file, so the checklists that read the
    /// folder (Library.standing) look again.
    @MainActor @Observable final class Watch {
        static let shared = Watch()
        var written = 0
    }

    /// Whichever of the game's add-ons its folder is missing.
    nonisolated static func missing(for game: Game) -> [Addon] {
        let names = Set(((try? FileManager.default.contentsOfDirectory(atPath: Paths.game(for: game).path)) ?? []).map { $0.lowercased() })
        return game.addons.filter { !names.contains($0.file.lowercased()) }
    }

    /// Fetches the missing add-ons of an installed game. Quiet: no toasts.
    static func fetch(for game: Game) async {
        defer { Task { @MainActor in Watch.shared.written += 1 } }
        var downloads: [URL: Data] = [:]             // several files from one zip: fetched once
        for addon in missing(for: game) {
            if downloads[addon.url] == nil,
               let (data, r) = try? await URLSession.shared.data(from: addon.url),
               (r as? HTTPURLResponse)?.statusCode == 200,
               SHA256.hash(data: data).map({ String(format: "%02x", $0) }).joined() == addon.sha256.lowercased() {
                downloads[addon.url] = data
            }
            guard let data = downloads[addon.url], let body = unpack(data, addon) else {
                AppLog.note("addons: %@ for %@ not fetched; next launch", addon.file, game.id)
                continue
            }
            let dest = Paths.game(for: game).appendingPathComponent(addon.file)
            guard FileManager.default.fileExists(atPath: Paths.game(for: game).path) else { return }
            try? body.write(to: dest, options: .atomic)
            AppLog.note("addons: %@ added to %@", addon.file, game.id)
        }
    }

    private static func unpack(_ data: Data, _ addon: Addon) -> Data? {
        guard let member = addon.member else { return data }
        guard let zip = try? ZipArchive(data: data),
              let entry = zip.entries.first(where: { $0.name.lowercased() == member.lowercased() }) else { return nil }
        return try? zip.contents(of: entry)
    }
}
