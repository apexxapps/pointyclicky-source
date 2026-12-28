// Twin: GameSearch.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.services.Assets
import org.json.JSONObject
import java.text.Normalizer

/** Finding a game by what a player types (Add › All games), and the shelf's alphabetical order.
 *  The site's search does the same (site/build.py `search_name`): "monkey 2", "kings quest" and
 *  "sam and max" find their game. */
object GameSearch {
    private val marks = Regex("\\p{Mn}+")

    /** Lower case with the accents off: "deja vu" finds "Déjà Vu". */
    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(marks, "").replace("ł", "l")

    private val roman = mapOf("i" to "1", "ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9", "x" to "10")

    /** The words as players type them: no apostrophes, "&" as "and", any other punctuation a space. */
    private fun typed(folded: String): List<String> {
        val plain = folded.replace("'", "").replace("’", "").replace("&", " and ")
        val words = ArrayList<String>(); val word = StringBuilder()
        for (c in plain) {
            if (c.isLetterOrDigit()) word.append(c) else if (word.isNotEmpty()) { words += word.toString(); word.clear() }
        }
        if (word.isNotEmpty()) words += word.toString()
        return words
    }

    /** What a game is searched by: its title and other names, folded; then the same as typed, once
     *  with its Roman numerals and once with them as digits ("King's Quest V" is also "kings quest
     *  v" and "kings quest 5"). */
    fun name(title: String, also: String = ""): String {
        val folded = fold("$title $also"); val words = typed(folded)
        return listOf(folded, words.joinToString(" "), words.joinToString(" ") { roman[it] ?: it }).joinToString(" ")
    }

    /** What was typed, as words to look for (none: nothing to search by). */
    fun words(query: String): List<String> = typed(fold(query))

    /** Every word typed is somewhere in the name, in any order. */
    fun matches(name: String, words: List<String>): Boolean = words.isNotEmpty() && words.all { it in name }

    /** A game's other names (askable.json's `aliases`, the site's own list). */
    fun name(game: Game): String = name(game.title, (AskList.aliases[game.id] ?: "") + " " + game.id)

    /** A to Z as a shelf has it: by the name under the box, a leading "The", "A" or "An" set
     *  aside, numbers in counting order ("Gobliins 2" before "Goblins Quest 3"). */
    fun shelfOrder(games: List<Game>): List<Game> {
        fun key(g: Game): String {
            val t = fold(g.shortTitle)
            for (article in listOf("the ", "an ", "a ")) if (t.startsWith(article)) return t.substring(article.length)
            return t
        }
        return games.map { it to key(it) }
            .sortedWith { a, b -> counting(a.second, b.second).let { if (it != 0) it else a.first.title.compareTo(b.first.title) } }
            .map { it.first }
    }

    /** Two names in order, a run of digits read as its number (Swift's `.numeric` compare). */
    internal fun counting(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                var ie = i; while (ie < a.length && a[ie].isAsciiDigit()) ie++
                var je = j; while (je < b.length && b[je].isAsciiDigit()) je++
                val x = a.substring(i, ie).trimStart('0'); val y = b.substring(j, je).trimStart('0')
                if (x.length != y.length) return x.length.compareTo(y.length)
                x.compareTo(y).let { if (it != 0) return it }
                i = ie; j = je
            } else {
                if (a[i] != b[j]) return a[i].compareTo(b[j])
                i++; j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
}

/** A game PointyClicky doesn't play yet that a player can ask for: one on ScummVM's compatibility
 *  list. `id` is the vote's name, the site's own, so the app's votes and the site's add up
 *  (server: /v1/add-request). */
data class Askable(
    val id: String,
    /** Its id in ScummVM (the game list's id, once we support it). */
    val game: String,
    val title: String,
    val also: String? = null,
)

/** The games a vote can name, and the other names supported games are searched by:
 *  Games/askable.json, the iOS app's own file (PointyClicky/Resources/Games, an asset here by
 *  app/build.gradle.kts's sync: one source), written by tools/feed/askable.py from the site's
 *  lists (run it when the supported list changes; docs/RELEASE.md). */
object AskList {
    private class FileData(val aliases: Map<String, String>, val games: List<Askable>)

    internal fun parse(text: String?): Pair<Map<String, String>, List<Askable>> = runCatching {
        val o = JSONObject(text!!)
        Json.stringMap(o.getJSONObject("aliases")) to Json.objects(o.getJSONArray("games")).map {
            Askable(it.getString("id"), it.getString("game"), it.getString("title"), it.str("also"))
        }
    }.getOrDefault(emptyMap<String, String>() to emptyList())

    private val file: FileData by lazy { parse(Assets.text("Games/askable.json")).let { FileData(it.first, it.second) } }
    val aliases: Map<String, String> get() = file.aliases
    /** Each game with its search name, in the file's order (A to Z). */
    private val named: List<Pair<Askable, String>> by lazy { file.games.map { it to GameSearch.name(it.title, (it.also ?: "") + " " + it.game) } }

    /** The games matching what was typed that we don't play: a game the list has gained since
     *  this file was written is left out. */
    fun find(words: List<String>): List<Askable> =
        named.filter { GameSearch.matches(it.second, words) && Catalog.game(it.first.game) == null }.map { it.first }

    /** Games a player can vote for whose engine the app doesn't carry (ScummVMKit/engines.sh), so
     *  ScummVM's detection here can't name them: by the file names that tell each apart (every one
     *  of them, anywhere in what was added, in lower case), from its engine's own detection and
     *  start (ScummVM 2026.4). Adding one is its vote, as for any game we don't play
     *  (Installer.identify, then `asking`). The one home for these; a game gains a line when a
     *  player's files for it met "doesn't look like a game PointyClicky knows". */
    val unbuilt: Map<String, List<String>> = mapOf(
        "dragons" to listOf("bigfile.dat", "dtspeech.xa"),      // Blazing Dragons (PlayStation): its data, and the speech its start checks
    )

    /** The vote for a game by its ScummVM id (what detection names), for a game we don't play. */
    fun asking(game: String): Askable? =
        if (Catalog.game(game) == null) file.games.firstOrNull { it.game == game } else null
}
