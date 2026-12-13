// Android: components/MenuSounds.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Setup's Sounds card: Menu sounds (Sfx.key) on or off, with its note. Two
/// players found the clicks too loud and no way to turn them off (12 Dec 2026).
/// A game's own sound never goes through Sfx, so it stays.
struct MenuSounds: View {
    @Environment(\.theme) private var theme
    @AppStorage(Sfx.key) private var on = true

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: Self.cardTitle)
            PixelHStack(spacing: Space.row) {
                PixelCheckbox(on: $on)
                PixelText(Self.word, color: theme.cream)
            }
            PixelText(Self.note, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // The words (through the copy editor, 12 Dec 2026).
    static let cardTitle = "Sounds"
    static let word = "Menu sounds"
    static let note = "Off silences only the app's clicks and blips. A game's own sound, music and voices stay as they are."
}
