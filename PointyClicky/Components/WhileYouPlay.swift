// Android: components/WhileYouPlay.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Setup's While you play card: the settings' rows (SettingRows) as the in-game Settings have them,
/// Music, Speech and Effects (SoundRows), Behind the game (BackdropSteps) and Subtitles
/// (SubtitlesSteps), each part with its note across both columns.
struct WhileYouPlay: View {
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: Self.cardTitle)
            // Each name beside its control; where the card's column is too narrow for that (a big
            // screen's Setup column), the names above.
            ViewThatFits(in: .horizontal) {
                SettingRows(size: .large) { rows(stacked: false) }
                PixelVStack(alignment: .leading, spacing: Space.header) { rows(stacked: true) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The rows: SettingRows' grid, or each name over its control in the narrow column's stack.
    @ViewBuilder private func rows(stacked: Bool) -> some View {
        SoundRows(size: .large, stacked: stacked)
        note(Self.soundNote)
        SettingLine(name: SettingName(BackdropSteps.title, size: .large, stacked: stacked), stacked: stacked) { BackdropSteps() }
        note(Self.backdropNote)
        SettingLine(name: SettingName(SubtitlesSteps.title, size: .large, stacked: stacked), stacked: stacked) { SubtitlesSteps() }
        note(Self.subtitlesNote)
    }

    private func note(_ text: String) -> some View {
        PixelText(text, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
    }

    // The words (through the copy editor, 6 and 13 Dec 2026).
    static let cardTitle = "While you play"
    static let soundNote = "Music, speech and effects are the same in every game. In a game, the cog's Settings change them as you listen."
    static let backdropNote = "While you play, the space around the game glows in the scene's own colours. Set how much, from plain black to the full glow."
    static let subtitlesNote = "Off hides them only while Speech is on in a game with voices. In a game without voices, the words are the dialogue, so they stay."
}
