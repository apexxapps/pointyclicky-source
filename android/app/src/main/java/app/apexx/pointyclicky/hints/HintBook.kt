// Twin: HintBook.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.models.Json
import app.apexx.pointyclicky.models.arr
import app.apexx.pointyclicky.models.bool
import app.apexx.pointyclicky.models.int
import app.apexx.pointyclicky.models.obj
import app.apexx.pointyclicky.models.str
import org.json.JSONArray
import org.json.JSONObject

/** The master hint file for one game: compiled once from several walkthroughs into our own
 *  words, grounded in the engine's room numbers and object names. See docs/HINTS.md for the
 *  format and the authoring pipeline. Every list is optional in the file; missing means empty.
 *  The book's runner fields (`do`, `via`, `via_from`, `show`, `hubs`) are the walkthrough
 *  engine's, and are skipped. */
class HintBook(
    val game: String,
    val voice: String,
    val characters: Map<String, Int>,
    /** Flags kept as bits of the variables (SCUMM v3: Loom): `b<n>` is bit n & 15 of Var[n >> 4]. */
    val bitsInVars: Boolean,
    /** Values its engine keeps by name, not in arrays (The Longest Journey). */
    val probe: Map<String, String>,
    /** The chapters only go forward (Blade Runner's Acts, The Longest Journey's chapters). */
    val chaptersClose: Boolean,
    /** (v2) Where the game forks; a v1 book's `paths` are the fork `path` (compat). */
    val forks: List<Fork>,
    /** (v2) What the game settles at a new game. */
    val facts: List<Fact>,
    /** (v2) The items the steps' `needs` name, lowercased -> the game's own numbers for each
     *  (every item the game calls that, read from its data by books.py): how a needed item is
     *  told, in every language (HintMatcher.carries; docs/HINTS.md). A book without it reads
     *  names only. */
    val items: Map<String, List<Int>>,
    /** (v2, read from 1.6.0) THE END (Completion): the state that exists only once the game's
     *  finale has played, on the walkthrough's last moment. Shipped only once a runthrough has
     *  played through it from a new game (books.py); null before, and the game is never stamped. */
    val end: End? = null,
    val chapters: List<Chapter>,
    val steps: List<Step>,
) {
    data class Chapter(val id: String, val title: String, val weight: Double)
    data class End(val `when`: Condition)

    data class Fork(
        val id: String, val title: String, val decidedBy: String?, val lockedWhen: Condition?,
        val branches: List<Branch>, val compat: Boolean = false,
    ) {
        data class Branch(val id: String, val title: String, val `when`: Condition)
    }

    data class Fact(val id: String, val title: String?, val `when`: Condition)

    data class Where(val rooms: List<Int> = emptyList(), val names: List<String> = emptyList())
    data class Needs(val inventory: List<String> = emptyList(), val done: List<String> = emptyList())

    /** A condition on the game: every key holds (and); `lacks`: none of these carried (from 1.8.3: an
     *  older app drops it, so a book live for one writes `not` + `holds`). An empty one never holds. A key it
     *  doesn't know (a runthrough's `room`) is ignored, as 1.4.5 ignored it. */
    data class Condition(
        val inventoryHas: List<String> = emptyList(),
        val holds: List<Int> = emptyList(),
        val lacks: List<Int> = emptyList(),          // none of these carried (from 1.8.3)
        val vars: Map<String, Int> = emptyMap(),
        val visitedRoom: Int? = null,
        val any: List<Condition> = emptyList(),
        val all: List<Condition> = emptyList(),
        val not: List<Condition> = emptyList(),       // none or one
        val fact: String? = null,
        val branch: String? = null,
    ) {
        val isEmpty: Boolean
            get() = inventoryHas.isEmpty() && holds.isEmpty() && lacks.isEmpty() && vars.isEmpty() && visitedRoom == null && any.isEmpty() &&
                all.isEmpty() && not.isEmpty() && fact == null && branch == null

        companion object {
            fun of(o: JSONObject?): Condition {
                if (o == null) return Condition()
                return Condition(
                    inventoryHas = Json.strings(o.arr("inventory_has")),
                    holds = Json.ints(o.arr("holds")),
                    lacks = Json.ints(o.arr("lacks")),
                    vars = Json.intMap(o.obj("vars")),
                    visitedRoom = o.int("visited_room"),
                    any = Json.objects(o.arr("any")).map(::of).filter { !it.isEmpty },
                    all = Json.objects(o.arr("all")).map(::of).filter { !it.isEmpty },
                    not = o.obj("not")?.let(::of)?.let { if (it.isEmpty) emptyList() else listOf(it) } ?: emptyList(),
                    fact = o.str("fact"),
                    branch = o.str("branch"),
                )
            }
        }
    }

    data class Step(
        val id: String,
        val chapter: String,
        val path: String?,
        val goal: String,
        val title: String?,      // the player's problem, spoiler-free
        val `as`: String?,       // which hero plays it, in a game with several
        val where: Where,
        val needs: Needs,
        val objects: List<String>,
        val nudge: String,
        val hint: String,
        val solution: String,
        val doneLine: String?,
        /** THE STORY SO FAR once it's done (walkthroughs/STORY.md), on every few steps: the recap card's (Recap). */
        val story: String? = null,
        val doneWhen: Condition,
        val branch: String?,
        val lostWhen: Condition?,
        val appliesWhen: Condition?,
    ) {
        /** The fork and branch it belongs to, if any. */
        val forkBranch: Pair<String, String>? get() = (branch ?: path?.let { "path.$it" })?.let(::branchRef)
    }

    companion object {
        /** A fork branch reference ("path.wits"), split at its first dot. Nil without a dot. */
        fun branchRef(text: String): Pair<String, String>? {
            val dot = text.indexOf('.')
            if (dot < 0) return null
            return text.substring(0, dot) to text.substring(dot + 1)
        }

        /** Decodes a book, v1 or v2; throws on what the iOS decoder throws on (a required key missing). */
        fun decode(o: JSONObject): HintBook {
            fun req(x: JSONObject, k: String): String = x.str(k) ?: throw IllegalArgumentException("missing $k")
            val paths = Json.objects(o.arr("paths"))
            val forks = Json.objects(o.arr("forks")).map { f ->
                Fork(
                    id = req(f, "id"), title = f.str("title") ?: req(f, "id"), decidedBy = f.str("decided_by"),
                    lockedWhen = f.obj("locked_when")?.let { Condition.of(it) }?.takeIf { !it.isEmpty },
                    branches = (f.arr("branches") ?: throw IllegalArgumentException("missing branches")).let(Json::objects).map { b ->
                        Fork.Branch(req(b, "id"), req(b, "title"), Condition.of(b.obj("when")))
                    },
                )
            }.toMutableList()
            // A v1 book's paths: the fork `path`, decided the old way (unless the book declares one).
            if (paths.isNotEmpty() && forks.none { it.id == "path" }) {
                forks += Fork("path", "Path", null, null, paths.map { p ->
                    val d = p.getJSONObject("detect")
                    Fork.Branch(req(p, "id"), req(p, "title"), Condition(vars = mapOf(d.getString("var") to d.getInt("equals"))))
                }, compat = true)
            }
            val chapters = (o.arr("chapters") ?: throw IllegalArgumentException("missing chapters")).let(Json::objects).map {
                Chapter(req(it, "id"), req(it, "title"), it.getDouble("weight"))
            }
            val steps = (o.arr("steps") ?: throw IllegalArgumentException("missing steps")).let(Json::objects).map { s ->
                Step(
                    id = req(s, "id"), chapter = req(s, "chapter"), path = s.str("path"), goal = req(s, "goal"),
                    title = s.str("title"), `as` = s.str("as"),
                    where = s.obj("where")?.let { Where(Json.ints(it.arr("rooms")), Json.strings(it.arr("names"))) } ?: Where(),
                    needs = s.obj("needs")?.let { Needs(Json.strings(it.arr("inventory")), Json.strings(it.arr("done"))) } ?: Needs(),
                    objects = Json.strings(s.arr("objects")),
                    nudge = req(s, "nudge"), hint = req(s, "hint"), solution = req(s, "solution"),
                    doneLine = s.str("done_line"), story = s.str("story"),
                    doneWhen = Condition.of(s.obj("done_when")),
                    branch = s.str("branch"),
                    lostWhen = s.obj("lost_when")?.let { Condition.of(it) }?.takeIf { !it.isEmpty },
                    appliesWhen = s.obj("applies_when")?.let { Condition.of(it) }?.takeIf { !it.isEmpty },
                )
            }
            return HintBook(
                game = req(o, "game"), voice = req(o, "voice"),
                characters = Json.intMap(o.obj("characters")), bitsInVars = o.bool("bitsInVars") ?: false,
                probe = Json.stringMap(o.obj("probe")), chaptersClose = o.bool("chaptersClose") ?: false,
                forks = forks,
                facts = Json.objects(o.arr("facts")).map { Fact(req(it, "id"), it.str("title"), Condition.of(it.obj("when"))) },
                items = HashMap<String, List<Int>>().also { m -> o.obj("items")?.let { i -> i.keys().forEach { k -> m.putIfAbsent(k.lowercase(), numbers(i.opt(k))) } } },
                end = o.obj("end")?.let { Condition.of(it.obj("when")) }?.takeIf { !it.isEmpty }?.let(::End),
                chapters = chapters, steps = steps,
            )
        }

        /** An item's numbers as a book writes them: a list, or one number alone (Sam & Max's
         *  book of 28 Nov 2026, published before the lists). */
        private fun numbers(v: Any?): List<Int> = when (v) {
            is JSONArray -> Json.ints(v)
            is Number -> listOf(v.toInt())
            else -> emptyList()
        }

        /** Does this game have a book on this device? Books come from the server (Shelves.books). */
        fun exists(gameID: String): Boolean = Shelves.books.available.contains(gameID)

        /** The game's book as last downloaded, if there is one. */
        fun load(gameID: String): HintBook? = Shelves.book(gameID)
    }
}
