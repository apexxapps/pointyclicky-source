// Twin: HintMatcher.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.models.Completion

/** The comparison: the Book (what the game needs) against the Journal (what the player has done)
 *  gives the frontier, the steps open right now, in the Book's order. The hint screen shows the
 *  next step on it. No network, no model: a handful of comparisons.
 *
 *  Its twins are HintMatcher.swift and walkthroughs/engine/matcher.py (mode "2"). All three run
 *  walkthroughs/engine/matcher-cases.json (here: HintMatcherTest, JUnit): change one and the
 *  others in the same commit.
 *
 *  Branches (docs/HINTS.md, "Branches"): a fork is undecided until its deciding step is done,
 *  then leaning, locked or off; facts are read on every reading in control; a step whose `lost_when` holds is
 *  lost (never done by implication); chapters that close pass their open steps (never told as
 *  finished). Off the routes the book covers, there is no NEXT and the sheet says so (`offRoute`). */
class HintMatcher(
    val book: HintBook, val recorder: Recorder,
    /** The copy isn't in the book's language (docs/LANGUAGES.md): an item the book has no
     *  number for can't be told by its name (`carries`). */
    val otherLanguage: Boolean = false,
) {
    var state by mutableStateOf(GameState()); private set
    /** The journal belongs to the game's Recorder; the matcher scores it and notes which steps are done. */
    var journal: Journal
        get() = recorder.journal
        set(value) { recorder.journal = value }

    // MARK: Feeding it

    /** Every reading comes here, cutscenes included, so `watching` is always current. Evidence is
     *  read while the player is in control in the game proper, and at THE END (docs/HINTS.md, "When
     *  evidence is read"). Everything decided here (done, forks, facts, lost, passed) goes in the
     *  journal, so a save's journal is scored the same way later without the game running. Returns
     *  what the reading did to THE END (EndEvent), the one edge the play screen acts on. */
    fun update(reading: GameState): EndEvent? {
        // (A flag is read where the reader puts it for the edition running, pt::flagsInVariables:
        // a book's `bitsInVars` is for apps before 1.5.1, and is not read here. Loom's VGA talkie
        // keeps its flags in a table of their own, its FM Towns release in the variables, 26 Dec 2026.)
        val s = reading
        outSince = if (s.inCutscene) outSince ?: System.currentTimeMillis() else null
        state = s
        var event: EndEvent? = null
        val end = book.end
        if (end != null) {
            if (journal.ended != true && inGame && holds(end.`when`)) {
                // THE END (Completion): the book's end flag, read on every reading, cutscenes included
                // (a finale is one), once the game proper has begun. Kept in the journal, so every save
                // made from here on carries it.
                journal = journal.copy(ended = true)
                persist()
                AppLog.note("hints", "THE END (${book.game})")
                event = EndEvent.Reached
            } else if (journal.ended == true && !s.inCutscene && s.room in bookRooms && !holds(end.`when`, live = true)) {
                // Past THE END, the player in control in the game proper where the end's state no
                // longer holds now (its rooms by where the player stands, not where they have been):
                // the game started again by itself or from its own menu (Maniac Mansion's restart,
                // Discworld's RestartGame). A new playthrough: a new journal, as a new game's.
                recorder.reset(fromStart = true)
                AppLog.note("hints", "a new playthrough after THE END (${book.game})")
                return EndEvent.NewPlaythrough
            }
        }
        // Nothing is read before the game proper (a title or difficulty menu: the game's flags
        // aren't set up yet, and a "flag is 0" step would pass). A cutscene waits for control to
        // come back: it may show what isn't the player's yet (an intro, a flashback, a room ahead,
        // a flag it sets and clears). The finale is the one cutscene control never comes back
        // from, and its state is final: from THE END on, while the end still holds, each reading
        // is read for what was done (its steps tick by their own evidence; nothing is decided
        // about the route), so the bar is full by the steps exactly at the ending.
        val finale = s.inCutscene && atEnd
        if ((s.inCutscene && !finale) || !inGame) return event
        val before = journal
        var j = journal
        // Facts: settled at a new game, read on every reading in control (the latest reading wins).
        if (!finale) {
            val facts = j.facts.toMutableMap()
            for (fact in book.facts) facts[fact.id] = holds(fact.`when`, j.copy(facts = facts))
            j = j.copy(facts = facts)
        }
        // Evidence: every step whose done_when holds, on any branch.
        for (step in book.steps) {
            if (step.id in j.done || !holds(step.doneWhen, j)) continue
            j = j.copy(done = j.done + step.id, lost = j.lost - step.id, passed = j.passed - step.id, latest = step.id)
            log("done ${step.id}")
        }
        j = imply(j)
        // The route (forks, lost steps) is decided only in control: a finale decides nothing.
        if (!finale) j = decideRoute(j)
        j = closeChapters(j)
        if (j != before) { journal = j; persist() }
        return event
    }

    /** The route, from a reading in control: forks are undecided until the deciding step is done;
     *  then the branch whose `when` holds (locked at once, or once `lockedWhen` holds), or off.
     *  Locked never changes. Lost: no longer possible in this playthrough (until its own evidence
     *  turns up). */
    private fun decideRoute(start: Journal): Journal {
        var j = start
        for (fork in book.forks) {
            if (j.forks[fork.id]?.locked == true) continue
            val branch = fork.branches.firstOrNull { holds(it.`when`, j) }?.id
            if (fork.compat) {
                if (branch != null) j = j.copy(forks = j.forks + (fork.id to Journal.Fork(branch, false)))   // (v1 paths: never cleared)
                continue
            }
            val by = fork.decidedBy
            if (by == null || by !in j.done) { j = j.copy(forks = j.forks - fork.id); continue }
            val locked = branch != null && (fork.lockedWhen?.let { holds(it, j) } ?: true)
            j = j.copy(forks = j.forks + (fork.id to Journal.Fork(branch, locked)))
        }
        book.forks.firstNotNullOfOrNull { j.forks[it.id]?.branch }?.let { j = j.copy(path = it) }   // (what 1.4.5 reads)
        for (step in book.steps) {
            if (step.id in j.done || step.id in j.lost) continue
            val lost = step.lostWhen ?: continue
            if (holds(lost, j)) { j = j.copy(lost = j.lost + step.id); log("lost ${step.id}") }
        }
        return j
    }

    /** In a game whose chapters only go forward, a step done in a later chapter closes the chapters
     *  before it: their open steps are passed (the player may never have done them), so they're never
     *  told as finished. Only steps that apply count (another branch's step, done by an item every
     *  route gains, closes nothing). */
    private fun closeChapters(start: Journal): Journal {
        if (!book.chaptersClose) return start
        var j = start
        val furthest = book.steps.filter { it.id in start.done && applies(it, start) }.mapNotNull { chapterIndex[it.chapter] }.maxOrNull() ?: 0
        for (step in book.steps) {
            if (applies(step, j) && step.id !in j.done && step.id !in j.lost && step.id !in j.passed &&
                (chapterIndex[step.chapter] ?: furthest) < furthest) {
                j = j.copy(passed = j.passed + step.id)
                log("passed ${step.id} (its chapter is over)")
            }
        }
        return j
    }

    /** A saved journal judged in hindsight (SaveStory, at every rescore: each launch and each book
     *  that arrives or changes). At or past THE END by what it kept (Completion.reached: the flag held
     *  live, or proved by the rooms, facts and branches it saw), its steps whose evidence is the end
     *  flag (the full bar's law: the last step's `done_when` is `end.when`) are done by that same rule,
     *  with what they need and the chapters they close, as at the finale's reading (docs/HINTS.md,
     *  "When evidence is read"). So an old journal that saw the ending (Monkey Island's over the
     *  credits, before its wedding and root beer were read in the finale) reads 100% because its steps
     *  are done, never by an override; one short of the end is unchanged. Nothing is decided about the
     *  route (no live reading). Returns whether THE END is reached. */
    fun readInHindsight(): Boolean {
        val end = book.end ?: return false
        if (!Completion.reached(journal, book)) return false
        var j = journal
        for (step in book.steps) {
            if (step.doneWhen != end.`when` || !applies(step, j) || step.id in j.done) continue
            j = j.copy(done = j.done + step.id, lost = j.lost - step.id, passed = j.passed - step.id, latest = step.id)
        }
        j = imply(j)
        j = closeChapters(j)
        if (j != journal) journal = j
        return true
    }

    /** Past THE END, and the end still holds now (its rooms by where the player stands): the finale. */
    private val atEnd: Boolean
        get() = journal.ended == true && book.end?.let { holds(it.`when`, live = true) } == true

    /** What a reading did to THE END (Completion): reached it, or, once past it, the game began a
     *  new playthrough of its own. */
    enum class EndEvent(val raw: String) { Reached("reached"), NewPlaythrough("newPlaythrough") }

    /** A step whose dependant is finished is finished too, whether or not the engine ever showed
     *  us the moment it happened: never a lost one. */
    private fun imply(start: Journal): Journal {
        var j = start
        var implied = true
        while (implied) {
            implied = false
            for (step in book.steps) {
                if (step.id !in j.done) continue
                for (need in step.needs.done) {
                    if (need in j.done || need in j.lost || !heldFor(need, j)) continue
                    j = j.copy(done = j.done + need, passed = j.passed - need); implied = true
                    log("done $need (implied by ${step.id})")
                }
            }
        }
        return j
    }

    /** A step done by holding things (`done_when.holds`: Lure's knife and bottle, taken together) is
     *  implied done by a step that needs it only if each of them has been held in this playthrough,
     *  where the journal keeps that (Journal.held, from a new game on): a later step can need just one
     *  of them (Lure's mead, the bottle), and the knife never taken was told as taken, its puzzle never
     *  shown (Max, 19 Dec 2026). A journal that doesn't keep it implies as ever. */
    private fun heldFor(id: String, j: Journal): Boolean {
        val held = j.held ?: return true
        val step = book.steps.firstOrNull { it.id == id } ?: return true
        return held.containsAll(step.doneWhen.holds)
    }

    // MARK: Conditions

    /** A condition against the live reading and the journal: every key holds (`lacks`: none of its
     *  items carried); `any`, `all`,
     *  `not` combine; a fact or a branch is what the journal has settled. An empty one never holds.
     *  `live`: a room holds only while the player stands in it (THE END's "does it still hold now"). */
    fun holds(c: HintBook.Condition, j: Journal = journal, live: Boolean = false): Boolean {
        if (c.isEmpty) return false
        return c.inventoryHas.all { state.has(it) } &&
            c.holds.all { it in state.inventoryIds } &&
            c.lacks.none { it in state.inventoryIds } &&
            c.vars.all { (k, v) -> state.value(k) == v } &&
            (c.visitedRoom?.let { if (live) state.room == it else it in j.visitedRooms } ?: true) &&
            (c.any.isEmpty() || c.any.any { holds(it, j, live) }) &&
            c.all.all { holds(it, j, live) } &&
            c.not.none { holds(it, j, live) } &&
            (c.fact?.let { j.facts[it] == true } ?: true) &&
            (c.branch?.let { b -> HintBook.branchRef(b)?.let { (fork, branch) -> j.forks[fork]?.branch == branch } ?: false } ?: true)
    }

    // MARK: The frontier

    enum class ForkState(val raw: String) { Undecided("undecided"), Leaning("leaning"), Locked("locked"), Off("off") }

    fun forkState(id: String): ForkState {
        val f = journal.forks[id] ?: return ForkState.Undecided
        if (f.branch == null) return ForkState.Off
        return if (f.locked) ForkState.Locked else ForkState.Leaning
    }

    /** The branch a fork went down, if it has. */
    fun branch(fork: HintBook.Fork): HintBook.Fork.Branch? =
        journal.forks[fork.id]?.branch?.let { b -> fork.branches.firstOrNull { it.id == b } }

    private fun applies(step: HintBook.Step, j: Journal = journal): Boolean {
        step.forkBranch?.let { (fork, branch) -> if (j.forks[fork]?.branch != branch) return false }
        step.appliesWhen?.let { if (!holds(it, j)) return false }
        return true
    }

    /** THE STORY SO FAR as the book has it (walkthroughs/STORY.md): the furthest step settled with
     *  every step before it settled too (lost ones aside), and the story of the nearest step at or
     *  before it that has one, within `reach` steps. Null when there's none that near, or when the
     *  playthrough has run more than `reach` steps ahead of that point out of the book's order (the
     *  stored story would leave too much out): the recap is then NudgeAI's, written live when asked. */
    fun storedStory(reach: Int): String? {
        val steps = book.steps.filter { applies(it) && it.id !in journal.lost }
        val firstOpen = steps.indexOfFirst { !settled(it.id) }
        val end = (if (firstOpen < 0) steps.size else firstOpen) - 1
        if (end < 0 || steps.drop(end + 1).count { it.id in journal.done } > reach) return null
        return steps.subList(maxOf(0, end - reach + 1), end + 1).asReversed().firstNotNullOfOrNull { it.story }
    }

    /** Done, or passed with its chapter: nothing more to do there. */
    private fun settled(id: String) = id in journal.done || id in journal.passed
    private fun closed(id: String) = settled(id) || id in journal.lost

    private val chapterIndex: Map<String, Int> by lazy {
        HashMap<String, Int>().also { m -> book.chapters.forEachIndexed { i, c -> m.putIfAbsent(c.id, i) } }
    }

    /** How far into the Book the player has got, as a chapter index: the furthest chapter with a
     *  finished step, or the first one not yet finished, whichever is later. */
    private val reachedChapter: Int
        get() {
            val steps = book.steps.filter { applies(it) }
            val furthestDone = steps.filter { settled(it.id) }.mapNotNull { chapterIndex[it.chapter] }.maxOrNull() ?: 0
            val firstUnfinished = steps.firstOrNull { !closed(it.id) }?.let { chapterIndex[it.chapter] } ?: 0
            return maxOf(furthestDone, firstUnfinished)
        }

    private fun reached(step: HintBook.Step, limit: Int): Boolean = chapterIndex[step.chapter]?.let { it <= limit } ?: true

    /** Steps that apply, aren't finished or lost, within the chapters reached, in Book order. */
    private val candidates: List<HintBook.Step>
        get() { val limit = reachedChapter; return book.steps.filter { applies(it) && !closed(it.id) && reached(it, limit) } }

    /** Steps whose requirements are met and that aren't finished, in Book order, within the
     *  chapters the player has reached.
     *
     *  An item never holds the whole frontier shut: when every step whose steps-before are done
     *  waits on something the reading doesn't show carried, those steps are open all the same.
     *  The reading can be wrong about an item (a name that changes with a count: The Dig's
     *  "glowing crystals", which an app reading names never took for the book's "glowing
     *  crystal", 1 Dec 2026), and a step's own hints say where to get one that's really missing:
     *  "nothing open" while the game still has a puzzle helps nobody. */
    val open: List<HintBook.Step>
        get() {
            val ready = candidates.filter { step -> step.needs.done.all(::settled) }
            val held = ready.filter { step -> step.needs.inventory.all(::carries) }
            return held.ifEmpty { ready }
        }

    /** An item a step needs is carried when one of the game's own numbers for it is (the
     *  book's `items`), in every language. Only an item the book has no number for (a v1 book; a
     *  title the game writes at run time) is still read by name, and in another language's copy,
     *  where the name says nothing, it doesn't hold the step shut (the steps before it still do,
     *  and what's done is told by the game's numbers as ever). */
    private fun carries(item: String): Boolean {
        val numbers = book.items[item.lowercase().trim()]
        if (!numbers.isNullOrEmpty()) return numbers.any { it in state.inventoryIds }
        return state.has(item) || otherLanguage
    }

    /** Steps that can never open: they need (directly or through others) a lost step. */
    private val blocked: Set<String>
        get() {
            val out = HashSet<String>(); var grew = true
            while (grew) {
                grew = false
                for (s in book.steps) {
                    if (s.id in out || settled(s.id)) continue
                    if (s.needs.done.any { it in journal.lost || it in out }) { out += s.id; grew = true }
                }
            }
            return out
        }

    /** Why the player is off the routes the book covers, or null. Then there is no NEXT, and
     *  nothing is asked of NudgeAI. */
    val offRoute: String?
        get() {
            book.forks.firstOrNull { forkState(it.id) == ForkState.Off }?.let { return "fork ${it.id}" }
            val blocked = this.blocked
            val candidates = this.candidates
            candidates.firstOrNull()?.let { if (it.id in blocked) return "${it.id} needs a lost step" }
            if (open.isEmpty()) {
                // (a lost step a finished step needed is moot: the player got past it some other way)
                val needed = book.steps.filter { settled(it.id) }.flatMap { it.needs.done }.toSet()
                book.steps.firstOrNull {
                    applies(it) && !settled(it.id) && (it.id in blocked || (it.id in journal.lost && it.id !in needed))
                }?.let { return "${it.id} is no longer possible" }
            }
            return null
        }

    /** What the server is told about the route: on, undecided (NEXT is the step that decides a
     *  fork), or off. */
    enum class Route(val raw: String) { On("on"), Undecided("undecided"), Off("off") }
    val route: Route
        get() {
            if (offRoute != null) return Route.Off
            val n = next
            if (n != null && book.forks.any { it.decidedBy == n.id && forkState(it.id) == ForkState.Undecided }) return Route.Undecided
            return Route.On
        }

    /** Room numbers decide; the names are only for people (and a fallback for a step authored
     *  without numbers). */
    fun isHere(step: HintBook.Step): Boolean {
        if (step.where.rooms.isNotEmpty()) return state.room in step.where.rooms
        if (step.where.names.isEmpty()) return true
        return step.where.names.any { state.roomName.lowercase().contains(it.lowercase()) }
    }

    /** The most specific name the Book gives a step's place. */
    fun place(step: HintBook.Step): String? = step.where.names.lastOrNull()

    /** What the Book calls the room the player is standing in, if any step lives there. */
    val hereName: String? get() = book.steps.firstOrNull { state.room in it.where.rooms }?.let(::place)

    /** The open steps for the room the player is standing in. */
    val here: List<HintBook.Step> get() = open.filter(::isHere)

    /** The game proper has begun: a step is done, or the player is or has been somewhere the
     *  Book knows (9 Nov 2026). */
    val started: Boolean get() = journal.done.isNotEmpty() || inGame

    /** The player isn't in control, and it's no idle beat: a cutscene or the credits, or the game
     *  proper hasn't begun. The hint screen reads it. */
    val watching: Boolean get() = (outSince?.let { System.currentTimeMillis() - it >= IDLE_BEAT } ?: false) || (state.room >= 0 && !started)

    /** Since when each reading has said the player isn't in control; null: they are. */
    private var outSince: Long? = null
    /** The game is let go after a pause (PlaySession.apply): the beat counts from the next reading,
     *  never across the pause (it aged under the pause menu, and coming back the hint screen said
     *  "Nothing to solve yet" to someone in front of a puzzle). */
    fun letGo() { outSince = null }

    /** A fresh reading is on its way: the hint panel has just opened (PlayView's show). */
    var looking by mutableStateOf(false)

    /** The puzzle the hint screen can show now: `next`, once a fresh reading says the player is in
     *  control of a running game. The one condition for its words and for asking NudgeAI, so a hint
     *  is never asked for that the screen isn't showing. */
    val ready: HintBook.Step? get() = if (looking || watching || state.room < 0) null else next

    /** Standing, or having stood, in a room the Book knows. */
    private val inGame: Boolean get() = (journal.visitedRooms + state.room).any { it in bookRooms }
    private val bookRooms: Set<Int> by lazy { book.steps.flatMap { it.where.rooms }.toSet() }

    /** Which hero the player is playing, in a game with several: the engine's ego actor, named by the Book. */
    val playing: String? get() { val ego = state.vars["ego"] ?: return null; return book.characters.entries.firstOrNull { it.value == ego }?.key }

    /** What to do next: the first open step here, else the first open anywhere. None off route. */
    val next: HintBook.Step? get() = if (offRoute != null) null else here.firstOrNull() ?: open.firstOrNull()

    /** This playthrough has reached THE END (Completion). */
    val ended: Boolean get() = journal.ended == true

    /** Steps seen finished so far, in Book order (passed ones aren't: nobody saw them done). */
    val finished: List<HintBook.Step> get() = book.steps.filter { applies(it) && it.id in journal.done }

    val currentChapter: HintBook.Chapter?
        get() { val first = open.firstOrNull()?.chapter; return book.chapters.firstOrNull { it.id == first } ?: book.chapters.lastOrNull() }

    /** Finished chapters count in full; the current one by its finished steps (passed ones
     *  count). Only steps in play count. For a fork that hasn't gone a way we cover, one branch's
     *  worth of weight is held in reserve. */
    val progress: Double
        get() {
            var earned = 0.0; var available = 0.0
            val reserves = HashMap<String, MutableList<Double>>()
            for (chapter in book.chapters) {
                val all = book.steps.filter { it.chapter == chapter.id }
                val steps = all.filter { applies(it) && it.id !in journal.lost }
                if (steps.isEmpty()) {
                    val forks = all.mapNotNull { it.forkBranch?.first }.toSet()
                    if (all.isNotEmpty() && all.all { it.forkBranch != null } && forks.size == 1) reserves.getOrPut(forks.first()) { mutableListOf() } += chapter.weight
                    continue
                }
                val finished = steps.count { settled(it.id) }
                earned += chapter.weight * finished / steps.size
                available += chapter.weight
            }
            for ((fork, weights) in reserves) if (forkState(fork) == ForkState.Undecided || forkState(fork) == ForkState.Off) available += weights.maxOrNull() ?: 0.0
            return if (available > 0) minOf(1.0, earned / available) else 0.0
        }

    // MARK: Reveals and memory

    /** What the hint screen has shown for a step, rung by rung. */
    fun rungs(step: HintBook.Step): Journal.Rungs = journal.rungs[step.id] ?: Journal.Rungs()

    /** NudgeAI answered: keep its words for the hint screen, and (nudges and hints, not the
     *  answer) on the ladder the model reads so it never repeats itself. One write. */
    fun record(text: String, step: HintBook.Step, rung: NudgeAI.Ask) {
        var j = journal.copy(rungs = journal.rungs + (step.id to rungs(step).with(rung, text)))
        if (rung != NudgeAI.Ask.Next) j = j.remembering(step.id, text)
        journal = j
        persist()
    }

    private fun persist() = recorder.persist()
    private fun log(s: String) { runCatching { AppLog.note("hints", s) } }

    private companion object {
        /** How long "not in control" has to last before it's believed. The games' own idle beats read the
         *  same as a cutscene: an instant in the goblin games, two to seven seconds while Zanthia thinks
         *  aloud (measured, 21 Dec 2026), and the hint screen said "Nothing to solve yet" to someone
         *  standing in front of a puzzle. */
        const val IDLE_BEAT = 8_000L
    }
}
