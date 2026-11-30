// Twin: Downloads.swift. iOS watches the player's Downloads folder (a security-scoped bookmark);
// Android can't be granted the Download folder's root (11+), so there is no watch here
// (android/DECISIONS.md, Q5: "download, then pick the file"). What carries across: what a file
// is, which game its name speaks of, a Windows installer's parts, and the rows Check a folder
// shows (FolderCheck).
package app.apexx.pointyclicky.services

import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import java.io.File
import java.time.Instant

/** Twin: Downloads.Candidate: a file or folder that may be a game. */
data class DownloadCandidate(
    val uri: Uri, val name: String, val bytes: Long, val kind: Kind, val game: Game?, val growing: Boolean, val modified: Instant,
    /** A Windows installer's .bin parts, picked with it (Check a folder). */
    val parts: List<Uri> = emptyList(),
    /** Loose game files picked together: one row, one game (Check a folder). */
    val files: List<Uri> = emptyList(),
) {
    enum class Kind(val label: String) { Pkg("Mac installer"), Windows("Windows installer"), Linux("Linux installer"), Zip("zip"), Folder("folder"), Other("file") }
    val id: String get() = name
    val sizeLabel: String get() = Format.bytes(bytes)
    /** A file still landing: what's here so far, never a percentage (14 Nov 2026). */
    val arrivingLabel: String get() = if (growing) "$sizeLabel so far" else sizeLabel
}

object Downloads {
    private const val TAKEN_KEY = "downloadsTaken"

    /** iOS forgets its watched folder; Android has none to forget, only what was taken. */
    fun forget() { Prefs.remove(TAKEN_KEY) }

    fun kind(name: String, isDir: Boolean): DownloadCandidate.Kind = when {
        isDir -> DownloadCandidate.Kind.Folder
        else -> when (name.substringAfterLast('.', "").lowercase()) {
            "zip" -> DownloadCandidate.Kind.Zip; "pkg" -> DownloadCandidate.Kind.Pkg
            "exe" -> DownloadCandidate.Kind.Windows; "sh" -> DownloadCandidate.Kind.Linux
            else -> DownloadCandidate.Kind.Other
        }
    }

    /** One picked file or folder, named in our terms: what it is, which game it sounds like,
     *  how big, whether it's still arriving. Opens nothing. Null for a file of no kind we read
     *  (a Windows installer's .bin parts go with its .exe). */
    fun describe(d: DocumentFile, parts: List<DocumentFile> = emptyList()): DownloadCandidate? {
        val name = d.name ?: return null
        val kind = kind(name, d.isDirectory)
        if (kind == DownloadCandidate.Kind.Other) return null
        val bytes = (if (d.isDirectory) Saf.size(d) else d.length()) + parts.sumOf { it.length() }
        // Written to in the last few seconds: it may still be landing.
        val modified = Instant.ofEpochMilli((listOf(d) + parts).maxOf { it.lastModified() })
        val growing = System.currentTimeMillis() - modified.toEpochMilli() < 4000
        return DownloadCandidate(d.uri, name, bytes, kind, guess(name), growing, modified, parts = parts.map { it.uri })
    }

    /** The .bin parts beside a Windows installer: "setup_x.exe" → "setup_x-1.bin", … */
    fun parts(exe: File): List<File> {
        val stem = exe.nameWithoutExtension.lowercase() + "-"
        return (exe.parentFile?.listFiles() ?: emptyArray())
            .filter { it.name.lowercase().startsWith(stem) && it.name.lowercase().endsWith(".bin") }.sortedBy { it.name }
    }

    /** The player deleted a file from a list (a picked file they let us write to). */
    fun delete(c: DownloadCandidate) {
        for (u in c.parts + (c.files.ifEmpty { listOf(c.uri) })) runCatching { Saf.doc(u)?.delete() }
    }

    /** Which game a file name is talking about: GOG names its downloads after the game. Sequels
     *  share their other words, so numbers decide (see Downloads.swift). */
    fun guess(name: String): Game? {
        val n = parse(name)
        var best: Pair<Game, Int>? = null
        for (game in Catalog.all) {
            val t = parse(game.title)
            val titleNumber = t.second.firstOrNull()
            if (titleNumber != null && titleNumber !in n.second) continue
            if (titleNumber == null && n.third) continue
            val words = t.first.filter { it.length > 2 }.toSet()
            // The number counts as a matching word ("Discworld 2" is Discworld II).
            val hit = n.first.intersect(words).size + if (titleNumber != null) 1 else 0
            if (!(hit >= 2 || (hit == 1 && words.size == 1))) continue
            val score = hit * 10 + if (titleNumber != null) 5 else 0
            if (best == null || score > best.second) best = game to score
        }
        return best?.first
    }

    /** A name's words (lowercased, split where letters meet digits), the sequel numbers among
     *  them, and whether it spells a roman numeral. */
    private fun parse(name: String): Triple<Set<String>, Set<Int>, Boolean> {
        val romans = mapOf("ii" to 2, "iii" to 3, "iv" to 4, "vi" to 6, "vii" to 7)
        val words = HashSet<String>(); val numbers = LinkedHashSet<Int>(); var roman = false
        for (chunk in name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }) {
            val pieces = ArrayList<String>(); val piece = StringBuilder()
            for (ch in chunk) {
                if (piece.isNotEmpty() && piece.last().isDigit() != ch.isDigit()) { pieces += piece.toString(); piece.clear() }
                piece.append(ch)
            }
            pieces += piece.toString()
            pieces.forEachIndexed { i, w ->
                val r = romans[w]
                if (r != null) { numbers += r; roman = true }
                else if (w.all { it.isDigit() }) {
                    val d = w.toIntOrNull()
                    // "v2" is a version, not a sequel.
                    if (d != null && d in 2..7 && !(i > 0 && pieces[i - 1] == "v")) numbers += d
                } else words += w
            }
        }
        return Triple(words, numbers, roman)
    }
}
