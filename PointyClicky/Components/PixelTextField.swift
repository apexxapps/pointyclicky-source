// Android: components/EdgeTab.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The one text field in the app (the code in Setup, the review sheet's note and email,
/// All games' search): the reading face on the grid, in a sunk panel. A note
/// (`lines`) grows over a few lines and keeps the keyboard's corrections.
struct PixelTextField: View {
    @Environment(\.px) private var px
    @Environment(\.displayScale) private var displayScale
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout
    @Binding var text: String
    var caps = false
    var onSubmit: () -> Void = {}
    /// A note rather than a code: how many lines it shows, growing to the upper bound.
    var lines: ClosedRange<Int>? = nil
    /// An email address: the email keyboard, AutoFill's address, no capitals.
    var email = false
    /// What the empty field says it's for (a search), in the dim ink.
    var prompt: String? = nil
    /// The screen's hold on the keyboard, where it needs to raise or drop it.
    var focus: FocusState<Bool>.Binding? = nil
    /// A search: the magnifier at its start.
    var search = false

    var body: some View {
        // An input sits into the screen, not out of it (5 Dec 2026): the ink, the bevel reversed.
        PixelHStack(spacing: Space.gap) {
            if search { PixelIcon("search", color: theme.muted) }
            field
        }
            // A one-line field with something in it can be emptied in one tap (5 Dec 2026): a
            // small X laid over the field's end, so the box never grows; its touch wider than it.
            .pad(.trailing, clearable ? Space.screen : 0)
            .overlay(alignment: .trailing) {
                if clearable {
                    PixelIcon("clear", color: theme.muted)
                        .contentShape(Rectangle().inset(by: -Space.row))
                        .onTapGesture { text = "" }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("Clear")
                        .accessibilityAddTraits(.isButton)
                }
            }
            .lineLimit(lines ?? 1...1)
            .font(.pixel(.ui, pointsPerPixel: px, displayScale: displayScale))
            .foregroundStyle(theme.cream)
            .textInputAutocapitalization(caps ? .characters : lines == nil ? .never : .sentences)
            .autocorrectionDisabled(lines == nil)
            .keyboardType(email ? .emailAddress : .default)
            .textContentType(email ? .emailAddress : nil)
            .pad(Space.row)
            // The iPad's search is substantial (docs/ipad/wireframes): taller, its words further in.
            .padding(.horizontal, search && layout != .compact ? px * Space.tight : 0)
            .frame(minHeight: search && layout != .compact ? px * Wide.search : nil)
            .pixelPanel(fill: search && layout != .compact ? theme.edgeDark : theme.ink, pressed: true)
            .onSubmit(onSubmit)
    }

    private var clearable: Bool { lines == nil && !text.isEmpty }

    @ViewBuilder
    private var field: some View {
        let field = TextField("", text: $text, prompt: prompt.map { Text($0).foregroundStyle(theme.dim) }, axis: lines == nil ? .horizontal : .vertical)
        if let focus { field.focused(focus) } else { field }
    }
}
