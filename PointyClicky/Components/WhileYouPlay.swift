// Android: components/WhileYouPlay.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Setup's While you play card: Behind the game (BackdropSteps) and Subtitles
/// (SubtitlesBox), each with its note. The pause menu shows the two controls
/// without the card (PlayView).
struct WhileYouPlay: View {
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: Self.cardTitle)
            PixelText(BackdropSteps.title, color: theme.cream)
            BackdropSteps(titled: false)
            PixelText(Self.backdropNote, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            SubtitlesBox(large: true)
            PixelText(Self.subtitlesNote, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // The words (through the copy editor, 6 Dec 2026).
    static let cardTitle = "While you play"
    static let backdropNote = "While you play, the space around the game glows in the scene's own colours. Set how much, from plain black to the full glow."
    static let subtitlesWord = "Subtitles"
    static let subtitlesNote = "Off hides them only in games with voices. In a game without voices, the words are the dialogue, so they stay."
}

/// Subtitles' tickbox (SubtitlesSetting): in Setup's While you play card, and
/// in the pause menu's last line, apart from Behind the game, where the game
/// has speech; `apply` tells the running game at once.
struct SubtitlesBox: View {
    @Environment(\.theme) private var theme
    @AppStorage(SubtitlesSetting.key) private var on = true
    var large = false
    var apply: (Bool) -> Void = { _ in }

    var body: some View {
        PixelHStack(spacing: Space.row) {
            PixelCheckbox(on: Binding(get: { on }, set: { on = $0; apply($0) }))
            PixelText(WhileYouPlay.subtitlesWord, face: large ? .ui : .small, color: large ? theme.cream : theme.muted)
        }
    }
}
