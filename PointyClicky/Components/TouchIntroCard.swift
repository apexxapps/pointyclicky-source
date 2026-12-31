// Android: components/TouchIntroCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Direct Touch's one-time card (TouchIntro; 25 Dec 2026), on the shelf as the app opens,
/// never over a game (DESIGN.md: no tips over the game). A fixed card (OverlayKind.card) with no
/// ✕: it waits for its answer.
///   new       "How to play": Direct Touch's gestures, two fingers (the right button) and the second finger (Precision) among them, each
///             with its gesture icon (the guide's rows, ControlsGuideRow), and where the Trackpad is.
///   existing  an invitation to the Trackpad's players: the same gestures, Try it | Keep the trackpad,
///             and a line saying the Trackpad's own hold changed with 1.9.1 (TrackpadTouch: hold right-clicks).
/// Inviting, not a manual (Simon's reviewer, 25 Dec 2026): one short line a row, the two ways as equals.
/// Either way it's shown once (TouchIntro.shown) and the choice stays in Settings.
struct TouchIntroCard: View {
    @Environment(\.theme) private var theme
    let which: String
    let done: () -> Void

    var body: some View {
        Overlay {
            if which == TouchIntro.new { teach } else { invite }
        }
    }

    private var teach: some View {
        PixelDialog(title: Self.newTitle, footer: AnyView(
            PixelButton(Self.newButton, style: .primary, fullWidth: true) { finish(ControlsSetting.direct) })) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelText(Self.newIntro, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                gestureList
                PixelText(Self.newTrackpad, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private var invite: some View {
        PixelDialog(title: Self.inviteTitle, footer: AnyView(PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelButton(Self.tryButton, style: .primary, fullWidth: true) { finish(ControlsSetting.direct) }
            PixelButton(Self.keepButton, style: .secondary, fullWidth: true) { finish(ControlsSetting.trackpad) }
        })) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                PixelText(Self.inviteIntro, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                gestureList
                PixelText(Self.inviteTrackpad, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                PixelText(Self.inviteLater, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// The three everyday gestures, then the advanced four under their own heading, so nobody
    /// thinks seven must be learnt before playing (Simon's reviewer, 25 Dec 2026). The heading as the
    /// controls guide titles its groups (ControlsGuideColumns).
    private var gestureList: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                ForEach(Self.everyday, id: \.self) { ControlsGuideRow(row: $0) }
            }
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                PixelText(Self.advancedTitle.uppercased(), face: .small, color: theme.amber)
                ForEach(Self.advanced, id: \.self) { ControlsGuideRow(row: $0) }
            }
        }
    }

    private func finish(_ mode: Int) {
        ControlsSetting.set(mode)
        TouchIntro.shown()
        done()
    }

    // The words (through the copy editor, 25 Dec 2026). The gestures are Direct Touch's one set
    // (DirectTouch); the second finger has no icon of its own yet, so it borrows two fingers' (held.md),
    // which the two-finger row has too.
    static let everyday: [ControlsGuide.Row] = [
        .init(icons: ["g-tap"], action: "Tap", detail: "Click where you touch."),
        .init(icons: ["g-hold"], action: "Hold", detail: "Right-click where you touch."),
        .init(icons: ["g-slide"], action: "Slide", detail: "Move the pointer without clicking."),
    ]
    static let advancedTitle = "Advanced controls"
    static let advanced: [ControlsGuide.Row] = [
        .init(icons: ["g-double"], action: "Double-tap", detail: "Double-click where you touch."),
        .init(icons: ["g-tap", "g-hold"], action: "Tap, then hold", detail: "Hold the left button, or drag."),
        .init(icons: ["g-two"], action: "Two fingers", detail: "Both at once are the right button, at the pointer: tap, double-tap or hold."),
        .init(icons: ["g-two"], action: "Precision", detail: "Tap with a second finger to click at the pointer."),
    ]
    static let newTitle = "How to play"
    static let newIntro = "Tap to interact. Slide to explore. That's Direct Touch."
    static let newTrackpad = "The other is Trackpad, like a Mac's. Find it in Setup or a game's Settings."
    static let newButton = "Let's play"
    static let inviteTitle = "Direct Touch"
    static let inviteIntro = "A new way to play. Tap to interact with the game, or slide to explore with the pointer."
    static let inviteTrackpad = "The Trackpad changes too: hold now right-clicks, and tap, then hold keeps the button down."
    static let inviteLater = "Switch between Direct Touch and Trackpad any time in Setup or a game's Settings."
    static let tryButton = "Try Direct Touch"
    static let keepButton = "Keep the trackpad"
}
