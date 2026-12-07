// Android: components/BackdropSteps.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Behind the game's steps (BackdropSetting), Black to Glow: one control in
/// two places, Setup's While you play card and the pause menu, where the
/// change shows behind the menu as you tap (6 Dec 2026).
struct BackdropSteps: View {
    @Environment(\.theme) private var theme
    @AppStorage(BackdropSetting.key) private var glow = BackdropSetting.steps
    /// The pause menu's: the title beside the steps (PlayView centres the line).
    /// Setup's card titles it itself (WhileYouPlay).
    var titled = true

    var body: some View {
        if titled {
            PixelHStack(spacing: Space.header) {
                PixelText(Self.title, face: .small, color: theme.muted)
                steps.fixedSize()
            }
        } else {
            steps
        }
    }

    private var steps: some View {
        PixelSteps(low: Self.blackWord, high: Self.glowWord, steps: BackdropSetting.steps, level: $glow)
            .accessibilityLabel(Self.title)
    }

    // The words (through the copy editor, 6 Dec 2026).
    static let title = "Behind the game"
    static let blackWord = "Black"
    static let glowWord = "Glow"
}
