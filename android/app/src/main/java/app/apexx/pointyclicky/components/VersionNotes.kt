// Twin: VersionNotes.swift (GoldStar and QualityMark are in GameCard.kt)
package app.apexx.pointyclicky.components

import app.apexx.pointyclicky.app.AppWork
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.tapRow
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameEdition
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.Perfection
import app.apexx.pointyclicky.models.VersionStanding
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.services.Addons
import app.apexx.pointyclicky.services.Sfx
import app.apexx.pointyclicky.services.Upgrades
import kotlinx.coroutines.launch

/** Where a link goes on the shelf's stack ("setup", "setup:<focus>", "licences", "game:<id>"): RootView's
 *  NavigationLink twin, provided by RootView. */
val LocalOpenRoute = staticCompositionLocalOf<(String) -> Unit> { {} }

/** The best version and where to get it (Game.bestNote): the game's own note, or the advice line
 *  ("Best version: the Special Edition from GOG…") with its lead dropped for the amber label. */
@Composable
fun BestVersionNote(text: String, lead: Boolean = true) {
    val theme = LocalTheme.current
    PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
        if (lead) PixelText(BEST_LEAD.dropLast(1).uppercase(), face = PixelFace.Small, color = theme.amber)
        val body = if (text.startsWith(BEST_LEAD)) text.removePrefix(BEST_LEAD).trim().let { it.take(1).uppercase() + it.drop(1) } else text
        PixelText(body, face = PixelFace.Small, color = theme.cream)
    }
}
private const val BEST_LEAD = "Best version:"

/** The copy on this device: the star when it's the best there is, the checklist, then what it is
 *  and what it lacks against the best. */
@Composable
fun YourVersionNote(game: Game, copy: DetectedCopy, standing: VersionStanding, onWhy: (() -> Unit)? = null) {
    val theme = LocalTheme.current
    val edition = standing.edition
    PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
        // The star on a line of its own (the review, 8 Dec 2026): nothing beside it. Its WHY? rides
        // on the edition's ticked line below; with no checklist the star line opens it.
        if (standing.star) {
            WhatsBestTap(if (standing.checked) null else onWhy) {
                PixelHStack(spacing = Space.gap) {
                    GoldStar(GoldStar.Size.Regular)
                    PixelText(GoldStar.meaning, color = theme.amber)
                }
            }
        }
        if (standing.checked) QualityChecklist(game, standing, onWhy = onWhy)
        PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
            // "Yours: the Special Edition (SE/DOS/English)": our name for it, then ScummVM's own words.
            val yours = if (edition == null) "Yours: ${copy.description}"
                else "Yours: ${edition.name}" + copy.variantLabel.let { if (it.startsWith("(")) " $it" else "" }
            PixelText(yours, face = PixelFace.Small, color = theme.muted)
            if (edition != null && !edition.best) edition.lacks?.let { PixelText(it, face = PixelFace.Small, color = theme.cream) }
        }
    }
}

/** What makes this copy the best there is, a line each: the edition, MT-32 sound, each add-on;
 *  the ways there as buttons under the lines. On the game's page and under each game in
 *  Library › Perfection (`compact`). */
@Composable
fun QualityChecklist(game: Game, standing: VersionStanding, compact: Boolean = false, onWhy: (() -> Unit)? = null) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val scope = rememberCoroutineScope()
    var fetching by remember { mutableStateOf(false) }
    val face = if (compact) PixelFace.Small else PixelFace.Ui
    // The better edition on offer here, for Perfection's rows (the page has its own notice).
    val offer = if (compact && standing.edition?.best == false) Upgrades.offer(game, library)?.takeIf { !it.sameEdition } else null

    @Composable fun mark(done: Boolean) = PixelIcon(if (done) "ticked" else "box", color = if (done) theme.amber else theme.dim)

    @Composable fun line(text: String, done: Boolean) {
        PixelHStack(Modifier.clearAndSetSemantics { contentDescription = "${if (done) "Done" else "Not yet"}, $text" }, spacing = Space.gap) {
            mark(done)
            PixelText(text, face = face, color = if (done) theme.cream else theme.muted)
        }
    }

    PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
        PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
            standing.edition?.let { edition ->
                if (edition.best) {
                    WhatsBestTap(onWhy) {
                        PixelHStack(spacing = Space.gap) {
                            mark(true)
                            PixelText(edition.name, face = face, color = theme.cream)
                            if (onWhy != null) WhyTag()
                        }
                    }
                } else line(Perfection.gap(game, edition, offer), false)
            }
            if (standing.mt32Counts) line(CHECK_MT32, standing.mt32Best)
            standing.addons.forEach { line(it.label, it.present) }
        }
        if ((compact && standing.editionShort) || standing.mt32Short || standing.addonsShort) {
            PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
                if (compact && standing.editionShort) {
                    if (Installs.stage[game.id] != null) InstallBar(game)
                    else if (offer != null) {
                        PixelButton("Install the ${Perfection.plain(offer.to.name)} from ${if (offer.route == Upgrades.Offer.Route.Gog) "GOG" else "the private collection"}",
                            icon = "download", star = true, style = offer.buttonStyle, fullWidth = true, caps = true) {
                            AppWork.launch("upgrade") { Upgrades.start(offer, game, library) }
                        }
                        Upgrades.savesLine(offer, game, library)?.let { PixelText(it, face = PixelFace.Small, color = theme.muted) }
                    }
                }
                if (standing.mt32Short) {
                    MT32SetupLink(if (standing.mt32 == app.apexx.pointyclicky.services.MT32.Status.Missing) MT32Ask.Files else MT32Ask.Gold, button = true)
                    PixelText("The original Roland soundtrack, as it was composed.", face = PixelFace.Small, color = theme.muted)
                }
                if (standing.addonsShort) {
                    if (fetching) PixelText("Fetching…", face = PixelFace.Small, color = theme.muted)
                    else PixelButton(CHECK_FETCH, icon = "download", style = PixelButtonStyle.Secondary, fullWidth = true, caps = true) {
                        fetching = true
                        AppWork.launch("add-ons fetch") { Addons.fetch(game); fetching = false }
                    }
                }
            }
        }
    }
}
const val CHECK_MT32 = "MT-32 sound, CM-32L pair"
private const val CHECK_FETCH = "Fetch them"

/** What's short: no pair yet (the files), or a pair that isn't the CM-32L gold standard. */
enum class MT32Ask(val words: String) { Files("Add the MT-32 files"), Gold("Add a CM-32L pair") }

/** The way to Setup › MT-32 sound: an amber plus, the words, a chevron. A link line under the
 *  score, or a button in a card's action place. */
@Composable
fun MT32SetupLink(ask: MT32Ask, button: Boolean = false) {
    val theme = LocalTheme.current; val open = LocalOpenRoute.current
    val go = { Sfx.play(Sfx.Tap); open("setup:mt32") }
    @Composable fun row() = PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
        PixelIcon("plus", color = theme.amber)
        if (button) PixelText(ask.words.uppercase(), face = PixelFace.Small, color = theme.cream, maxLines = 1)
        else PixelText(ask.words + " in Setup", face = PixelFace.Small, color = theme.cream)
        PixelSpacer()
        PixelIcon("chevron-right", color = theme.dim)
    }
    if (button) {
        PixelKey(fill = theme.raised, shadow = theme.edgeDark, fullWidth = true, onClick = go) {
            Box(Modifier.pad(Edges.Horizontal, Space.panel).pad(Edges.Vertical, Space.row)) { row() }
        }
    } else Box(Modifier.clickable(onClick = go).tapRow().pad(Edges.Vertical, Space.line)) { row() }
}

/** What we do on top of the files you bring (`adds`), a line each: a small amber label inside Your version. */
@Composable
fun WeAddNote(lines: List<String>) {
    val theme = LocalTheme.current
    PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
        PixelText(WeAddNote.title.uppercase(), face = PixelFace.Small, color = theme.amber)
        lines.forEach { l ->
            PixelHStack(alignment = Alignment.Top, spacing = Space.gap) {
                PixelIcon("plus", color = theme.muted)
                PixelText(l, face = PixelFace.Small, color = theme.cream)
            }
        }
    }
}

object WeAddNote {
    /** The copy editor's word (8 Dec 2026), for "On top, from us". */
    const val title = "What we add"
}

/** A better copy is ready (Upgrades): the quiet panel on the page, and the one-off card on Home. */
@Composable
fun UpgradeNotice(title: String, message: String, button: String, style: PixelButtonStyle = PixelButtonStyle.Secondary,
                  /** The gold star for a better copy (QualityMark's meaning); a copy being mended wears "info". */
                  icon: String = "star",
                  dismiss: (() -> Unit)? = null, action: () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.fillMaxWidth().pixelPanel(fill = theme.panel).pad(Space.panel), alignment = Alignment.Start, spacing = Space.row) {
        PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = Space.gap) {
            PixelIcon(icon, color = theme.amber)
            PixelVStack(Modifier.weight(1f), alignment = Alignment.Start, spacing = Space.tight) {
                PixelText(title, color = theme.cream)
                PixelText(message, face = PixelFace.Small, color = theme.muted)
            }
            if (dismiss != null) CloseButton(action = dismiss)
        }
        PixelButton(button, icon = "download", style = style, fullWidth = true, action = action)
    }
}

/** An upgrade on offer, the page's and Home's alike: the button, its style and the message from the offer. */
@Composable
fun UpgradeNotice(offer: Upgrades.Offer, game: Game, title: String, dismiss: (() -> Unit)? = null, action: () -> Unit) {
    val library = LocalLibrary.current
    // A copy missing a file is mended, whoever calls: its own title and button (Upgrades.Offer.mends).
    val mends = offer.mends != null
    UpgradeNotice(if (mends) Upgrades.missingTitle(game) else title, Upgrades.message(offer, game, library),
        if (mends) "Download the whole game" else if (offer.sameEdition) "Get the newer copy" else "Get the ${offer.to.name}",
        offer.buttonStyle, if (mends) "info" else "star", dismiss, action)
}

/** A copy missing a file with no route of ours to bring it whole: Add it again (the page's picker;
 *  iOS's UpgradeNotice.missing). */
@Composable
fun MissingPartNotice(game: Game, part: String, action: () -> Unit) =
    UpgradeNotice(Upgrades.missingTitle(game), Upgrades.addAgainWords(game, part), "Add it again", PixelButtonStyle.Secondary, "info", action = action)

/** An upgrade's button wears its download's style: green from the private collection, raised from GOG. */
val Upgrades.Offer.buttonStyle: PixelButtonStyle
    get() = if (route == Upgrades.Offer.Route.PrivateCollection) PixelButtonStyle.Download else PixelButtonStyle.Secondary

/** Why it's the best, for this game: the game's own note, opened by WHY? on the best-version line. */
@Composable
fun WhatMakesItBest(game: Game, close: () -> Unit) {
    val theme = LocalTheme.current
    Overlay {
        PixelDialog("Why it's the best", kind = OverlayKind.Sheet, close = close) {
            game.why?.let { PixelText(it, color = theme.cream) }
        }
    }
}
const val WHY_QUESTION = "Why is it the best?"

/** A best-version line you can tap to read why it's the best; just the line when there's nothing to open. */
@Composable
fun WhatsBestTap(action: (() -> Unit)?, content: @Composable () -> Unit) {
    if (action == null) { content(); return }
    Box(Modifier.clickable { Sfx.play(Sfx.Tap); action() }.semantics { onClick(WHY_QUESTION) { action(); true } }) { content() }
}

/** The small WHY? tag on a best-version line whose game has its own note. */
@Composable
fun WhyTag(text: String = "Why?") {
    val theme = LocalTheme.current
    PixelBadge(text, Modifier.clearAndSetSemantics {}, color = theme.raised, ink = theme.amber)
}

