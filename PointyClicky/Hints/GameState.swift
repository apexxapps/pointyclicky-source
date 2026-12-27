// Android: hints/GameState.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import SwiftUI

/// What the engine can tell us about the player's situation, read on demand.
/// The hint matcher needs `room` and `inventory`; everything else sharpens it.
struct GameState {
    struct Object: Identifiable, Hashable {
        let id: Int
        let name: String
        let rect: CGRect        // game pixels; .null if unknown
        let state: Int
    }

    var room: Int = -1
    var roomName = ""
    var objects: [Object] = []
    var inventory: [String] = []
    var inventoryIds: [Int] = []            // the same items by the game's own object number
    var recentText: [String] = []
    var sentence = ""
    var inCutscene = false
    var vars: [String: Int] = [:]
    var raw: [Int] = []                     // every script variable by number, when the engine gives them
    var bits: [UInt8] = []                  // every bit variable (the game's on/off flags), 0 or 1
    var objectStates: [UInt8] = []          // every object's state (Queen: shown or hidden), by object number
    var owners: [UInt8] = []                // every object's owner, by object number
    var awards: [UInt8] = []                // Atlantis's Indy Quotient awards (string 30): 100 = not yet, 100 + points = awarded

    /// What a Book's `done_when.vars` or a path's `detect` can name: a named
    /// engine variable ("egoRoom"), a numbered one ("v213"), a variable's bits
    /// ("v106&8192": 1 when any of the mask's bits is set, 0 when none, as the
    /// game's own `Var[106] & 8192` tests it; apps after 1.9.1), a flag ("b513", where
    /// the reader puts the running edition's flags, `bits`), an object's state
    /// ("o810") or an object's owner ("w812"). A key the reader filled by name
    /// comes first: The Longest Journey's values are numbered by archive and
    /// record (v89900002), not kept in arrays.
    func value(of key: String) -> Int? {
        if let v = vars[key] { return v }
        if key.first == "v", let amp = key.firstIndex(of: "&"),
           let n = Int(key[key.index(after: key.startIndex)..<amp]), let mask = Int(key[key.index(after: amp)...]) {
            return n < raw.count ? (raw[n] & mask != 0 ? 1 : 0) : nil
        }
        guard let first = key.first, let n = Int(key.dropFirst()) else { return vars[key] }
        switch first {
        case "v": return n < raw.count ? raw[n] : nil
        case "b": return n < bits.count ? Int(bits[n]) : nil
        case "o": return n < objectStates.count ? Int(objectStates[n]) : nil
        case "w": return n < owners.count ? Int(owners[n]) : nil
        case "q": return n < awards.count ? Int(awards[n]) : nil
        default: return vars[key]
        }
    }

    /// Whether the player carries an item, by the game's own name: exact, or
    /// as whole words ("map" in "map piece"), never inside a word ("rat" is
    /// not in "pirate hat").
    func has(_ item: String) -> Bool {
        let n = item.lowercased().trimmingCharacters(in: .whitespaces)
        guard !n.isEmpty else { return false }
        let pattern = "(^|[^a-z0-9])" + NSRegularExpression.escapedPattern(for: n) + "($|[^a-z0-9])"
        return inventory.contains { name in
            let l = name.lowercased()
            return l == n || l.range(of: pattern, options: .regularExpression) != nil
        }
    }
}
