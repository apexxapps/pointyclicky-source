// Android: components/GameCard.kt (GoldStar, QualityMark so far) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// "Your version" on a game's page (11 Nov 2026): the best version
/// and where to get it, the copy you brought as ScummVM identified it, and
/// what PointyClicky adds on top. Version facts only, never a pitch.

/// The best version and where to get it (Game.bestNote, one text per game):
/// the game's own note, or for a game without one the advice line ("Best
/// version: the Special Edition from GOG…"), whose lead is dropped for the
/// amber label above.
struct BestVersionNote: View {
    @Environment(\.theme) private var theme
    let text: String
    /// BEST VERSION above the note: under Your version (beside what you have), not under
    /// "Which version is best?", which already asks it (13 Nov 2026).
    var lead = true
    private static let lead = "Best version:"
    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            if lead { PixelText(Self.lead.dropLast().uppercased(), face: .small, color: theme.amber) }
            PixelText(body(of: text), face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
        }
    }
    private func body(of text: String) -> String {
        guard text.hasPrefix(Self.lead) else { return text }
        let rest = text.dropFirst(Self.lead.count).trimmingCharacters(in: .whitespaces)
        return rest.prefix(1).uppercased() + rest.dropFirst()
    }
}

/// The copy on this device: the star when it is the best there is, the
/// checklist of what makes it so (QualityChecklist), then what it is and what
/// it lacks against the best. Whether it earns the star is `standing.star`
/// (VersionStanding), the one test Library › Perfection reads too.
struct YourVersionNote: View {
    @Environment(\.theme) private var theme
    let game: Game
    let copy: DetectedCopy
    let standing: VersionStanding
    private var edition: GameEdition? { standing.edition }
    /// Opens the game's own note (WhatMakesItBest) from the star line, or the
    /// edition line while it's short of the star, which then wears the WHY?
    /// tag; nil for a game without one (no tap, no tag).
    var onWhy: (() -> Void)? = nil
    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            // The star on a line of its own (the review, 8 Dec 2026): nothing beside it. Its WHY?
            // rides on the edition's ticked line below; with no checklist the star line opens it.
            if standing.star {
                WhatsBestTap(action: standing.checked ? nil : onWhy) {
                    PixelHStack(spacing: Space.gap) {
                        GoldStar(size: .regular)
                        PixelText(GoldStar.meaning, color: theme.amber)
                    }
                }
            }
            if standing.checked {
                QualityChecklist(game: game, standing: standing, onWhy: onWhy)
            }
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                PixelText(yours, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                if let edition, !edition.best, let lacks = edition.lacks {
                    PixelText(lacks, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }
    /// "Yours: the Special Edition (SE/DOS/English)": our name for it, then ScummVM's own words.
    private var yours: String {
        guard let edition else { return "Yours: \(copy.description)" }
        let bracket = copy.variantLabel
        return "Yours: \(edition.name)" + (bracket.hasPrefix("(") ? " \(bracket)" : "")
    }
}

/// What makes this copy the best there is, a line each (13 Nov 2026):
/// the edition, the MT-32 sound for a game whose music was written for it,
/// and each add-on the game list gives it. Each line a checkbox in one column,
/// ticked when it's done, empty when it isn't (a to-do, never an error); under
/// the lines, the ways there as buttons, one each. Every line ticked is the star
/// (VersionStanding.star), so the list and the star can't disagree. On the
/// game's page and under each game in Library › Perfection (`compact`).
struct QualityChecklist: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    let standing: VersionStanding
    /// Perfection's rows: the small type, and the edition's way there (the
    /// upgrade's install, when there is one). The page has its own notice for that.
    var compact = false
    /// The WHY? tag on a best edition's line (YourVersionNote).
    var onWhy: (() -> Void)? = nil
    @State private var fetching = false

    // A designed card (13 Nov 2026): the lines first, each a checkbox in one
    // column and its words; then, under them and lined up with them, the ways
    // there as buttons. Nothing hangs off a line.
    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                if let edition = standing.edition { editionLine(edition) }
                if standing.mt32Counts { line(Self.mt32, done: standing.mt32Best) }
                ForEach(standing.addons) { addon in line(addon.label, done: addon.present) }
            }
            actions
        }
    }

    static let mt32 = "MT-32 sound, CM-32L pair"
    static let fetch = "Fetch them"

    /// The edition's line: its name, ticked, when it's the best (with WHY?); else what you have against the best.
    @ViewBuilder private func editionLine(_ edition: GameEdition) -> some View {
        if edition.best {
            WhatsBestTap(action: onWhy) {
                PixelHStack(alignment: .center, spacing: Space.gap) {
                    mark(true)
                    PixelText(edition.name, face: face, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                    if onWhy != nil { WhyTag() }
                }
            }
        } else {
            line(Perfection.gap(game, edition, offer: offer), done: false)
        }
    }

    /// The better edition on offer here, for Perfection's rows (the page has its own notice).
    private var offer: Upgrades.Offer? {
        guard compact, let e = standing.edition, !e.best else { return nil }
        return Upgrades.offer(for: game, in: library).flatMap { $0.sameEdition ? nil : $0 }
    }

    /// The ways there, one button each, full width under the lines.
    @ViewBuilder private var actions: some View {
        if (compact && standing.editionShort) || standing.mt32Short || standing.addonsShort {
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                if compact && standing.editionShort {
                    if Installs.shared.stage[game.id] != nil {
                        InstallBar(game: game)
                    } else if let offer {
                        PixelButton("Install the \(Perfection.plain(offer.to.name)) from \(offer.route == .gog ? "GOG" : "the private collection")",
                                    icon: "download", star: true, style: offer.buttonStyle, fullWidth: true, caps: true) {
                            Task { await Upgrades.start(offer, for: game, in: library) }
                        }
                        // The same word on the saves as the page's notice (14 Nov 2026).
                        if let saves = Upgrades.savesLine(offer, for: game, in: library) {
                            PixelText(saves, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
                if standing.mt32Short {
                    MT32SetupLink(ask: standing.mt32 == .missing ? .files : .gold, button: true)
                    PixelText("The original Roland soundtrack, as it was composed.", face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if standing.addonsShort {
                    if fetching {
                        PixelText("Fetching…", face: .small, color: theme.muted)
                    } else {
                        PixelButton(Self.fetch, icon: "download", style: .secondary, fullWidth: true, caps: true) {
                            fetching = true
                            Task { await Addons.fetch(for: game); fetching = false }
                        }
                    }
                }
            }
        }
    }

    private var face: PixelFace { compact ? .small : .ui }

    /// A line: its checkbox and its words, centred on each other.
    private func line(_ text: String, done: Bool) -> some View {
        PixelHStack(alignment: .center, spacing: Space.gap) {
            mark(done)
            PixelText(text, face: face, color: done ? theme.cream : theme.muted).fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }

    private func mark(_ done: Bool) -> some View {
        PixelIcon(done ? "ticked" : "box", color: done ? theme.amber : theme.dim)
            .accessibilityLabel(done ? "Done" : "Not yet")
    }
}

/// The way to Setup › MT-32 sound (Library › Perfection): an amber plus, the
/// words, a chevron. A link line under the score ("Add a CM-32L pair in
/// Setup"), or a button in a card's action place ("ADD THE MT-32 FILES").
struct MT32SetupLink: View {
    @Environment(\.theme) private var theme
    /// What's short: no pair yet (the files), or a pair that isn't the CM-32L gold standard.
    enum Ask: String {
        case files = "Add the MT-32 files"
        case gold = "Add a CM-32L pair"
    }
    let ask: Ask
    /// A button in a card's action place (Perfection's rows), not a link line.
    var button = false
    var body: some View {
        let row = PixelHStack(spacing: Space.gap) {
            PixelIcon("plus", color: theme.amber)
            if button {
                PixelText(ask.rawValue.uppercased(), face: .small, color: theme.cream).lineLimit(1)
            } else {
                PixelText(ask.rawValue + " in Setup", face: .small, color: theme.cream)
            }
            Spacer()
            PixelIcon("chevron-right", color: theme.dim)
        }
        if button {
            NavigationLink(value: Route.setupAt(.mt32)) {
                row.pad(.horizontal, Space.panel).pad(.vertical, Space.row).frame(maxWidth: .infinity)
            }
            .buttonStyle(PixelKey(fill: theme.raised, shadow: theme.edgeDark))
        } else {
            NavigationLink(value: Route.setupAt(.mt32)) { row.pad(.vertical, Space.line).tapRow() }
                .buttonStyle(.plain)
        }
    }
}

/// What we do on top of the files you bring (`adds`), a line each. On the iPhone a small amber
/// label inside Your version; on an iPad its own section (`section`), the same word.
struct WeAddNote: View {
    @Environment(\.theme) private var theme
    /// The copy editor's word (8 Dec 2026), for "On top, from us".
    static let title = "What we add"
    let lines: [String]
    var section = false
    var body: some View {
        PixelVStack(alignment: .leading, spacing: section ? Space.header : Space.tight) {
            if section { SectionHeader(title: Self.title) }
            else { PixelText(Self.title.uppercased(), face: .small, color: theme.amber) }
            ForEach(lines, id: \.self) { line in
                PixelHStack(alignment: .top, spacing: Space.gap) {
                    PixelIcon("plus", color: theme.muted)
                    PixelText(line, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }
}

/// A better copy is ready (Upgrades): the quiet panel on the page, and the
/// one-off card on Home. A panel, never a dialog; the button is the
/// download's own style (green from the private collection, raised from GOG).
struct UpgradeNotice: View {
    @Environment(\.theme) private var theme
    let title: String
    let message: String
    let button: String
    /// The download's own style (Upgrades.Offer.buttonStyle).
    var style: PixelButtonStyle = .secondary
    /// The gold star for a better copy (QualityMark's meaning); a copy being mended wears "info".
    var icon = "star"
    var dismiss: (() -> Void)? = nil
    let action: () -> Void
    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            PixelHStack(alignment: .top, spacing: Space.gap) {
                PixelIcon(icon, color: theme.amber)
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelText(title, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                    PixelText(message, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                }
                if let dismiss {
                    Spacer()
                    CloseButton(action: dismiss)
                }
            }
            PixelButton(button, icon: "download", style: style, fullWidth: true, action: action)
        }
        .pad(Space.panel)
        .pixelPanel(fill: theme.panel)
    }
}

extension Upgrades.Offer {
    /// An upgrade's button wears its download's style: green from the private
    /// collection, raised from GOG (the notice and Perfection's install alike).
    var buttonStyle: PixelButtonStyle { route == .privateCollection ? .download : .secondary }
}

extension UpgradeNotice {
    /// An upgrade on offer (Upgrades.Offer), the page's and Home's alike: the
    /// button, its style and the message come from the offer; only the title
    /// and the way to dismiss it are the caller's.
    @MainActor init(offer: Upgrades.Offer, game: Game, library: Library, title: String,
                    dismiss: (() -> Void)? = nil, action: @escaping () -> Void) {
        // A copy missing a file is mended, whoever calls: its own title and button (Upgrades.Offer.mends).
        self.init(title: offer.mends != nil ? Upgrades.missingTitle(game) : title, message: Upgrades.message(offer, for: game, in: library),
                  button: offer.mends != nil ? "Download the whole game" : offer.sameEdition ? "Get the newer copy" : "Get the \(offer.to.name)",
                  style: offer.buttonStyle, icon: offer.mends != nil ? "info" : "star", dismiss: dismiss, action: action)
    }

    /// A copy missing a file with no route of ours to bring it whole: Add it again (the page's picker).
    @MainActor static func missing(_ game: Game, part: String, action: @escaping () -> Void) -> UpgradeNotice {
        UpgradeNotice(title: Upgrades.missingTitle(game), message: Upgrades.addAgainWords(game, part),
                      button: "Add it again", style: .secondary, icon: "info", action: action)
    }
}

/// The two marks, one meaning everywhere (12 Nov 2026): a tick for
/// "this works", a gold star for "the best there is".
struct QualityMark: View {
    @Environment(\.theme) private var theme
    let best: Bool
    var body: some View {
        Group {
            if best { GoldStar(size: .regular) } else { PixelIcon("check", color: theme.amber) }
        }
        .accessibilityLabel(best ? GoldStar.meaning : "In place")
    }
}

/// The gold star, in its three sizes (tools/art.py, 13 Nov 2026): one
/// family drawn on the pixel grid, never scaled. Small sits in a line of
/// capitals (a tab, a button), regular is QualityMark, big crowns Perfection.
/// Full colour, the same gold in every theme (Theme.gold).
struct GoldStar: View {
    enum Size: String { case small, regular, big }
    /// What it means, wherever it stands: its label, and the words beside it on a game's page.
    static let meaning = "The best there is"
    let size: Size
    var body: some View {
        PixelImage("mark-star-\(size.rawValue)")
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Self.meaning)
    }
}

/// Why it's the best, for this game (13 Nov 2026): the game's own note,
/// what to get and why, opened by WHY? on the best-version line. Just the note:
/// the general standard lives on the website, not on every game's page.
struct WhatMakesItBest: View {
    @Environment(\.theme) private var theme
    static let question = "Why is it the best?"
    let game: Game
    let close: () -> Void
    var body: some View {
        Overlay {
            PixelDialog(title: "Why it's the best", kind: .sheet, close: close) {
                if let why = game.why {
                    PixelText(why, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                }
            }
            .readingSize()      // a size up and wider on a big screen (the modal sizing rule)
        }
    }
}

/// A best-version line you can tap to read why it's the best, the game's own
/// note (WhatMakesItBest); just the line when there's nothing to open.
struct WhatsBestTap<Content: View>: View {
    let action: (() -> Void)?
    @ViewBuilder let content: () -> Content
    var body: some View {
        if let action {
            Button { Sfx.play(.tap); action() } label: { content().touchable() }
                .buttonStyle(.plain)
                .accessibilityHint(WhatMakesItBest.question)
        } else {
            content()
        }
    }
}

/// The small WHY? tag on a best-version line whose game has its own note:
/// the line is the button, the tag says so.
struct WhyTag: View {
    @Environment(\.theme) private var theme
    var text = "Why?"
    var body: some View {
        PixelBadge(text: text, color: theme.raised, ink: theme.amber).accessibilityHidden(true)
    }
}
