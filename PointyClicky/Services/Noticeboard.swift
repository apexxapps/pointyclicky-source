// Android: services/Noticeboard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import StoreKit
import UIKit

// MARK: - THE NOTICEBOARD (docs/NOTICES.md, the law; 26 Dec 2026)
//
// A word from the studio on Home, and "Update ready" once a store has a newer version than this
// phone. ONE public JSON, GET /v1/board, the same for every phone: the look carries no identity,
// and nothing reports back that a notice was seen, tapped or answered. Who a notice is for (`to`)
// is decided here, on the phone, from what the phone already knows. Never a system notification.
// Every button is the board's: its words and what it does (`do`, with its parameters). Anything this
// build can't do (an action, a section, a game it doesn't know, a newer `requires`) means the notice
// isn't shown on this build.

/// Words the board gives: one string, or one per language (`{"en": …, "de": …}`). The phone's
/// own language, else English, else the first there is.
struct BoardText: Decodable, Equatable {
    let byLanguage: [String: String]
    init(_ english: String) { byLanguage = ["en": english] }
    init(from d: Decoder) throws {
        let c = try d.singleValueContainer()
        if let s = try? c.decode(String.self) { byLanguage = ["en": s] } else { byLanguage = try c.decode([String: String].self) }
    }
    var said: String {
        byLanguage[Noticeboard.language] ?? byLanguage["en"] ?? byLanguage.sorted { $0.key < $1.key }.first?.value ?? ""
    }
}

/// One string or a list of them, as the board may write either (`"platform": "ios"` or `["ios"]`).
private struct OneOrMany: Decodable, Equatable {
    let values: [String]
    init(from d: Decoder) throws {
        let c = try d.singleValueContainer()
        if let s = try? c.decode(String.self) { values = [s] } else { values = try c.decode([String].self) }
    }
}

/// A button: the board's words, what it does, and the least version that can do it (`requires`).
struct BoardButton: Decodable, Equatable {
    let label: BoardText
    let action: BoardAction
    var requires: String?

    init(label: BoardText, action: BoardAction) { self.label = label; self.action = action }

    private enum Keys: String, CodingKey { case label, `do`, id, section, url, days, requires, title, text, cover, buttons }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Keys.self)
        label = try c.decode(BoardText.self, forKey: .label)
        requires = try c.decodeIfPresent(String.self, forKey: .requires)
        let id = try? c.decodeIfPresent(String.self, forKey: .id)
        let kind = try c.decode(String.self, forKey: .do)
        switch kind {
        case "close": action = .close
        case "snooze": action = (try? c.decode(Double.self, forKey: .days)).map { $0 > 0 ? .snooze(days: $0) : .unknown(kind) } ?? .unknown(kind)
        case "update": action = .update
        case "add": action = .add
        case "review": action = .review
        case "tell": action = .tell
        case "whatsnew": action = .whatsNew
        case "game": action = id.map { .game($0) } ?? .unknown(kind)
        case "play": action = id.map { .play($0) } ?? .unknown(kind)
        case "walkthrough": action = id.map { .walkthrough($0) } ?? .unknown(kind)
        case "gog": action = id.map { .gog($0) } ?? .unknown(kind)
        case "setup":
            // No section is Setup at its top; a section this build doesn't know is no notice.
            if let s = try? c.decodeIfPresent(String.self, forKey: .section) {
                action = SettingsView.Focus(board: s).map { .setup($0) } ?? .unknown("setup:\(s)")
            } else { action = .setup(nil) }
        case "url":
            let u = (try? c.decodeIfPresent(String.self, forKey: .url)).flatMap { $0 }.flatMap(URL.init(string:))
            action = u.flatMap { ["https", "http"].contains($0.scheme ?? "") ? .url($0) : nil } ?? .unknown(kind)
        case "more":
            let texts: [BoardText]
            if let many = try? c.decode([BoardText].self, forKey: .text) { texts = many }
            else { texts = (try? c.decode(BoardText.self, forKey: .text)).map { [$0] } ?? [] }
            let sheet = BoardSheet(title: try? c.decodeIfPresent(BoardText.self, forKey: .title), text: texts,
                                   cover: try? c.decodeIfPresent(String.self, forKey: .cover),
                                   buttons: (try? c.decodeIfPresent([BoardButton].self, forKey: .buttons)) ?? nil)
            action = sheet.buttons == nil ? .unknown(kind) : .more(sheet)
        default: action = .unknown(kind)
        }
    }
}

/// What a button does (docs/NOTICES.md, "Actions"). Every one answers the notice but `snooze`
/// (hidden for `days`, then back) and `more` (its sheet's own buttons answer it).
indirect enum BoardAction: Equatable {
    case close, snooze(days: Double), update, add, review, tell, whatsNew
    case game(String), play(String), walkthrough(String), gog(String)
    case setup(SettingsView.Focus?)
    case url(URL)
    case more(BoardSheet)
    /// A `do` this build doesn't know, or one missing what it needs.
    case unknown(String)

    var answers: Bool {
        switch self { case .snooze, .more: false; default: true }
    }
}

/// A `more` sheet: its title, a few short paragraphs, a game's cover, its own one or two buttons
/// (never another `more`: one level only).
struct BoardSheet: Equatable {
    var title: BoardText?
    var text: [BoardText]
    var cover: String?
    var buttons: [BoardButton]?
}

/// Who a notice is for (`to`), every rule asked of the phone itself; left out, everyone. A rule
/// this build doesn't know means the notice isn't for this build.
struct BoardTarget: Decodable, Equatable {
    fileprivate var platform: OneOrMany?
    fileprivate var device: OneOrMany?
    fileprivate var versions: OneOrMany?
    fileprivate var has: OneOrMany?
    fileprivate var hasnt: OneOrMany?
    fileprivate var played: OneOrMany?
    /// `played` as a number: anything played in the last N days.
    fileprivate var playedDays: Double?
    fileprivate var finished: OneOrMany?
    fileprivate var plus: Bool?
    fileprivate var pass: String?
    fileprivate var gog: Bool?
    fileprivate var language: OneOrMany?
    fileprivate var region: OneOrMany?
    /// Installed within this many days.
    fileprivate var newer: Double?
    fileprivate var unknown: [String] = []

    private struct Key: CodingKey {
        var stringValue: String; var intValue: Int? { nil }
        init(stringValue: String) { self.stringValue = stringValue }
        init?(intValue: Int) { nil }
    }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Key.self)
        for key in c.allKeys {
            func many() throws -> OneOrMany { try c.decode(OneOrMany.self, forKey: key) }
            switch key.stringValue {
            case "platform": platform = try many()
            case "device": device = try many()
            case "versions": versions = try many()
            case "has": has = try many()
            case "hasnt": hasnt = try many()
            case "played": if let n = try? c.decode(Double.self, forKey: key) { playedDays = n } else { played = try many() }
            case "finished": finished = try many()
            case "plus": plus = try c.decode(Bool.self, forKey: key)
            case "pass": pass = try c.decode(String.self, forKey: key)
            case "gog": gog = try c.decode(Bool.self, forKey: key)
            case "language": language = try many()
            case "region": region = try many()
            case "newer": newer = try c.decode(Double.self, forKey: key)
            default: unknown.append(key.stringValue)
            }
        }
    }
}

/// The studio's notice: the next number up each time, its words, a game's cover if it has one,
/// one or two buttons, who it's for, and when it goes (`until`, which the board must carry).
struct Notice: Decodable, Equatable {
    let id: Int
    let text: BoardText
    var cover: String?
    let buttons: [BoardButton]
    /// The ✕ (on unless the board says false): it answers the notice, as `close` does.
    var closable: Bool?
    var to: BoardTarget?
    let until: Date
}

/// The newest version each store has live (set by /gold live), its What's New in two or three
/// lines, and the update card's buttons: Not now and Update unless the board says otherwise.
struct BoardLatest: Decodable, Equatable {
    var ios: String?
    var android: String?
    var notes: [BoardText]?
    var buttons: [BoardButton]?
    /// The update card has no ✕ unless the board gives it one (its Not now is the way to put it aside).
    var closable: Bool?
}

/// `{"latest": {…}, "notice": {…}}`; either may be left out, `{}` is the clear board. A part this
/// build can't read is left out on its own.
struct Board: Decodable, Equatable {
    var latest: BoardLatest?
    var notice: Notice?
    private enum Keys: String, CodingKey { case latest, notice }
    init(latest: BoardLatest? = nil, notice: Notice? = nil) { self.latest = latest; self.notice = notice }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: Keys.self)
        latest = try? c.decodeIfPresent(BoardLatest.self, forKey: .latest)
        notice = try? c.decodeIfPresent(Notice.self, forKey: .notice)
    }
    static func read(_ data: Data) -> Board? {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { d in
            let s = try d.singleValueContainer().decode(String.self)
            if let date = ISO8601DateFormatter().date(from: s) { return date }
            // A bare day ("2027-01-15") is the start of that day, UTC.
            let day = ISO8601DateFormatter(); day.formatOptions = [.withFullDate]
            if let date = day.date(from: s) { return date }
            throw DecodingError.dataCorrupted(.init(codingPath: d.codingPath, debugDescription: "not a date: \(s)"))
        }
        return try? decoder.decode(Board.self, from: data)
    }
}

/// The one card Home shows: the update first, the studio's word after it.
enum NoticeCard: Equatable {
    case update(version: String, latest: BoardLatest)
    case studio(Notice)

    /// The update card's buttons when the board gives none (26 Dec 2026).
    static let updateButtons = [BoardButton(label: BoardText("Not now"), action: .close),
                                BoardButton(label: BoardText("Update"), action: .update)]

    var buttons: [BoardButton] {
        switch self {
        case .update(_, let latest): latest.buttons ?? Self.updateButtons
        case .studio(let n): n.buttons
        }
    }
    var closable: Bool {
        switch self {
        case .update(_, let latest): latest.closable ?? false
        case .studio(let n): n.closable ?? true
        }
    }
}

@MainActor @Observable
final class Noticeboard {
    static let shared = Noticeboard()
    /// At most one look this often on a store build (every return to the front on a DEBUG one).
    static let lookEvery: TimeInterval = 3 * 3600
    private static let session = URLSession(configuration: .ephemeral)

    /// The board as last read: nil until a look has worked.
    private(set) var board: Board?
    private var lookedAt: Date?
    private var looking = false

    // What this phone has answered, kept here alone (deleting the app forgets it).
    /// The highest notice number answered: ONE number, as the board holds one notice.
    private(set) var answered: Int
    /// A notice put off by `snooze`, by its id ("update" for the update card), until when.
    private(set) var snoozed: [String: Date]
    /// The update card's Not now: hidden until a newer version than this one is live.
    private(set) var updateClosed: String?

    // One card a session (docs/NOTICES.md): once a card is answered (its ✕, a button, a snooze), no
    // other card shows until the next session. Not kept: a cold open is a new session.
    /// A card was answered this session.
    private(set) var answeredThisSession = false
    /// When the app last went to the background.
    private var wentAway: Date?
    /// Back after at least this long away is a new session (as a cold open is): the app's one session
    /// (ReviewAsk.sessionGap, 30 minutes), shortened with a DEBUG build's quick day (the snooze sample's,
    /// `-board-day`) in proportion.
    static var sessionGap: TimeInterval { ReviewAsk.sessionGap * day / 86400 }

    private enum Keys {
        static let answered = "notices.answered", snoozed = "notices.snoozed", updateClosed = "notices.updateClosed"
    }

    private init() {
        let d = UserDefaults.standard
        answered = d.integer(forKey: Keys.answered)
        snoozed = (d.dictionary(forKey: Keys.snoozed) as? [String: Double] ?? [:]).mapValues { Date(timeIntervalSince1970: $0) }
        updateClosed = d.string(forKey: Keys.updateClosed)
        #if DEBUG
        if DevArgs.has("-board-reset") { forget() }
        #endif
    }

    #if DEBUG
    // MARK: Developer › Notices (App/DevNotices.swift): a sample board in place of the server's

    /// The sample board loaded, in place of the server's until "Live board" (or the app quits).
    private(set) var devSample: Board?
    /// A day this long while the loaded sample wants one (the snooze sample's quick day).
    private(set) var devDay: TimeInterval?
    /// One more at every look while a sample is loaded, so Home asks again (a snooze may be over).
    private(set) var devLooks = 0

    /// Forget what was answered and snoozed (`-board-reset`; Developer › Notices' Reset answered).
    func forget() {
        answered = 0; snoozed = [:]; updateClosed = nil
        newSession()
        save()
    }

    /// A sample board in place of the server's, everything answered forgotten.
    func devLoad(_ sample: Board, day: TimeInterval?) {
        forget()
        devSample = sample; devDay = day; board = sample; devLooks += 1
    }

    /// Back to the server's board.
    func devLive() {
        devSample = nil; devDay = nil; board = nil; lookedAt = nil
        refresh()
    }
    #endif

    /// The phone's language, as the board's words are chosen by.
    nonisolated static var language: String { Locale.preferredLanguages.first.map { Locale(identifier: $0).language.languageCode?.identifier ?? "en" } ?? "en" }

    /// A day, for `snooze` and `newer`; `-board-day <seconds>` shortens it on a DEBUG build.
    static var day: TimeInterval {
        #if DEBUG
        if let d = shared.devDay { return d }
        if let s = DevArgs.value("-board-day").flatMap(Double.init), s > 0 { return s }
        #endif
        return 86400
    }

    // MARK: Sessions

    /// The app went to the background.
    func leftApp() { wentAway = Date() }

    /// The app came to the front: after `sessionGap` away, a new session.
    func cameBack(now: Date = Date()) {
        if let wentAway, now.timeIntervalSince(wentAway) >= Self.sessionGap { newSession() }
        wentAway = nil
    }

    /// A new session: the next card may show (Developer › Notices and `-board-press n` start one too).
    func newSession() {
        if answeredThisSession { AppLog.note("notices: a new session") }
        answeredThisSession = false
    }

    // MARK: Looking

    /// The app came to the front: look at the board (at most every 3 hours on a store build).
    /// `-board <path>` reads a file instead (a Mac path in the Simulator, a bare name in Documents).
    func refresh() {
        #if DEBUG
        if let devSample { board = devSample; devLooks += 1; return }
        if let file = DevArgs.paths("-board").first {
            board = (try? Data(contentsOf: file)).flatMap(Board.read)
            AppLog.note("notices: board from %@: %@", file.lastPathComponent, board == nil ? "unreadable" : "read")
            return
        }
        let every: TimeInterval = 0
        #else
        let every = Self.lookEvery
        #endif
        if looking { return }
        if let lookedAt, Date().timeIntervalSince(lookedAt) < every { return }
        looking = true
        Task {
            defer { looking = false }
            var req = URLRequest(url: AppLinks.server.appendingPathComponent("v1/board"), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 10)
            req.httpShouldHandleCookies = false
            guard let (data, resp) = try? await Self.session.data(for: req), (resp as? HTTPURLResponse)?.statusCode == 200,
                  let read = Board.read(data) else { return }      // a look that failed changes nothing
            lookedAt = Date()
            if read != board { board = read }
        }
    }

    // MARK: What shows

    /// The store's newest version, while this phone is behind it: the pip on Setup's gear and the
    /// row in About (neither can be put aside; both go once the phone is up to date).
    var behind: String? {
        guard let live = board?.latest?.ios, Self.compare(AppLinks.version, live) < 0 else { return nil }
        return live
    }

    /// The one card for Home now, if any: the update card first, then the studio's notice; none
    /// once a card has been answered this session.
    func card(_ phone: NoticePhone, now: Date = Date()) -> NoticeCard? {
        #if DEBUG
        _ = devLooks                                    // a sample's look asks again (a snooze may be over)
        #endif
        if answeredThisSession { return nil }
        if let version = behind, let latest = board?.latest, updateClosed != version,
           (snoozed["update"].map { now >= $0 } ?? true),
           Self.usable(latest.buttons ?? NoticeCard.updateButtons, phone) {
            return .update(version: version, latest: latest)
        }
        if let n = board?.notice, shows(n, phone, now: now) { return .studio(n) }
        return nil
    }

    /// Whether the studio's notice is for this phone, now, on this build.
    func shows(_ n: Notice, _ phone: NoticePhone, now: Date = Date()) -> Bool {
        n.id > answered && now < n.until && (snoozed[String(n.id)].map { now >= $0 } ?? true)
            && !n.text.said.isEmpty && Self.cover(n.cover) && Self.usable(n.buttons, phone) && phone.reaches(n.to)
    }

    /// One or two buttons, every one of which this build can do (a `more` sheet's too, one level deep).
    static func usable(_ buttons: [BoardButton], _ phone: NoticePhone, nested: Bool = false) -> Bool {
        (1...2).contains(buttons.count) && buttons.allSatisfy { b in
            if b.label.said.isEmpty { return false }
            if let r = b.requires, compare(AppLinks.version, r) < 0 { return false }
            switch b.action {
            case .unknown: return false
            case .game(let id), .walkthrough(let id): return Catalog.game(id) != nil
            case .play(let id): return Catalog.game(id).map(phone.onDevice) ?? false
            case .gog(let id): return Catalog.game(id).flatMap(gogLink) != nil
            case .more(let sheet):
                return !nested && cover(sheet.cover) && usable(sheet.buttons ?? [], phone, nested: true)
            default: return true
            }
        }
    }

    /// A cover the board names must be a game we know: only our own art (the pixel law).
    private static func cover(_ id: String?) -> Bool { id.map { Catalog.game($0) != nil } ?? true }

    /// A game's GOG page through our /go/gog (the feed's own link), told it came from a notice.
    static func gogLink(_ game: Game) -> URL? {
        guard case .shop(let store, let url, _) = game.source, store == "GOG" else { return nil }
        return URL(string: url.absoluteString.replacingOccurrences(of: "from=app", with: "from=notice")) ?? url
    }

    // MARK: Answering

    /// A button pressed on the card or its sheet: answered (or put off), then whatever it does
    /// is done by `act`, which knows the screens.
    func press(_ button: BoardButton, on card: NoticeCard) {
        let now = Date()
        switch (button.action, card) {
        case (.snooze(let days), .update): snoozed["update"] = now.addingTimeInterval(days * Self.day)
        case (.snooze(let days), .studio(let n)): snoozed[String(n.id)] = now.addingTimeInterval(days * Self.day)
        case (.more, _): break
        case (_, .update(let version, _)): updateClosed = version
        case (_, .studio(let n)): answered = max(answered, n.id)
        }
        if case .more = button.action {} else { answeredThisSession = true }     // a snooze too: one card a session
        AppLog.note("notices: %@ pressed on %@", "\(button.action)".prefix(40).description, card.logName)
        save()
    }

    private func save() {
        let d = UserDefaults.standard
        d.set(answered, forKey: Keys.answered)
        d.set(snoozed.mapValues(\.timeIntervalSince1970), forKey: Keys.snoozed)
        d.set(updateClosed, forKey: Keys.updateClosed)
    }

    // MARK: Updating

    /// The update: the App Store's own page for the app, as a sheet over ours (never leaving the app).
    static func openStore() {
        AppLog.note("notices: the App Store's sheet asked for, app %@", AppLinks.appStoreID)
        guard let top = Orientation.top else { return }
        let store = SKStoreProductViewController()
        store.delegate = StoreSheetDone.shared
        store.loadProduct(withParameters: [SKStoreProductParameterITunesItemIdentifier: AppLinks.appStoreID]) { loaded, error in
            AppLog.note("notices: the App Store's sheet %@%@", loaded ? "loaded" : "didn't load", error.map { ": \($0.localizedDescription)" } ?? "")
        }
        top.present(store, animated: true)
    }

    /// Dotted versions, numerically: "1.9.1" < "1.9.10".
    nonisolated static func compare(_ a: String, _ b: String) -> Int {
        let x = a.split(separator: ".").map { Int($0.prefix { $0.isNumber }) ?? 0 }
        let y = b.split(separator: ".").map { Int($0.prefix { $0.isNumber }) ?? 0 }
        for i in 0..<max(x.count, y.count) {
            let l = i < x.count ? x[i] : 0, r = i < y.count ? y[i] : 0
            if l != r { return l < r ? -1 : 1 }
        }
        return 0
    }
}

/// The App Store sheet's Done: it goes.
private final class StoreSheetDone: NSObject, SKStoreProductViewControllerDelegate {
    static let shared = StoreSheetDone()
    func productViewControllerDidFinish(_ viewController: SKStoreProductViewController) {
        viewController.presentingViewController?.dismiss(animated: true)
    }
}

extension NoticeCard {
    var logName: String {
        switch self { case .update(let v, _): "update \(v)"; case .studio(let n): "notice \(n.id)" }
    }
}

/// What a notice's `to` is asked of: this phone, as it already knows itself. Nothing here leaves it.
@MainActor struct NoticePhone {
    let library: Library
    /// phone, ipad or duo (an iPhone Duo, folded or open).
    let device: String
    var now = Date()

    func onDevice(_ game: Game) -> Bool { library.isOnDevice(game) }

    /// When the app was first installed here: its Documents folder's birth (kept across updates).
    static var installed: Date? {
        (try? FileManager.default.attributesOfItem(atPath: Paths.documents.path))?[.creationDate] as? Date
    }

    func reaches(_ to: BoardTarget?) -> Bool {
        guard let to else { return true }
        if !to.unknown.isEmpty { return false }
        func games(_ ids: OneOrMany?) -> [Game] { (ids?.values ?? []).compactMap(Catalog.game) }
        if let p = to.platform, !p.values.contains("ios") { return false }
        if let d = to.device, !d.values.contains(device) { return false }
        if let v = to.versions, !v.values.contains(where: { Self.matches(AppLinks.version, $0) }) { return false }
        if let h = to.has, !games(h).contains(where: library.isOnDevice) { return false }
        if let h = to.hasnt, games(h).contains(where: library.isOnDevice) { return false }
        if let p = to.played, !games(p).contains(where: library.started) { return false }
        if let n = to.playedDays, !library.games.contains(where: { library.lastActive($0).map { now.timeIntervalSince($0) < n * Noticeboard.day } ?? false }) { return false }
        if let f = to.finished, !games(f).contains(where: library.isCompleted) { return false }
        if let p = to.plus, p != Plus.shared.entitled { return false }
        if let p = to.pass, !Plus.shared.holdsPass(p) { return false }
        if let g = to.gog, g != GOGAccount.shared.connected { return false }
        if let l = to.language, !l.values.contains(Noticeboard.language) { return false }
        if let r = to.region, !r.values.map({ $0.uppercased() }).contains(Locale.current.region?.identifier ?? "") { return false }
        if let n = to.newer {
            guard let at = Self.installed, now.timeIntervalSince(at) < n * Noticeboard.day else { return false }
        }
        return true
    }

    /// A version rule: "1.9.1" (exactly), "<1.9.0", "<=1.9.0", ">1.8.0", ">=1.8.0" (also "≥", "≤").
    nonisolated static func matches(_ version: String, _ rule: String) -> Bool {
        let r = rule.replacingOccurrences(of: "≥", with: ">=").replacingOccurrences(of: "≤", with: "<=").trimmingCharacters(in: .whitespaces)
        for (op, test) in [(">=", { (c: Int) in c >= 0 }), ("<=", { $0 <= 0 }), (">", { $0 > 0 }), ("<", { $0 < 0 })] where r.hasPrefix(op) {
            return test(Noticeboard.compare(version, String(r.dropFirst(op.count)).trimmingCharacters(in: .whitespaces)))
        }
        return Noticeboard.compare(version, r) == 0
    }
}
