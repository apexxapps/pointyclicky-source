// Android: components/LanguageChoice.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game's language on its page (docs/LANGUAGES.md): one quiet button that
/// says which it is, and the dialog behind it. Shown only where there is a
/// choice: before a GOG install when GOG has the game in more than one
/// language, and under Your version when the copy here holds more than one,
/// or GOG has another. A choice made there is that game's alone. The language
/// games come in unless one is chosen is Setup's "Game language"
/// (PreferredLanguageDialog, from Setup). Names are in their own language (GameLanguage).

/// "Language: Deutsch", with a chevron: opens the choice.
struct LanguageButton: View {
    let language: GameLanguage
    let action: () -> Void
    var body: some View {
        PixelButton(LanguageWords.button(language), trailing: "chevron-right", style: .ghost, fullWidth: true, action: action)
    }
}

/// Every word the language choice says, in one place (through the copy editor, 28 Nov 2026, the preferred language's with them; the missing language's note and Setup's new line, 26 Dec 2026).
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
    static let preferredNote = "A game starts in this language when your copy has it. Games you install from GOG come in it too. Where GOG has no copy in it, the game comes in English. You can still pick another language for one game on its page. PointyClicky's own screens stay in English."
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
    /// Under Your version, when the copy here can't be played in the preferred language
    /// (LanguageLack): the lead, then what the copy is and why there's no other.
    static func lackLead(_ preferred: GameLanguage) -> String { "Not in \(preferred.name)" }
    static func lack(_ lack: LanguageLack, preferred p: GameLanguage, copy: GameLanguage, several: Bool) -> String {
        let yours = several ? "Your copy doesn't have \(p.name)." : "Your copy is in \(copy.name) only."
        switch lack {
        case .gogHasCopy: return "\(yours) GOG has a \(p.name) copy of the game."
        case .notTheVersionWePlay: return "\(yours) GOG lists \(p.name), but the version of the game we play doesn't have it."
        case .englishOnlyOnGOG: return "\(yours) GOG has the game in English only."
        case .notOnGOGInIt: return "\(yours) GOG doesn't have the game in \(p.name) either."
        case .notOnGOG: return "\(yours) The game isn't on GOG."
        case .copyOnly: return yours
        }
    }
    /// GOG's answer had no copy in the language asked for.
    static func fellBack(_ game: Game, wanted: GameLanguage, got: GameLanguage) -> String {
        "GOG has no \(wanted.name) copy of \(game.shortTitle) that PointyClicky can open, so this one is in \(got.name)."
    }
}

/// Under Your version: the preferred language, and why the copy here can't be played in it
/// (LanguageLack), the lead in amber over the reason, as the best version's note is.
struct LanguageLackNote: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let lack: LanguageLack
    let game: Game
    var body: some View {
        let preferred = GOGAccount.shared.preferred
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            PixelText(LanguageWords.lackLead(preferred).uppercased(), face: .small, color: theme.amber)
            PixelText(LanguageWords.lack(lack, preferred: preferred, copy: library.language(of: game), several: !library.languages(of: game).isEmpty),
                      face: .small, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
        }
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
            Overlay {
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
            Overlay {
                PixelDialog(title: LanguageWords.title, kind: .sheet, close: close) {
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
        Overlay {
            PixelDialog(title: LanguageWords.preferred, kind: .sheet, close: close) {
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
