// Android: components/EdgeTab.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Pushed screens get a pixel back button instead of the system bar.
struct PixelNavigation: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.dismiss) private var dismiss
    let title: String

    func body(content: Content) -> some View {
        content
            .safeAreaInset(edge: .top, spacing: 0) {
                HStack {
                    Button { Sfx.play(.back); dismiss() } label: {
                        PixelHStack(spacing: Space.tight) {
                            PixelIcon("chevron-left", color: theme.amber)
                            PixelText("Back", color: theme.amber)
                        }
                        .pad(.vertical, Space.tight)
                    }
                    Spacer()
                    PixelText(title, color: theme.muted)
                }
                .pad(.horizontal, Space.panel)
                .pad(.top, Space.tight)
                .background(theme.ink)
            }
            .background(theme.ink.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
    }
}

extension View {
    func pixelNavigation(title: String) -> some View { modifier(PixelNavigation(title: title)) }
}
