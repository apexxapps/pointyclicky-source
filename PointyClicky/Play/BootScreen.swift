// Android: play/BootScreen.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UIKit

/// The game's box, its title and a bar: the card a game starts behind (the bar
/// filling) and leaves behind (the bar emptying as it shuts down).
struct TitleCard: View {
    @Environment(\.theme) private var theme
    let game: Game
    let progress: Double
    var body: some View {
        PixelVStack(spacing: Space.panel) {
            PixelImage(game.cover, scale: 1).endStamp(game).pixelShadow(depth: 2)   // the stamp wherever the box shows (THE END)
            PixelText(game.title.uppercased(), face: .display, color: theme.cream)
                .multilineTextAlignment(.center)
            PixelProgressBar(progress: progress, color: theme.amber).pixels(width: Self.barWidth)
        }
    }

    /// The card's bar, in UI pixels.
    static let barWidth: CGFloat = 120

    /// The bar moves in ten notches, one a beat, filling as a game starts and
    /// emptying as it shuts down: one tempo for both cards.
    static let notches = 10
    static let beat = Duration.milliseconds(55)
    /// Notch by notch from `from` to `to` (counted in notches, either way), a beat before each.
    static func run(from: Int, to: Int, _ progress: (Double) -> Void) async {
        for i in stride(from: from, through: to, by: to >= from ? 1 : -1) {
            try? await Task.sleep(for: beat)
            progress(Double(i) / Double(notches))
        }
    }
}

/// "PointyClicky presents…" then the title and a loading bar, held until the game itself is on screen.
struct BootScreen: View {
    @Environment(\.theme) private var theme
    let game: Game
    let done: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var stage = 0
    @State private var progress = 0.0
    /// The logo starts upright for a phone still held portrait, then swings
    /// clockwise into landscape: the cue to turn the phone the same way. An iPhone's only, as it
    /// always was (Simon, 11 and 30 Dec 2026): it runs whenever opening play turned the screen
    /// (`Orientation.playTurned`: a phone's portrait shelf into landscape play) and the phone isn't
    /// already known to be on its side (unknown and flat count as upright: a phone often can't say).
    /// A big screen (an iPad, the opened Duo) never turns, so never swings. Decided once, as the
    /// card opens. Nil until the swing runs.
    @State private var swing: Double?
    @State private var turnWanted = DevArgs.has("-swing") || (Orientation.playTurned && !UIDevice.current.orientation.isLandscape)
    private var turnCue: Bool { turnWanted && !reduceMotion }

    var body: some View {
        ZStack {
            theme.ink.ignoresSafeArea()
            PixelVStack(spacing: Space.panel) {
                if stage == 0 {
                    PixelVStack(spacing: Space.panel) {
                        Logo()
                        PixelText("presents", color: theme.muted)
                    }
                    .rotationEffect(.degrees(swing ?? (turnCue ? -90 : 0)))
                } else {
                    TitleCard(game: game, progress: progress)
                    // The game starting up can freeze the main thread mid-fill, and the
                    // timers then all expire at once with no frame drawn. So the card
                    // only closes once the full bar is actually on screen, and holds it.
                    if progress >= 1 {
                        Color.clear.pixels(width: 0, height: 0).onAppear {
                            Task { try? await Task.sleep(for: .milliseconds(400)); done() }
                        }
                    }
                }
            }
        }
        .task {
            if turnCue {
                // Dev: `-swing` forces the swing and slows it 4× so screenshots catch it.
                let slow: Double = DevArgs.has("-swing") ? 4 : 1
                // Time to read the logo, the swing itself, then a pause to
                // settle in landscape, and a breath before the title.
                try? await Task.sleep(for: .milliseconds(1100 * slow))
                swing = -90
                withAnimation(.spring(response: 0.7 * slow, dampingFraction: 0.5)) { swing = 0 }
                try? await Task.sleep(for: .milliseconds(1700 * slow))
                try? await Task.sleep(for: .milliseconds(500))
            } else {
                swing = 0
                try? await Task.sleep(for: .milliseconds(1200))
            }
            withAnimation(.none) { stage = 1 }
            await TitleCard.run(from: 1, to: TitleCard.notches) { progress = $0 }
            // done() comes from the full bar's onAppear above, once it's been drawn.
        }
    }
}
