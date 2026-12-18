// Android: hints/SaveStory.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// How far a playthrough is, read from its journal: by the walkthrough's
/// steps where the game has one (finer), else by its room map. Nil when
/// there's nothing to measure against yet.
@MainActor
enum Progress {
    static func of(_ gameID: String, journal: Journal) -> Double? {
        if let book = HintBook.load(for: gameID) {
            let matcher = HintMatcher(book: book, recorder: Recorder(game: gameID, reading: journal))
            matcher.readInHindsight()     // as a save's (SaveStory): at or past THE END, its last step is done
            return matcher.progress
        }
        return Shelves.map(gameID)?.progress(visited: journal.visitedRooms)
    }

    // A save's progress comes with its story (SaveStory.of), the one read of its journal.

    /// Whether this game's progress can be measured at all, for "No progress tracking yet".
    static func tracked(_ gameID: String) -> Bool {
        Shelves.books.available.contains(gameID) || Shelves.maps.available.contains(gameID)
    }
}
