// Android: components/LanguageChoice.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game's language on its page (docs/LANGUAGES.md): one quiet button that
/// says which it is, and the dialog behind it. Shown only where there is a
/// choice: before a GOG install when GOG has the game in more than one
/// language, and under Your version when the copy here holds more than one,
/// or GOG has another. A choice made there is that game's alone. The language
/// games come in unless one is chosen is Setup's "Game language"
/// (PreferredLanguageDialog; your GOG games' list says it per game, and opens
/// both). Names are in their own language (GameLanguage).

/// "Language: Deutsch", with a chevron: opens the choice.
struct LanguageButton: View {
    let language: GameLanguage
    let action: () -> Void
    var body: some View {
        PixelButton(LanguageWords.button(language), trailing: "chevron-right", style: .ghost, fullWidth: true, action: action)
    }
}

/// Every word the language choice says, in one place (through the copy editor, 28 Nov 2026, the preferred language's with them).
enum LanguageWords {
    static let title = "Language"
    static func button(_ l: GameLanguage) -> String { "Language: \(l.name)" }
    /// Before an install from GOG.
    static let beforeInstall = "Your pick is for this game only. It downloads from GOG in that language. NudgeAI's hints come in it too. PointyClicky's own screens stay in English."
    /// A copy that holds several.
    static let inPlace = "Your copy has all of these. From the next time you play, the game starts in the one you pick. NudgeAI's hints come in that language too. Your saves stay as they are."
    /// Above the languages GOG has as other copies, for a game already here.
    static let onGOG = "ON GOG, A SEPARATE DOWNLOAD"
    static func otherTitle(_ l: GameLanguage) -> String { "Get the \(l.name) copy?" }
    static func other(_ game: Game, from: GameLanguage, to: GameLanguage) -> String {
        "Your copy of \(game.shortTitle) is in \(from.name) only. The \(to.name) copy is a separate download from GOG. It replaces the one on your phone. Saves made with one copy may not open in the other, so your \(from.name) saves are put aside. You can bring them back from this page."
    }
    /// The other copy is in, and there were saves.
    static func savesAside(_ game: Game, from: GameLanguage, to: GameLanguage) -> String {
        "\(game.shortTitle) is now in \(to.name). Your \(from.name) saves are kept aside."
    }
    // The preferred game language: Setup's card, its choice, and your GOG games' list.
    static let preferred = "Game language"
    /// Under the setting in Setup, and in its choice when that opens from the list.
    static let preferredNote = "Games you install from GOG come in this language. Where GOG has no copy in it, the game comes in English. You can still pick another language for one game on its page. PointyClicky's own screens stay in English."
    /// Over your GOG games: the preferred language, and the way to its choice.
    static func installLanguage(_ l: GameLanguage) -> String { "Preferred: \(l.name)" }
    /// A game's line in your GOG games: the language it comes in, and when that is English
    /// only because GOG hasn't the game in the preferred one, that too.
    static func coming(_ c: GOGAccount.Coming) -> String {
        c.lacks.map { "\(c.language.name) · no \($0.name) copy" } ?? c.language.name
    }
    /// A game from GOG is in, in a language that isn't English: said, never silent.
    static func ready(_ game: Game, in l: GameLanguage) -> String { "\(game.title) is ready in \(l.name)" }
    static let notNow = "Not now"
    static let download = "Download"
    static let close = "Close"
    /// GOG's answer had no copy in the language asked for.
    static func fellBack(_ game: Game, wanted: GameLanguage, got: GameLanguage) -> String {
        "GOG has no \(wanted.name) copy of \(game.shortTitle) that PointyClicky can open, so this one is in \(got.name)."
    }
}

/// The choice: the languages the copy here holds (a tap switches, nothing is
/// downloaded, no save is touched), then any GOG has as copies of their own (a
/// tap asks first: that is a download, never a silent one, and the saves go
/// aside: Upgrades.otherLanguage). `here` is empty for a game not
/// installed, where every language is GOG's and a tap only sets which will come.
struct LanguageDialog: View {
    @Environment(\.theme) private var theme
    let game: Game
    let current: GameLanguage
    /// The languages a tap switches to with no download.
    let here: [GameLanguage]
    /// The languages GOG has as other copies (not in `here`).
    let onGOG: [GameLanguage]
    let installed: Bool
    let pick: (GameLanguage) -> Void
    /// The player said yes to another copy from GOG.
    let download: (GameLanguage) -> Void
    let close: () -> Void
    @State private var asking: GameLanguage?

    var body: some View {
        if let other = asking {
            Overlay(dismiss: close) {
                PixelDialog(title: LanguageWords.otherTitle(other), footer: AnyView(
                    PixelHStack(spacing: Space.gap) {
                        PixelButton(LanguageWords.notNow, style: .secondary, fullWidth: true, action: close)
                        PixelButton(LanguageWords.download, icon: "download", style: .primary, fullWidth: true) { download(other) }
                    })) {
                    PixelText(LanguageWords.other(game, from: current, to: other), color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        } else {
            Overlay(dismiss: close) {
                PixelDialog(title: LanguageWords.title,
                            footer: AnyView(PixelButton(LanguageWords.close, style: .secondary, fullWidth: true, action: close))) {
                    PixelVStack(alignment: .leading, spacing: Space.header) {
                        PixelVStack(spacing: Space.tight) {
                            ForEach(installed ? here : onGOG, id: \.code) { l in LanguageRow(language: l, current: current) { pick(l) } }
                        }
                        if installed, !onGOG.isEmpty {
                            PixelText(LanguageWords.onGOG, face: .small, color: theme.amber)
                            PixelVStack(spacing: Space.tight) {
                                ForEach(onGOG, id: \.code) { l in LanguageRow(language: l, current: current) { asking = l } }
                            }
                        }
                        if !installed || here.count > 1 {
                            PixelText(installed ? LanguageWords.inPlace : LanguageWords.beforeInstall, face: .small, color: theme.muted)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
            }
        }
    }
}

/// One language in a choice, by its own name: the current one ticked.
struct LanguageRow: View {
    let language: GameLanguage
    let current: GameLanguage
    let action: () -> Void
    var body: some View {
        PixelButton(language.name, icon: language == current ? "check" : nil, style: language == current ? .primary : .secondary, fullWidth: true, action: action)
    }
}

/// Setup's "Game language", and the way to its choice: the one control, in
/// Setup under its own heading and over your GOG games with the words that say what it does there.
struct PreferredLanguageButton: View {
    /// In Setup the heading names it, so the button is the language alone.
    var named = true
    let action: () -> Void
    var body: some View {
        let l = GOGAccount.shared.preferred
        PixelButton(named ? LanguageWords.installLanguage(l) : l.name, trailing: "chevron-right", style: named ? .ghost : .secondary, fullWidth: true, action: action)
    }
}

/// The choice behind it: every language in the table (GameLanguage.all), each by its own
/// name. A tap sets the preference (GOGAccount.preferred), the one place that does.
struct PreferredLanguageDialog: View {
    @Environment(\.theme) private var theme
    /// Say what the setting does (opened away from Setup, where its card already has).
    var explain = false
    let close: () -> Void

    var body: some View {
        let gog = GOGAccount.shared
        Overlay(dismiss: close) {
            PixelDialog(title: LanguageWords.preferred,
                        footer: AnyView(PixelButton(LanguageWords.close, style: .secondary, fullWidth: true, action: close))) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelVStack(spacing: Space.tight) {
                        ForEach(GameLanguage.all, id: \.code) { l in
                            LanguageRow(language: l, current: gog.preferred) { gog.preferred = l; close() }
                        }
                    }
                    if explain {
                        PixelText(LanguageWords.preferredNote, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
    }
}
