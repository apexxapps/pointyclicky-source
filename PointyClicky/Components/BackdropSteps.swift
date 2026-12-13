// Android: components/BackdropSteps.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Behind the game's steps (BackdropSetting), Black to Glow: one control in
/// two places, Setup's While you play card and the in-game Settings, where the
/// change shows round the running game as you tap (Simon, 6 and 13 Dec 2026).
/// Its title is its place's to draw (`title`).
struct BackdropSteps: View {
    @AppStorage(BackdropSetting.key) private var glow = BackdropSetting.steps
    /// The Adventure Deck's: stretched across, as the mixer's steps there (PixelSteps.big).
    var big = false

    var body: some View {
        PixelSteps(low: Self.blackWord, high: Self.glowWord, level: $glow, big: big)
            .accessibilityLabel(Self.title)
    }

    // The words (through the copy editor, 6 Dec 2026).
    static let title = "Behind the game"
    static let blackWord = "Black"
    static let glowWord = "Glow"
}
