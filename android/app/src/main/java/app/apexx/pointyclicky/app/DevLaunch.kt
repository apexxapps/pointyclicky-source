// Twin: DevLaunch.swift
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.components.AppTab
import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.hints.HintMatcher
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.hints.MatcherTest
import app.apexx.pointyclicky.hints.NudgeAI
import app.apexx.pointyclicky.hints.Recorder
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Extras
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
 *  -fresh-install -new-game -download -stop-after -tab -game -play -resume -plus-preview
 *  -home-upgrades -bring-back -upgrade -mt32-keep -mt32-notnow -mt32-use -mt32-remove -review
 *  -review-tell -mt32-plant, and in the screens -perfection -files -import's tab -gog -readme -whats-best
 *  -ready -gog-ready -gog-signin -gog-library -gog-check -gog-tick-all. The rest of iOS's flags
 *  (-mt32-add/-fake/-download, -gog-test, -hint-context, -detect, -import's work,
 *  -watch-downloads, -attest-check, -dump-themes) are read with the services they press. */
object DevLaunch {
    data class Jump(var tab: AppTab? = null, var route: String? = null, var game: Game? = null, var play: Pair<Game, Boolean>? = null)

    private val scope = CoroutineScope(Dispatchers.Main)

    fun run(library: Library): Jump {
        val jump = Jump()
        if (DevArgs.has("-setup")) jump.route = "setup"
        if (DevArgs.has("-mt32")) jump.route = "mt32"     // Setup, open at MT-32 sound
        if (DevArgs.has("-licences")) jump.route = "licences"
        // `-attest-check` proves this install to the hint server (no hint is asked, nothing spent).
        if (DevArgs.has("-attest-check")) scope.launch { NudgeAI.checkProof() }
        if (BuildConfig.DEBUG) {
            // `-sync-test` (and `-matcher-test`) runs the hint matcher's shared cases (a copy of
            // walkthroughs/engine/matcher-cases.json pushed to the dev mailbox) and writes
            // matcher-test.txt. (The save sync's half has no Android twin: no saves between devices, Q2.)
            if (DevArgs.has("-sync-test") || DevArgs.has("-matcher-test")) {
                val cases = runCatching { File(Paths.documents, "matcher-cases.json").readText() }.getOrNull()
                File(Paths.documents, "matcher-test.txt").writeText(MatcherTest.run(cases).joinToString("\n"))
            }
            // `-unlock <code>`: the seven taps and the code, for testing the private collection.
            DevArgs.value("-unlock")?.let { code -> scope.launch { Extras.unlock(code) } }
            // `-reset <game>` / `-undo-reset <game>` press those buttons on launch.
            DevArgs.value("-reset")?.let(Catalog::game)?.let { library.resetProgress(it) }
            DevArgs.value("-undo-reset")?.let(Catalog::game)?.let { library.undoReset(it) }
            // `-fresh-install` presses Setup's Reset to a fresh install.
            if (DevArgs.has("-fresh-install")) library.resetToFreshInstall()
            // `-new-game <game>` presses the page's Start a new game and its confirm.
            DevArgs.value("-new-game")?.let(Catalog::game)?.let { library.startNewGame(it); jump.play = it to false }
            // `-download <game>` presses a free game's Free download.
            DevArgs.value("-download")?.let(Catalog::game)?.let { g -> scope.launch { Installer.download(g, library) } }
            // `-stop-after N`: press stop on every install under way after N seconds.
            DevArgs.value("-stop-after")?.toDoubleOrNull()?.let { secs ->
                scope.launch { delay((secs * 1000).toLong()); Installs.stage.keys.toList().forEach(Installs::stop) }
            }
            if (DevArgs.has("-import")) jump.tab = AppTab.Add
            // The screens' flags (Twin's part 2b), as DevLaunch.swift and RootView.swift read them.
            DevArgs.value("-plus-preview")?.let { Plus.previewPrice = it }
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
            // The review sheet without its gates (RootView.swift's `-review`, `-review-tell`).
            if (DevArgs.has("-review")) ReviewAsk.mode = ReviewAsk.Mode.Ask
            if (DevArgs.has("-review-tell")) ReviewAsk.mode = ReviewAsk.Mode.Tell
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
