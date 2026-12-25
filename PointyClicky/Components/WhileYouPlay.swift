// Android: components/WhileYouPlay.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Setup's While you play card: the settings' rows (SettingRows) as the in-game Settings have them,
/// Music, Speech and Effects (SoundRows), Behind the game (BackdropSteps), Scanlines (ScanlinesSteps), Subtitles
/// (SubtitlesSteps) and Controls (ControlsSteps, Direct Touch | Trackpad, on the in-game Settings' Controls tab), each part with its note across both columns.
struct WhileYouPlay: View {
    @Environment(\.theme) private var theme

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: Self.cardTitle)
            // The column rule (SettingColumn): every name beside its control, or, where any row doesn't
            // fit (a big screen's Setup column), every name above.
            SettingColumn(size: .large, stackedGap: Space.header) { rows(stacked: $0) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The rows, for the arrangement SettingColumn picks.
    @ViewBuilder private func rows(stacked: Bool) -> some View {
        SoundRows(size: .large, stacked: stacked)
        note(Self.soundNote)
        SettingLine(name: SettingName(BackdropSteps.title, size: .large, stacked: stacked), stacked: stacked) { BackdropSteps() }
        note(Self.backdropNote)
        SettingLine(name: SettingName(ScanlinesSteps.title, size: .large, stacked: stacked), stacked: stacked) { ScanlinesSteps() }
        note(Self.scanlinesNote)
        SettingLine(name: SettingName(SubtitlesSteps.title, size: .large, stacked: stacked), stacked: stacked) { SubtitlesSteps() }
        note(Self.subtitlesNote)
        SettingLine(name: SettingName(ControlsSteps.title, size: .large, stacked: stacked), stacked: stacked) { ControlsSteps() }
        note(Self.controlsNote)
    }

    private func note(_ text: String) -> some View {
        PixelText(text, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
    }

    // The words (through the copy editor, 6, 13 and 14 Dec 2026).
    static let cardTitle = "While you play"
    static let soundNote = "Music, speech and effects are the same in every game. In a game, the cog's Settings change them as you listen."
    static let backdropNote = "While you play, the space around the game glows in the scene's own colours. Set how much, from plain black to the full glow."
    static let scanlinesNote = "Game draws a faint dark line along each row of the game's pixels, like an old monitor. The picture's edges darken a little too. Everywhere adds the same lines to the app, but not the dark edges. Off shows everything plain."
    static let controlsNote = [(ControlsSteps.directWord, ControlsSteps.directLine), (ControlsSteps.trackpadWord, ControlsSteps.trackpadLine)]
        .map { "\($0): \($1.prefix(1).lowercased() + $1.dropFirst())" }.joined(separator: " ")
    static let subtitlesNote = "Off hides them only while Speech is on in a game with voices. In a game without voices, the words are the dialogue, so they stay."
}
