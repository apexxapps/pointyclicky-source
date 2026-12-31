// Android: components/HoldAskCard.kt (not yet: docs/revamp/held.md, the next /twin)
import SwiftUI

/// The Left hold card (HoldAsk): once, as a game that plays best at Left hold opens at Right-click,
/// over the paused game. A fixed card (OverlayKind.card) with no ✕: it waits for its answer, Switch
/// to Left hold or Keep Right-click, and either is final for that game (the switch stays in its
/// Settings › Controls, HoldActionSteps).
struct HoldAskCard: View {
    @Environment(\.theme) private var theme
    let game: Game
    var width: CGFloat = Space.wideDialog
    let done: () -> Void

    var body: some View {
        Overlay {
            PixelDialog(title: Self.title, width: width, footer: AnyView(PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelButton(Self.switchButton, style: .primary, fullWidth: true) { answer(left: true) }
                PixelButton(Self.keepButton, style: .secondary, fullWidth: true) { answer(left: false) }
            })) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelText(Self.line(game), color: theme.cream).fixedSize(horizontal: false, vertical: true)
                    PixelText(Self.later, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .accessibilityElement(children: .contain)
    }

    private func answer(left: Bool) {
        HoldAsk.answer(game.id, left: left)
        done()
    }

    /// The game's line: what a hold does there at Left hold, by its controls family (the feed's `flipped`).
    static func line(_ game: Game) -> String {
        "\(game.title) plays best with \(HoldActionSteps.leftWord)" + (ControlsGuide.family(game.id).flatMap { holds[$0] }.map { ": \($0)." } ?? ".")
    }

    // The words (through the copy editor, 29 Dec 2026); the setting's names are HoldActionSteps'.
    static let title = "Try \(HoldActionSteps.leftWord)"
    static let holds = [
        "comi": "a hold opens the actions, and you slide to one",
        "throttle": "a hold opens the actions, and you slide to one",
        "myst": "a hold pulls levers and handles",
    ]
    static let later = "You can change the \(HoldActionSteps.title) any time in this game's Settings › Controls."
    static let switchButton = "Switch to \(HoldActionSteps.leftWord)"
    static let keepButton = "Keep \(HoldActionSteps.rightWord)"
}
