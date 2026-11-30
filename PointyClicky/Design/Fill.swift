// Android: design/Fill.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// How much of something counted in whole steps (a bar's blocks, an icon's or
/// a cover's rows) a fill lights. Anything started shows: a sliver lights the
/// first step, so 1% never looks like nothing; 0 stays empty. The download bar,
/// the Library tab's icon and a cover coming in all ask here.
enum Fill {
    static func lit(of count: Int, fill: Double) -> Int {
        let f = fill.isFinite ? min(1, max(0, fill)) : 0
        return f > 0 ? max(1, Int((Double(count) * f).rounded(.down))) : 0
    }
}

extension View {
    /// A picture filling from the bottom up (a cover coming in, the Library
    /// tab's icon): `lit`, the coloured copy, laid over this one and shown
    /// `rows` pixels up from the bottom.
    func fillingFromBottom<Lit: View>(rows: Int, @ViewBuilder lit: () -> Lit) -> some View {
        modifier(FillingFromBottom(rows: rows, lit: lit()))
    }
}

private struct FillingFromBottom<Lit: View>: ViewModifier {
    @Environment(\.px) private var px
    let rows: Int
    let lit: Lit
    func body(content: Content) -> some View {
        content.overlay(alignment: .bottom) {
            lit.mask(alignment: .bottom) { Rectangle().frame(height: CGFloat(rows) * px) }
        }
    }
}
