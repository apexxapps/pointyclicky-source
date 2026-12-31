// Twin: Library.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.services.AppLog
import android.graphics.Bitmap
import app.apexx.pointyclicky.design.PixelScale
import kotlin.math.ceil
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.apexx.pointyclicky.hints.HintBook
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.hints.SaveStory
import app.apexx.pointyclicky.hints.Shelves
import app.apexx.pointyclicky.play.EngineSave
import app.apexx.pointyclicky.services.Addons
import app.apexx.pointyclicky.services.Downloads
import app.apexx.pointyclicky.services.Extras
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.MT32
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.ScummVMDetection
import app.apexx.pointyclicky.services.Trim
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant

/** The player's library: the games they own, which are on this device, their saves, and where
 *  they left off. Persisted as one small JSON file (library.json, the iOS app's own shape); game
 *  data lives in the app's own folder, files/Games (Paths). */
class Library {
    var owned by mutableStateOf<Map<String, InstalledGame>>(emptyMap()); private set
    var saves by mutableStateOf<List<SaveSlot>>(emptyList()); private set
    /** Games completed, by `Game.id` (every edition shares it): the player's own records (Completion), kept apart from the
     *  library so a game leaving the device keeps its stamp. */
    var completions by mutableStateOf(Completion.Store.load()); private set
    /** A finish waiting for its celebration (TheEndCard, over the shelf once the play screen has
     *  gone); null once it has been seen. */
    var celebration by mutableStateOf<Completion.Finish?>(null); private set
    /** The game whose frame was just added from THE END's reveal: Library opens THE END and the
     *  frame settles into its place (TrophyCabinet), then this clears. */
    var cabinetArrival by mutableStateOf<String?>(null)
    /** The playthrough that last reached a game's ending, and when (playthroughFinished). */
    var finished by mutableStateOf<Map<String, Instant>>(emptyMap()); private set
    /** An installed copy's first required file, or disc's file, that's absent or empty
     *  (Installer.missingPart), by game id, as the last scan or install found it. A copy that came in
     *  before a game's required list said so (The Curse of Monkey Island without its voices, before
     *  1.7.0: Jon, 19 Dec 2026) is mended by Upgrades. */
    var missingParts by mutableStateOf<Map<String, String>>(emptyMap()); private set

    private val store = LibraryStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Games whose engine said, the last time they ran here, that it saves the game during play
     *  (Game.savesInOwnMenu's `engineSaves`). Kept here, where the views watch. */
    var engineSaves by mutableStateOf(Prefs.trueKeys(ENGINE_SAVES_KEY).map { it.removePrefix(ENGINE_SAVES_KEY) }.toSet()); private set

    /** The game saves only from its own menu (Game.savesInOwnMenu, with what its engine said). */
    fun savesInOwnMenu(game: Game) = game.savesInOwnMenu(game.id in engineSaves)
    /** Continue can open a save (Game.canContinue, with what its engine said). */
    fun canContinue(game: Game) = game.canContinue(game.id in engineSaves)
    /** Noted once the engine is in play and has said what it can do (GameEngine.featuresKnown; `maxSlot`
     *  0: no slots, or not known): where its slots end, and whether it saves the game during play. */
    fun remember(maxSlot: Int, saves: Boolean, gameID: String) {
        if (maxSlot <= 0) return
        SaveFiles.remember(maxSlot, gameID)
        Prefs.set(ENGINE_SAVES_KEY + gameID, saves)
        engineSaves = if (saves) engineSaves + gameID else engineSaves - gameID
    }

    /** The folders are the truth: every top-level folder with a Game/ inside is in the library,
     *  and nothing else is. A folder with the wrong name is renamed to the game's own. Returns the
     *  games newly found. */
    fun rescan(): List<Game> {
        // Without a catalogue nothing can be recognised; don't mistake that for games gone.
        if (Catalog.isEmpty) return emptyList()
        val found = ArrayList<Game>()
        val present = HashSet<String>()
        // Folders the library already filed keep their game (the import used ScummVM's own detection).
        val filed = HashMap<String, String>().also { m -> owned.values.forEach { m.putIfAbsent(it.folder, it.gameID) } }
        for (root in Paths.gameRoots) {
            val name = root.name; val files = File(root, Paths.GAME_FOLDER)
            // Filed as a game this catalogue doesn't know (one not in this feed yet, or no longer):
            // left exactly as it is, folder, record and saves, never guessed again by its file names
            // (1.6.9's proof: Toonstruck's ONETIME.PAK filed it as Kyrandia 3 and renamed its folder).
            val filedAs = filed[name]
            if (filedAs != null && Catalog.game(filedAs) == null) { present += filedAs; continue }
            val known = filedAs?.let(Catalog::game)
            // A folder games with the same short title were all filed in, up to 1.4.7 (the three
            // Kyrandias, the two Indiana Joneses: each install replaced the last one's files, and
            // the record names any of them): its files say whose it is, and each game's saves go
            // to its own folder (Paths.separate).
            val sharers = Catalog.sharers(name)
            val game = Installer.detect(files, sharers) ?: known ?: Installer.detect(files) ?: continue
            if (sharers.isNotEmpty()) {
                Paths.separate(root, game, sharers)
            } else if (name != game.folderName) {
                // A folder under another name takes the game's own; what is already there stays (adopt).
                Paths.adopt(root, Paths.root(game))
            }
            present += game.id
            // Files laid out before a game had layout rules get moved where it expects them.
            if (game.layout.isNotEmpty()) Installer.arrange(Paths.game(game), game)
            // Games installed before the keep lists (or before a list changed): trimmed once.
            Trim.onceForInstalled(game)
            // Its files in Game/: anything left beside the game's folders goes (Paths.sweepLoose).
            val own = Paths.game(game)
            val detected = Installer.detect(own, listOf(game)) != null
            val part = if (detected) Installer.missingPart(game, own) else null
            if (missingParts[game.id] != part) missingParts = if (part == null) missingParts - game.id else missingParts + (game.id to part)
            if (part == null && detected && Paths.sweepLoose(Paths.root(game)) > 0) sizeCache.remove(game.id)
            if (Addons.missing(game).isNotEmpty()) scope.launch(Dispatchers.IO) { Addons.fetch(game) }
            val new = !isOnDevice(game)
            // (A folder that took its game's name is recorded under it: `filed` goes by the record.)
            if (new || owned[game.id]?.folder != game.folderName) markInstalled(game, game.folderName)
            if (new) found += game
        }
        val gone = owned.keys.filter { it !in present }
        if (gone.isNotEmpty()) { owned = owned - gone.toSet(); persist() }
        return found
    }

    // MARK: Queries

    /** In the library means on this device; there is no other kind of owning. */
    fun isOnDevice(game: Game) = owned[game.id]?.onDevice == true

    /** Everything in the library, most recently touched first. */
    val games: List<Game>
        get() = owned.values.filter { it.onDevice }.sortedByDescending { it.lastPlayed ?: it.installedAt }
            .mapNotNull { Catalog.game(it.gameID) ?: importedGame(it) }

    /** Started: played here, or with a save. The one test for the game page, PlayStats and Home's lists. */
    fun started(game: Game) = lastActive(game) != null

    /** When you last played: the play record, else the newest save's date. */
    fun lastActive(game: Game): Instant? = lastPlayed(game) ?: latestSave(game)?.date

    /** Every game you've started, the one you touched last first. */
    private val startedGames: List<Game>
        get() = games.mapNotNull { g -> lastActive(g)?.let { g to it } }.sortedByDescending { it.second }.map { it.first }

    /** The game on the Continue card: the one you touched last. */
    val nowPlaying: Game? get() = startedGames.firstOrNull()
    /** Every other game you've started, most recent first; not one whose playthrough has reached
     *  its ending (THE END: it's done, not in play; its page says Play again). */
    val inProgress: List<Game> get() = startedGames.drop(1).filter { !playthroughFinished(it) }

    fun saves(game: Game): List<SaveSlot> = saves.filter { it.gameID == game.id }.sortedByDescending { it.date }
    fun latestSave(game: Game): SaveSlot? = saves(game).firstOrNull()
    /** The saves its engine can be given, newest first: none cut short (SaveFiles.cutShort), as judged
     *  where the saves were last synced (`cutShort`); a game not judged yet this launch is judged here. */
    fun openable(game: Game): List<SaveSlot> {
        val all = saves(game)
        val cut = cutShort[game.id] ?: return SaveFiles.openable(all, SaveFiles.files(game))
        return all.filter { it.slot !in cut }
    }
    /** A save of this game is cut short, by the same judgement as `openable`. */
    fun isCutShort(slot: Int, game: Game): Boolean = cutShort[game.id]?.contains(slot) ?: SaveFiles.cutShort(slot, game)

    /** Each game's slots whose files are cut short (SaveFiles.cutShort), judged where its saves are
     *  synced from the files (`refreshSaves`, `syncSaves`), so the views never read a save file in
     *  composition. A game whose files changed otherwise (a save moved or removed) is dropped, to be
     *  judged afresh. */
    private var cutShort by mutableStateOf(mapOf<String, Set<Int>>())
    private fun judge(game: Game, files: Map<Int, java.io.File>) {
        val cut = SaveFiles.cutShortSlots(files)
        if (cutShort[game.id] != cut) cutShort = cutShort + (game.id to cut)
    }
    private fun forgetCutShort(game: Game) { if (game.id in cutShort) cutShort = cutShort - game.id }
    /** The save Continue loads: the newest that can be opened, quick, kept or auto. Newest by
     *  when it was written, not by its journal's run time: after a rewind the newest save is
     *  the honest place to go on from, even with less played in it. A newer save cut short is
     *  passed over (PlayView says so as the game comes up). Null where Continue can't open a
     *  save (canContinue) or there is none yet: PLAY instead. */
    fun continueSave(game: Game): SaveSlot? = if (canContinue(game)) openable(game).firstOrNull() else null
    fun newestSlot(game: Game): Int? = continueSave(game)?.slot

    /** The picture of where a game is: the save Continue loads (`fromSave`: its verb bar is left
     *  off, Game.room), else the game's own scene (Game.scene); null with neither. Home's hero and a
     *  game's details show it. */
    fun scene(game: Game): Pair<ImageBitmap, Boolean>? {
        continueSave(game)?.let(::picture)?.let { return it.asImageBitmap() to true }
        return Feed.image(game.scene)?.let { it to false }
    }

    /** A save's picture as the shelves show it: on the shelf's own pixel, a VGA game's. A
     *  high-resolution game's (Grim, Blade Runner, The 7th Guest: 640 wide) is averaged down by a
     *  whole number until it's no wider than the VGA screen, then drawn sharp like everything
     *  else; full size it looked like a photo on a pixel-art page (24 Dec 2026). The file
     *  keeps the whole picture: only what's shown is smaller. */
    fun picture(save: SaveSlot): Bitmap? {
        val name = save.thumbnail ?: return null
        val game = Catalog.game(save.gameID) ?: return null
        return BitmapFactory.decodeFile(File(Paths.saves(game), name).path)?.let(::onTheGrid)
    }

    /** onTheGrid's bitmap half: the pixels out, averaged (`gridPixels`), and back. */
    fun onTheGrid(image: Bitmap): Bitmap {
        val factor = gridFactor(image.width)
        if (factor <= 1) return image
        val w = image.width; val h = image.height
        val pixels = IntArray(w * h).also { image.getPixels(it, 0, w, 0, 0, w, h) }
        val out = gridPixels(pixels, w, h, factor)
        return Bitmap.createBitmap(out, w / factor, h / factor, Bitmap.Config.ARGB_8888)
    }

    /** What Rewind and the game page show: quicksaves and kept moments, newest first. A save cut
     *  short (SaveFiles.cutShort) is never offered. */
    fun moments(game: Game) = openable(game).filter { it.kind != SaveFiles.Kind.Auto }
    /** What Quickload loads: the newest quicksave that can be opened, by time (never by slot number). */
    fun newestQuicksave(game: Game) = openable(game).firstOrNull { it.kind == SaveFiles.Kind.Quick }

    /** What the app named each save it made, by game and slot, for engines that don't report it back. */
    private val givenNames = HashMap<String, HashMap<Int, String>>()
    fun noteName(name: String, slot: Int, game: Game) { givenNames.getOrPut(game.id) { HashMap() }[slot] = name }

    // MARK: The rotations (autosaves 1-5, quicksaves 6-10), self-healing

    /** Where the next autosave or quicksave goes, made ready: an empty slot of its five, else the
     *  oldest of its own kind there. A save of another kind found there is moved to a free kept
     *  slot first: never written over. Null only if there's nowhere left. */
    fun nextSlot(kind: SaveFiles.Kind, game: Game): Int? {
        val range = SaveFiles.slots(kind, game.id)
        val here = HashMap<Int, SaveSlot>().also { m -> saves(game).forEach { m.putIfAbsent(it.slot, it) } }
        val files = SaveFiles.files(game)
        range.firstOrNull { here[it] == null && files[it] == null }?.let { return it }
        range.mapNotNull { here[it] }.firstOrNull { it.kind != kind }?.let { stranger -> return if (moveToKept(stranger, game)) stranger.slot else null }
        return range.mapNotNull { here[it] }.minByOrNull { it.date }?.slot
    }

    /** After a rotation write: once all five of its slots hold that kind, any older save of the
     *  same kind outside them has had its day and goes. Kept moments never do. */
    fun tidy(kind: SaveFiles.Kind, game: Game) {
        if (kind == SaveFiles.Kind.Kept) return
        val range = SaveFiles.slots(kind, game.id)
        val mine = saves(game).filter { it.kind == kind }
        val inRange = mine.filter { it.slot in range }
        if (inRange.size != range.count()) return
        val oldest = inRange.minOf { it.date }
        for (stray in mine) if (stray.slot !in range && stray.date.isBefore(oldest)) {
            AppLog.note("saves", "${game.id} ${SaveFiles.label(kind)} slot ${stray.slot} tidied away (older than its rotation)")
            remove(stray, game)
        }
    }

    /** The lowest kept-moment slot that is free both on disk and in the list. */
    fun freeKeptSlot(game: Game): Int? = SaveFiles.freeSlot(SaveFiles.files(game).keys + saves(game).map { it.slot }, game.id)

    /** A kept slot for a new kept moment (Save this moment, a seam, a kept copy): the lowest free
     *  one; with none free, the oldest seam goes (copied to SaveHistory first: never lost) and its
     *  slot is the one. Null only when the player's own kept moments fill every slot: those are
     *  never touched. */
    fun makeKeptRoom(game: Game): Int? {
        freeKeptSlot(game)?.let { return it }
        retireSeams(game, leaving = seams(game).size - 1)
        return freeKeptSlot(game)
    }

    /** Before a new seam: the newest `SaveFiles.SEAMS_KEPT - 1` stay, so with it there are five. */
    fun makeSeamRoom(game: Game) = retireSeams(game, leaving = SaveFiles.SEAMS_KEPT - 1)

    /** A game's seams, newest first. */
    private fun seams(game: Game): List<SaveSlot> = saves(game).filter { it.isSeam }

    /** All but the newest `leaving` seams go, each copied to SaveHistory first (`remove`). */
    private fun retireSeams(game: Game, leaving: Int) {
        for (old in seams(game).drop(maxOf(0, leaving))) {
            AppLog.note("saves", "${game.id} seam in slot ${old.slot} retired to History (the newest ${SaveFiles.SEAMS_KEPT} stay)")
            remove(old, game)
        }
    }

    /** The picture's file name under Saves/, if the slot has one. */
    private fun pictureName(slot: Int, game: Game): String? =
        if (SaveFiles.picture(slot, game).exists()) SaveFiles.pictureName(slot, game.id) else null

    /** A save, its journal and its picture, moved to the lowest free kept slot. */
    private fun moveToKept(save: SaveSlot, game: Game): Boolean {
        val to = makeKeptRoom(game) ?: return false
        if (!SaveFiles.carry(save.slot, to, game, copy = false)) return false
        saves = saves.map { if (it.gameID == game.id && it.slot == save.slot) it.copy(slot = to, thumbnail = pictureName(to, game)) else it }
        forgetCutShort(game)
        persist()
        AppLog.note("saves", "${game.id} slot ${save.slot} moved to kept slot $to")
        return true
    }

    private fun remove(save: SaveSlot, game: Game) {
        SaveHistory.keep(save.slot, game)     // never just gone
        SaveFiles.remove(save.slot, game)
        givenNames[game.id]?.remove(save.slot)    // a name given to what was here isn't the next save's
        saves = saves.filterNot { it.gameID == game.id && it.slot == save.slot }
        forgetCutShort(game)
        persist()
    }

    /** Where you are in the game: the save Continue would load (the newest), else the live
     *  journal's last reading. Not the furthest save: loading an older one takes you back. 100% only
     *  while this playthrough has reached the ending, 99% at most before (Completion.shown). */
    fun progress(game: Game): Double =
        Completion.shown(latestSave(game)?.progress ?: owned[game.id]?.hintProgress ?: 0.0, playthroughFinished(game))
    /** `progress` as the whole percentage every screen shows (Format.percent). */
    fun percent(game: Game): Int = Format.percent(progress(game))

    fun setHintProgress(game: Game, value: Double) {
        val entry = owned[game.id] ?: return
        owned = owned + (game.id to entry.copy(hintProgress = value))
        persist()
    }

    fun playTime(game: Game): Double = owned[game.id]?.totalPlayTime ?: 0.0

    // MARK: Completion

    /** When the game was first completed (Completion); null if it never has been here. */
    fun completedOn(game: Game): Instant? = completions[game.id]?.first
    fun isCompleted(game: Game): Boolean = completions[game.id] != null
    /** Library › THE END's cabinet (TrophyCabinet): every game the player has finished, the newest
     *  first completion first. A game no longer on the device keeps its place (the record is the player's). */
    val finishedGames: List<Game>
        get() = completions.entries.sortedByDescending { it.value.first }.mapNotNull { Catalog.game(it.key) }

    /** The current playthrough has reached the ending: 100% and a full bar, and the page's way on
     *  is to play again. It stops being so once the player starts again, rewinds or plays on from a
     *  save: any save newer than the ending whose journal isn't past it (an autosave as the finale
     *  plays on is) is a playthrough going on. */
    fun playthroughFinished(game: Game): Boolean {
        val at = finished[game.id] ?: return false
        return saves(game).none { it.date > at && it.story?.ended != true }
    }

    /** The player reached THE END live (Completion: the book's end flag held in play): completed
     *  from now on (the first date stays), and this playthrough is finished. */
    fun markEnding(game: Game, at: Instant = Instant.now()) {
        val old = completions[game.id]
        val record = (old ?: Completion.Record(at, emptyList())).let { it.copy(finishes = it.finishes + at) }
        celebration = Completion.Finish(game.id, at, again = old != null, before = finishedGames.size)
        completions = completions + (game.id to record)
        Completion.Store.save(completions)
        finished = finished + (game.id to at)
        persist()
        AppLog.note("completion", "${game.id} completed (first ${record.first}, finish ${record.finishes.size}), this playthrough finished")
    }

    /** Completed in hindsight (Completion): a save whose own journal is at or past THE END
     *  (`SaveStory.ended`) stamps its game with that save's date, the earliest such save's if
     *  several, shown with that save's own run time (0, no time on the card, when it has none); no
     *  celebration. Each launch and each book that arrives runs it (rescore), so it changes nothing
     *  the second time: a game already completed only has its first date moved back. The playthrough
     *  is finished whenever the live journal, the current playthrough's, is at or past THE END
     *  (Completion.reached, the saves' own rule): as of its newest save at the end too, so an
     *  autosave made there later is no playthrough going on (playthroughFinished). After Start
     *  again, a rewind or the game's own restart the live journal is a new or earlier one, so never then. */
    private fun endingsInHindsight() {
        for ((id, list) in saves.filter { it.story?.ended == true }.groupBy { it.gameID }) {
            val game = Catalog.game(id) ?: continue
            val first = list.minBy { it.date }; val earliest = first.date; val latest = list.maxOf { it.date }
            val record = completions[game.id]
            if (record != null) {
                if (earliest < record.first) {
                    val finishes = if (earliest in record.finishes) record.finishes else (record.finishes + earliest).sorted()
                    completions = completions + (game.id to record.copy(first = earliest, finishes = finishes))
                    Completion.Store.save(completions)
                    AppLog.note("completion", "${game.id} first completed earlier, by a save of $earliest")
                }
            } else {
                completions = completions + (game.id to Completion.Record(earliest, listOf(earliest), first.playTime))
                Completion.Store.save(completions)
                AppLog.note("completion", "${game.id} completed in hindsight (a save of $earliest is past THE END)")
            }
            // The current playthrough is the live journal: at or past THE END by the same proof as
            // a save's (Completion.reached; a journal from before 1.6.2 never kept `ended` itself),
            // it is finished as of its newest save there too: one whose own journal is past THE END,
            // or one with no journal of its own (an autosave, told by the live journal).
            val book = HintBook.load(id) ?: continue
            if (!Completion.reached(Journal.load(id), book)) continue
            val atEnd = saves(game).filter { it.kind == SaveFiles.Kind.Auto && Journal.load(id, it.slot) == null }.maxOfOrNull { it.date }
            val at = maxOf(latest, atEnd ?: latest)
            if ((finished[game.id] ?: Instant.MIN) < at) {
                finished = finished + (game.id to at)
                persist()
                AppLog.note("completion", "${game.id} this playthrough is finished, as of $at")
            }
        }
    }

    /** THE END's reveal, See your collection: the celebration seen, the frame on its way to the collection.
     *  (The finish itself was recorded the moment the game ended, pressed or not: Completion.) */
    fun showInCollection() {
        val id = celebration?.gameID
        celebrated()
        cabinetArrival = id
    }

    /** The celebration has been seen: the play time it showed is kept with the first finish. */
    fun celebrated() {
        val c = celebration ?: return
        celebration = null
        val r = completions[c.gameID] ?: return
        if (r.played == null) {
            completions = completions + (c.gameID to r.copy(played = owned[c.gameID]?.totalPlayTime))
            Completion.Store.save(completions)
        }
    }

    /** The finishes so far (the first and every one), for the card the stamp opens. */
    fun completion(game: Game): Completion.Record? = completions[game.id]
    /** A finish's play time, as the stamp's card and a frame's record show it: the time kept with
     *  the first finish, else the game's play time now. */
    fun playedToFinish(game: Game): Double = completions[game.id]?.played ?: playTime(game)

    /** Debug only (`-completed`/`-uncompleted`, read only by DevLaunch, whose DevArgs are empty in a release): the stamp set or taken away, for screenshots. */
    fun setCompleted(game: Game, on: Boolean, celebrate: Boolean = true) {
        if (on) { markEnding(game); if (!celebrate) celebrated(); return }
        completions = completions - game.id; Completion.Store.save(completions)
        finished = finished - game.id; persist()
    }

    /** The game began a new playthrough by itself after THE END (HintMatcher.EndEvent.NewPlaythrough). */
    fun newPlaythrough(game: Game) = playthroughGoesOn(game)

    /** A new playthrough (a new game, a rewind, a reset): the old one's ending is behind it. */
    private fun playthroughGoesOn(game: Game) {
        if (game.id !in finished) return
        finished = finished - game.id
        persist()
    }

    // MARK: Storage

    private val sizeCache = HashMap<String, Long>()

    /** The game's files on this device, in bytes, measured once per launch. */
    fun sizeOnDevice(game: Game): Long = sizeCache.getOrPut(game.id) {
        Paths.root(game).walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** What the copy here brings, for its badges: the files' features, read once per placement,
     *  asked again when the folder's top changes (an add-on lands), and MT-32 as it stands now. */
    fun features(game: Game): List<Installer.Feature> {
        val stamp = Paths.game(game).lastModified()
        val files = featureCache[game.id]?.takeIf { it.first == stamp }?.second
            ?: Installer.fileFeatures(game).also { featureCache[game.id] = stamp to it }
        return files + if (MT32.status(game, copy(game)).plays) listOf(Installer.Feature.Mt32) else emptyList()
    }
    private val featureCache = HashMap<String, Pair<Long, List<Installer.Feature>>>()

    fun lastPlayed(game: Game): Instant? = owned[game.id]?.lastPlayed

    // MARK: Mutations

    /** `origin` is given when new files were just put in place: the copy may be another edition
     *  now, so what ScummVM said about the old one is forgotten and asked again. */
    fun markInstalled(game: Game, folder: String, origin: InstallOrigin? = null) {
        sizeCache.remove(game.id); featureCache.remove(game.id)
        val now = Instant.now()
        val entry = owned[game.id]?.let { e ->
            var n = e.copy(onDevice = true, folder = folder)
            // New files: their language is the one asked of GOG, until ScummVM has looked (identifyCopies).
            if (origin != null) n = n.copy(origin = origin, copy = null, placedAt = now, language = origin.language, chose = null, languages = null)
            n
        } ?: InstalledGame(game.id, now, folder, null, 0.0, true, origin = origin, placedAt = if (origin == null) null else now, language = origin?.language)
        owned = owned + (game.id to entry)
        persist()
        // New files may have mended a copy that lacked one (Upgrades' mend, or Add it again).
        if (origin != null && missingParts[game.id] != null) {
            val own = Paths.game(game)
            val part = if (Installer.detect(own, listOf(game)) != null) Installer.missingPart(game, own) else null
            missingParts = if (part == null) missingParts - game.id else missingParts + (game.id to part)
        }
    }

    // MARK: Your version

    fun copy(game: Game): DetectedCopy? = owned[game.id]?.copy
    fun origin(game: Game): InstallOrigin? = owned[game.id]?.origin
    fun placedAt(game: Game): Instant? = owned[game.id]?.placedAt

    /** The edition on this device, if the game list knows it. */
    fun edition(game: Game): GameEdition? = copy(game)?.let { game.versions?.edition(it) }

    private var identifying = false
    /** Every installed game ScummVM hasn't been asked about yet is identified from its folder: at
     *  launch and after each import. Never while a game runs. */
    suspend fun identifyCopies() {
        if (identifying) return
        identifying = true
        try {
            // (A copy identified before the library kept its languages is asked once more, for those alone.)
            // And one whose language was just changed, for the copy ScummVM names in that language.
            val todo = games.filter { owned[it.id]?.copy == null || owned[it.id]?.languages == null || it.id in relook }
            if (todo.isEmpty()) return
            relook.clear()
            val found = withContext(Dispatchers.IO) { ScummVMDetection.detect(todo.map { Paths.game(it) }) }
            var changed = false
            for ((game, copies) in todo.zip(found)) {
                // ScummVM sees the game it was filed as (a folder can hold a demo or an add-on too).
                val mine = if (copies.any { it.game == game.id }) copies.filter { it.game == game.id } else copies
                val first = mine.firstOrNull() ?: continue
                var entry = owned[game.id] ?: continue
                // The languages it can be played in: one of ScummVM's answers each, or the engine's own switch.
                val fresh = entry.copy == null
                entry = entry.copy(languages = GameLanguage.playable(mine))
                val speaks = GameLanguage.ordered(entry.languages ?: emptyList()).map { it.code }
                if (!fresh) {
                    // An identified copy stays as it was named, unless the player has chosen one of its languages since.
                    entry.language?.let { chosen -> mine.firstOrNull { GameLanguage.of(it.language)?.code == chosen } }?.let { entry = entry.copy(copy = it) }
                    owned = owned + (game.id to entry); changed = true; continue
                }
                // Newly placed files: the language asked of GOG holds if the copy has it; if ScummVM
                // names others and not that one, the copy is what it is (language(of:) reads it off).
                // (A copy ScummVM names no language for is taken at GOG's word.)
                entry.language?.let { asked -> if (speaks.isNotEmpty() && asked !in speaks) entry = entry.copy(language = null) }
                val copy = mine.firstOrNull { GameLanguage.of(it.language)?.code == entry.language } ?: first
                owned = owned + (game.id to entry.copy(copy = copy))
                changed = true
                AppLog.note("library", "${game.id} is ${copy.description} -> ${game.versions?.edition(copy)?.id ?: "no edition in the game list"}")
            }
            if (changed) persist()
        } finally { identifying = false }
    }
    private val relook = HashSet<String>()

    // MARK: Languages (docs/LANGUAGES.md)

    /** The language this game is played in here, the one rule (docs/LANGUAGES.md): the one chosen
     *  for it on its page; else Setup's preferred language where the copy holds it; else the one
     *  asked of GOG, or the copy's own as ScummVM names it; else English. What its page says, what
     *  a start is given (startLanguage) and what NudgeAI answers in. */
    fun language(game: Game): GameLanguage {
        val entry = owned[game.id] ?: return GameLanguage.english
        return language(chosen(entry), languages(game), GameLanguage.preferred, entry.language?.let(GameLanguage::of), GameLanguage.of(entry.copy?.language))
    }
    /** The player's own choice for this copy (setLanguage), if any. A language asked of GOG isn't
     *  one: it was the preferred language, or English, when the copy came. */
    private fun chosen(entry: InstalledGame): GameLanguage? {
        val l = entry.language?.let(GameLanguage::of) ?: return null
        return if (entry.chose ?: (entry.origin?.route != InstallOrigin.Route.Gog)) l else null
    }
    /** The languages the copy here can be played in, where there are two or more (English first when it has it). */
    fun languages(game: Game): List<GameLanguage> {
        val all = GameLanguage.ordered(owned[game.id]?.languages ?: emptyList())
        return if (all.size > 1) all else emptyList()
    }
    /** The start's word for the language (ScummVM's `--language`, in the copy's own code): the
     *  one it's played in (language), among those a copy holds, when that was chosen or isn't
     *  the copy's own; or a copy's one language when that isn't English, which is what ScummVM's
     *  launcher sets for it (without it Broken Sword, Simon and Kyrandia put English text and
     *  letters over a German copy's speech). An English copy played in English, and one ScummVM
     *  names no language for, starts as it always has. */
    fun startLanguage(game: Game): String? {
        val entry = owned[game.id] ?: return null
        val l = language(game); val own = GameLanguage.of(entry.copy?.language)
        if (l in languages(game) && (chosen(entry) != null || l != own))
            entry.languages?.firstOrNull { GameLanguage.of(it) == l }?.let { return it }
        val code = entry.copy?.language
        if (code != null && own != null && own != GameLanguage.english) return code
        return null
    }

    /** The player's choice among the languages the copy here holds: this game's alone (Setup's
     *  preferred language is not touched). Saves are not touched.
     *  ScummVM is asked again which copy this is, in that language (Your version). */
    fun setLanguage(language: GameLanguage, game: Game) {
        val entry = owned[game.id] ?: return
        if (language !in languages(game)) return
        owned = owned + (game.id to entry.copy(language = language.code, chose = true))
        persist()
        relook += game.id
        scope.launch { identifyCopies() }
    }

    /** Takes the game out of the library and frees the space: the Game files go, the folder with
     *  its saves and journal stays, so adding the game again picks up where it was. */
    fun removeFromDevice(game: Game) {
        if (owned[game.id] == null) return
        owned = owned - game.id
        sizeCache.remove(game.id); featureCache.remove(game.id)
        Paths.game(game).deleteRecursively()
        app.apexx.pointyclicky.services.Manuals.forget(game.id)      // our collection's manual goes with the files; saves stay
        // Nothing left to keep? Then no folder either.
        if (Paths.root(game).list()?.isEmpty() == true) Paths.root(game).delete()
        persist()
    }

    // MARK: Journals follow saves

    /** A save was written to `slot`: the live journal is copied beside it, with its run clock. */
    fun journalSaved(game: Game, slot: Int, run: Double?, seam: Boolean = false) {
        Journal.snapshot(game.id, slot, run, seam)
        Edition.stamp(game)
        // (iOS syncs the save to iCloud here; Android has no saves between devices: DECISIONS.md, Q2.)
    }

    /** A save was loaded from `slot`: its journal becomes the live one, if it has one. */
    fun journalLoaded(game: Game, slot: Int): Boolean = Journal.restore(game.id, slot)

    /** Back to a fresh game: every save and thumbnail for it goes, the play record is zeroed and
     *  the hint journal forgotten. The saves and journal aren't deleted: they wait a week in a
     *  hidden trash (Trash/<id>), so a reset can be taken back. */
    fun resetProgress(game: Game) {
        val bin = Paths.trash(game)
        bin.deleteRecursively(); bin.mkdirs()
        Paths.saves(game).renameTo(File(bin, Paths.SAVES_FOLDER))
        Paths.journal(game).renameTo(File(bin, Paths.JOURNAL_FOLDER))
        owned[game.id]?.let { e ->
            val record = JSONObject().put("played", e.totalPlayTime).put("hints", e.hintProgress ?: 0.0)
                .put("last", e.lastPlayed?.let { it.toEpochMilli() / 1000.0 } ?: 0.0)
            File(bin, "record.json").writeText(record.toString())
        }
        sizeCache.remove(game.id); featureCache.remove(game.id)
        saves = saves.filterNot { it.gameID == game.id }; forgetCutShort(game)
        finished = finished - game.id                 // the player's completion (Completion) stays
        owned[game.id]?.let { owned = owned + (game.id to it.copy(lastPlayed = null, totalPlayTime = 0.0, hintProgress = 0.0)) }
        persist()
    }

    /** Copies a save (with its journal and picture) into a kept-moment slot (makeKeptRoom), so it
     *  can't be written over. Returns the slot, or null if there's no room. */
    fun keepCopy(slot: Int, game: Game): Int? {
        val free = makeKeptRoom(game) ?: return null
        if (!SaveFiles.carry(slot, free, game, copy = true)) return null
        scope.launch { refreshSaves() }
        return free
    }

    /** What keeping the place Continue would load came to. */
    sealed interface Kept {
        /** Copied into this kept slot. */
        data class Done(val slot: Int) : Kept
        /** Nothing to keep: no save, the newest is a kept moment, or it is kept already. */
        data object Nothing : Kept
        /** The player's own kept moments fill every kept slot. */
        data object NoRoom : Kept
        /** There was room, but the copy failed. */
        data object Failed : Kept
    }

    /** "Start a new game" and a rewind from a game's page share this: the save Continue would load,
     *  copied into a kept slot (marked as the seam for a rewind), unless it is a kept moment already
     *  or this very save was kept as one before (pressed twice without playing). */
    private fun keepNewest(game: Game, seam: Boolean): Kept {
        if (savesInOwnMenu(game)) return Kept.Nothing
        val newest = latestSave(game) ?: return Kept.Nothing
        if (newest.kind == SaveFiles.Kind.Kept) return Kept.Nothing
        if (saves(game).any { it.kind == SaveFiles.Kind.Kept && (!seam || it.isSeam) && it.date == newest.date }) return Kept.Nothing
        if (seam) makeSeamRoom(game)
        if (makeKeptRoom(game) == null) return Kept.NoRoom
        val slot = keepCopy(newest.slot, game) ?: return Kept.Failed
        if (seam) Journal.markSeam(game.id, slot)
        AppLog.note("saves", "${game.id} ${if (seam) "rewind" else "new game"}; the place you were (slot ${newest.slot}) kept in slot $slot")
        return Kept.Done(slot)
    }

    /** "Start a new game" (the game page, confirmed): nothing of the old run is lost. The place you
     *  were, the save Continue would load, is copied into a kept moment, so it stays on the page and
     *  in Rewind however many new saves follow; each one written over is copied to SaveHistory
     *  first; so is the live journal, before the new game's blank one replaces it (Recorder). Kept
     *  moments are never touched. */
    fun startNewGame(game: Game): Kept { playthroughGoesOn(game); return keepNewest(game, seam = false) }

    /** Before a rewind from a game's page (the game not running): the place Continue would load is
     *  copied into a kept slot as the seam ("Before you went back"), so the rewind can be taken back.
     *  Rewind only on `Done` or `Nothing`. In play the place is saved instead (PlaySession.keepPlace). */
    fun keepPlace(game: Game): Kept {
        val kept = keepNewest(game, seam = true)
        if (kept is Kept.Done || kept is Kept.Nothing) playthroughGoesOn(game)    // the rewind goes ahead
        return kept
    }

    /** A reset can be taken back within the week, as long as no new save has been made since. */
    fun canUndoReset(game: Game): Boolean =
        File(Paths.trash(game), Paths.SAVES_FOLDER).exists() && SaveFiles.files(game).isEmpty()

    fun undoReset(game: Game) {
        val bin = Paths.trash(game)
        Paths.root(game).mkdirs()
        Paths.saves(game).deleteRecursively(); Paths.journal(game).deleteRecursively()
        File(bin, Paths.SAVES_FOLDER).renameTo(Paths.saves(game))
        File(bin, Paths.JOURNAL_FOLDER).renameTo(Paths.journal(game))
        runCatching { JSONObject(File(bin, "record.json").readText()) }.getOrNull()?.let { r ->
            owned[game.id]?.let { e ->
                val last = r.optDouble("last", 0.0)
                owned = owned + (game.id to e.copy(totalPlayTime = r.optDouble("played", 0.0), hintProgress = r.optDouble("hints", 0.0),
                    lastPlayed = if (last > 0) Instant.ofEpochMilli((last * 1000).toLong()) else e.lastPlayed))
            }
        }
        bin.deleteRecursively()
        persist()
        scope.launch { refreshSaves() }
    }

    /** The moment a game starts it is "now playing". */
    fun touch(game: Game) {
        val e = owned[game.id] ?: return
        owned = owned + (game.id to e.copy(lastPlayed = Instant.now()))
        persist()
    }

    /** Looks at the save files on disk, no engine needed, so the shelf is right after a
     *  swipe-away or a reinstall. A save the library hasn't met yet gets a plain label. A game
     *  with saves but no play record is dated by its newest save. `only`: just that game's saves. */
    suspend fun refreshSaves(only: Game? = null) {
        val arrived = ArrayList<Game>()
        var changed = false
        var list = saves
        var own = owned
        for (game in only?.let { g -> games.filter { it.id == g.id } } ?: games) {
            val files = SaveFiles.files(game)
            judge(game, files)
            // A save whose file has gone must not linger as the "newest" one.
            val before = list.size
            list = list.filterNot { it.gameID == game.id && files[it.slot] == null }
            if (list.size != before) changed = true
            var newest: Instant? = null
            for ((slot, file) in files) {
                // The file's own time, to the second, decides which save is newest.
                val date = Instant.ofEpochMilli(file.lastModified())
                newest = if (newest == null || date.isAfter(newest)) date else newest
                val i = list.indexOfFirst { it.gameID == game.id && it.slot == slot }
                if (i >= 0) {
                    var s = list[i]
                    if (s.date != date) { s = s.copy(date = date); changed = true }
                    if (s.thumbnail == null) pictureName(slot, game)?.let { s = s.copy(thumbnail = it); changed = true }
                    if (s != list[i]) list = list.toMutableList().also { it[i] = s }
                } else {
                    // A save the library hasn't met is scored from its own journal, and named by its engine below.
                    if (arrived.lastOrNull()?.id != game.id) arrived += game
                    val kind = SaveFiles.kind(slot, "")
                    val story = SaveStory.of(game.id, slot, kind == SaveFiles.Kind.Auto)
                    list = list + SaveSlot(slot, game.id, SaveFiles.label(kind), date, story?.run ?: 0.0, story?.progress ?: 0.0,
                        pictureName(slot, game), story, true)
                    changed = true
                }
            }
            val e = own[game.id]
            if (e?.lastPlayed == null && newest != null && e != null) { own = own + (game.id to e.copy(lastPlayed = newest)); changed = true }
        }
        saves = list; owned = own
        if (changed) persist()
        // Saves that arrived from elsewhere get their own names and pictures from the engine.
        for (game in arrived) {
            val listed = listSaves(game)
            if (listed.isNotEmpty()) syncSaves(game, listed)
        }
    }

    fun recordSession(game: Game, duration: Double) {
        val e = owned[game.id] ?: return
        owned = owned + (game.id to e.copy(lastPlayed = Instant.now(), totalPlayTime = e.totalPlayTime + duration))
        persist()
    }

    /** Scores every save again from its journal: at launch, and whenever a walkthrough or room
     *  map arrives or changes, so it counts for saves made before it existed. */
    fun rescore() {
        var changed = false
        saves = saves.map { s ->
            var n = s
            val story = SaveStory.of(s.gameID, s.slot, s.kind == SaveFiles.Kind.Auto)
            if (story != s.story) { n = n.copy(story = story); changed = true }
            // A time cached before it was always this run's may be the game's total.
            if (s.runTime != true) { n = n.copy(playTime = story?.run ?: 0.0, runTime = true); changed = true }
            val p = story?.progress
            if (p != null && p != s.progress) { n = n.copy(progress = p); changed = true }
            n
        }
        if (changed) persist()
        endingsInHindsight()
    }

    /** Mirrors the engine's own save slots so the library can show them with the engine off.
     *  Pictures are kept as PNGs under Saves/ (SaveFiles.picture). */
    fun syncSaves(game: Game, engineSaves: List<EngineSave>) {
        // Names the library already knows, and ones the app just gave.
        val known = HashMap<Int, String>().also { m -> saves.filter { it.gameID == game.id }.forEach { m.putIfAbsent(it.slot, it.description) } }
        givenNames[game.id]?.let { known.putAll(it) }
        val list = saves.filterNot { it.gameID == game.id }.toMutableList()
        val files = SaveFiles.files(game)
        judge(game, files)
        for (s0 in engineSaves) {
            var s = s0
            val usable = s.name.isNotEmpty() && !Regex("^[\\w-]+\\.[0-9]{2,3}$").matches(s.name)
            if (!usable) known[s.slot]?.takeIf { it.isNotEmpty() }?.let { s = s.named(it) }
            // The picture the app took as it made this save (sharp, full size); else the engine's own
            // thumbnail where it keeps one (a save from the game's own menu, or one made before the
            // app took its own). Steel Sky and others store none.
            var file = pictureName(s.slot, game)
            if (!SaveFiles.pictureIsCurrent(s.slot, game)) s.thumbnail?.let { bmp ->
                file = SaveFiles.pictureName(s.slot, game.id)
                Paths.writeAtomically(SaveFiles.picture(s.slot, game), ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
            }
            val written = files[s.slot]?.let { Instant.ofEpochMilli(it.lastModified()) }
            val kind = SaveFiles.kind(s.slot, s.name)
            // Play time: the engine's own; else the save journal's run clock; else none.
            val story = SaveStory.of(game.id, s.slot, kind == SaveFiles.Kind.Auto)
            list += SaveSlot(s.slot, game.id, s.name, written ?: s.date ?: Instant.now(),
                if (s.playTime > 0) s.playTime else story?.run ?: 0.0, story?.progress ?: 0.0, file, story, true)
        }
        saves = list
        persist()
    }

    /** "Reset to a fresh install" (Setup › Start over): this device as if the app had just been
     *  installed. Every game, save, journal, the reset bin, save history and every setting go.
     *  Kept: the PointyClicky+ subscription (the store holds it), the server's game list,
     *  walkthroughs and maps (a reinstall fetches the same). */
    fun resetToFreshInstall() {
        owned = emptyMap(); saves = emptyList(); cutShort = emptyMap()
        completions = emptyMap(); finished = emptyMap()     // completions.json goes with the rest of appSupport
        sizeCache.clear(); featureCache.clear()
        Paths.documents.listFiles()?.forEach { it.deleteRecursively() }
        val keep = setOf(Feed.folder, Shelves.booksFolder, Shelves.mapsFolder).map { it.name }.toSet()
        Paths.appSupport.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
        Prefs.clear()
        Extras.lock()
        MT32.reload()
        Downloads.forget()
        Installer.forgetWelcome()
        Paths.ensure()
        persist()
        Feed.redraw()      // every screen from the top, as on first launch
    }

    // MARK: Imported games

    private fun importedGame(entry: InstalledGame) =
        Game(entry.gameID, entry.folder, developer = "Imported", cover = "cover-generic", source = GameSource.Imported)

    // MARK: Persistence

    private fun persist() = store.save(owned, saves, finished)

    // Last in the class: Kotlin gives properties their values in the order written, and the scan
    // below marks games installed, which reaches the caches above (written under this block, they
    // were still null: a launch that found a folder the record didn't have, or had under another
    // name, crashed before the first screen. android/tools/uxlint.sh holds the order).
    init {
        Paths.prepare()
        store.load()?.let { state ->
            // A game is in the library only while its files are here.
            owned = state.installed.filterValues { it.onDevice }
            saves = state.saves
            finished = state.finished
        }
        rescan()
    }

    companion object {
        private const val ENGINE_SAVES_KEY = "engineSaves."
        lateinit var shared: Library; private set
        fun start() { shared = Library() }
        /** The language rule itself (GOGTest checks it): `holds`, the languages the copy can be played in where
         *  there are several; `asked`, the language asked of GOG; `own`, the copy's as ScummVM names it. */
        fun language(chosen: GameLanguage?, holds: List<GameLanguage>, preferred: GameLanguage, asked: GameLanguage?, own: GameLanguage?): GameLanguage =
            chosen ?: (if (preferred in holds) preferred else null) ?: asked ?: own ?: GameLanguage.english
        /** The engine's own list of a game's saves, with the engine idle (ScummVMEngine.listSaves):
         *  set by the engine's part of the port; empty until then. */
        var listSaves: suspend (Game) -> List<EngineSave> = { emptyList() }

        /** By how much a picture this wide is cut down to sit on the VGA grid: the whole number
         *  that brings it to no wider than the VGA screen (1: it's there already). */
        fun gridFactor(width: Int): Int = ceil(width / PixelScale.vga.width.toDouble()).toInt()

        /** ARGB pixels averaged down by `factor` (each factor × factor block one pixel, every
         *  channel its block's mean: averaged, not one pixel in every few picked; the edge's
         *  leftover rows and columns dropped, as iOS's whole-number size drops them). Pure, for JUnit. */
        fun gridPixels(pixels: IntArray, width: Int, height: Int, factor: Int): IntArray {
            val w = width / factor; val h = height / factor; val n = factor * factor
            val out = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var a = 0; var r = 0; var g = 0; var b = 0
                for (dy in 0 until factor) for (dx in 0 until factor) {
                    val p = pixels[(y * factor + dy) * width + x * factor + dx]
                    a += p ushr 24; r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
                }
                out[y * w + x] = ((a + n / 2) / n shl 24) or ((r + n / 2) / n shl 16) or ((g + n / 2) / n shl 8) or ((b + n / 2) / n)
            }
            return out
        }
    }
}

val LocalLibrary = staticCompositionLocalOf<Library> { error("no library") }

/** library.json, with the last good copy beside it as library.json.bak. A file that won't read
 *  at all is set aside (library.bad.json) rather than written over, and the backup is read
 *  instead. Entry by entry: one entry that won't read is dropped, not the whole play record. */
class LibraryStore {
    companion object { val file: File get() = File(Paths.appSupport, "library.json") }
    class State(val installed: Map<String, InstalledGame>, val saves: List<SaveSlot>, val finished: Map<String, Instant>)

    private val file get() = Companion.file
    private val backup get() = File(Paths.appSupport, "library.json.bak")

    private fun decode(text: String): State {
        val o = JSONObject(text)
        val installed = HashMap<String, InstalledGame>()
        o.optJSONObject("installed")?.let { i -> i.keys().forEach { k -> runCatching { installed[k] = InstalledGame.decode(i.getJSONObject(k)) } } }
        val saves = o.optJSONArray("saves")?.let { a -> (0 until a.length()).mapNotNull { runCatching { SaveSlot.decode(a.getJSONObject(it)) }.getOrNull() } } ?: emptyList()
        // Library.finished: the playthrough that reached each game's ending, and when.
        val finished = o.obj("finished")?.let { f -> f.keys().asSequence().mapNotNull { k -> f.dbl(k)?.let { k to Json.date(it) } }.toMap() } ?: emptyMap()
        return State(installed, saves, finished)
    }

    fun load(): State? {
        if (file.exists()) {
            runCatching { decode(file.readText()) }.getOrNull()?.let { return it }
            AppLog.warn("library", "library.json won't read; set aside, reading the backup")
            val bad = File(Paths.appSupport, "library.bad.json")
            bad.delete(); file.renameTo(bad)
        }
        return runCatching { decode(backup.readText()) }.getOrNull()
    }

    fun save(installed: Map<String, InstalledGame>, saves: List<SaveSlot>, finished: Map<String, Instant>) {
        Paths.appSupport.mkdirs()
        val o = JSONObject().put("installed", JSONObject().apply { installed.forEach { (k, v) -> put(k, v.encode()) } })
            .put("saves", JSONArray().apply { saves.forEach { put(it.encode()) } })
            .put("finished", JSONObject().apply { finished.forEach { (k, v) -> put(k, Json.seconds(v)) } })
        if (file.exists()) { backup.delete(); file.copyTo(backup) }
        Paths.writeAtomically(file, o.toString().toByteArray())
    }
}
