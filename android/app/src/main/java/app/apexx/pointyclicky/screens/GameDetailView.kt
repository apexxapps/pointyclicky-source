// Twin: GameDetailView.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.components.CompletedLine
import app.apexx.pointyclicky.components.OverlayKind
import app.apexx.pointyclicky.components.StartAgainDialog
import app.apexx.pointyclicky.components.TheEndCard
import app.apexx.pointyclicky.components.TheEndMode
import app.apexx.pointyclicky.components.ProgressStyle

import app.apexx.pointyclicky.components.LocalOpenRoute

import app.apexx.pointyclicky.components.RewindWords

import app.apexx.pointyclicky.components.DetailsHeader

import app.apexx.pointyclicky.app.AppWork
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.BestVersionNote
import app.apexx.pointyclicky.components.ConfirmDialog
import app.apexx.pointyclicky.components.ContinueButton
import app.apexx.pointyclicky.components.ExperimentalBadge
import app.apexx.pointyclicky.components.PassTicketCorner
import app.apexx.pointyclicky.components.Yours
import app.apexx.pointyclicky.components.InstallBar
import app.apexx.pointyclicky.components.LanguageButton
import app.apexx.pointyclicky.components.LanguageLackNote
import app.apexx.pointyclicky.models.LanguageLack
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.components.LanguageDialog
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.Manual
import app.apexx.pointyclicky.components.ManualReader
import app.apexx.pointyclicky.components.ManualWords
import app.apexx.pointyclicky.services.Manuals
import app.apexx.pointyclicky.components.PixelBadge
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.PlayStats
import app.apexx.pointyclicky.components.PlayStatsForm
import app.apexx.pointyclicky.components.ProgressLine
import app.apexx.pointyclicky.components.ReadyToPlay
import app.apexx.pointyclicky.components.SaveCard
import app.apexx.pointyclicky.components.SectionHeader
import app.apexx.pointyclicky.components.SizeLine
import app.apexx.pointyclicky.components.SizeWords
import app.apexx.pointyclicky.components.UntrackedNote
import app.apexx.pointyclicky.components.UpgradeNotice
import app.apexx.pointyclicky.components.MissingPartNotice
import app.apexx.pointyclicky.components.WeAddNote
import app.apexx.pointyclicky.components.WhatMakesItBest
import app.apexx.pointyclicky.components.YourVersionNote
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelGap
import app.apexx.pointyclicky.design.PixelFlowRow
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelRule
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.models.Edition
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.GameSource
import app.apexx.pointyclicky.models.InstallOrigin
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.Toast
import app.apexx.pointyclicky.models.standing
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.OldSaves
import app.apexx.pointyclicky.services.StorePrices
import app.apexx.pointyclicky.services.Upgrades
import app.apexx.pointyclicky.services.downloadBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The one dialog open over the page, if any: two can never be open at once. */
private enum class Dialog { Remove, Reset, StartAgain, BringBack, Readme, GogGuide, WhyBest, Language, TheEnd }

/** Where the player is with this game: not here (how to get it), here and not started, in play. */
private enum class Phase { NotHere, Here, InPlay }

/** One game: what it is, what to do next, and your saves. */
@Composable
fun GameDetailView(game: Game, play: (Game, Int?) -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    /** The "Ready to play!" moment, shown once as an install lands while the page is open. */
    var ready by remember { mutableStateOf(false) }

    val phase = if (!library.isOnDevice(game)) Phase.NotHere else if (library.started(game)) Phase.InPlay else Phase.Here
    val onDevice = phase != Phase.NotHere
    val comingIn = Installs.stage[game.id] != null
    // "I have the files": the picker (Twin's mapping: SAF, read through the ContentResolver).
    // Several at once, for the files that only work together: a cue sheet and its .bin, a setup .exe and its parts.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) AppWork.launch("import") { Installer.importPicked(uris, library) }
    }
    val addFiles = { picker.launch(Installer.importTypes) }

    LaunchedEffect(game.id) {
        library.refreshSaves(game)      // a save copied in shows up here, unplayed
        StorePrices.refresh(game)
        if (GOGAccount.owns(game)) GOGAccount.pick(game)     // can it come straight from GOG?
    }
    // The languages GOG has for a copy that came from there (the language button, under Your
    // version): asked once the account is known to own it, which may be after the page opens.
    val askGOG = library.isOnDevice(game) && library.origin(game)?.route == InstallOrigin.Route.Gog && GOGAccount.canInstall(game)
    LaunchedEffect(game.id, askGOG) { if (askGOG) GOGAccount.measure(game) }
    // The copy here can't be played in the preferred language: GOG's public answers say why (LanguageLack).
    val lackAsks = lackAsks(game, library)
    LaunchedEffect(game.id, lackAsks) {
        if (lackAsks) kotlinx.coroutines.coroutineScope { launch { GOGAccount.measure(game) }; launch { GOGAccount.list(game) } }
    }
    // An install landed while the page was open, by any route: the moment.
    LaunchedEffect(game.id) {
        var was = library.isOnDevice(game)
        snapshotFlow { library.isOnDevice(game) }.collect { now ->
            if (!was && now) {
                ready = true
                delay(400)      // view-only: the page says it; the shelf's "… is ready" toast would say it twice
                if (Toast.readyGame == game.id) Toast.clear()
            }
            was = now
        }
    }
    LaunchedEffect(Unit) {                                       // dev: open the guide, the readme or the note
        if (DevArgs.has("-gog")) dialog = Dialog.GogGuide
        if (DevArgs.has("-readme")) dialog = Dialog.Readme
        if (DevArgs.has("-whats-best")) dialog = Dialog.WhyBest
        if (DevArgs.has("-ready")) ready = true
        if (DevArgs.has("-language")) dialog = Dialog.Language
    }

    val upgrade = Upgrades.offer(game, library)
    val oldSaves = run { library.saves(game); OldSaves.newestMoved(game) }     // re-read when the saves change

    Box(Modifier.fillMaxSize()) {
        val scroll = rememberScrollState()
        Box(Modifier.then(if (dialog != null) Modifier.clearAndSetSemantics {} else Modifier)) {
            PixelVStack(Modifier.fillMaxWidth().verticalScroll(scroll).pad(Edges.Horizontal, Space.screen).pad(Edges.Top, Space.header),
                alignment = Alignment.Start, spacing = Space.screen) {
                // The top (frame 21): the scene with the box over its foot, the title apart from its
                // subtitle, the maker, year and badges beside the box; then how far.
                Header(game, phase, onDevice) { dialog = Dialog.TheEnd }
                // The game's Hint Pass, held: the gold ticket (on the box too) and what it means.
                if (Plus.holdsPass(game.id)) PassHeld()
                // The box's story until you start; then your own (Your last moment) takes its place.
                if (phase != Phase.InPlay) Story(game)
                when {
                    comingIn -> InstallBar(game)
                    onDevice -> PlayActions(game, play, ready, { ready = false }) { dialog = Dialog.StartAgain }
                    else -> GetActions(game, addFiles, { dialog = Dialog.Language }) { dialog = Dialog.GogGuide }
                }
                // The game's own manual when it isn't here yet (here, it sits under Rewind: PlayActions).
                if (!onDevice && !comingIn) ManualRow(game)
                // A better copy than this one, by a route the player has: quiet, under the button.
                if (upgrade != null && !comingIn) UpgradeNotice(upgrade, game, "A better copy is ready") {
                    AppWork.launch("upgrade") { Upgrades.start(upgrade, game, library) }
                } else if (onDevice && !comingIn) library.missingParts[game.id]?.let { part ->
                    // Missing a file it needs, and no route of ours to bring it whole (Upgrades mends the
                    // rest): the player's own files again, through the page's picker. Saves stay (place).
                    MissingPartNotice(game, part) { addFiles() }
                }
                // What it's rated, and the player's own stars: any game, here or not (GameRatings).
                GameRatings(game)
                if (onDevice) Version(game, true, oldSaves?.second?.edition, { dialog = Dialog.WhyBest }, { dialog = Dialog.Language }) { dialog = Dialog.BringBack }
                // A freeware game's licence travels with it: its readme, readable here.
                if (game.readme != null) PixelButton("Readme and licence", icon = "external", style = PixelButtonStyle.Ghost) { dialog = Dialog.Readme }
                if (!onDevice) Version(game, false, null, { dialog = Dialog.WhyBest }, {}) {}
                if (onDevice) {
                    // Two ways out, side by side, in the muted red of a door to something that can't be
                    // undone (Setup's Start over's): back to the start, or off the device. Bringing the saves back is a ghost, and
                    // so is "Something wrong? Tell us", opened about this game.
                    PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                        if (phase == Phase.InPlay) PixelButton("Reset progress", Modifier.weight(1f), icon = "clock", style = PixelButtonStyle.Destructive, fullWidth = true) { dialog = Dialog.Reset }
                        PixelButton("Remove game", Modifier.weight(1f), icon = "trash", style = PixelButtonStyle.Destructive, fullWidth = true) { dialog = Dialog.Remove }
                    }
                    if (library.canUndoReset(game))
                        PixelButton("Bring back the saves you reset", icon = "clock", style = PixelButtonStyle.Ghost, fullWidth = true) { library.undoReset(game) }
                    // Setup's "Something wrong? Tell us", about this game (ReviewAsk.tellAbout).
                    PixelButton(ReviewWords.TELL_ROW, icon = "mouth", style = PixelButtonStyle.Ghost, fullWidth = true) { ReviewAsk.tell(game) }
                }
                PixelGap(Space.screen)
            }
        }
        dialog?.let { which -> DialogOver(game, which, oldSaves?.second?.edition, play) { dialog = null } }
    }
}

/** The top of the page: DetailsHeader, then, here, the progress bar and the play time. */
@Composable
private fun Header(game: Game, phase: Phase, onDevice: Boolean, openEnd: () -> Unit) {
    val library = LocalLibrary.current
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        DetailsHeader(game, inPlay = phase == Phase.InPlay, openEnd = openEnd) { Badges(game, onDevice) }
        // Completed, and when first (THE END): over the progress, here or not.
        if (library.isCompleted(game)) {
            CompletedLine(game, Modifier.pad(Edges.Top, Space.header))
            // Dev: `-end-card` opens the card the stamp opens (screenshots; DevArgs is empty in release).
            LaunchedEffect(Unit) { if (DevArgs.has("-end-card")) openEnd() }
        }
        if (onDevice) {
            PixelVStack(Modifier.fillMaxWidth().pad(Edges.Top, Space.header), alignment = Alignment.Start, spacing = Space.row) {
                ProgressLine(game, ProgressStyle.Bar)
                if (phase == Phase.InPlay) PlayStats(game, PlayStatsForm.Sentence)
                UntrackedNote(game)
            }
        }
    }
}

@Composable
private fun Badges(game: Game, onDevice: Boolean) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    PixelFlowRow(spacing = Space.tight) {
        if (game.experimental) ExperimentalBadge()
        if (game.hours.isNotEmpty()) PixelBadge(game.hours, color = theme.raised, ink = theme.cream)
        if (onDevice) library.features(game).forEach { PixelBadge(it.raw, color = theme.cyanDark, ink = theme.cream) }
        else if (game.hasVoice) PixelBadge("Voice", color = theme.raised, ink = theme.cream)
        // What PointyClicky brings: a Master Walkthrough behind the hint button (with the game's
        // Hint Pass held, the line under the box says so).
        if (HintBook.exists(game.id)) PixelBadge("Hints", color = theme.cyan)
    }
}

/** The game's Hint Pass, held (1.5.1): the gold ticket, that it's yours and what that means, in one
 *  line under the box. It comes as the pass is bought or restored and goes if it's refunded. */
@Composable
private fun PassHeld() {
    Yours(PassWords.YOURS, ticket = true, what = PassWords.YOURS_WHAT, still = true)
}

/** The blurb as the back of the box: a panel with the game's colour along the top. */
@Composable
private fun Story(game: Game) {
    val theme = LocalTheme.current
    PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader("The story")
        Box(Modifier.fillMaxWidth().pixelPanel(fill = theme.panel)) {
            PixelText(game.synopsis, Modifier.fillMaxWidth().pad(Space.panel), color = theme.cream)
            PixelRule(game.accentColor, Modifier.pad(Edges.Horizontal, Space.line))
        }
    }
}

/** Here: Continue or Play, your last moment, the earlier ones, a new game. */
@Composable
private fun PlayActions(game: Game, play: (Game, Int?) -> Unit, ready: Boolean, readyDone: () -> Unit, startAgain: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val openRoute = LocalOpenRoute.current
    PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
        if (ready) ReadyToPlay(readyDone)
        val current = library.continueSave(game)
        ContinueButton(game, play, startAgain)     // Play again, once this playthrough has reached its ending (THE END)
        // Where Continue picks up, joined to the button: the same moment, not another save to choose.
        if (!library.savesInOwnMenu(game) && current != null && (current.story?.placeLine != null || current.story?.line != null)) {
            // Your last moment: where you are and what you'd done, with its picture and when.
            SaveCard(current, "YOUR LAST MOMENT", Modifier.fillMaxWidth().pixelPanel(fill = theme.raised).pad(Space.row),
                picture = library.picture(current), showsPicture = true, showsPercent = false, showsWhen = true)
        }
        // Earlier moments: one Rewind link, saying how many, that opens them as their own page
        // (RewindPage; frame 21), so the page reads as your story, not a list of slots.
        val here = library.newestSlot(game)
        val slots = if (library.savesInOwnMenu(game)) emptyList() else library.moments(game).filter { it.slot != here }
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
            if (library.savesInOwnMenu(game)) {
                PixelText(if (library.canContinue(game)) "This game saves from its own menu. Continue opens your latest save."
                    else "This game saves from its own menu: load your saves from there once it's running.", face = PixelFace.Small, color = theme.muted)
            } else if (game.savesNote.isNotEmpty()) {
                // The game list's word on how this game saves (Gobliiins: by level), where the own-menu line stands for others.
                PixelText(game.savesNote, face = PixelFace.Small, color = theme.muted)
            }
            if (!library.savesInOwnMenu(game) && slots.isNotEmpty()) {
                PixelButton("Rewind · " + RewindWords.count(slots.size), icon = "clock", trailing = "chevron-right",
                    style = PixelButtonStyle.Secondary, fullWidth = true) { openRoute("rewind:${game.id}") }
            }
        }
        // The manual, fetched quietly where there's a better one or none: ours, else GOG's (ManualRow).
        LaunchedEffect(game.id) { Manuals.ensure(game) }
        ManualRow(game)
        if (current != null && !library.playthroughFinished(game)) PixelButton("Start a new game", style = PixelButtonStyle.Ghost, fullWidth = true, action = startAgain)
    }
}

/** The game's own manual, when it has one (Manual.url): a row like Rewind's, its name and how many
 *  pages, opening the booklet full screen. A copy on the phone has it fetched quietly (PlayActions'
 *  effect, Manuals.ensure): our collection's where the game list names one, else GOG's where the player
 *  owns it there and GOG has it (GOGAccount.fetchManual); the row appears once it's here, and never otherwise. */
@Composable
private fun ManualRow(game: Game) {
    Manuals.filed      // one just fetched: the folders read again
    val manual = Manual.of(game) ?: return
    PixelButton(ManualWords.row(manual.pageCount), icon = "book", trailing = "chevron-right",
        style = PixelButtonStyle.Secondary, fullWidth = true) { ManualReader.open(manual) }
}

/** Not here: the ways to get it (free, from a shop or GOG, the private collection, your own files). */
@Composable
private fun GetActions(game: Game, addFiles: () -> Unit, language: () -> Unit, buy: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val scope = rememberCoroutineScope()
    val source = game.source
    @Composable fun privateDownload() {
        val grant = Extras.grant
        if (Extras.offers(game) && grant != null)
            PixelButton(grant.button, icon = "download", style = PixelButtonStyle.Download, fullWidth = true, caps = true) {
                AppWork.launch("private download") { Installer.downloadPrivate(game, library) }
            }
    }
    when {
        game.isFree -> PixelVStack(Modifier.fillMaxWidth(), spacing = Space.tight) {
            PixelButton("Free download", icon = "download", style = PixelButtonStyle.Download, fullWidth = true, big = true) {
                AppWork.launch("download") { Installer.download(game, library) }
            }
            SizeLine(game.downloadBytes(InstallOrigin.Route.Free))
        }
        source is GameSource.Shop -> PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
            // What GOG sells is the best version: its button wears the star (13 Nov 2026). In the
            // language that would come (GOGAccount.language): GOG's German Fate of Atlantis has no voices, and no star.
            val gogIsBest = game.versions?.gogBest(GOGAccount.language(game)) != null
            // Owned on a connected GOG account, with a file we can open: straight from the library
            // (and never the shop's button for a game owned as another edition: GOGAccount.offersInstall).
            if (GOGAccount.offersInstall(game)) {
                LaunchedEffect(game.id) { GOGAccount.measure(game) }     // the line below waits for GOG's own count
                PixelButton("Install from GOG", icon = "download", trailing = if (gogIsBest) "star" else null, style = PixelButtonStyle.Primary, fullWidth = true, big = true) {
                    AppWork.launch("GOG install") { GOGAccount.install(game, library) }
                }
                SizeLine(game.downloadBytes(InstallOrigin.Route.Gog), SizeWords.From("From your GOG library"))
                if (GOGAccount.languages(game).size > 1) LanguageButton(GOGAccount.language(game), language)
            } else {
                PixelButton("Buy from ${source.store}", icon = "external", trailing = if (source.store == "GOG" && gogIsBest) "star" else null,
                    detail = StorePrices.price(game), style = PixelButtonStyle.Primary, fullWidth = true, big = true, action = buy)
            }
            privateDownload()
            PixelButton(HAVE_FILES, icon = "folder", style = PixelButtonStyle.Secondary, fullWidth = true, action = addFiles)
            PixelText(game.buyNote.ifEmpty { "Already own it? Bring ${source.store}'s installer for Mac, Windows or Linux, a zip, a disc image or your CD's files, and PointyClicky sets it up." },
                face = PixelFace.Small, color = theme.muted)
        }
        source is GameSource.Unavailable -> PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
            privateDownload()
            PixelButton(HAVE_FILES, icon = "folder", style = PixelButtonStyle.Primary, fullWidth = true, big = true, action = addFiles)
            PixelText(game.buyNote.ifEmpty { "Not on sale anywhere at the moment, because the rights are in limbo. If you have the CD, bring its files and PointyClicky sets it up." },
                face = PixelFace.Small, color = theme.muted)
        }
    }
}

/** Your version: which copy this is and what it lacks, the best version and where to get it, and
 *  what we add on top. Facts about versions, never a pitch. */
@Composable
private fun Version(game: Game, onDevice: Boolean, oldEdition: String?, why: () -> Unit, language: () -> Unit, bringBack: () -> Unit) {
    val library = LocalLibrary.current
    val languageChoice = onDevice && (library.languages(game).isNotEmpty() || otherCopies(game, library).isNotEmpty())
    val copy = if (onDevice) library.copy(game) else null
    val edition = if (onDevice) library.edition(game) else null
    val showBest = edition?.best != true
    val adds = game.adds(edition, onDevice)
    val lack = if (onDevice) languageLack(game, library) else null
    if (copy == null && !(showBest && game.bestNote != null) && adds.isEmpty() && oldEdition == null && !languageChoice && lack == null) return
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(if (onDevice) "Your version" else "Which version is best?")
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) {
            if (copy != null) YourVersionNote(game, copy, library.standing(game), onWhy = if (game.why == null) null else why)
            if (showBest) game.bestNote?.let { BestVersionNote(it, lead = onDevice) }
            if (adds.isNotEmpty()) WeAddNote(adds)
            lack?.let { LanguageLackNote(it, game) }
            if (languageChoice) LanguageButton(library.language(game), language)
            if (onDevice && oldEdition != null)
                PixelButton("Bring back your $oldEdition saves", icon = "clock", style = PixelButtonStyle.Ghost, fullWidth = true, action = bringBack)
        }
    }
}

/** Why the copy here can't be played in the preferred language, if it can't (LanguageLack): from
 *  what GOG has said (`lackAsks` asks it). */
private fun languageLack(game: Game, library: Library): LanguageLack? =
    LanguageLack.of(GOGAccount.preferred, playable = !lackAsks(game, library), onGOG = GOGAccount.product(game) != null,
        copies = GOGAccount.coming(game)?.let { GOGAccount.languages(game) }, listed = GOGAccount.listed(game))

/** The copy here can't be played in the preferred language, which isn't English: GOG is asked why. */
private fun lackAsks(game: Game, library: Library): Boolean {
    val preferred = GOGAccount.preferred
    return library.isOnDevice(game) && preferred != GameLanguage.english && library.language(game) != preferred && preferred !in library.languages(game)
}

/** The languages GOG has this game in as copies of their own, beyond what the copy here holds:
 *  only for a copy that came from GOG (another route's copy may be another edition). */
private fun otherCopies(game: Game, library: Library): List<GameLanguage> {
    if (library.origin(game)?.route != InstallOrigin.Route.Gog || !GOGAccount.canInstall(game)) return emptyList()
    val here = library.languages(game)
    return GOGAccount.languages(game).filter { it !in here && it != library.language(game) }
}

/** The dialog over the page; each closes by setting `dialog` back to null. */
@Composable
private fun DialogOver(game: Game, which: Dialog, oldEdition: String?, play: (Game, Int?) -> Unit, close: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    val scope = rememberCoroutineScope()
    when (which) {
        Dialog.GogGuide -> (game.source as? GameSource.Shop)?.let { shop ->
            GOGGuide(game, shop.store, shop.url, StorePrices.price(game), playNow = { close(); play(game, null) }, close = close)
        }
        Dialog.WhyBest -> WhatMakesItBest(game, close)
        Dialog.Language -> {
            val onDevice = library.isOnDevice(game)
            LanguageDialog(game, current = if (onDevice) library.language(game) else GOGAccount.language(game),
                here = if (onDevice) library.languages(game).ifEmpty { listOf(library.language(game)) } else emptyList(),
                onGOG = if (onDevice) otherCopies(game, library) else GOGAccount.languages(game), installed = onDevice,
                pick = { l ->
                    if (onDevice) library.setLanguage(l, game) else GOGAccount.choose(l, game)
                    close()
                },
                download = { l ->
                    GOGAccount.choose(l, game)
                    close()
                    AppWork.launch("another language's copy") { Upgrades.otherLanguage(game, library) }
                },
                close = close)
        }
        Dialog.Readme -> game.readme?.let { readme ->
            Overlay {
                PixelDialog("Readme", kind = OverlayKind.Sheet, close = close) {
                    PixelText(readme, face = PixelFace.Small, color = theme.cream)
                }
            }
        }
        Dialog.TheEnd -> TheEndCard(game, TheEndMode.Look, close)
        Dialog.StartAgain -> StartAgainDialog(game, close, play)
        Dialog.Reset -> ConfirmDialog(
            "Reset ${game.shortTitle}?",
            "Every save goes and the game starts from the top next time. Changed your mind? You can bring them back for a week, until you save again.",
            deed = "Reset", icon = "clock", cancel = close,
        ) { library.resetProgress(game); close() }
        Dialog.BringBack -> if (oldEdition != null) ConfirmDialog(
            "Bring them back?",
            "Your $oldEdition saves go back in place, and the saves there now are kept aside. They were made with another copy of ${game.shortTitle}, so some may not load in this one.",
            keep = "Not now", deed = "Bring back", icon = "clock", cancel = close,
        ) {
            OldSaves.bringBack(game, library.edition(game)?.name ?: "newer copy")
            close()
            AppWork.launch("saves brought back") { library.refreshSaves() }
        }
        Dialog.Remove -> ConfirmDialog(
            "Remove ${game.shortTitle}?",
            "The game files go from this device and it leaves the library. Your saves stay, for when it comes back.",
            deed = "Remove", icon = "trash", cancel = close,
        ) { library.removeFromDevice(game); close() }
    }
}

/** The way in for a player's own copy, wherever the page offers it. */
private const val HAVE_FILES = "I have the files"
