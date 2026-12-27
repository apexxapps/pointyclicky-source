// No iOS twin: iOS's background URLSession needs nothing shown. API 34+: a user-initiated data
// transfer job, with the notification Android requires for it (Twin's Settled list, 26 Nov 2026:
// accepted, worded by us, one low-importance channel, the permission asked the moment the first
// game the player asked for starts coming in). 31-33: no foreground service (Twin's Settled list, 27 Nov 2026), so a download
// runs only while the app is open: leaving the app stops it, and coming back says so (Twin's mapping).
package app.apexx.pointyclicky.services

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.NetworkRequest
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.apexx.pointyclicky.R
import app.apexx.pointyclicky.app.MainActivity
import app.apexx.pointyclicky.app.PlatformWords
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Toast
import app.apexx.pointyclicky.play.PlayHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** API 34+: keeps the process while a download runs, and shows it in the notification Android
 *  asks for: "Downloading Beneath a Steel Sky… 42%", the same words as the game's own bar.
 *  31-33: a download lasts only while the app is open (`whileOpen`). */
object DownloadKeeper {
    const val CHANNEL = "downloads"
    private const val NOTIFICATION = 1
    private const val JOB = 1
    private lateinit var app: Context
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var ticking: Job? = null
    private var running = false
    /** A user-initiated job keeps a download going when the app is left; below 34 nothing does. */
    private val kept: Boolean get() = Build.VERSION.SDK_INT >= 34

    fun start(context: Context) {
        app = context.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, PlatformWords.DOWNLOADS_CHANNEL, NotificationManager.IMPORTANCE_LOW).apply {
            description = PlatformWords.DOWNLOADS_CHANNEL_NOTE
            setShowBadge(false)
        })
        if (!kept) ProcessLifecycleOwner.get().lifecycle.addObserver(whileOpen)
    }

    // MARK: 31-33, only while open

    /** Games paused because the player left the app, until the return carries them on. */
    private val paused: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    /** Ended by `pauseAll` (Installer.finish keeps their bytes and their job, and says nothing). */
    private val pausedEnded: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    fun isPaused(gameID: String): Boolean = gameID in paused
    /** The app is on screen (31-33's observer; on 34+ always true, as nothing pauses there). */
    @Volatile var inFront = true; private set

    /** Leaving the app (every screen of it gone, the process's ON_STOP) pauses each download under
     *  way: its transfers end, nothing is deleted, its job stays. Coming back carries each on by
     *  itself (Installer.carryOn), from what was kept: no word needed (5 Dec 2026). */
    private val whileOpen = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            inFront = false
            val ids = Installs.downloading
            if (ids.isEmpty()) return
            for (id in ids) {
                AppLog.warn("downloads", "$id: the app was left mid-download (API ${Build.VERSION.SDK_INT}, no job to keep it): paused")
                paused += id; pausedEnded += id
            }
            Downloader.pauseAll()
        }
        override fun onStart(owner: LifecycleOwner) {
            inFront = true
            if (paused.isEmpty()) return
            paused.clear()
            Installer.carryOn(Library.shared)
        }
    }

    /** Installer.finish: this game's install ended because the player left the app (31-33): kept,
     *  its job kept, nothing said. */
    fun pausedBehind(gameID: String): Boolean = pausedEnded.remove(gameID)

    /** An install or one of its transfers began or ended (Installer.begin and finish, Downloader):
     *  the process is kept while any install is downloading (Installs.downloading) and let go when
     *  none is. **The job lasts the install's download, not a transfer**: between a split
     *  installer's parts and between GOG's files no transfer runs, and a job ended there can't be
     *  scheduled again once the app has been left (`begin`), so the install died in the background. */
    fun update() {
        if (!::app.isInitialized) return
        main.launch {
            if (!kept) return@launch        // no job, no notification: the download is on screen
            val downloading = Installs.downloading.isNotEmpty()
            if (downloading && !running) {
                running = true
                NotificationAsk.gameComingIn()      // a game the player asked for: the job's notification needs it
                begin()
                ticking = main.launch { while (true) { notifyNow(); delay(1000) } }
            } else if (!downloading && running) {
                running = false
                ticking?.cancel()
                endAll()
            }
        }
    }

    private fun begin() {
        try {
            if (kept) {
                val js = app.getSystemService(JobScheduler::class.java)
                val info = JobInfo.Builder(JOB, ComponentName(app, DownloadJob::class.java))
                    .setUserInitiated(true)
                    .setRequiredNetwork(NetworkRequest.Builder().build())
                    .setEstimatedNetworkBytes(JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), JobInfo.NETWORK_BYTES_UNKNOWN.toLong())
                    .build()
                js.schedule(info)
            }
        } catch (e: Exception) {
            // Not allowed now (the app wasn't in front): the transfer still runs while the process lives.
            AppLog.warn("downloads", "couldn't keep the process: ${e.message}")
        }
    }

    private fun endAll() {
        DownloadJob.current?.let { (s, p) -> s.jobFinished(p, false) }
        app.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }

    /** The one notification: each game coming down, in its bar's words. */
    fun build(): Notification {
        val games = Installs.downloading.sorted()
        val first = games.firstOrNull()
        val title = when {
            games.size > 1 -> PlatformWords.downloadingGames(games.size)
            first != null -> Catalog.game(first)?.title ?: PlatformWords.DOWNLOADING_A_GAME
            else -> PlatformWords.DOWNLOADING_NOTHING
        }
        val stage = first?.let { Installs.stage[it] }
        val text = stage?.caption() ?: PlatformWords.DOWNLOADING
        val tap = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mark)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(tap)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
        stage?.percent?.let { b.setProgress(100, it, false) } ?: b.setProgress(0, 0, true)
        return b.build()
    }

    private fun notifyNow() {
        if (app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        app.getSystemService(NotificationManager::class.java).notify(NOTIFICATION, build())
    }

    /** API 34+: the user-initiated data transfer job. It holds the process and the notification;
     *  the bytes move in Downloader's own coroutines. */
    class DownloadJob : JobService() {
        override fun onStartJob(params: JobParameters): Boolean {
            current = this to params
            // Only ever scheduled on 34+ (`kept`); said again here for the compiler's sake (lint's NewApi).
            if (Build.VERSION.SDK_INT >= 34) setNotification(params, NOTIFICATION, build(), JOB_END_NOTIFICATION_POLICY_REMOVE)
            if (Installs.downloading.isEmpty()) { current = null; return false }
            return true
        }
        override fun onStopJob(params: JobParameters): Boolean { current = null; return Installs.downloading.isNotEmpty() }
        /** A network change (API 34): nothing to do here (a transfer whose connection has gone
         *  fails by itself, Downloader); the default logs "not implemented" every few seconds
         *  (Twin's download row). */
        override fun onNetworkChanged(params: JobParameters) {}
        companion object { var current: Pair<JobService, JobParameters>? = null }
    }
}

/** The notification permission: asked once, the first time a game the player asked for starts
 *  coming in (DownloadKeeper.update, as its job begins), never at launch (Twin's Settled list);
 *  34+ only, the one place a download has a notification (the job's). Never for a quiet transfer
 *  (a manual, anything no tap started: none makes a game "downloading", so none starts the job),
 *  and never over a game in play (Android 1.9.1: a quiet manual fetch as Fate of Atlantis opened
 *  brought the prompt up over the game); skipped there, it waits for the next game coming in.
 *  Refused, the download still runs; only its notification is hidden. */
object NotificationAsk {
    private const val ASKED = "notificationAsked"
    /** Set by the Activity on screen: asks Android's own prompt. */
    var ask: (() -> Unit)? = null
    /** The phone's API level and whether a game is in play: a test's stand-ins. */
    internal var sdk: Int = Build.VERSION.SDK_INT
    internal var inPlay: () -> Boolean = { PlayHost.session != null }

    /** A game the player asked for has started coming in (on the main thread). */
    fun gameComingIn() {
        if (sdk < 34 || Prefs.bool(ASKED) || inPlay()) return
        val asker = ask ?: return
        Prefs.set(ASKED, true)
        asker()
    }
}
