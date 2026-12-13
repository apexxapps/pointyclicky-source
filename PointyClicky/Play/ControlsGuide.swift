// Android: play/ControlsGuide.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// How to play this game, drawn rather than told (15 Nov 2026): a
/// gesture icon or the game's own cursor, and a word or two. Designed per
/// game: only what the game uses, all of it, always in the same order (Grim:
/// walking, then the coat). The in-game Settings' Controls tab
/// (InGameSettings), from the play screen's cog.
enum ControlsGuide {
    /// A row's picture: one of the app's gesture icons (tools/art.py, tinted)
    /// or a picture in full colour (a game's cursor).
    enum Picture: Hashable { case gesture(String), image(String) }

    /// An action, how it's done, and what it does: the action first, the
    /// glyphs as the shortcut for anyone who knows (15 Nov 2026: a new
    /// player needs the sentence).
    struct Row: Hashable, Decodable, Sendable {
        var icons: [String]? = nil       // optional: a cursor row has only an image
        var image: String? = nil
        let action: String
        let detail: String
        var pictures: [Picture] { (icons ?? []).map(Picture.gesture) + (image.map { [.image($0)] } ?? []) }
    }

    struct Group: Identifiable, Decodable, Sendable {
        let title: String
        var intro: String? = nil
        let rows: [Row]
        var id: String { title }
    }

    /// content/controls.json, as the feed carries it: each family's layout
    /// once, and the family each game plays as ("default" for the rest).
    struct Book: Decodable, Sendable {
        let families: [String: [Group]]
        let games: [String: String]
        /// Sections a game adds after its family's, by name from `families` (the fist fights'
        /// "fight": Last Crusade and Fate of Atlantis). Older apps ignore it.
        var extras: [String: [String]]? = nil
        /// Who you play (15 Nov 2026: "walk Indy there"): the name {hero|fallback} becomes.
        var heroes: [String: String]? = nil
    }

    /// Before a feed has brought the book: what's true of every game, in what
    /// it does, never in mouse words.
    static let fallback = [Group(title: "Play", rows: [
        Row(icons: ["g-slide"], action: "Point", detail: "Slide a finger anywhere to move the pointer."),
        Row(icons: ["g-tap"], action: "Act", detail: "Tap to act on what's under the pointer."),
    ])]

    /// This game's groups: its family's, from the feed (content/controls.json).
    static func groups(for game: Game) -> [Group] {
        guard let book = Catalog.controls else { return fallback }
        let groups = (book.families[book.games[game.id] ?? "default"] ?? book.families["default"] ?? fallback)
            + (book.extras?[game.id] ?? []).flatMap { book.families[$0] ?? [] }
        let hero = book.heroes?[game.id]
        return groups.map { g in
            Group(title: named(g.title, hero), intro: g.intro.map { named($0, hero) },
                  rows: g.rows.map { Row(icons: $0.icons, image: $0.image, action: named($0.action, hero), detail: named($0.detail, hero)) })
        }
    }

    /// `{hero|fallback}` as the hero's name, or the fallback for a game without one ("walk  there" closes up).
    private static func named(_ text: String, _ hero: String?) -> String {
        guard text.contains("{hero") else { return text }
        let out = text.replacing(/\{hero\|([^}]*)\}/) { hero ?? String($0.1) }
        return out.replacing("  ", with: " ")
    }
}

/// The guide itself, the Settings' Controls tab (InGameSettings). One layout for every game
/// (15 Nov 2026): a column per part of the game, its name, then its controls (a picture
/// and a word or two, and what it does). A game with one part is one column; Grim is three,
/// side by side, sharing the width. The rule (13 Dec 2026): parts sit side by side only while each
/// gets `leastColumn`; where the room is narrower (an iPad's side panel) they stack, one under another.
struct ControlsGuideColumns: View {
    @Environment(\.theme) private var theme
    /// A big screen: its rows a little further apart.
    @Environment(\.bigScreen) private var reading
    let game: Game
    /// The column a row's pictures sit in, so every row's words start at one line.
    static let pictureColumn: CGFloat = 30
    /// The least a part may have beside another, in pixels: its pictures' column and a line of words.
    static let leastColumn: CGFloat = 100

    var body: some View {
        BesideOrStacked(parts: ControlsGuide.groups(for: game).count, least: Self.leastColumn) { columns }
    }

    private var columns: some View {
        ForEach(ControlsGuide.groups(for: game)) { group in
            PixelVStack(alignment: .leading, spacing: reading ? Space.panel : Space.tight) {
                PixelText(group.title.uppercased(), face: .small, color: theme.amber)
                if let intro = group.intro {
                    PixelText(intro, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                }
                ForEach(group.rows, id: \.self) { row($0) }
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)   // one part: the whole width; beside: shared; stacked: each the whole
        }
    }

    private func row(_ r: ControlsGuide.Row) -> some View {
        PixelHStack(alignment: .top, spacing: Space.gap) {
            PixelHStack(spacing: Space.line) {
                ForEach(r.pictures, id: \.self) { picture in
                    switch picture {
                    case .gesture(let icon): PixelIcon(icon, color: theme.cream)
                    // A game's cursor at the size it is in play, not blown up (15 Nov 2026).
                    case .image(let name): PixelImage(name, scale: 0.5)
                    }
                }
            }
            .pixels(width: Self.pictureColumn, alignment: .leading)
            PixelVStack(alignment: .leading, spacing: 0) {
                PixelText(r.action, face: .small, color: theme.cream)
                PixelText(r.detail, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

