// Android: components/HintPassMarks.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The gold ticket: a game's Hint Pass, held (1.5.1: "something to show which hint
/// passes are bought"). The gold star's family (tools/art.py), drawn at its size, never scaled.
/// It shows in three places, one rule (Plus.holdsPass, which updates as a pass is bought,
/// restored or refunded): the hint sheet's title bar, a cover in My Games (`passTicket`) and
/// the game's page (`Yours`, still). The moment of buying one is `Yours`, sparkling.
struct GoldTicket: View {
    var body: some View {
        PixelImage("mark-ticket")
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(PassWords.yours)
    }
}

/// A cover in My Games whose game's pass is held: the gold ticket on its bottom-left corner,
/// a pixel over the edge (the bottom-right is the cover's badge, the top EXPERIMENTAL's).
struct PassTicketCorner: ViewModifier {
    @Environment(\.px) private var px
    let game: String
    func body(content: Content) -> some View {
        content.overlay(alignment: .bottomLeading) {
            if Plus.shared.holdsPass(game) { GoldTicket().offset(x: -px, y: px) }
        }
    }
}

extension View {
    /// The gold ticket on this game's cover, while its pass is held.
    func passTicket(_ game: String) -> some View { modifier(PassTicketCorner(game: game)) }
}

/// "It's yours", drawn once: the words that say so (the gold ticket before them for a pass). On
/// a purchase's moment, its offer card (OfferCard.yours), two sparkles twinkle at their corners
/// (Reduce Motion: the words alone). On the game's page (`passHeld`) it stands still, with what
/// the pass means under the words (`what`).
struct Yours: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let words: String
    let ticket: Bool
    var what: String? = nil
    var still = false

    var body: some View {
        PixelHStack(alignment: what == nil ? .center : .top, spacing: Space.gap) {
            if ticket { GoldTicket() }
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                PixelText(words.uppercased(), face: .small, color: theme.amber)
                if let what {
                    PixelText(what, face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .overlay(alignment: .topLeading) {
            if !quiet { Sparkle(delay: .zero).offset(x: -px * Space.header, y: -px * Space.header) }
        }
        .overlay(alignment: .bottomTrailing) {
            if !quiet { Sparkle(delay: Sparkle.beat * 2).offset(x: px * Space.header, y: px * Space.header) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(what.map { "\(words). \($0)" } ?? words)
    }

    private var quiet: Bool { still || reduceMotion }
}

/// A twinkle in three frames (tools/art.py, mark-sparkle-0…2): small, big, medium, big, small,
/// then a rest, a few times over, in stepped beats like the READY TO PLAY! flash.
struct Sparkle: View {
    var delay: Duration = .zero
    static let beat = Duration.milliseconds(110)
    private static let frames = [0, 1, 2, 1, 0]
    private static let twinkles = 3
    @State private var frame: Int?

    var body: some View {
        Group {
            if let frame { PixelImage("mark-sparkle-\(frame)") } else { PixelImage("mark-sparkle-0").hidden() }
        }
        .accessibilityHidden(true)
        .task {
            try? await Task.sleep(for: delay)
            for _ in 0..<Self.twinkles {
                for f in Self.frames {
                    frame = f
                    try? await Task.sleep(for: Self.beat)
                }
                frame = nil
                try? await Task.sleep(for: Self.beat * 2)
            }
        }
    }
}
