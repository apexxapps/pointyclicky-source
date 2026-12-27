// Android: services/ReviewAsk.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import StoreKit
import UIKit

/// The review ask, the house pattern from our other apps (16 Nov 2026):
/// OUR sheet first, five stars; 4–5 hand over to Apple's review prompt, 1–3
/// open a note that comes to the studio (the server pushes it to his phone), with
/// the App Store still a tap away for anyone who wants to say it there.
///
/// Asked only after a game has just moved forward, back on the shelf, never in
/// a game:
///   tenure ≥ 3 days AND ≥ 5 sessions AND a session that gained ≥ 3% in a game
///   in the last day AND not asked this version AND ≥ 120 days since the last
///   ask AND fewer than 3 asks ever AND never after a low score.
/// Setup's "Rate PointyClicky" opens the same sheet at any time without
/// counting as an ask; there 4–5 go to the App Store's write-a-review page,
/// which always opens (Apple's prompt may decide not to appear). A 1–3 from
/// either ends the automatic ask for good (17 Nov 2026: they've told us).
@MainActor @Observable
final class ReviewAsk {
    static let shared = ReviewAsk()

    /// Why the sheet is up: the automatic ask, Setup's Rate row, or Setup's
    /// "Something wrong? Tell us" (straight to the note, no stars, the log a tick away).
    enum Mode { case ask, rate, tell }
    /// The sheet on screen (RootView draws it over everything on the shelf).
    var mode: Mode?
    /// "Something wrong?" opened from a game's page: the game the report is about. Nil from Setup and elsewhere.
    var tellAbout: String?

    /// Opens "Something wrong?", about `game` if it was opened from one.
    func tell(about game: Game? = nil) { tellAbout = game?.id; mode = .tell }

    private let d = UserDefaults.standard
    private let kFirstSeen = "review.firstSeen", kSessions = "review.sessions", kLastSession = "review.lastSession"
    private let kValueAt = "review.valueAt", kAskedVersion = "review.askedVersion", kAskedAt = "review.askedAt"
    private let kAsks = "review.asks", kLow = "review.low", kEmail = "review.email"

    /// The address a reply goes to: optional, remembered for next time (20 Nov 2026).
    var email: String {
        get { access(keyPath: \.email); return d.string(forKey: kEmail) ?? "" }
        set { withMutation(keyPath: \.email) { d.set(newValue, forKey: kEmail) } }
    }

    /// `email` if it's an address, else nil. The rule is the server's, character for
    /// character (server/api/src/index.ts, feedback()): one rule on both sides of the wire,
    /// so the thanks never promises a reply to an address the server drops.
    var replyTo: String? {
        let e = email.trimmingCharacters(in: .whitespaces)
        return e.range(of: #"^[^@\s]{1,64}@[^@\s]{1,190}\.[^@\s]{2,}$"#, options: .regularExpression) != nil ? e : nil
    }

    private let minTenure: TimeInterval = 3 * 86_400
    private let minSessions = 5
    /// Back within half an hour is the same session: the app's one session (the noticeboard's too, Noticeboard.sessionGap).
    static let sessionGap: TimeInterval = 30 * 60
    private let valueFresh: TimeInterval = 86_400
    private let askGap: TimeInterval = 120 * 86_400
    private let maxAsks = 3
    static let minGain = 3                                  // percent of a game in one session
    private let restDelay: Duration = .seconds(2)           // the beat after landing on the shelf

    // MARK: Inputs

    /// The app came to the front.
    func noteSession() {
        let now = Date()
        if d.object(forKey: kFirstSeen) == nil { d.set(now, forKey: kFirstSeen) }
        if let last = d.object(forKey: kLastSession) as? Date, now.timeIntervalSince(last) < Self.sessionGap { return }
        d.set(now, forKey: kLastSession)
        d.set(d.integer(forKey: kSessions) + 1, forKey: kSessions)
    }

    /// A game was left: `from` and `to` are its percentages either side of the session.
    /// Real progress is the moment; the shelf, a beat later, is where it's asked.
    func played(from: Int, to: Int, shelfFree: @escaping () -> Bool) {
        guard to - from >= Self.minGain else { return }
        d.set(Date(), forKey: kValueAt)
        guard eligible else { return }
        Task {
            try? await Task.sleep(for: restDelay)
            guard eligible, mode == nil, shelfFree() else { return }
            d.set(AppLinks.version, forKey: kAskedVersion)
            d.set(Date(), forKey: kAskedAt)
            d.set(d.integer(forKey: kAsks) + 1, forKey: kAsks)
            mode = .ask
        }
    }

    private var eligible: Bool {
        let now = Date()
        guard d.string(forKey: kAskedVersion) != AppLinks.version, !d.bool(forKey: kLow), d.integer(forKey: kAsks) < maxAsks,
              let first = d.object(forKey: kFirstSeen) as? Date, now.timeIntervalSince(first) >= minTenure,
              d.integer(forKey: kSessions) >= minSessions,
              let value = d.object(forKey: kValueAt) as? Date, now.timeIntervalSince(value) < valueFresh else { return false }
        if let asked = d.object(forKey: kAskedAt) as? Date, now.timeIntervalSince(asked) < askGap { return false }
        return true
    }

    // MARK: Outcomes

    /// The stars were chosen. 4–5: Apple's prompt (the automatic ask) or the
    /// write-a-review page (Setup), and the sheet closes. 1–3: the automatic ask
    /// never comes back, and true: the sheet moves on to the note.
    func rated(_ stars: Int) -> Bool {
        guard stars >= 4 else { d.set(true, forKey: kLow); return true }
        let fromSetup = mode == .rate
        mode = nil
        if fromSetup { UIApplication.shared.open(AppLinks.writeReview); return false }
        guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
                .first(where: { $0.activationState == .foregroundActive }) else { return false }
        AppStore.requestReview(in: scene)
        return false
    }

    /// The note, with its stars (0 from "Something wrong?"), to the server, which
    /// pushes it to Simon. False if it didn't get there.
    func send(stars: Int, note: String) async -> Bool {
        var body: [String: Any] = ["install": Usage.install, "stars": stars, "note": note, "version": AppLinks.versionSaid]
        if let replyTo { body["email"] = replyTo }
        return (try? await Server.post("v1/feedback", body, timeout: 15))?.1 == 204
    }
}
