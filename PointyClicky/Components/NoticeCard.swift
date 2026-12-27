// Android: components/NoticeCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The noticeboard's words that are ours, not the board's (docs/NOTICES.md): through the copy editor.
enum NoticeWords {
    static let studio = "From the studio"
    /// Held together (no-break spaces): it fits a phone's card on one line, and never breaks at the dot.
    static let updateReadyAlone = "Update ready"
    static func updateReady(_ version: String) -> String {
        updateReadyAlone.replacingOccurrences(of: " ", with: "\u{00A0}") + "\u{00A0}·\u{00A0}\(version)"
    }
    static func updateTo(_ version: String) -> String { "Update to \(version)" }
    /// Android's alone: Google Play's flexible update has downloaded (kept here, the one words table Twin ports).
    static let restart = "Restart to update"
}

/// How a notice's card is drawn (docs/NOTICES.md, "Where the card goes"): one form for each column,
/// always above Playing now (26 Dec 2026: notices are rare, so one look beats keeping
/// Continue on the first screen).
enum NoticeForm: Equatable {
    /// A phone's column: heading and ✕, the words in their sunken well (a cover beside them), the
    /// buttons under it on the right.
    case full
    /// A wide column (the regular and wide layouts): Playing now's width, shallow: the cover on the
    /// left; beside it the heading and ✕ on one line, over the words (kept to `NoticeRules.lines`)
    /// with the buttons on their right, on one line.
    case wide
}

/// A notice on Home (docs/NOTICES.md; the wireframe, docs/wireframes/notices/round1.html): a card
/// in Home's flow, never an overlay. The studio's in amber, headed "From the studio"; the update in
/// cyan, headed "Update ready · <version>", so neither is taken for the other: the colour says
/// which, so the heading has no icon (one line on a phone). Its heading, a ✕ where the board allows
/// it, the words (a game's small cover beside them, if the board names one), and the board's one or
/// two buttons, drawn in one of two forms (NoticeForm). Words the wide form cut short open the whole
/// notice as its sheet when tapped (`whole`).
struct NoticeCardView: View {
    @Environment(\.theme) private var theme
    let card: NoticeCard
    var form: NoticeForm = .full
    let press: (BoardButton) -> Void
    /// The whole notice as its sheet: the words, cut short by a form, tapped.
    var whole: () -> Void = {}
    /// The words' height kept short and in full, measured: they differ when the form cut them.
    @State private var shown: CGFloat = 0
    @State private var all: CGFloat = 0

    private var update: Bool { if case .update = card { true } else { false } }
    private var cut: Bool { all > shown + 1 }

    var body: some View {
        Group {
            switch form {
            case .full:
                PixelVStack(alignment: .leading, spacing: Space.row) {
                    headingRow
                    well
                    PixelHStack(spacing: Space.gap) { Spacer(); buttons }
                }
            case .wide:
                // The heading and ✕ over the rest, so the heading keeps its one line in the narrowest
                // column (an iPad on its side, the opened Duo).
                PixelHStack(spacing: Space.panel) {
                    if let game = coverGame { PixelImage(game.smallCover).pixelShadow(depth: 1) }
                    PixelVStack(alignment: .leading, spacing: Space.tight) {
                        headingRow
                        PixelHStack(spacing: Space.panel) {
                            shortWords.frame(maxWidth: .infinity, alignment: .leading)
                            buttons
                        }
                    }
                }
            }
        }
        .pad(Space.panel)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pixelPanel(fill: update ? Palette.updatePanel : theme.raised, light: update ? Palette.updateLight : nil)
        .pixelShadow(depth: 2)
    }

    private var heading: String {
        switch card {
        case .update(let version, _): NoticeWords.updateReady(version)
        case .studio: NoticeWords.studio
        }
    }

    private var headingText: some View {
        PixelText(heading.uppercased(), face: .display, color: update ? theme.cyan : theme.amber)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityLabel(heading.replacingOccurrences(of: "·", with: ","))   // never read as "dot"
    }

    private var headingRow: some View {
        PixelHStack(spacing: Space.gap) {
            headingText
            Spacer()
            if card.closable { closeButton }
        }
    }

    private var closeButton: some View {
        CloseButton(color: theme.muted, outside: false) { press(BoardButton(label: BoardText("✕"), action: .close)) }
    }

    /// The board's one or two buttons: the last is the way on (amber), one before it the way out (raised).
    private var buttons: some View {
        PixelHStack(spacing: Space.gap) {
            ForEach(Array(card.buttons.enumerated()), id: \.offset) { i, b in
                PixelButton(b.label.said, icon: icon(b.action), style: i == card.buttons.count - 1 ? .primary : .secondary) { press(b) }
                    .pairedHeight()
            }
        }
        .fixedSize()
    }

    private var coverGame: Game? {
        if case .studio(let n) = card, let id = n.cover { Catalog.game(id) } else { nil }
    }

    /// The full form's words in their sunken well, a game's small cover beside them.
    private var well: some View {
        PixelHStack(alignment: .top, spacing: Space.panel) {
            if let game = coverGame { PixelImage(game.smallCover).pixelShadow(depth: 1) }
            words(short: false).frame(maxWidth: .infinity, alignment: .leading)
        }
        .pad(.vertical, Space.row)
        .pad(.horizontal, Space.panel)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pixelPanel(fill: update ? Palette.updateWell : theme.panel, pressed: true)
    }

    /// The wide form's words, kept short; cut, a tap opens the whole notice.
    private var shortWords: some View {
        Button { Sfx.play(.tap); whole() } label: {
            words(short: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { shown = $0 }
                .background(alignment: .topLeading) {
                    words(short: false).hidden()
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { all = $0 }
                }
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .allowsHitTesting(cut)
        .accessibilityAddTraits(cut ? .isButton : [])
    }

    /// The words: the studio's message, or the update's lines from its What's New. Short, at most
    /// `NoticeRules.lines` lines in all (the update's first lines, one line each).
    @ViewBuilder private func words(short: Bool) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            switch card {
            case .studio(let n):
                PixelText(n.text.said, color: theme.cream)
                    .lineLimit(short ? NoticeRules.lines : nil)
                    .fixedSize(horizontal: false, vertical: true)
            case .update(_, let latest):
                let notes = (latest.notes ?? []).prefix(short ? NoticeRules.lines : NoticeRules.notes)
                ForEach(Array(notes.enumerated()), id: \.offset) { _, line in
                    PixelHStack(alignment: .top, spacing: Space.gap) {
                        PixelText("·", color: theme.cyan)
                        PixelText(line.said, color: theme.cream)
                            .lineLimit(short ? 1 : nil)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func icon(_ action: BoardAction) -> String? {
        switch action {
        case .update: "download"
        case .url, .walkthrough, .gog, .whatsNew: "external"
        case .play: "play"
        default: nil
        }
    }
}

extension NoticeCard {
    /// The whole notice as its sheet (the `more` sheet's look), for words a form cut short: the
    /// heading, every word, the cover, and the card's own buttons, which answer it as the card's do.
    var whole: BoardSheet {
        switch self {
        case .update(let version, let latest):
            BoardSheet(title: BoardText(NoticeWords.updateReady(version)), text: Array((latest.notes ?? []).prefix(NoticeRules.notes)), buttons: buttons)
        case .studio(let n):
            BoardSheet(title: BoardText(NoticeWords.studio), text: [n.text], cover: n.cover, buttons: buttons)
        }
    }
}

/// The numbers the notices keep to.
enum NoticeRules {
    /// The update card's lines from its What's New: two or three.
    static let notes = 3
    /// The wide form's words: at most this many lines (the rest a tap away).
    static let lines = 2
}

/// Home's notice, above Playing now (docs/NOTICES.md, "Where the card goes"): a phone's column
/// the full form; a wide column the wide form, Playing now's card's width, on its left edge.
struct NoticeSlot: View {
    @Environment(\.layout) private var layout
    let card: NoticeCard
    /// Playing now's card's width, measured (a wide column's card has it).
    let width: CGFloat
    let press: (BoardButton) -> Void
    let whole: () -> Void
    /// Once the card is drawn (a DEBUG build's log and `-board-press`).
    var shown: (() async -> Void)? = nil

    var body: some View {
        let wide = layout != .compact
        NoticeCardView(card: card, form: wide ? .wide : .full, press: press, whole: whole)
            .frame(width: wide && width > 0 ? width : nil)
            .frame(maxWidth: .infinity, alignment: .leading)
            .task(id: "\(card)") { await shown?() }
    }
}

/// A `more` sheet (docs/NOTICES.md): the scrolling sheet (OverlayKind.sheet), so the overlays law
/// holds. Its title, a game's cover if named, a few short paragraphs, and its own one or two buttons
/// in the sheet's fixed bar. The ✕ only closes the sheet: the card stays until a button answers it.
struct NoticeSheet: View {
    @Environment(\.theme) private var theme
    let sheet: BoardSheet
    let press: (BoardButton) -> Void
    let close: () -> Void

    var body: some View {
        Overlay {
            PixelDialog(title: sheet.title?.said ?? NoticeWords.studio, kind: .sheet, footer: AnyView(buttons), close: close) {
                PixelVStack(alignment: .leading, spacing: Space.header) {
                    if let id = sheet.cover, let game = Catalog.game(id) {
                        PixelImage(game.cover).pixelShadow(depth: 1).frame(maxWidth: .infinity)
                    }
                    ForEach(Array(sheet.text.enumerated()), id: \.offset) { _, p in
                        PixelText(p.said, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }

    private var buttons: some View {
        PixelHStack(spacing: Space.gap) {
            let all = sheet.buttons ?? []
            ForEach(Array(all.enumerated()), id: \.offset) { i, b in
                PixelButton(b.label.said, style: i == all.count - 1 ? .primary : .secondary, fullWidth: true) { press(b) }
                    .pairedHeight()
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// Setup › About's row while this phone is behind the store (docs/NOTICES.md): cyan, "Update to
/// X.Y.Z ›", under Version. It can't be put aside; it goes once the phone is up to date.
struct UpdateRow: View {
    @Environment(\.theme) private var theme
    let version: String
    let action: () -> Void

    var body: some View {
        Button { Sfx.play(.tap); action() } label: {
            PixelHStack(spacing: Space.row) {
                PixelIcon("download", color: theme.cyan)
                PixelText(NoticeWords.updateTo(version), color: theme.cyan)
                Spacer()
                PixelIcon("chevron-right", color: theme.cyan)
            }
            .pad(Space.row)
            .tapRow()
            .pixelPanel(fill: Palette.updatePanel, light: Palette.updateLight)
        }
        .buttonStyle(.plain)
    }
}

/// The amber pip on Setup's gear while this phone is behind the store (docs/NOTICES.md): it can't
/// be put aside; it goes once the phone is up to date.
struct UpdatePip: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let on: Bool
    /// The pip's side, in pixels.
    private static let size: CGFloat = 4

    func body(content: Content) -> some View {
        content.overlay(alignment: .topLeading) {
            if on {
                Rectangle().fill(theme.amber)
                    .frame(width: px * Self.size, height: px * Self.size)
                    .pixelShadow(theme.edgeDark, depth: Space.line)
                    .offset(x: -px * Space.tight, y: -px * Space.tight)
                    .accessibilityLabel(NoticeWords.updateReadyAlone)
            }
        }
    }
}

extension View {
    func updatePip(_ on: Bool) -> some View { modifier(UpdatePip(on: on)) }
}
