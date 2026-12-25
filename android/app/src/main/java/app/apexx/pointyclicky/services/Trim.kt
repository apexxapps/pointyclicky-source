// Twin: Trim.swift
package app.apexx.pointyclicky.services

import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Paths
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/** A phone holds only the files PointyClicky plays, whatever route a game came in by ( *  11 Nov 2026). Two rules, run on every import (Installer.place) and once on games already
 *  installed: 1. junk for every game (the table below); 2. the game's `keep` list (globs, any
 *  case, relative to the game's root; the FIRST pattern is the anchor that says which folder is
 *  the root). Never removed: the signature and required files, MT-32 ROMs, and files an engine
 *  reads that look like junk. 3. A Double Fine pack (`Pack`: Day of the Tentacle's, Monkey Island 1 and 2's) is cut
 *  after the last entry ScummVM reads. 4. The game's manual, a PDF the junk rule would take, stays
 *  beside it as Manual.pdf (`manual`), for the manual reader. */
object Trim {
    object Junk {
        val folders = setOf("__macosx", "__redist", "__support", "__installer", "dosbox", "commonappdata")
        val files = listOf(
            "._*", ".ds_store", "thumbs.db", "desktop.ini",
            "goggame-*", "goggame.sdb", "webcache.zip", "gog.ico", "support.ico", "unins000.*", "unins*.exe", "unins*.dat",
            "dosbox*.conf", "*.lnk", "*.url",
            "configfile", "scummvm.ini",
            "*.exe", "*.dll", "*.ocx",
            "*.ico", "*.icns",
            "*.pdf", "*.htm", "*.html", "*.chm",
        )
        val engineReads = setOf(
            "gfupd101.exe", "game.exe", "game.dll", "sky.exe", "dreamweb.exe", "cursor.dll", "cursor32.dll",
            "95blade.dll", "sciwv.exe", "pengin16.dll", "loom.exe", "the dig.exe", "dott.exe",
            "indiana jones and the fate of atlantis.exe", "indiana jones and the last crusade.exe",
            "monkey4.exe", "riven.exe",
        )
    }

    // MARK: Matching

    /** A glob as a regular expression: `**` / any folders (or none), `**` anything, `*` and `?`
     *  within a name. */
    fun regex(glob: String): Regex {
        val out = StringBuilder("^"); val c = glob.lowercase(); var i = 0
        while (i < c.length) {
            val ch = c[i]
            if (ch == '*') {
                if (i + 1 < c.length && c[i + 1] == '*') {
                    if (i + 2 < c.length && c[i + 2] == '/') { out.append("(?:.*/)?"); i += 3 } else { out.append(".*"); i += 2 }
                    continue
                }
                out.append("[^/]*")
            } else if (ch == '?') out.append("[^/]")
            else out.append(Regex.escape(ch.toString()))
            i++
        }
        return Regex(out.append("$").toString())
    }

    private val regexes = ConcurrentHashMap<String, Regex>()

    /** Whether a path (relative, `/`-separated) matches a pattern; `a|b` matches either. */
    fun matches(path: String, pattern: String): Boolean {
        val p = path.lowercase()
        return pattern.split("|").any { alt -> regexes.getOrPut(alt) { regex(alt) }.matches(p) }
    }

    /** Junk by the table (a path relative to anything). */
    fun isJunk(path: String): Boolean {
        val parts = path.lowercase().split("/").filter { it.isNotEmpty() }
        val name = parts.lastOrNull() ?: return false
        if (parts.dropLast(1).any { it in Junk.folders }) return true
        if (name in Junk.engineReads) return false
        return Junk.files.any { matches(name, it) }
    }

    /** The game's root inside a set of paths: the folder holding the anchor, shallowest first,
     *  alternatives in order. "" is the top; null when no path matches. */
    fun root(paths: List<String>, anchor: String): String? {
        for (alt in anchor.split("|")) {
            var best: String? = null
            for (path in paths) {
                var prefix = ""; var rest = path
                while (true) {
                    if (matches(rest, alt) && (best == null || prefix.length < best.length)) best = prefix
                    val slash = rest.indexOf('/')
                    if (slash < 0) break
                    prefix += rest.substring(0, slash + 1)
                    rest = rest.substring(slash + 1)
                }
            }
            if (best != null) return best
        }
        return null
    }

    /** Names never removed for this game. */
    fun protectedNames(game: Game): Set<String> {
        val names = game.signatureFiles.map { it.lowercase() }.toMutableSet()
        names += game.addons.map { it.file.lowercase() }
        for (need in game.required) for (n in need.split("|")) names += n.lowercase()
        return names + MT32.romNames
    }

    // MARK: The manual

    /** The game's own manual, kept beside it as `Manual.pdf` (the manual reader, 24 Dec 2026), the
     *  one PDF the junk rule spares: of a copy's PDFs, never a readme, licence or copy-protection
     *  sheet, the one named as a manual (the largest such), else the largest. `sizes` by path (a
     *  path without one counts as nothing). Null when there's none. */
    fun manual(paths: List<String>, sizes: Map<String, Long> = emptyMap()): String? {
        fun name(p: String) = p.substringAfterLast('/').lowercase()
        val pdfs = paths.filter { p ->
            val n = name(p)
            n.endsWith(".pdf") && !n.startsWith(".") && notManual.none { n.contains(it) }
        }
        val named = pdfs.filter { name(it).contains("manual") }
        // The largest; between equals, the first by name (iOS: max of (size, path) with the path reversed).
        return (named.ifEmpty { pdfs }).maxWithOrNull(compareBy<String> { sizes[it] ?: 0L }.thenByDescending { it })
    }
    /** Words in a PDF's name that say it isn't the manual. */
    val notManual = listOf("readme", "read me", "licen", "eula", "terms", "agreement", "protect", "warranty")
    /** The manual's name beside the game, where Manual.url looks after our own collection's. */
    const val MANUAL_NAME = "Manual.pdf"
    /** The name a manual passes through on its way to `MANUAL_NAME` (never a manual itself: a dot file). */
    const val MANUAL_PASSING = ".manual-moving.pdf"

    /** Which of these paths a game keeps, and the root its keep list found ("" the top). The game's
     *  manual stays too, where it sits inside the root (`manual`). */
    fun kept(paths: List<String>, game: Game, sizes: Map<String, Long> = emptyMap()): Pair<List<String>, String?> {
        val safe = protectedNames(game)
        val root = game.keep.firstOrNull()?.let { root(paths, it) }
        val manual = manual(paths.filter { p -> root?.let { p.startsWith(it) } ?: true }, sizes)
        val keep = paths.filter { path ->
            if (path == manual) return@filter true
            val name = path.substringAfterLast('/').lowercase()
            val rel = root?.let { if (path.startsWith(it)) path.drop(it.length) else null }
            // Protected, except a copy in a folder under the root (another language's simon2.gme).
            if (name in safe && rel?.contains("/") != true) return@filter true
            if (isJunk(path)) return@filter false
            if (root == null) return@filter true
            if (rel == null) return@filter false
            game.keep.any { matches(rel, it) }
        }
        return keep to root
    }

    // MARK: On disk

    data class Result(val removed: MutableList<String> = ArrayList(), var bytes: Long = 0)

    /** Removes everything in a game's folder it doesn't keep, then the folders left empty. */
    fun trim(folder: File, game: Game): Result {
        val files = HashMap<String, Long>(); val dirs = ArrayList<String>()
        val base = folder.canonicalFile
        for (f in base.walkTopDown().drop(1)) {
            val rel = f.relativeTo(base).path
            if (f.isDirectory && !java.nio.file.Files.isSymbolicLink(f.toPath())) dirs += rel else files[rel] = f.length()
        }
        val kept = kept(files.keys.toList(), game, files).first
        val keep = kept.toMutableSet()
        // The manual, beside the game under the one name the reader looks for (Manual.url), exactly:
        // Android's disk minds case. Through a passing name, as iOS (whose Mac disk doesn't), so
        // manual.pdf and Manual.pdf are never taken for two files and the one moving removed.
        manual(kept, files)?.takeIf { it != MANUAL_NAME }?.let { manual ->
            val to = File(base, MANUAL_NAME); val passing = File(base, MANUAL_PASSING)
            if (File(base, manual).renameTo(passing)) {
                to.delete()
                if (passing.renameTo(to)) {
                    keep -= manual; keep -= MANUAL_NAME; keep += MANUAL_NAME
                    files.remove(MANUAL_NAME); files[MANUAL_NAME] = files.remove(manual) ?: 0L
                } else passing.renameTo(File(base, manual))
            }
        }
        // Another ScummVM's settings under the game's own name (GOG's Mac wrapper leaves samnmax.ini).
        for (rel in keep.toList()) if (rel.lowercase().endsWith(".ini") && (files[rel] ?: 0) < 65_536) {
            val head = runCatching { File(base, rel).inputStream().use { it.readExactly(16) } }.getOrNull()
            if (head != null && String(head).startsWith("[scummvm]")) keep -= rel
        }
        // MT-32 ROMs under any name, or split chip dumps: told by their fingerprints.
        for ((rel, size) in files) if (rel !in keep && MT32.recognise(File(base, rel), size) != null) keep += rel
        val out = Result()
        for ((rel, size) in files) if (rel !in keep && File(base, rel).delete()) { out.removed += rel; out.bytes += size }
        for (rel in keep) Pack.files[rel.substringAfterLast('/').lowercase()]?.let { out.bytes += Pack.cut(File(base, rel), it) }
        // Deepest first, so a folder whose folders went goes too.
        for (rel in dirs.sortedByDescending { it.length }) { val d = File(base, rel); if (d.list()?.isEmpty() == true) d.delete() }
        if (out.removed.isNotEmpty()) AppLog.note("trim", "${game.id} dropped ${out.removed.size} files, ${out.bytes / 1_000_000} MB")
        return out
    }

    // MARK: Packs

    /** The Special Editions' packs, cut after the last entry ScummVM reads (12 Nov 2026:
     *  only if every player's copy is cut the same way). A pack holds the classic game (and Day of
     *  the Tentacle's remastered audio, which ScummVM plays) and the remaster's own art, which it
     *  never reads; the cut point comes from the pack's own index, the same for every copy, and
     *  never reaches into the first megabyte (detection's md5). Measured on GOG's packs (recce
     *  6 Dec 2026): tenta.cle loses 328 MB of 2,729 MB, monkey2.pak 496 MB of 506 MB, Monkey1.pak
     *  213 MB of 1,243 MB (the Monkey Islands' speech is in audio/, beside the pack). `Ft` (Full
     *  Throttle's pack) is read but cut nowhere yet: the studio's call. */
    object Pack {
        enum class Layout { Dott, Ft }
        val files = mapOf("tenta.cle" to Layout.Dott, "monkey1.pak" to Layout.Dott, "monkey2.pak" to Layout.Dott)
        val read = listOf("classic/", "maniac/", "data/", "video/", "audio/", "en/data/", "en/video/")

        fun end(file: File, layout: Layout): Long? = runCatching {
            RandomAccessFile(file, "r").use { h ->
                val head = ByteArray(36)
                if (h.read(head) != 36 || String(head, 0, 4) != "KAPL") return null
                val ft = layout == Layout.Ft
                val entries = Blob.le(head, if (ft) 8 else 12, 4).toInt(); val names = Blob.le(head, 16, 4).toInt()
                val data = Blob.le(head, 20, 4); val length = Blob.le(head, 28, 4).toInt()
                val record = if (ft) 24 else 20
                if (length <= 0 || length % record != 0 || names <= entries || names >= data || data >= 64L shl 20) return null
                val index = ByteArray(length); h.seek(entries.toLong()); if (h.read(index) != length) return null
                val nb = ByteArray((data - names).toInt()); h.seek(names.toLong()); if (h.read(nb) != nb.size) return null
                var last = 0L; var at = 0
                for (i in 0 until length / record) {
                    val o = i * record
                    val start = if (ft) Blob.le(index, o, 8) else Blob.le(index, o, 4)
                    val size = Blob.le(index, o + if (ft) 12 else 8, 4)
                    val zero = (at until nb.size).firstOrNull { nb[it] == 0.toByte() } ?: return null
                    val name = String(nb, at, zero - at).lowercase()
                    at = zero + 1
                    if (read.any { name.startsWith(it) }) last = maxOf(last, data + start + size)
                }
                if (last > 0) last else null
            }
        }.getOrNull()

        fun cut(file: File, layout: Layout): Long {
            val end = end(file, layout) ?: return 0
            val size = file.length()
            if (end < (1L shl 20) || size <= end) return 0
            return runCatching { RandomAccessFile(file, "rw").use { it.setLength(end) }; AppLog.note("trim", "${file.name} cut, ${size - end} bytes"); size - end }.getOrDefault(0)
        }
    }

    /** The rules a game was last trimmed by: when they change (a new keep list, more junk, a pack
     *  cut), installed games are trimmed again, once. */
    const val VERSION = 4
    fun stamp(game: Game) = "$VERSION\n" + game.keep.joinToString("\n")
    private fun key(game: Game) = "trimmed." + game.id

    /** An installed game, trimmed if the rules changed since it last was. */
    fun onceForInstalled(game: Game) {
        val stamp = stamp(game)
        if (Prefs.string(key(game)) == stamp) return
        trim(Paths.game(game), game)
        Prefs.set(key(game), stamp)
    }

    /** Just trimmed on import: no need to again at launch. */
    fun noteTrimmed(game: Game) = Prefs.set(key(game), stamp(game))
}
