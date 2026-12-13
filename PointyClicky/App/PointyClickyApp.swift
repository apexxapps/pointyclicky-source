// Android: app/PointyClickyApp.kt, app/MainActivity.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The interface is portrait, the games are landscape. That's it.
final class AppDelegate: NSObject, UIApplicationDelegate {
    nonisolated(unsafe) static var orientationLock: UIInterfaceOrientationMask = Orientation.menus

    func application(_ application: UIApplication,
                     supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        Self.orientationLock
    }

    /// A game download finished while the app was away (iOS may have relaunched
    /// it for this): Downloader calls back once its session has delivered everything.
    func application(_ application: UIApplication, handleEventsForBackgroundURLSession identifier: String,
                     completionHandler: @escaping () -> Void) {
        MainActor.assumeIsolated { Downloader.backgroundEvents(identifier, done: completionHandler) }
    }
}

/// The play screen lives in its own view controller that only allows landscape.
/// Presenting it is what makes iOS rotate; no requests after the fact.
final class PlayHostController<Content: View>: UIHostingController<Content> {
    var onDismiss: () -> Void = {}
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { Orientation.play }
    /// Island on the left when the screen first turns: a phone held portrait
    /// then sees the boot logo upright, and a clockwise turn lands it in play.
    override var preferredInterfaceOrientationForPresentation: UIInterfaceOrientation { .landscapeRight }
    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        if isBeingDismissed || presentingViewController == nil { onDismiss() }
    }
    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }
}

enum Orientation {
    /// Play is one way round only: Dynamic Island on the left, so it never
    /// sits over the menu, which folds down from the top right.
    static let play: UIInterfaceOrientationMask = .landscapeRight

    /// The shelf is portrait on an iPhone. On an iPad it turns any way: there the
    /// window's width, not the way up, picks the iPhone layout or the wide one
    /// (docs/ipad/PLAN.md); how the device turns is the one thing that asks which it is.
    static let menus: UIInterfaceOrientationMask = UIDevice.current.userInterfaceIdiom == .pad ? .all : .portrait

    /// Presents `content` full screen in landscape, from whatever is on top.
    @MainActor
    static func present<V: View>(_ content: V, onDismissed: @escaping () -> Void = {}) {
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene,
              var top = scene.keyWindow?.rootViewController else { return }
        while let next = top.presentedViewController { top = next }
        let host = PlayHostController(rootView: content)
        host.modalPresentationStyle = .fullScreen
        host.view.backgroundColor = UIColor(Theme.app.ink)
        AppDelegate.orientationLock = play                // the delegate's mask must include the controller's
        // No animation in or out (15 Nov 2026: "that would never have happened in the 90s"):
        // the game is there, and when you leave it, it's gone.
        top.present(host, animated: false)
        host.onDismiss = onDismissed
    }

    /// Dismisses the play screen and lets the shelf go back to portrait.
    @MainActor
    static func dismissPlay() {
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene,
              var top = scene.keyWindow?.rootViewController else { return }
        while let next = top.presentedViewController { top = next }
        AppDelegate.orientationLock = menus
        top.dismiss(animated: false) { lock(menus) }
    }

    /// Turns the screen to `mask`. Order matters: the controllers are told
    /// their allowed orientations changed FIRST, then the turn is asked for.
    /// The other way round, iOS checks the request against the old answer
    /// (landscape only, straight after play) and refuses it, which left the
    /// shelf sideways after quitting a game.
    @MainActor
    static func lock(_ mask: UIInterfaceOrientationMask) {
        AppDelegate.orientationLock = mask
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        // The play screen is a presented controller; the topmost one must be told too.
        var vc = scene.keyWindow?.rootViewController
        vc?.setNeedsUpdateOfSupportedInterfaceOrientations()
        while let next = vc?.presentedViewController { vc = next; vc?.setNeedsUpdateOfSupportedInterfaceOrientations() }
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { error in
            NSLog("orientation: turn refused: %@", error.localizedDescription)
        }
    }
}

@main
struct PointyClickyApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var library: Library

    init() {
        Paths.prepare()            // first: older versions' Documents moved in, before anything reads it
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
