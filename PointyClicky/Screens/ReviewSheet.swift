// Android: screens/ReviewSheet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The review sheet (ReviewAsk): five stars, gold when chosen. 4–5 go to the
/// App Store; 1–3 move on to a note that comes to us, with the App Store a
/// tap away for anyone who'd still rather say it there. Setup's "Something
/// wrong? Tell us" opens straight at the note.
struct ReviewSheet: View {
    @Environment(\.theme) private var theme
    let mode: ReviewAsk.Mode
    @State private var stars = 0
    @State private var step = Step.stars
    @State private var note = ""
    @Bindable private var ask = ReviewAsk.shared        // its email: optional, for a reply
    @State private var sending = false
    @State private var failed = false

    enum Step { case stars, note, sent }

    var body: some View {
        Overlay(dismiss: step == .note ? nil : close) {
            switch step {
            case .stars: rating
            case .note: noting
            case .sent: thanks
            }
        }
        .onAppear { if mode == .tell { step = .note } }
    }

    private var rating: some View {
        PixelDialog(title: mode == .ask ? "Enjoying PointyClicky?" : "Rate PointyClicky",
                    footer: AnyView(PixelButton("Not now", style: .secondary, fullWidth: true, action: close))) {
            PixelVStack(spacing: Space.screen) {
                PixelText("How many stars would you give it?", color: theme.cream)
                    .fixedSize(horizontal: false, vertical: true)
                PixelHStack(spacing: Space.gap) {
                    ForEach(1...5, id: \.self) { n in
                        PixelImage(n <= stars ? "mark-star-regular" : "mark-star-unlit")
                            .touchable()
                            .onTapGesture { choose(n) }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(n == 1 ? "1 star" : "\(n) stars")
                            .accessibilityAddTraits(.isButton)
                    }
                }
            }
            .frame(maxWidth: .infinity)
        }
    }

    private var noting: some View {
        PixelDialog(title: mode == .tell ? "Something wrong?" : "Tell us more",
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

    private var thanks: some View {
        PixelDialog(title: "Thank you",
                    footer: AnyView(PixelButton("Close", style: .primary, fullWidth: true, action: close))) {
            PixelText(ask.replyTo == nil ? "We read every one." : "We read every one. We'll reply by email.", color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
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
            let ok = await ask.send(stars: stars, note: text)
            sending = false
            if ok { Sfx.play(.confirm); step = .sent } else { Sfx.play(.error); failed = true }
        }
    }

    private func close() { Sfx.play(.back); ReviewAsk.shared.mode = nil }
}
