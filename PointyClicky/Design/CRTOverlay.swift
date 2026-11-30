// Android: design/CRTOverlay.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Subtle phosphor: a faint line on every game row plus a gentle vignette.
/// Drawn, not shaded, so it needs no Metal toolchain and costs nothing.
struct CRTOverlay: View {
    let lineHeight: CGFloat     // points per game row

    var body: some View {
        ZStack {
            Canvas(opaque: false, rendersAsynchronously: true) { ctx, size in
                var y: CGFloat = 0
                while y < size.height {
                    ctx.fill(Path(CGRect(x: 0, y: y, width: size.width, height: 1)), with: .color(.black.opacity(0.18)))
                    y += lineHeight
                }
            }
            RadialGradient(colors: [.clear, .black.opacity(0.28)], center: .center, startRadius: 0, endRadius: 420)
        }
        .allowsHitTesting(false)
    }
}
