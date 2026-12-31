// Android: app/PointyClickyApp.kt, app/MainActivity.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// On a phone the interface is portrait, the games are landscape; a big screen turns any way (Orientation).
final class AppDelegate: NSObject, UIApplicationDelegate {
    /// What Orientation last allowed; until its first word, the shelves' (`Orientation.menus`).
    nonisolated(unsafe) static var orientationLock: UIInterfaceOrientationMask?

    func application(_ application: UIApplication,
                     supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        Self.orientationLock ?? MainActor.assumeIsolated { Orientation.menus }
    }

    /// A game download finished while the app was away (iOS may have relaunched
    /// it for this): Downloader calls back once its session has delivered everything.
    func application(_ application: UIApplication, handleEventsForBackgroundURLSession identifier: String,
                     completionHandler: @escaping () -> Void) {
        MainActor.assumeIsolated { Downloader.backgroundEvents(identifier, done: completionHandler) }
    }
}

/// The play screen lives in its own view controller that only allows landscape on a phone.
/// Presenting it is what makes iOS rotate; no requests after the fact.
final class PlayHostController<Content: View>: UIHostingController<Content> {
    var onDismiss: () -> Void = {}
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { Orientation.play }
    /// Island on the left when the screen first turns: a phone held portrait
    /// then sees the boot logo upright, and a clockwise turn lands it in play.
    /// A big screen stays the way it is held (upright, the Adventure Deck).
    override var preferredInterfaceOrientationForPresentation: UIInterfaceOrientation {
        Orientation.big ? (view.window?.windowScene ?? UIApplication.shared.connectedScenes.first as? UIWindowScene)?
            .effectiveGeometry.interfaceOrientation ?? .landscapeRight : .landscapeRight
    }
    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        if isBeingDismissed || presentingViewController == nil { onDismiss() }
    }
    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }
}

@MainActor
enum Orientation {
    /// A big screen (`PixelScale.isBig`, the screen's short side over the biggest phone's: an
    /// iPad, an opened iPhone Duo's inner screen) turns any way, in play and on the shelves: there
    /// the window's width, not the way up, picks the iPhone layout or the wide one, and play is the
    /// Adventure Deck upright, framed on its side (docs/ipad/PLAN.md). A phone (every iPhone, the
    /// closed Duo's cover) doesn't. The screen, not the device: a Duo is both, and changes with
    /// its fold (WindowWatch asks again, `refresh`).
    /// The open hinge counts on its own: as the hinge reports, the screen can still say the cover's
    /// size (the studio's test, 16 Dec 2026: play stayed the phone's landscape-right on the open Duo).
    static var big: Bool {
        if Fold.shared.open { return true }
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return false }
        return PixelScale.isBig(scene.screen.bounds.size) || PixelScale.isBig(scene.keyWindow?.bounds.size ?? .zero)
    }

    /// Play on a phone is one way round only: Dynamic Island on the left, so it never
    /// sits over the menu, which folds down from the top right.
    static var play: UIInterfaceOrientationMask { big ? .all : .landscapeRight }

    /// The shelf is portrait on a phone.
    static var menus: UIInterfaceOrientationMask { big ? .all : .portrait }

    /// The play screen is up (from `present` until `dismissPlay`).
    private static var playing = false

    /// Presenting the play screen turned the screen: the way up it found isn't one play allows
    /// (a phone's portrait shelf into landscape play). A big screen allows every way, so it never
    /// turns. The boot logo swings only then (BootScreen): nothing turns when the device hasn't.
    private(set) static var playTurned = false

    /// The screen may have changed under the app (a Duo folded or unfolded, WindowWatch): if what
    /// it allows now differs, the controllers are told and the turn asked for, at once, in play
    /// or on the shelves. iOS asks again by itself only when the app comes back to the front.
    static func refresh() {
        let mask = playing ? play : menus
        if mask != AppDelegate.orientationLock { lock(mask) }
    }

    /// The controller on top of everything: what a full screen is presented from.
    static var top: UIViewController? {
        var top = (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.keyWindow?.rootViewController
        while let next = top?.presentedViewController { top = next }
        return top
    }

    /// Presents `content` full screen in landscape (a big screen: any way), from whatever is on top.
    static func present<V: View>(_ content: V, onDismissed: @escaping () -> Void = {}) {
        guard let top else { return }
        let host = PlayHostController(rootView: content)
        host.modalPresentationStyle = .fullScreen
        host.view.backgroundColor = UIColor(Theme.app.ink)
        playing = true
        let before = (top.view.window?.windowScene ?? UIApplication.shared.connectedScenes.first as? UIWindowScene)?
            .effectiveGeometry.interfaceOrientation ?? .unknown
        playTurned = before != .unknown && !play.contains(UIInterfaceOrientationMask(rawValue: 1 << UInt(before.rawValue)))
        AppDelegate.orientationLock = play                // the delegate's mask must include the controller's
        // No animation in or out (15 Nov 2026: "that would never have happened in the 90s"):
        // the game is there, and when you leave it, it's gone.
        top.present(host, animated: false)
        host.onDismiss = onDismissed
    }

    /// Dismisses the play screen and lets the shelf go back to portrait (a phone).
    static func dismissPlay() {
        guard let top else { return }
        playing = false
        LastSession.left()                                 // a clean leave: the next launch says nothing of it (Diagnostics)
        CrashCatch.left()                                  // and no load is under way (CrashCatch)
        AppDelegate.orientationLock = menus
        top.dismiss(animated: false) { lock(menus) }
    }

    /// Turns the screen to `mask`. Order matters: the controllers are told
    /// their allowed orientations changed FIRST, then the turn is asked for.
    /// The other way round, iOS checks the request against the old answer
    /// (landscape only, straight after play) and refuses it, which left the
    /// shelf sideways after quitting a game.
    static func lock(_ mask: UIInterfaceOrientationMask) {
        AppDelegate.orientationLock = mask
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        // The play screen is a presented controller; the topmost one must be told too.
        var vc = scene.keyWindow?.rootViewController
        vc?.setNeedsUpdateOfSupportedInterfaceOrientations()
        while let next = vc?.presentedViewController { vc = next; vc?.setNeedsUpdateOfSupportedInterfaceOrientations() }
        // A turn is asked for only when the screen is the wrong way for the mask (a phone leaving
        // play). A big screen allows every way, so it never asks: iPadOS 26 and later refuse any
        // programmatic turn in a resizable window, and the request was only ever noise there (XB5732).
        let now = scene.effectiveGeometry.interfaceOrientation
        guard now == .unknown || !mask.contains(UIInterfaceOrientationMask(rawValue: 1 << UInt(now.rawValue))) else { return }
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { error in
            AppLog.note("orientation: turn refused: %@", error.localizedDescription)
        }
    }
}

@main
struct PointyClickyApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var library: Library

    init() {
        CastProtocol.holdStandardStreams()   // before any socket: the cast's stream (TVCast)
        AppLog.start()             // the bridge's lines kept from the first moment (a problem report reads them)
        Diagnostics.start()        // how the last run ended (its marker, MetricKit), and memory, heat and power watched from here
        Paths.prepare()            // before anything reads Documents (the log and Diagnostics above touch only Caches and Application Support): older versions' Documents moved in
        HoldAction.noteLaunch()    // had this phone run 1.9.1 or later: judged before Controls is written, the line below
        ControlsSetting.settle()   // 1.9.0's first launch: Direct Touch for a new player, the Trackpad for one who knew it (before anything else leaves its mark)
        Installer.sweepStaging()   // half-finished imports from last time
        Paths.emptyOldTrash()      // resets more than a week old
        _ = Plus.shared            // listen for App Store transactions from the first moment
        Sfx.preload()
        SoundSetting.moveToFiveSteps()   // 1.6.5's six-level mixer to the five levels of every stepped control
        let library = Library()
        _library = State(initialValue: library)
        Downloader.shared.start(library: library)   // downloads iOS still holds from before a relaunch show again; finished ones are filed
        MT32Harvest.shared.attach(library)          // the games it looks through and tidies, from the first moment
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .appEnvironment(library)
        }
    }
}
