// Twin: Catalog.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.services.Feed
import org.json.JSONObject
import java.io.File

/** The games PointyClicky supports, from the feed: the master list's games whose details are
 *  written. "wall" is the Hall of Fame, in the studio's order. */
object Catalog {
    private class FileData(val wall: List<String>, val games: List<Game>, val disclosures: Map<String, String>, val controls: JSONObject?)

    private fun parse(text: String): FileData {
        val o = JSONObject(text)
        return FileData(
            Json.strings(o.getJSONArray("wall")), Json.objects(o.getJSONArray("games")).map(Game::decode),
            Json.stringMap(o.obj("disclosures")), o.obj("controls"),
        )
    }

    /** The feed the server last sent. Nothing ships in the app: until the first feed arrives
     *  (seconds after install) the catalogue is empty. */
    private fun load(): FileData {
        var f = runCatching { parse(Feed.catalogFile.readText()) }.getOrNull() ?: FileData(emptyList(), emptyList(), emptyMap(), null)
        if (BuildConfig.DEBUG) {
            // Testing games before they're published: Documents/coming.json adds them on this
            // device only, and replaces a published game's details with its own. It may carry
            // the whole wall too.
            runCatching {
                val o = JSONObject(File(Paths.documents, "coming.json").readText())
                val coming = Json.objects(o.getJSONArray("games")).map(Game::decode)
                // A game already in the feed takes the local copy's details (testing a change to it),
                // but keeps the feed's manual when the copy names none: an old copy without manuals read
                // as every manual withdrawn, and Manuals deleted them (Simon's Monkey 2, 30 Dec 2026).
                val local = coming.associateBy { it.id }
                val games = f.games.map { live -> local[live.id]?.let { g -> if (g.manual == null) g.copy(manual = live.manual) else g } ?: live }
                val have = games.map { it.id }.toSet()
                f = FileData(
                    o.arr("wall")?.let(Json::strings) ?: f.wall, games + coming.filter { it.id !in have },
                    f.disclosures, o.obj("controls") ?: f.controls,
                )
            }
        }
        return f
    }

    /** One reading of the feed, never changed once made: a new feed swaps in a whole new one. */
    private class Snapshot(val file: FileData) {
        val byID: Map<String, Game> = LinkedHashMap<String, Game>().also { m -> file.games.forEach { m.putIfAbsent(it.id, it) } }
        val sharedFolders: Set<String> = Catalog.sharedFolders(file.games)
    }
    @Volatile private var current: Snapshot? = null
    private val snapshot: Snapshot get() = current ?: Snapshot(load()).also { current = it }

    /** A new feed has been written: read it. */
    fun reload() { current = Snapshot(load()) }
    fun decodes(text: String): Boolean = runCatching { parse(text) }.isSuccess

    val isEmpty: Boolean get() = snapshot.file.games.isEmpty()
    val all: List<Game> get() = snapshot.file.games
    /** The Hall of Fame: the games on the wall, box art first, in the wall's order. */
    val hallOfFame: List<Game> get() = snapshot.let { s -> s.file.wall.mapNotNull { s.byID[it] } }
    fun game(id: String): Game? = snapshot.byID[id]
    /** Short folder names (lowercased, as iOS, whose folders ignore case) that two or more games
     *  would take. Those games' folders carry their whole titles (Game.folderName). */
    val sharedFolders: Set<String> get() = snapshot.sharedFolders
    fun sharedFolders(games: List<Game>): Set<String> {
        val seen = HashSet<String>(); val shared = HashSet<String>()
        for (name in games.map { it.shortFolderName.lowercase() }) if (!seen.add(name)) shared += name
        return shared
    }
    /** The games that would share this folder's name by their short titles (none: it is one game's). */
    fun sharers(folder: String): List<Game> {
        val s = snapshot; val key = folder.lowercase()
        return if (key in s.sharedFolders) s.file.games.filter { it.shortFolderName.lowercase() == key } else emptyList()
    }
    /** What to say beside a store's link when it's an affiliate link. */
    fun disclosure(store: String): String? = snapshot.file.disclosures[store]
    /** The controls guide's families and games, as the feed has them (read by the controls guide). */
    val controls: JSONObject? get() = snapshot.file.controls
}
