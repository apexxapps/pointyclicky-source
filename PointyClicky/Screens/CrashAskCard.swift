// Android: screens/CrashAskCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The crash catch's ask (CrashCatch; 26 Dec 2026): the last run died loading a save, so Home
/// asks once, plainly, whether to send that save to us. A fixed card (OverlayKind.card) with no ✕: it
/// waits for its answer. Send puts the save in the crash catch's outbox and tries it there and then; the
/// card goes either way, and a toast says it went or that it will go as soon as it can.
struct CrashAskCard: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let marker: CrashCatch.Marker
    let game: Game
    let done: () -> Void
    @State private var sending = false

    var body: some View {
        Overlay {
            PixelDialog(title: Words.title, footer: AnyView(PixelHStack(spacing: Space.gap) {
                PixelButton(Words.no, style: .secondary, fullWidth: true) { Sfx.play(.back); finish() }
                PixelButton(sending ? ProblemReport.Words.sending : Words.send, style: .primary, fullWidth: true, action: send)
            })) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    PixelText(Words.ask(game.shortTitle), color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                    PixelText(Words.what, face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        #if DEBUG
        // dev: `-crash-ask-send` presses Send.
        .onAppear { if DevArgs.has("-crash-ask-send") { send() } }
        #endif
    }

    private func send() {
        guard !sending else { return }
        sending = true
        Task {
            let ok = await CrashCatch.send(marker, library: library)
            Sfx.play(.confirm)
            Toast.say(ok ? Words.sent : Words.queued, good: true)
            done()
        }
    }

    private func finish() {
        CrashCatch.answered()
        done()
    }

    /// The words (through the copy editor, 26 Dec 2026).
    enum Words {
        static let title = "Sorry about that"
        static func ask(_ game: String) -> String { "\(game) stopped while loading your save. Send it to us so we can fix it?" }
        static let what = "We'll get that save with its picture and notes, and the app's log. We keep them for \(ProblemReport.keptDays) days. Nothing else from your phone."
        static let send = "Send"
        static let no = "No thanks"
        static let sent = "Sent, thank you. We'll look into it."
        static let queued = "No connection just now. We'll send it as soon as we can."
    }
}
