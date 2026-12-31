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
        /// Direct Touch's own rows (the second finger), under the part's others with their own heading,
        /// "Advanced controls", as on the intro card (TouchIntroCard). Never in the feed: set by `groups`.
        var advanced: [Row]? = nil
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
        /// Games whose controls changed with an engine patch this app carries, game → family, read
        /// in place of `games` (Tony's verbs stay open: tony_verbs_stay_open.patch, 1.9.0). An older
        /// app, without the patch, ignores it and keeps the words true for it.
        var patched: [String: String]? = nil
        /// The one grammar's words (1.9.1), and Direct Touch's own: one mapping for every game's rows,
        /// never a second copy of them. The feed's rows stay worded for the trackpad to 1.9.0, for older apps.
        var direct: DirectWords? = nil
        /// The families whose Hold action is Left hold by default (HoldAction, after 1.9.3): the coin's games and
        /// Myst. Older apps ignore it, and keep the one grammar's words.
        var flipped: [String]? = nil
    }

    /// How a row as the feed words it (the trackpad to 1.9.0: two fingers for the right button, a hold
    /// for the left) reads now. Both ways to play share one grammar from 1.9.1 (25 Dec 2026: hold
    /// right-clicks, tap then hold holds the button), so in both its gesture icons are swapped (`icons`:
    /// the two-finger tap is a hold, the hold a tap then hold) and the first of `words` its sentence
    /// holds rewritten (longest first in the file, so the most particular wins). `only` names the
    /// phrases of `words` that are Direct Touch's alone (a tap where you touch, a slide that clicks
    /// nothing), and `rows` are Direct Touch's too, added to the first part under its "Advanced
    /// controls" heading (the second finger). 1.9.0 read the whole mapping with Direct Touch alone, and
    /// ignores `only`. A row with neither icon nor words to change is true both ways (a tap on a
    /// thing, a double tap, a slide to the top). tools/feed/build.py stops on a row with a changed
    /// icon and no words for it.
    ///
    /// `flip` (HoldAction, after 1.9.3) is how a row reads in a game played flipped (Left hold), both ways to play:
    /// its `icons` and `words` are taken before the rest (the hold is the feed's hold again, the right
    /// button a tap then hold; a phrase written to itself stays as it is). Older apps ignore it.
    struct DirectWords: Decodable, Sendable {
        var icons: [String: [String]] = [:]
        var words: [[String]] = []
        var only: [String]? = nil      // an older feed has none (decoding needs it optional)
        var rows: [Row] = []
        var flip: Flip? = nil

        struct Flip: Decodable, Sendable {
            var icons: [String: [String]] = [:]
            var words: [[String]] = []
        }

        func row(_ r: Row, direct: Bool, flipped: Bool = false) -> Row {
            let flip = flipped ? flip : nil
            let icons = r.icons.map { $0.flatMap { flip?.icons[$0] ?? self.icons[$0] ?? [$0] } }
            let words = (flip?.words ?? []) + (direct ? words : words.filter { !(only ?? []).contains($0.first ?? "") })
            guard let pair = words.first(where: { $0.count == 2 && r.detail.contains($0[0]) }) else {
                return Row(icons: icons, image: r.image, action: r.action, detail: r.detail)
            }
            return Row(icons: icons, image: r.image, action: r.action, detail: r.detail.replacing(pair[0], with: pair[1], maxReplacements: 1))
        }
    }

    /// Before a feed has brought the book: what's true of every game, in what
    /// it does, never in mouse words.
    /// (Only ever the trackpad's: no game can be played before the feed, which brings Direct Touch's words.)
    static let fallback = [Group(title: "Play", rows: [
        Row(icons: ["g-slide"], action: "Point", detail: "Slide a finger anywhere to move the pointer."),
        Row(icons: ["g-tap"], action: "Act", detail: "Tap to act on what's under the pointer."),
    ])]

    /// This game's groups as the player plays: its family's, from the feed (content/controls.json),
    /// through the book's one mapping (DirectWords) for the one grammar, and with `direct` Direct Touch's own words and rows.
    /// With `flipped` (Hold action at Left hold), the book's flip words first.
    static func groups(for game: Game, direct: Bool, flipped: Bool = false) -> [Group] {
        guard let book = Catalog.controls else { return fallback }
        let family = family(of: game.id, in: book)
        let groups = (book.families[family] ?? book.families["default"] ?? fallback)
            + (book.extras?[game.id] ?? []).flatMap { book.families[$0] ?? [] }
        let words = book.direct
        let hero = book.heroes?[game.id]
        func name(_ r: Row) -> Row { Row(icons: r.icons, image: r.image, action: named(r.action, hero), detail: named(r.detail, hero)) }
        var out = groups.map { g in
            Group(title: named(g.title, hero), intro: g.intro.map { named($0, hero) },
                  rows: g.rows.map { words?.row(name($0), direct: direct, flipped: flipped) ?? name($0) })
        }
        // Direct Touch's own rows (the second finger), under the first part's, headed as on the intro card.
        if direct, let words, !out.isEmpty, !words.rows.isEmpty {
            out[0] = Group(title: out[0].title, intro: out[0].intro, rows: out[0].rows, advanced: words.rows.map(name))
        }
        return out
    }

    /// The family a game plays as: its patched one (this app carries the patch), else the feed's, else "default".
    private static func family(of game: String, in book: Book) -> String {
        book.patched?[game] ?? book.games[game] ?? "default"
    }

    /// The family a game plays as, from the feed (nil while there's none).
    static func family(_ game: String) -> String? { Catalog.controls.map { family(of: game, in: $0) } }

    /// The game's family plays flipped by default (the feed's `flipped`; HoldAction).
    static func flippedByDefault(_ game: String) -> Bool { flippedByDefaultKnown(game) ?? false }
    /// The same, or nil while no feed has said (one from before `flipped`, or none yet).
    static func flippedByDefaultKnown(_ game: String) -> Bool? {
        guard let book = Catalog.controls, let flipped = book.flipped else { return nil }
        return flipped.contains(family(of: game, in: book))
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
    @AppStorage(ControlsSetting.key) private var controls = ControlsSetting.trackpad
    /// Where the fingers are only ever a trackpad (the Adventure Deck's pad), whatever Controls says.
    var trackpadOnly = false
    /// This game's Hold action (HoldAction), watched so the rows follow its switch.
    @AppStorage private var flip: Bool
    init(game: Game, trackpadOnly: Bool = false) {
        self.game = game; self.trackpadOnly = trackpadOnly
        _flip = HoldActionSteps.stored(game.id)
    }
    private var groups: [ControlsGuide.Group] {
        ControlsGuide.groups(for: game, direct: !trackpadOnly && controls == ControlsSetting.direct,
                             flipped: HoldAction.leftButton(game.id, chosen: flip))
    }
    /// The column a row's pictures sit in, so every row's words start at one line.
    static let pictureColumn: CGFloat = 30
    /// The least a part may have beside another, in pixels: its pictures' column and a line of words.
    static let leastColumn: CGFloat = 100

    var body: some View {
        BesideOrStacked(parts: groups.count, least: Self.leastColumn) { columns }
    }

    private var columns: some View {
        ForEach(groups) { group in
            PixelVStack(alignment: .leading, spacing: reading ? Space.panel : Space.tight) {
                PixelText(group.title.uppercased(), face: .small, color: theme.amber)
                if let intro = group.intro {
                    PixelText(intro, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                }
                ForEach(group.rows, id: \.self) { ControlsGuideRow(row: $0) }
                if let advanced = group.advanced, !advanced.isEmpty {
                    PixelText(TouchIntroCard.advancedTitle.uppercased(), face: .small, color: theme.amber)
                    ForEach(advanced, id: \.self) { ControlsGuideRow(row: $0) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)   // one part: the whole width; beside: shared; stacked: each the whole
        }
    }
}

/// One of the guide's rows: its pictures in their column, the action, what it does. The guide's,
/// and Direct Touch's card on the shelf (TouchIntroCard).
struct ControlsGuideRow: View {
    @Environment(\.theme) private var theme
    let row: ControlsGuide.Row

    var body: some View {
        PixelHStack(alignment: .top, spacing: Space.gap) {
            PixelHStack(spacing: Space.line) {
                ForEach(row.pictures, id: \.self) { picture in
                    switch picture {
                    case .gesture(let icon): PixelIcon(icon, color: theme.cream)
                    // A game's cursor at the size it is in play, not blown up (15 Nov 2026).
                    case .image(let name): PixelImage(name, scale: 0.5)
                    }
                }
            }
            .pixels(width: ControlsGuideColumns.pictureColumn, alignment: .leading)
            PixelVStack(alignment: .leading, spacing: 0) {
                PixelText(row.action, face: .small, color: theme.cream)
                PixelText(row.detail, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

