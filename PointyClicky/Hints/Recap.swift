// Android: hints/Recap.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import CryptoKit

/// THE STORY SO FAR (1.8.0, Simon 18-19 Dec 2026): a few lines in the game's own tone on what has
/// happened so far in this playthrough and where the player is, for anyone coming back to a game.
/// Free for every player. Mostly stored: the book carries a story every few steps, written ahead and
/// checked (walkthroughs/STORY.md), shown at once for nothing when the playthrough has followed the
/// book. Otherwise (another language, its own order, a game with no stories) NudgeAI writes it live,
/// when the player asks (after a while away it is offered, never awaited), by the recap's own rules (server/api/src/recap.ts), from the save's own journal: with a
/// walkthrough, its finished steps' story lines; without, the rooms and things the journal saw.
/// It only ever sees what's done, so it can't spoil ahead. A live one is kept on this device by the
/// progress it was told from, so the same progress is never paid for twice. Nothing to tell, or no
/// answer: no recap, the game simply opens. After a while away it opens by itself only when its words
/// are here already; one still to be written is offered, and written if the player asks.
@MainActor
enum Recap {
    /// How far back from the furthest step done a stored story may be (walkthroughs/engine/stories.py `EVERY`).
    static let reach = 5
    /// Away this long, a Continue opens on the story so far, or offers it (the pause menu has it any time).
    static let away: TimeInterval = 2 * 24 * 3600

    /// What there is to tell: the words already (stored in the book, or kept on this device), or what
    /// NudgeAI would write them from, which is only ever sent when the player asks (19 Dec 2026).
    enum Found: Equatable {
        case words(String, AnswerSource)
        case unwritten(Asking)
    }
    /// `source`: what it will have had behind it, the walkthrough or the save alone.
    struct Asking: Equatable { fileprivate let payload: Data; fileprivate let key: String; let source: AnswerSource }

    /// The story so far for a save's journal, without asking the server. Nil when there's nothing to tell.
    /// `given`: play's own matcher, reading this journal already (the pause menu's ask); else one is made for it (a save's).
    static func find(_ game: Game, journal: Journal, nudgeAI: NudgeAI, matcher given: HintMatcher? = nil) -> Found? {
        let english = nudgeAI.language == .english
        let matcher = given ?? HintBook.load(for: game.id).map { HintMatcher(book: $0, recorder: Recorder(game: game.id, reading: journal), otherLanguage: !english) }
        if english, let stored = matcher?.storedStory(reach: reach) { return .words(stored, .written) }
        guard let told = told(game, journal, matcher: matcher, otherLanguage: !english) else { return nil }
        var body: [String: Any] = ["game": game.id, "voice": told.voice, "context": told.context]
        if !english { body["language"] = nudgeAI.language.code }
        guard let payload = try? JSONSerialization.data(withJSONObject: body, options: .sortedKeys) else { return nil }
        // Kept by progress and the room it's in, not by every word of the journal (what was last heard changes every session).
        let progress = [game.id, nudgeAI.language.code, String(journal.lastRoom)] + (matcher.map { $0.finished.map(\.id) }
            ?? journal.everHeld + Set(journal.roomNames.values.compactMap(SaveStory.readableRoom)).sorted())
        let key = SHA256.hash(data: Data(progress.joined(separator: "\u{1f}").utf8)).map { String(format: "%02x", $0) }.joined()
        let source: AnswerSource = matcher == nil ? .least : .live
        if let kept = Kept.text(key) { return .words(kept, source) }
        return .unwritten(Asking(payload: payload, key: key, source: source))
    }

    /// NudgeAI writes it, and it's kept. Nil when no answer came.
    static func write(_ asking: Asking, _ game: Game, nudgeAI: NudgeAI) async -> String? {
        do {
            let (data, code, response, _) = try await nudgeAI.send(asking.payload, game: game.id, path: "v1/recap")
            if response?.value(forHTTPHeaderField: "X-PC-Reattest") == "1" || code == 401 { await AppProof.shared.forget() }
            let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
            guard code == 200, let text = json["text"] as? String, !text.isEmpty else {
                AppLog.note("recap: server %d %@", code, json["reason"] as? String ?? "-")
                return nil
            }
            Kept.keep(text, asking.key)
            return text
        } catch {
            AppLog.note("recap: %@", "\(error)")
            return nil
        }
    }

    /// What the recap is told: the game's voice, and the journal written out (SO FAR, NOW, UP NEXT).
    /// Nil when the journal has nothing to tell yet.
    static func told(_ game: Game, _ journal: Journal, matcher: HintMatcher?, otherLanguage: Bool) -> (voice: String, context: String)? {
        // A copy in another language: the game's own words, with its accented letters put right.
        let own: (String) -> String = otherLanguage ? GameLanguage.readable : { $0 }
        var now = ""
        if let place = SaveStory.of(game.id, journal: journal).placeLine { now += "Where: \(place)\n" }
        now += "Carrying: " + (journal.inventory.isEmpty ? "nothing" : journal.inventory.map(own).joined(separator: ", ")) + "\n"
        if !journal.lines.isEmpty { now += "Recently heard: " + journal.lines.suffix(6).map(own).joined(separator: " / ") + "\n" }
        let tried = journal.tried.suffix(5).map { own($0.sentence) }
        if !tried.isEmpty { now += "Recently pointed at (not necessarily done): " + tried.joined(separator: "; ") + "\n" }

        if let m = matcher {
            let done = m.finished
            guard !done.isEmpty else { return nil }
            var s = "GAME: \(game.title)\n\nSO FAR (oldest first)\n"
            if done.count > 14 { s += "- (\(done.count - 14) earlier puzzles)\n" }
            for step in done.suffix(14) { s += "- \(step.doneLine ?? step.goal)\n" }
            if let chapter = m.currentChapter?.title { s += "\nChapter now: \(chapter)\n" }
            s += "\nNOW\n" + now
            // The open puzzles by their spoiler-free titles only: what they were in the middle of, never how.
            let next = m.open.compactMap(\.title).prefix(3)
            if !next.isEmpty { s += "\nUP NEXT (titles only)\n" + next.map { "- \($0)\n" }.joined() }
            return (m.book.voice, s)
        }
        // No walkthrough: the rooms and things the journal saw.
        let rooms = journal.roomNames.values.compactMap(SaveStory.readableRoom)
        guard !journal.everHeld.isEmpty || !rooms.isEmpty || !journal.lines.isEmpty else { return nil }
        var s = "GAME: \(game.title)\n\nSO FAR\n"
        if !rooms.isEmpty { s += "Places seen: " + Set(rooms).sorted().prefix(20).joined(separator: ", ") + "\n" }
        if !journal.everHeld.isEmpty { s += "Picked up along the way, in order: " + journal.everHeld.suffix(20).map(own).joined(separator: ", ") + "\n" }
        s += "\nNOW\n" + now
        return ("\(game.title), in its own tone and humour as you know it.", s)
    }

    /// Recaps already written, by what they were told from: the newest 60, in the caches (losing them costs a recap, nothing more).
    private enum Kept {
        private static let url = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("recaps.json")
        private struct Entry: Codable { let key: String; let text: String }
        private static func all() -> [Entry] { (try? JSONDecoder().decode([Entry].self, from: Data(contentsOf: url))) ?? [] }
        static func text(_ key: String) -> String? { all().first { $0.key == key }?.text }
        static func keep(_ text: String, _ key: String) {
            let entries = [Entry(key: key, text: text)] + all().filter { $0.key != key }
            try? JSONEncoder().encode(Array(entries.prefix(60))).write(to: url, options: .atomic)
        }
    }
}
