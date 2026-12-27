// Android: screens/LibraryView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Library › PERFECTION (13 Nov 2026): how close your games are to
/// the best version of each: beside each game's cover its checklist
/// (QualityChecklist), the ways there as buttons under its lines. The
/// scoreboard (or once it's earned, the achievement), then To do, then The
/// best there is (the gold star in the corner), then quietly the games we
/// can't judge.
/// A helper, never a nag: no badge, no pop-up, only this tab.
struct PerfectionView: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let perfection: Perfection

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            if library.games.isEmpty {
                PixelText("Add a game and this shows whether it's the best version there is.", color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            } else if perfection.judged > 0 {
                scoreboard
            }
            if !perfection.toDo.isEmpty {
                section("To do") { ForEach(perfection.toDo) { toDo($0) } }
            }
            if !perfection.best.isEmpty {
                section(GoldStar.meaning) { ForEach(perfection.best) { best($0) } }
            }
            if !perfection.notChecked.isEmpty {
                section("Not checked") {
                    PixelText("PointyClicky can't tell which version these are, so they don't count.", face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                    ForEach(perfection.notChecked) { notChecked($0) }
                }
            }
        }
    }

    /// The score; or once it's earned, the achievement, one block, centred:
    /// YOU'VE ACHIEVED, the big gold star, PERFECTION, and the line. And the MT-32 line when Setup's pair is what's short.
    @ViewBuilder private var scoreboard: some View {
        if perfection.earned {
            // The player's score, not the page's heading: "You've achieved" above it.
            PixelVStack(alignment: .center, spacing: Space.header) {
                PixelText("YOU'VE ACHIEVED", face: .small, color: theme.muted)
                GoldStar(size: .big)
                PixelText("PERFECTION", face: .display, color: theme.gold)
                PixelText(perfection.earnedLine, color: theme.cream)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity)
            .accessibilityElement(children: .combine)
        } else {
            PixelVStack(alignment: .leading, spacing: Space.row) {
                PixelText(perfection.scoreLine, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                if perfection.mt32Short { MT32SetupLink(ask: .gold) }
            }
        }
    }

    private func section<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: title)
            PixelVStack(alignment: .leading, spacing: Space.row) { content() }
        }
    }

    /// A game short of its star: its checklist, each unticked line with its one way there.
    private func toDo(_ game: Game) -> some View {
        row(game, mark: false)
            .pad(Space.row)
            .pixelPanel(fill: theme.panel)
    }

    /// A game with its star, and its checklist, every line ticked.
    private func best(_ game: Game) -> some View {
        row(game, mark: true)
            .pad(Space.row)
            .pixelPanel(fill: theme.panel)
    }

    /// A game we can't judge: its name, quietly.
    private func notChecked(_ game: Game) -> some View {
        CoverLink(game: game) {
            PixelHStack(spacing: Space.gap) {
                PixelImage(game.smallCover).endStamp(game, small: true)
                PixelText(game.shortTitle, face: .small, color: theme.muted)
                Spacer()
            }
            .tapRow()
        }
        .buttonStyle(.plain)
    }

    /// Small cover on the left; beside it the name, the checklist under it,
    /// and the mark. The cover and the name open the game's page.
    private func row(_ game: Game, mark best: Bool) -> some View {
        // On an iPad on its side the cover and the name choose the game for the panel beside
        // (CoverLink); otherwise they open its page.
        PixelHStack(alignment: .top, spacing: Space.gap) {
            CoverLink(game: game) { PixelImage(game.smallCover).endStamp(game, small: true).pixelShadow(depth: 1).touchable() }
                .buttonStyle(.plain)
            PixelVStack(alignment: .leading, spacing: Space.row) {
                CoverLink(game: game) {
                    PixelHStack(alignment: .top, spacing: Space.gap) {
                        PixelText(game.shortTitle, face: .small, color: theme.cream).lineLimit(2)
                        Spacer()
                        if best { QualityMark(best: true) }   // the corner is the star's alone; a to-do's checklist speaks for it
                    }
                    .touchable()   // tapRow's one exception: the name opens what the box beside it opens, a touch over 44 points
                }
                .buttonStyle(.plain)
                QualityChecklist(game: game, standing: perfection.standings[game.id] ?? library.standing(of: game), compact: true)
            }
        }
    }
}
