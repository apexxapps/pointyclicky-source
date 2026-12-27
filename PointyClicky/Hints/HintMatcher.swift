// Android: hints/HintMatcher.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation

/// The comparison: the Book (what the game needs) against the Journal (what
/// the player has done) gives the frontier, the steps open right now, in the
/// Book's order. The hint screen shows the next step on it.
/// No network, no model: a handful of comparisons.
///
/// Its twin is walkthroughs/engine/matcher.py (mode "2"): the walkthrough engine
/// plays every run's saves through it to prove a book points at the step about to
/// be played (frontier.py). Both run walkthroughs/engine/matcher-cases.json
/// (MatcherTest, DEBUG): change one and the other in the same commit.
///
/// Branches (docs/HINTS.md, "Branches"): a fork is undecided until its deciding
/// step is done, then leaning, locked or off; facts are read on every reading in control;
/// a step whose `lost_when` holds is lost (never done by implication); chapters
/// that close pass their open steps (never told as finished). Off the routes the
/// book covers, there is no NEXT and the sheet says so (`offRoute`).
@MainActor @Observable
final class HintMatcher {
    let book: HintBook
    private(set) var state = GameState()
    /// The journal belongs to the game's Recorder; the matcher scores it and
    /// notes which steps are done.
    let recorder: Recorder
    var journal: Journal {
        get { recorder.journal }
        set { recorder.journal = newValue }
    }

    /// The copy isn't in the book's language (docs/LANGUAGES.md): an item the book has
    /// no number for can't be told by its name (`carries`).
    let otherLanguage: Bool

    init(book: HintBook, recorder: Recorder, otherLanguage: Bool = false) {
        self.book = book
        self.recorder = recorder
        self.otherLanguage = otherLanguage
    }

    // MARK: Feeding it

    /// What a reading did to THE END (Completion), the one edge the play screen acts on:
    /// reached it, or, once past it, the game began a new playthrough of its own.
    enum EndEvent: String { case reached, newPlaythrough }

    /// Every reading comes here, cutscenes included, so `watching` is always
    /// current. Evidence is read while the player is in control in the game proper,
    /// and at THE END (docs/HINTS.md, "When evidence is read"). Everything decided
    /// here (done, forks, facts, lost, passed) goes in the journal, so a save's
    /// journal is scored the same way later without the game running.
    @discardableResult
    func update(_ reading: GameState) -> EndEvent? {
        // (A flag is read where the reader puts it for the edition running, pt::flagsInVariables:
        // a book's `bitsInVars` is for apps before 1.5.1, and is not read here. Loom's VGA talkie
        // keeps its flags in a table of their own, its FM Towns release in the variables, 26 Dec 2026.)
        let s = reading
        outSince = s.inCutscene ? outSince ?? .now : nil
        state = s
        var event: EndEvent?
        if let end = book.end {
            if journal.ended != true, inGame, holds(end.when) {
                // THE END: the book's end flag, read on every reading, cutscenes included (a finale
                // is one), once the game proper has begun. Kept in the journal, so every save made
                // from here on carries it.
                journal.ended = true
                persist()
                AppLog.note("hints: THE END (%@)", book.game)
                event = .reached
            } else if journal.ended == true, !s.inCutscene, bookRooms.contains(s.room), !holds(end.when, live: true) {
                // Past THE END, the player in control in the game proper where the end's state no
                // longer holds now (its rooms by where the player stands, not where they have
                // been): the game started again by itself or from its own menu (Maniac Mansion's
                // restart, Discworld's RestartGame). A new playthrough: a new journal, as a new game's.
                recorder.reset(fromStart: true)
                AppLog.note("hints: a new playthrough after THE END (%@)", book.game)
                return .newPlaythrough
            }
        }
        // Nothing is read before the game proper (a title or difficulty menu: the game's flags
        // aren't set up yet, and a "flag is 0" step would pass). A cutscene waits for control to
        // come back: it may show what isn't the player's yet (an intro, a flashback, a room ahead,
        // a flag it sets and clears). The finale is the one cutscene control never comes back
        // from, and its state is final: from THE END on, while the end still holds, each reading
        // is read for what was done (its steps tick by their own evidence; nothing is decided
        // about the route), so the bar is full by the steps exactly at the ending.
        let finale = s.inCutscene && atEnd
        guard !s.inCutscene || finale, inGame else { return event }
        let before = journal
        var j = journal
        // Facts: settled at a new game, read on every reading in control (the latest reading wins).
        if !finale { for fact in book.facts { j.facts[fact.id] = holds(fact.when, j) } }
        // Evidence: every step whose done_when holds, on any branch.
        for step in book.steps where !j.done.contains(step.id) && holds(step.doneWhen, j) {
            j.done.insert(step.id); j.lost.remove(step.id); j.passed.remove(step.id)
            j.latest = step.id        // several at once: the last in the Book's order
            AppLog.note("hints: done %@", step.id)
        }
        imply(&j)
        // The route (forks, lost steps) is decided only in control: a finale decides nothing.
        if !finale { decideRoute(&j) }
        closeChapters(&j)
        if j != before { journal = j; persist() }
        AppLog.note("hints: room=%d '%@' objects=%d inventory=%d here=%d open=%d next=%@%@", s.room, s.roomName, s.objects.count, s.inventory.count,
              here.count, open.count, next?.id ?? "-", offRoute.map { " off route: \($0)" } ?? "")
        return event
    }

    /// The route, from a reading in control: forks are undecided until the deciding step is
    /// done; then the branch whose `when` holds (locked at once, or once `lockedWhen` holds),
    /// or off. Locked never changes. Lost: no longer possible in this playthrough (until its
    /// own evidence turns up).
    private func decideRoute(_ j: inout Journal) {
        for fork in book.forks where j.forks[fork.id]?.locked != true {
            let branch = fork.branches.first { holds($0.when, j) }?.id
            if fork.compat {
                if let branch { j.forks[fork.id] = .init(branch: branch, locked: false) }   // (v1 paths: never cleared)
                continue
            }
            guard let by = fork.decidedBy, j.done.contains(by) else { j.forks[fork.id] = nil; continue }
            j.forks[fork.id] = .init(branch: branch, locked: branch != nil && (fork.lockedWhen.map { holds($0, j) } ?? true))
        }
        if let first = book.forks.compactMap({ j.forks[$0.id]?.branch }).first { j.path = first }   // (what 1.4.5 reads)
        for step in book.steps where !j.done.contains(step.id) && !j.lost.contains(step.id) {
            if let lost = step.lostWhen, holds(lost, j) { j.lost.insert(step.id); AppLog.note("hints: lost %@", step.id) }
        }
    }

    /// In a game whose chapters only go forward, a step done in a later chapter
    /// closes the chapters before it: their open steps are passed (the player may
    /// never have done them), so they're never told as finished. Only steps that apply count (another
    /// branch's step, done by an item every route gains, closes nothing).
    private func closeChapters(_ j: inout Journal) {
        guard book.chaptersClose else { return }
        let furthest = book.steps.filter { j.done.contains($0.id) && applies($0, j) }.compactMap { chapterIndex[$0.chapter] }.max() ?? 0
        for step in book.steps where applies(step, j) && !j.done.contains(step.id) && !j.lost.contains(step.id)
            && !j.passed.contains(step.id) && (chapterIndex[step.chapter] ?? furthest) < furthest {
            j.passed.insert(step.id)
            AppLog.note("hints: passed %@ (its chapter is over)", step.id)
        }
    }

    /// A saved journal judged in hindsight (SaveStory, at every rescore: each launch and each book
    /// that arrives or changes). At or past THE END by what it kept (Completion.reached: the flag
    /// held live, or proved by the rooms, facts and branches it saw), its steps whose evidence is
    /// the end flag (the full bar's law: the last step's `done_when` is `end.when`) are done by that
    /// same rule, with what they need and the chapters they close, as at the finale's reading
    /// (docs/HINTS.md, "When evidence is read"). So an old journal that saw the ending (Monkey
    /// Island's over the credits, before its wedding and root beer were read in the finale) reads
    /// 100% because its steps are done, never by an override; one short of the end is unchanged.
    /// Nothing is decided about the route (no live reading). Returns whether THE END is reached.
    @discardableResult
    func readInHindsight() -> Bool {
        guard let end = book.end, Completion.reached(journal, book: book) else { return false }
        var j = journal
        for step in book.steps where step.doneWhen == end.when && applies(step, j) && !j.done.contains(step.id) {
            j.done.insert(step.id); j.lost.remove(step.id); j.passed.remove(step.id)
            j.latest = step.id
        }
        imply(&j)
        closeChapters(&j)
        if j != journal { journal = j }
        return true
    }

    /// Past THE END, and the end still holds now (its rooms by where the player stands): the finale.
    private var atEnd: Bool { journal.ended == true && book.end.map { holds($0.when, live: true) } == true }

    /// A step whose dependant is finished is finished too, whether or not the
    /// engine ever showed us the moment it happened: never a lost one.
    private func imply(_ j: inout Journal) {
        var implied = true
        while implied {
            implied = false
            for step in book.steps where j.done.contains(step.id) {
                for need in step.needs.done where !j.done.contains(need) && !j.lost.contains(need) && heldFor(need, j) {
                    j.done.insert(need); j.passed.remove(need); implied = true
                    AppLog.note("hints: done %@ (implied by %@)", need, step.id)
                }
            }
        }
    }

    /// A step done by holding things (`done_when.holds`: Lure's knife and bottle, taken together) is
    /// implied done by a step that needs it only if each of them has been held in this playthrough,
    /// where the journal keeps that (Journal.held, from a new game on): a later step can need just one
    /// of them (Lure's mead, the bottle), and the knife never taken was told as taken, its puzzle never
    /// shown (Max, 19 Dec 2026). A journal that doesn't keep it implies as ever.
    private func heldFor(_ id: String, _ j: Journal) -> Bool {
        guard let held = j.held, let step = book.steps.first(where: { $0.id == id }) else { return true }
        return step.doneWhen.holds.allSatisfy(held.contains)
    }

    // MARK: Conditions

    /// A condition against the live reading and the journal: every key holds
    /// (`lacks`: none of its items carried); `any`, `all`, `not` combine; a fact or a branch is what the journal has
    /// settled. An empty condition never holds.
    /// `live`: a room holds only while the player stands in it (THE END's "does it still hold now").
    func holds(_ c: HintBook.Condition, _ j: Journal? = nil, live: Bool = false) -> Bool {
        let j = j ?? journal
        guard !c.isEmpty else { return false }
        return c.inventoryHas.allSatisfy { state.has($0) }
            && c.holds.allSatisfy { state.inventoryIds.contains($0) }
            && !c.lacks.contains { state.inventoryIds.contains($0) }
            && c.vars.allSatisfy { state.value(of: $0.key) == $0.value }
            && (c.visitedRoom.map { live ? state.room == $0 : j.visitedRooms.contains($0) } ?? true)
            && (c.any.isEmpty || c.any.contains { holds($0, j, live: live) })
            && c.all.allSatisfy { holds($0, j, live: live) }
            && !c.not.contains { holds($0, j, live: live) }
            && (c.fact.map { j.facts[$0] == true } ?? true)
            && (c.branch.map { b in
                    guard let ref = HintBook.branchRef(b) else { return false }
                    return j.forks[ref.fork]?.branch == ref.branch
                } ?? true)
    }

    // MARK: The frontier

    enum ForkState: String { case undecided, leaning, locked, off }

    func forkState(_ id: String) -> ForkState {
        guard let f = journal.forks[id] else { return .undecided }
        guard f.branch != nil else { return .off }
        return f.locked ? .locked : .leaning
    }

    /// The branch a fork went down, if it has.
    func branch(of fork: HintBook.Fork) -> HintBook.Fork.Branch? {
        journal.forks[fork.id]?.branch.flatMap { b in fork.branches.first { $0.id == b } }
    }

    private func applies(_ step: HintBook.Step, _ j: Journal? = nil) -> Bool {
        let j = j ?? journal
        if let fb = step.forkBranch, j.forks[fb.fork]?.branch != fb.branch { return false }
        if let a = step.appliesWhen, !holds(a, j) { return false }
        return true
    }

    /// THE STORY SO FAR as the book has it (walkthroughs/STORY.md): the furthest step settled with
    /// every step before it settled too (lost ones aside), and the story of the nearest step at or
    /// before it that has one, within `reach` steps. Nil when there's none that near, or when the
    /// playthrough has run more than `reach` steps ahead of that point out of the book's order (the
    /// stored story would leave too much out): the recap is then NudgeAI's, written live when asked.
    func storedStory(reach: Int) -> String? {
        let steps = book.steps.filter { applies($0) && !journal.lost.contains($0.id) }
        let end = (steps.firstIndex { !settled($0.id) } ?? steps.count) - 1
        guard end >= 0, steps[(end + 1)...].filter({ journal.done.contains($0.id) }).count <= reach else { return nil }
        return steps[max(0, end - reach + 1)...end].reversed().lazy.compactMap(\.story).first
    }

    /// Done, or passed with its chapter: nothing more to do there.
    private func settled(_ id: String) -> Bool { journal.done.contains(id) || journal.passed.contains(id) }
    private func closed(_ id: String) -> Bool { settled(id) || journal.lost.contains(id) }

    @ObservationIgnored private lazy var chapterIndex = Dictionary(book.chapters.enumerated().map { ($1.id, $0) }, uniquingKeysWith: { a, _ in a })

    /// How far into the Book the player has got, as a chapter index: the
    /// furthest chapter with a finished step, or the first one not yet
    /// finished, whichever is later. Steps past it stay closed even with
    /// their `needs` met, so nothing from Part 3 is offered (or sent to the
    /// model) in the first minute of Part 1.
    private var reachedChapter: Int {
        let steps = book.steps.filter { applies($0) }
        let furthestDone = steps.filter { settled($0.id) }.compactMap { chapterIndex[$0.chapter] }.max() ?? 0
        let firstUnfinished = steps.first { !closed($0.id) }.flatMap { chapterIndex[$0.chapter] } ?? 0
        return max(furthestDone, firstUnfinished)
    }

    private func reached(_ step: HintBook.Step, _ limit: Int) -> Bool {
        guard let i = chapterIndex[step.chapter] else { return true }
        return i <= limit
    }

    /// Steps that apply, aren't finished or lost, within the chapters reached, in Book order.
    private var candidates: [HintBook.Step] {
        let limit = reachedChapter
        return book.steps.filter { applies($0) && !closed($0.id) && reached($0, limit) }
    }

    /// Steps whose requirements are met and that aren't finished, in Book order,
    /// within the chapters the player has reached.
    ///
    /// An item never holds the whole frontier shut: when every step whose steps-before
    /// are done waits on something the reading doesn't show carried, those steps are open
    /// all the same. The reading can be wrong about an item (a name that changes with a
    /// count: The Dig's "glowing crystals", which an app reading names never took for the
    /// book's "glowing crystal", 1 Dec 2026), and a step's own hints say where to get one
    /// that's really missing: "nothing open" while the game still has a puzzle helps nobody.
    var open: [HintBook.Step] {
        let ready = candidates.filter { $0.needs.done.allSatisfy(settled) }
        let held = ready.filter { $0.needs.inventory.allSatisfy(carries) }
        return held.isEmpty ? ready : held
    }

    /// An item a step needs is carried when one of the game's own numbers for it is (the
    /// book's `items`), in every language. Only an item the book has no number for (a v1
    /// book; a title the game writes at run time) is still read by name, and in another
    /// language's copy, where the name says nothing, it doesn't hold the step shut (the
    /// steps before it still do, and what's done is told by the game's numbers as ever).
    private func carries(_ item: String) -> Bool {
        if let numbers = book.items[item.lowercased().trimmingCharacters(in: .whitespaces)], !numbers.isEmpty {
            return numbers.contains(where: state.inventoryIds.contains)
        }
        return state.has(item) || otherLanguage
    }

    /// Steps that can never open: they need (directly or through others) a lost step.
    private var blocked: Set<String> {
        var out = Set<String>(), grew = true
        while grew {
            grew = false
            for s in book.steps where !out.contains(s.id) && !settled(s.id)
                && s.needs.done.contains(where: { journal.lost.contains($0) || out.contains($0) }) {
                out.insert(s.id); grew = true
            }
        }
        return out
    }

    /// Why the player is off the routes the book covers, or nil: a fork went a
    /// way we don't cover, or the book's way on needs a step that's no longer
    /// possible. Then there is no NEXT, and nothing is asked of NudgeAI.
    var offRoute: String? {
        if let f = book.forks.first(where: { forkState($0.id) == .off }) { return "fork \(f.id)" }
        let blocked = self.blocked
        let candidates = self.candidates
        if let head = candidates.first, blocked.contains(head.id) { return "\(head.id) needs a lost step" }
        if open.isEmpty {
            // (a lost step a finished step needed is moot: the player got past it some other way)
            let needed = Set(book.steps.filter { settled($0.id) }.flatMap(\.needs.done))
            if let stuck = book.steps.first(where: { applies($0) && !settled($0.id)
                && (blocked.contains($0.id) || (journal.lost.contains($0.id) && !needed.contains($0.id))) }) {
                return "\(stuck.id) is no longer possible"
            }
        }
        return nil
    }

    /// What the server is told about the route: on, undecided (NEXT is the step
    /// that decides a fork), or off.
    enum Route: String { case on, undecided, off }
    var route: Route {
        if offRoute != nil { return .off }
        if let n = next, book.forks.contains(where: { $0.decidedBy == n.id && forkState($0.id) == .undecided }) { return .undecided }
        return .on
    }

    /// Room numbers decide; the names are only for people (and a fallback
    /// for a step authored without numbers). Matching the names too made the
    /// whole of Woodtick count as "inside Wally's shop".
    func isHere(_ step: HintBook.Step) -> Bool {
        if !step.where.rooms.isEmpty { return step.where.rooms.contains(state.room) }
        if step.where.names.isEmpty { return true }
        return step.where.names.contains { state.roomName.lowercased().contains($0.lowercased()) }
    }

    /// The most specific name the Book gives a step's place (names run broad
    /// to narrow: "Woodtick, Wally's cartography shop").
    func place(of step: HintBook.Step) -> String? { step.where.names.last }

    /// What the Book calls the room the player is standing in, if any step lives there.
    var hereName: String? {
        book.steps.first { $0.where.rooms.contains(state.room) }.flatMap(place(of:))
    }

    /// The open steps for the room the player is standing in.
    var here: [HintBook.Step] { open.filter(isHere) }

    /// The game proper has begun: a step is done, or the player is or has been
    /// somewhere the Book knows. Before that (a title or difficulty menu) there
    /// is nothing to hint, in every game (9 Nov 2026).
    var started: Bool { !journal.done.isEmpty || inGame }

    /// The player isn't in control, and it's no idle beat: a cutscene or the credits, or the game
    /// proper hasn't begun (a title or difficulty menu). Nothing to hint and
    /// nobody is stuck (9 Nov 2026). The hint screen reads it. (A game that can't say its room yet
    /// isn't watching: the hint screen says hints wake up once it's running.)
    var watching: Bool { outSince.map { Date.now.timeIntervalSince($0) >= Self.idleBeat } ?? false || (state.room >= 0 && !started) }

    /// Since when each reading has said the player isn't in control; nil: they are.
    @ObservationIgnored private var outSince: Date?
    /// The game is let go after a pause (PlaySession.apply): the beat counts from the next reading,
    /// never across the pause (it aged under the pause menu, and coming back the hint screen said
    /// "Nothing to solve yet" to someone in front of a puzzle).
    func letGo() { outSince = nil }
    /// How long that has to last before it's believed. The games' own idle beats read the same as a cutscene:
    /// an instant in the goblin games, two to seven seconds while Zanthia thinks aloud (measured, 21 Dec 2026),
    /// and the hint screen said "Nothing to solve yet" to someone standing in front of a puzzle.
    private static let idleBeat: TimeInterval = 8

    /// A fresh reading is on its way: the hint panel has just opened (PlayView.show).
    var looking = false

    /// The puzzle the hint screen can show now: `next`, once a fresh reading says the player is in
    /// control of a running game. The one condition for its words and for asking NudgeAI, so a hint
    /// is never asked for that the screen isn't showing.
    var ready: HintBook.Step? { looking || watching || state.room < 0 ? nil : next }

    /// Standing, or having stood, in a room the Book knows.
    private var inGame: Bool { !bookRooms.isDisjoint(with: journal.visitedRooms.union([state.room])) }
    @ObservationIgnored private lazy var bookRooms = Set(book.steps.flatMap(\.where.rooms))

    /// Which hero the player is playing, in a game with several (Day of the
    /// Tentacle's kids): the engine's ego actor, named by the Book.
    var playing: String? {
        guard let ego = state.vars["ego"] else { return nil }
        return book.characters.first { $0.value == ego }?.key
    }

    /// What to do next: the first open step here, else the first open anywhere.
    /// None off the routes the book covers.
    var next: HintBook.Step? {
        guard offRoute == nil else { return nil }
        return here.first ?? open.first
    }

    /// This playthrough has reached THE END (Completion).
    var ended: Bool { journal.ended == true }

    /// Steps seen finished so far, in Book order (passed ones aren't: nobody saw them done).
    var finished: [HintBook.Step] { book.steps.filter { applies($0) && journal.done.contains($0.id) } }

    var currentChapter: HintBook.Chapter? {
        let first = open.first?.chapter
        return book.chapters.first { $0.id == first } ?? book.chapters.last
    }

    /// Finished chapters count in full; the current one by its finished steps
    /// (passed ones count: the chapter is over). Only steps in play count: the
    /// ones that apply, less the lost. For a fork that hasn't gone a way we
    /// cover, one branch's worth of weight is held in reserve, so the trunk
    /// isn't over-counted before the choice.
    var progress: Double {
        var earned = 0.0, available = 0.0
        var reserves: [String: [Double]] = [:]
        for chapter in book.chapters {
            let all = book.steps.filter { $0.chapter == chapter.id }
            let steps = all.filter { applies($0) && !journal.lost.contains($0.id) }
            if steps.isEmpty {
                let forks = Set(all.compactMap { $0.forkBranch?.fork })
                if !all.isEmpty, all.allSatisfy({ $0.forkBranch != nil }), forks.count == 1, let f = forks.first {
                    reserves[f, default: []].append(chapter.weight)
                }
                continue
            }
            let finished = steps.filter { settled($0.id) }.count
            earned += chapter.weight * Double(finished) / Double(steps.count)
            available += chapter.weight
        }
        for (fork, weights) in reserves where [.undecided, .off].contains(forkState(fork)) {
            available += weights.max() ?? 0
        }
        return available > 0 ? min(1, earned / available) : 0
    }

    // MARK: Reveals and memory

    /// What the hint screen has shown for a step, rung by rung.
    func rungs(for step: HintBook.Step) -> Journal.Rungs { journal.rungs[step.id] ?? Journal.Rungs() }

    /// NudgeAI answered: keep its words for the hint screen, and (nudges and
    /// hints, not the answer) on the ladder the model reads so it never
    /// repeats itself. One write.
    func record(_ text: String, for step: HintBook.Step, rung: NudgeAI.Ask) {
        journal.rungs[step.id, default: Journal.Rungs()][rung] = text
        if rung != .next { journal.remember(step: step.id, told: text) }
        persist()
    }

    private func persist() { recorder.persist() }
}
