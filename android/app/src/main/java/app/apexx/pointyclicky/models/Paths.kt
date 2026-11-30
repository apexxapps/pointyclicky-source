// Twin: Paths.swift
package app.apexx.pointyclicky.models

import android.content.Context
import android.util.Log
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
 *                  Saves/      monkey2.s01, .s06, .s11 ... and their pictures (see SaveFiles)
 *                  Journal/    live.json for the session, j01/j06/j11.json per save
 *          MT-32/              Setup's MT-32 ROMs (MT32)
 *          Imports/            unpacking, emptied at launch (staging)
 *          Trash/ History/ Upgrades/ Arrived/ Fetching/ Feed/ Hints/ Maps/ library.json
 *          scummvm.ini         rewritten before every game (the bridge)
 *
 *  `documents` is the dev tools' mailbox only (the app's external files folder, which `adb` can
 *  reach): sync-test.txt, matcher-test.txt, coming.json and the files DevArgs' relative paths
 *  name. Nothing a release build keeps goes there. Android has never had the Documents layout,
 *  so there is nothing to migrate (iOS's Paths.migrate). */
object Paths {
    lateinit var appSupport: File; internal set      // (internal: a test's scratch folder)
    lateinit var documents: File; private set

    fun start(context: Context) {
        appSupport = context.filesDir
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

    /** Written whole, in one step: a killed app leaves the old file or the new one (iOS's
     *  `.atomic` writes). */
    fun writeAtomically(f: File, bytes: ByteArray) {
        runCatching {
            f.parentFile?.mkdirs()
            val temp = File(f.parentFile, ".tmp-" + f.name)
            temp.writeBytes(bytes)
            Files.move(temp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure { Log.w("Paths", "couldn't write ${f.path}: $it") }
    }
}
