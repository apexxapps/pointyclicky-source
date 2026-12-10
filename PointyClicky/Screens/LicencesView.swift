// Android: screens/LicencesView.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// What PointyClicky is built from and the licences it comes under, word for
/// word (Resources/Licences.txt). The GPL asks for this in the app itself.
struct LicencesView: View {
    @Environment(\.theme) private var theme

    /// The file as the screen draws it (15 Nov 2026: it read as a mess). The file
    /// is kept unwrapped, a paragraph to a line, so the screen wraps it once: blocks part at
    /// a blank line, a block of dashes is a rule, and a one-line block straight after a
    /// rule is the component's name (ScummVM, libmad...), a heading. Read once.
    enum Piece { case rule, heading(String), text(String) }
    private static let pieces: [Piece] = {
        guard let url = Bundle.main.url(forResource: "Licences", withExtension: "txt"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        var out: [Piece] = []
        var afterRule = true          // the first block opens with a name too (PointyClicky)
        for block in text.components(separatedBy: "\n\n").map({ $0.trimmingCharacters(in: .newlines) }) where !block.isEmpty {
            if block.allSatisfy({ $0 == "-" || $0 == "=" }) { out.append(.rule); afterRule = true; continue }
            out.append(afterRule && !block.contains("\n") ? .heading(block) : .text(block))
            afterRule = false
        }
        return out
    }()

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                ScreenTitle("Licences").pad(.bottom, Space.screen)
                ForEach(Array(Self.pieces.enumerated()), id: \.offset) { _, piece in
                    switch piece {
                    case .rule:
                        theme.edgeLight.pixels(height: Space.line).pad(.vertical, Space.panel)
                    case .heading(let name):
                        PixelText(name.uppercased(), face: .small, color: theme.amber).pad(.bottom, Space.tight)
                    case .text(let text):
                        PixelText(text, face: .small, color: theme.cream)
                            .fixedSize(horizontal: false, vertical: true)
                            .pad(.bottom, Space.row)
                    }
                }
            }
            .standalonePage()       // a big screen: a reading width at the left margin
            .pad(.horizontal, Space.screen)
            .pad(.top, Space.header)
        }
    }
}
