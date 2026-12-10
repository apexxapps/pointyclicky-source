// Android: none (the iPhone Duo is Apple's; a foldable Android phone reaches play through Twin, later)
import SwiftUI
import UIKit

/// The iPhone Duo's hinge (iOS 27.1), read only for play upright (the Adventure Deck): when
/// there is a hinge and the inner screen is in use, the fold runs across the middle of the
/// upright window, and the deck's 50/50 split keeps a wider band clear there
/// (`Wide.foldBand`; docs/ipad/PLAN.md, step 8). Flat on a table or stood up like a laptop
/// (`partiallyOpen`), the layout is the same: the game in the upper half, the deck in the
/// lower. Every iPad and every other iPhone has no hinge, and nothing changes.
///
/// UIHinge says only its status and angle: no API (UIKit's UIHinge and UIHingeInteraction,
/// SwiftUI's DeviceHinge, the device type's profile) gives the fold's geometry, so its band is
/// the Duo's own constant, centred on the window's middle, where the fold is.
@MainActor @Observable
final class Fold {
    static let shared = Fold()
    /// The inner screen is open, some or all of the way: the fold is across the window.
    private(set) var open = false

    private init() {}

    /// Whether the inner screen is in use, decided where the hinge's status is in hand (HingeWatcher).
    fileprivate func update(_ now: Bool) {
        if now != open { open = now }
    }
}

/// Listens to the hinge for the view it's put behind (UIHingeInteraction needs a view in a
/// window; it reports the hinge as it is once added, then each change).
struct HingeWatcher: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        if #available(iOS 27.1, *) {
            view.addInteraction(UIHingeInteraction { _, update in
                // Partly or fully open: the inner screen (closed is the cover, a phone; unknown, no hinge).
                let open = switch update.hinge?.status {
                case .partiallyOpen, .fullyOpen: true
                default: false
                }
                Fold.shared.update(open)
            })
        }
        return view
    }
    func updateUIView(_ uiView: UIView, context: Context) {}
}
