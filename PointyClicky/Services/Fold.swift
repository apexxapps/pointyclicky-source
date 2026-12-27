// Android: none (the iPhone Duo is Apple's; a foldable Android phone reaches play through Twin, later)
import SwiftUI
import UIKit

/// The iPhone Duo's hinge (iOS 27.1), read for two things. Play upright (the Adventure Deck):
/// when there is a hinge and the inner screen is in use, the fold runs across the middle of the
/// upright window, and the deck's 50/50 split keeps a wider band clear there
/// (`Wide.foldBand`; docs/ipad/PLAN.md, step 8). Flat on a table or stood up like a laptop
/// (`partiallyOpen`), the layout is the same: the game in the upper half, the deck in the
/// lower. And the way up: a fold or an unfold asks Orientation again (`Orientation.refresh`),
/// as the window's change of size does (WindowWatch). Every iPad and every other iPhone has no
/// hinge, and nothing changes.
///
/// UIHinge says only its status and angle: no API (UIKit's UIHinge and UIHingeInteraction,
/// SwiftUI's DeviceHinge, the device type's profile) gives the fold's geometry, so its band is
/// the Duo's own constant, centred on the window's middle, where the fold is.
@MainActor @Observable
final class Fold {
    static let shared = Fold()
    /// The inner screen is open, some or all of the way: the fold is across the window.
    private(set) var open = false
    /// This device has a hinge at all (an iPhone Duo, folded or open): a notice's `device: duo`.
    private(set) var hinged = false

    private init() {}

    /// Whether the inner screen is in use, decided where the hinge's status is in hand (WindowWatcher).
    /// Part open like a laptop needs nothing of its own: held that way the device turns, and play
    /// upright is already the Adventure Deck (16 Dec 2026; iOS doesn't let a big screen's app
    /// lock its way up anyway).
    fileprivate func update(_ now: Bool, hinged: Bool) {
        if now != open { open = now }
        if hinged != self.hinged { self.hinged = hinged }
    }
}

/// Puts one WindowWatch in the window it's put into (RootView's background, from launch).
struct WindowWatcher: UIViewRepresentable {
    func makeUIView(context: Context) -> Installer { Installer() }
    func updateUIView(_ uiView: Installer, context: Context) {}

    final class Installer: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            isUserInteractionEnabled = false
            guard let window, !window.subviews.contains(where: { $0 is WindowWatch }) else { return }
            let watch = WindowWatch(frame: window.bounds)
            watch.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            window.insertSubview(watch, at: 0)
        }
    }
}

/// Lives in the window itself, behind everything, so it keeps watching while play is presented
/// over the shelves (a SwiftUI view leaves the window then). It listens to the hinge
/// (UIHingeInteraction reports the hinge as it is once added, then each change) and to the
/// window's size: an unfolded Duo's window moves from the cover to the inner screen, a bigger one.
/// Either asks Orientation again (Charlie, 16 Dec 2026: opening his Duo left the shelf
/// portrait on its side until he went to the Home Screen and back).
final class WindowWatch: UIView {
    private var size = CGSize.zero

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        if #available(iOS 27.1, *) {
            addInteraction(UIHingeInteraction { _, update in
                // Partly or fully open: the inner screen (closed is the cover, a phone; unknown, no hinge).
                let open = switch update.hinge?.status {
                case .partiallyOpen, .fullyOpen: true
                default: false
                }
                Fold.shared.update(open, hinged: update.hinge != nil)
                Orientation.refresh()
                // And once more when the screen has settled on its new size.
                Task { @MainActor in try? await Task.sleep(for: .milliseconds(400)); Orientation.refresh() }
            })
        }
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.size != size, bounds.width > 0 else { return }
        size = bounds.size
        Orientation.refresh()
    }
}
