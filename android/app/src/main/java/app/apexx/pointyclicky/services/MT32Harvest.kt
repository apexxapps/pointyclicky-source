// Twin: MT32Harvest.swift
package app.apexx.pointyclicky.services

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/** MT-32 files that come with a game (13 Nov 2026): offered for Setup after an install,
 *  and again when a better pair turns up. Files are told by their fingerprints, never their
 *  names; what every game brought is pooled with Setup's pair and the best chosen as Setup
 *  chooses. Offered only when it helps. "Keep" goes through Setup's own add; only then do the
 *  games' copies go. "Not now" changes nothing and that pair is never offered again. */
object MT32Harvest {
    /** An MT-32 or CM-32L file in a game's folder. */
    data class Seen(val file: File, val sha1: String, val game: String, val root: File)

    data class Offer(
        val control: MT32Rom, val pcm: MT32Rom, val games: List<String>, val swap: Boolean,
        val seen: List<Seen>, val source: String?,
    ) {
        val id: String get() = control.sha1 + "|" + pcm.sha1
        /** "Loom came with MT-32 files. Keep them for every game?" */
        val message: String get() {
            val who = list(games)
            return if (swap) "$who came with a better MT-32 pair (${control.name}). Swap it in?" else "$who came with MT-32 files. Keep them for every game?"
        }
        val keep: String get() = if (swap) "Swap it in" else "Keep for every game"
        /** Setup's line. */
        val setupLine: String get() {
            val who = source ?: "Your games"
            return if (swap) "$who came with a better MT-32 pair (${control.name})." else "$who came with MT-32 files."
        }
        companion object {
            /** "Loom", "Loom and Zak", "Loom, Zak and Indy 3". */
            fun list(names: List<String>): String =
                if (names.size <= 1) names.firstOrNull() ?: "A game" else names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
    }

    /** The pair on offer, waiting for the shelf. One at a time. */
    var offer by mutableStateOf<Offer?>(null); private set
    /** What the games hold that beats Setup's pair, declined or not. */
    var inGames by mutableStateOf<Offer?>(null); private set

    private var pending: Job? = null
    private var library: Library? = null
    private val main = CoroutineScope(Dispatchers.Main)
    fun attach(library: Library) { this.library = library }

    private data class Found(val seen: Seen, val data: ByteArray)

    /** An install went through: look again, a moment later (one look after the last of several). */
    fun look() {
        pending?.cancel()
        pending = main.launch { delay(1000); run() }
    }

    const val SWEEP_VERSION = 1
    private const val SWEPT = "mt32Harvest.swept"
    private const val DECLINED = "mt32Harvest.declined"

    /** At launch: once after this update, and whenever games turned up that no install brought. */
    fun launch(found: Boolean) {
        val swept = (Prefs.int(SWEPT) ?: 0) >= SWEEP_VERSION
        if (swept && !found) return
        Prefs.set(SWEPT, SWEEP_VERSION)
        look()
    }

    private fun declined(): Set<String> = runCatching { JSONArray(Prefs.string(DECLINED) ?: "[]").let { a -> (0 until a.length()).map(a::getString).toSet() } }.getOrDefault(emptySet())

    private suspend fun run() {
        if (offer != null || MT32.busy) return
        var found = scanGames()
        if (MT32.ready) found = clearCovered(found)
        if (offer != null || MT32.goldStandard || MT32.busy) return
        val here = setupPair
        val best = best(found)
        inGames = best
        if (best == null || best.id in declined() || offer != null || setupPair != here) return
        Log.i("mt32", "harvest: offering ${best.control.name} + ${best.pcm.name} from ${best.games.joinToString()}")
        offer = best
    }

    /** Setup › MT-32 sound opened, or its pair changed: what the games hold, again. */
    suspend fun refresh() = refresh(scanGames())
    private suspend fun refresh(found: List<Found>) {
        val here = setupPair
        val best = best(found)
        if (setupPair == here) inGames = best
    }

    private val setupPair: List<String?> get() = listOf(MT32.control?.sha1, MT32.pcm?.sha1)

    private suspend fun scanGames(): List<Found> {
        val library = library ?: return emptyList()
        val folders = library.games.map { Paths.game(it) to it.shortTitle }
        return withContext(Dispatchers.IO) { scan(folders) }
    }

    private suspend fun best(found: List<Found>): Offer? {
        if (MT32.goldStandard || found.isEmpty()) return null
        val here = MT32.control?.sha1 to MT32.pcm?.sha1
        val swap = MT32.ready
        return withContext(Dispatchers.IO) {
            val best = MT32.choose(MT32.stored() + found.map { it.data })
            val c = best.control?.first; val p = best.pcm?.first
            if (c == null || p == null || c.family != p.family || (c.sha1 == here.first && p.sha1 == here.second)) return@withContext null
            val pair = setOf(c.sha1, p.sha1)
            val needed = pair - listOfNotNull(here.first, here.second).toSet()
            val games = ArrayList<String>(); val holds = HashMap<String, MutableSet<String>>()
            for (s in found.map { it.seen }) {
                val whole = MT32.whole(s.sha1)?.sha1 ?: continue
                if (whole !in pair) continue
                if (s.game !in games) games += s.game
                holds.getOrPut(s.game) { HashSet() } += whole
            }
            val source = games.firstOrNull { needed.all { n -> n in (holds[it] ?: emptySet<String>()) } }
            Offer(c, p, games, swap, found.map { it.seen }, source)
        }
    }

    /** Every file the table knows in the games' folders, all the way down. Read only. */
    private fun scan(folders: List<Pair<File, String>>): List<Found> {
        val out = ArrayList<Found>()
        for ((dir, game) in folders) for (f in dir.walkTopDown()) {
            if (!f.isFile) continue
            val known = MT32.recognise(f, f.length()) ?: continue
            out += Found(Seen(f, known.first, game, dir), known.third)
        }
        return out
    }

    // MARK: The answer

    /** "Keep for every game" / "Swap it in". */
    suspend fun keep() { val o = offer ?: return; offer = null; take(o) }
    /** Setup's "Use them for every game": the same as Keep. */
    suspend fun useInGames() { val o = inGames ?: return; offer = null; inGames = null; take(o) }

    private suspend fun take(o: Offer) {
        val files = withContext(Dispatchers.IO) { MT32.gatherFiles(o.seen.map { it.file }) }
        val outcome = MT32.consider(files)
        if (MT32.control?.sha1 != o.control.sha1 || MT32.pcm?.sha1 != o.pcm.sha1) {
            if (outcome == MT32Outcome.NotKept) outcome.problem?.let { Sfx.play(Sfx.Error); Toast.say(it, good = false) }
            return
        }
        Log.i("mt32", "harvest: kept ${o.control.name} + ${o.pcm.name}")
        Toast.say(if (o.swap) "Swapped in the ${o.control.name}" else "MT-32 sound is on for every game")
    }

    /** "Not now": nothing moves, and this pair isn't offered again. */
    fun notNow() {
        val o = offer ?: return
        offer = null
        val d = declined() + o.id
        Prefs.set(DECLINED, JSONArray(d.toList()).toString())
    }

    /** Setup gained a pair: every installed game's copies that pair covers go. */
    suspend fun tidy() {
        val left = clearCovered(scanGames())
        refresh(left)
        offer?.let { if (inGames?.id != it.id) offer = null }
    }

    private suspend fun clearCovered(found: List<Found>): List<Found> {
        val c = MT32.control; val p = MT32.pcm
        if (c == null || p == null || c.family != p.family || found.isEmpty()) return found
        val gone = withContext(Dispatchers.IO) { clear(found.map { it.seen }, c, p) }
        if (gone.isNotEmpty()) Log.i("mt32", "Setup has ${c.name} + ${p.name}, ${gone.size} copies cleared from game folders")
        return found.filter { it.seen.file !in gone }
    }

    /** The games' copies Setup's pair now covers, each read again and removed only if still the
     *  file that was seen; a subfolder left empty goes too. */
    fun clear(seen: List<Seen>, control: MT32Rom, pcm: MT32Rom): Set<File> {
        val removed = HashSet<File>()
        for (s in seen) {
            val rom = MT32.whole(s.sha1) ?: continue
            val covered = if (rom.slot == MT32Slot.Control) rom.rank >= control.rank else (rom.family == pcm.family || rom.family == MT32.Family.Mt32)
            if (!covered) continue
            val data = runCatching { s.file.readBytes() }.getOrNull() ?: continue
            if (MT32.sha1(data) != s.sha1 || !s.file.delete()) continue
            removed += s.file
            var dir = s.file.parentFile?.canonicalFile
            val root = s.root.canonicalPath + "/"
            while (dir != null && dir.path.startsWith(root) && dir.list()?.isEmpty() == true && dir.delete()) dir = dir.parentFile
        }
        return removed
    }

    /** `-mt32-plant` (debug): forget what was swept and declined, so the next look offers again. */
    fun forget() { Prefs.remove(SWEPT); Prefs.remove(DECLINED) }
}
