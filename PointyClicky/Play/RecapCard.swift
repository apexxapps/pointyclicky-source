// Android: play/RecapCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// THE STORY SO FAR over the paused game (Recap): a few lines on what has happened and where you are,
/// a button back into play, and, where the game has hints, one to them (whoever has just read
/// where they are and still doesn't know what to do is who a hint is for). One NudgeAI has yet to
/// write is offered first (`ask`), so the wait is the player's choice; then Thinking while the words
/// come, as the hint screen says it, with Resume there throughout. A fixed card (the Overlay law).
struct RecapCard: View {
    @Environment(\.theme) private var theme
    let game: Game
    /// The words, or nil while NudgeAI is still writing them.
    let text: String?
    /// What the words had behind it (SourceDots), once they're here.
    var source: AnswerSource? = nil
    var width: CGFloat = Space.wideDialog
    /// Not written yet, and the player hasn't asked for it: what asks. Nil once asked, or when it was asked for by the pause menu.
    var ask: (() -> Void)? = nil
    /// To the hint screen; nil in a game without hints.
    var hint: (() -> Void)? = nil
    let play: () -> Void

    var body: some View {
        Overlay {
            PixelDialog(title: ask == nil ? RecapWords.title : RecapWords.welcome, width: width, source: text == nil ? nil : source,
                        footer: AnyView(buttons)) {
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelText(game.title.uppercased(), face: .small, color: theme.amber)
                    if let text {
                        // What has happened, then where you are now: a gap between the two.
                        PixelVStack(alignment: .leading, spacing: Space.screen) {
                            ForEach(Array(text.components(separatedBy: "\n\n").enumerated()), id: \.offset) { _, part in
                                PixelText(part, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                            }
                        }
                    } else if ask != nil {
                        PixelText(RecapWords.offer, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                    } else {
                        PixelHStack(spacing: Space.gap) {
                            PixelText(HintWords.thinking, color: theme.muted)
                            BlinkCursor()
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .accessibilityElement(children: .contain)
    }

    /// One row, the main one first. Offered: yes is it, straight after the question it answers
    /// (19 Dec 2026). While it's written that one waits, plain, where it was,
    /// so a second tap never skips the recap. Told: back to the game.
    private var buttons: some View {
        PixelHStack(spacing: Space.gap) {
            if text == nil {
                PixelButton(RecapWords.title, icon: "scroll", style: ask == nil ? .secondary : .primary, fullWidth: true) { ask?() }
                    .disabled(ask == nil)
                PixelButton(RecapWords.play, icon: "play", fullWidth: true) { play() }
            } else {
                PixelButton(RecapWords.play, icon: "play", style: .primary, fullWidth: true) { play() }
                if let hint { PixelButton(RecapWords.hint, icon: "bulb", fullWidth: true) { hint() } }
            }
        }
    }
}

/// The recap's words, one place.
enum RecapWords {
    static let title = "The story so far"
    static let welcome = "Welcome back"          // the offer's title
    static let offer = "It's been a while. Want a reminder of where you'd got to?"
    static let play = "Resume"
    static let hint = "Get a hint"
    static let notYet = "Your story has only just begun. It fills in as you play."
    static let unreachable = "We couldn't fetch your story just now. Check you're online, then try again."
}
