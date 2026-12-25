// Twin: Activity.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.services.AppLog
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.services.Downloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Collections
import kotlin.math.floor

/** What's happening right now, for the screens to show: downloads in flight, and the word at the
 *  bottom of the shelf. Kept apart from Library, which is what you own and have played. */
object Installs {
    /** gameID -> what its install is doing, while it downloads and unpacks. */
    val stage = mutableStateMapOf<String, Stage>()

    // MARK: Stopping (14 Nov 2026: every download bar can stop its download)

    /** Games the player has stopped, until their install has wound down. Read off the main thread. */
    private val stopped: MutableSet<String> = Collections.synchronizedSet(HashSet())
    fun isStopped(gameID: String): Boolean = gameID in stopped
    /** Shown on the bar while it winds down ("Stopping…"). */
    val stopping = mutableStateMapOf<String, Boolean>()

    /** Stops a game's install wherever it's got to (Installer.finish says "Stopped"). */
    fun stop(gameID: String) {
        val now = stage[gameID] ?: return
        stopped += gameID
        stopping[gameID] = true
        Downloader.cancel(gameID, endsNow = now.isDownloading && gameID !in working)
    }

    /** The installs that are downloading: bytes coming, waiting for the connection, or between one
     *  file and the next (a split installer's parts, GOG's files). The one meaning of "a download
     *  is under way" (DownloadKeeper: the job that keeps the process on 14+, what leaving the app
     *  stops on 12-13). Never "a transfer is running": there are gaps between an install's transfers. */
    val downloading: List<String> get() = stage.filterValues { it.isDownloading }.keys.toList()

    /** Games whose install a route has in hand, from Installer.begin to Installer.finish. */
    private val working = HashSet<String>()
    fun begin(gameID: String) { working += gameID }
    /** Installer.finish: the route is done with this game and its bar goes. Whether the player had stopped it. */
    fun end(gameID: String): Boolean {
        working -= gameID
        stage.remove(gameID)
        stopping.remove(gameID)
        return stopped.remove(gameID)
    }

    /** Everything coming in, as one fill for the Library tab's arrow. Null when nothing is coming in. */
    val total: Double? get() = if (stage.isEmpty()) null else stage.values.sumOf { it.bar } / stage.size

    /** A download's progress, `fraction` of the whole: the bar moves only while the install is still
     *  downloading (or waiting for its connection), so a late callback never overwrites Unpacking or
     *  brings back a bar that has ended. Every download's progress comes through here. */
    fun downloading(id: String, fraction: Double) {
        if (stage[id]?.isDownloading == true) stage[id] = Stage.Downloading(fraction)
    }

    /** The games arriving for the first time, which the Library shows before they're in. */
    fun arriving(library: Library): List<Game> = stage.keys.sorted().mapNotNull(Catalog::game).filter { isArriving(it, library) }
    fun isArriving(game: Game, library: Library): Boolean {
        if (stage[game.id] == null) return false
        if (!library.isOnDevice(game)) return true
        val began = began[game.id] ?: return false
        val placed = library.placedAt(game) ?: return false
        return !placed.isBefore(began)
    }

    private val began = HashMap<String, Instant>()
    private val heard = HashMap<String, Pair<Double, Instant>>()
    /** The phone has no way out to the internet (Twin's mapping: NWPathMonitor → ConnectivityManager). */
    @Volatile private var offline = false
    /** The phone has a way out (Downloader waits for it). */
    val online: Boolean get() = !offline
    /** The way out costs the player nothing to use freely (iOS: not `isExpensive`, not `isConstrained`):
     *  online and not metered (mobile data, a hotspot; a network Android calls metered is the one Data
     *  Saver restricts, so its Low Data twin is in this too). What nobody asked for (Manuals.sync) waits
     *  for it; anything the player is waiting on goes on any network. */
    @Volatile private var free = false
    val unmetered: Boolean get() = !offline && free
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val cm = context.getSystemService(ConnectivityManager::class.java)
        offline = cm.activeNetwork == null
        free = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.let(::costsNothing) ?: false
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { offline = false }
            override fun onLost(network: Network) { offline = true; free = false }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                offline = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                free = costsNothing(caps)
            }
        })
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch { watch() }
    }

    private fun costsNothing(caps: NetworkCapabilities) =
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)

    /** A download that has stopped coming in says so instead of looking frozen (14 Nov     *  2026): no connection, or no bytes for a while, is "Waiting for a connection…"; the next
     *  bytes put it back. Every two seconds, only looking at what's already here. */
    private suspend fun watch() {
        val quiet = 20L
        while (true) {
            delay(2000)
            val now = Instant.now()
            for (id in began.keys.toList()) if (stage[id] == null) { began.remove(id); heard.remove(id) }
            for ((id, s) in stage.toMap()) {
                if (began[id] == null) began[id] = now
                when (s) {
                    is Stage.Downloading -> {
                        if (heard[id]?.first != s.fraction) heard[id] = s.fraction to now
                        val at = heard[id]?.second ?: now
                        if (offline || now.toEpochMilli() - at.toEpochMilli() >= quiet * 1000) stage[id] = Stage.Waiting(s.fraction)
                    }
                    is Stage.Waiting -> continue
                    else -> heard.remove(id)
                }
            }
        }
    }

    sealed class Stage {
        /** Bytes coming down: how much of the whole download is here. */
        data class Downloading(val fraction: Double) : Stage()
        /** A download that has stopped, with how much is here. Its bar stays where it got to. */
        data class Waiting(val fraction: Double) : Stage()
        /** The archive or installer opening: how much of it is written out. */
        data class Unpacking(val fraction: Double) : Stage()
        /** ScummVM's own detection, making sure the game is what it says: seconds, at the bar's 98%. */
        data object Recognising : Stage()

        /** The strip on a page or Home, filling once from empty to full across the stages. */
        val bar: Double
            get() = when (this) {
                is Downloading -> 0.8 * clamp(fraction); is Waiting -> 0.8 * clamp(fraction)
                is Unpacking -> 0.8 + 0.17 * clamp(fraction); Recognising -> 0.98
            }
        /** The bar as a whole percentage: the number always says what the bar shows (6 Dec         *  2026: a finished download said 100% with the bar four-fifths full). */
        val percent: Int get() = floor(bar * 100).toInt()
        /** Still downloading, bytes coming or not. */
        val isDownloading: Boolean get() = this is Downloading || this is Waiting
        /** "Downloading", "Waiting for a connection", "Unpacking", "Recognising". */
        val label: String
            get() = when (this) { is Downloading -> "Downloading"; is Waiting -> "Waiting for a connection"; is Unpacking -> "Unpacking"; Recognising -> "Recognising" }
        /** The pill on a cover (GameCard): the caption's percentage, or "Waiting". */
        val badge: String get() = if (this is Waiting) "Waiting" else "$percent%"
        /** The one line for an install under way, wherever it shows: "Downloading 5.47 GB… 42%",
         *  "Unpacking… 89%", "Recognising… 98%", "Waiting for a connection…" (its bar shows how far it got). */
        fun caption(size: String? = null): String {
            if (this is Waiting) return "$label…"
            val sized = if (isDownloading && size != null) " $size" else ""
            return "$label$sized… $percent%"
        }

        companion object {
            private fun clamp(f: Double) = if (f.isFinite()) f.coerceIn(0.0, 1.0) else 0.0
        }
    }
}

/** A word at the bottom of the shelf (in a game, from the top), with the right icon for how it went. */
object Toast {
    var message by mutableStateOf<String?>(null); private set     // set through say(), so a failure never shows with a tick
    var good by mutableStateOf(true); private set
    /** The one game whose install the toast announces: its page clears the toast by this id. */
    var readyGame by mutableStateOf<String?>(null); private set

    fun say(text: String, good: Boolean = true, arrived: String? = null) {
        this.good = good; message = text; readyGame = arrived
        AppLog.note("toast", text)    // a toast is gone in seconds: the dev tools and a problem report read what was said
    }
    /** "Monkey Island 2 is ready": a download arrived, by any route. */
    fun ready(game: Game) = ready(game.id, game.title)
    fun ready(gameID: String, title: String) = say("$title is ready", arrived = gameID)
    fun clear() { message = null; readyGame = null }
}
