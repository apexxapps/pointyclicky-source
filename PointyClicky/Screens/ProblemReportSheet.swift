// Android: none yet (follows through /twin)
import SwiftUI

/// Setup's "Send a problem report" (ProblemReport): a scrolling sheet with the player's line,
/// "What's sent" (every word that goes, opened on a tap) and Send in its fixed bar; then the
/// reference code, theirs to quote in an email or a post.
struct ProblemReportSheet: View {
    @Environment(\.theme) private var theme
    @State private var note = ""
    @State private var showing = false
    @State private var sending = false
    @State private var failed = false
    @State private var code: String?
    /// What's sent, read when the sheet opens (and so exactly what Send sends).
    @State private var sent = ""

    private let report = ProblemReport.shared

    var body: some View {
        Overlay {
            if let code { thanks(code) } else { writing }
        }
        .onAppear {
            sent = report.sent()
            #if DEBUG
            // dev: `-report-note <words>` written in, `-report-shown` with What's sent open, `-report-send` sent.
            if let words = DevArgs.value("-report-note") { note = words }
            showing = DevArgs.has("-report-shown")
            if DevArgs.has("-report-send") { submit() }
            #endif
        }
    }

    private var writing: some View {
        PixelDialog(title: Words.title, kind: .sheet,
                    footer: AnyView(PixelButton(sending ? "Sending" : "Send", style: .primary, fullWidth: true, action: submit)),
                    close: close, outsideCloses: note.isEmpty) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelText(Words.ask, color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                PixelTextField(text: $note, lines: 3...6)
                if showing {
                    PixelText(Words.shown, face: .small, color: theme.amber)
                    PixelText(sent, face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                        .textSelection(.enabled)
                } else {
                    RevealRow(label: Words.reveal, caption: Words.revealNote, reachable: true) { showing = true }
                }
                if failed {
                    PixelText(Words.failed, face: .small, color: theme.red)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }

    private func thanks(_ code: String) -> some View {
        PixelDialog(title: Words.sentTitle, close: close) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelText(Words.yourCode, color: theme.cream)
                PixelText(code, face: .display, color: theme.amber)
                    .textSelection(.enabled)
                PixelText(Words.quote, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func submit() {
        guard !sending else { return }
        sending = true; failed = false
        let text = note.trimmingCharacters(in: .whitespacesAndNewlines)
        Task {
            let got = await report.send(note: text, sent: sent)
            sending = false
            if let got { Sfx.play(.confirm); code = got } else { Sfx.play(.error); failed = true }
        }
    }

    private func close() { Sfx.play(.back); report.open = false }

    /// The sheet's words, in one place (through the copy editor, 24 Dec 2026).
    enum Words {
        static let row = "Send a problem report"
        static let title = "Problem report"
        static let ask = "What went wrong? Your note goes with the app's recent log, so we can see what happened. Your GOG name, emails and anything typed in a game or search are taken out first."
        static let reveal = "WHAT'S SENT"
        static let revealNote = "See every word before it goes"
        static let shown = "WHAT'S SENT, WORD FOR WORD"
        static let failed = "Couldn't send it. Try again or email \(AppLinks.supportMail)."
        static let sentTitle = "Sent"
        static let yourCode = "Your reference:"
        static let quote = "Quote it in an email or post to us so we can find your report."
    }
}
