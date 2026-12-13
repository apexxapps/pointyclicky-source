// Android: app/DevArgs.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// Launch options for development (`-play monkey2`, `-server …`).
/// Empty in release builds, so a store copy can't be steered by them.
enum DevArgs {
    static var all: [String] {
        #if DEBUG
        // `-shot <name>` stands for the flags its screen needs (Shot).
        ProcessInfo.processInfo.arguments + (Shot.name.map(Shot.flags) ?? [])
        #else
        []
        #endif
    }

    /// Silent dev launches (12 Dec 2026: the rigs and agents playing games at 4-8x filled
    /// the Mac with thuds and bubbling): ScummVM's `mute` for the session, its mixer muted, no
    /// menu sounds. The Simulator is silent unless `-sound`; a phone only with `-mute`. Never a store copy.
    static var muted: Bool {
        #if DEBUG && targetEnvironment(simulator)
        !has("-sound")
        #else
        has("-mute")
        #endif
    }

    /// `-flag` is on the command line.
    static func has(_ flag: String) -> Bool { all.contains(flag) }

    /// The word after `-flag`: `value("-play")` is "monkey2" for `-play monkey2`.
    static func value(_ flag: String) -> String? {
        let args = all
        guard let i = args.firstIndex(of: flag), i + 1 < args.count else { return nil }
        return args[i + 1]
    }

    /// Files after `-flag`, as "a|b": a full path as it is, a bare name a file in the
    /// app's Documents (a phone has no Mac paths). `-local-book`, `-mt32-add`.
    static func paths(_ flag: String) -> [URL] {
        (value(flag) ?? "").split(separator: "|").map { p in
            p.hasPrefix("/") ? URL(fileURLWithPath: String(p)) : Paths.documents.appendingPathComponent(String(p))
        }
    }

    /// A catalogue's dev openers (Add's and Library's): `-choose <game>` shows that game in the
    /// details beside it, `-scroll-to <game>` opens it with that box at the top. Nothing set twice.
    static func catalogue(chosen: inout String?, top: inout String?) {
        if let id = value("-choose"), chosen == nil { chosen = id }
        if let id = value("-scroll-to"), top == nil { top = id }
    }

    /// Points after `-flag`, as "x,y;x,y" (the sign-off's start clicks, in game pixels).
    static func points(_ flag: String) -> [CGPoint] {
        (value(flag) ?? "").split(separator: ";").compactMap { pair in
            let n = pair.split(separator: ",").compactMap { Double($0) }
            return n.count == 2 ? CGPoint(x: n[0], y: n[1]) : nil
        }
    }
}
