// Android: components/SourceDots.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// What an answer from NudgeAI had behind it, said in two dots at the right of its title bar (on the
/// Adventure Deck, which has none, at the puzzle title's end), in binary (19 Dec 2026: "nerdy", and so he always knows what he's judging): [ ][■] the least,
/// [■][ ] written live from the walkthrough, [■][■] written ahead and checked. The same three on the
/// recap and on a hint.
enum AnswerSource: Int, Equatable {
    /// A recap from the save alone (no walkthrough); a hint the walkthrough's own line, NudgeAI having failed.
    case least = 1
    /// Written live by NudgeAI, with the walkthrough to go on.
    case live = 2
    /// Written ahead and checked: a stored story, a stored ladder's rung.
    case written = 3

    /// A hint's, from the server's word for where it came from (its reply's `model`).
    init(model: String?) {
        switch model {
        case "stored": self = .written
        case "solution": self = .least
        default: self = .live
        }
    }
}

struct SourceDots: View {
    @Environment(\.px) private var px
    let source: AnswerSource
    let color: Color

    var body: some View {
        PixelHStack(spacing: Space.tight) {
            dot(on: source.rawValue & 2 != 0)
            dot(on: source.rawValue & 1 != 0)
        }
        .accessibilityHidden(true)
    }

    private func dot(on: Bool) -> some View {
        // Four pixels: an empty one's hole is two, plain at a glance beside a full one.
        let side = px * Space.tight * 2
        return Rectangle().fill(on ? color : .clear)
            .overlay(Rectangle().strokeBorder(color, lineWidth: px * Space.line))
            .frame(width: side, height: side)
    }
}
