// Android: hints/NudgeAI.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Observation
import DeviceCheck

/// NudgeAI: the hints (named 8 Nov 2026); unlimited with PointyClicky+ or, in
/// one game, that game's Hint Pass; three puzzles a game without (FreePuzzles,
/// from 1.5.0; docs/GAME-PASS.md). Through our server the
/// model writes each rung (Nudge, Hint, Just Tell Me) as an outside advisor, in the game's tone, from
/// the walkthrough step and the live game (where you are, what you carry, what
/// you've pointed at). It only ever sees the frontier, finished steps as
/// one-liners and nothing past the open steps, so it cannot spoil ahead.
/// There is no offline or plain version in the app: the plain walkthroughs
/// are the website's.
@MainActor @Observable
final class NudgeAI {
    /// The three rungs of the hint screen, all from an advisor, in the game's tone.
    enum Ask: Int, Equatable, CaseIterable {
        case nudge          // where to look, nothing named
        case hint           // the thing to look at, the action left to you
        case next           // Just Tell Me: exactly what to do, straight to the point
    }

    struct Reply { let text: String; let cost: Double }
    enum Failure: Error, LocalizedError {
        /// `reason` is the server's word for why (docs/HINTS.md, "When something
        /// fails"); `fellBack`: this phone couldn't prove itself and the
        /// subscription was sent instead.
        /// `freeSpent`: no PointyClicky+ or pass, and this game's free puzzles are used (the sheet shows the offer).
        /// `offRoute`: the player is on a route the walkthrough doesn't cover: nothing is asked (the sheet says so).
        case locked, freeSpent, http(Int, reason: String?, message: String, fellBack: Bool), refused, empty, offRoute
        var errorDescription: String? {
            switch self {
            case .locked: return "NudgeAI comes with PointyClicky+"
            case .freeSpent: return "This game's free puzzles are used"
            case .http(let code, let reason, let msg, _): return "API \(code) \(reason ?? "-"): \(msg)"
            case .refused: return "The hint engine wouldn't answer that one"
            case .empty: return "No answer came back"
            case .offRoute: return "Off the routes the walkthrough covers"
            }
        }
    }

    /// The language the game is played in: the answers come in it (docs/LANGUAGES.md).
    /// English says nothing to the server, which then answers as it always has.
    let language: GameLanguage
    init(language: GameLanguage = .english) { self.language = language }

    private(set) var busy = false
    /// Running spend this device, in dollars, so the price is never a guess.
    private(set) var spent: Double = UserDefaults.standard.double(forKey: "hintSpend")

    // MARK: Asking

    func ask(_ what: Ask, matcher: HintMatcher) async throws -> Reply {
        // Off the routes the walkthrough covers: nothing to ask about, and no free puzzle spent.
        if matcher.offRoute != nil { throw Failure.offRoute }
        // Without PointyClicky+ or the game's pass, the game's free puzzles; once they're
        // used the hint screen shows the offer instead. This is the backstop.
        let game = matcher.book.game
        if !Plus.shared.unlimited(in: game), let step = matcher.next, FreePuzzles.shared.spent(game, step.id) { throw Failure.freeSpent }
        busy = true; defer { busy = false }
        let reply = try await viaServer(what, matcher: matcher)
        spent += reply.cost
        UserDefaults.standard.set(spent, forKey: "hintSpend")
        return reply
    }

    /// The real path: the Worker in server/api.
    private func viaServer(_ what: Ask, matcher: HintMatcher) async throws -> Reply {
        var body: [String: Any] = [
            "game": matcher.book.game,
            "voice": matcher.book.voice,
            "mode": what == .next ? "guide" : "hint",
            "context": Self.context(matcher, for: what),
            "hintsGiven": what == .nudge ? 0 : 1,
            // The route (1.4.6): on, or undecided (NEXT decides a fork), so the server keeps to NEXT as written.
            "route": matcher.route.rawValue,
        ]
        // A game played in another language: the answer in it (the server knows the code, or answers in English).
        if language != .english { body["language"] = language.code }
        // Just Tell Me: the proven answer travels too, so the server can check the in-voice one keeps it.
        if what == .next, let step = matcher.next { body["answer"] = step.solution; body["objects"] = step.objects }
        // The free puzzles (`free: 2`, three a game for good: docs/GAME-PASS.md): which
        // puzzle this is, and this phone's name for its count (Ledger), so a reinstall
        // goes on where it was. All signed with the rest by App Attest.
        if let step = matcher.next {
            body["free"] = 2; body["step"] = step.id
            if let ledger = Ledger.id { body["ledger"] = ledger }
        }
        NSLog("nudgeai: asking %@ for %@, step %@", body["mode"] as? String ?? "-", matcher.book.game, matcher.next?.id ?? "-")
        let payload = try JSONSerialization.data(withJSONObject: body)
        // One quiet retry for what's usually gone a moment later: a dropped or
        // slow connection, a busy server, a key the server didn't know.
        var attempt = 0
        while true {
            attempt += 1
            do {
                return try await once(what, payload, game: matcher.book.game, step: matcher.next?.id)
            } catch let error where attempt == 1 && Self.worthRetrying(error) {
                NSLog("nudgeai: retrying after %@", "\(error)")
                try await Task.sleep(for: .milliseconds(Int.random(in: 800...1500)))
            }
        }
    }

    /// One request and its answer.
    private func once(_ what: Ask, _ payload: Data, game: String, step: String?) async throws -> Reply {
        let (data, code, response, fellBack) = try await send(payload, game: game)
        // The server refused our key: make a fresh one next time (this answer
        // may still have come, through the subscription).
        if response?.value(forHTTPHeaderField: "X-PC-Reattest") == "1" { await AppProof.shared.forget() }
        let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        guard code == 200 else {
            let msg = json["error"] as? String ?? "server \(code)"
            let reason = json["reason"] as? String
            NSLog("nudgeai: server %d %@ (%@)%@", code, msg, reason ?? "-", fellBack ? " after proof fell back" : "")
            if code == 401 { await AppProof.shared.forget() }
            if code == 402, reason == "game_spent" {
                FreePuzzles.shared.usedUp(game: game, of: (json["access"] as? [String: Any])?["of"] as? Int)
                throw Failure.freeSpent
            }
            throw code == 422 ? Failure.refused : Failure.http(code, reason: reason, message: msg, fellBack: fellBack)
        }
        guard let text = json["text"] as? String, !text.isEmpty else { throw Failure.empty }
        let cost = json["cost"] as? Double ?? 0
        // How the server let this one through (`access`): from the game's free puzzles, what's left there.
        if let access = json["access"] as? [String: Any], access["kind"] as? String == "free", let left = access["left"] as? Int, let step {
            FreePuzzles.shared.heard(game: game, left: left, of: access["of"] as? Int ?? FreePuzzles.shared.of, step: step)
        }
        #if DEBUG   // a hint's cost is the studio's to read, never in a player's device log
        NSLog("nudgeai: %@ via %@ (%@) cost=$%.5f total=$%.4f", "\(what)", json["via"] as? String ?? "server",
              json["model"] as? String ?? "?", cost, spent + cost)
        #endif
        return Reply(text: text, cost: cost)
    }

    /// Gone a moment later, usually: worth one more go before saying anything.
    /// Not the day's limits, a missing subscription or a refusal; and not when
    /// the server already tried its other models ("busy" after the ladder).
    nonisolated static func worthRetrying(_ error: Error) -> Bool {
        switch error {
        case let e as URLError:
            return [.timedOut, .networkConnectionLost, .cannotConnectToHost, .cannotFindHost,
                    .dnsLookupFailed, .badServerResponse, .secureConnectionFailed].contains(e.code)
        case Failure.http(let code, let reason, _, let fellBack):
            if code == 401 { return !fellBack }                // a key it didn't know: attest again
            if code == 429 { return reason == "rate" }         // a burst, not a daily limit
            if code >= 500 { return reason == nil || reason == "drift" || reason == "empty" }
            return false
        case Failure.empty: return true
        default: return false
        }
    }

    /// Dev: prove this install and send an empty request. "bad request" back means the proof passed.
    static func checkProof() async {
        let payload = Data("{}".utf8)
        do {
            var req = URLRequest(url: AppLinks.server.appendingPathComponent("v1/hint"))
            req.httpMethod = "POST"
            for (k, v) in try await AppProof.shared.headers(for: payload) { req.setValue(v, forHTTPHeaderField: k) }
            req.httpBody = payload
            let (data, response) = try await URLSession.shared.data(for: req)
            NSLog("appproof: check %d %@", (response as? HTTPURLResponse)?.statusCode ?? 0, String(data: data, encoding: .utf8) ?? "")
        } catch { NSLog("appproof: check failed %@", "\(error)") }
    }

    /// The request, proven by App Attest; or, when this phone can't prove
    /// itself, by the subscription alone (`X-PC-Proof: subscription; <why>`),
    /// so a paying player is never stopped by a key. Also says whether it fell back.
    /// The game's Hint Pass, when held, goes with it either way (X-PC-Pass).
    private func send(_ payload: Data, game: String) async throws -> (Data, Int, HTTPURLResponse?, Bool) {
        var req = URLRequest(url: AppLinks.server.appendingPathComponent("v1/hint"))
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        var fellBack: String?
        #if DEBUG
        // Dev: `-proof-fallback` skips App Attest and takes the subscription path.
        // The simulator keeps its dev token, which is what lets the server take
        // a transaction from Xcode's local test store (see `-plus-jws` in Plus).
        if DevArgs.has("-proof-fallback") {
            fellBack = "forced"
            if let token = ProcessInfo.processInfo.environment["PC_DEV_TOKEN"] { req.setValue(token, forHTTPHeaderField: "X-PC-Dev") }
        }
        #endif
        if fellBack == nil {
            do {
                for (k, v) in try await AppProof.shared.headers(for: payload) { req.setValue(v, forHTTPHeaderField: k) }
            } catch {
                fellBack = Self.word(for: error)
                NSLog("appproof: couldn't prove this phone (%@), sending the subscription instead", "\(error)")
            }
        }
        #if DEBUG
        // Dev: `-free-as <name>` has the server count this simulator's free puzzles
        // as a phone of that name (with the dev token; the simulator can't attest).
        if let name = DevArgs.value("-free-as") { req.setValue(name, forHTTPHeaderField: "X-PC-Test-Device") }
        #endif
        if Plus.shared.receipt == nil { await Plus.shared.refresh() }   // the store may not have answered yet
        var receipt = Plus.shared.receipt
        #if DEBUG
        if Plus.testingFree { receipt = nil }        // the server sees a phone without PointyClicky+
        #endif
        if let receipt { req.setValue(receipt, forHTTPHeaderField: "X-PC-Transaction") }
        if Plus.shared.holdsPass(game), let pass = Plus.shared.passes[game] { req.setValue(pass, forHTTPHeaderField: "X-PC-Pass") }
        if let fellBack { req.setValue("subscription; \(fellBack)", forHTTPHeaderField: "X-PC-Proof") }
        req.httpBody = payload
        // The server may hand a busy model's question down to the next one
        // (about 32 s at the very worst); usually it answers in a few seconds.
        req.timeoutInterval = 40
        let (data, response) = try await URLSession.shared.data(for: req)
        let http = response as? HTTPURLResponse
        return (data, http?.statusCode ?? 0, http, fellBack != nil)
    }

    /// A short word for why proof failed, for the server's counts (nothing that identifies anyone).
    nonisolated private static func word(for error: Error) -> String {
        switch error {
        case AppProof.Unproven.unsupported: return "unsupported"
        case AppProof.Unproven.resting: return "resting"
        case AppProof.Refused.attestation: return "attestation refused"
        case let e as DCError: return "dcerror \(e.code.rawValue)"
        case let e as URLError: return "network \(e.code.rawValue)"
        default: return "other"
        }
    }

    // MARK: Prompt

    /// What the model sees. A hint never carries a solution; Just Tell Me
    /// carries only the NEXT step's, so nothing beyond it can leak.
    static func context(_ m: HintMatcher, for ask: Ask) -> String {
        var s = "PROGRESS\n"
        s += "Chapter: \(m.currentChapter?.title ?? "?")\n"
        // The route so far: each fork the player has gone down, and a fork being decided now.
        for fork in m.book.forks {
            switch m.forkState(fork.id) {
            case .locked, .leaning:
                guard let b = m.branch(of: fork) else { continue }
                let can = m.forkState(fork.id) == .leaning ? " (can still change)" : ""
                s += fork.compat ? "Route: \(b.title)\(can)\n" : "Route: \(fork.title): \(b.title)\(can)\n"
            case .undecided where fork.decidedBy != nil && fork.decidedBy == m.next?.id:
                s += "Route: \(fork.title): being chosen now (the NEXT puzzle decides it; say nothing of what follows)\n"
            default: continue
            }
        }
        // Several heroes: who's being played, and below, who each puzzle is for. A step
        // for another hero means switching to them first (a Laverne player can't reach
        // Dwayne's room: that's Bernard's).
        if let who = m.playing { s += "Playing as: \(who) (each puzzle says who it's for; if that's someone else, the first move is switching to them)\n" }
        let done = m.finished
        s += done.isEmpty ? "Finished: nothing yet\n" : "Finished (from the game's state; some inferred from later progress): " + done.suffix(12).map(\.goal).joined(separator: "; ") + "\n"

        s += "\nOPEN PUZZLES (all the player can do right now)\n"
        let next = m.next
        for step in m.open.prefix(8) {
            let here = m.isHere(step) ? " [here]" : ""
            let mark = step.id == next?.id ? " [NEXT]" : ""
            s += "- \(step.goal)\(here)\(mark)\n"
            if let who = step.as, m.playing != nil { s += "  for: \(who)\n" }
            if !step.where.names.isEmpty { s += "  place: \(step.where.names.joined(separator: ", "))\n" }
            if !step.objects.isEmpty { s += "  things: \(step.objects.joined(separator: ", "))\n" }
            s += "  nudge: \(step.nudge)\n  hint: \(step.hint)\n"
            if ask == .next, step.id == next?.id { s += "  solution: \(step.solution)\n" }
            if let told = m.journal.told[step.id], !told.isEmpty {
                s += "  already told: " + told.suffix(3).joined(separator: " | ") + "\n"
            }
        }

        let j = m.journal
        // A copy in another language: the game's own words, with its accented letters put right.
        let own: (String) -> String = m.otherLanguage ? GameLanguage.readable : { $0 }
        s += "\nJOURNAL\n"
        if let next, m.isHere(next) {
            s += "Where: standing exactly where the NEXT puzzle happens. Do not send me anywhere.\n"
        } else if let next, let place = m.place(of: next) {
            s += "Where: at \(m.hereName ?? "somewhere else"), not where the NEXT puzzle is; that is at \(place).\n"
        }
        s += "Carrying: " + (j.inventory.isEmpty ? "nothing" : j.inventory.map(own).joined(separator: ", ")) + "\n"
        // The game's list for this room, less what it hides (actors marked ~,
        // objects with no place on screen). Some listed may still be out of sight.
        let things = m.state.objects.filter { !$0.name.isEmpty && !$0.name.hasPrefix("~") && !$0.rect.isNull && !$0.rect.isEmpty }
        if !things.isEmpty {
            s += "In this room (the game's list; not all may be in view): " + things.prefix(20).map { own($0.name) }.joined(separator: ", ") + "\n"
        }
        // The sentence line shows what the pointer was over, not what was done.
        let tried = j.tried.suffix(8).map { own($0.sentence) }
        if !tried.isEmpty { s += "Recently pointed at (not necessarily done): " + tried.joined(separator: "; ") + "\n" }
        if !j.lines.isEmpty { s += "Recently heard: " + j.lines.suffix(6).map(own).joined(separator: " / ") + "\n" }
        return s
    }
}
