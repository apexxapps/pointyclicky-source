// Android: services/ScummVMDetection.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// ScummVM's own game detection, for the installer: which games the files in
/// each folder are, by their contents, and which copy of each (the variant,
/// platform and language ScummVM's detection tables name). Blocking, so call
/// it off the main thread (the installer unpacks on a background task); the
/// bridge itself runs on the main thread and the engine queue.
enum ScummVMDetection {
    private final class Box: @unchecked Sendable { var found: [[[String: String]]] = []; var asked = false }

    nonisolated static func detect(_ folders: [URL]) -> [[DetectedCopy]] {
        guard !folders.isEmpty, !Thread.isMainThread else { return folders.map { _ in [] } }
        let box = Box(), done = DispatchSemaphore(value: 0)
        let paths = folders.map(\.path)
        DispatchQueue.main.async {
            PTScummVM.shared.detectGames(in: paths) { found in box.found = found; done.signal() }
        }
        guard done.wait(timeout: .now() + 60) == .success, box.found.count == folders.count else {
            AppLog.note("detect: ScummVM's detection didn't answer; file names only")
            return folders.map { _ in [] }
        }
        return box.found.map { $0.map(DetectedCopy.init) }
    }

    /// The copies of `gameID` ScummVM's detection finds in `folder`, as a start would look for it
    /// (`-p <folder> <id>`): empty when it finds none, so the game could never start; nil when it
    /// can't be asked now (a game is running: the engine's singletons are busy; or it didn't
    /// answer). Blocking: never on the main thread.
    nonisolated static func copies(of gameID: String, in folder: URL) -> [DetectedCopy]? {
        guard !Thread.isMainThread else { return nil }
        let box = Box(), done = DispatchSemaphore(value: 0)
        DispatchQueue.main.async {
            // Checked on the main thread, as the bridge checks it: a running session answers nothing.
            guard !PTScummVM.shared.isRunning else { done.signal(); return }
            box.asked = true
            PTScummVM.shared.detectGames(in: [folder.path]) { found in box.found = found; done.signal() }
        }
        guard done.wait(timeout: .now() + 60) == .success, box.asked, box.found.count == 1 else { return nil }
        let bare = gameID.split(separator: ":").last.map(String.init) ?? gameID
        return box.found[0].filter { $0["game"] == bare }.map(DetectedCopy.init)
    }
}
