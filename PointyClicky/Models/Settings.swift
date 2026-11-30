import SwiftUI
import Observation

/// Nothing for a player to set here: the app has already decided (the
/// pointer is always the trackpad, see TouchLayer). `sounds` is a hidden
/// default so the screenshot tooling can mute the simulator.
@MainActor @Observable
final class Settings {
    let sounds: Bool

    private let defaults = UserDefaults.standard

    init() {
        sounds = defaults.object(forKey: "sounds") as? Bool ?? true
        Sfx.enabled = sounds
    }
}
