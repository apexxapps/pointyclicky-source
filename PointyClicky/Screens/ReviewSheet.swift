// Android: screens/ReviewSheet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The review sheet (ReviewAsk): five stars, gold when chosen (StarPicker). 4–5 go to the
/// App Store; 1–3 move on to a note that comes to us, with the App Store a
/// tap away for anyone who'd still rather say it there. Setup's "Something
/// wrong? Tell us" opens straight at the note, with a tick box to send the app's
/// last 24 hours of log too (ProblemReport; 24 Dec 2026).
struct ReviewSheet: View {
    @Environment(\.theme) private var theme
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

    enum Step { case stars, note, sent }

    var body: some View {
        Overlay {
            switch step {
            case .stars: rating
            case .note: noting
            case .sent: thanks
            }
        }
        .onAppear {
            guard mode == .tell else { return }
            step = .note
            log = ProblemReport.sent()
            #if DEBUG
            // dev: `-report-note <words>` written in, `-report-shown` the log open, `-report-send` sent.
            if let words = DevArgs.value("-report-note") { note = words }
            showingLog = DevArgs.has("-report-shown")
            if DevArgs.has("-report-send") { submit() }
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
                        PixelButton(sending ? "Sending" : "Send", style: .primary, fullWidth: true, action: submit)
                    })) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelText(mode == .tell ? "What's not working? It comes straight to us."
                                        : "What would make it better? It comes straight to us.",
                          color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                PixelTextField(text: $note, lines: 3...6)
                PixelText("Email for a reply (optional)", face: .small, color: theme.muted)
                PixelTextField(text: $ask.email, email: true)
                if mode == .tell { logChoice }
                if failed {
                    PixelText("Couldn't send it. Try again, or email \(AppLinks.supportMail).", face: .small, color: theme.red)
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

    /// The tick box for the log, and the log itself, word for word, on a tap.
    private var logChoice: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelHStack(spacing: Space.gap) {
                PixelCheckbox(on: $withLog)
                PixelText(Words.withLog, face: .small, color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if withLog {
                if showingLog {
                    PixelText(Words.shown, face: .small, color: theme.amber)
                    PixelText(log, face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                        .textSelection(.enabled)
                } else {
                    RevealRow(label: Words.reveal, caption: Words.revealNote, reachable: true) { showingLog = true }
                }
            }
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
        Task {
            if mode == .tell, withLog {
                code = await ProblemReport.send(note: text, sent: log)
                sending = false
                if code != nil { Sfx.play(.confirm); step = .sent } else { Sfx.play(.error); failed = true }
                return
            }
            let ok = await ask.send(stars: stars, note: text)
            sending = false
            if ok { Sfx.play(.confirm); step = .sent } else { Sfx.play(.error); failed = true }
        }
    }

    private func close() { Sfx.play(.back); ReviewAsk.shared.mode = nil }

    /// The log's words (through the copy editor, 24 Dec 2026).
    enum Words {
        static let withLog = "Add the app's log from the last 24 hours. Your GOG name, email addresses and anything typed in a game or search are taken out first."
        static let reveal = "WHAT'S SENT"
        static let revealNote = "See every word before it goes"
        static let shown = "WHAT'S SENT, WORD FOR WORD"
        static let yourCode = "Your reference:"
        static let quote = "Quote it in an email or post to us so we can find your report."
    }
}
