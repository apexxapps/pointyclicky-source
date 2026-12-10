// Android: components/PlayChrome.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// One closed step of a step-by-step reveal (the hint sheet's rungs,/// 13 Nov 2026): its numbered name and one small line on what it gives. The
/// whole row is the button. Only the next step can be opened; the ones after
/// it sit quieter, flat and dim, until they're reached. An open step is the
/// screen's own business (its words in place of this row).
struct RevealRow: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    /// A big screen: a little roomier (Simon's review, 9 Dec 2026).
    @Environment(\.bigScreen) private var big
    /// "2 · HINT".
    let label: String
    /// "A little more help".
    let caption: String
    /// The next step: raised and tappable. Otherwise quiet and still.
    let reachable: Bool
    let open: () -> Void

    var body: some View {
        Button(action: { Sfx.play(.tap); open() }) {
            PixelHStack(spacing: Space.gap) {
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelText(label, face: .small, color: reachable ? theme.amber : theme.dim)
                    PixelText(caption, face: .small, color: reachable ? theme.muted : theme.dim)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                PixelIcon("plus", color: reachable ? theme.amber : theme.dim)
            }
            .padding(.horizontal, px * Space.header)
            .padding(.vertical, px * (big ? Space.panel : Space.row))
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        // Raised like a secondary button when it's next; flat and still until then.
        .buttonStyle(reachable ? PixelKey(fill: theme.raised, shadow: theme.edgeDark)
                               : PixelKey(fill: theme.panel, light: theme.raised, dark: theme.raised))
        .disabled(!reachable)
    }
}
