// Android: components/ProgressLine.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// How far through a game the player is: the bar and "N% complete" from the
/// first moment in a tracked game (Library.percent): Home's card (`.big`), the game's
/// page, and Home's compact rows (`.bar`, the bar and its percentage).
struct ProgressLine: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    enum Style { case small, big, bar }
    var style: Style = .small

    var body: some View {
        let pct = library.percent(for: game)
        // From the first moment in a game we track, 0% included: no bar read as no tracking (15 Nov 2026).
        if pct > 0 || (Progress.tracked(game.id) && library.started(game)) {
            if style == .bar {
                // Home's compact rows: the percentage beside every bar too (15 Nov 2026).
                PixelHStack(alignment: .center, spacing: Space.gap) {
                    PixelProgressBar(progress: library.progress(for: game))
                    PixelText("\(pct)%", face: .small, color: theme.muted).fixedSize()
                }
            } else {
                PixelProgressBar(progress: library.progress(for: game)).pad(.top, style == .small ? Space.tight : 0)
                PixelText("\(pct)% complete", face: style == .big ? .ui : .small, color: style == .big ? theme.cream : theme.muted)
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

/// How long you've played and when you last did, as two small stats (a label
/// over its value) rather than a grey sentence (13 Nov 2026):
///     PLAYED      LAST PLAYED
///     3h 35m      15h ago
/// "Not started" for a game never played (Library.started). A game with saves
/// but no play record (back after Remove game) is dated by its newest save,
/// and PLAYED shows only once a play time is known (13 Nov 2026).
struct PlayStats: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game

    var body: some View {
        if let when = library.lastActive(game) {
            let played = library.playTime(for: game)
            PixelHStack(alignment: .top, spacing: Space.panel * 2) {
                if played > 0 { stat("Played", Format.duration(played)) }
                stat("Last played", Format.date(when))
            }
        } else {
            PixelText("Not started", face: .small, color: theme.muted)
        }
    }

    private func stat(_ label: String, _ value: String) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.line) {
            PixelText(label.uppercased(), face: .small, color: theme.muted)
            PixelText(value, face: .ui, color: theme.amber)
        }
    }
}
