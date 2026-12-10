// Android: components/ProgressLine.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// How far through a game the player is: the bar and its percentage from the first moment in
/// a tracked game (Library.percent): a game's page and the pause menu (`.bar`), and HeroCard and the slim cards
/// (`.slim`).
struct ProgressLine: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    /// `slim`: the slim cards' and HeroCard's bar, thinner (slimHeight), with its percentage.
    enum Style { case bar, slim }
    static let slimHeight: CGFloat = 5
    let style: Style

    /// Whether a game has a bar: from the first moment in a game we track, 0% included:
    /// no bar read as no tracking (15 Nov 2026).
    static func shows(_ game: Game, in library: Library) -> Bool {
        library.percent(for: game) > 0 || (Progress.tracked(game.id) && library.started(game))
    }

    var body: some View {
        let pct = library.percent(for: game)
        if Self.shows(game, in: library) {
            // The percentage beside every bar (15 Nov 2026).
            PixelHStack(alignment: .center, spacing: Space.gap) {
                PixelProgressBar(progress: library.progress(for: game), height: style == .slim ? Self.slimHeight : PixelProgressBar.standard)
                PixelText("\(pct)%", face: .small, color: theme.muted).fixedSize()
            }
        }
    }
}

/// A game with neither a walkthrough nor a room map has nothing to measure
/// progress against: said quietly.
struct UntrackedNote: View {
    @Environment(\.theme) private var theme
    let game: Game
    var body: some View {
        if !Progress.tracked(game.id) {
            PixelText("No progress tracking yet", face: .small, color: theme.dim)
        }
    }
}

/// How long you've played and when you last did, on every screen's one line each:
/// `inline`, the slim cards' "1h 2m · 13h ago" (played in amber); `sentence`, a game's
/// details, "4h 6m played · last 13h ago"; `played`, the hero's "3h 42m played" (when it was
/// last played is Playing now's heading's note), nothing until there is a time.
/// "Not started" for a game never played (Library.started). A game with saves
/// but no play record (back after Remove game) is dated by its newest save,
/// and the played time shows only once it is known (13 Nov 2026).
struct PlayStats: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    enum Form { case inline, sentence, played }
    let game: Game
    let form: Form

    var body: some View {
        let played = library.playTime(for: game)
        if form == .played {
            if played > 0 { PixelText("\(Format.duration(played)) played", face: .small, color: theme.muted) }
        } else if let when = library.lastActive(game) {
            if form == .sentence {
                PixelHStack(spacing: 0) {
                    if played > 0 {
                        PixelText(Format.duration(played), face: .small, color: theme.amber)
                        PixelText(" played · ", face: .small, color: theme.muted)
                    }
                    PixelText("last ", face: .small, color: theme.muted)
                    PixelText(Format.date(when), face: .small, color: theme.amber)
                }
            } else {
                PixelHStack(spacing: 0) {
                    if played > 0 { PixelText(Format.duration(played) + " · ", face: .small, color: theme.amber) }
                    PixelText(Format.date(when), face: .small, color: theme.muted)
                }
            }
        } else {
            PixelText("Not started", face: .small, color: theme.muted)
        }
    }
}
