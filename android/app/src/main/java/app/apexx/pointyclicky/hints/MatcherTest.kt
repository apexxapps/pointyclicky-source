// Twin: MatcherTest.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.models.Completion
import app.apexx.pointyclicky.models.Json
import org.json.JSONObject
import kotlin.math.abs

/** The hint matcher against walkthroughs/engine/matcher-cases.json, the cases its Swift and
 *  Python twins run too, so the three can't drift. JUnit runs it on the repo's own file
 *  (HintMatcherTest); `-matcher-test` (and `-sync-test`) runs it on a copy pushed to the dev
 *  mailbox (a phone has no checkout) and writes matcher-test.txt. Each case's readings go
 *  through the Recorder and the matcher as a game's do. The log ends "ALL PASS" or what failed.
 *  `flagsInVariables` is the engine's own rule (pt::flagsInVariables, in the shared C++): the app
 *  passes PTScummVM's and checks every `flags_in_variables` row, as iOS's does; JUnit has no
 *  native library and passes none, so those rows are held by the app's `-sync-test` alone. */
object MatcherTest {
    fun run(casesJson: String?, flagsInVariables: ((String, Int, String) -> Boolean)? = null): List<String> {
        val log = ArrayList<String>()
        val root = runCatching { JSONObject(casesJson!!) }.getOrNull()
        val books = root?.optJSONObject("books"); val cases = root?.optJSONArray("cases")
        if (root == null || books == null || cases == null) { log += "FAILED: the cases aren't readable"; return log }
        var ran = 0; var failed = 0
        for (c in Json.objects(cases)) {
            val modes = c.optJSONArray("modes")?.let(Json::strings) ?: listOf("2")
            if ("2" !in modes) continue
            ran += 1
            val name = c.optString("name", "?")
            val problems = ArrayList<String>()
            run case@{
                val bookJSON = c.opt("book").let { b -> if (b is String) books.optJSONObject(b) else b as? JSONObject }
                if (bookJSON == null) { problems += "no book"; return@case }
                val book = runCatching { HintBook.decode(bookJSON) }.getOrElse { problems += "the book doesn't decode: $it"; return@case }
                val journal = c.optJSONObject("journal")?.let { runCatching { Journal.decode(it) }.getOrNull() ?: run { problems += "the journal doesn't decode"; return@case } } ?: Journal()
                val recorder = Recorder.reading("matcher-test", journal)
                val m = HintMatcher(book, recorder, otherLanguage = c.optBoolean("otherLanguage", false))
                if (c.optBoolean("hindsight", false)) m.readInHindsight()     // the journal read as a save's (SaveStory)
                c.optJSONArray("readings")?.let(Json::objects)?.forEachIndexed { i, r ->
                    val s = state(r)
                    recorder.observe(s)           // the Recorder folds each reading in first, as in a game
                    val event = m.update(s)
                    val expect = JSONObject((r.optJSONObject("expect") ?: JSONObject()).toString())
                    if (expect.has("event")) {      // what this reading did to THE END (HintMatcher.EndEvent)
                        val want = if (expect.isNull("event")) null else expect.optString("event")
                        expect.remove("event")
                        if (event?.raw != want) problems += "reading ${i + 1}: event is ${event?.raw ?: "null"}, expected ${want ?: "null"}"
                    }
                    problems += compare(m, expect, "reading ${i + 1}")
                }
                problems += compare(m, c.optJSONObject("expect") ?: JSONObject(), "at the end")
            }
            if (problems.isEmpty()) log += "ok   $name" else { failed += 1; log += "FAIL $name"; log += problems.map { "     $it" } }
        }
        // Where the SCUMM reader takes each game's flags from (pt::flagsInVariables), from the same file.
        if (flagsInVariables != null) for (c in Json.objects(root.optJSONArray("flags_in_variables"))) {
            val game = c.optString("game", ""); val version = c.optInt("version", 0); val platform = c.optString("platform", "")
            val got = flagsInVariables(game, version, platform)
            val name = "flags: $game v$version $platform ${if (got) "in the variables" else "a table of their own"}"
            ran += 1
            if (c.has("in_variables") && got == c.optBoolean("in_variables")) log += "ok   $name" else { failed += 1; log += "FAIL $name" }
        }
        log += "$ran cases: " + if (failed == 0) "ALL PASS" else "$failed failed"
        return log
    }

    private fun state(r: JSONObject) = GameState(
        room = r.optInt("room", -1), roomName = r.optString("roomName", ""),
        inventory = Json.strings(r.optJSONArray("inventory")), inventoryIds = Json.ints(r.optJSONArray("inventoryIds")),
        inCutscene = r.optBoolean("inCutscene", false),
        vars = Json.intMap(r.optJSONObject("values")),          // value(of:) reads a named key first
        raw = Json.ints(r.optJSONArray("raw")),                  // the variables and flags as the reader gives them
        bits = Json.ints(r.optJSONArray("bits")).map { it.toByte() }.toByteArray(),
    )

    /** What the twin's `summary()` gives, compared key by key with what the case expects. */
    private fun compare(m: HintMatcher, expect: JSONObject, `when`: String): List<String> {
        val out = ArrayList<String>()
        fun note(k: String, got: Any?, want: Any?) { out += "$`when`: $k is $got, expected $want" }
        for (k in expect.keys()) {
            val want = expect.opt(k)
            when (k) {
                "next" -> { val got = m.next?.id; if (got != (want as? String)) note(k, got ?: "null", want) }
                "open" -> { val got = m.open.map { it.id }; if (got != Json.strings(want as? org.json.JSONArray)) note(k, got, want) }
                "done", "lost", "passed", "finished" -> {
                    val got = when (k) { "done" -> m.journal.done; "lost" -> m.journal.lost; "passed" -> m.journal.passed; else -> m.finished.map { it.id }.toSet() }
                    if (got != Json.strings(want as? org.json.JSONArray).toSet()) note(k, got.sorted(), want)
                }
                "progress" -> { val w = (want as? Number)?.toDouble() ?: -1.0; if (abs(m.progress - w) >= 0.001) note(k, m.progress, want) }
                "offRoute" -> if ((m.offRoute != null) != (want as? Boolean)) note(k, m.offRoute ?: "nil", want)
                "route" -> if (m.route.raw != (want as? String)) note(k, m.route.raw, want)
                "path" -> if (m.journal.path != (want as? String)) note(k, m.journal.path ?: "null", want)
                "facts" -> {
                    val w = (want as? JSONObject)?.let { o -> o.keys().asSequence().associateWith { o.optBoolean(it) } } ?: emptyMap()
                    if (m.journal.facts != w) note(k, m.journal.facts, w)
                }
                "forks" -> {
                    val w = (want as? JSONObject)?.let { o -> o.keys().asSequence().associateWith { id ->
                        val f = o.getJSONObject(id); Journal.Fork(if (f.isNull("branch")) null else f.getString("branch"), f.optBoolean("locked", false))
                    } } ?: emptyMap()
                    if (w != m.journal.forks) note(k, m.journal.forks, w)
                }
                "ended" -> if (m.ended != (want as? Boolean)) note(k, m.ended, want)
                "reached" -> {
                    val got = Completion.reached(m.journal, m.book)
                    if (got != (want as? Boolean)) note(k, got, want)
                }
                "endProved" -> {
                    val got = m.book.end?.let { Completion.proved(it.`when`, m.journal) } ?: false
                    if (got != (want as? Boolean)) note(k, got, want)
                }
                else -> out += "$`when`: unknown expectation $k"
            }
        }
        return out
    }
}
