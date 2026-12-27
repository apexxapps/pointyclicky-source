// Android: screens/ReviewSheet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The review sheet (ReviewAsk): five stars, gold when chosen (StarPicker). 4–5 go to the
/// App Store; 1–3 move on to a note that comes to us, with the App Store a
/// tap away for anyone who'd still rather say it there. "Something wrong? Tell us"
/// (Setup, a game's page) opens straight at the note, with a tick box for the log
/// (ProblemReport: Words.withLog says what it carries; Simon, 24 and 26 Dec 2026).
/// Its Send first asks for the case file (CaseFile; 26 Dec 2026): the files that would
/// help with the note, shown as YOUR CASE FILE with Send it | Just the note; no answer in a few
/// seconds, the report goes as before. Never mind while it waits sends nothing. Files too big to
/// go: the report goes with just the note.
struct ReviewSheet: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let mode: ReviewAsk.Mode
    @State private var stars = 0
    @State private var step = Step.stars
    @State private var note = ""
    @Bindable private var ask = ReviewAsk.shared        // its email: optional, for a reply
    @State private var sending = false
    @State private var failed = false
    /// "Something wrong?": the log goes too (ticked to start), every word of it shown on a tap.
    @State private var withLog = true
    @State private var showingLog = false
    /// What the log tick sends, read when the sheet opens (and so exactly what Send sends).
    @State private var log = ""
    /// The report's reference, when the log went.
    @State private var code: String?
    /// YOUR CASE FILE: what the server picked for the note, shown before anything more goes.
    @State private var picked: CaseFile.Picked?
    @State private var showingFiles = false
    /// Send's wait for the case file: Never mind cancels it, and nothing goes.
    @State private var asking: Task<Void, Never>?

    enum Step { case stars, note, caseFile, sent }

    var body: some View {
        Overlay {
            switch step {
            case .stars: rating
            case .note: noting
            case .caseFile: caseFile
            case .sent: thanks
            }
        }
        .onAppear {
            guard mode == .tell else { return }
            step = .note
            log = ProblemReport.sent(library: library)
            #if DEBUG
            // dev: `-report-note <words>` written in, `-report-shown` the log open (and written to Documents/report-sent.txt), `-report-send` sent
            // (`-case-send` / `-case-note`: YOUR CASE FILE answered Send it / Just the note; its lines written to Documents/report-case.txt).
            if let words = DevArgs.value("-report-note") { note = words }
            showingLog = DevArgs.has("-report-shown")
            if showingLog { try? log.write(to: Paths.documents.appendingPathComponent("report-sent.txt"), atomically: true, encoding: .utf8) }   // the whole of it, for a check
            if DevArgs.has("-report-send") { submit() }
            // `-report-never-mind [seconds]`: Never mind pressed that long after (1 s), while the case file is waited on (nothing goes).
            if DevArgs.has("-report-never-mind") {
                let after = DevArgs.value("-report-never-mind").flatMap(Double.init) ?? 1
                Task { try? await Task.sleep(for: .seconds(after)); close() }
            }
            #endif
        }
    }

    private var rating: some View {
        PixelDialog(title: mode == .ask ? "Enjoying PointyClicky?" : "Rate PointyClicky",
                    footer: AnyView(PixelButton("Not now", style: .secondary, fullWidth: true, action: close))) {
            PixelVStack(spacing: Space.screen) {
                PixelText("How many stars would you give it?", color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                StarPicker(stars: stars, choose: choose)
            }
            .frame(maxWidth: .infinity)
        }
    }

    private var noting: some View {
        PixelDialog(title: mode == .tell ? "Something wrong?" : "Tell us more",
                    kind: mode == .tell ? .sheet : .card,
                    footer: AnyView(PixelHStack(spacing: Space.gap) {
                        PixelButton("Never mind", style: .secondary, fullWidth: true, action: close)
                        PixelButton(sending ? ProblemReport.Words.sending : "Send", style: .primary, fullWidth: true, action: submit)
                    })) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelText(mode == .tell ? "What's not working? It comes straight to us."
                                        : "What would make it better? It comes straight to us.",
                          color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                PixelTextField(text: $note, lines: 3...6)
                PixelText("Email for a reply (optional)", face: .small, color: theme.muted)
                PixelTextField(text: $ask.email, email: true)
                if mode == .tell { logChoice; shown }
                if failed {
                    PixelText(Words.failed, face: .small, color: theme.red)
                        .fixedSize(horizontal: false, vertical: true)
                }
                // Their stars are theirs to give: the App Store stays a tap away.
                if mode != .tell {
                    PixelButton("Rate it on the App Store instead", icon: "external", style: .ghost) {
                        UIApplication.shared.open(AppLinks.writeReview); close()
                    }
                }
            }
        }
    }

    /// The tick box for the log.
    private var logChoice: some View {
        PixelHStack(spacing: Space.gap) {
            PixelCheckbox(on: $withLog)
            PixelText(Words.withLog, face: .small, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    /// What's sent: the log word for word, on a tap.
    @ViewBuilder private var shown: some View {
        if withLog {
            if showingLog {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelText(Words.shown, face: .small, color: theme.amber)
                    PixelText(log, face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                        .textSelection(.enabled)
                }
            } else {
                RevealRow(label: Words.reveal, caption: Words.revealNote, reachable: true) { showingLog = true }
            }
        }
    }

    /// YOUR CASE FILE: the picks in plain words, what they come to, the server's one line, every file on a tap.
    @ViewBuilder private var caseFile: some View {
        if let p = picked {
            PixelDialog(title: CaseFile.Words.title, kind: .sheet,
                        footer: AnyView(PixelHStack(spacing: Space.gap) {
                            PixelButton(CaseFile.Words.justNote, style: .secondary, fullWidth: true) { send(nil) }
                            PixelButton(sending ? ProblemReport.Words.sending : CaseFile.Words.sendIt, style: .primary, fullWidth: true) { send(p) }
                        })) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelText(CaseFile.Words.intro, color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                    PixelVStack(alignment: .leading, spacing: Space.tight) {
                        ForEach(CaseFile.lines(p, withLog: withLog), id: \.self) { line in
                            PixelText("· " + line, color: theme.cream)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    PixelText(CaseFile.total(p, withLog: withLog), face: .small, color: theme.amber)
                    if !p.reason.isEmpty {
                        PixelText(p.reason, face: .small, color: theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    PixelText(CaseFile.Words.kept, face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                    if showingFiles {
                        PixelText(CaseFile.fileLines(p, withLog: withLog).joined(separator: "\n"), face: .small, color: theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                    } else {
                        RevealRow(label: CaseFile.Words.reveal, caption: CaseFile.Words.revealNote, reachable: true) { showingFiles = true }
                    }
                    if failed {
                        PixelText(Words.failed, face: .small, color: theme.red)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            #if DEBUG
            .onAppear {
                try? (CaseFile.lines(p, withLog: withLog) + [CaseFile.total(p, withLog: withLog), p.reason, ""] + CaseFile.fileLines(p, withLog: withLog))
                    .joined(separator: "\n").write(to: Paths.documents.appendingPathComponent("report-case.txt"), atomically: true, encoding: .utf8)
                if DevArgs.has("-case-send") { send(p) } else if DevArgs.has("-case-note") { send(nil) }
            }
            #endif
        }
    }

    private var thanks: some View {
        PixelDialog(title: "Thank you", close: close) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelText(ask.replyTo == nil ? "We read every one." : "We read every one. We'll reply by email.", color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                if let code {
                    PixelText(Words.yourCode + " " + code, color: theme.amber)
                        .textSelection(.enabled)
                    PixelText(Words.quote, face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func choose(_ n: Int) {
        Sfx.play(.pickup)
        stars = n
        Task {
            try? await Task.sleep(for: .milliseconds(350))      // the stars lit, then on
            if ReviewAsk.shared.rated(n) { step = .note }       // 4–5 closes the sheet and goes to the App Store
        }
    }

    private func submit() {
        guard !sending else { return }
        let text = note.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty || stars > 0 else { Sfx.play(.error); return }
        sending = true; failed = false
        asking = Task {
            // "Something wrong?": the case file first; nothing picked, or no answer in time, and it goes as before.
            let p = mode == .tell ? await CaseFile.ask(note: text, game: ReviewAsk.shared.tellAbout, library: library, log: log) : nil
            // Never mind while it waited: the sheet is gone, and nothing goes.
            guard !Task.isCancelled, ReviewAsk.shared.mode == mode else { return }
            sending = false
            if let p, !CaseFile.lines(p, withLog: withLog).isEmpty { picked = p; step = .caseFile; return }
            send(nil)
        }
    }

    /// The report: with the case file's files (Send it), or as before (Just the note, or no case file):
    /// the note and, if ticked, the log, or for a plain note no report at all.
    private func send(_ p: CaseFile.Picked?) {
        guard !sending else { return }
        let text = note.trimmingCharacters(in: .whitespacesAndNewlines)
        sending = true; failed = false
        Task {
            if mode == .tell, withLog || p != nil {
                let about = ReviewAsk.shared.tellAbout
                var outcome = await ProblemReport.send(note: text, sent: withLog || p?.appLog == true ? log : "", about: about,
                                                       files: p?.files ?? [], extra: p.map { ["case": $0.token] } ?? [:])
                // The files too big to go: the note still does (with the log if ticked), never a dead "Try again".
                if case .failure(.tooBig) = outcome, p != nil {
                    AppLog.note("report: the case file's files were too big; sending just the note")
                    outcome = await ProblemReport.send(note: text, sent: withLog ? log : "", about: about)
                }
                sending = false
                if case .success(let c) = outcome { code = c; Sfx.play(.confirm); step = .sent } else { Sfx.play(.error); failed = true }
                return
            }
            let ok = await ask.send(stars: stars, note: text)
            sending = false
            if ok { Sfx.play(.confirm); step = .sent } else { Sfx.play(.error); failed = true }
        }
    }

    private func close() { Sfx.play(.back); asking?.cancel(); ReviewAsk.shared.mode = nil; ReviewAsk.shared.tellAbout = nil }

    /// The log's words (through the copy editor, 24 Dec 2026).
    enum Words {
        /// Its way in: Setup's row and a game's page.
        static let tellRow = "Something wrong? Tell us"
        static let withLog = "Add the app's log and how the app last closed, from the last 24 hours, plus the phone's state now and your last three games' save lists (never what's in them). Your GOG name, email addresses, the device's name and anything typed in a game or search are taken out first."
        static let reveal = "WHAT'S SENT"
        static let revealNote = "See every word before it goes"
        static let shown = "WHAT'S SENT, WORD FOR WORD"
        static let failed = ProblemReport.Words.couldntSend + " Try again, or email \(AppLinks.supportMail)."
        static let yourCode = "Your reference:"
        static let quote = "Quote it in an email or post to us so we can find your report."
    }
}
