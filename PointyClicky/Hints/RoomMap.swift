// Android: hints/SaveStory.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// A game's room map, from the server (content/maps/<game>.json): which of its
/// rooms count towards finishing it. Most games are `total` rooms minus a
/// `skip` list (title cards, close-ups, test rooms); a game with routes adds
/// `paths`, each with its own extra skips (the other routes' rooms). Reaching
/// an `end` room is finishing.
struct RoomMap: Codable, ShelfItem {
    struct Path: Codable { let skip: [Int] }
    let game: String
    let total: Int
    let skip: [Int]
    let end: [Int]
    var paths: [String: Path]? = nil

    /// How far through, from the rooms a playthrough has visited: the route
    /// it's furthest along. Only an ending room makes it whole.
    func progress(visited: Set<Int>) -> Double {
        if !visited.isDisjoint(with: end) { return 1 }
        let common = Set(skip)
        let routes = paths.map { $0.values.map { common.union($0.skip) } } ?? [common]
        let best = routes.map { skipped -> Double in
            let counted = total - skipped.count
            return counted > 0 ? Double(visited.subtracting(skipped).count) / Double(counted) : 0
        }.max() ?? 0
        return min(best, 0.99)
    }
}
