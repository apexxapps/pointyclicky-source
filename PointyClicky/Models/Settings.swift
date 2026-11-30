// Android: (no file of its own: nothing here is a player's to set; the hidden `sounds` default is for iOS's screenshot tooling, and services/Sfx.kt's `enabled` is never switched off)
import SwiftUI
import Observation

/// Nothing for a player to set here: the app has already decided (the
/// pointer is always the trackpad, see TouchLayer). The one thing Setup does
/// let a player set, the preferred game language, is GOGAccount.preferred. `sounds` is a hidden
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
