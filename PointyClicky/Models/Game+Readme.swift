// Android: models/Game.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import os

extension Game {
    /// Read once per game: the game page draws it on every render.
    private static let readmes = OSAllocatedUnfairLock<[String: String?]>(initialState: [:])

    /// The readme a freeware game ships with (Resources/Games/<id>-readme.txt),
    /// its paragraphs joined so they wrap on a phone. The file itself is
    /// bundled untouched, as its licence asks.
    var readme: String? {
        if let hit = Self.readmes.withLock({ $0[id] }) { return hit }
        let text = Self.readReadme(id)
        Self.readmes.withLock { $0[id] = text }
        return text
    }

    private static func readReadme(_ id: String) -> String? {
        guard let url = Bundle.main.url(forResource: "\(id)-readme", withExtension: "txt"),
              let raw = try? String(contentsOf: url, encoding: .isoLatin1) else { return nil }
        // Rule lines (----, ****) end a paragraph; runs of spaces were column padding.
        var paras: [String] = [], cur: [String] = []
        for line in raw.replacingOccurrences(of: "\r", with: "").components(separatedBy: "\n") {
            let t = line.split(separator: " ", omittingEmptySubsequences: true).joined(separator: " ")
            if t.isEmpty || t.allSatisfy({ "*- ".contains($0) }) {
                if !cur.isEmpty { paras.append(cur.joined(separator: " ")); cur = [] }
            } else { cur.append(t) }
        }
        if !cur.isEmpty { paras.append(cur.joined(separator: " ")) }
        return paras.joined(separator: "\n\n")
    }
}
