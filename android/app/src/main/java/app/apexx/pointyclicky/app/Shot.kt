// Twin: Shot.swift
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.models.Paths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** `-shot <name>` (debug builds only): the store screenshot rig's way in. Each shot stands for
 *  the launch flags its recipe uses (DevArgs adds them), and once its screen has settled the app
 *  writes Documents/shot-ready for the rig to take the picture.
 *
 *    home     Home: a game playing, others in play
 *    bridge   Monkey Island 2's opening, the game's cursor in the sky
 *    wall     Add: the Hall of Fame wall
 *    gog      Add › Games › Your GOG: the games a GOG account owns that we play
 *    upgrade  Home: the better-copy notice over the card
 *    nudge    Day of the Tentacle from its newest save, the hint sheet open
 *    free     Home on a first launch: the free games, from the top
 *    perfection, perfection-todo  Library › PERFECTION, earned and short of it
 *    rewind   Monkey Island 2's Rewind page from Library (its moments, the timeline)
 *    theend   Library (the store set's THE END shot, from 1.7.0, adds `-the-end`: the film cabinet)
 *  (iOS's `library` and `play` are the big screens' sets: DECISIONS.md, 9 Dec 2026) */
object Shot {
    /** The launch flags each shot stands for. */
    fun flags(shot: String): List<String> = when (shot) {
        "wall" -> listOf("-tab", "add")
        "gog" -> listOf("-tab", "add", "-all-games", "-filter", "gog", "-gog-fake")
        "upgrade" -> listOf("-gog-fake", "-home-upgrades")
        "bridge" -> listOf("-play", "monkey2", "-clicks-after", "14", "-clicks", "60,60")
        "nudge" -> listOf("-play", "tentacle", "-resume")
        "perfection", "perfection-todo" -> listOf("-tab", "library", "-perfection")
        "rewind" -> listOf("-tab", "library", "-game", "monkey2", "-rewind-page")
        "theend" -> listOf("-tab", "library")
        "free" -> emptyList()            // from the top: the foot left a cut-off card under the status bar
        else -> emptyList()                      // home: the app as it opens
    }

    /** The shot this launch is for, if any. */
    // Read from the launch's extras each time, never cached: something asks before MainActivity has
    // read the intent, and a lazy kept null for good, so `-shot wall` opened Home (Twin, 27 Nov 2026).
    val name: String? get() =
        if (!BuildConfig.DEBUG) null else DevArgs.raw.let { a -> a.indexOf("-shot").takeIf { it >= 0 && it + 1 < a.size }?.let { a[it + 1] } }

    /** The real phone's glass, for a shot (Android only: the emulator's screen is a plain rectangle,
     *  so its tab boxes came out square inside the store set's rounded phone). The rig leaves the
     *  phone's own outline (`config_mainDisplayShape`, an SVG path) in the mailbox as shot-glass.txt;
     *  PixelTabBar traces it in place of the display's. Null outside a shot, and in release. */
    fun glass(): android.graphics.Path? {
        if (name == null) return null
        val data = File(Paths.documents, "shot-glass.txt").takeIf { it.exists() }?.readText()?.trim() ?: return null
        return runCatching { androidx.core.graphics.PathParser.createPathFromPathData(data) }.getOrNull()
    }

    /** A shot taken in a game (PlayView+Shot): bridge and nudge. */
    val inGame: Boolean get() = name == "bridge" || name == "nudge"

    /** What the screens report as they get there. */
    enum class Mark { Launched, Server, Upgrade, Welcome, Hints, Cursor }

    private val reached = HashSet<Mark>()
    private var written = false

    /** A screen got there; the shot is ready once everything it needs has. */
    fun reach(mark: Mark) {
        val name = name ?: return
        if (written || !reached.add(mark)) return
        AppLog.note("shot", "$name reached $mark")
        if (!reached.containsAll(needs(name))) return
        written = true
        CoroutineScope(Dispatchers.Main).launch {
            delay(if (name == "bridge") 1000 else 2000)       // sheets animated in, images drawn
            val f = File(Paths.documents, "shot-ready")
            f.writeText(name)
            AppLog.note("shot", "$name ready (${f.path})")
        }
    }

    private fun needs(shot: String): Set<Mark> = when (shot) {
        "home", "wall", "perfection", "perfection-todo", "rewind", "theend" -> setOf(Mark.Launched, Mark.Server)
        "gog" -> setOf(Mark.Launched)
        "upgrade" -> setOf(Mark.Launched, Mark.Server, Mark.Upgrade)
        "free" -> setOf(Mark.Launched, Mark.Welcome)
        "nudge" -> setOf(Mark.Hints)
        "bridge" -> setOf(Mark.Cursor)
        else -> setOf(Mark.Launched)
    }
}
