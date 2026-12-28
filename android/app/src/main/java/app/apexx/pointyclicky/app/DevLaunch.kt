// Twin: DevLaunch.swift
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.components.AppTab
import app.apexx.pointyclicky.engine.PTScummVM
import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.hints.HintMatcher
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.hints.MatcherTest
import app.apexx.pointyclicky.hints.NudgeAI
import app.apexx.pointyclicky.hints.Recorder
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.standing
import app.apexx.pointyclicky.screens.GOGSignIn
import app.apexx.pointyclicky.services.CrashCatch
import app.apexx.pointyclicky.services.Diagnostics
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.FolderCheck
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.MT32
import app.apexx.pointyclicky.services.MT32Harvest
import app.apexx.pointyclicky.services.MT32Slot
import app.apexx.pointyclicky.services.OldSaves
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.services.Upgrades
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Launch options for development and the screenshot tooling, all in one place (`-tab add`,
 *  `-game sky`, `-play monkey2 -resume`, `-sync-test`, …). Empty in release builds (DevArgs). It
 *  does what can be done here and says which screen to open; RootView opens it.
 *
 *  Read so far: -setup -mt32 -licences -sync-test -matcher-test -unlock -reset -undo-reset
 *  -fresh-install -completed -completed-still -uncompleted -new-game -download -dl-test -dl-game -stop-after -tab -game -play -resume -plus-preview
 *  -home-upgrades -bring-back -upgrade -mt32-keep -mt32-notnow -mt32-use -mt32-remove -review
 *  -report -report-game -crash-ask -mt32-plant -set-language -gog-install -gog-signin -gog-stand-in -prefer -gog-choose, and in the screens -perfection -files -import's tab -gog -readme -whats-best
 *  -ready -language -gog-ready -preferred-language -end-card
 *  -all-games -filter -find -typing -ask -foot -top-rated -rate, -buy-pass -buy-plus (the hint sheet's offer), and in play -typebox -type-steps -type-lower -type-hold -type-gap -type-log -vm-set -pointer-log -steps-live (and -mouse-steps' press). The rest of iOS's flags
 *  (-mt32-add/-fake/-download, -gog-test, -gog-token-file, -gog-own/-gog-owns, -hint-context, -detect, -import's work,
 *  -watch-downloads, -attest-check, -dump-themes) are read with the services they press. */
object DevLaunch {
    data class Jump(var tab: AppTab? = null, var route: String? = null, var game: Game? = null, var play: Pair<Game, Boolean>? = null,
                    var manual: app.apexx.pointyclicky.components.Manual? = null)   // the manual reader, open on a PDF

    private val scope = CoroutineScope(Dispatchers.Main)

    fun run(library: Library): Jump {
        val jump = Jump()
        if (DevArgs.has("-setup")) jump.route = "setup"
        if (DevArgs.has("-mt32")) jump.route = "setup:mt32"     // Setup, open at MT-32 sound
        if (DevArgs.has("-licences")) jump.route = "licences"
        // `-gog-signin` presses Connect GOG once the screen asked for is up (`-setup`, `-tab add
        // -filter gog`, or `-game <id> -gog`); `-gog-stand-in` answers in GOG's place (GOGStandIn).
        if (DevArgs.has("-gog-signin")) scope.launch { delay(1000); GOGSignIn.start() }
        // `-attest-check` proves this install to the hint server (no hint is asked, nothing spent).
        if (DevArgs.has("-attest-check")) scope.launch { NudgeAI.checkProof() }
        if (BuildConfig.DEBUG) {
            // `-sync-test` (and `-matcher-test`) runs the hint matcher's shared cases (a copy of
            // walkthroughs/engine/matcher-cases.json pushed to the dev mailbox) and writes
            // matcher-test.txt. (The save sync's half has no Android twin: no saves between devices, Q2.)
            if (DevArgs.has("-sync-test") || DevArgs.has("-matcher-test")) {
                val cases = runCatching { File(Paths.documents, "matcher-cases.json").readText() }.getOrNull()
                File(Paths.documents, "matcher-test.txt").writeText(MatcherTest.run(cases, PTScummVM::flagsInVariables).joinToString("\n"))
            }
            // `-controls direct|trackpad`: Controls set as its Direct Touch | Trackpad does (kept, as the setting is).
            DevArgs.value("-controls")?.let { c -> app.apexx.pointyclicky.models.ControlsSetting.set(
                if (c == "direct") app.apexx.pointyclicky.models.ControlsSetting.DIRECT else app.apexx.pointyclicky.models.ControlsSetting.TRACKPAD) }
            // `-pointer-log`: where the game has the pointer once each press is read (as iOS's PTScummVM).
            PTScummVM.pointerLog = DevArgs.has("-pointer-log")
            // `-unlock <code>`: the seven taps and the code, for testing the private collection.
            DevArgs.value("-unlock")?.let { code -> scope.launch { Extras.unlock(code) } }
            // `-set-language <game>:<code>` picks a language the copy here holds, as its page's Language
            // button does (docs/LANGUAGES.md). `-gog-install <game>[:<code>]` presses Install from GOG
            // (a signed-in account that owns it; `-gog-token-file` signs in for the run), in that
            // language when one is named. Each says how it went in language-test.txt, with the copy's
            // edition and star (which never follow the language) and the preferred language (which no
            // choice for one game changes). (iOS's `-gameLanguage <code>`, a default read from its
            // command line, has no twin: `-prefer` sets the same value.)
            fun said(line: String) {
                AppLog.note("language", line)
                File(Paths.documents, "language-test.txt").appendText(line + "\n")
            }
            fun state(g: Game) = "${g.id}: language ${library.language(g).code}, start ${library.startLanguage(g) ?: "-"}, " +
                "holds ${library.languages(g).map { it.code }}, copy ${library.copy(g)?.description ?: "-"}, " +
                "edition ${library.edition(g)?.let { it.id + if (it.best) " (best)" else "" } ?: "-"}, star ${library.standing(g).star}, preferred ${GameLanguage.preferred.code}"
            DevArgs.value("-set-language")?.let { arg ->
                val parts = arg.split(":")
                val g = Catalog.game(parts[0]); val l = GameLanguage.of(parts.getOrNull(1))
                if (parts.size == 2 && g != null && l != null) scope.launch {
                    for (i in 0 until 20) { if (library.languages(g).isNotEmpty()) break; delay(500) }   // ScummVM is asked at launch
                    library.setLanguage(l, g)
                    delay(3000)
                    said("set $arg -> " + state(g))
                }
            }
            DevArgs.value("-gog-install")?.let { arg ->
                val parts = arg.split(":")
                Catalog.game(parts[0])?.let { g ->
                    scope.launch {
                        val gog = GOGAccount
                        gog.refresh()
                        gog.checkOwnership(g)
                        gog.measure(g)
                        said("gog $arg: connected ${gog.connected}, owns ${gog.owns(g)}, GOG has ${gog.languages(g).map { it.code }}")
                        if (parts.size == 2) GameLanguage.of(parts[1])?.let { gog.choose(it, g) }
                        // Over a copy that's here, as the Language dialog's Download does (the saves go aside).
                        if (library.isOnDevice(g)) {
                            Upgrades.otherLanguage(g, library)
                            said("gog $arg: in place of the copy here -> " + state(g) + ", saves aside: ${OldSaves.newestMoved(g)?.second?.edition ?: "none"}")
                        } else {
                            val outcome = gog.install(g, library)
                            said("gog $arg: $outcome -> " + state(g))
                        }
                    }
                }
            }
            // `-prefer <code>` sets the preferred game language, as Setup's choice does. `-gog-choose
            // <game>:<code>` picks a language for one game not yet installed, as its Language button
            // (its page's, or its line's in your GOG games) does: that game's alone.
            GameLanguage.of(DevArgs.value("-prefer"))?.let { l ->
                GOGAccount.preferred = l
                said("prefer ${l.code} -> preferred ${GameLanguage.preferred.code}")
            }
            DevArgs.value("-gog-choose")?.split(":")?.takeIf { it.size == 2 }?.let { parts ->
                val g = Catalog.game(parts[0]); val l = GameLanguage.of(parts[1])
                if (g != null && l != null) scope.launch {
                    val gog = GOGAccount
                    gog.measure(g)
                    gog.choose(l, g)
                    said("choose ${parts[0]}:${l.code} -> comes in ${gog.language(g).code} of ${gog.languages(g).map { it.code }}, preferred ${GameLanguage.preferred.code}")
                }
            }
            // `-reset <game>` / `-undo-reset <game>` press those buttons on launch.
            DevArgs.value("-reset")?.let(Catalog::game)?.let { library.resetProgress(it) }
            DevArgs.value("-undo-reset")?.let(Catalog::game)?.let { library.undoReset(it) }
            // `-fresh-install` presses Setup's Reset to a fresh install.
            if (DevArgs.has("-fresh-install")) library.resetToFreshInstall()
            // `-completed <game>` / `-uncompleted <game>`: the completed stamp (Completion) set, with this
            // playthrough finished and its celebration (TheEndCard) up, or taken away, for screenshots;
            // `-completed-still <game>`: set without the celebration. Each a finish: twice is "Finished again".
            DevArgs.value("-completed")?.let(Catalog::game)?.let { library.setCompleted(it, true) }
            DevArgs.value("-completed-still")?.let(Catalog::game)?.let { library.setCompleted(it, true, celebrate = false) }
            DevArgs.value("-uncompleted")?.let(Catalog::game)?.let { library.setCompleted(it, false) }
            // `-new-game <game>` presses the page's Start a new game and its confirm.
            DevArgs.value("-new-game")?.let(Catalog::game)?.let { library.startNewGame(it); jump.play = it to false }
            // `-page-keep <game>`: what a rewind from the game's page does first (Library.keepPlace: the
            // seam kept as a copy), without the rewind; the answer in the dev mailbox's page-keep.txt.
            DevArgs.value("-page-keep")?.let(Catalog::game)?.let { g ->
                val kept = library.keepPlace(g)
                runCatching { File(Paths.documents, "page-keep.txt").writeText(kept.toString()) }
            }
            // `-download <game>` presses a free game's Free download.
            DevArgs.value("-download")?.let(Catalog::game)?.let { g -> scope.launch { Installer.download(g, library) } }
            // `-dl-test <url>`: the Downloader against the local test server (DownloadTest, docs/DOWNLOADS.md).
            DevArgs.value("-dl-test")?.let { DownloadTest.run(it, scope) }
            // `-stop-after N`: press stop on every install under way after N seconds.
            DevArgs.value("-stop-after")?.toDoubleOrNull()?.let { secs ->
                scope.launch { delay((secs * 1000).toLong()); Installs.stage.keys.toList().forEach(Installs::stop) }
            }
            // `-import <path>` checks that file or folder (in the app's files, or absolute) and adds
            // every game it recognises, as Check a folder does with everything ticked (the sign-off's way in).
            DevArgs.value("-import")?.let { p -> jump.tab = AppTab.Add; scope.launch { FolderCheck.importAll(p, library) } }
            // `-pick <folder>` (in the app's files, or absolute): every file in it, as if picked together
            // with "I have the files" on a game's page (Installer.importPicked: a cue sheet and its .bin, two discs).
            DevArgs.value("-pick")?.let { p ->
                val dir = if (p.startsWith("/")) File(p) else File(Paths.documents, p)
                val files = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }.sortedBy { it.path }
                scope.launch { Installer.importPicked(files.map { android.net.Uri.fromFile(it) }, library) }
            }
            // `-manual <path-or-game>`: the manual reader open on that PDF (Manual.dev: a game's id is its
            // manual, as Manual.url finds it for a game on the device; a bare name a file in the dev mailbox; a full path as it is).
            DevArgs.value("-manual")?.let { jump.manual = app.apexx.pointyclicky.components.Manual.dev(it) }
            // The screens' flags (Twin's part 2b), as DevLaunch.swift and RootView.swift read them.
            DevArgs.value("-plus-preview")?.let { Plus.previewPrice = it }
            // `-buy-pass <game>` and `-buy-plus` press the hint sheet's offer's buttons as its cards come up (HintOffer).
            // (`-restore` presses Setup's Restore purchases: SettingsView.)
            if (DevArgs.has("-home-upgrades")) Upgrades.forgetShownOnHome()
            // `-bring-back <game>` presses "Bring back your … saves" (and its confirm).
            DevArgs.value("-bring-back")?.let(Catalog::game)?.let { g ->
                OldSaves.bringBack(g, library.edition(g)?.name ?: "newer copy")
                scope.launch { library.refreshSaves() }
            }
            // `-upgrade <game>` presses the page's upgrade button once the server has answered.
            DevArgs.value("-upgrade")?.let(Catalog::game)?.let { g ->
                scope.launch {
                    repeat(30) {
                        delay(1000)
                        Upgrades.offer(g, library)?.let { offer -> Upgrades.start(offer, g, library); return@launch }
                    }
                }
            }
            // `-mt32-keep` / `-mt32-notnow` press the MT-32 offer's buttons once it's up; `-mt32-use`
            // presses Setup's "Use them for every game" once its line is up.
            if (DevArgs.has("-mt32-keep") || DevArgs.has("-mt32-notnow")) scope.launch {
                repeat(30) {
                    delay(1000)
                    if (MT32Harvest.offer == null) return@repeat
                    delay(2000)
                    if (DevArgs.has("-mt32-notnow")) MT32Harvest.notNow() else MT32Harvest.keep()
                    return@launch
                }
            }
            if (DevArgs.has("-mt32-use")) scope.launch {
                repeat(30) {
                    delay(1000)
                    if (MT32Harvest.inGames == null) return@repeat
                    delay(3000); MT32Harvest.useInGames(); return@launch
                }
            }
            DevArgs.value("-mt32-remove")?.let { MT32.remove(if (it == "pcm") MT32Slot.Pcm else MT32Slot.Control) }
            // `-mt32-fake -mt32-plant <game>[:mt32]` puts stand-in ROMs (MT32.Fake) in an installed
            // game's folder and forgets what the harvest swept and was told, so this launch's look
            // offers them: the CM-32L pair under other names in a subfolder, or with `:mt32` the
            // MT-32 pair at the top under ScummVM's names.
            DevArgs.value("-mt32-plant")?.let { arg ->
                val parts = arg.split(":")
                Catalog.game(parts[0])?.let { g ->
                    val mt32 = parts.getOrNull(1) == "mt32"
                    val into = if (mt32) Paths.game(g) else File(Paths.game(g), "Roland")
                    into.mkdirs()
                    val files = if (mt32) listOf(MT32.Fake.Mt32Control to "MT32_CONTROL.ROM", MT32.Fake.Mt32Pcm to "MT32_PCM.ROM")
                                else listOf(MT32.Fake.Cm32lControl to "cm32l ctrl 1.02.bin", MT32.Fake.Cm32lPcm to "cm32l pcm.bin")
                    for ((fake, name) in files) runCatching { File(into, name).writeBytes(fake.data) }
                    MT32Harvest.forget()
                }
            }
            // The review sheet without its gates (RootView.swift's `-review`).
            if (DevArgs.has("-review")) ReviewAsk.mode = ReviewAsk.Mode.Ask
            // `-exits`: how the last runs ended (the log's section, Android's exit reasons) written to Documents/exits.txt,
            // and the newest native crash's tombstone as Android gave it to exits-tombstone.pb (JUnit's recorded sample).
            if (DevArgs.has("-exits")) {
                File(Paths.documents, "exits.txt").writeText(Diagnostics.Ends.shared.lines().joinToString("\n"))
                Diagnostics.newestTombstone()?.let { File(Paths.documents, "exits-tombstone.pb").writeBytes(it) }
            }
            // `-crash-ask <game>`: the crash catch's ask for that game's newest save (`-crash-ask-send`: Send pressed).
            DevArgs.value("-crash-ask")?.let(Catalog::game)?.let { CrashCatch.fake(it, library) }
            // Setup's "Something wrong?" (`-report-game <id>`: as if opened from that game's page)
            if (DevArgs.has("-report")) ReviewAsk.tell(DevArgs.value("-report-game")?.let(Catalog::game))
            // `-hint-context <game>` writes what the model would see at the very start of a new game.
            DevArgs.value("-hint-context")?.let(HintBook::load)?.let { book ->
                val m = HintMatcher(book, Recorder.reading(book.game, Journal()))
                File(Paths.documents, "hint-context.txt").writeText(
                    "=== HINT\n" + NudgeAI.context(m, NudgeAI.Ask.Hint) + "\n=== GUIDE\n" + NudgeAI.context(m, NudgeAI.Ask.Next))
            }
        }
        AppTab.of(DevArgs.value("-tab"))?.let { jump.tab = it }
        jump.game = DevArgs.value("-game")?.let(Catalog::game)
        DevArgs.value("-play")?.let(Catalog::game)?.let { jump.play = it to DevArgs.has("-resume") }
        return jump
    }
}
