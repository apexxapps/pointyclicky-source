// Android: components/EdgeTab.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The one text field in the app (the code in Setup, the review sheet's note):
/// the reading face on the grid, in a raised panel. A note (`lines`) grows
/// over a few lines and keeps the keyboard's corrections.
struct PixelTextField: View {
    @Environment(\.px) private var px
    @Environment(\.displayScale) private var displayScale
    @Environment(\.theme) private var theme
    @Binding var text: String
    var caps = false
    var onSubmit: () -> Void = {}
    /// A note rather than a code: how many lines it shows, growing to the upper bound.
    var lines: ClosedRange<Int>? = nil
    /// An email address: the email keyboard, AutoFill's address, no capitals.
    var email = false

    var body: some View {
        TextField("", text: $text, axis: lines == nil ? .horizontal : .vertical)
            .lineLimit(lines ?? 1...1)
            .font(.pixel(.ui, pointsPerPixel: px, displayScale: displayScale))
            .foregroundStyle(theme.cream)
            .textInputAutocapitalization(caps ? .characters : lines == nil ? .never : .sentences)
            .autocorrectionDisabled(lines == nil)
            .keyboardType(email ? .emailAddress : .default)
            .textContentType(email ? .emailAddress : nil)
            .pad(Space.row)
            .pixelPanel(fill: theme.raised)
            .onSubmit(onSubmit)
    }
}
