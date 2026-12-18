// Twin: Installer.swift
package app.apexx.pointyclicky.services

import android.net.Uri
import android.os.Process
import android.os.StatFs
import android.util.Log
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.PlatformWords
import app.apexx.pointyclicky.models.AskList
import app.apexx.pointyclicky.models.Askable
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameEdition
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.GameSource
import app.apexx.pointyclicky.models.InstallOrigin
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors

/** Gets game data onto the phone: one-tap download for the free classics, GOG, and Check a
 *  folder (FolderCheck) for files the player already has. All end in the game's own folder,
 *  <Title>/Game/, with its saves and journal beside it. */
object Installer {
    sealed class InstallError(val text: String) : Exception(text) {
        /** A game ScummVM knows that isn't on our list (its vote, AskList): its title. Never another game's name
         *  (King's Quest VII, 12 Dec 2026). Its vote is cast before it's said (Installer.take), and the words
         *  follow the vote's answer: `counted` only when it reached the server (Roadmap.ask). */
        class NotYet(val game: Askable, val counted: Boolean) : InstallError(
            if (counted) "PointyClicky doesn't play ${game.title} yet, so nothing was added. We've counted your vote for it. We add the games with the most votes first."
            else "PointyClicky doesn't play ${game.title} yet, so nothing was added. We couldn't send your vote for it. You can vote in All games on the Add tab. Adding the files again when you're online sends it too. We add the games with the most votes first.")
        class NotRecognised(n: String) : InstallError("$n doesn't look like a game PointyClicky knows.")
        class MissingFiles(f: String) : InstallError("Some of the game is missing ($f). Download it again.")
        // A download that unpacked whole but holds another edition (GOG's Space Quest pack
        // installer): downloading it again can't help, so it doesn't say to.
        class NotTheCopy(g: String) : InstallError("The download is whole, but PointyClicky didn't find the copy of $g it plays, so the game wasn't installed. Downloading again won't change that.")
        class MissingPart(f: String) : InstallError("Part of the installer is missing ($f). Keep all of GOG's files for the game together and try again.")
        class PartOnly(n: String) : InstallError("$n is one part of a Windows installer. Add the setup .exe that came with it.")
        class NotInstaller(n: String) : InstallError("$n isn't a game installer PointyClicky can open.")
        class Incomplete(n: String) : InstallError("$n didn't finish downloading. Download it again.")
        class NoSpace(b: Long) : InstallError("Not enough space. Free up ${Format.bytes(b)} and try again.")
        class NoRoom(need: Long, free: Long) : InstallError("Not enough room for these games. They need ${Format.bytes(need)} and your phone has ${Format.bytes(free)} free.")
        class CantOpen(n: String) : InstallError("Can't open $n. It may be a newer installer format.")
        class TooBig(n: String) : InstallError(PlatformWords.tooBig(n))
        class Failed(n: String) : InstallError("Couldn't add $n. Try again.")
        object DiskImage : InstallError("That's a disk image (.dmg), which PointyClicky can't open. On GOG, download the offline installer instead: Mac, Windows or Linux all work.")
        class DiscPart(f: String) : InstallError("The .cue file needs $f with it. Pick them together and try again.")
        class UnreadImage(n: String) : InstallError("PointyClicky can't read disc images like $n yet. An .iso works, and so does a .bin with its .cue.")
        class DamagedImage(n: String) : InstallError("$n is damaged or cut short, so nothing was added. Copy the disc again.")
        /** A game on several discs, with only some of them (Installer.onDiscs): the title and how many it comes on. */
        class OtherDiscs(g: String, n: Int) : InstallError("$g comes on $n discs, and PointyClicky needs them all. Nothing was added. Try again and pick the files from every disc in one go. Each .cue goes with its .bin.")
        /** In place, but ScummVM's own detection doesn't recognise the copy, so it could never start (verified). */
        class NotPlayable(g: String) : InstallError("PointyClicky found $g, but not every file it needs to play it. It wasn't added. Try again with the game's complete files.")
        /** Recognised in place, but without a file its engine opens as it starts (`startNeeds`): the game, the file. */
        class CantStart(g: String, f: String) : InstallError("PointyClicky found $g, but not $f, which the game needs to start. Nothing was added. Pick every file from the disc or folder and try again.")
        /** GOG kept refusing the download (fresh links and all), or the account has gone: what came down is kept. */
        class NotHandedOver(g: String) : InstallError("GOG didn't hand over $g. Try again.")
        /** The finished download failed its check twice (Downloader): thrown away, never installed. */
        class DamagedDownload(g: String) : InstallError("$g arrived damaged twice, so it wasn't installed. Try again.")
    }

    // MARK: Free games, installed for you

    /** The free games: Beneath a Steel Sky (Revolution's freeware release), Flight of the Amazon
     *  Queen (John Passfield and Steve Stamatiadis's freeware talkie) and Lure of the Temptress
     *  (Revolution's freeware release; held back 5 Dec 2026 until its walkthrough was done, back in
     *  1.5.5), readmes intact. Never downloaded without a tap (8 Nov 2026): a new player's Home
     *  offers a pick of one. Each stays free on All games (Steel Sky and Amazon Queen on the Hall of
     *  Fame wall too). Not in the app, so it stays small and a game can be updated or withdrawn from
     *  the server. */
    val freeOffer = listOf("sky", "queen", "lure")
    private const val WELCOME_KEY = "freePickDone"
    private var welcomeUsed = false

    fun welcomeOffer(library: Library): List<Game> {
        // Dev: `-welcome` shows the pick once per launch even with games in the library;
        // `-welcome-pick <game>` keeps it, to show the pick coming in.
        val forced = DevArgs.has("-welcome") && (!welcomeUsed || DevArgs.has("-welcome-pick"))
        if (!(forced || (!Prefs.bool(WELCOME_KEY) && library.games.isEmpty()))) return emptyList()
        return freeOffer.mapNotNull(Catalog::game)
    }

    /** A free game picked (Home's welcome, THE END's first card): the offer is used up, and it starts coming in. */
    fun pick(game: Game, library: Library) {
        endWelcome()
        AppWork.launch("download") { download(game, library) }
    }

    /** The offer is used up: a game was picked, or no thanks. */
    fun endWelcome() { Prefs.set(WELCOME_KEY, true); welcomeUsed = true }
    val welcomeOver: Boolean get() = Prefs.bool(WELCOME_KEY)
    /** Reset to a fresh install: the offer is back as on a first launch. */
    fun forgetWelcome() { welcomeUsed = false }

    /** What the picker lets you choose: a zip, any of GOG's installers, a disc image (DiscImage:
     *  an .iso has a type; a .bin, its .cue, an .img and an .mdf have none Android agrees on),
     *  or a game's own files (which have no type of their own): so any file, the known types first. */
    val importTypes = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream",
        "application/x-msdownload", "application/x-sh", "application/x-newton-compatible-pkg",
        "application/x-iso9660-image", "application/x-cd-image", "application/x-cue", "*/*")

    /** "Free download" on a game's page. */
    suspend fun download(game: Game, library: Library) {
        val src = game.source as? GameSource.Freeware ?: run {
            // No longer free (withdrawn or held back) after a launch's carry-on: its job is forgotten,
            // so what it kept goes with the 14-day sweep instead of being carried on for ever.
            if (jobs()[game.id]?.route == Job.Route.Free) forgetJob(game.id)
            return
        }
        if (Installs.stage[game.id] != null) return       // already on its way (a tap and a launch's carry-on)
        expect(InstallOrigin(InstallOrigin.Route.Free), game.id)
        record(game.id, Job(Job.Route.Free))
        download(game, hosted(game, src.url), src.bytes, 0, library)
    }

    /** A game from our own server (a free one, the private collection's): its ETag is the file's
     *  md5 (R2's, for a file uploaded whole), checked before it's unpacked. */
    fun hosted(game: Game, url: String, headers: Map<String, String> = emptyMap()): Downloader.Fetch {
        val ext = url.substringAfterLast('/').substringAfterLast('.', "zip").lowercase()
        return Downloader.Fetch(game.id, url, headers, md5InETag = true, room = { (it * unpackFactor(ext)).toLong() })
    }

    /** The same path for any archive of a known game: the free ones from our storage, a granted
     *  extra with its password in a header, GOG's installer. `already`: bytes of the same download
     *  fetched before this file (a split installer's parts), with `expected` the whole. */
    suspend fun download(game: Game, fetch: Downloader.Fetch, expected: Long = 0, already: Long = 0, library: Library) {
        begin(game.id)
        val start = if (expected > 0) already.toDouble() / expected else 0.0
        Installs.stage[game.id] = Installs.Stage.Downloading(start)
        try {
            val file = Downloader.download(fetch) { written, total ->
                val size = already + if (total > 0) total else maxOf(expected - already, 1)
                main { Installs.downloading(game.id, (already + written).toDouble() / size) }
            }
            fileDownload(file, game.id, library)
            finish(game.id, End.Installed)
        } catch (e: Throwable) {        // an install always ends (Twin: Swift's `catch` takes everything thrown; `Exception` leaves an Error out)
            finish(game.id, End.Failed(e))
        }
    }

    /** Games being filed from a finished download, so one file is never taken twice. */
    private val filing = HashSet<String>()

    /** A download that finished with nobody waiting for it: it finished in an earlier run and
     *  wasn't filed (Downloader.start). */
    suspend fun takeArrived(file: File, gameID: String, library: Library) {
        if (!file.exists() || gameID in filing) return
        begin(gameID)
        try {
            fileDownload(file, gameID, library)
            finish(gameID, End.Installed)
        } catch (e: Throwable) {        // an install always ends
            finish(gameID, End.Failed(e))
        }
    }

    // MARK: The end of every install

    sealed class End {
        /** The game is in place. */
        data object Installed : End()
        /** It isn't: the reason is said (quietly for a transfer that was cancelled). */
        data class Failed(val error: Throwable) : End()
        /** It isn't, and the caller has its own word for why. */
        data object Quiet : End()
    }

    /** Words of a route's own, as an error for `finish`. */
    class Said(text: String) : Exception(text)

    /** A route has taken a game's install in hand: until its `finish`, a stop winds it down. */
    fun begin(gameID: String) { Installs.begin(gameID); DownloadKeeper.update() }

    /** The one end of every install, whichever route it came by. Stopped and not in: "Stopped. X
     *  wasn't installed." In: the blip and "X is ready". Failed: the error blip and why; a
     *  cancelled transfer says nothing. Returns whether it ended as a stop (nothing placed). */
    fun finish(gameID: String, end: End): Boolean {
        val game = Catalog.game(gameID)
        val stopped = Installs.end(gameID)
        DownloadKeeper.update()                             // the job that kept the process goes with the last download
        // Paused by the player leaving the app (31-33): nothing is said or deleted, and the job stays
        // for the return to carry on (DownloadKeeper). Asked on every end, so none is left over.
        if (DownloadKeeper.pausedBehind(gameID) && end !is End.Installed && !stopped) {
            Log.i("PointyClicky", "install $gameID paused: the app was left")
            // Back already (its transfer took a while to end): carried on now, not at the next launch.
            if (DownloadKeeper.inFront) carryOn(Library.shared)
            return false
        }
        forgetJob(gameID)               // ended, however: nothing carries it on at the next launch
        if (end is End.Installed) {
            Sfx.play(Sfx.Download)
            Toast.ready(gameID, game?.title ?: "Your game")
            return false
        }
        forgetExpected(gameID)          // the next copy of the game is from files again
        // What came down is kept for the next tap where that tap can carry on from it (no room, GOG
        // refusing, the connection); a stop, a damaged file, or a file that came whole and didn't make
        // the game (whose next try needs it fetched again) take it all (docs/DOWNLOADS.md).
        if (stopped || !keepsDownload(end)) Downloader.clear(gameID)
        // Every end that isn't "installed" says so in the log, so none is silent (Twin's download row).
        Log.w("PointyClicky", "install $gameID ended: " + when {
            stopped -> "stopped"
            end is End.Failed -> "${end.error.javaClass.simpleName}: ${end.error.message ?: ""}"
            else -> "quiet (the route said why)"
        })
        if (stopped) {
            Toast.say("Stopped. ${game?.shortTitle ?: "The game"} wasn't installed.")
            return true
        }
        if (end !is End.Failed) return false
        if (end.error is Downloader.Cancelled || end.error is kotlinx.coroutines.CancellationException) return false
        Sfx.play(Sfx.Error)
        Toast.say(words(end.error), good = false)
        return false
    }

    /** An error as the player reads it. */
    fun words(e: Throwable): String = when (e) {
        is InstallError -> e.text
        is Said -> e.message ?: ""
        is Downloader.StatusError -> e.message ?: ""
        is IOException -> PlatformWords.DOWNLOAD_STOPPED
        is Error -> PlatformWords.WENT_WRONG        // the VM's own words (out of memory) are no player's
        else -> e.message ?: PlatformWords.WENT_WRONG
    }

    /** The one "the game didn't come out of it" rule, for every route that brings a game's
     *  files in for one game: null when the game was found, else the import's own error or
     *  "not the copy". */
    fun absent(gameID: String, found: List<Game>, error: InstallError?): InstallError? {
        if (found.any { it.id == gameID }) return null
        val notThis = InstallError.NotTheCopy(Catalog.game(gameID)?.shortTitle ?: "the game")
        // Another game we don't play, where this one was meant to be: it isn't this game's copy.
        if (error is InstallError.NotYet) return notThis
        return error ?: notThis
    }

    /** A downloaded archive, filed as its game and then removed (with its folder). */
    private suspend fun fileDownload(file: File, gameID: String, library: Library) {
        filing += gameID
        // A split Windows installer's .bin parts came down first, each in its own folder (GOGAccount).
        val partFolders = Downloader.partFolders(gameID)
        val parts = partFolders.flatMap { it.listFiles()?.toList() ?: emptyList() }
        var placed = false
        try {
            Installs.stage[gameID] = Installs.Stage.Unpacking(0.0)
            // The one import path: off the screen's thread, free space checked, recognised by
            // ScummVM's own detection. Only while the install is still showing.
            // The language asked of GOG, for an installer that holds several (a zip of them, a setup with a choice).
            val language = expecting(gameID)?.language?.let(GameLanguage::of) ?: GameLanguage.english
            val (found, error) = take(file, consume = true, parts = parts, language = language, vote = false, library = library) { s ->
                if (Installs.stage[gameID] != null) Installs.stage[gameID] = s
            }
            absent(gameID, found, error)?.let { throw it }
            placed = true
        } finally {
            filing -= gameID
            // In: the file's own folder (Arrived/<game>), the parts and what's in Partial go. Not in: `finish` decides.
            if (placed) Downloader.clear(gameID)
        }
    }

    // MARK: Files the player picked

    /** A zip, installer, folder or disc image picked in the system's picker, or handed to the app
     *  (Quick Share, the Files app's "Open with"). A disc image is read where it lies (takeIn);
     *  anything else is copied in first (Twin's mapping: SAF to real paths). The original is
     *  left where it is. `parts`: what was picked with it (a Windows installer's .bin parts, a
     *  cue sheet's files). */
    suspend fun importItem(uri: Uri, library: Library, parts: List<Uri> = emptyList(),
                           stage: (Installs.Stage) -> Unit = {}): List<Game> {
        val name = Saf.name(uri)
        takeAfterWord()
        // A .bin is a disc image or an installer's part: its bytes say which (unpack).
        if (name.substringAfterLast('.', "").lowercase() == "dmg") { fail(InstallError.DiskImage); return emptyList() }
        val (found, error) = takeIn(uri, parts, library, stage)
        val word = takeAfterWord()
        if (found.isEmpty()) fail(error ?: InstallError.NotRecognised(name))
        else if (error != null) {
            Sfx.play(Sfx.Error)
            Toast.say("Installed ${found.joinToString(", ") { it.shortTitle }}. ${error.text}", good = false)
        } else if (word != null) {
            // In, with something the player should know: that is the word, not a plain "Installed".
            Sfx.play(Sfx.Download)
            Toast.say(if (found.size == 1) word else "Installed ${found.size} games. $word", good = false, arrived = if (found.size == 1) found[0].id else null)
        } else {
            Sfx.play(Sfx.Download)
            Toast.say(if (found.size == 1) "Installed ${found[0].title}" else "Installed ${found.size} games", arrived = if (found.size == 1) found[0].id else null)
        }
        return found
    }

    /** Files picked together on a game's page: the one to open (a cue sheet before the image it
     *  names, a setup .exe before its parts), the rest with it. */
    suspend fun importPicked(uris: List<Uri>, library: Library): List<Game> {
        val ext = uris.associateWith { Saf.name(it).substringAfterLast('.', "").lowercase() }
        val main = uris.firstOrNull { ext[it] == "cue" } ?: uris.firstOrNull { ext[it] == "exe" }
            ?: uris.firstOrNull { ext[it] != "bin" && ext[it] !in DiscImage.sheets } ?: uris.firstOrNull() ?: return emptyList()
        return importItem(main, library, uris.filter { it != main })
    }

    /** One picked item (a file or a folder) with what was picked with it (.bin parts, a cue
     *  sheet's files), taken in. A disc image is read where it lies, through its content URI: an
     *  image is never copied whole nor held in memory (DiscImage; only a document that can't be
     *  read at any offset, a cloud provider's stream, is copied in first like the rest). Anything
     *  else is copied in and taken in from the copy, which is consumed. The list screen's
     *  import: no toast. */
    suspend fun takeIn(uri: Uri, parts: List<Uri> = emptyList(), library: Library,
                       stage: (Installs.Stage) -> Unit = {}): Pair<List<Game>, InstallError?> {
        val holder = File(Paths.staging, "picked-" + UUID.randomUUID())
        try {
            val name = Saf.name(uri)
            val inPlace = withContext(Dispatchers.IO) {
                name.substringAfterLast('.', "").lowercase() in DiscImage.named && (listOf(uri) + parts).all(Saf::seekable)
            }
            if (inPlace) {
                // Never made: the image's name, for the words and for what kind of file it is.
                val stand = File(holder, Saf.safeName(name))
                return take(stand, consume = false, library = library, stage = stage, picked = Saf.source(uri) to parts.map(Saf::source))
            }
            val copied = try {
                withContext(Dispatchers.IO) {
                    holder.mkdirs()
                    // Will the copy itself fit? (The unpack's own check follows.)
                    val bytes = Saf.doc(uri)?.let(Saf::size) ?: 0L
                    noRoom(bytes)?.let { throw InstallError.NoSpace(it.first - it.second) }
                    val main = Saf.copyIn(uri, holder)
                    val got = parts.map { Saf.copyIn(it, holder) }
                    main to got
                }
            } catch (e: InstallError) { return emptyList<Game>() to e }
            catch (e: Throwable) { return emptyList<Game>() to InstallError.Failed(Saf.name(uri)) }
            return take(copied.first, consume = true, parts = copied.second, library = library, stage = stage)
        } finally { withContext(Dispatchers.IO) { forceRemove(holder) } }
    }

    /** A game's own files, picked one by one: copied together into a folder of their own, then
     *  taken in as that folder. The originals stay. */
    suspend fun takeIn(files: List<Uri>, library: Library, stage: (Installs.Stage) -> Unit = {}): Pair<List<Game>, InstallError?> {
        val folder = File(Paths.staging, "picked-" + UUID.randomUUID())
        try {
            try { withContext(Dispatchers.IO) { folder.mkdirs(); files.forEach { Saf.copyIn(it, folder) } } }
            catch (e: Throwable) { return emptyList<Game>() to InstallError.Failed(files.firstOrNull()?.let(Saf::name) ?: "the files") }
            return take(folder, consume = true, library = library, stage = stage)
        } finally { withContext(Dispatchers.IO) { forceRemove(folder) } }
    }

    private fun fail(e: InstallError) { Sfx.play(Sfx.Error); Toast.say(e.text, good = false) }

    /** The unpacking runs away from the screen (a GOG installer is gigabytes); only the library
     *  update comes back to it. `stage` hears the percentage as it climbs, then recognising. */
    /** `picked`: a disc image to read where it lies, with the files picked with it, in place of
     *  `item` (which then only names it). `vote`: a game we don't play, in what a player picked, is
     *  their vote for it (not in a download for one of ours). */
    suspend fun take(item: File, consume: Boolean, parts: List<File> = emptyList(), language: GameLanguage = GameLanguage.english, vote: Boolean = true, library: Library,
                     picked: Pair<DiscImage.Source, List<DiscImage.Source>>? = null, stage: (Installs.Stage) -> Unit = {}): Pair<List<Game>, InstallError?> {
        val result = withContext(unpacking) { unpack(item, consume, parts, language, picked) { s -> main { stage(s) } } }
        val games = result.ids.mapNotNull(Catalog::game)
        // A game we don't play yet, picked by a player who has it: that's their vote for it (Roadmap),
        // sent before it's said, so the words say whether it was counted.
        var error = result.error
        if (vote && error is InstallError.NotYet) error = InstallError.NotYet(error.game, counted = Roadmap.ask(error.game))
        for (game in games) library.markInstalled(game, game.folderName, takeExpected(game.id))
        for (game in games) warnIfFontsMissing(game)
        for (game in games) if (game.addons.isNotEmpty()) CoroutineScope(Dispatchers.Main).launch { Addons.fetch(game) }
        // Which copy each one is, as ScummVM sees it in place (Your version on its page).
        if (games.isNotEmpty()) library.identifyCopies()
        // A disc image that brought no music for a game that plays it from the disc.
        result.music?.let { music -> for (game in games) warnIfMusicMissing(game, music, library) }
        // MT-32 files that came with it, offered for every game (an install that went all the way only).
        if (games.isNotEmpty() && error == null) MT32Harvest.look()
        return games to error
    }

    // MARK: Unpacking beside a game

    /** A game is being played: unpacking gives way to it, at a background priority, so the game
     *  never stutters; otherwise the player is waiting for it (14 Nov 2026). */
    @Volatile private var givingWay = false
    fun yieldTo(playing: Boolean) { givingWay = playing }

    /** The unpacking thread's priority, from `givingWay` each time it reports. */
    private fun followPriority() {
        Process.setThreadPriority(if (givingWay) Process.THREAD_PRIORITY_BACKGROUND else Process.THREAD_PRIORITY_DEFAULT)
    }

    /** One thread of its own for unpacking (the readers recurse, and an unpack is long). */
    private val unpacking = Executors.newSingleThreadExecutor { r -> Thread(null, r, "unpack", 8L shl 20) }.asCoroutineDispatcher()

    // MARK: Where a copy came from

    private const val EXPECTED_KEY = "installOrigins"

    private fun expected(): JSONObject = runCatching { JSONObject(Prefs.string(EXPECTED_KEY) ?: "{}") }.getOrDefault(JSONObject())

    /** A download is starting for this game from the private collection or GOG: the copy that
     *  lands is recorded as coming from there, even if it lands after a relaunch. */
    fun expect(origin: InstallOrigin, gameID: String) {
        val all = expected(); all.put(gameID, origin.encode()); Prefs.set(EXPECTED_KEY, all.toString())
    }

    /** Where a download under way comes from (null: files you brought), without using it up. */
    fun expecting(gameID: String): InstallOrigin? = runCatching { expected().optJSONObject(gameID)?.let(InstallOrigin::decode) }.getOrNull()

    /** The origin a download said to expect, used once; anything else came from files. */
    private fun takeExpected(gameID: String): InstallOrigin {
        val o = expecting(gameID) ?: InstallOrigin(InstallOrigin.Route.Files)
        forgetExpected(gameID)
        return o
    }

    /** The download didn't come: the next copy of the game is from files again. */
    fun forgetExpected(gameID: String) {
        val all = expected(); all.remove(gameID); Prefs.set(EXPECTED_KEY, all.toString())
    }

    /** The private collection's copy of a game, recorded as such with the master the server
     *  names now (Extras), through the one download path. */
    suspend fun downloadPrivate(game: Game, library: Library) {
        if (Installs.stage[game.id] != null) return       // already on its way
        expect(InstallOrigin(InstallOrigin.Route.PrivateCollection, Extras.master(game)?.version), game.id)
        record(game.id, Job(Job.Route.PrivateCollection))
        download(game, hosted(game, AppLinks.server.trimEnd('/') + "/" + Extras.url(game.id), Extras.headers), library = library)
    }

    // MARK: Downloads carried on after the app ends (docs/DOWNLOADS.md)

    /** An install under way, from its route's start to its one end (`finish`): the route it came
     *  by and, from GOG, the language asked for. A launch carries on every one still here. */
    data class Job(val route: Route, val language: String? = null) {
        enum class Route(val code: String) { Free("free"), PrivateCollection("privateCollection"), Gog("gog") }
    }
    private const val JOBS_KEY = "downloadJobs"

    fun jobs(): Map<String, Job> = runCatching {
        val j = JSONObject(Prefs.string(JOBS_KEY) ?: "{}")
        j.keys().asSequence().mapNotNull { id ->
            val o = j.getJSONObject(id)
            val route = Job.Route.entries.firstOrNull { it.code == o.optString("route") } ?: return@mapNotNull null
            id to Job(route, if (o.isNull("language")) null else o.optString("language"))
        }.toMap()
    }.getOrDefault(emptyMap())

    fun record(gameID: String, job: Job) {
        val j = runCatching { JSONObject(Prefs.string(JOBS_KEY) ?: "{}") }.getOrDefault(JSONObject())
        j.put(gameID, JSONObject().put("route", job.route.code).put("language", job.language ?: JSONObject.NULL))
        Prefs.set(JOBS_KEY, j.toString())
    }

    fun forgetJob(gameID: String) {
        val j = runCatching { JSONObject(Prefs.string(JOBS_KEY) ?: "{}") }.getOrDefault(JSONObject())
        if (!j.has(gameID)) return
        j.remove(gameID); Prefs.set(JOBS_KEY, j.toString())
    }

    /** At launch (and on the return to an app left mid-download on 31-33): every download that
     *  hadn't ended goes on by its own route, which finds what was kept. Not a copy being replaced
     *  (an upgrade, another language): that waits for the player's tap (iOS's carryOn). */
    fun carryOn(library: Library) {
        for ((id, job) in jobs()) {
            // A game gone from the list (withdrawn, or held back as coming) can't be installed: its
            // job is forgotten, and what it kept goes with the 14-day sweep (Downloader.sweepAbandoned).
            val game = Catalog.game(id) ?: run { forgetJob(id); null } ?: continue
            if (Installs.stage[id] != null) continue
            if (library.isOnDevice(game)) { forgetJob(id); continue }
            Log.i("PointyClicky", "install: carrying on $id (${job.route.code})")
            AppWork.launch("carry on $id") {
                when (job.route) {
                    Job.Route.Free -> download(game, library)
                    Job.Route.PrivateCollection -> downloadPrivate(game, library)
                    Job.Route.Gog -> {
                        GameLanguage.of(job.language)?.let { GOGAccount.choose(it, game) }
                        GOGAccount.install(game, library)
                    }
                }
            }
        }
    }

    /** Whether an install's end leaves what came down for the next try: only where that try can
     *  carry on from it (no room, GOG refusing, the connection). A stop, a damaged file, and a
     *  whole file that didn't make the game take it all. */
    fun keepsDownload(end: End): Boolean {
        val e = (end as? End.Failed)?.error ?: return false
        return when (e) {
            is InstallError.NoSpace, is InstallError.NoRoom, is InstallError.NotHandedOver -> true
            is Downloader.StatusError -> e.code != 404
            else -> Downloader.passing(e)
        }
    }

    /** How much room unpacking a file of each kind takes beyond the file, as a share of its size:
     *  the one rule, for an import (`shortfall`) and a download's room (Downloader). */
    fun unpackFactor(ext: String): Double = when (ext) { "pkg" -> 3.0; "zip" -> 2.2; "exe", "sh" -> 1.6; else -> 1.1 }

    /** The Longest Journey draws its text with fonts from its own Fonts folder; some installs
     *  leave it out. Said once, after the import (10 Nov 2026). */
    private fun warnIfFontsMissing(game: Game) {
        if (game.engineID != "stark") return
        val names = Paths.game(game).list()?.toList() ?: emptyList()
        if (names.any { it.lowercase() == "fonts" }) return
        Toast.say("${game.shortTitle} came without its Fonts folder, so its text will look plain. Copy the Fonts folder from the game's CD or install folder and add it again.", good = false)
    }

    // MARK: Music on the disc

    /** The games that play their music from the disc's audio tracks, each with the copies that
     *  do (an edition's kind of `match`, against what ScummVM's detection says of the copy;
     *  empty: every copy). From the engines' own code (ScummVM 2026.4: every call to the audio
     *  CD manager in the engines we build) and the supported list, 29 Nov 2026: SCUMM's variants
     *  marked GF_AUDIOTRACKS (scumm/detection_tables.h; the Special Editions and GOG's Loom
     *  bring the music as files of their own and are other variants), Gob's CD releases
     *  (gob/sound/cdrom.cpp), King's Quest VI on CD (sci/sound/audio.cpp) and The 7th Guest
     *  (groovie/music.cpp). Discworld's and Simon the Sorcerer's `track` files are not a disc's:
     *  they are the ScummVM Music Enhancement Project's, numbered its own way, so a disc's tracks
     *  are never written for them. (Loom for the PC Engine plays tracks too, but its disc has no
     *  file system to read.) The matches are parts of ScummVM's description of the copy, as it
     *  names the real ones (each imported 29 Nov 2026): "(CD/DOS/English)", "(FM-TOWNS/English)",
     *  "(CD v1.02/DOS/English (US))". */
    val cdAudio: Map<String, Map<String, String>> = mapOf(
        "monkey" to mapOf("description" to "(cd/|fm-towns|sega"), "loom" to mapOf("description" to "(vga/|fm-towns"),
        "indy3" to mapOf("description" to "fm-towns"), "zak" to mapOf("description" to "fm-towns"),
        "gob1" to mapOf("description" to "(cd"), "gob2" to mapOf("description" to "(cd"), "gob3" to mapOf("description" to "(cd"), "lit" to mapOf("description" to "(cd"),
        "kq6" to mapOf("description" to "(cd"), "t7g" to emptyMap(),
    )

    /** Whether a folder already has a track ScummVM would play (DiscImage.isTrack), or Loom's CDDA.SOU. */
    fun hasTracks(folder: File): Boolean =
        (folder.list() ?: emptyArray()).map { it.lowercase() }.any { it == "cdda.sou" || DiscImage.isTrack(it) }

    /** What an import that worked still has to tell the player (a game in without its music). A
     *  toast holds one line and the last one said wins, so these wait here for whoever says how
     *  the import went (importItem, FolderCheck.add) to say them in place of a plain "Installed". */
    private val afterWords = ArrayList<String>()
    fun takeAfterWord(): String? {
        val word = if (afterWords.isEmpty()) null else afterWords.joinToString(" ")
        afterWords.clear()
        return word
    }

    /** A game that plays its music from the disc's audio tracks came from an image that gave
     *  none: said after the import, never a silent game without a word (29 Nov 2026). */
    private fun warnIfMusicMissing(game: Game, music: DiscImage.Music, library: Library) {
        if (music == DiscImage.Music.Tracks) return
        val match = cdAudio[game.id] ?: return
        val copy = library.copy(game) ?: return
        if (!GameEdition.fits(match, copy) || hasTracks(Paths.game(game))) return
        afterWords += if (music == DiscImage.Music.NeedsCue)
            "${game.shortTitle} is in, but it has no music. That lives on the disc's audio tracks, and PointyClicky needs the .cue file to find them. Pick the image and its .cue together."
        else "${game.shortTitle} is in, but it has no music. That lives on the disc's audio tracks, and this image doesn't hold them. Copy the disc as a .bin with its .cue and add those."
    }

    /** What an unpack gave: the games placed, what went wrong, and, for a disc image, what it
     *  gave of the disc's audio tracks. */
    private class Unpacked(val ids: List<String>, val error: InstallError?, val music: DiscImage.Music?)

    /** Opens one zip, installer, disc image or folder and files every game inside it. A game is
     *  only filed once its required files are all there. On any failure nothing is lost.
     *  `picked`: a disc image read where it lies (a content URI), `item` only its name. */
    private fun unpack(item: File, consume: Boolean, given: List<File>, language: GameLanguage = GameLanguage.english,
                       picked: Pair<DiscImage.Source, List<DiscImage.Source>>? = null, tell: (Installs.Stage) -> Unit): Unpacked {
        val staging = File(Paths.staging, UUID.randomUUID().toString())
        // A disc's audio tracks, out of the image and not yet any game's.
        val tracks = File(Paths.staging, UUID.randomUUID().toString())
        val ext = item.extension.lowercase()
        // A disc image by its name; its bytes decide when it is opened (a .bin is also an installer's part).
        val isImage = ext in DiscImage.named
        val isArchive = ext in listOf("zip", "pkg", "exe", "sh") || isImage      // consumed by deleting, never moved
        // A Windows installer's .bin parts: chosen with it, or beside it. A cue sheet's files: chosen with it (DiscImage looks beside it).
        val parts = if (ext == "exe") given + Downloads.parts(item).filter { p -> given.none { it.name == p.name } } else if (isImage) given else emptyList()
        val name = item.name
        var moved = false
        val ids = ArrayList<String>()
        var music: DiscImage.Music? = null
        try {
            val size = if (picked != null) picked.first.size() + picked.second.sumOf { it.size() } else byteSize(item) + parts.sumOf(::byteSize)
            shortfall(size, ext, consume && !isArchive)?.let { return Unpacked(emptyList(), InstallError.NoSpace(it), null) }
            var shown = 0; var last = System.nanoTime()
            val progress: (Double) -> Unit = { f ->
                followPriority()
                val pct = (f.coerceIn(0.0, 1.0) * 100).toInt(); val now = System.nanoTime()
                if (pct > shown && now - last >= 250_000_000) { shown = pct; last = now; tell(Installs.Stage.Unpacking(f)) }
            }
            tell(Installs.Stage.Unpacking(0.0))
            try {
                Paths.staging.mkdirs()
                if (ext == "zip" || ext == "sh") {                    // a zip, or GOG's Linux download
                    ZipArchive(item).use { zip ->
                        val names = if (ext == "zip") zip.entries.filter { !it.isDirectory && !it.isLink }.map { it.name } else emptyList()
                        val inner = installerChoice(names, language)
                        if (inner != null) openInstaller(inner, zip, staging, language, progress)
                        else {
                            val gave = DiscImage.choice(names)?.let { openImage(it, zip, staging, tracks, progress) }
                            if (gave != null) music = gave else zip.extract(staging, progress)
                        }
                    }
                } else if (ext == "pkg" || ext == "exe") openInstaller(item, parts, staging, language, progress)   // GOG's Mac or Windows download
                else if (isImage) {                                   // a disc image, read where it is
                    val sources = picked?.let { listOf(it.first) + it.second } ?: (listOf(item) + parts).map(DiscImage::OnDisk)
                    val discs = DiscImage.discs(sources)
                    if (discs.size > 1) music = openDiscs(discs, staging, tracks, progress)   // a game on several discs, picked together
                    else DiscImage(picked?.first ?: DiscImage.OnDisk(item), picked?.second ?: parts.map(DiscImage::OnDisk)).use { disc ->
                        disc.extract(staging, tracks, progress)
                        music = disc.music
                    }
                }
                else if (consume) { if (!item.renameTo(staging)) item.copyRecursively(staging); moved = true }
                else item.copyRecursively(staging)
            } catch (e: Throwable) {        // an import always ends with its word (an Error too: Twin's row)
                return Unpacked(emptyList(), explain(e, name), null)
            }
            followPriority()
            // What came read-only is made ours before anything moves it (unlock).
            unlock(staging)
            tell(Installs.Stage.Recognising)
            var problem: InstallError? = null
            val found = identify(staging)
            val hits = found.first
            // One game, from a disc or a copy of one: its files kept in other folders come into its own.
            if (hits.size == 1) gather(hits[0].first, hits[0].second, staging)
            // The games that take the disc's audio tracks: those that play them and came without.
            val takers = hits.filter { cdAudio[it.first.id] != null && !hasTracks(it.second) }.map { it.first.id }
            for ((game, folder) in hits) {
                // Stopped by the player while it unpacked: nothing is placed (Installs.stop).
                if (Installs.isStopped(game.id)) continue
                val gone = missing(game, folder)
                if (gone != null) { problem = InstallError.MissingFiles(gone); continue }
                val discs = onDiscs[game.id]
                if (discs != null && missingDisc(game, folder) != null) { problem = InstallError.OtherDiscs(game.shortTitle, discs.size); continue }
                try {
                    // The disc's audio tracks go in with a game that plays them, and with no other.
                    if (game.id in takers) {
                        // (Moved to the last game that takes them, copied to any before it: iOS's copy is a
                        // clone that costs nothing, and a disc's audio is most of a disc.)
                        for (track in tracks.listFiles() ?: emptyArray()) {
                            val to = File(folder, track.name)
                            if (game.id != takers.lastOrNull() || !track.renameTo(to)) track.copyTo(to)
                        }
                    }
                    place(folder, game); ids += game.id
                } catch (e: Throwable) { problem = explain(e, game.shortTitle) }
            }
            // Nothing of ours, but ScummVM knows the game: which one, and that we don't play it yet.
            if (ids.isEmpty() && problem == null) found.second.firstNotNullOfOrNull(AskList::asking)?.let { problem = InstallError.NotYet(it, counted = false) }   // take() casts the vote
            if (consume && isArchive && ids.isNotEmpty()) {
                item.delete()
                for (p in parts) if (p.parentFile == item.parentFile) p.delete()
            }
            return Unpacked(ids, problem, music)
        } finally {
            // A folder moved in and not used goes back where it was.
            if (moved && ids.isEmpty() && !item.exists()) staging.renameTo(item)
            forceRemove(staging)
            forceRemove(tracks)
        }
    }

    /** A Mac (.pkg), Windows (.exe with any .bin parts) or Linux (.sh) installer, unpacked. */
    private fun openInstaller(file: File, parts: List<File>, staging: File, language: GameLanguage = GameLanguage.english, progress: (Double) -> Unit) {
        when (file.extension.lowercase()) {
            "pkg" -> PkgArchive(file).use { it.extract(staging, progress) }
            "exe" -> InnoSetup(file).apply { extraParts = parts; this.language = language }.extract(staging, progress)
            else -> ZipArchive(file).use { it.extract(staging, progress) }
        }
    }

    /** GOG's legacy goodies are a zip around installers. Of a zip's entries, the installer to
     *  open, where there are several the one in `language` (English when there is none in it),
     *  then an .exe's .bin parts; null when the zip holds anything else (a game's own files, which
     *  may include programs). */
    fun installerChoice(names: List<String>, language: GameLanguage = GameLanguage.english): List<String>? {
        fun ext(n: String) = n.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        fun base(n: String) = n.substringAfterLast('/').lowercase()
        val files = names.filter { !it.startsWith("__MACOSX") && !base(it).startsWith(".") && ext(it) != "xml" }
        if (files.isEmpty() || !files.all { ext(it) in listOf("pkg", "exe", "sh", "bin") }) return null
        val mains = files.filter { ext(it) != "bin" }
        val main = mains.firstOrNull(language::named) ?: mains.firstOrNull(GameLanguage.english::named) ?: mains.sorted().firstOrNull() ?: return null
        if (ext(main) != "exe") return listOf(main)
        return listOf(main) + files.filter { Downloads.isPart(base(it), base(main)) }.sorted()
    }

    /** The chosen installer (and parts) out of the zip into a folder of their own, opened into
     *  `staging`, then gone. Taking it out is the first third of the bar, opening it the rest. */
    private fun openInstaller(names: List<String>, zip: ZipArchive, staging: File, language: GameLanguage = GameLanguage.english, progress: (Double) -> Unit) {
        val holder = File(Paths.staging, UUID.randomUUID().toString())
        try {
            val entries = names.mapNotNull { n -> zip.entries.firstOrNull { it.name == n } }
            val total = maxOf(1L, entries.sumOf { it.uncompressedSize }).toDouble()
            var done = 0L
            val files = ArrayList<File>()
            for (entry in entries) {
                val f = File(holder, entry.name.substringAfterLast('/'))
                zip.extract(entry, f) { progress((done + it * entry.uncompressedSize) / total / 3) }
                done += entry.uncompressedSize
                files += f
            }
            val main = files.firstOrNull() ?: throw ZipArchive.ZipError.Corrupt
            openInstaller(main, files.drop(1), staging, language) { progress(1.0 / 3 + 2.0 / 3 * it) }
        } finally { forceRemove(holder) }
    }

    /** Several discs picked together (DiscImage.discs), each read into a folder of its own, then
     *  made one game's folder in `staging` (DiscImage.merge). Every disc is opened before any is
     *  written, so one that is missing or damaged fails first. A game on several discs plays its
     *  music from the first: that disc's audio tracks go to `tracks`, the others' are dropped. */
    private fun openDiscs(discs: List<Pair<DiscImage.Source, List<DiscImage.Source>>>, staging: File, tracks: File, progress: (Double) -> Unit): DiscImage.Music {
        val holder = File(Paths.staging, UUID.randomUUID().toString())
        val opened = ArrayList<DiscImage>()
        try {
            for ((image, parts) in discs) opened += DiscImage(image, parts)
            val total = maxOf(1L, opened.sumOf { it.bytes }).toDouble()
            var done = 0L
            val folders = ArrayList<File>()
            opened.forEachIndexed { i, disc ->
                val folder = File(holder, "disc${i + 1}")
                disc.extract(folder, if (i == 0) tracks else File(holder, "audio${i + 1}")) { progress((done + it * disc.bytes) / total) }
                done += disc.bytes
                folders += folder
            }
            DiscImage.merge(folders, staging)
            return opened[0].music
        } finally {
            for (d in opened) d.close()
            forceRemove(holder)
        }
    }

    /** A disc image out of a zip into a folder of its own, read into `staging` (its audio tracks
     *  into `tracks`), then gone. Null when what the zip held wasn't a disc image after all (a
     *  lone .bin of some other kind): nothing was written, and the zip is opened as any other.
     *  `progress`, 0…1: taking the image out of the zip is the first half, reading it the rest. */
    private fun openImage(names: List<String>, zip: ZipArchive, staging: File, tracks: File, progress: (Double) -> Unit): DiscImage.Music? {
        val holder = File(Paths.staging, UUID.randomUUID().toString())
        try {
            val entries = names.mapNotNull { n -> zip.entries.firstOrNull { it.name == n } }
            val bytes = entries.sumOf { it.uncompressedSize }
            // The image out of the zip, then its files out of the image: both are on the phone for a moment.
            noRoom(bytes * 2)?.let { throw InstallError.NoSpace(it.first - it.second) }
            val total = maxOf(1L, bytes).toDouble()
            var done = 0L
            val files = ArrayList<File>()
            for (entry in entries) {
                val f = File(holder, entry.name.substringAfterLast('/'))
                zip.extract(entry, f) { progress((done + it * entry.uncompressedSize) / total / 2) }
                done += entry.uncompressedSize
                files += f
            }
            val main = files.firstOrNull() ?: return null
            return try {
                DiscImage(DiscImage.OnDisk(main), files.drop(1).map(DiscImage::OnDisk)).use { disc ->
                    disc.extract(staging, tracks) { progress(0.5 + it / 2) }
                    disc.music
                }
            } catch (e: DiscImage.DiscError.NotADisc) { null }
        } finally { forceRemove(holder) }
    }

    /** What went wrong, in the player's words. */
    private fun explain(e: Throwable, name: String): InstallError = when (e) {
        is InstallError -> e
        DiscImage.DiscError.Damaged -> InstallError.DamagedImage(name)
        DiscImage.DiscError.Unread -> InstallError.UnreadImage(name)
        is DiscImage.DiscError.MissingFile -> InstallError.DiscPart(e.file)
        // A .bin that isn't a disc image is what it always was here: an installer's part on its own.
        DiscImage.DiscError.NotADisc -> if (name.lowercase().endsWith(".bin")) InstallError.PartOnly(name) else InstallError.UnreadImage(name)
        PkgArchive.PkgError.Incomplete, ZipArchive.ZipError.Incomplete, InnoSetup.InnoError.Incomplete -> InstallError.Incomplete(name)
        is InnoSetup.InnoError.MissingPart -> InstallError.MissingPart(e.name)
        InnoSetup.InnoError.NotInno -> InstallError.NotInstaller(name)
        ZipArchive.ZipError.NotAZip -> if (name.lowercase().endsWith(".sh")) InstallError.NotInstaller(name) else InstallError.CantOpen(name)
        ZipArchive.ZipError.Zip64 -> InstallError.TooBig(name)
        is PkgArchive.PkgError, is ZipArchive.ZipError, is Cpio.CpioError, is InnoSetup.InnoError -> InstallError.CantOpen(name)
        else -> if ((e.message ?: "").contains("ENOSPC") || (e.message ?: "").contains("No space left")) InstallError.NoSpace(0) else InstallError.Failed(name)
    }

    /** How many more bytes an import needs than the phone has free, if any. A Mac installer
     *  unpacks through a temporary file (about three times its size); a Windows or Linux one
     *  streams straight out (about half again). */
    private fun shortfall(size: Long, ext: String, moving: Boolean): Long? {
        val factor = if (moving) 0.05 else unpackFactor(ext)
        return noRoom((size * factor).toLong())?.let { it.first - it.second }
    }

    private fun byteSize(f: File): Long = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()

    // MARK: Will it fit?

    /** What every install keeps spare beyond its own bytes. */
    const val HEADROOM: Long = 50L shl 20

    /** The phone's free space for games, if it says (the one place it's read). */
    fun freeSpace(): Long? = runCatching { StatFs(Paths.appSupport.path).availableBytes }.getOrNull()?.takeIf { it > 0 }

    /** The one "will it fit?": what these bytes need, with the headroom, and what's free, when
     *  they won't fit. Null when they fit or the phone doesn't say. */
    fun noRoom(bytes: Long): Pair<Long, Long>? {
        val free = freeSpace() ?: return null
        val need = bytes + HEADROOM
        return if (need > free) need to free else null
    }

    // MARK: What a game needs

    /** Files a game can't start without, beyond the one that recognised it. `a|b` means either.
     *  From ScummVM's own detection tables. */
    val required: Map<String, List<String>> = mapOf(
        "sky" to listOf("sky.dsk", "sky.dnr"), "queen" to listOf("queen.1|queen.1c"), "drascula" to listOf("packet.001"),
        "lure" to listOf("disk2.vga", "disk3.vga", "disk4.vga"),
        // (Discworld for the PlayStation: index.dat where the PC has index, or the one archive its German and Japanese discs keep everything in.)
        "dreamweb" to listOf("dreamweb.r00"), "dw" to listOf("dw.scn|dw.gra|index.dat|discwld.lfd"), "dw2" to listOf("dw2.scn"),
        "sword1" to listOf("swordres.rif", "scripts.clu|scripts.clm", "text.clu|text.clm"), "sword2" to listOf("general.clu"),
        // (The Curse of Monkey Island: the first line spoken opens the font and the voices (nut_renderer.cpp,
        // dimuse_bndmgr.cpp); a copy without them played its opening and stopped there. The demos' voices are voice.bun.)
        "comi" to listOf("font1.nut", "voxdisk1.bun|voice.bun"),
    )

    /** Games that come on several discs, with a file each disc brings once they are one folder
     *  (DiscImage.merge names it with the disc's number; `a|b` means either, by language). From
     *  ScummVM's detection tables: Discworld II's CD copies need english1.smp, its engine asks for
     *  the second disc's english2.smp when the story moves there. Without one, the game would stop
     *  at the disc change, so it isn't filed: the player is asked for every disc together. */
    val onDiscs: Map<String, List<String>> = mapOf(
        "dw2" to listOf("english1.smp|us1.smp|french1.smp|german1.smp|japanese1.smp", "english2.smp|us2.smp|french2.smp|german2.smp|japanese2.smp"),
    )

    /** The first disc (from 1) whose file is absent or empty, for a game in `onDiscs`. */
    fun missingDisc(game: Game, folder: File): Int? {
        val discs = onDiscs[game.id] ?: return null
        val sizes = fileSizes(folder)
        val i = discs.indexOfFirst { lacks(it, sizes) }
        return if (i < 0) null else i + 1
    }

    /** Files an engine opens as the game starts, beyond what its detection checks, for the copies
     *  that open them (an edition's kind of `match`, against what detection says of the copy):
     *  without one, detection says yes and the start fails ("This game won't start"). `a|b` means
     *  either, found anywhere in the game's folder. From the engines' own code (ScummVM 2026.4):
     *  Discworld on DOS plays its music through Miles AdLib and stops with "timbre file not found"
     *  without one of its timbre files (tinsel/music.cpp); its CD keeps them in DRIVERS\, beside
     *  the game's DISCWLD\ (a player's ISO, 12 Dec 2026). The Mac, PlayStation and Saturn copies
     *  have none and need none. */
    val startNeeds: Map<String, List<Pair<Map<String, String>, String>>> = mapOf(
        "dw" to listOf(mapOf("platform" to "pc") to "sample.ad|sample.opl|fat.opl|midpak.ad"),
    )

    /** The first start need (`startNeeds`) of a recognised copy that's absent or empty, if any. */
    fun startNeed(game: Game, copies: List<DetectedCopy>, folder: File): String? {
        val needs = (startNeeds[game.id] ?: emptyList()).filter { need -> copies.any { GameEdition.fits(need.first, it) } }
        if (needs.isEmpty()) return null
        val sizes = fileSizes(folder)
        return needs.firstOrNull { lacks(it.second, sizes) }?.let { it.second.split("|").first().uppercase() }
    }

    /** A disc keeps a game's files in more than one folder: Discworld's CD has its game in
     *  DISCWLD\ and the timbres its music needs in DRIVERS\ beside it, and a player's ISO of it
     *  came in without them (12 Dec 2026). The game's folder is the one its identifying file is
     *  in (`identify`), so for an import that holds one game, every file elsewhere in it that the
     *  game plays (its `keep` list, as Trim reads it) and that the folder hasn't got, under any
     *  name or folder, is moved in: where the folders part, as it sat beside the game's folder
     *  (DRIVERS\FAT.OPL as drivers/fat.opl), or as near the top as the list allows (SAMPLE.AD).
     *  Nothing in the game's folder is replaced, junk stays out, and a game without a keep list
     *  takes nothing. Trim and the start's check (`place`) then see the game whole. */
    fun gather(game: Game, folder: File, root: File) {
        if (game.keep.isEmpty()) return
        val base = folder.canonicalPath + "/"; val top = root.canonicalPath + "/"
        if (base == top || !base.startsWith(top)) return
        val have = fileSizes(folder).keys.toHashSet()
        // The folders from the top down to the game's: a file beside any of them is placed from where they part.
        val chain = base.drop(top.length).split("/").filter { it.isNotEmpty() }
        val moves = ArrayList<Pair<File, String>>()
        val walk = root.walkTopDown().onEnter { (it.canonicalPath + "/") != base }
        for (f in walk) {
            if (!f.isFile) continue
            val rel = f.canonicalPath.drop(top.length)
            val name = f.name.lowercase()
            if (name in have || Trim.isJunk(rel)) continue
            // Where the file's folders leave the game's: the rest is its place beside the game.
            val parts = rel.split("/").filter { it.isNotEmpty() }
            var shared = 0
            while (shared < parts.size - 1 && shared < chain.size && parts[shared].lowercase() == chain[shared].lowercase()) shared++
            val beside = parts.drop(shared)
            // The longest tail of that the keep list names.
            val place = beside.indices.asSequence().map { beside.drop(it).joinToString("/") }
                .firstOrNull { tail -> game.keep.any { Trim.matches(tail, it) } } ?: continue
            have += name
            moves += f to place
        }
        for ((from, place) in moves) {
            val to = File(folder, place)
            if (to.exists()) continue
            to.parentFile?.mkdirs()
            if (from.renameTo(to)) Log.i("install", "${game.id} gathered $place")
            else Log.w("install", "${game.id} couldn't gather $place")
        }
    }

    /** Whether none of a need's names (`a|b`) is there with something in it. */
    private fun lacks(need: String, sizes: Map<String, Long>): Boolean = need.split("|").none { (sizes[it] ?: 0) > 0 }

    /** Every file under a folder, by its name in lower case, with its size (`missing`, `missingDisc`, `startNeed`). */
    private fun fileSizes(folder: File): Map<String, Long> =
        folder.walkTopDown().filter { it.isFile }.associate { it.name.lowercase() to it.length() }

    /** The first required file that's absent or empty, if any. SCUMM games come as pairs:
     *  monkey.000 needs monkey.001, ft.la0 needs ft.la1. */
    fun missing(game: Game, folder: File): String? {
        val sizes = fileSizes(folder)
        val needs = (required[game.id] ?: emptyList()).toMutableList()
        for (sig in game.signatureFiles) if (sizes[sig] != null) {
            if (sig.endsWith(".000")) needs += sig.dropLast(3) + "001"
            if (sig.endsWith(".la0")) needs += sig.dropLast(1) + "1"
        }
        return needs.firstOrNull { lacks(it, sizes) }?.replace("|", " or ")
    }

    /** Every game inside an unpacked import: file names first, then ScummVM's own detection,
     *  which reads the files themselves; where it recognises a folder, it wins. The second: the
     *  games detection found that aren't on the list (ScummVM's ids), for saying so. */
    fun identify(folder: File): Pair<List<Pair<Game, File>>, List<String>> {
        var hits = locate(folder)
        val dirs = candidateFolders(folder)
        val detected = ArrayList<Pair<String, File>>()
        for ((dir, copies) in dirs.zip(ScummVMDetection.detect(dirs))) {
            for (copy in copies) if (detected.none { it.first == copy.game }) detected += copy.game to dir
        }
        // A name match in a folder ScummVM says holds a different game (or inside one: Toonstruck's
        // MISC/ONETIME.PAK, Kyrandia 3's signature) was a shared file name.
        hits = hits.filterNot { hit ->
            val path = hit.second.absoluteFile.normalize().path + "/"
            detected.any { it.first != hit.first.id && path.startsWith(it.second.absoluteFile.normalize().path + "/") } &&
                detected.none { it.first == hit.first.id }
        }
        // Where both agree, ScummVM's folder is the game's root.
        hits = hits.map { hit ->
            val d = detected.firstOrNull { it.first == hit.first.id }
            if (d != null && hit.second.canonicalPath.startsWith(d.second.canonicalPath)) hit.first to d.second else hit
        }
        val notOurs = ArrayList<String>()
        for (d in detected) if (hits.none { it.first.id == d.first }) {
            val game = Catalog.game(d.first)
            if (game != null) hits = hits + (game to d.second) else notOurs += d.first
        }
        return hits to notOurs
    }

    /** The folder and every folder under it, shallowest first, a few levels deep. */
    private fun candidateFolders(root: File, depth: Int = 4): List<File> {
        val out = arrayListOf(root); var level = listOf(root)
        repeat(depth) {
            level = level.flatMap { d -> d.listFiles()?.filter { it.isDirectory } ?: emptyList() }
            out += level
            if (out.size > 80) return out.take(80)
        }
        return out.take(80)
    }

    /** Every game inside a folder, however deep: the folder holding a game's signature file is
     *  that game's Game/ folder. */
    fun locate(folder: File): List<Pair<Game, File>> {
        val hits = ArrayList<Pair<Game, File>>()
        val seen = HashSet<String>()
        for (f in folder.walkTopDown().drop(1)) {
            val name = f.name.lowercase()
            for (game in Catalog.all) {
                if (game.id in seen || !game.signed(setOf(name))) continue
                seen += game.id
                var dir = f.parentFile!!
                // Already laid out the way the game expects (clusters/swordres.rif): the game is the folder above.
                if (game.layout.any { it.into.lowercase() == dir.name.lowercase() }) dir = dir.parentFile!!
                hits += game to dir
            }
        }
        return hits
    }

    /** Moves a found Game folder into place, replacing any Game files already there and leaving
     *  Saves/ and Journal/ alone. A copy already there is set aside first and only deleted once
     *  the new one is in, so a failed re-import never leaves the game half gone. The copy, laid
     *  out and trimmed, must be one ScummVM's detection recognises as the game (a start with any
     *  other opens no game), with every file its engine opens as it starts (`startNeeds`): the one
     *  test of "it can start", so "ready" is never said of a copy that can't. One that fails is
     *  taken out again, the copy before it back, and NotPlayable (or CantStart, naming the file)
     *  thrown. The one exception: `Library.rescan` adopts a folder put in by hand by its signature
     *  and `missing` alone, without detection or `startNeeds`, so such a copy can be listed and
     *  then not start (held.md, "rescan asks place's question"). */
    private fun place(folder: File, game: Game) {
        val dest = Paths.game(game)
        Paths.root(game).mkdirs()
        val old = File(Paths.root(game), "Game.old")
        old.deleteRecursively()
        val replacing = dest.exists()
        if (replacing && !dest.renameTo(old)) throw IOException("couldn't set the old copy aside")
        if (!folder.renameTo(dest)) {
            val ok = runCatching { folder.copyRecursively(dest, overwrite = true) }.getOrDefault(false)
            if (!ok) { if (replacing) old.renameTo(dest); throw IOException("couldn't place ${game.id}") }
            folder.deleteRecursively()
        }
        arrange(dest, game)
        // Only what the game plays stays on the phone, however it came (Trim).
        Trim.trim(dest, game)
        val copies = ScummVMDetection.copies(game.id, dest)
        val failure: InstallError? = if (copies?.isEmpty() == true) InstallError.NotPlayable(game.shortTitle)
            else copies?.let { startNeed(game, it, dest) }?.let { InstallError.CantStart(game.shortTitle, it) }
        if (failure != null) {
            Log.w("install", "${game.id} can't start from its folder as placed (${failure.javaClass.simpleName}); not filed")
            forceRemove(dest)
            if (replacing) old.renameTo(dest)
            // A first copy that never went in leaves no empty folder behind (never one with saves in it).
            else if (Paths.root(game).list()?.isEmpty() == true) Paths.root(game).delete()
            throw failure
        }
        old.deleteRecursively()
        Trim.noteTrimmed(game)
    }

    /** Unpacking left over from an import the app didn't finish: cleared at launch. A copy set
     *  aside to be replaced goes back if the app ended before the new one was in. */
    fun sweepStaging() {
        forceRemove(Paths.staging)
        for (root in Paths.games.listFiles() ?: emptyArray()) {
            val old = File(root, "Game.old"); val game = File(root, Paths.GAME_FOLDER)
            if (!old.exists()) continue
            if (game.exists()) old.deleteRecursively() else old.renameTo(game)
        }
    }

    /** Removes a folder of unpacking, read-only parts and all. Only for staging: never for the
     *  player's files. */
    fun forceRemove(f: File) {
        if (!f.exists()) return
        if (f.deleteRecursively()) return
        unlock(f)
        f.deleteRecursively()
    }

    /** Everything in a folder made the app's own to change (owner read, write and open): files that
     *  came read-only (a copy off a disc, a locked folder moved in whole) can't be moved into the
     *  game's place, arranged, trimmed or removed otherwise (1.6.9's proof: King's Quest VII's
     *  read-only folder never went in on iOS). */
    fun unlock(f: File) {
        if (!f.exists()) return
        f.walkBottomUp().forEach { it.setWritable(true, true); it.setReadable(true); it.setExecutable(true, true) }
    }

    /** Moves files into the folders the game expects (the game's layout rules). */
    fun arrange(dest: File, game: Game) {
        for (rule in game.layout) {
            val target = File(dest, rule.into)
            val patterns = rule.match.map(::likeRegex)
            for (f in dest.walkTopDown().filter { it.isFile }.toList()) {
                val rel = f.relativeTo(dest).path
                if (rel.lowercase().startsWith(rule.into.lowercase() + "/") || patterns.none { it.matches(rel) }) continue
                target.mkdirs()
                f.renameTo(File(target, f.name))
            }
        }
    }

    /** NSPredicate's LIKE[c]: `*` any run, `?` one character, any case, the whole string. */
    fun likeRegex(pattern: String): Regex =
        Regex(pattern.map { when (it) { '*' -> ".*"; '?' -> "."; else -> Regex.escape(it.toString()) } }.joinToString(""), RegexOption.IGNORE_CASE)

    /** What an installed copy brings: the badges on the detail page. */
    enum class Feature(val raw: String) { Voice("Voice"), CdMusic("CD music"), Mt32("MT-32") }

    fun fileFeatures(game: Game): List<Feature> {
        val names = allFiles(Paths.game(game)).map { it.lowercase() }.toSet()
        val out = ArrayList<Feature>()
        val voice = listOf("monster.sof", "monster.sou", "monster.so3", "monster.sog", "monster.soa", "simon2.fla", "simon.fla", "simon2.voc",
            "simon.voc", "simon2.wav", "simon.wav", "english.smp", "english1.smp", "digvoice.bun",
            "speech.xwb",                            // the Monkey Island Special Editions' speech (audio/, beside the pack: the pack alone has none)
            "tenta.cle",                             // Day of the Tentacle Remastered: the talkie inside
            "voxdisk1.bun", "voxdisk2.bun",          // The Curse of Monkey Island
            "speech.clu", "speech1.clu", "speech2.clu")   // Broken Sword 1 and 2
        if (voice.any { it in names } || names.any { it.endsWith(".smp") }) out += Feature.Voice
        // CD tracks, The Dig's music file, or the Monkey Island Special Editions' original score.
        if (names.any(DiscImage::isTrack) ||
            "digmusic.bun" in names || "musicoriginal.xwb" in names) out += Feature.CdMusic
        return out
    }

    /** Match the files in a folder against the catalog's signature files.
     *  `games`: only among these (the games that shared a folder's name: Library.rescan). */
    fun detect(folder: File, games: List<Game> = Catalog.all): Game? {
        val names = allFiles(folder).map { it.lowercase() }.toSet()
        return games.firstOrNull { it.signed(names) }
    }

    private fun allFiles(folder: File): List<String> = folder.walkTopDown().drop(1).map { it.name }.toList()

    private fun main(block: () -> Unit) { CoroutineScope(Dispatchers.Main).launch { block() } }
}
