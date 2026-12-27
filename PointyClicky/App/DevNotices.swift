// Android: none (a DEBUG-only dev tool: android/DECISIONS.md, "Developer › Notices")
#if DEBUG
import SwiftUI

// MARK: - DEVELOPER › NOTICES (Xcode builds only; never in a store build)
//
// Every kind of notice (docs/NOTICES.md, "Kinds of notice") as a sample board, to try on a phone
// without touching the live board: Setup › Developer › Notices loads one in place of the server's
// (as `-board` does), forgets what was answered, and goes back to Home. "Live board" returns to the
// server's. The whole file is compiled out of a Release build, the samples with it.
// Dev flags: `-board-sample <n>` loads sample n at launch (`7b` the one that shows nothing),
// `-notices-list` opens the list in Setup (with `-setup`), `-notices-pick <n>` taps row n there.
// One card a session: sample 3 with `-board-press 1` answers the update and shows nothing more;
// `-board-press 1,n` starts a new session a few seconds later, and the studio's message shows.

/// The sample boards. Their words are the studio's, but only ever seen in an Xcode build.
enum DevNotices {
    struct Sample: Identifiable {
        /// "1" … "12", and "7b".
        let id: String
        let title: String
        /// What to look for, on the list's row.
        let note: String
        /// The board, with $UNTIL (two weeks ahead), $NEXT (the version after this build),
        /// $HAS / $HAS_NAME (a game on this phone) and $HASNT / $HASNT_NAME (a GOG game it hasn't).
        let json: String
        /// A day this long while it's loaded (the snooze sample's quick day).
        var day: TimeInterval? = nil
    }

    /// A snooze's quick day: half a minute.
    static let quickDay: TimeInterval = 30

    /// Setup's list asks Root to go back to Home.
    static let home = Notification.Name("DevNotices.home")

    static let all: [Sample] = [
        Sample(id: "1", title: "A message to everyone", note: "The studio's card: ✕, Not now and a web page.", json: """
        { "notice": { "id": 101, "until": "$UNTIL",
          "text": "Thank you for playing over Christmas. Every walkthrough is on our site, free as always.",
          "buttons": [{ "label": "Not now", "do": "close" }, { "label": "Have a look", "do": "url", "url": "https://pointyclicky.app/" }] } }
        """),
        Sample(id: "2", title: "Update ready", note: "The cyan card, the pip on Setup's gear and Update to … in Setup › About.", json: """
        { "latest": { "ios": "$NEXT", "android": "$NEXT",
          "notes": ["Loom marks THE END when you finish it", "Simon the Sorcerer's subtitles switch off", "Problem reports say what went wrong"] } }
        """),
        Sample(id: "3", title: "Update ready, and a message", note: "The update comes first. After Not now, nothing until a new session (New session, above): then the studio's message.", json: """
        { "latest": { "ios": "$NEXT", "android": "$NEXT",
          "notes": ["Loom marks THE END when you finish it", "Simon the Sorcerer's subtitles switch off"] },
          "notice": { "id": 103, "until": "$UNTIL",
          "text": "Thank you for playing over Christmas. Every walkthrough is on our site, free as always.",
          "buttons": [{ "label": "Not now", "do": "close" }, { "label": "Have a look", "do": "url", "url": "https://pointyclicky.app/" }] } }
        """),
        Sample(id: "4", title: "A new game joins the list", note: "Its cover; Get it on GOG and its page. For phones without it.", json: """
        { "notice": { "id": 104, "cover": "$HASNT", "until": "$UNTIL", "to": { "hasnt": ["$HASNT"] },
          "text": "$HASNT_NAME has joined the list, ready to play once you add your copy.",
          "buttons": [{ "label": "Get it on GOG", "do": "gog", "id": "$HASNT" }, { "label": "See the game", "do": "game", "id": "$HASNT" }] } }
        """),
        Sample(id: "5", title: "A new feature, with details", note: "See the details opens the sheet: Setup and Try it.", json: """
        { "notice": { "id": 105, "until": "$UNTIL",
          "text": "A new way to play: Direct Touch. Tap where you want to go.",
          "buttons": [{ "label": "Not now", "do": "close" },
                      { "label": "See the details", "do": "more", "title": "Direct Touch", "cover": "$HAS",
                        "text": ["Tap where you want to go, and the game clicks right there.",
                                 "Hold for the right button. A second finger acts at the pointer.",
                                 "Switch any time in Setup, While you play."],
                        "buttons": [{ "label": "Setup", "do": "setup", "section": "controls" },
                                    { "label": "Try it", "do": "play", "id": "$HAS" }] }] } }
        """),
        Sample(id: "6", title: "A new walkthrough", note: "For phones with the game; Read it opens the site.", json: """
        { "notice": { "id": 106, "until": "$UNTIL", "to": { "has": ["$HAS"] },
          "text": "$HAS_NAME's walkthrough is up today, free on our site.",
          "buttons": [{ "label": "Read it", "do": "walkthrough", "id": "$HAS" }] } }
        """),
        Sample(id: "7", title: "A known problem, a game you have", note: "For phones with the game: Not now or Update.", json: """
        { "notice": { "id": 107, "until": "$UNTIL", "to": { "has": ["$HAS"] },
          "text": "Is $HAS_NAME losing its music after a phone call? It's fixed in the next update, and your saves are safe. Sorry about that!",
          "buttons": [{ "label": "Not now", "do": "close" }, { "label": "Update", "do": "update" }] } }
        """),
        Sample(id: "7b", title: "A known problem, a game you haven't", note: "Shows nothing: it's for phones with $HASNT_NAME.", json: """
        { "notice": { "id": 108, "until": "$UNTIL", "to": { "has": ["$HASNT"] },
          "text": "Is $HASNT_NAME losing its music after a phone call? It's fixed in the next update, and your saves are safe. Sorry about that!",
          "buttons": [{ "label": "Not now", "do": "close" }, { "label": "Update", "do": "update" }] } }
        """),
        Sample(id: "8", title: "A GOG sale", note: "Its cover; for phones without the game (a real one is aimed by what they play or own).", json: """
        { "notice": { "id": 109, "until": "$UNTIL", "cover": "$HASNT", "to": { "hasnt": ["$HASNT"] },
          "text": "$HASNT_NAME is on sale at GOG this week.",
          "buttons": [{ "label": "Not now", "do": "close" }, { "label": "See it on GOG", "do": "gog", "id": "$HASNT" }] } }
        """),
        Sample(id: "9", title: "A seasonal greeting", note: "One button, Thanks.", json: """
        { "notice": { "id": 110, "until": "$UNTIL",
          "text": { "en": "Happy New Year from all of us, and thank you for playing.", "de": "Frohes neues Jahr von uns allen, und danke fürs Spielen." },
          "buttons": [{ "label": { "en": "Thanks", "de": "Danke" }, "do": "close" }] } }
        """),
        Sample(id: "10", title: "Asking for feedback", note: "Something wrong and Rate it. (The board's would be for recent players.)", json: """
        { "notice": { "id": 111, "until": "$UNTIL",
          "text": "How is PointyClicky treating you? We read every word.",
          "buttons": [{ "label": "Something wrong", "do": "tell" }, { "label": "Rate it", "do": "review" }] } }
        """),
        Sample(id: "11", title: "Not now, back tomorrow", note: "Not now puts it off a day; here a day is 30 seconds (and a new session's 30 minutes away, a second). Wait, leave the app a moment, come back.", json: """
        { "notice": { "id": 112, "until": "$UNTIL",
          "text": "This one comes back: Not now puts it off for a day. Here a day is half a minute.",
          "buttons": [{ "label": "Not now", "do": "snooze", "days": 1 }, { "label": "Got it", "do": "close" }] } }
        """, day: quickDay),
        Sample(id: "12", title: "In German", note: "German on a phone set to German (or this app, in iOS Settings); English otherwise.", json: """
        { "notice": { "id": 113, "until": "$UNTIL",
          "text": { "en": "Our notices now come in German too, for players in Germany, Austria and Switzerland.",
                    "de": "Unsere Hinweise gibt es jetzt auch auf Deutsch, für alle in Deutschland, Österreich und der Schweiz." },
          "buttons": [{ "label": { "en": "Thanks", "de": "Danke" }, "do": "close" }] } }
        """),
    ]

    /// The free games first: one is on every phone that's past its first launch.
    private static let likelyHere = ["sky", "queen", "lure", "dreamweb"]
    /// Well-known GOG games, for the samples aimed at a phone without them.
    private static let likelyNot = ["monkey2", "loom", "tentacle", "atlantis", "samnmax"]

    /// A sample's board, its blanks filled from this phone.
    @MainActor static func board(_ sample: Sample, _ library: Library) -> Board? {
        let here = (likelyHere.compactMap(Catalog.game) + library.games).first(where: library.isOnDevice) ?? Catalog.all.first
        guard let here, let not = notHere(library) else { return nil }
        let until = ISO8601DateFormatter().string(from: Date().addingTimeInterval(14 * 86400))
        var parts = AppLinks.version.split(separator: ".").compactMap { Int($0) }
        if parts.isEmpty { parts = [0] }
        parts[parts.count - 1] += 1
        let quoted = { (s: String) in s.replacingOccurrences(of: "\"", with: "\\\"") }
        var json = sample.json
        for (blank, word) in [("$HAS_NAME", quoted(here.title)), ("$HASNT_NAME", quoted(not.title)),
                              ("$HASNT", not.id), ("$HAS", here.id), ("$UNTIL", until),
                              ("$NEXT", parts.map(String.init).joined(separator: "."))] {
            json = json.replacingOccurrences(of: blank, with: word)
        }
        return Board.read(Data(json.utf8))
    }

    /// The row's words with its blanks filled (7b names the game it's for).
    @MainActor static func note(_ sample: Sample, _ library: Library) -> String {
        sample.note.replacingOccurrences(of: "$HASNT_NAME", with: notHere(library)?.title ?? "another game")
    }

    /// $HASNT: a GOG game this phone hasn't got.
    @MainActor private static func notHere(_ library: Library) -> Game? {
        (likelyNot.compactMap(Catalog.game) + Catalog.all).first { !library.isOnDevice($0) && Noticeboard.gogLink($0) != nil }
    }

    /// Load a sample in place of the server's board.
    @MainActor static func load(_ sample: Sample, _ library: Library) {
        guard let board = board(sample, library) else { AppLog.note("notices: sample %@ unreadable", sample.id); return }
        AppLog.note("notices: sample %@ loaded", sample.id)
        Noticeboard.shared.devLoad(board, day: sample.day)
    }

    /// The sample being shown, if any (the list ticks it).
    @MainActor static var loaded: String?

    @MainActor private static var launched = false
    /// `-board-sample <n>`: that sample at launch, once.
    @MainActor static func launch(_ library: Library) {
        guard !launched else { return }
        launched = true
        guard let id = DevArgs.value("-board-sample"), let s = all.first(where: { $0.id == id }) else { return }
        loaded = id
        load(s, library)
    }
}

/// Setup › Developer › Notices: the samples, Live board and Reset answered.
struct DevNoticesSheet: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let close: () -> Void

    var body: some View {
        Overlay {
            PixelDialog(title: "Notices", kind: .sheet, close: close) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelText("Xcode builds only. A sample takes the server's place until Live board, or until the app quits; answering is forgotten each time.",
                              face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                    PixelVStack(spacing: Space.tight) {
                        row(title: "Live board", note: "The server's board, as every phone sees it.", on: DevNotices.loaded == nil) {
                            DevNotices.loaded = nil
                            Noticeboard.shared.devLive()
                        }
                        row(title: "Reset answered", note: "The board's notice shows again.", on: false) {
                            Noticeboard.shared.forget()
                        }
                        row(title: "New session", note: "As if the app had opened afresh: after a card is answered, the next one may show.", on: false) {
                            Noticeboard.shared.newSession()
                        }
                        ForEach(DevNotices.all) { s in
                            row(title: "\(s.id) · \(s.title)", note: DevNotices.note(s, library), on: DevNotices.loaded == s.id) { pick(s) }
                        }
                    }
                }
            }
        }
        // `-notices-pick <n>` (with `-setup -notices-list`): that row tapped, a couple of seconds in.
        .task {
            guard let id = DevArgs.value("-notices-pick"), let s = DevNotices.all.first(where: { $0.id == id }) else { return }
            try? await Task.sleep(for: .seconds(2))
            pick(s)
            done()
        }
    }

    private func pick(_ s: DevNotices.Sample) {
        DevNotices.loaded = s.id
        DevNotices.load(s, library)
    }

    /// Closed, and Home again to see what was loaded.
    private func done() {
        close()
        NotificationCenter.default.post(name: DevNotices.home, object: nil)
    }

    /// A row: what it is, what to look for; tapped, it's done and Home comes back.
    private func row(title: String, note: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button {
            Sfx.play(.tap)
            action()
            done()
        } label: {
            PixelHStack(spacing: Space.row) {
                PixelVStack(alignment: .leading, spacing: Space.line) {
                    PixelText(title, color: on ? theme.amber : theme.cream).fixedSize(horizontal: false, vertical: true)
                    PixelText(note, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                PixelIcon(on ? "check" : "chevron-right", color: on ? theme.amber : theme.dim)
            }
            .pad(Space.row)
            .pixelPanel(fill: theme.panel, pressed: true)
            .touchable()
        }
        .buttonStyle(.plain)
    }
}
#endif
