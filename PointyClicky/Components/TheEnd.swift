// Android: components/TheEnd.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// THE END (10 Dec 2026; docs/ipad/wireframes frames 26 and 27): a completed game's
/// gold stamp across the foot of its box, wherever the box shows, the page's Completed line,
/// the reveal that greets a finish and the card the stamp opens. Completion itself is the player's record (Completion).
enum EndWords {
    static let stamp = "THE END"
    static let heading = "ADVENTURE COMPLETED"
    static let playAgain = "Play again"
    static let back = "Back to your collection"
    static func completed(_ d: Date) -> String { "Completed · \(Format.day(d))" }
    static func playedFinished(_ d: Date) -> String { "played · finished \(Format.day(d))" }
    static func finished(_ d: Date) -> String { "Finished \(Format.day(d))" }
    static func again(first d: Date) -> String { "Finished again · first finished \(Format.day(d))" }
    /// A box's spoken label gets this after the game's name.
    static let spoken = ", completed"
    static func stampLabel(_ d: Date) -> String { "The end. Completed \(Format.day(d))." }
    static let stampHint = "Opens the completion card."
    /// Library's THE END tab (TrophyCabinet).
    /// Just its word, no score (15 Dec 2026: "the out of is irrelevant, this stuff stays with
    /// you no matter what is in your library").
    static let tab = "The end"
    /// The trophies by metal (TrophyCase, TrophyMoment; 18 Dec 2026; the copy editor's, 18 Dec 2026):
    /// a trophy's name, and the line under it: the one held, one passed, one still to come.
    static func trophyName(_ tier: Trophy.Tier) -> String { "\(tier.metal.uppercased()) TROPHY" }
    static func held(_ n: Int, next: Trophy.Tier?) -> String {
        next.map { "\(n) finished · \($0.from - n) more for \($0.metal)" } ?? "\(n) finished · the whole set"
    }
    static func earned(_ tier: Trophy.Tier) -> String { "Earned at \(tier.from)" }
    static func toCome(_ tier: Trophy.Tier) -> String { "Finish \(tier.from) adventures to win it" }
    /// The case with nothing finished yet, the card under it (the game closest to its ending, or a free
    /// classic to start) and its one empty frame.
    static let firstTrophy = "YOUR FIRST TROPHY"
    static let firstLine = "Every adventure deserves an ending"
    static let closest = "CLOSEST TO THE END"
    static let startHere = "START HERE"
    static let freeWith = "Free with PointyClicky"
    static let oneEndingAway = "Your first trophy is one ending away"
    static let firstEnding = "Your first ending"
    /// A new trophy's moment (TrophyMoment): its line, by its milestone, and what VoiceOver says.
    static func won(_ tier: Trophy.Tier) -> String {
        switch tier.from {
        case 1: "Your first adventure, finished"
        case 5: "Five adventures finished"
        case 10: "Ten adventures finished"
        case 25: "Twenty-five adventures finished"
        case 50: "Fifty adventures, the whole set"
        default: "\(tier.from) adventures finished"
        }
    }
    static func newTrophy(_ tier: Trophy.Tier) -> String { "New trophy: \(tier.metal.capitalized). \(won(tier))" }
    /// The reveal's way on, beside Share (TheEndCard), and a frame's record's (FilmRecord).
    static let seeCollection = "See your collection"
    static let gamePage = "Game page"
    /// The frame with no still yet (FilmFrame), and sharing a frame (FilmRecord, ShareCard).
    static let awaitingFrame = "Frame on its way"
    static let share = "Share"
    static func shareMessage(_ title: String) -> String { "I finished \(title). This is its ending, from my PointyClicky collection. \(site)" }
    static let site = AppLinks.host
    static let finishedLabel = "Finished"
    static let playedLabel = "Played"
    /// A frame of film (the cabinet's and the reveal's), as VoiceOver says it.
    static func frameLabel(_ game: Game, _ d: Date) -> String { "\(game.title). Completed \(Format.day(d))." }
}

/// The gold THE END stamp (10 Dec 2026): one fixed pixel design, printed flat on the
/// box like an old box's sticker, in the gold star's own colours (not the button yellow): a
/// navy one-pixel outline, a gold body lit along its top and left and shaded along its bottom
/// and right, the words in the app's small face at its native shape, two small glints. Drawn
/// once by tools/art.py (mark-the-end, with the star's palette, STAR_PAL), so it is never
/// stretched or squeezed; it scales only in whole pixels with the box's own scale (`unit`).
/// On a 56-wide box it is 44 wide (79%), centred, 4 above the foot; a row's half-size box (28
/// wide) can't hold the line at one pixel, so there the same words stack (mark-the-end-small,
/// 22 wide). `twinkle`: now and then the glints flare for a moment (the card the
/// page's stamp opens; never in a scrolling list), still with Reduce Motion.
struct EndStamp: View {
    @Environment(\.accessibilityReduceMotion) private var still
    var small = false
    var unit: CGFloat = 1
    var twinkle = false
    @State private var flared = false

    /// From the box's foot to the stamp's, in stamp pixels.
    static func foot(small: Bool) -> CGFloat { small ? 2 : 4 }
    /// How long between twinkles, and how long one lasts.
    private static let every: Duration = .seconds(7)
    private static let flash: Duration = .milliseconds(140)

    var body: some View {
        PixelImage("mark-the-end" + (small ? "-small" : "") + (flared ? "-twinkle" : ""), scale: unit)
            .accessibilityHidden(true)
            .task(id: twinkle && !still) {
                guard twinkle, !still else { return }
                while !Task.isCancelled {
                    try? await Task.sleep(for: Self.every)
                    flared = true
                    try? await Task.sleep(for: Self.flash)
                    flared = false
                }
            }
    }
}

/// Puts the stamp on a completed game's box (the one way every screen does it).
private struct EndStampOnBox: ViewModifier {
    @Environment(\.px) private var px
    @Environment(Library.self) private var library
    let game: Game
    let small: Bool
    let unit: CGFloat

    func body(content: Content) -> some View {
        content.overlay(alignment: .bottom) {
            if library.isCompleted(game) {
                EndStamp(small: small, unit: unit).padding(.bottom, EndStamp.foot(small: small) * unit * px)
            }
        }
    }
}

extension View {
    /// THE END on this box once the game is completed. `small`: a row's half-size box (28×39);
    /// `scale`: the box's own scale (UI pixels per image pixel), so the stamp's too.
    func endStamp(_ game: Game, small: Bool = false, scale: CGFloat = 1) -> some View {
        modifier(EndStampOnBox(game: game, small: small, unit: scale))
    }
}

/// The page's line over the progress bar: ★ Completed · the first date.
struct CompletedLine: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    var body: some View {
        if let first = library.completedOn(game) {
            PixelHStack(alignment: .center, spacing: Space.gap) {
                PixelImage("mark-star-small")
                PixelText(EndWords.completed(first), face: .small, color: theme.gold)
            }
            .accessibilityElement(children: .combine)
        }
    }
}

/// THE END's two moments. `.finished`: right after play reaches the walkthrough's end flag
/// (Completion), over the shelf (RootView), the reveal: the ending's frame developing on the dark,
/// then Share and the way to the collection (Library › THE END), by a new trophy's moment
/// (TrophyMoment) when the finish crossed a milestone. `.look`: the card the stamp on the
/// game's page opens (frame 27), a dialog titled THE END with its ✕: the box, the time it took, the
/// day first finished.
struct TheEndCard: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(Library.self) private var library
    enum Mode: Equatable { case finished(Completion.Finish), look }
    let game: Game
    let mode: Mode
    let done: () -> Void
    /// The reveal's develop (0 dark, 1 as it is), its shimmer's place, and its button shown.
    @State private var develop = 0.0
    @State private var shimmer: CGFloat?
    @State private var ready = false
    /// The trophy this finish won, its moment showing (TrophyMoment).
    @State private var trophy: Trophy.Tier?

    var body: some View {
        switch mode {
        case .finished(let f):
            // A finish that won a trophy: its own moment after the reveal, then the collection (TrophyMoment).
            if let trophy {
                TrophyMoment(tier: trophy, done: done).transition(.opacity)
            } else {
                reveal(f)
            }
        case .look:
            // A box you opened: its title bar says THE END and carries the ✕; the card's own words inside.
            Overlay {
                PixelDialog(title: EndWords.stamp, close: done) {
                    words.frame(maxWidth: .infinity)
                }
            }
        }
    }

    /// THE END's reveal (15 Dec 2026): the ending's frame develops out of the dark, a
    /// gold shimmer crosses it once with a chime, then Share and See your collection. Only here, on a finish.
    private func reveal(_ f: Completion.Finish) -> some View {
        ZStack {
            Palette.edgeDark.ignoresSafeArea()
            GeometryReader { box in ScrollView {
                PixelVStack(spacing: Space.screen) {
                    PixelText(EndWords.stamp, face: .display, scale: 2, color: theme.gold)
                    FilmFrame(game: game, scale: FilmFrame.large, develop: develop, shimmer: shimmer)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(EndWords.frameLabel(game, f.at))
                    if f.again, let first = record?.first {
                        PixelText(EndWords.again(first: first), face: .small, color: theme.gold)
                            .multilineTextAlignment(.center)
                    }
                    // Under the frame (Simon's reviewer, 16 Dec 2026): Share, the moment it's most worth
                    // sharing, and the way to the collection. Nothing to claim (16 Dec 2026: "don't
                    // they simply earn it?"): the finish was kept the moment the game ended.
                    // Side by side where they fit inside the screen's margin; else one above the other
                    // (the closed Duo's narrow cover: proof, 16 Dec 2026). Never near an edge.
                    ViewThatFits(in: .horizontal) {
                        PixelHStack(spacing: Space.gap) { revealButtons(f) }.fixedSize()
                        PixelVStack(alignment: .center, spacing: Space.gap) { revealButtons(f) }.fixedSize()
                    }
                    .pad(.horizontal, Space.screen)
                    .opacity(ready ? 1 : 0)
                    .allowsHitTesting(ready)
                }
                .frame(maxWidth: .infinity)
                .pad(.vertical, Space.dialogMargin)
                // In the middle of the screen when it fits, as a card's moment should be.
                .frame(minHeight: box.size.height)
            }
            .scrollBounceBehavior(.basedOnSize) }
        }
        // The whole screen: VoiceOver stays on the card, never on the shelf under it (Twin, 10 Dec 2026).
        .accessibilityAddTraits(.isModal)
        .task { await reveal() }
    }

    /// The reveal's two buttons: Share, and the way to the collection.
    @ViewBuilder private func revealButtons(_ f: Completion.Finish) -> some View {
        ShareFrameButton(game: game)
        PixelButton(f.again ? EndWords.back : EndWords.seeCollection, trailing: "chevron-right", style: .primary, caps: true) {
            // A milestone crossed since the finish began (1, 5, 10, 25, 50; the highest if two): the new
            // trophy's moment before the collection. A replay crosses none, unless a finish found in hindsight came with it.
            if let won = Trophy.won(from: f.before, to: library.finishedGames.count) {
                withAnimation(.easeInOut(duration: 0.4)) { trophy = won }
            } else {
                done()
            }
        }
    }

    /// The reveal: dark, developing (about a second), the shimmer and its chime, then the button.
    /// With Reduce Motion the frame is simply there, with its chime and its button.
    private func reveal() async {
        guard !still else { develop = 1; ready = true; Sfx.play(.chime); return }
        try? await Task.sleep(for: .milliseconds(500))
        withAnimation(.easeOut(duration: 1.2)) { develop = 1 }
        try? await Task.sleep(for: .milliseconds(1300))
        shimmer = 0
        Sfx.play(.chime)
        withAnimation(.linear(duration: 0.6)) { shimmer = 1 }
        try? await Task.sleep(for: .milliseconds(650))
        shimmer = nil
        withAnimation(.easeOut(duration: 0.3)) { ready = true }
    }

    private var record: Completion.Record? { library.completion(of: game) }

    /// The look's card: the box at its own size with its stamp twinkling, the name, the time it
    /// took and the day first finished.
    private var words: some View {
        let parts = game.titleParts
        let played = library.playedToFinish(game)
        let day = record?.first ?? .now
        return PixelVStack(spacing: Space.screen) {
            PixelText(EndWords.heading, face: .small, color: theme.muted)
            PixelImage(game.cover)
                .overlay(alignment: .bottom) {
                    EndStamp(twinkle: true).padding(.bottom, EndStamp.foot(small: false) * px)
                }
                .pixelShadow(depth: Space.tight)
            PixelVStack(spacing: Space.tight) {
                PixelText(parts.main.uppercased(), face: .display)
                    .multilineTextAlignment(.center)
                if let sub = parts.sub { PixelText(sub, face: .small, color: theme.muted).multilineTextAlignment(.center) }
            }
            if played > 0 {
                PixelVStack(spacing: Space.tight) {
                    PixelText(Format.duration(played).uppercased(), face: .display, color: theme.gold)
                    PixelText(EndWords.playedFinished(day), face: .small, color: theme.muted)
                }
            } else {
                PixelText(EndWords.finished(day), face: .small, color: theme.muted)
            }
        }
        .pad(.horizontal, Space.screen)
        .accessibilityElement(children: .combine)
    }
}

/// Start again's confirm: the game from the top, every save kept, where you are kept as a
/// moment (Library.startNewGame). The page's Start a new game, every Play again and Rewind's
/// very beginning (the page's and play's) ask it.
struct StartAgainDialog: View {
    @Environment(Library.self) private var library
    let game: Game
    /// The dialog goes (Not now, or before the deed).
    let close: () -> Void
    /// The game from the top: the deed is the dialog's own (Library.startNewGame, then play), one home for it.
    let play: (Game, Int?) -> Void
    var body: some View {
        ConfirmDialog(title: "Start again?",
                      message: library.savesInOwnMenu(game)
                        ? "\(game.shortTitle) starts from the top. Every save you have is kept, in the game's own menu."
                        : "\(game.shortTitle) starts from the top. Every save you have is kept, and where you are now stays here as a kept moment to come back to.",
                      keep: "Not now", deed: "Start again", icon: "play",
                      cancel: close, confirm: { close(); library.startNewGame(game); play(game, nil) })
    }
}
