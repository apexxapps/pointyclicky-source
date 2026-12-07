// Twin: Library.swift
package app.apexx.pointyclicky.models

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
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

    private val store = LibraryStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Games whose engine said, the last time they ran here, that it saves the game during play
     *  (Game.savesInOwnMenu's `engineSaves`). Kept here, where the views watch. */
    var engineSaves by mutableStateOf(Prefs.trueKeys(ENGINE_SAVES_KEY).map { it.removePrefix(ENGINE_SAVES_KEY) }.toSet()); private set

    /** The game saves only from its own menu (Game.savesInOwnMenu, with what its engine said). */
    fun savesInOwnMenu(game: Game) = game.savesInOwnMenu(game.id in engineSaves)
    /** Continue can open a save (Game.canContinue, with what its engine said). */
    fun canContinue(game: Game) = game.canContinue(game.id in engineSaves)
    /** Noted once the engine is up (`maxSlot` 0: not known yet). */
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
            val known = filed[name]?.let(Catalog::game)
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
            if (Installer.detect(own, listOf(game)) != null && Installer.missing(game, own) == null &&
                Paths.sweepLoose(Paths.root(game)) > 0) sizeCache.remove(game.id)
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
    /** Every other game you've started, most recent first. */
    val inProgress: List<Game> get() = startedGames.drop(1)

    fun saves(game: Game): List<SaveSlot> = saves.filter { it.gameID == game.id }.sortedByDescending { it.date }
    fun latestSave(game: Game): SaveSlot? = saves(game).firstOrNull()
    /** The save Continue loads: whichever is newest, quick, kept or auto. Null where Continue
     *  can't open a save (canContinue) or there is none yet: PLAY instead. */
    fun continueSave(game: Game): SaveSlot? = if (canContinue(game)) latestSave(game) else null
    fun newestSlot(game: Game): Int? = continueSave(game)?.slot

    /** A save's picture, if it has one. */
    fun picture(save: SaveSlot): Bitmap? {
        val name = save.thumbnail ?: return null
        val game = Catalog.game(save.gameID) ?: return null
        return BitmapFactory.decodeFile(File(Paths.saves(game), name).path)
    }

    /** What Rewind and the game page show: quicksaves and kept moments, newest first. */
    fun moments(game: Game) = saves(game).filter { it.kind != SaveFiles.Kind.Auto }
    /** What Quickload loads: the newest quicksave, by time (never by slot number). */
    fun newestQuicksave(game: Game) = saves(game).firstOrNull { it.kind == SaveFiles.Kind.Quick }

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
            Log.i("saves", "${game.id} ${SaveFiles.label(kind)} slot ${stray.slot} tidied away (older than its rotation)")
            remove(stray, game)
        }
    }

    /** The lowest kept-moment slot that is free both on disk and in the list. */
    fun freeKeptSlot(game: Game): Int? = SaveFiles.freeSlot(SaveFiles.files(game).keys + saves(game).map { it.slot }, game.id)

    /** The picture's file name under Saves/, if the slot has one. */
    private fun pictureName(slot: Int, game: Game): String? =
        if (SaveFiles.picture(slot, game).exists()) SaveFiles.pictureName(slot, game.id) else null

    /** A save, its journal and its picture, moved to the lowest free kept slot. */
    private fun moveToKept(save: SaveSlot, game: Game): Boolean {
        val to = freeKeptSlot(game) ?: return false
        if (!SaveFiles.carry(save.slot, to, game, copy = false)) return false
        saves = saves.map { if (it.gameID == game.id && it.slot == save.slot) it.copy(slot = to, thumbnail = pictureName(to, game)) else it }
        persist()
        Log.i("saves", "${game.id} slot ${save.slot} moved to kept slot $to")
        return true
    }

    private fun remove(save: SaveSlot, game: Game) {
        SaveHistory.keep(save.slot, game)     // never just gone
        SaveFiles.remove(save.slot, game)
        saves = saves.filterNot { it.gameID == game.id && it.slot == save.slot }
        persist()
    }

    /** Where you are in the game: the save Continue would load (the newest), else the live
     *  journal's last reading. Not the furthest save: loading an older one takes you back. */
    fun progress(game: Game): Double = latestSave(game)?.progress ?: owned[game.id]?.hintProgress ?: 0.0
    /** `progress` as the whole percentage every screen shows (Format.percent). */
    fun percent(game: Game): Int = Format.percent(progress(game))

    fun setHintProgress(game: Game, value: Double) {
        val entry = owned[game.id] ?: return
        owned = owned + (game.id to entry.copy(hintProgress = value))
        persist()
    }

    fun playTime(game: Game): Double = owned[game.id]?.totalPlayTime ?: 0.0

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
            if (origin != null) n = n.copy(origin = origin, copy = null, placedAt = now, language = origin.language, languages = null)
            n
        } ?: InstalledGame(game.id, now, folder, null, 0.0, true, origin = origin, placedAt = if (origin == null) null else now, language = origin?.language)
        owned = owned + (game.id to entry)
        persist()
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
                Log.i("library", "${game.id} is ${copy.description} -> ${game.versions?.edition(copy)?.id ?: "no edition in the game list"}")
            }
            if (changed) persist()
        } finally { identifying = false }
    }
    private val relook = HashSet<String>()

    // MARK: Languages (docs/LANGUAGES.md)

    /** The language this game is played in here: the one chosen, else the copy's own as ScummVM
     *  names it, else English. What its page says, and what NudgeAI answers in. */
    fun language(game: Game): GameLanguage {
        val entry = owned[game.id] ?: return GameLanguage.english
        return entry.language?.let(GameLanguage::of) ?: GameLanguage.of(entry.copy?.language) ?: GameLanguage.english
    }
    /** The languages the copy here can be played in, where there are two or more (English first when it has it). */
    fun languages(game: Game): List<GameLanguage> {
        val all = GameLanguage.ordered(owned[game.id]?.languages ?: emptyList())
        return if (all.size > 1) all else emptyList()
    }
    /** The start's word for the language (ScummVM's `--language`, in the copy's own code): the
     *  one chosen among those a copy holds; or a copy's one language when that isn't English,
     *  which is what ScummVM's launcher sets for it (without it Broken Sword, Simon and Kyrandia
     *  put English text and letters over a German copy's speech). An English copy, and one
     *  ScummVM names no language for, starts as it always has. */
    fun startLanguage(game: Game): String? {
        val entry = owned[game.id] ?: return null
        val chosen = entry.language
        if (chosen != null && languages(game).size > 1)
            entry.languages?.firstOrNull { GameLanguage.of(it)?.code == chosen }?.let { return it }
        val own = entry.copy?.language
        val l = GameLanguage.of(own)
        if (own != null && l != null && l != GameLanguage.english) return own
        return null
    }

    /** The player's choice among the languages the copy here holds: this game's alone (Setup's
     *  preferred language is not touched). Saves are not touched.
     *  ScummVM is asked again which copy this is, in that language (Your version). */
    fun setLanguage(language: GameLanguage, game: Game) {
        val entry = owned[game.id] ?: return
        if (language !in languages(game)) return
        owned = owned + (game.id to entry.copy(language = language.code))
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
        // Nothing left to keep? Then no folder either.
        if (Paths.root(game).list()?.isEmpty() == true) Paths.root(game).delete()
        persist()
    }

    // MARK: Journals follow saves

    /** A save was written to `slot`: the live journal is copied beside it, with its run clock. */
    fun journalSaved(game: Game, slot: Int, run: Double?) {
        Journal.snapshot(game.id, slot, run)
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
        saves = saves.filterNot { it.gameID == game.id }
        owned[game.id]?.let { owned = owned + (game.id to it.copy(lastPlayed = null, totalPlayTime = 0.0, hintProgress = 0.0)) }
        persist()
    }

    /** Copies a save (with its journal and picture) into the lowest free kept-moment slot. */
    fun keepCopy(slot: Int, game: Game): Int? {
        val free = freeKeptSlot(game) ?: return null
        if (!SaveFiles.carry(slot, free, game, copy = true)) return null
        scope.launch { refreshSaves() }
        return free
    }

    /** "Start a new game" (the game page, confirmed): nothing of the old run is lost. The place
     *  you were, the save Continue would load, is copied into a kept moment. Returns the kept
     *  slot, or null when nothing needed keeping. */
    fun startNewGame(game: Game): Int? {
        if (savesInOwnMenu(game)) return null
        val newest = latestSave(game) ?: return null
        if (newest.kind == SaveFiles.Kind.Kept) return null
        // Pressed twice without playing: the place is already kept.
        if (saves(game).any { it.kind == SaveFiles.Kind.Kept && it.date == newest.date }) return null
        val slot = keepCopy(newest.slot, game)
        Log.i("saves", "${game.id} new game; the place you were (slot ${newest.slot}) kept in slot ${slot ?: -1}")
        return slot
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
    }

    /** Mirrors the engine's own save slots so the library can show them with the engine off.
     *  Pictures are kept as PNGs under Saves/ (SaveFiles.picture). */
    fun syncSaves(game: Game, engineSaves: List<EngineSave>) {
        // Names the library already knows, and ones the app just gave.
        val known = HashMap<Int, String>().also { m -> saves.filter { it.gameID == game.id }.forEach { m.putIfAbsent(it.slot, it.description) } }
        givenNames[game.id]?.let { known.putAll(it) }
        val list = saves.filterNot { it.gameID == game.id }.toMutableList()
        for (s0 in engineSaves) {
            var s = s0
            val usable = s.name.isNotEmpty() && !Regex("^[\\w-]+\\.[0-9]{2,3}$").matches(s.name)
            if (!usable) known[s.slot]?.takeIf { it.isNotEmpty() }?.let { s = s.named(it) }
            // The engine's own thumbnail where it keeps one; else the picture the play screen took as it saved.
            var file = pictureName(s.slot, game)
            s.thumbnail?.let { bmp ->
                file = SaveFiles.pictureName(s.slot, game.id)
                Paths.writeAtomically(SaveFiles.picture(s.slot, game), ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
            }
            val written = SaveFiles.files(game)[s.slot]?.let { Instant.ofEpochMilli(it.lastModified()) }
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
        owned = emptyMap(); saves = emptyList()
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

    private fun persist() = store.save(owned, saves)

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
        }
        rescan()
    }

    companion object {
        private const val ENGINE_SAVES_KEY = "engineSaves."
        lateinit var shared: Library; private set
        fun start() { shared = Library() }
        /** The engine's own list of a game's saves, with the engine idle (ScummVMEngine.listSaves):
         *  set by the engine's part of the port; empty until then. */
        var listSaves: suspend (Game) -> List<EngineSave> = { emptyList() }
    }
}

val LocalLibrary = staticCompositionLocalOf<Library> { error("no library") }

/** library.json, with the last good copy beside it as library.json.bak. A file that won't read
 *  at all is set aside (library.bad.json) rather than written over, and the backup is read
 *  instead. Entry by entry: one entry that won't read is dropped, not the whole play record. */
class LibraryStore {
    class State(val installed: Map<String, InstalledGame>, val saves: List<SaveSlot>)

    private val file get() = File(Paths.appSupport, "library.json")
    private val backup get() = File(Paths.appSupport, "library.json.bak")

    private fun decode(text: String): State {
        val o = JSONObject(text)
        val installed = HashMap<String, InstalledGame>()
        o.optJSONObject("installed")?.let { i -> i.keys().forEach { k -> runCatching { installed[k] = InstalledGame.decode(i.getJSONObject(k)) } } }
        val saves = o.optJSONArray("saves")?.let { a -> (0 until a.length()).mapNotNull { runCatching { SaveSlot.decode(a.getJSONObject(it)) }.getOrNull() } } ?: emptyList()
        return State(installed, saves)
    }

    fun load(): State? {
        if (file.exists()) {
            runCatching { decode(file.readText()) }.getOrNull()?.let { return it }
            Log.w("library", "library.json won't read; set aside, reading the backup")
            val bad = File(Paths.appSupport, "library.bad.json")
            bad.delete(); file.renameTo(bad)
        }
        return runCatching { decode(backup.readText()) }.getOrNull()
    }

    fun save(installed: Map<String, InstalledGame>, saves: List<SaveSlot>) {
        Paths.appSupport.mkdirs()
        val o = JSONObject().put("installed", JSONObject().apply { installed.forEach { (k, v) -> put(k, v.encode()) } })
            .put("saves", JSONArray().apply { saves.forEach { put(it.encode()) } })
        if (file.exists()) { backup.delete(); file.copyTo(backup) }
        Paths.writeAtomically(file, o.toString().toByteArray())
    }
}
