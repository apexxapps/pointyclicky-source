// Twin: Diagnostics.swift
package app.apexx.pointyclicky.services

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Debug
import android.os.PowerManager
import android.os.StatFs
import app.apexx.pointyclicky.models.ControlsSetting
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.SaveFiles
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What a problem report says besides the app's own lines (26 Dec 2026: "if they're going to
 *  attach logs, they should be comprehensive and able to answer most questions"). A player's King's
 *  Quest VII ended five times seconds after it started, and the log could only say the store's process
 *  went, not why. Three parts, all read on the phone and sent only with the report (ProblemReport),
 *  scrubbed as the lines are:
 *  - **How recent runs ended** (`Ends`): a run that went while a game was playing (`LastSession`, a
 *    marker written as play starts and cleared as the play screen goes), and what Android itself says
 *    of every process of ours that ended since the last launch (ApplicationExitInfo: its reason, signal,
 *    importance, memory; a native crash's tombstone summed up, an ANR's main thread). iOS's twin is
 *    MetricKit. Each is said in the log too, as it is learned.
 *  - **The device now** (`state`): memory (the phone's, what's free, the low-memory flag, the app's
 *    memory classes and what it holds), free storage, heat, Battery Saver, Controls, and the games played
 *    last with the copy ScummVM found and their saves' slots, sizes and dates (never a save's name or
 *    contents).
 *  - The engine's own warnings come into the log itself (the bridge's WarningGate, pt_host.h).
 *  Android's trims of memory, heat and Battery Saver changes are said in the log as they happen, and a
 *  Kotlin crash says its stack before the process goes (Android only: DECISIONS.md, 26 Dec 2026). */
object Diagnostics {
    /** The application itself, never an activity (a process-wide object outlives every screen). */
    private lateinit var app: Application
    private lateinit var dir: File

    // MARK: Start

    /** At launch, straight after AppLog.start (the app's process only): the last run's marker and
     *  Android's exit reasons read, the phone watched. */
    fun start(context: Application) {
        app = context
        dir = File(context.cacheDir, "AppLog")
        Ends.shared = Ends(File(dir, "ends.json"), says = true)
        LastSession.file = File(dir, "session.json")
        AppLog.note("app: opened, ${AppLinks.version} (${AppLinks.build}), ${memorySaid()}")
        val exits = runCatching { newExits() }.getOrDefault(emptyList())
        val lastRun = LastSession.atLaunch(exits)
        CrashCatch.atLaunch(lastRun)   // a load the last run died in: Home's ask (CrashCatch)
        for (e in exits) Ends.shared.add(e.lines, e.at)
        crashSaid()
        context.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                // Every level counts (the lowest, RUNNING_MODERATE, is no longer sent from Android 14).
                memoryWarnings++
                AppLog.note("memory: Android asked this app to give memory back (${trimName(level)}; $memoryWarnings since opening); ${memorySaid()}")
            }
            override fun onConfigurationChanged(newConfig: Configuration) {}
            @Deprecated("Deprecated in Java") override fun onLowMemory() {}
        })
        val power = context.getSystemService(PowerManager::class.java)
        var heat = power?.currentThermalStatus ?: 0     // the listener hears the status as it's added: only a change is said
        power?.addThermalStatusListener(context.mainExecutor) { if (it != heat) { heat = it; AppLog.note("heat: ${heatSaid(it)}") } }
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { AppLog.note("power: Battery Saver ${if (power?.isPowerSaveMode == true) "on" else "off"}") }
        }, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
    }

    /** Android's warnings to give memory back since the app opened (the twin of iOS's memory warnings). */
    @Volatile var memoryWarnings = 0; private set

    /** A crash in our own code keeps its stack with the ends before the process goes (the next report
     *  has it; a native crash is the tombstone's, read at the next launch). */
    private fun crashSaid() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                Ends.shared.add(listOf("crash (Kotlin) on thread ${thread.name}: ${error.toString().take(300)}") +
                    error.stackTrace.take(20).mapIndexed { i, f -> "  $i $f" })
            }
            before?.uncaughtException(thread, error)
        }
    }

    // MARK: The device now

    /** The report's lines about the device and the games played last, as of now. */
    fun state(library: Library?): List<String> {
        val power = app.getSystemService(PowerManager::class.java)
        val out = mutableListOf(
            "Memory: ${memorySaid()}, $memoryWarnings low-memory warning${if (memoryWarnings == 1) "" else "s"} since opening",
            "Storage: ${runCatching { bytes(StatFs(app.filesDir.path).availableBytes) + " free" }.getOrDefault("unknown")}",
            "Heat: ${heatSaid(power?.currentThermalStatus ?: 0)} · Battery Saver: ${if (power?.isPowerSaveMode == true) "on" else "off"}",
            "Controls: $controlsSaid",
        )
        library ?: return out
        for (game in library.games.take(RECENT_GAMES)) if (library.lastPlayed(game) != null) out += gameLines(game, library)
        return out
    }

    /** How many of the games played last the report describes; and how many of each game's saves,
     *  newest first (the case file offers as many: CaseFile.manifest). */
    const val RECENT_GAMES = 3
    const val SAVES_LISTED = 12

    val controlsSaid: String get() = if (ControlsSetting.isDirect) "Direct Touch" else "Trackpad"

    private fun gameLines(game: Game, library: Library): List<String> {
        val copy = library.copy(game)
        val found = copySaid(game, library)
        val played = library.lastPlayed(game)?.let { stamp(it.toEpochMilli()) } ?: "-"
        val engine = copy?.engine?.takeIf { it.isNotEmpty() } ?: game.engineID
        val out = mutableListOf("${game.id} · engine $engine · copy: $found · last played $played UTC")
        val files = SaveFiles.files(game)
        val saves = library.saves(game)
        out += "  saves: ${saves.size}${if (saves.size > SAVES_LISTED) ", the newest $SAVES_LISTED" else ""}"
        for (save in saves.take(SAVES_LISTED)) {
            val kind = SaveFiles.kind(save.slot, save.description).name.lowercase()
            val size = files[save.slot]?.takeIf { it.exists() }?.length()
            out += "  slot ${save.slot} $kind ${size?.let { bytes(it) } ?: "no file"} ${stamp(save.date.toEpochMilli())}"
        }
        return out
    }

    /** The copy ScummVM found, said shortly ("kq7, CD, DOS, English"), or "not identified" (the case file's copy details too). */
    fun copySaid(game: Game, library: Library): String =
        library.copy(game)?.let { c -> listOf(c.game, c.extra, c.platform, c.language).filter { it.isNotEmpty() }.joinToString(", ") } ?: "not identified"

    /** The phone's memory, what's free and whether Android calls it low, this app's memory classes,
     *  and what it holds now (its proportional share). */
    fun memorySaid(): String {
        val am = app.getSystemService(ActivityManager::class.java) ?: return "unknown"
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return "device ${bytes(info.totalMem)}, ${bytes(info.availMem)} free${if (info.lowMemory) " (low)" else ""}, " +
            "this app ${bytes(Debug.getPss() * 1024)} (class ${am.memoryClass} MB, large ${am.largeMemoryClass} MB)"
    }

    private fun heatSaid(status: Int): String = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> "normal"
        PowerManager.THERMAL_STATUS_LIGHT -> "light"
        PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
        PowerManager.THERMAL_STATUS_SEVERE -> "severe"
        PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
        else -> "unknown"
    }

    @Suppress("DEPRECATION")
    private fun trimName(level: Int): String = when {
        level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> "complete"
        level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> "moderate, in the background"
        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> "background"
        level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> "hidden"
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> "critical, in front"
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> "low, in front"
        else -> "moderate, in front"
    }

    /** "612 MB", "1.2 GB": one way, everywhere in a report (iOS's twin). */
    fun bytes(n: Long): String {
        val mb = n / 1_048_576.0
        return when {
            mb >= 1024 -> String.format(Locale.US, "%.1f GB", mb / 1024)
            mb >= 1 -> "${Math.round(mb)} MB"
            else -> "${maxOf(0, n / 1024)} KB"
        }
    }

    fun stamp(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    // MARK: How recent runs ended

    /** What's known about how recent runs ended, kept in the cache folder beside the log: the newest
     *  `KEEP`, none older than `WINDOW_MS` (the report's tick box promises the last 24 hours). */
    class Ends(private val file: File, private val says: Boolean = false) {
        data class Record(val at: Long, val lines: List<String>)

        /** A record kept (a copy of one already kept is not kept twice) and said in the log by its first line. */
        fun add(lines: List<String>, at: Long = System.currentTimeMillis()) {
            val first = lines.firstOrNull() ?: return
            val record = Record(at, lines.take(LINES_MAX))
            val fresh = synchronized(this) {
                val all = read(System.currentTimeMillis().coerceAtLeast(at)).toMutableList()
                val fresh = all.none { it.lines == record.lines }
                if (fresh) { all += record; all.sortBy { it.at }; write(all.takeLast(KEEP)) }
                fresh
            }
            if (fresh && says) AppLog.note("ended: $first")
        }

        /** Every record still in the window, oldest first, as the report says them. */
        fun lines(now: Long = System.currentTimeMillis()): List<String> = synchronized(this) {
            read(now).flatMap { r -> listOf("${stamp(r.at)} ${r.lines[0]}") + r.lines.drop(1) }
        }

        private fun read(now: Long): List<Record> = runCatching {
            val a = JSONArray(file.readText())
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                Record(o.getLong("at"), o.getJSONArray("lines").let { l -> (0 until l.length()).map(l::getString) }) } }
        }.getOrDefault(emptyList()).filter { now - it.at < WINDOW_MS && it.lines.isNotEmpty() }

        private fun write(all: List<Record>) = runCatching {
            file.parentFile?.mkdirs()
            val a = JSONArray(all.map { JSONObject().put("at", it.at).put("lines", JSONArray(it.lines)) })
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(a.toString()); temp.renameTo(file)
        }

        companion object {
            const val KEEP = 8
            const val WINDOW_MS = 24L * 3600 * 1000
            const val LINES_MAX = 24
            /** The app's own (Diagnostics.start names its file); a stand-in that keeps nothing before then. */
            @Volatile var shared = Ends(File(System.getProperty("java.io.tmpdir") ?: "/tmp", "pointyclicky-ends-unset.json"))
        }
    }

    // MARK: What Android says (ApplicationExitInfo)

    /** One of our processes' exits, as the report says it. */
    data class Exit(val at: Long, val process: String, val main: Boolean, val reason: Int, val lines: List<String>)

    /** Every exit of our processes (the app's and the store's) since the newest one already said,
     *  oldest first. The newest one seen is remembered beside the log. */
    private fun newExits(): List<Exit> {
        val am = app.getSystemService(ActivityManager::class.java) ?: return emptyList()
        val seenFile = File(dir, "exits-seen.txt")
        val seen = runCatching { seenFile.readText().trim().toLong() }.getOrDefault(0L)
        val infos = am.getHistoricalProcessExitReasons(app.packageName, 0, 0).filter { it.timestamp > seen }.sortedBy { it.timestamp }
        infos.lastOrNull()?.let { runCatching { dir.mkdirs(); seenFile.writeText(it.timestamp.toString()) } }
        // A first launch with this version says only the last day's (an update leaves months of history).
        val since = if (seen == 0L) System.currentTimeMillis() - Ends.WINDOW_MS else 0L
        return infos.filter { it.timestamp >= since }.map { exit(it) }
    }

    private fun exit(e: ApplicationExitInfo): Exit {
        val main = e.processName == app.packageName
        val process = if (main) "the app" else "the ${e.processName.substringAfter(':')} process"
        val head = buildString {
            append("$process (pid ${e.pid}) ended: ${reasonName(e.reason)}")
            when (e.reason) {
                ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_CRASH_NATIVE -> append(", signal ${e.status}")
                ApplicationExitInfo.REASON_EXIT_SELF -> append(", status ${e.status}")
                else -> {}      // the other reasons carry no number worth saying
            }
            append("; it was ${importanceName(e.importance)}")
            if (e.pss > 0 || e.rss > 0) append("; memory ${bytes(e.pss * 1024)} (rss ${bytes(e.rss * 1024)})")
            e.description?.takeIf { it.isNotBlank() }?.let { append("; Android says: ${it.take(200)}") }
        }
        val detail = runCatching {
            when (e.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> e.traceInputStream?.use { tombstone(it.readBytes()) }
                ApplicationExitInfo.REASON_ANR -> e.traceInputStream?.use { anrMain(String(it.readBytes())) }
                else -> null
            }
        }.getOrNull() ?: emptyList()
        return Exit(e.timestamp, process, main, e.reason, listOf(head) + detail)
    }

    /** The newest native crash's tombstone Android still keeps, as it gave it, said or not (`-exits`). */
    fun newestTombstone(): ByteArray? = runCatching {
        app.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(app.packageName, 0, 0)
            ?.filter { it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE }?.maxByOrNull { it.timestamp }
            ?.traceInputStream?.use { it.readBytes() }
    }.getOrNull()

    fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "exited by itself"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory (Android's low-memory killer)"
        ApplicationExitInfo.REASON_CRASH -> "crashed (Java/Kotlin)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed (native)"
        ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission changed"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much (CPU or memory)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "ended by the player (Recents or settings)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "force-stopped"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "a process it depends on died"
        ApplicationExitInfo.REASON_OTHER -> "ended by the system (other)"
        ApplicationExitInfo.REASON_FREEZER -> "frozen and ended"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "the app was disabled or changed"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "the app was updated"
        else -> "unknown (reason $reason)"
    }

    @Suppress("DEPRECATION")
    private fun importanceName(importance: Int): String = when {
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "in front"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "a foreground service"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visible"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "perceptible"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "a background service"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING -> "in front, the screen off"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CANT_SAVE_STATE -> "heavy-weight"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "in the background (cached)"
        else -> "gone (importance $importance)"
    }

    /** A native crash's tombstone (AOSP's tombstone.proto, read by hand): its signal and code, the
     *  fault address, the abort message, the first cause, and the crashing thread's top 20 frames,
     *  library and offset (and the function, where the tombstone has it). Pure, for JUnit. */
    fun tombstone(bytes: ByteArray): List<String> {
        val t = Proto(bytes)
        var tid = 0L; var abort = ""; var cause = ""
        var signal: Proto? = null
        val threads = HashMap<Long, Proto>()
        t.each { field, v ->
            when (field) {
                6 -> tid = v.varint
                10 -> signal = v.message
                14 -> abort = v.string
                15 -> if (cause.isEmpty()) v.message.each { f, c -> if (f == 1) cause = c.string }
                16 -> { var key = 0L; var thread: Proto? = null
                        v.message.each { f, x -> if (f == 1) key = x.varint else if (f == 2) thread = x.message }
                        thread?.let { threads[key] = it } }
            }
        }
        val head = buildString {
            append("tombstone:")
            signal?.let { s ->
                var number = 0L; var name = ""; var codeName = ""; var fault: Long? = null; var hasFault = false
                s.each { f, x -> when (f) { 1 -> number = x.varint; 2 -> name = x.string; 4 -> codeName = x.string; 8 -> hasFault = x.varint != 0L; 9 -> fault = x.varint } }
                append(" ${name.ifEmpty { "signal $number" }} ($number)")
                if (codeName.isNotEmpty()) append(" $codeName")
                if (hasFault) fault?.let { append(String.format(Locale.US, ", fault address 0x%x", it)) }
            }
            if (abort.isNotEmpty()) append("; abort: ${abort.take(300)}")
            if (cause.isNotEmpty()) append("; cause: ${cause.take(200)}")
        }
        val frames = ArrayList<String>()
        threads[tid]?.let { th ->
            var name = ""
            th.each { f, x ->
                when (f) {
                    2 -> name = x.string
                    4 -> if (frames.size < 20) {
                        var relPc = 0L; var fn = ""; var off = 0L; var file = ""
                        x.message.each { g, y -> when (g) { 1 -> relPc = y.varint; 4 -> fn = y.string; 5 -> off = y.varint; 6 -> file = y.string } }
                        frames += String.format(Locale.US, "  %d %s +0x%x", frames.size, file.substringAfterLast('/').ifEmpty { "?" }, relPc) +
                            (if (fn.isNotEmpty()) " ($fn+$off)" else "")
                    }
                }
            }
            if (name.isNotEmpty()) frames.add(0, "  thread $tid \"$name\":")
        }
        return listOf(head) + frames
    }

    /** An ANR's text trace: the main thread's top 20 lines. Pure, for JUnit. */
    fun anrMain(trace: String): List<String> {
        val lines = trace.lines()
        val start = lines.indexOfFirst { it.startsWith("\"main\"") }.takeIf { it >= 0 } ?: return emptyList()
        val out = ArrayList<String>()
        out += "ANR, main thread: ${lines[start].take(160)}"
        for (line in lines.drop(start + 1)) {
            if (line.isBlank() || out.size > 20) break
            val t = line.trim()
            if (t.startsWith("at ") || t.startsWith("native:") || t.startsWith("- ")) out += "  ${t.take(200)}"
        }
        return out
    }

    /** A protobuf message read by hand: just what `tombstone` needs (varints, lengths; the rest skipped). */
    class Proto(private val b: ByteArray, private val from: Int = 0, private val to: Int = b.size) {
        class Value(private val b: ByteArray, val varint: Long, private val start: Int, private val end: Int) {
            val string: String get() = String(b, start, end - start)
            val message: Proto get() = Proto(b, start, end)
        }

        fun each(visit: (Int, Value) -> Unit) {
            var i = from
            fun varint(): Long { var r = 0L; var shift = 0; while (i < to) { val c = b[i++].toInt(); r = r or ((c and 0x7f).toLong() shl shift); if (c and 0x80 == 0) break; shift += 7 }; return r }
            while (i < to) {
                val key = varint(); val field = (key ushr 3).toInt()
                when ((key and 7).toInt()) {
                    0 -> visit(field, Value(b, varint(), 0, 0))
                    1 -> i += 8
                    2 -> { val n = varint().toInt(); if (n < 0 || i + n > to) return; visit(field, Value(b, 0, i, i + n)); i += n }
                    5 -> i += 4
                    else -> return
                }
            }
        }
    }
}

/** A cheap marker, written as a game starts and cleared as the play screen goes (Diagnostics): still
 *  there at the next launch, the run went while a game was playing, and that is said, with the game,
 *  the save it was restoring, Controls, when it began, whether the app was in front or away, and the
 *  reason Android gave for the app's process ending after it began. */
object LastSession {
    data class Marker(val game: String, val slot: Int?, val controls: String, val began: Long, val away: Long? = null) {
        val said: String get() = "$game (${slot?.let { "restoring save $it" } ?: "a new game"}, $controls)"
        fun json(): String = JSONObject().put("game", game).put("slot", slot ?: -1).put("controls", controls).put("began", began).put("away", away ?: 0).toString()
        companion object {
            fun of(s: String): Marker? = runCatching { JSONObject(s).let { o ->
                Marker(o.getString("game"), o.getInt("slot").takeIf { it >= 0 }, o.getString("controls"), o.getLong("began"), o.getLong("away").takeIf { it > 0 }) } }.getOrNull()
        }
    }

    @Volatile var file: File? = null

    /** A game started (ScummVMEngine.start): `slot`, the save it is restoring, null for a new game. */
    fun began(game: String, slot: Int?) {
        write(Marker(game, slot, Diagnostics.controlsSaid, System.currentTimeMillis()))
        AppLog.note("memory: as $game starts, ${Diagnostics.memorySaid()}")
    }

    /** The app left the front in play, or came back (PlayView). */
    fun away(isAway: Boolean) { read()?.let { write(it.copy(away = if (isAway) System.currentTimeMillis() else null)) } }

    /** The play screen went (PlayHost.dismiss): a clean leave. */
    fun left() { file?.takeIf { it.exists() }?.delete() }

    /** At launch: a marker still there is a run that ended in play, said and kept (Ends) with the app
     *  process's exit that followed its start, if Android gave one, then cleared; returned for the crash
     *  catch (a run that ended away never died loading a save: CrashCatch.atLaunch). */
    fun atLaunch(exits: List<Diagnostics.Exit>): Marker? {
        val m = read() ?: return null
        file?.delete()
        val reason = exits.lastOrNull { it.main && it.at >= m.began }
        Diagnostics.Ends.shared.add(listOf(ended(m, reason?.let { Diagnostics.reasonName(it.reason) })))
        return m
    }

    /** How the report says a marker found at launch, with the reason Android gave, if any. Pure, for JUnit. */
    fun ended(m: Marker, reason: String?): String {
        val where = m.away?.let { "away (in the background since ${Diagnostics.stamp(it)} UTC)" } ?: "in front"
        return "the last run ended without leaving cleanly while playing ${m.said}; the app was $where; the game began ${Diagnostics.stamp(m.began)} UTC" +
            (reason?.let { "; Android says: $it" } ?: "")
    }

    fun read(): Marker? = file?.takeIf { it.exists() }?.let { runCatching { Marker.of(it.readText()) }.getOrNull() }

    private fun write(m: Marker) {
        val f = file ?: return
        runCatching { f.parentFile?.mkdirs(); val t = File(f.parentFile, f.name + ".tmp"); t.writeText(m.json()); t.renameTo(f) }
    }
}

