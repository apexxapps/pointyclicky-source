// Twin: LanguageChoice.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.LanguageLack
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.GOGAccount

// A game's language on its page (docs/LANGUAGES.md): one quiet button that says which it is, and
// the dialog behind it. Shown only where there is a choice: before a GOG install when GOG has the
// game in more than one language, and under Your version when the copy here holds more than one,
// or GOG has another. A choice made there is that game's alone. The language games come in unless
// one is chosen is Setup's "Game language" (PreferredLanguageDialog, from Setup). Names are in
// their own language (GameLanguage).

/** "Language: Deutsch", with a chevron: opens the choice. */
@Composable
fun LanguageButton(language: GameLanguage, action: () -> Unit) {
    PixelButton(LanguageWords.button(language), trailing = "chevron-right", style = PixelButtonStyle.Ghost, fullWidth = true, action = action)
}

/** Every word the language choice says, in one place (through the copy editor, 28 Nov 2026, the preferred language's with them; the missing language's note and Setup's new line, 26 Dec 2026). */
object LanguageWords {
    const val TITLE = "Language"
    fun button(l: GameLanguage) = "Language: ${l.name}"
    /** Before an install from GOG. */
    const val BEFORE_INSTALL = "Your pick is for this game only. It downloads from GOG in that language. NudgeAI's hints come in it too. PointyClicky's own screens stay in English."
    /** A copy that holds several. */
    const val IN_PLACE = "Your copy has all of these. From the next time you play, the game starts in the one you pick. NudgeAI's hints come in that language too. Your saves stay as they are."
    /** Above the languages GOG has as other copies, for a game already here. */
    const val ON_GOG = "ON GOG, A SEPARATE DOWNLOAD"
    fun otherTitle(l: GameLanguage) = "Get the ${l.name} copy?"
    fun other(game: Game, from: GameLanguage, to: GameLanguage) =
        "Your copy of ${game.shortTitle} is in ${from.name} only. The ${to.name} copy is a separate download from GOG. It replaces the one on your phone. Saves made with one copy may not open in the other, so your ${from.name} saves are put aside. You can bring them back from this page."
    /** The other copy is in, and there were saves. */
    fun savesAside(game: Game, from: GameLanguage, to: GameLanguage) =
        "${game.shortTitle} is now in ${to.name}. Your ${from.name} saves are kept aside."
    // The preferred game language: Setup's card, its choice, and your GOG games' list.
    const val PREFERRED = "Game language"
    /** Under the setting in Setup, and in its choice when that opens from the list. */
    const val PREFERRED_NOTE = "A game starts in this language when your copy has it. Games you install from GOG come in it too. Where GOG has no copy in it, the game comes in English. You can still pick another language for one game on its page. PointyClicky's own screens stay in English."
    /** Over your GOG games: the preferred language, and the way to its choice. */
    fun installLanguage(l: GameLanguage) = "Preferred: ${l.name}"
    /** A game's line in your GOG games: the language it comes in, and when that is English only
     *  because GOG hasn't the game in the preferred one, that too. */
    fun coming(c: GOGAccount.Coming) = c.lacks?.let { "${c.language.name} · no ${it.name} copy" } ?: c.language.name
    /** A game from GOG is in, in a language that isn't English: said, never silent. */
    fun ready(game: Game, l: GameLanguage) = "${game.title} is ready in ${l.name}"
    const val NOT_NOW = "Not now"
    const val DOWNLOAD = "Download"
    /** Under Your version, when the copy here can't be played in the preferred language
     *  (LanguageLack): the lead, then what the copy is and why there's no other. */
    fun lackLead(preferred: GameLanguage) = "Not in ${preferred.name}"
    fun lack(lack: LanguageLack, preferred: GameLanguage, copy: GameLanguage, several: Boolean): String {
        val yours = if (several) "Your copy doesn't have ${preferred.name}." else "Your copy is in ${copy.name} only."
        return when (lack) {
            LanguageLack.GogHasCopy -> "$yours GOG has a ${preferred.name} copy of the game."
            LanguageLack.NotTheVersionWePlay -> "$yours GOG lists ${preferred.name}, but the version of the game we play doesn't have it."
            LanguageLack.EnglishOnlyOnGOG -> "$yours GOG has the game in English only."
            LanguageLack.NotOnGOGInIt -> "$yours GOG doesn't have the game in ${preferred.name} either."
            LanguageLack.NotOnGOG -> "$yours The game isn't on GOG."
            LanguageLack.CopyOnly -> yours
        }
    }
    /** GOG's answer had no copy in the language asked for. */
    fun fellBack(game: Game, wanted: GameLanguage, got: GameLanguage) =
        "GOG has no ${wanted.name} copy of ${game.shortTitle} that PointyClicky can open, so this one is in ${got.name}."
}

/** Under Your version: the preferred language, and why the copy here can't be played in it
 *  (LanguageLack), the lead in amber over the reason, as the best version's note is. */
@Composable
fun LanguageLackNote(lack: LanguageLack, game: Game) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val preferred = GOGAccount.preferred
    PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
        PixelText(LanguageWords.lackLead(preferred).uppercase(), face = PixelFace.Small, color = theme.amber)
        PixelText(LanguageWords.lack(lack, preferred, library.language(game), several = library.languages(game).isNotEmpty()),
            face = PixelFace.Small, color = theme.cream)
    }
}

/** The choice: the languages the copy here holds (a tap switches, nothing is downloaded, no save
 *  is touched), then any GOG has as copies of their own (a tap asks first: that is a download,
 *  never a silent one, and the saves go aside: Upgrades.otherLanguage). `here` is empty for a game
 *  not installed, where every language is GOG's and a tap only sets which will come.
 *  `pick`: a language chosen; `download`: the player said yes to another copy from GOG. */
@Composable
fun LanguageDialog(
    game: Game, current: GameLanguage,
    /** The languages a tap switches to with no download. */
    here: List<GameLanguage>,
    /** The languages GOG has as other copies (not in `here`). */
    onGOG: List<GameLanguage>,
    installed: Boolean, pick: (GameLanguage) -> Unit, download: (GameLanguage) -> Unit, close: () -> Unit,
) {
    val theme = LocalTheme.current
    var asking by remember { mutableStateOf<GameLanguage?>(null) }
    val other = asking
    if (other != null) {
        Overlay {
            PixelDialog(LanguageWords.otherTitle(other), footer = {
                PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                    PixelButton(LanguageWords.NOT_NOW, Modifier.weight(1f), style = PixelButtonStyle.Secondary, fullWidth = true, action = close)
                    PixelButton(LanguageWords.DOWNLOAD, Modifier.weight(1f), icon = "download", style = PixelButtonStyle.Primary, fullWidth = true) { download(other) }
                }
            }) {
                PixelText(LanguageWords.other(game, current, other), color = theme.cream)
            }
        }
    } else {
        Overlay {
            PixelDialog(LanguageWords.TITLE, kind = OverlayKind.Sheet, close = close) {
                PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                    PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
                        (if (installed) here else onGOG).forEach { l -> LanguageRow(l, current) { pick(l) } }
                    }
                    if (installed && onGOG.isNotEmpty()) {
                        PixelText(LanguageWords.ON_GOG, face = PixelFace.Small, color = theme.amber)
                        PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
                            onGOG.forEach { l -> LanguageRow(l, current) { asking = l } }
                        }
                    }
                    if (!installed || here.size > 1)
                        PixelText(if (installed) LanguageWords.IN_PLACE else LanguageWords.BEFORE_INSTALL, face = PixelFace.Small, color = theme.muted)
                }
            }
        }
    }
}

/** One language in a choice, by its own name: the current one ticked. */
@Composable
fun LanguageRow(language: GameLanguage, current: GameLanguage, action: () -> Unit) {
    PixelButton(language.name, icon = if (language == current) "check" else null,
        style = if (language == current) PixelButtonStyle.Primary else PixelButtonStyle.Secondary, fullWidth = true, action = action)
}

/** Setup's "Game language", and the way to its choice: the one control, in Setup under
 *  its own heading and over your GOG games with the words that say what it does there.
 *  `named`: in Setup the heading names it, so the button is the language alone. */
@Composable
fun PreferredLanguageButton(named: Boolean = true, action: () -> Unit) {
    val l = GOGAccount.preferred
    PixelButton(if (named) LanguageWords.installLanguage(l) else l.name, trailing = "chevron-right",
        style = if (named) PixelButtonStyle.Ghost else PixelButtonStyle.Secondary, fullWidth = true, action = action)
}

/** The choice behind it: every language in the table (GameLanguage.all), each by its own name. A
 *  tap sets the preference (GOGAccount.preferred), the one place that does. `explain`: say what
 *  the setting does (opened away from Setup, where its card already has). */
@Composable
fun PreferredLanguageDialog(explain: Boolean = false, close: () -> Unit) {
    val theme = LocalTheme.current
    val gog = GOGAccount
    Overlay {
        PixelDialog(LanguageWords.PREFERRED, kind = OverlayKind.Sheet, close = close) {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
                    GameLanguage.all.forEach { l -> LanguageRow(l, gog.preferred) { gog.preferred = l; close() } }
                }
                if (explain) PixelText(LanguageWords.PREFERRED_NOTE, face = PixelFace.Small, color = theme.muted)
            }
        }
    }
}
