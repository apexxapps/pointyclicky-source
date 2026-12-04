// Twin: FolderCheck.swift. The picker is Android's (Twin's mapping: SAF's OPEN_DOCUMENT_TREE for
// a folder, OPEN_DOCUMENT with several for files); what was picked comes in as content URIs.
package app.apexx.pointyclicky.services

import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Toast
import java.time.Instant

/** Check a folder (Add › Got the files?): whatever the player picked, as rows to tick. A folder
 *  is looked inside: its zips, installers and game folders, each a row. A folder that is itself
 *  a game is one row. Picked files are rows of their own; a game's loose files picked together
 *  are one row. A disc image is one row with the files it goes with (a cue sheet's .bin). Nothing
 *  is unpacked to build the list (a cue sheet is read for the files it names, a .bin's first
 *  bytes for what it is); the game's own files decide on import. */
object FolderCheck {
    /** What the picker offers: any file (a game's own files have no type of their own). */
    val pickable = arrayOf("*/*")

    /** The rows for what was picked. Directory listings and a shallow look for a game's
     *  signature files. */
    fun scan(picked: List<Uri>): List<DownloadCandidate> {
        val rows = ArrayList<DownloadCandidate>(); val loose = ArrayList<DocumentFile>()
        val docs = picked.mapNotNull(Saf::doc)
        val claimed = withImages(docs)
        for (d in docs) {
            if (d.uri in claimed) continue
            val name = d.name ?: continue
            if (d.isDirectory) { rows += inside(d); continue }
            // Only what was picked can be read, so a Windows installer's parts come from the pick.
            val parts = if (name.lowercase().endsWith(".exe")) docs.filter { Downloads.isPart(it.name ?: "", name) } else emptyList()
            val c = Downloads.describe(d, parts)
            // (A .bin that is no disc image is an installer's part: never a game's loose file.)
            if (c != null) rows += with(c, claimed, docs) else if (!name.startsWith(".") && !name.lowercase().endsWith(".bin")) loose += d
        }
        if (loose.isNotEmpty()) rows += group(loose)
        return rows
    }

    /** The files that go with a disc image among these, each with the image it belongs to: a cue
     *  sheet's .bin and sound files, the sheets beside an image that aren't read, and a game's
     *  other discs (named as the first is, but for the disc's number) with theirs: one game, one
     *  row, read as one (DiscImage.discs). They are the image's row, not rows of their own. */
    private fun withImages(files: List<DocumentFile>): Map<Uri, Uri> {
        val out = HashMap<Uri, Uri>()
        val sources = files.filter { !it.isDirectory }.map { Saf.source(it.uri) to it.uri }
        val uris = sources.toMap()
        // A cue sheet's claim comes first: the .bin it names is its, whatever else shares the name. Disc 1 before disc 2.
        val images = sources.filter { it.first.ext in DiscImage.read }
            .sortedWith(compareBy({ if (it.first.ext == "cue") 0 else 1 }, { DiscImage.discNumber(it.first.name) ?: Int.MAX_VALUE }, { it.first.name }))
        for ((image, uri) in images) {
            if (uri in out) continue
            for (part in DiscImage.companions(image, sources.map { it.first })) uris[part]?.let { if (it !in out) out[it] = uri }
            // A game's other discs (named as this one is, but for the disc's number), with theirs: one row, read as one.
            val set = DiscImage.setName(image.name) ?: continue
            for ((other, otherUri) in images) {
                if (otherUri == uri || otherUri in out || DiscImage.setName(other.name) != set) continue
                out[otherUri] = uri
                for (part in DiscImage.companions(other, sources.map { it.first })) uris[part]?.let { if (it !in out) out[it] = uri }
            }
        }
        return out
    }

    /** A disc image's row with its files: counted in its size. */
    private fun with(row: DownloadCandidate, claimed: Map<Uri, Uri>, files: List<DocumentFile>): DownloadCandidate {
        if (row.kind != DownloadCandidate.Kind.Disc) return row
        val parts = files.filter { claimed[it.uri] == row.uri }.sortedBy { it.name ?: "" }
        if (parts.isEmpty()) return row
        return row.copy(bytes = row.bytes + parts.sumOf { it.length() }, parts = parts.map { it.uri })
    }

    /** One picked folder's rows. */
    private fun inside(dir: DocumentFile): List<DownloadCandidate> {
        // The folder is a game: one row for the lot.
        game(dir, 0)?.let { g -> Downloads.describe(dir)?.let { return listOf(it.copy(game = g)) } }
        val kids = dir.listFiles().filter { !(it.name ?: ".").startsWith(".") }
        val rows = ArrayList<DownloadCandidate>()
        val claimed = withImages(kids)
        for (kid in kids) {
            if (kid.uri in claimed) continue
            if (kid.isDirectory) {
                // A folder in a folder is only a row if a game is in it.
                val g = game(kid, 3) ?: Downloads.guess(kid.name ?: "") ?: continue
                Downloads.describe(kid)?.let { rows += it.copy(game = g) }
            } else {
                val name = kid.name ?: continue
                val parts = if (name.lowercase().endsWith(".exe")) kids.filter { Downloads.isPart(it.name ?: "", name) } else emptyList()
                Downloads.describe(kid, parts)?.let { rows += with(it, claimed, kids) }
            }
        }
        // Nothing we know by name, but there are files: the folder itself, to try.
        if (rows.isEmpty() && kids.any { !it.isDirectory }) Downloads.describe(dir)?.let { return listOf(it) }
        return rows
    }

    /** Loose files picked together: one row, named for the game if they say which. */
    private fun group(files: List<DocumentFile>): DownloadCandidate {
        val names = files.mapNotNull { it.name?.lowercase() }.toSet()
        val g = Catalog.all.firstOrNull { it.signed(names) }
        val name = if (files.size == 1) files[0].name ?: "1 file" else "${files.size} files"
        return DownloadCandidate(files[0].uri, name, files.sumOf { it.length() }, DownloadCandidate.Kind.Folder, g, false,
            Instant.ofEpochMilli(files.maxOf { it.lastModified() }), files = files.map { it.uri })
    }

    private val known = HashMap<String, Game>()

    /** The game whose signature file sits in this folder, or up to `depth` folders down. */
    private fun game(dir: DocumentFile, depth: Int): Game? {
        known[dir.uri.toString()]?.let { return it }
        var level = listOf(dir); var found: Game? = null
        for (d in 0..depth) {
            if (found != null) break
            val next = ArrayList<DocumentFile>()
            for (folder in level) {
                val items = folder.listFiles()
                val names = items.mapNotNull { it.name?.lowercase() }.toSet()
                Catalog.all.firstOrNull { it.signed(names) }?.let { found = it }
                if (found != null) break
                if (d < depth) next += items.filter { it.isDirectory }
            }
            level = next.take(60)
        }
        found?.let { known[dir.uri.toString()] = it }
        return found
    }

    // MARK: Adding

    data class Outcome(val games: MutableList<Game> = ArrayList(), val failed: MutableList<String> = ArrayList(), var problem: Installer.InstallError? = null)

    /** Adds the chosen rows to the library, one by one. The originals stay where they are
     *  unless `tidy`. Says how it went, in a toast. */
    suspend fun add(chosen: List<DownloadCandidate>, tidy: Boolean, library: Library, stage: (Installs.Stage) -> Unit = {}): Outcome {
        val out = Outcome(); val words = ArrayList<String>()
        Installer.takeAfterWord()
        for (c in chosen) {
            val (found, error) = if (c.files.isEmpty()) Installer.takeIn(c.uri, c.parts, library, stage)
                                 else Installer.takeIn(c.files, library, stage)
            if (error != null) out.problem = error
            Installer.takeAfterWord()?.let { words += it }
            if (found.isEmpty()) { out.failed += c.name; continue }
            out.games += found
            if (tidy) Downloads.delete(c)
        }
        Sfx.play(if (out.games.isNotEmpty()) Sfx.Download else Sfx.Error)
        val n = out.games.size
        when {
            n == 0 && out.problem != null -> Toast.say(out.problem!!.text, good = false)
            n == 0 -> Toast.say("Didn't recognise ${out.failed.joinToString(", ")}", good = false)
            // In, with something the player should know (a game without its music): that is the word.
            out.failed.isEmpty() && words.isNotEmpty() ->
                Toast.say((if (n == 1) "" else "Installed $n games. ") + words.joinToString(" "), good = false, arrived = if (n == 1) out.games[0].id else null)
            out.failed.isEmpty() -> Toast.say(if (n == 1) "Installed ${out.games[0].title}" else "Installed $n games", arrived = if (n == 1) out.games[0].id else null)
            else -> Toast.say("Installed ${out.games.joinToString(", ") { it.shortTitle }}; didn't recognise ${out.failed.joinToString(", ")}", good = false)
        }
        return out
    }

    /** The rows ticked to start with: ready to come in, not in the library yet. */
    fun startsTicked(c: DownloadCandidate, library: Library): Boolean =
        !c.growing && !(c.game?.let(library::isOnDevice) ?: false) &&
            (c.game != null || c.kind in setOf(DownloadCandidate.Kind.Pkg, DownloadCandidate.Kind.Windows, DownloadCandidate.Kind.Linux, DownloadCandidate.Kind.Disc))

    /** Dev: `-import <path>` (a file or folder on the phone, absolute or in the app's files)
     *  checks it and adds everything it recognises, nobody ticking. */
    suspend fun importAll(path: String, library: Library) {
        val f = if (path.startsWith("/")) java.io.File(path) else java.io.File(app.apexx.pointyclicky.models.Paths.documents, path)
        val rows = scan(listOf(Uri.fromFile(f)))
        val chosen = rows.filter { startsTicked(it, library) || (it.game == null && it.kind != DownloadCandidate.Kind.Folder) }
        if (chosen.isEmpty()) { Toast.say("Nothing to add in ${f.name}", good = false); return }
        add(chosen, tidy = false, library = library)
    }
}
