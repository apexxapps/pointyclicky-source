// Twin: Paths.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.services.AppLog
import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** On-disk layout (decided 26 Nov 2026, Q11: no visible folder on either platform): the player's
 *  data is the app's own, kept in the app's private storage (`filesDir`, iOS's Application
 *  Support/PointyClicky), backed up by the OS (res/xml/extraction.xml says what goes). One folder
 *  is one game and holds everything the game is. Games come in from GOG, from a zip opened with
 *  PointyClicky (Quick Share, the Files app's "Open with"), or from wherever the player picks
 *  (Add › Got the files? › Check a folder).
 *
 *      files/                    appSupport, and ScummVM's root
 *          Games/
 *              Monkey Island 2/
 *                  Game/       the data files, exactly as imported
 *                  Saves/      monkey2.s01, .s06, .s11 ... and their pictures (see SaveFiles); in a
 *                              Quest for Glory, the earlier games' heroes too (pt::carryHeroes)
 *                  Journal/    live.json for the session, j01/j06/j11.json per save
 *          MT-32/              Setup's MT-32 ROMs (MT32)
 *          Imports/            unpacking, emptied at launch (staging)
 *          Trash/ History/ Upgrades/ Arrived/ Fetching/ Feed/ Hints/ Maps/ library.json
 *          scummvm.ini         rewritten before every game (the bridge)
 *
 *  `documents` is the dev tools' mailbox only (the app's external files folder, which `adb` can
 *  reach): sync-test.txt, matcher-test.txt, coming.json and the files DevArgs' relative paths
 *  name. Nothing a release build keeps goes there. Android has never had the Documents layout,
 *  so there is nothing to migrate (iOS's Paths.migrate); it did have 1.4.7's shared folders
 *  (`separate`). */
object Paths {
    lateinit var appSupport: File; internal set      // (internal: a test's scratch folder)
    lateinit var documents: File; private set
    /** The app's caches: what losing costs only a fetch or a recap (Recap's kept ones). */
    lateinit var caches: File; private set

    fun start(context: Context) {
        appSupport = context.filesDir
        caches = context.cacheDir
        documents = context.getExternalFilesDir(null) ?: File(context.filesDir, "Documents")
    }

    /** Every game's folder. */
    val games: File get() = File(appSupport, "Games")
    /** Where imports unpack before they're filed; emptied at launch. */
    val staging: File get() = File(appSupport, "Imports")
    /** Reset games' saves, kept a week (see Library.resetProgress). */
    val trash: File get() = File(appSupport, "Trash")
    fun trash(game: Game) = File(trash, game.id)

    /** Empties trash older than a week. At launch. */
    fun emptyOldTrash() {
        val week = System.currentTimeMillis() - 7 * 86_400_000L
        trash.listFiles()?.forEach { if (it.lastModified() < week) it.deleteRecursively() }
    }

    /** The three folders in every game's folder (and, Saves and Journal, in its reset trash). */
    const val GAME_FOLDER = "Game"
    const val SAVES_FOLDER = "Saves"
    const val JOURNAL_FOLDER = "Journal"

    fun root(game: Game) = File(games, game.folderName)
    fun game(game: Game) = File(root(game), GAME_FOLDER)
    fun saves(game: Game) = File(root(game), SAVES_FOLDER)
    fun journal(game: Game) = File(root(game), JOURNAL_FOLDER)

    /** A game's folder holds its three folders and, while a copy is replaced, Game.old
     *  (Installer.place); a file beside them is left from an install that put the player's own
     *  files there (iOS before 1.4.7: the zip that came with the game, Monkey.zip, 1.39 GiB on
     *  the studio's phone, 6 Dec 2026), where no one can reach it. Such files go, logged; folders are
     *  never touched (Game/, Saves/, Journal/ and whatever else, the player's things). Only for a
     *  game whose files are in Game/ (Library.rescan). Returns the bytes freed. */
    fun sweepLoose(root: File): Long {
        var bytes = 0L
        for (item in root.listFiles() ?: emptyArray()) {
            if (item.isDirectory) continue
            val size = item.length()
            if (item.delete()) {
                bytes += size
                AppLog.note("paths", "${root.name}/${item.name} beside the game's folders: deleted")
            }
        }
        return bytes
    }

    /** Every folder in Games that is a game: it has a Game/ inside. */
    val gameRoots: List<File> get() = games.listFiles()?.filter { File(it, GAME_FOLDER).exists() } ?: emptyList()

    fun ensure() { games.mkdirs() }

    private var prepared = false
    /** Before anything reads or writes the player's data: the folders exist. Once per launch. */
    fun prepare() {
        if (prepared) return
        prepared = true
        ensure()
    }

    /** Moves `source` to `dest`: a rename when `dest` isn't there; when both are folders, each
     *  item inside the same way, then the emptied folders go. Anything that would land on
     *  something already there stays in `source`, logged. Returns whether all of `source` moved. */
    fun adopt(source: File, dest: File): Boolean {
        if (!source.exists() && !isSymlink(source)) return true
        if (!dest.exists() && !isSymlink(dest)) {
            dest.parentFile?.mkdirs()
            // (A rename inside the app's own storage: one volume, so it is whole or not at all.)
            if (source.renameTo(dest)) return true
            AppLog.warn("Paths", "couldn't move ${source.path} to ${dest.path}; left where it is")
            return false
        }
        if (!isDirectory(source) || !isDirectory(dest)) {
            AppLog.warn("Paths", "${source.path} is already at ${dest.path}; left where it is")
            return false
        }
        var all = true
        for (child in source.listFiles() ?: emptyArray()) all = adopt(child, File(dest, child.name)) && all
        if (all && source.list()?.isEmpty() == true) source.delete()
        return all
    }

    private fun isDirectory(f: File) = f.isDirectory && !isSymlink(f)
    private fun isSymlink(f: File) = Files.isSymbolicLink(f.toPath())

    // MARK: One folder is one game (up to 1.4.7 games with the same short title shared one)

    /** Up to 1.4.7 games whose short titles are the same (the three Kyrandias, the two Indiana
     *  Joneses) were filed in one folder: each install replaced the last one's Game files, their
     *  saves sat together, and at the next launch the library kept one of them by chance. `root`
     *  is such a folder, `game` the one its Game files are and `sharers` every game that had its
     *  name (Library.rescan): each game's things go to its own folder (`folder`), by rename,
     *  nothing overwritten or deleted (adopt).
     *  Saves and their pictures carry their game's name. Journals and the edition stamp don't:
     *  they go with the game whose files are here, unless it has no save here and exactly one
     *  other game has (then they're that one's). */
    fun separate(root: File, game: Game, sharers: List<Game>, folder: (Game) -> File = ::root) {
        val saves = File(root, SAVES_FOLDER)
        fun same(a: File, b: File) = a.absoluteFile.normalize().path.lowercase() == b.absoluteFile.normalize().path.lowercase()
        fun own(g: Game): List<String> = SaveFiles.files(g.id, saves).flatMap { (slot, file) ->
            listOf(SAVES_FOLDER + "/" + file.name, SaveFiles.picture(slot, g.id))
        }
        val mine = own(game)
        val others = sharers.filter { it.id != game.id }.map { it to own(it) }.filter { it.second.isNotEmpty() }
        val journalsOf = if (mine.isEmpty() && others.size == 1) others[0].first else game
        val journals = listOf(JOURNAL_FOLDER, SAVES_FOLDER + "/" + Edition.FILE)
        fun move(paths: List<String>, g: Game) {
            val dest = folder(g)
            if (same(dest, root)) return
            for (path in paths) adopt(File(root, path), File(dest, path))
            AppLog.note("Paths", "${root.name} had ${g.id}'s things in it; moved to ${dest.name}")
        }
        for ((other, files) in others) move(files + (if (journalsOf.id == other.id) journals else emptyList()), other)
        // The game's own: the whole folder, unless another's saves live on in it (this is that game's folder).
        if (others.any { same(folder(it.first), root) }) {
            move(listOf(GAME_FOLDER) + mine + (if (journalsOf.id == game.id) journals else emptyList()), game)
        } else if (!same(folder(game), root)) {
            adopt(root, folder(game))
        }
    }

    /** Written whole, in one step: a killed app leaves the old file or the new one (iOS's
     *  `.atomic` writes). */
    fun writeAtomically(f: File, bytes: ByteArray) {
        runCatching {
            f.parentFile?.mkdirs()
            val temp = File(f.parentFile, ".tmp-" + f.name)
            temp.writeBytes(bytes)
            Files.move(temp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure { AppLog.warn("Paths", "couldn't write ${f.path}: $it") }
    }
}
