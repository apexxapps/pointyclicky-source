// Android: app/Shot.kt (android/app/src/main/java/app/apexx/pointyclicky/)
#if DEBUG
import Foundation
import CoreGraphics

/// `-shot <name>` (debug builds only): the App Store screenshot rig's way in
/// (tools/appstore/shoot.py). Each shot stands for the launch flags today's
/// recipe used (DevArgs adds them, so the screens open through the same code
/// as `-tab add -gog-fake …`), and once its screen has settled (data loaded,
/// sizes in, sheet animated, game frame drawn) the app writes
/// Documents/shot-ready for the rig to take the picture. The state each shot
/// shows (saves, journals, the hint words) comes from the rig's fixture,
/// put in place before launch; nothing here asks a server for it.
///
///   home     Home: a game playing, others in play
///   bridge   Monkey Island 2's opening: a new game, the intro skipped to the
///            first frame you play (Guybrush on the bridge out of Woodtick),
///            the game's cursor in the sky
///   wall     Add: the Hall of Fame wall
///   gog      Add › Games › Your GOG: the games a GOG account owns that we play
///   upgrade  Home: the better-copy notice over the card
///   nudge    Day of the Tentacle from its newest save, the hint sheet open
///            on the journal's kept nudge and hint
///   free     Home on a first launch: the free games, from the top
///   perfection, perfection-todo  Library › PERFECTION, earned and short of it
///   library  Library with a game chosen: on a big screen on its side, its page
///            in the panel beside the shelf (the iPad set)
///   play     A game from its newest save, nothing open (the rig names it:
///            `-play <id> -resume`): on a big screen the framed game, or upright
///            the Adventure Deck under it
///   rewind   Monkey Island 2's Rewind page from Library (its moments, the timeline)
///   theend   Library (the store set's THE END shot, from 1.7.0, adds `-the-end`: the
///            film cabinet; the rig's `-choose <game>`: a finished game's page beside, on a big screen)
enum Shot {
    /// The launch flags each shot stands for.
    nonisolated static func flags(_ shot: String) -> [String] {
        switch shot {
        case "wall": ["-tab", "add"]
        case "gog": ["-tab", "add", "-all-games", "-filter", "gog", "-gog-fake"]
        case "upgrade": ["-gog-fake", "-home-upgrades"]
        // A new game (the difficulty screen's Monkey Island 2 picked, as the sign-off does): its opening.
        case "bridge": ["-play", "monkey2", "-clicks-after", "14", "-clicks", "60,60"]
        case "nudge": ["-play", "tentacle", "-resume"]
        // Library › PERFECTION: earned (Monkey Island, Sam & Max, The Dig), and a to-do (Atlantis short of MT-32).
        case "perfection", "perfection-todo": ["-tab", "library", "-perfection"]
        // The big screens' sets (tools/appstore/shoot.py --device): the scenes' games.
        case "library": ["-tab", "library", "-choose", "samnmax"]
        case "rewind": ["-tab", "library", "-game", "monkey2", "-rewind-page"]
        case "theend": ["-tab", "library"]
        case "free": []                  // from the top: the foot left a cut-off card under the status bar
        default: []                      // home, play: the app as it opens (play: the rig's -play)
        }
    }

    /// The shot this launch is for, if any (read once: BlinkCursor asks on every draw).
    nonisolated static let name: String? = {
        let args = ProcessInfo.processInfo.arguments
        guard let i = args.firstIndex(of: "-shot"), i + 1 < args.count else { return nil }
        return args[i + 1]
    }()

    /// A shot taken in a game (PlayView+Shot): bridge, nudge and play.
    nonisolated static var inGame: Bool { name == "bridge" || name == "nudge" || name == "play" }

    /// Where a game's cursor rests in the bridge shot: the night sky by the lantern (game pixels).
    static let skyPoint = CGPoint(x: 112, y: 30)
    /// Monkey Island 2's first room you play in: the bridge out of Woodtick.
    static let bridgeRoom = 7
    /// How long a game is left after its save has loaded, so the backdrop's crossfade (AmbientBackdrop) is done.
    static let gameSettle: Duration = .seconds(8)

    /// What the screens report as they get there.
    enum Mark: String { case launched, server, upgrade, welcome, hints, cursor, game, notice }

    @MainActor private static var reached: Set<Mark> = []
    @MainActor private static var written = false

    /// A screen got there; the shot is ready once everything it needs has.
    @MainActor static func reach(_ mark: Mark) {
        guard let name, !written, reached.insert(mark).inserted else { return }
        AppLog.note("shot: %@ reached %@", name, mark.rawValue)
        let needs = needs(name)
        guard needs.isSubset(of: reached) else { return }
        written = true
        Task {
            try? await Task.sleep(for: settle(name))       // sheets animated in, images drawn
            let url = Paths.documents.appendingPathComponent("shot-ready")
            try? Data(name.utf8).write(to: url)
            AppLog.note("shot: %@ ready (%@)", name, url.path)
        }
    }

    private static func needs(_ shot: String) -> Set<Mark> {
        switch shot {
        case "home", "wall", "perfection", "perfection-todo", "library", "rewind", "theend": [.launched, .server]
        case "gog": [.launched]
        case "upgrade": [.launched, .server, .upgrade]
        case "free": [.launched, .welcome]
        case "nudge": [.hints]
        case "bridge": [.cursor]
        case "play": [.game]
        default: [.launched]
        }
    }

    private static func settle(_ shot: String) -> Duration {
        switch shot {
        case "bridge": .seconds(1)
        default: .seconds(2)
        }
    }
}
#endif
