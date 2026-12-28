// Android: services/SquashedAudio.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A copy whose speech and music were compressed with the old ScummVM Tools (.BUN/.SOU),
/// which today's ScummVM can't play: the game runs silent, with no word why (Jon's Curse of
/// Monkey Island, 24 Dec 2026). The same test ScummVM makes (engines/scumm/scumm.cpp,
/// `filesAreCompressed`), read from the files before play, so the player is told.
enum SquashedAudio {
    /// The Dig and The Curse of Monkey Island: a bundle the tools rewrote starts "LB23"
    /// (an original one "LB83"; BundleDirCache::matchFile). Full Throttle: its MONSTER.SOU
    /// replaced by a .so3, .sog or .sof (Sound::isSfxFileCompressed).
    static func found(in folder: URL, gameID: String) -> Bool {
        // The game's folder and the folders in it (a CD's RESOURCE, say), as relative paths.
        let all = (FileManager.default.subpaths(atPath: folder.path) ?? []).filter { $0.split(separator: "/").count <= 2 }
        let names = all.map { ($0, ($0 as NSString).lastPathComponent.lowercased()) }
        switch gameID {
        case "comi", "dig":
            let bundles = gameID == "comi" ? ["voxdisk1.bun", "voxdisk2.bun", "musdisk1.bun", "musdisk2.bun"] : ["digvoice.bun", "digmusic.bun"]
            return names.contains { name, lower in
                guard bundles.contains(lower), let h = FileHandle(forReadingAtPath: folder.appendingPathComponent(name).path) else { return false }
                defer { try? h.close() }
                return (try? h.read(upToCount: 4)) == Data("LB23".utf8)
            }
        case "ft":
            return names.contains { ["monster.so3", "monster.sog", "monster.sof"].contains($0.1) }
        default:
            return false
        }
    }

    /// What the player is told as the game starts (copy editor, 24 Dec 2026).
    static func words(_ game: Game) -> String {
        "An old tool squeezed the voices and music in this copy of \(game.shortTitle). We can't play them, so it's silent. A copy from GOG or the CDs has sound."
    }
}
