// Android: components/EdgeTab.kt, components/HeroCard.kt (ForwardLink) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Pushed screens get a pixel back button instead of the system bar.
struct PixelNavigation: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.layout) private var layout
    let title: String
    /// On an iPad, the back button names where it goes ("‹ Add a game"; docs/ipad/wireframes).
    var back: String? = nil
    /// A page that is a tab on an iPad (Setup, the header's gear): no Back there.
    var tabLike = false

    func body(content: Content) -> some View {
        content
            .safeAreaInset(edge: .top, spacing: 0) {
                if !(tabLike && layout != .compact) {
                HStack {
                    BackLink(title: layout != .compact ? back ?? "Back" : "Back") { dismiss() }
                    Spacer()
                    PixelText(title, color: theme.muted)
                }
                .pad(.horizontal, layout == .compact ? Space.panel : Space.screen)
                .background(theme.ink)
                }
            }
            .background(theme.ink.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
    }
}

/// The way back: the amber chevron and where it goes (a pushed page's bar; a page laid over
/// another, as a big screen's readme over its game's page).
/// Its room is real, not a touch past what it draws, and all of it is here (the bar adds none): a
/// screen step above, the same below and after its word, so it sits clear of the corner and is easy
/// to hit (22 Dec 2026, the Duo: "too tucked up the corner"). The one Back, on a pushed page
/// and over a game's page alike. One exception, for now: Rewind's board has its own small cream Back in
/// its header row (Components/Rewind.swift).
struct BackLink: View {
    @Environment(\.theme) private var theme
    let title: String
    let action: () -> Void
    var body: some View {
        Button { Sfx.play(.back); action() } label: {
            PixelHStack(spacing: Space.tight) {
                PixelIcon("chevron-left", color: theme.amber)
                PixelText(title, color: theme.amber).lineLimit(1)
            }
            .pad(.vertical, Space.screen)
            .pad(.trailing, Space.screen)
            .touchable()
        }
    }
}

/// BackLink's other way: a quiet link onward, its word and a chevron after it ("I already
/// have games ›" on a phone's first launch).
struct ForwardLink: View {
    @Environment(\.theme) private var theme
    let title: String
    let action: () -> Void
    var body: some View {
        Button { Sfx.play(.tap); action() } label: {
            PixelHStack(spacing: Space.tight) {
                PixelText(title, color: theme.cream).lineLimit(1)
                PixelIcon("chevron-right", color: theme.amber)
            }
            .pad(.vertical, Space.tight)
            .touchable()
        }
        .buttonStyle(.plain)
    }
}

extension View {
    func pixelNavigation(title: String, back: String? = nil, tabLike: Bool = false) -> some View {
        modifier(PixelNavigation(title: title, back: back, tabLike: tabLike))
    }
}
