// Twin: AppLog.swift
package app.apexx.pointyclicky.services

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import app.apexx.pointyclicky.engine.PTScummVM
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The app's own diagnostic lines, kept (24 Dec 2026): every line the app writes for
 *  itself goes through `AppLog.note` / `AppLog.warn` (Kotlin) or the bridge's Platform::log
 *  (pt_jni.cpp, through `PTScummVM.logSink`), which says it to logcat as `Log` did, scrubs it, and
 *  keeps it in a ring on disk: the last `KEEP` lines of the last `WINDOW_MS`, whichever is less, in
 *  the app's cache folder (never backed up). Nothing leaves the phone by itself: only Setup's
 *  "Something wrong? Tell us", its log ticked (ProblemReport), sends it, scrubbed again, after the
 *  player has seen exactly what goes. ScummVM's warnings come too, through the bridge's gate (pt_host.h,
 *  WarningGate: so many a session and no more), its debug lines never; the store
 *  process's lines stay its own (`:store` can't reach the app's process: DECISIONS.md, 24 Dec 2026). */
class AppLog(private val file: File) {
    private val lock = Any()
    private val ring = ArrayList<String>()
    private var loaded = false
    private var written = 0
    private val typedTexts = ArrayList<String>()
    private var device: String? = null
    /** The last kept line's text (no stamp), and how many times since it came again. */
    private var lastText = ""
    private var repeats = 0
    private var repeatedAt = 0L

    /** A line said and kept (`now`: for the tests). `level`: logcat's, and nothing else. */
    fun add(line: String, now: Long = System.currentTimeMillis(), level: Int = Log.INFO, error: Throwable? = null) {
        val tag = line.substringBefore(':')
        runCatching { if (error != null) Log.println(level, tag.take(23), line.substringAfter(": ") + "\n" + Log.getStackTraceString(error)) else Log.println(level, tag.take(23), line.substringAfter(": ")) }
        if (tag in UNKEPT) return
        synchronized(lock) {
            loadIfNeeded(now)
            val clean = Scrub.text(line.take(LINE_MAX), secrets()).replace("\n", " ⏎ ")
            // The same line again (the hint reader's every two seconds): counted, not kept, so the ring
            // holds hours rather than minutes; said as one line when another comes, or every `REPEATS_SAID`.
            if (clean == lastText) {
                repeats += 1; repeatedAt = now
                if (repeats >= REPEATS_SAID) keepRepeats()
                return
            }
            keepRepeats()
            lastText = clean
            keep("${stamp(now)} $clean")
        }
    }

    private fun keepRepeats() {
        if (repeats == 0) return
        keep("${stamp(repeatedAt)} ${repeatsLine(repeats)}")
        repeats = 0
    }

    private fun keep(kept: String) {
        ring += kept
        if (ring.size > KEEP) ring.subList(0, ring.size - KEEP).clear()
        append(kept)
    }

    fun current(now: Long = System.currentTimeMillis()): List<String> = synchronized(lock) {
        loadIfNeeded(now)
        val since = stamp(now - WINDOW_MS)
        val s = secrets()
        val pending = if (repeats > 0) listOf("${stamp(repeatedAt)} ${repeatsLine(repeats)}") else emptyList()
        (ring + pending).filter { it >= since }.map { Scrub.text(it, s) }
    }

    /** Lines from elsewhere in a report (its head, Diagnostics) scrubbed as the kept lines are. */
    fun scrub(lines: List<String>): List<String> = synchronized(lock) { val s = secrets(); lines.map { Scrub.text(it, s) } }

    /** Last time's lines, those still in the window (the stamp sorts as text). */
    private fun loadIfNeeded(now: Long) {
        if (loaded) return
        loaded = true
        val since = stamp(now - WINDOW_MS)
        val old = runCatching { file.readLines() }.getOrDefault(emptyList()).filter { it.isNotEmpty() }
        ring.clear(); ring += old.filter { it >= since }.takeLast(KEEP)
        rewrite()
    }

    /** One line onto the file; past the ring's size in appends, the file is written again from the ring. */
    private fun append(line: String) {
        written += 1
        if (written >= KEEP || !file.exists()) { rewrite(); return }
        runCatching { FileOutputStream(file, true).use { it.write((line + "\n").toByteArray()) } }
    }

    private fun rewrite() {
        written = 0
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(ring.joinToString("") { it + "\n" })
            temp.renameTo(file)
        }
    }

    /** What's taken out by name: the GOG account's name, the phone's own name (when it isn't just
     *  its model), and what was typed this run. Called inside the lock. */
    private fun secrets(): List<Scrub.Secret> {
        val out = typedTexts.map { Scrub.Secret(it, "[typed]") }.toMutableList()
        runCatching { Prefs.string(GOGAccount.NAME_KEY) }.getOrNull()?.let { out += Scrub.Secret(it, "[gog name]") }
        device?.let { out += Scrub.Secret(it, "[device]") }
        return out
    }

    private fun typedNow(text: String) = synchronized(lock) {
        typedTexts.removeAll { it == text }
        // A search typed letter by letter is one search: the longer of the two is kept.
        val last = typedTexts.lastOrNull()
        if (last != null && (last.startsWith(text) || text.startsWith(last))) typedTexts[typedTexts.size - 1] = if (text.length > last.length) text else last
        else typedTexts += text
        if (typedTexts.size > 20) typedTexts.removeAt(0)
    }

    companion object {
        /** At most this many lines, and none older than `WINDOW_MS`. */
        const val KEEP = 500
        const val WINDOW_MS = 24L * 3600 * 1000
        /** A line longer than this is cut (one line never pushes the rest out). */
        const val LINE_MAX = 600
        /** A run of the same line is said once in this many. */
        const val REPEATS_SAID = 100
        fun repeatsLine(n: Int) = "(the line before, $n more time${if (n == 1) "" else "s"} to here)"
        /** Lines never kept, only said: what was typed key by key, and the dev rigs' floods. */
        val UNKEPT = setOf("type", "type-steps", "pinch", "pointer", "mouse step")

        @Volatile private var kept: AppLog? = null
        /** The app's own ring, once `start` has named its file; lines before that are only said. */
        private val shared: AppLog? get() = kept

        /** A line, "tag: what happened" (iOS's NSLog lines, word for word where they're twins). */
        fun note(line: String) { shared?.add(line) ?: runCatching { Log.i(line.substringBefore(':').take(23), line.substringAfter(": ")) } }
        /** The same as two pieces, as logcat had them (`Log.i(tag, message)`). */
        fun note(tag: String, message: String) = note("$tag: $message")
        /** Something that went wrong (logcat's warning or error level); kept the same way. */
        fun warn(tag: String, message: String, error: Throwable? = null, level: Int = Log.WARN) {
            val line = "$tag: $message" + (error?.let { ": $it" } ?: "")
            shared?.add(line, level = level, error = error) ?: runCatching { Log.println(level, tag.take(23), line.substringAfter(": ")) }
        }
        /** The same at logcat's error level. */
        fun error(tag: String, message: String, error: Throwable? = null) = warn(tag, message, error, Log.ERROR)

        /** Something the player typed (the type box's Send, the Games search): scrubbed from every
         *  line while the app runs, and never written down anywhere itself. */
        fun typed(text: String) {
            val t = text.trim()
            if (t.length < Scrub.SHORTEST) return
            shared?.typedNow(t)
        }

        /** From the first moment (PointyClickyApp.onCreate): the ring's file, the bridge's lines,
         *  and the phone's own name, read once. */
        fun start(context: Context) {
            val log = AppLog(File(context.cacheDir, "AppLog/log.txt"))
            val name = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            log.device = name?.takeIf { it.isNotBlank() && it != Build.MODEL }
            kept = log
            PTScummVM.logSink = { line -> log.add(line) }
        }

        /** The lines kept, oldest first, scrubbed again with everything known now. */
        fun lines(): List<String> = shared?.current() ?: emptyList()
        /** Lines from elsewhere in a report (its head, Diagnostics) scrubbed as the kept lines are. */
        fun scrubbed(lines: List<String>): List<String> = shared?.scrub(lines) ?: lines.map { Scrub.text(it, emptyList()) }

        private fun stamp(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
    }
}

/** What never leaves the phone in a problem report, taken out of every line: emails, the GOG
 *  name, anything typed, the phone's name, a link's query (its tokens), long tokens, and the
 *  app's own folders on this phone. Pure, for JUnit (the twin of iOS's `-sync-test` section 15). */
object Scrub {
    data class Secret(val text: String, val label: String)
    /** Shorter typed words are left (taking "go" out of every line would say nothing and mangle the rest). */
    const val SHORTEST = 3

    fun text(line: String, secrets: List<Secret>): String {
        var s = line
        for (secret in secrets.sortedByDescending { it.text.length }) {
            if (secret.text.length >= SHORTEST) s = s.replace(secret.text, secret.label, ignoreCase = true)
        }
        for ((pattern, with) in rules) s = pattern.replace(s, with)
        return s
    }

    /** In order: links keep scheme, host and path; then addresses, bearer tokens, `key=value`
     *  secrets, this phone's own folders (iOS's twins, then Android's: the app's private and
     *  external folders, "~"), and long mixed-case tokens (a path is never one: no `/`). */
    private val rules: List<Pair<Regex, String>> = listOf(
        Regex("""(https?://[^\s?#"'<>]+)[?#][^\s"'<>]*""") to "\$1?[…]",
        Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""") to "[email]",
        Regex("""(?i)\b(bearer)\s+[^\s,;)]+""") to "\$1 [token]",
        Regex("""(?i)\b(token|access_token|refresh_token|code|key|secret|password|auth|session_id)=[^\s&,;)]+""") to "\$1=[…]",
        Regex("""/(?:private/)?var/mobile/Containers/(?:Data|Shared/AppGroup)/(?:Application/)?[0-9A-Fa-f\-]{36}""") to "~",
        Regex("""/Users/[^/\s]+/Library/Developer/CoreSimulator/Devices/[0-9A-Fa-f\-]{36}/data/Containers/Data/Application/[0-9A-Fa-f\-]{36}""") to "~",
        Regex("""/Users/[^/\s]+/""") to "/Users/[me]/",
        Regex("""/data/(?:user/\d+|data)/app\.apexx\.pointyclicky(?:\.debug)?""") to "~",
        Regex("""/storage/emulated/\d+/Android/data/app\.apexx\.pointyclicky(?:\.debug)?""") to "~",
        Regex("""(?=[A-Za-z0-9+=_\-]*[0-9])(?=[A-Za-z0-9+=_\-]*[A-Z])(?=[A-Za-z0-9+=_\-]*[a-z])[A-Za-z0-9+=_\-]{32,}""") to "[token]",
    )
}
