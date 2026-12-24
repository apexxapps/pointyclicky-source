// Android: hints/HintSheet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The hint screen (redesigned 8 Nov 2026): the puzzle in front of you, by its
/// spoiler-free title, and three rungs underneath, numbered in order (1 · Nudge,
/// 2 · Hint, 3 · Just Tell Me, Simon 13 Nov 2026), each from an advisor
/// talking to the player, in the game's tone. The nudge is there the moment
/// it opens; each of the other two is a RevealRow that opens in place, and
/// only once the one before it is open. Wide, so the words have room.
/// Off the routes the walkthrough covers (v2 books, 23 Nov 2026) the rungs give
/// way to one panel that says so and links to the site's walkthrough
/// (`offRoute`). Nothing else on it.
///
/// Without PointyClicky+ or the game's Hint Pass (from 1.5.0, docs/GAME-PASS.md):
/// three puzzles in each game, for good, counted by the server. The nudge waits
/// for a tap on a puzzle not yet counted (opening shouldn't spend one), a small
/// line says how many are left in this game, and once the three are used the
/// same panel holds the offer: this game's pass, PointyClicky+, the free walkthrough.
/// A purchase there has its moment before the rungs (`yours`); with the game's pass held
/// the title bar's corner shows the gold ticket for good (`corner`).
///
/// The rungs are written live by NudgeAI (the model, through our server) from
/// the walkthrough step and what the game shows (where you are, what you
/// carry, what you've pointed at); Just Tell Me is checked against the proven
/// answer on the server. The hints ARE NudgeAI (8 Nov 2026): no plain
/// walkthrough text in the app, ever; if it can't answer, the rung says so and
/// offers to try again. The plain walkthrough is the website's.
struct HintSheet: View {
    @Environment(\.theme) private var theme
    @Environment(\.openURL) private var openURL

    let matcher: HintMatcher
    let nudgeAI: NudgeAI
    let game: Game
    /// Beside the game (an iPad on its side) instead of over it: NudgeAI's panel, its own close
    /// in the bar; the game runs on meanwhile, so a step the game moves past is said (`movedOn`).
    var beside = false
    /// A mode in the Adventure Deck's surface: the rungs and their words as they are, with no
    /// title bar, close or frame (PixelDialog's `chromeless`); the Hint button is the way out.
    var chromeless = false
    let close: () -> Void

    /// What each rung says, once fetched (nudge, hint, answer).
    @State private var said: [NudgeAI.Ask: String] = [:]
    /// What the newest rung asked here had behind it (SourceDots); nil for rungs kept from before.
    @State private var source: AnswerSource?
    @State private var loading: NudgeAI.Ask?
    @State private var failed: [NudgeAI.Ask: Trouble] = [:]   // why NudgeAI didn't answer, per rung
    /// The server gives no free puzzles at all (FREE_PER_GAME off): the offer straight away.
    @State private var plusOnly = false
    /// The player tapped "Unlock hints" in the bar: the offer, with free puzzles still left.
    @State private var asked = false
    /// What a purchase from the offer just bought, while its moment lasts (HintOffer.fanfare):
    /// the offer stays up, that card saying it's yours, then the rungs.
    @State private var yours: Plus.Buying?
    /// A purchase from the offer under way: the offer stays up until it ends (what's bought is
    /// held a moment before the purchase returns, which would swap the offer for the rungs).
    @State private var buying = false
    /// Beside the game: the game moved past the puzzle the words were about (it runs on with the
    /// panel open). Said, with a way to ask about where you are now, instead of the words vanishing.
    @State private var movedOn = false

    /// The next puzzle, and whether it can be shown (HintMatcher.ready): what the rungs follow.
    private struct Sight: Equatable { let next: String?, ready: Bool }

    private var free: FreePuzzles { FreePuzzles.shared }
    private var gameID: String { matcher.book.game }
    /// Unlimited here: PointyClicky+, or this game's Hint Pass.
    private var paid: Bool { Plus.shared.unlimited(in: gameID) }

    /// The offer instead of the rungs: nothing bought, and either this game's
    /// free puzzles are used (and this isn't one of them) or the server gives none.
    private var offer: Bool {
        if yours != nil || buying { return true }
        guard !paid, matcher.offRoute == nil else { return false }
        if plusOnly || asked { return true }
        guard let step = matcher.next else { return false }
        return free.spent(gameID, step.id)
    }

    var body: some View {
        Group {
            // Beside the game the panel's box does the moving (SidePanelBox); over a phone's game, the sheet fades.
            if beside { dialog } else { Overlay { dialog }.transition(.opacity) }
        }
        .sensoryFeedback(.impact(flexibility: .soft), trigger: said.count) { old, new in new > old }
        .sensoryFeedback(.success, trigger: yours) { _, new in new != nil }
        .onChange(of: Sight(next: matcher.next?.id, ready: matcher.ready != nil)) { was, now in
            // The same puzzle, now in sight (the fresh reading is in, or control is back): its nudge.
            if was.next == now.next { if now.ready, said.isEmpty, failed.isEmpty { open() }; return }
            // Beside the running game, words already given (or on their way) stay until the player asks again.
            if beside, !offer, loading != nil || !said.isEmpty || !failed.isEmpty { movedOn = true; return }
            said = [:]; failed = [:]; open()
        }
        .onChange(of: offer) { was, now in if was && !now { open() } }   // the pass bought, or subscribed
        .onAppear(perform: open)
    }

    /// The sheet (over the game) or the panel (beside it): the same dialog.
    private var dialog: some View {
        PixelDialog(title: "Need a hand?", width: beside ? .infinity : Space.wideDialog, kind: .sheet, note: corner.note, mark: corner.ticket ? AnyView(GoldTicket()) : nil, source: said.isEmpty ? nil : source,
                    action: !paid && !offer && matcher.offRoute == nil ? (label: PassWords.unlock, run: { Sfx.play(.tap); asked = true }) : nil,
                    // The ✕ in the bar is the way out, over the game and beside it (tapping outside, or the bulb,
                    // also closes; from an offer that was asked for, it goes back to the rungs).
                    footer: AnyView(PixelHStack(alignment: .center) {
                        // With the offer up: Terms, Privacy and Restore purchases, in view before any purchase.
                        if offer { HintOfferLinks(game: game, unlocked: bought, stacked: beside) } else { NudgeAILabel() }
                        Spacer()
                    }),
                    close: { if asked { asked = false; open() } else { close() } }, nudge: beside,
                    fills: beside && !chromeless, chromeless: chromeless) {
            content
                .frame(maxWidth: .infinity, alignment: .leading)
                // Room under the last rung, so its bevel never meets the bottom of the scrolling content
                // (the offer ends in a line of words and needs none: it fits the small iPhone without scrolling).
                .pad(.bottom, offer ? 0 : Space.row)
        }
        // The offer and the rungs are different pages of the one dialog: each starts at its top
        // (the offer is scrolled to reach PointyClicky+; the rungs after it came up with their title cut off).
        .id(offer)
    }

    /// Beside the game, the game moved past the puzzle the panel was answering: said gently, with
    /// the way to ask again about where you are now.
    private var movedOnNote: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelText(HintWords.movedOn, face: .small, color: theme.amber)
            words(HintWords.movedOnLine)
            PixelButton(HintWords.askAgain, icon: "bulb", style: .primary, fullWidth: true) {
                movedOn = false; said = [:]; failed = [:]; open()
            }
        }
    }


    // MARK: The rungs

    @ViewBuilder private var content: some View {
        if offer {
            locked
        } else if movedOn {
            movedOnNote
        } else if let step = matcher.ready {
            puzzle(step)
        } else if matcher.looking {
            thinking
        } else if matcher.watching {
            words("Nothing to solve yet. Hints come back when you're in control.")
        } else if matcher.state.room < 0 {
            words("Hints wake up once the game is running.")
        } else if matcher.offRoute != nil {
            offRoute
        } else {
            words("Nothing open right now. Try another screen, or just explore.")
        }
    }

    /// While a reading or NudgeAI's words are on their way.
    private var thinking: some View {
        PixelHStack(spacing: Space.gap) {
            PixelText(HintWords.thinking, color: theme.muted)
            BlinkCursor()
        }
    }

    /// The puzzle in front of you: where it is if not here, its title, its three rungs.
    private func puzzle(_ step: HintBook.Step) -> some View {
        // Beside the game (an iPad) the puzzle and its three rungs a little further apart.
        PixelVStack(alignment: .leading, spacing: beside ? Space.panel : Space.header) {
            // Nothing left to solve in this room: say so before the puzzle elsewhere,
            // so an earlier puzzle never looks like a mistake (11 Nov 2026).
            if !matcher.isHere(step) {
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelText("NOTHING TO SOLVE HERE YET", face: .small, color: theme.amber)
                    PixelText(matcher.place(of: step).map { "Your next puzzle: \($0)." } ?? "Your next puzzle is somewhere else.",
                              color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            // Which puzzle, by its spoiler-free title: proof it knows where you are.
            // In the Adventure Deck there's no title bar for the source dots: they stand at the title's end.
            if let title = step.title {
                PixelHStack(alignment: .top, spacing: Space.gap) {
                    PixelText(title.uppercased(), face: .display, color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                    if chromeless, !said.isEmpty, let source {
                        PixelSpacer()
                        SourceDots(source: source, color: theme.cream)
                    }
                }
            }
            // Three numbered steps, in order; the next closed one is the button
            // (13 Nov 2026). Free: a puzzle not yet counted waits for a
            // tap on the nudge, so opening never spends one.
            rung(.nudge, "Nudge", closed: "Give me a nudge", step)
            rung(.hint, "Hint", closed: "A little more help", spoken: "Show the hint", step)
            rung(.next, "Just tell me", closed: "The answer, straight", spoken: "Show the answer", step)
        }
    }

    /// One rung: "2 · HINT" and its words once opened (or Thinking, or why
    /// not). Closed, the whole row is the button, saying what it gives in one
    /// line; only the next rung can be opened.
    @ViewBuilder
    private func rung(_ ask: NudgeAI.Ask, _ name: String, closed: String, spoken: String? = nil, _ step: HintBook.Step) -> some View {
        let label = "\(ask.rawValue + 1) · \(name.uppercased())"
        if said[ask] == nil, loading != ask, failed[ask] == nil {
            RevealRow(label: label, caption: closed, reachable: reachable(ask)) { fetch(ask, step) }
                .accessibilityLabel(spoken ?? closed)
                .accessibilityHint("\(name). \(closed)")
        } else {
            opened(ask, label, step)
        }
    }

    /// The next rung to open: every one before it has said its piece, and nothing is on its way.
    private func reachable(_ ask: NudgeAI.Ask) -> Bool {
        loading == nil && NudgeAI.Ask.allCases.filter { $0.rawValue < ask.rawValue }.allSatisfy { said[$0] != nil }
    }

    /// An opened rung: its label, then its words, Thinking, or why not and Try again.
    private func opened(_ ask: NudgeAI.Ask, _ label: String, _ step: HintBook.Step) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            PixelText(label, face: .small, color: theme.amber)
            if let text = said[ask] {
                words(text)
            } else if loading == ask {
                thinking
            } else if let why = failed[ask] {
                PixelText(why.text, face: .small, color: theme.red).fixedSize(horizontal: false, vertical: true)
                // Side by side; one under the other where they don't fit (the panel beside the game).
                ViewThatFits(in: .horizontal) {
                    PixelHStack(spacing: Space.row) { retry(ask, step, restore: why.restore) }
                    PixelVStack(alignment: .leading, spacing: Space.row) { retry(ask, step, restore: why.restore) }
                }
            }
        }
    }

    /// Try again, and Restore purchases when that could be why.
    @ViewBuilder private func retry(_ ask: NudgeAI.Ask, _ step: HintBook.Step, restore: Bool) -> some View {
        PixelButton("Try again", icon: "clock", style: .secondary) { fetch(ask, step) }
        if restore {
            PixelButton(PassWords.restore, style: .secondary) {
                Task { await Plus.shared.restore(); fetch(ask, step) }
            }
        }
    }

    private func words(_ text: String) -> some View {
        PixelText(text, color: theme.cream).fixedSize(horizontal: false, vertical: true)
    }

    /// The title bar's corner, one rule (1.5.1): PointyClicky+ says nothing there, as ever; this
    /// game's Hint Pass, the gold ticket and its name, for good (it comes as the pass is bought, in
    /// its moment, and goes if it's refunded); neither, the free puzzles (`freeNote`).
    private var corner: (note: String?, ticket: Bool) {
        if !Plus.shared.entitled && Plus.shared.holdsPass(gameID) { return (PassWords.name, true) }
        return (freeNote, false)
    }

    /// Nothing bought: how many free puzzles are left in this game, in the title
    /// bar so it stays in view however much the rungs say (11 Nov 2026).
    /// With the offer up the same place says it in a sentence (the game's three used,
    /// or what's left when the offer was asked for), so the panel keeps its room for
    /// the two ways (a server that gives no free puzzles: nothing to say of them).
    private var freeNote: String? {
        guard !paid else { return nil }
        guard offer else { return PassWords.left(free.left(in: gameID)) }
        return plusOnly ? nil : spent ? PassWords.used(free.of) : PassWords.stillLeft(free.left(in: gameID))
    }

    /// With the offer up: out of free puzzles (not just asking, with some left).
    private var spent: Bool { !plusOnly && !(asked && !(matcher.next.map { free.spent(gameID, $0.id) } ?? false)) }

    /// Nothing bought, once this game's free puzzles are used (or "Unlock hints"
    /// was tapped with some left): the one offer. A headline, the two ways side by
    /// side (`HintOffer`), and the free walkthrough on the site, as ever. Where the
    /// free puzzles stand is the title bar's line (`freeNote`).
    private var locked: some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            // The headline; or, in its place, a purchase that failed or is waiting (the two ways keep their words).
            if let trouble = HintOffer.trouble(game) {
                PixelText(trouble.words, color: trouble.waiting ? theme.amber : theme.red).fixedSize(horizontal: false, vertical: true)
            } else {
                PixelText(PassWords.headline, face: .display, color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
            }
            HintOffer(game: game, previewPrice: previewPrice, yours: yours, get: get, stacked: beside)
            Button { openURL(AppLinks.page("walkthroughs/\(game.id)")) } label: {
                PixelHStack(spacing: Space.row) {
                    PixelText(PassWords.walkthrough, face: .small, color: theme.cyan)
                    PixelIcon("external", color: theme.dim)
                }
            }
            .buttonStyle(.plain)
        }
    }

    /// The pass bought, PointyClicky+ subscribed to, or either restored: back to the rungs.
    private func bought() { said = [:]; plusOnly = false; asked = false; open() }

    /// Buy PointyClicky+ or this game's pass from the offer (Plus's one purchase routine); gone
    /// through, its moment.
    private func get(_ what: Plus.Buying) {
        buying = true
        Task {
            let how: Plus.Bought = switch what {
            case .plus: await Plus.shared.buy()
            case .pass(let id): await Plus.shared.buyPass(id)
            }
            AppLog.note("plus: %@ -> %@", "\(what)", "\(how)")
            buying = false
            if how == .yes { celebrate(what) }
        }
    }

    /// Bought from the offer: its moment first (the card says it's yours, with the success blip
    /// READY TO PLAY! has and a tap), then straight on to the hint that was asked for.
    private func celebrate(_ what: Plus.Buying) {
        yours = what
        Sfx.play(.download)
        Task {
            try? await Task.sleep(for: HintOffer.fanfare)
            yours = nil
            bought()
        }
    }

    /// Dev: `-plus-preview £2.99` shows PointyClicky+'s price here too when no store answers (as Setup's card does).
    private var previewPrice: String? {
        #if DEBUG
        return Plus.previewPrice
        #else
        return nil
        #endif
    }

    /// Off the routes the walkthrough covers (HintMatcher.offRoute: a fork went a
    /// way we don't cover, or the way on needs something no longer possible).
    /// Said plainly: NudgeAI isn't asked (it would only guess), no free puzzle is
    /// spent, and the site's walkthrough is a tap away.
    private var offRoute: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelText("OFF OUR WALKTHROUGH'S ROUTE", face: .small, color: theme.amber)
            PixelText("YOU'VE FOUND ANOTHER WAY", face: .display, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
            words("Your game has gone a way our walkthrough doesn't follow. That means NudgeAI can't tell which puzzle comes next, and it won't guess. This doesn't use a free puzzle.")
            Button { openURL(AppLinks.page("walkthroughs/\(game.id)")) } label: {
                PixelHStack(spacing: Space.row) {
                    PixelText("The full walkthrough on pointyclicky.app", face: .small, color: theme.cyan)
                    PixelIcon("external", color: theme.dim)
                }
            }
            .buttonStyle(.plain)
        }
    }

    // MARK: Fetching

    /// Opening is the gesture: what NudgeAI already said about this puzzle comes
    /// back, and the nudge is fetched if it hasn't been.
    private func open() {
        guard !offer, let step = matcher.ready else { return }
        let kept = matcher.rungs(for: step)
        for ask in NudgeAI.Ask.allCases { if let text = kept[ask] { said[ask] = text } }
        // Free: only a puzzle already counted in this game is asked straight away.
        // (Dev: `-hints-two` / `-hints-all` ask anyway, for screenshots.)
        let paidFor = paid || free.isCounted(gameID, step.id) || DevArgs.has("-hints-two") || DevArgs.has("-hints-all")
        if said[.nudge] == nil && paidFor { fetch(.nudge, step) }
    }

    private func fetch(_ ask: NudgeAI.Ask, _ step: HintBook.Step) {
        guard loading == nil else { return }
        loading = ask; failed[ask] = nil
        Task {
            defer { loading = nil }
            do {
                let reply = try await nudgeAI.ask(ask, matcher: matcher), text = reply.text
                // The player moved on while we waited: this answer is for a puzzle that's gone.
                guard matcher.next?.id == step.id else { return }
                said[ask] = text
                source = reply.source
                matcher.record(text, for: step, rung: ask)
                // Dev: `-hints-all` fills every rung in turn, `-hints-two` the nudge and hint (screenshots).
                let fill = DevArgs.has("-hints-all") ? 3 : DevArgs.has("-hints-two") ? 2 : 1
                // The next one starts once this one has let go of `loading` (the defer), so its
                // Thinking stays up and its row can't be tapped meanwhile.
                if ask.rawValue + 1 < fill, let after = NudgeAI.Ask(rawValue: ask.rawValue + 1), said[after] == nil {
                    Task { fetch(after, step) }
                }
            } catch NudgeAI.Failure.freeSpent {
                // This game's free puzzles are used: FreePuzzles knows, and the panel turns to the offer.
                // Unless the phone holds PointyClicky+ or the game's pass and the server didn't take it:
                // no offer shows then (it's bought), so the rung says so, with Restore.
                if paid {
                    failed[ask] = Trouble(text: Plus.shared.holdsPass(gameID) ? PassWords.passUnconfirmed
                                          : PassWords.plusUnconfirmed, restore: true)
                }
            } catch NudgeAI.Failure.http(402, "subscription", _, false) where !paid {
                plusOnly = true                           // a server that gives no free puzzles: the offer
            } catch {
                failed[ask] = Self.explain(error)
            }
        }
    }

    /// What went wrong, in a line, and whether Restore purchases could fix it.
    struct Trouble {
        let text: String
        var restore = false
        /// The server's "empty" and the app's own empty answer say the same.
        static let noAnswer = "No answer came back. Try again."
    }

    /// Why NudgeAI didn't answer, one cause per line (11 Nov 2026). By now it
    /// has already tried once more by itself (NudgeAI.worthRetrying). The
    /// catch-all is only for what we've never seen, and that gets logged.
    static func explain(_ error: Error) -> Trouble {
        switch error {
        case let e as URLError:
            switch e.code {
            case .notConnectedToInternet, .dataNotAllowed, .internationalRoamingOff:
                return Trouble(text: "No connection. NudgeAI needs the internet.")
            case .timedOut: return Trouble(text: "NudgeAI took too long. Try again in a moment.")
            case .networkConnectionLost: return Trouble(text: "The connection dropped. Try again.")
            default: return Trouble(text: "Couldn't reach NudgeAI. Check your connection and try again.")
            }
        case NudgeAI.Failure.http(let code, let reason, let msg, let fellBack):
            switch (code, reason) {
            case (402, _) where fellBack:
                return Trouble(text: "This iPhone couldn't vouch for the app, and your PointyClicky+ couldn't be confirmed either. \(PassWords.tryRestore)", restore: true)
            case (402, _): return Trouble(text: PassWords.plusUnconfirmed, restore: true)
            case (401, _) where fellBack && Plus.shared.locked:
                return Trouble(text: "This iPhone couldn't vouch for the app, so its free puzzles can't be counted just now. Try again later, or PointyClicky+ works without it.", restore: true)
            case (401, _) where fellBack:
                return Trouble(text: "This iPhone couldn't vouch for the app, and no PointyClicky+ came with the question. \(PassWords.tryRestore)", restore: true)
            case (401, _): return Trouble(text: "NudgeAI couldn't check this copy of the app. Try again in a moment.")
            case (429, "device_cap"): return Trouble(text: "That's plenty of hints for one day. More tomorrow!")
            case (429, "spend_cap"): return Trouble(text: "NudgeAI has done all its thinking for today. It's back tomorrow.")
            case (429, "rate"): return Trouble(text: "Slow down a moment, then try again.")
            case (429, _), (_, "busy"): return Trouble(text: "NudgeAI is busy. Try again in a moment.")
            case (_, "drift"): return Trouble(text: "NudgeAI couldn't be sure of the answer. Try again.")
            case (_, "empty"): return Trouble(text: Trouble.noAnswer)
            case (_, let r?) where r.hasPrefix("upstream"): return Trouble(text: "NudgeAI couldn't think just now. Try again in a moment.")
            case (500...599, nil): return Trouble(text: "NudgeAI's server is down for a moment. Try again shortly.")
            case (400, _): AppLog.note("nudgeai: unexplained %@", "\(error)"); return Trouble(text: "NudgeAI didn't understand the question. Try again, or update the app.")
            case (_, nil) where msg.first?.isLetter == true && !msg.hasPrefix("server "):
                return Trouble(text: msg.prefix(1).uppercased() + msg.dropFirst() + ".")   // an older server's own words
            default: break
            }
        case NudgeAI.Failure.refused: return Trouble(text: "NudgeAI wouldn't answer that one.")
        case NudgeAI.Failure.empty: return Trouble(text: Trouble.noAnswer)
        default: break
        }
        AppLog.note("nudgeai: unexplained failure %@", "\(error)")
        return Trouble(text: "NudgeAI is having a moment.")
    }
}

/// Says the hints are written live by NudgeAI, not looked up.
struct NudgeAILabel: View {
    @Environment(\.theme) private var theme
    var body: some View {
        PixelHStack(spacing: Space.gap) {
            PixelIcon("bulb", color: theme.cyan)
            PixelText("Powered by NudgeAI", face: .small, color: theme.cyan)
        }
        .accessibilityElement(children: .combine)
    }
}

/// The hint panel's own words beside a running game (an iPad on its side).
enum HintWords {
    static let movedOn = "YOU'VE MOVED ON"
    static let movedOnLine = "The game has gone past the puzzle these hints were for."
    static let askAgain = "Ask about where I am"
    /// While NudgeAI writes (a rung, the recap).
    static let thinking = "Thinking"
}
