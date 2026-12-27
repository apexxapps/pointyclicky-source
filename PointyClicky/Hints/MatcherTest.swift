// Android: hints/MatcherTest.kt (and the JUnit HintMatcherTest) (android/app/src/main/java/app/apexx/pointyclicky/)
#if DEBUG
import Foundation

/// `-matcher-test` (and `-sync-test`, beside the save sync's cases): the search
/// rule against content/search-cases.json (`searchCases`, below), download names
/// against content/guess-cases.json (`guessCases`), and the hint
/// matcher against walkthroughs/engine/matcher-cases.json, the cases its Python
/// twin (walkthroughs/engine/matcher.py) runs too, so the two can't drift: the
/// walkthrough engine proves books through the twin, and the app must decide the
/// same. Read from the Mac's checkout (the simulator can; a phone can't, and says
/// so). Each case's readings go through the Recorder and the matcher as a game's
/// do. Writes Documents/matcher-test.txt, ending "ALL PASS" or what failed.
@MainActor
enum MatcherTest {
    static func run() {
        var log: [String] = []
        defer {
            try? log.joined(separator: "\n").write(to: Paths.documents.appendingPathComponent("matcher-test.txt"), atomically: true, encoding: .utf8)
            AppLog.note("matcher-test: %@", log.last ?? "-")
        }
        let file = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("walkthroughs/engine/matcher-cases.json")
        guard let data = try? Data(contentsOf: file),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let books = root["books"] as? [String: Any], let cases = root["cases"] as? [[String: Any]] else {
            log.append("FAILED: the cases aren't readable at \(file.path)")
            return
        }
        var ran = 0, failed = 0
        for c in cases where (c["modes"] as? [String] ?? ["2"]).contains("2") {
            ran += 1
            let name = c["name"] as? String ?? "?"
            var problems: [String] = []
            defer {
                if problems.isEmpty { log.append("ok   \(name)") } else { failed += 1; log.append("FAIL \(name)"); log += problems.map { "     \($0)" } }
            }
            let bookJSON = (c["book"] as? String).flatMap { books[$0] } ?? c["book"]
            guard let bookJSON, let bookData = try? JSONSerialization.data(withJSONObject: bookJSON) else { problems.append("no book"); continue }
            let book: HintBook
            do { book = try JSONDecoder().decode(HintBook.self, from: bookData) } catch { problems.append("the book doesn't decode: \(error)"); continue }
            var journal = Journal()
            if let j = c["journal"], let jd = try? JSONSerialization.data(withJSONObject: j) {
                guard let decoded = try? JSONDecoder().decode(Journal.self, from: jd) else { problems.append("the journal doesn't decode"); continue }
                journal = decoded
            }
            let recorder = Recorder(game: "matcher-test", reading: journal)
            let m = HintMatcher(book: book, recorder: recorder, otherLanguage: c["otherLanguage"] as? Bool ?? false)
            if c["hindsight"] as? Bool == true { m.readInHindsight() }     // the journal read as a save's (SaveStory)
            for (i, r) in (c["readings"] as? [[String: Any]] ?? []).enumerated() {
                let s = state(r)
                recorder.observe(s)           // the Recorder folds each reading in first, as in a game
                let event = m.update(s)
                var expect = r["expect"] as? [String: Any] ?? [:]
                if expect.keys.contains("event") {      // what this reading did to THE END (HintMatcher.EndEvent)
                    let want = expect.removeValue(forKey: "event") as? String
                    if event?.rawValue != want { problems.append("reading \(i + 1): event is \(event?.rawValue ?? "null"), expected \(want ?? "null")") }
                }
                problems += compare(m, expect, "reading \(i + 1)")
            }
            problems += compare(m, c["expect"] as? [String: Any] ?? [:], "at the end")
        }
        // The search rule's shared cases, beside the matcher's: one file answers for both.
        let search = searchCases()
        log += search.log
        ran += search.ran; failed += search.failed
        // Download file names to games (Downloads.guess), from content/guess-cases.json.
        let guesses = guessCases()
        log += guesses.log
        ran += guesses.ran; failed += guesses.failed
        // Where the SCUMM reader takes each game's flags from (pt::flagsInVariables), from the same file.
        for c in root["flags_in_variables"] as? [[String: Any]] ?? [] {
            let game = c["game"] as? String ?? "", version = c["version"] as? Int ?? 0, platform = c["platform"] as? String ?? ""
            let got = PTScummVM.flagsInVariables(forGame: game, version: Int32(version), platform: platform)
            let name = "flags: \(game) v\(version) \(platform) \(got ? "in the variables" : "a table of their own")"
            ran += 1
            if got == c["in_variables"] as? Bool { log.append("ok   \(name)") } else { failed += 1; log.append("FAIL \(name)") }
        }
        log.append("\(ran) cases: " + (failed == 0 ? "ALL PASS" : "\(failed) failed"))
    }

    /// GameSearch against content/search-cases.json, the cases the site's search runs too
    /// (site/build.py `check_search`), so the two can't drift.
    private static func searchCases() -> (log: [String], ran: Int, failed: Int) {
        let file = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("content/search-cases.json")
        guard let data = try? Data(contentsOf: file), let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let words = root["words"] as? [[String: Any]], let finds = root["finds"] as? [[String: Any]] else {
            return (["FAIL the search cases aren't readable at \(file.path)"], 1, 1)
        }
        var log: [String] = [], failed = 0
        for c in words {
            let q = c["q"] as? String ?? "", got = GameSearch.words(q)
            if got == c["words"] as? [String] { log.append("ok   search: the words of \"\(q)\"") }
            else { failed += 1; log.append("FAIL search: the words of \"\(q)\" are \(got)") }
        }
        for c in finds {
            let q = c["q"] as? String ?? "", title = c["title"] as? String ?? ""
            let got = GameSearch.matches(GameSearch.name(title, also: c["also"] as? String ?? ""), GameSearch.words(q))
            if got == c["finds"] as? Bool { log.append("ok   search: \"\(q)\" \(got ? "finds" : "doesn't find") \(title)") }
            else { failed += 1; log.append("FAIL search: \"\(q)\" \(got ? "finds" : "doesn't find") \(title)") }
        }
        return (log, words.count + finds.count, failed)
    }

    /// Downloads.guess against content/guess-cases.json: a null game is "none of ours",
    /// the answer for a game we don't play (never another game's name). The game list is the
    /// checkout's (content/details.json), as Android's GameSearchTest has it: the simulator's
    /// cached feed is what the server gave a dev run, which says no version, so it lacks the
    /// games gated by `minApp` (King's Quest VII's seven names failed so, 18 Dec 2026).
    private static func guessCases() -> (log: [String], ran: Int, failed: Int) {
        let content = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("content")
        struct Details: Decodable { var games: [Game] }
        let file = content.appendingPathComponent("guess-cases.json")
        guard let data = try? Data(contentsOf: file), let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let cases = root["cases"] as? [[String: Any]] else {
            return (["FAIL the guess cases aren't readable at \(file.path)"], 1, 1)
        }
        let details = content.appendingPathComponent("details.json")
        guard let games = (try? Data(contentsOf: details)).flatMap({ try? JSONDecoder().decode(Details.self, from: $0) })?.games else {
            return (["FAIL the game list isn't readable at \(details.path)"], 1, 1)
        }
        var log: [String] = [], failed = 0
        for c in cases {
            let name = c["name"] as? String ?? "", want = c["game"] as? String
            let got = Downloads.guess(name, among: games)?.id
            if got == want { log.append("ok   guess: \(name) is \(want ?? "none of ours")") }
            else { failed += 1; log.append("FAIL guess: \(name) is \(got ?? "none of ours"), expected \(want ?? "none of ours")") }
        }
        return (log, cases.count, failed)
    }

    private static func state(_ r: [String: Any]) -> GameState {
        var s = GameState()
        s.room = r["room"] as? Int ?? -1
        s.roomName = r["roomName"] as? String ?? ""
        s.inventory = r["inventory"] as? [String] ?? []
        s.inventoryIds = r["inventoryIds"] as? [Int] ?? []
        s.inCutscene = r["inCutscene"] as? Bool ?? false
        s.vars = r["values"] as? [String: Int] ?? [:]          // value(of:) reads a named key first
        s.raw = r["raw"] as? [Int] ?? []                        // the variables and flags as the reader gives them
        s.bits = (r["bits"] as? [Int] ?? []).map { UInt8($0) }
        return s
    }

    /// What the twin's `summary()` gives, compared key by key with what the case expects.
    private static func compare(_ m: HintMatcher, _ expect: [String: Any], _ when: String) -> [String] {
        var out: [String] = []
        func ids(_ x: Any?) -> [String] { x as? [String] ?? [] }
        func note(_ k: String, _ got: Any, _ want: Any) { out.append("\(when): \(k) is \(got), expected \(want)") }
        for (k, want) in expect {
            switch k {
            case "next":
                let got = m.next?.id
                if got != (want as? String) { note(k, got ?? "null", want) }
            case "open":
                let got = m.open.map(\.id)
                if got != ids(want) { note(k, got, want) }
            case "done", "lost", "passed", "finished":
                let got: Set<String> = switch k {
                case "done": m.journal.done
                case "lost": m.journal.lost
                case "passed": m.journal.passed
                default: Set(m.finished.map(\.id))
                }
                if got != Set(ids(want)) { note(k, got.sorted(), want) }
            case "progress":
                let w = (want as? NSNumber)?.doubleValue ?? -1
                if abs(m.progress - w) >= 0.001 { note(k, m.progress, want) }
            case "offRoute":
                if (m.offRoute != nil) != (want as? Bool) { note(k, m.offRoute ?? "nil", want) }
            case "route":
                if m.route.rawValue != (want as? String) { note(k, m.route.rawValue, want) }
            case "path":
                if m.journal.path != (want as? String) { note(k, m.journal.path ?? "null", want) }
            case "facts":
                let w = want as? [String: Bool] ?? [:]
                if m.journal.facts != w { note(k, m.journal.facts, w) }
            case "forks":
                let w = want as? [String: [String: Any]] ?? [:]
                let same = Set(w.keys) == Set(m.journal.forks.keys) && w.allSatisfy { id, f in
                    m.journal.forks[id] == Journal.Fork(branch: f["branch"] as? String, locked: f["locked"] as? Bool ?? false)
                }
                if !same { note(k, m.journal.forks, w) }
            case "ended":
                if m.ended != (want as? Bool) { note(k, m.ended, want) }
            case "reached":
                let got = Completion.reached(m.journal, book: m.book)
                if got != (want as? Bool) { note(k, got, want) }
            case "endProved":
                let got = m.book.end.map { Completion.proved($0.when, by: m.journal) } ?? false
                if got != (want as? Bool) { note(k, got, want) }
            default:
                out.append("\(when): unknown expectation \(k)")
            }
        }
        return out
    }
}
#endif
