// Android: TheEnd.kt
import SwiftUI

/// THE END (10 Dec 2026; docs/ipad/wireframes frames 26 and 27): a completed game's
/// gold stamp across the foot of its box, wherever the box shows, the page's Completed line,
/// and the card that celebrates a finish. Completion itself is the player's record (Completion).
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
}

/// The gold THE END stamp (10 Dec 2026): one fixed pixel design, printed flat on the
/// box like an old box's sticker, in the gold star's own colours (not the button yellow): a
/// navy one-pixel outline, a gold body lit along its top and left and shaded along its bottom
/// and right, the words in the app's small face at its native shape, two small glints. Drawn
/// once by tools/art.py (mark-the-end, with the star's palette, STAR_PAL), so it is never
/// stretched or squeezed; it scales only in whole pixels with the box's own scale (`unit`).
/// On a 56-wide box it is 44 wide (79%), centred, 4 above the foot; a row's half-size box (28
/// wide) can't hold the line at one pixel, so there the same words stack (mark-the-end-small,
/// 22 wide). `twinkle`: now and then the glints flare for a moment (the celebration and the
/// card the stamp opens; never in a scrolling list), still with Reduce Motion.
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

/// The card for a finish (frame 27). `.finished`: right after play reaches the walkthrough's end flag (Completion), over the
/// shelf (RootView), the stamp landing on the box unless Reduce Motion is on, one button on to
/// the game's page. `.look`: the same card, still, opened by the stamp on the game's page,
/// a dialog titled THE END, with its ✕.
struct TheEndCard: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(Library.self) private var library
    enum Mode: Equatable { case finished(Completion.Finish), look }
    let game: Game
    let mode: Mode
    let done: () -> Void
    @State private var landed = false

    /// The box on the card: twice its size; the look's, its own.
    private var boxScale: CGFloat { mode == .look ? 1 : 2 }
    /// How far the stamp falls from, as a multiple of its size.
    private static let drop: CGFloat = 1.8

    var body: some View {
        switch mode {
        case .finished:
            ZStack {
                Palette.edgeDark.ignoresSafeArea()
                ScrollView {
                    words.frame(maxWidth: .infinity).pad(.vertical, Space.dialogMargin)
                }
                .scrollBounceBehavior(.basedOnSize)
                .safeAreaInset(edge: .bottom) {
                    PixelButton(EndWords.back, trailing: "chevron-right", style: .primary, caps: true, action: done)
                        .fixedSize()
                        .pad(.bottom, Space.dialogMargin)
                }
            }
            // The whole screen: VoiceOver stays on the card, never on the shelf under it (Twin, 10 Dec 2026).
            .accessibilityAddTraits(.isModal)
            // One stamp-down, a beat after the card is up; still with Reduce Motion.
            .onAppear {
                if still { landed = true } else { withAnimation(.easeIn(duration: 0.22).delay(0.5)) { landed = true } }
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

    private var finish: Completion.Finish? { if case .finished(let f) = mode { return f } else { return nil } }
    private var record: Completion.Record? { library.completion(of: game) }

    private var words: some View {
        let parts = game.titleParts
        let played = mode == .look ? (record?.played ?? library.playTime(for: game)) : library.playTime(for: game)
        let day = finish?.at ?? record?.first ?? .now
        let stamped = mode == .look || finish?.again == true || landed
        return PixelVStack(spacing: Space.screen) {
            PixelText(EndWords.heading, face: .small, color: theme.muted)
            PixelImage(game.cover, scale: boxScale)
                .overlay(alignment: .bottom) {
                    EndStamp(unit: boxScale, twinkle: stamped)
                        .scaleEffect(stamped ? 1 : Self.drop)
                        .opacity(stamped ? 1 : 0)
                        .padding(.bottom, EndStamp.foot(small: false) * boxScale * px)
                }
                .pixelShadow(depth: Space.tight)
            PixelVStack(spacing: Space.tight) {
                PixelText(parts.main.uppercased(), face: .display, scale: mode == .look ? 1 : 2)
                    .multilineTextAlignment(.center)
                if let sub = parts.sub { PixelText(sub, face: .small, color: theme.muted).multilineTextAlignment(.center) }
            }
            if played > 0 {
                PixelVStack(spacing: Space.tight) {
                    PixelText(Format.duration(played).uppercased(), face: .display, scale: mode == .look ? 1 : 2, color: theme.gold)
                    PixelText(EndWords.playedFinished(day), face: .small, color: theme.muted)
                }
            } else {
                PixelText(EndWords.finished(day), face: .small, color: theme.muted)
            }
            if finish?.again == true, let first = record?.first {
                PixelText(EndWords.again(first: first), face: .small, color: theme.gold).multilineTextAlignment(.center)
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
