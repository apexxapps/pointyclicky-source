// Android: play/ControlsGuide.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// How to play this game, drawn rather than told (15 Nov 2026): a
/// gesture icon or the game's own cursor, and a word or two. Designed per
/// game: only what the game uses, all of it, always in the same order (Grim:
/// walking, then the coat). Opened from the
/// play screen's bottom-left button (which can be hidden) and the pause menu.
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
        let groups = book.families[book.games[game.id] ?? "default"] ?? book.families["default"] ?? fallback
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

    /// The play screen's bottom-left button, shown unless the player hid it (the guide's own switch).
    static let buttonKey = "controlsButton"
}

/// The guide itself, over the game (the bottom-left button or the pause menu).
/// One layout for every game (15 Nov 2026): a row per part of the game,
/// its name, then its controls as chips (a picture and a word or two) that
/// flow on across the screen; the box for the corner button and Done share
/// the last line. A game with one part is one row; Grim is three.
struct ControlsSheet: View {
    @Environment(\.theme) private var theme
    /// A big screen: the guide at the reading size, its rows a little further apart.
    @Environment(\.bigScreen) private var reading
    let game: Game
    let done: () -> Void
    @AppStorage(ControlsGuide.buttonKey) private var showButton = true
    /// The column a row's pictures sit in, so every row's words start at one line.
    static let pictureColumn: CGFloat = 30

    var body: some View {
        Overlay(dismiss: done) { guide }
    }

    /// The guide's dialog: a size up over the game on a big screen (the modal sizing rule, `readingSize`).
    private var guide: some View {
        PixelDialog(title: "Controls", width: Space.wideDialog, footer: AnyView(
            PixelHStack(alignment: .center, spacing: Space.gap) {
                // The corner button, kept or hidden; the pause menu's Controls is always there.
                Button { showButton.toggle() } label: {
                    PixelHStack(alignment: .center, spacing: Space.gap) {
                        PixelCheckbox(on: $showButton, enabled: true)
                        PixelText("Show controls button during play", face: .small, color: theme.muted)
                    }
                }
                .buttonStyle(.plain)
                Spacer()
                PixelButton("Done", style: .primary, action: done)
            })) {
            // The parts side by side, sharing the width (a phone's play is on its side, a big
            // screen's wide, the deck as wide as the window); on a short screen they scroll, Done stays put.
            PixelHStack(alignment: .top, spacing: Space.panel) { columns }
        }
        // A size up over the game (upright, over the game in its half: PlayView.upstairs).
        .readingSize()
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
            .frame(maxWidth: .infinity, alignment: .topLeading)   // one part: the whole width; two: half each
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

