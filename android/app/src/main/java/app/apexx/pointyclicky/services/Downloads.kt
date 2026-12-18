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
    /** A Windows installer's .bin parts or a cue sheet's files, picked with it (Check a folder). */
    val parts: List<Uri> = emptyList(),
    /** Loose game files picked together: one row, one game (Check a folder). */
    val files: List<Uri> = emptyList(),
) {
    /** What a file is: GOG's Mac installer (.pkg), its Windows one (an Inno Setup .exe, perhaps
     *  with .bin parts beside it) or its Linux one (.sh), or a disc image (DiscImage: an .iso, a
     *  cue sheet with its files, a raw image). */
    enum class Kind(val label: String) { Pkg("Mac installer"), Windows("Windows installer"), Linux("Linux installer"), Disc("disc image"), Zip("zip"), Folder("folder"), Other("file") }
    val id: String get() = name
    val sizeLabel: String get() = Format.bytes(bytes)
    /** A file still landing: what's here so far, never a percentage (14 Nov 2026). */
    val arrivingLabel: String get() = if (growing) "$sizeLabel so far" else sizeLabel
}

object Downloads {
    private const val TAKEN_KEY = "downloadsTaken"

    /** iOS forgets its watched folder; Android has none to forget, only what was taken. */
    fun forget() { Prefs.remove(TAKEN_KEY) }

    /** `disc`: a disc image, by its name or (a .bin) its bytes. */
    fun kind(name: String, isDir: Boolean, disc: Boolean = false): DownloadCandidate.Kind = when {
        isDir -> DownloadCandidate.Kind.Folder
        else -> when (name.substringAfterLast('.', "").lowercase()) {
            "zip" -> DownloadCandidate.Kind.Zip; "pkg" -> DownloadCandidate.Kind.Pkg
            "exe" -> DownloadCandidate.Kind.Windows; "sh" -> DownloadCandidate.Kind.Linux
            else -> if (disc) DownloadCandidate.Kind.Disc else DownloadCandidate.Kind.Other
        }
    }

    /** One picked file or folder, named in our terms: what it is, which game it sounds like,
     *  how big, whether it's still arriving. Unpacks nothing (a .bin's first bytes are read for
     *  what it is, an .exe's for whether it's an installer). Null for a file of no kind we read (a Windows installer's .bin parts go
     *  with its .exe). */
    fun describe(d: DocumentFile, parts: List<DocumentFile> = emptyList()): DownloadCandidate? {
        val name = d.name ?: return null
        val isDir = d.isDirectory
        val ext = name.substringAfterLast('.', "").lowercase()
        // A disc image by its name. A .bin is one only if its bytes say so (two short reads),
        // since a Windows installer's .bin parts go with its .exe.
        val disc = !isDir && if (ext == "bin") DiscImage.sniff(Saf.source(d.uri)) != DiscImage.Kind.None else ext in DiscImage.read + DiscImage.unread
        // Written to in the last few seconds: it may still be landing.
        val modified = Instant.ofEpochMilli((listOf(d) + parts).maxOf { it.lastModified() })
        val growing = System.currentTimeMillis() - modified.toEpochMilli() < 4000
        var kind = kind(name, isDir, disc)
        // An .exe is an installer only if its bytes can be one (GOG's are Inno Setup's): a game's
        // own programs (King's Quest VII's SIERRA.EXE and INSTALL.EXE) are its files, not rows, so
        // the folder they sit in is offered whole. One still landing is taken at its name.
        if (kind == DownloadCandidate.Kind.Windows && !growing && InnoSetup.ruledOut(Saf.source(d.uri))) kind = DownloadCandidate.Kind.Other
        if (kind == DownloadCandidate.Kind.Other) return null
        val bytes = (if (isDir) Saf.size(d) else d.length()) + parts.sumOf { it.length() }
        return DownloadCandidate(d.uri, name, bytes, kind, guess(name), growing, modified, parts = parts.map { it.uri })
    }

    /** A Windows installer's .bin part, by the two files' names: "setup_x.exe" → "setup_x-1.bin",
     *  "setup_x-2.bin", … The one rule, wherever the parts are looked for (the folder beside it,
     *  a pick in the system's picker, a zip's entries). */
    fun isPart(name: String, exe: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".bin") && n.startsWith(exe.lowercase().substringBeforeLast('.') + "-")
    }

    /** The .bin parts beside a Windows installer. */
    fun parts(exe: File): List<File> =
        (exe.parentFile?.listFiles() ?: emptyArray()).filter { isPart(it.name, exe.name) }.sortedBy { it.name }

    /** The player deleted a file from a list (a picked file they let us write to), with an
     *  installer's parts or a cue sheet's files. */
    fun delete(c: DownloadCandidate) {
        for (u in c.parts + (c.files.ifEmpty { listOf(c.uri) })) runCatching { Saf.doc(u)?.delete() }
    }

    /** Which game a file name is talking about: GOG names its downloads after the game. Sequels
     *  share their other words, so numbers decide (see Downloads.swift). Plain digits alone can be
     *  a version ("_1_4_"), so they never rule a game out, and a dotted version ("2.00b") is no
     *  number at all. A number is never a match on its own, nor is a little word ("the"): King's
     *  Quest VII (2.00b) was Broken Sword II by its "the" and its version's 2 (12 Dec 2026). No game
     *  is the answer for a game we don't play. The cases: content/guess-cases.json (GameSearchTest,
     *  against the checkout's game list: `among`, as iOS's MatcherTest gives it). */
    fun guess(name: String, among: List<Game> = Catalog.all): Game? {
        val n = parse(name)
        var best: Pair<Game, Int>? = null
        for (game in among) {
            val t = parse(game.title)
            val titleNumber = t.second.firstOrNull()
            if (titleNumber != null && titleNumber !in n.second) continue
            if (titleNumber == null && n.third) continue
            val words = t.first.filter { it.length > 2 && it !in little }.toSet()
            val shared = n.first.intersect(words).size
            if (shared == 0) continue
            // The number counts as a matching word ("Discworld 2" is Discworld II).
            val hit = shared + if (titleNumber != null) 1 else 0
            if (!(hit >= 2 || words.size == 1)) continue
            val score = hit * 10 + if (titleNumber != null) 5 else 0
            if (best == null || score > best.second) best = game to score
        }
        return best?.first
    }

    /** Words in every other title, never a match. */
    private val little = setOf("the", "and", "for", "with")

    /** A name's words (lowercased, split where letters meet digits), the sequel numbers among
     *  them, and whether it spells a roman numeral ("V" only on its own: "v2" is a version). */
    private fun parse(name: String): Triple<Set<String>, Set<Int>, Boolean> {
        val romans = mapOf("ii" to 2, "iii" to 3, "iv" to 4, "v" to 5, "vi" to 6, "vii" to 7)
        val words = HashSet<String>(); val numbers = LinkedHashSet<Int>(); var roman = false
        val unversioned = name.lowercase().replace(Regex("\\d+(\\.\\d+)+"), " ")
        for (chunk in unversioned.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }) {
            val pieces = ArrayList<String>(); val piece = StringBuilder()
            for (ch in chunk) {
                if (piece.isNotEmpty() && piece.last().isDigit() != ch.isDigit()) { pieces += piece.toString(); piece.clear() }
                piece.append(ch)
            }
            pieces += piece.toString()
            pieces.forEachIndexed { i, w ->
                val r = romans[w]
                if (r != null && (w != "v" || pieces.size == 1)) { numbers += r; roman = true }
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
