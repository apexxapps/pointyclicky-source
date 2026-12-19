// Twin: Journal.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Json
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.arr
import app.apexx.pointyclicky.models.bool
import app.apexx.pointyclicky.models.dbl
import app.apexx.pointyclicky.models.int
import app.apexx.pointyclicky.models.obj
import app.apexx.pointyclicky.models.str
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The Journal: what the app has seen the player do in one game. Ours, not the game's. Written
 *  from engine snapshots, kept per game, and the thing the hint engine compares against the Book.
 *  The same JSON as the iOS app's (a save's journal reads on either phone). */
data class Journal(
    val done: Set<String> = emptySet(),                 // step ids the Book says are finished
    val rungs: Map<String, Rungs> = emptyMap(),         // step id -> what the hint screen has shown
    val visitedRooms: Set<Int> = emptySet(),
    val roomNames: Map<String, String> = emptyMap(),    // room number -> engine name, as seen
    val lastRoom: Int = -1,
    val inventory: List<String> = emptyList(),          // what the player holds now
    val everHeld: List<String> = emptyList(),           // in order first seen
    /** The game's own numbers for everything held in this playthrough (HintMatcher.heldFor), kept from a new
     *  game on (1.7.4): null in a journal begun before, which never learns it (what it held before is unknown). */
    val held: Set<Int>? = null,
    val tried: List<Tried> = emptyList(),               // last sentences the player attempted
    val lines: List<String> = emptyList(),              // recent dialogue seen
    val told: Map<String, List<String>> = emptyMap(),   // step id -> nudges and hints already given
    val path: String? = null,                           // the walkthrough route, once known (also read by 1.4.5)
    val forks: Map<String, Fork> = emptyMap(),          // fork id -> where it went
    val facts: Map<String, Boolean> = emptyMap(),       // what the game settled at a new game, as last read
    val lost: Set<String> = emptySet(),                 // steps no longer possible in this playthrough
    val passed: Set<String> = emptySet(),               // steps of chapters that are over, not seen done
    val latest: String? = null,                         // the step the Book saw finished last
    val ended: Boolean? = null,                         // this playthrough reached THE END: the book's end flag held (Completion); travels with each save
    /** This playthrough's clock: time played since the journal started fresh. Nil when it isn't
     *  known. Never the game's total. */
    val run: Double? = null,
    /** A save's copy only: this save is the place the player was when they rewound ("Before you
     *  went back", Rewind's seam). Set by `snapshot` and `markSeam`, never read from the live
     *  journal (a load copies a save's journal in; the next snapshot says again whether its save
     *  is a seam). */
    val seam: Boolean? = null,
) {
    data class Tried(val room: Int, val sentence: String)

    /** What NudgeAI wrote for one puzzle, rung by rung. */
    data class Rungs(val nudge: String? = null, val hint: String? = null, val answer: String? = null) {
        operator fun get(ask: NudgeAI.Ask): String? = when (ask) { NudgeAI.Ask.Nudge -> nudge; NudgeAI.Ask.Hint -> hint; NudgeAI.Ask.Next -> answer }
        fun with(ask: NudgeAI.Ask, text: String?): Rungs = when (ask) {
            NudgeAI.Ask.Nudge -> copy(nudge = text); NudgeAI.Ask.Hint -> copy(hint = text); NudgeAI.Ask.Next -> copy(answer = text)
        }
    }

    /** Where a fork went in this playthrough: a branch, or none (off the routes the book covers);
     *  locked once it can't change. */
    data class Fork(val branch: String?, val locked: Boolean = false)

    /** Folds one snapshot in. Null if nothing changed. */
    fun observe(s: GameState): Journal? {
        var j = this
        if (s.room >= 0) {
            if (s.room !in j.visitedRooms) j = j.copy(visitedRooms = j.visitedRooms + s.room)
            if (s.roomName.isNotEmpty() && j.roomNames[s.room.toString()] != s.roomName) j = j.copy(roomNames = j.roomNames + (s.room.toString() to s.roomName))
            if (j.lastRoom != s.room) j = j.copy(lastRoom = s.room)
        }
        j.held?.let { held -> if (!held.containsAll(s.inventoryIds)) j = j.copy(held = held + s.inventoryIds) }
        if (j.inventory != s.inventory) {
            j = j.copy(inventory = s.inventory, everHeld = j.everHeld + s.inventory.filter { it !in j.everHeld }.distinct())
        }
        val sentence = s.sentence.trim(' ')
        if (sentence.length > 4 && !s.inCutscene && s.room >= 0) {
            val t = Tried(s.room, sentence)
            if (j.tried.lastOrNull() != t) j = j.copy(tried = (j.tried + t).takeLast(KEEP_TRIED))
        }
        var lines = j.lines
        for (line in s.recentText) if (line.isNotEmpty() && line !in lines) lines = lines + line
        if (lines.size > KEEP_LINES) lines = lines.takeLast(KEEP_LINES)
        if (lines != j.lines) j = j.copy(lines = lines)
        return if (j == this) null else j
    }

    fun remembering(step: String, text: String): Journal = copy(told = told + (step to (told[step].orEmpty() + text)))

    fun name(ofRoom: Int): String = roomNames[ofRoom.toString()] ?: "room $ofRoom"

    // MARK: Persistence

    fun encode(): JSONObject = JSONObject().apply {
        put("done", Json.array(done)); put("visitedRooms", Json.array(visitedRooms))
        put("rungs", JSONObject().apply {
            rungs.forEach { (k, r) -> put(k, JSONObject().apply { r.nudge?.let { put("nudge", it) }; r.hint?.let { put("hint", it) }; r.answer?.let { put("answer", it) } }) }
        })
        put("roomNames", Json.obj(roomNames)); put("lastRoom", lastRoom)
        put("inventory", Json.array(inventory)); put("everHeld", Json.array(everHeld))
        held?.let { put("held", Json.array(it.sorted())) }
        put("tried", Json.array(tried.map { JSONObject().put("room", it.room).put("sentence", it.sentence) }))
        put("lines", Json.array(lines))
        put("told", JSONObject().apply { told.forEach { (k, v) -> put(k, Json.array(v)) } })
        path?.let { put("path", it) }
        put("forks", JSONObject().apply { forks.forEach { (k, f) -> put(k, JSONObject().apply { f.branch?.let { b -> put("branch", b) }; put("locked", f.locked) }) } })
        put("facts", Json.obj(facts)); put("lost", Json.array(lost)); put("passed", Json.array(passed))
        latest?.let { put("latest", it) }
        ended?.let { put("ended", it) }
        run?.let { put("run", it) }
        seam?.let { put("seam", it) }
    }

    /** Written atomically; a game the catalogue doesn't know keeps nothing. */
    fun save(game: String) {
        val f = file(game) ?: return
        Paths.writeAtomically(f, encode().toString().toByteArray())
    }

    companion object {
        private const val KEEP_TRIED = 24
        private const val KEEP_LINES = 16

        /** Field by field, each optional: a journal from an older version (or a newer one) still
         *  reads, missing fields empty. The hint screen's words, once kept in `told` under
         *  "<step>#nudge" keys, move to `rungs`. */
        fun decode(o: JSONObject): Journal {
            val told = HashMap<String, List<String>>()
            o.obj("told")?.let { t -> t.keys().forEach { told[it] = Json.strings(t.optJSONArray(it)) } }
            val rungs = HashMap<String, Rungs>()
            o.obj("rungs")?.let { r -> r.keys().forEach { k -> r.optJSONObject(k)?.let { rungs[k] = Rungs(it.str("nudge"), it.str("hint"), it.str("answer")) } } }
            for ((key, texts) in told.toMap()) {
                val hash = key.lastIndexOf('#'); val text = texts.firstOrNull()
                if (hash < 0 || text == null) continue
                val step = key.substring(0, hash)
                val r = rungs[step] ?: Rungs()
                rungs[step] = when (key.substring(hash + 1)) {
                    "nudge" -> r.copy(nudge = text); "hint" -> r.copy(hint = text); "answer" -> r.copy(answer = text)
                    else -> continue
                }
                told.remove(key)
            }
            val forks = HashMap<String, Fork>()
            o.obj("forks")?.let { f -> f.keys().forEach { k -> f.optJSONObject(k)?.let { forks[k] = Fork(it.str("branch"), it.bool("locked") ?: false) } } }
            val facts = HashMap<String, Boolean>()
            o.obj("facts")?.let { f -> f.keys().forEach { facts[it] = f.optBoolean(it) } }
            return Journal(
                done = Json.strings(o.arr("done")).toSet(), rungs = rungs,
                visitedRooms = Json.ints(o.arr("visitedRooms")).toSet(), roomNames = Json.stringMap(o.obj("roomNames")),
                lastRoom = o.int("lastRoom") ?: -1, inventory = Json.strings(o.arr("inventory")),
                everHeld = Json.strings(o.arr("everHeld")), held = o.arr("held")?.let { Json.ints(it).toSet() },
                tried = Json.objects(o.arr("tried")).map { Tried(it.optInt("room"), it.optString("sentence")) },
                lines = Json.strings(o.arr("lines")), told = told, path = o.str("path"), forks = forks, facts = facts,
                lost = Json.strings(o.arr("lost")).toSet(), passed = Json.strings(o.arr("passed")).toSet(),
                latest = o.str("latest"), ended = o.bool("ended"), run = o.dbl("run"), seam = o.bool("seam"),
            )
        }

        /** A save's copy, if it has one. */
        fun load(game: String, slot: Int): Journal? = file(game, slot)?.let(::read)

        fun load(game: String): Journal = file(game)?.let(::read) ?: Journal()

        private fun read(f: File): Journal? = runCatching { decode(JSONObject(f.readText())) }.getOrNull()

        /** The live journal and a save's copy, named by SaveFiles. */
        fun file(game: String): File? =
            Catalog.game(game)?.let { File(File(Paths.root(it), Paths.JOURNAL_FOLDER), SaveFiles.LIVE_JOURNAL) }
        fun file(game: String, slot: Int): File? = Catalog.game(game)?.let { File(Paths.root(it), SaveFiles.journal(slot)) }

        /** Journals follow saves (decided 4 Nov 2026): saving to a slot copies the live journal
         *  beside it, stamped with its run clock at that moment; loading a slot brings that copy
         *  back. The one writer of a save's journal; SaveStory is its one reader. */
        fun snapshot(game: String, slot: Int, run: Double?, seam: Boolean = false) {
            val to = file(game, slot) ?: return
            Paths.writeAtomically(to, load(game).copy(run = run, seam = if (seam) true else null).encode().toString().toByteArray())
        }

        /** A save copied into a kept slot as Rewind's seam (Library.keepPlace): its journal says so
         *  (one made if the save came without one). */
        fun markSeam(game: String, slot: Int) {
            val to = file(game, slot) ?: return
            Paths.writeAtomically(to, (load(game, slot) ?: Journal()).copy(seam = true).encode().toString().toByteArray())
        }

        fun restore(game: String, slot: Int): Boolean {
            val from = file(game, slot) ?: return false
            val to = file(game) ?: return false
            return replace(to, from)
        }

        /** Copies `source` over `target` in one step: a killed app leaves the old file or the new. */
        private fun replace(target: File, source: File): Boolean {
            if (!source.exists()) return false
            val temp = File(target.parentFile, ".copy-" + target.name)
            return runCatching {
                target.parentFile?.mkdirs()
                Files.copy(source.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING)
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                true
            }.getOrDefault(false)
        }
    }
}
