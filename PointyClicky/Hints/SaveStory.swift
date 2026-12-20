// Android: hints/SaveStory.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A save's story, for its card (the game page's saves, Rewind, Home's
/// Continue): how far through, the chapter and the place, the line of the
/// latest step done, and how far into its run it was made. Read from the
/// journal copied beside the save (Journal.snapshot), scored against the book
/// (or room map) on this device, so a book that arrives or improves later
/// tells an old save's story too (Library.rescore). Kept on the SaveSlot in
/// library.json as a cache: every field is optional, so a cache written by an
/// older build still loads (its old `done`/`total` are ignored) and the
/// launch's rescore fills in the rest.
struct SaveStory: Codable, Hashable {
    var progress: Double? = nil      // how far, 0...1: the walkthrough's weighted progress, else the room map's (Progress)
    var walkthrough: Bool? = nil     // scored against a walkthrough: the card's "% COMPLETE" is shown only then
    var chapter: String? = nil       // the latest done step's chapter title
    var place: String? = nil         // where the player was, as the book (or the game) names it
    var line: String? = nil          // the latest done step's done_line, or "Latest: <its title>"
    var run: TimeInterval? = nil     // its playthrough's clock when it was made (Journal.run); nil: not known
    var seam: Bool? = nil            // the place kept before a rewind (Journal.seam): Rewind's "Before you went back"
    var ended: Bool? = nil           // its own journal is at or past THE END (Completion.reached): the game completed in hindsight
    // (Older caches carry `played`, the game's total: ignored.)

    /// "Part I: The Largo Embargo · Woodtick", whichever there is.
    var placeLine: String? {
        // A place the chapter already names ("Bumpusville · Bumpusville") is said once.
        let place = place.flatMap { p in chapter?.localizedCaseInsensitiveContains(p) == true ? nil : p }
        let parts = [chapter, place].compactMap { $0 }.filter { !$0.isEmpty }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }
}

extension SaveStory {
    /// The one reader of a save's journal: told as a story, its progress
    /// with it (the same measure as the live journal's, Progress.of).
    @MainActor
    static func of(_ gameID: String, journal: Journal) -> SaveStory { told(gameID, journal).story }

    /// The story, and whether the journal is at or past THE END (Completion.reached, as readInHindsight
    /// answers it: one read of the fact for the story and its stamp).
    @MainActor
    private static func told(_ gameID: String, _ journal: Journal) -> (story: SaveStory, reached: Bool) {
        var story = SaveStory(run: journal.run)
        guard let book = HintBook.load(for: gameID) else {
            story.progress = Progress.of(gameID, journal: journal)
            story.place = engineName(journal)
            return (story, false)
        }
        let matcher = HintMatcher(book: book, recorder: Recorder(game: gameID, reading: journal))
        // A journal at or past THE END: its last step done by the same rule (the full bar).
        let reached = matcher.readInHindsight()
        let finished = matcher.finished
        story.progress = matcher.progress
        story.walkthrough = true
        // The latest step done: the one the journal saw ticked last; for a journal
        // from before it kept that, the furthest done in the book's order.
        let latest = matcher.journal.latest.flatMap { id in finished.first { $0.id == id } } ?? finished.last
        if let latest {
            story.chapter = book.chapters.first { $0.id == latest.chapter }?.title
            story.line = latest.doneLine ?? "Latest: \(latest.title ?? latest.goal)"
        } else {
            story.chapter = book.chapters.first?.title
        }
        // The room the player stood in, if the book knows it; else the latest step's place.
        let here = book.steps.first { $0.where.rooms.contains(journal.lastRoom) }.flatMap(matcher.place(of:))
        story.place = (here ?? latest.flatMap(matcher.place(of:))).map(capitalised)
        return (story, reached)
    }

    /// A save's story, from the journal copied beside it. Nil when there's
    /// no journal (a save from before journals followed saves), except an
    /// autosave, told from the live journal (the autosave is where play stopped).
    @MainActor
    static func of(_ gameID: String, slot: Int, isAutosave: Bool) -> SaveStory? {
        if let j = Journal.load(game: gameID, slot: slot) {
            let read = told(gameID, j)
            var story = read.story
            story.seam = j.seam
            // Only a save's own journal judges THE END (never the live one an autosave is told from).
            if read.reached { story.ended = true }
            return story
        }
        return isAutosave ? of(gameID, journal: Journal.load(game: gameID)) : nil
    }

    /// A game with no walkthrough: the engine's own name for the room, when it
    /// has a readable one ("wood-street" reads "Wood street"; "room 12" is no name).
    private static func engineName(_ journal: Journal) -> String? {
        guard journal.lastRoom >= 0, let raw = journal.roomNames[String(journal.lastRoom)] else { return nil }
        return readableRoom(raw).map(capitalised)
    }

    /// An engine's room name as words, if it is one ("wood-street": "wood street"; "room 12" is no name). The recap's too.
    static func readableRoom(_ raw: String) -> String? {
        let name = raw.replacingOccurrences(of: "[-_]+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces)
        return name.count > 2 && name.rangeOfCharacter(from: .letters) != nil ? name : nil
    }

    /// The book's places run lower case mid-sentence ("the laundry"); a card line starts with a capital.
    private static func capitalised(_ s: String) -> String { s.prefix(1).uppercased() + s.dropFirst() }
}
