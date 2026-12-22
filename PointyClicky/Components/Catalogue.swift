// Android: components/DetailsHeader.kt (DetailsHeader alone; the catalogue is the iPad's) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

// The iPad's Add and Library (docs/ipad/wireframes, frames 2 to 4): the catalogue, and a
// game's details beside it on its side (Layout.wide) or as their own screen upright. The
// details are GameDetailView's, in a panel; these pieces only place them.

/// The game chosen in the catalogue, and how a box chooses one. Set by BrowseSplit; a box
/// (CoverLink) reads it. Unset on the iPhone, where every box opens its game's page.
struct GameChoice {
    let chosen: String?
    let choose: (Game) -> Void
}

extension EnvironmentValues {
    @Entry var gameChoice: GameChoice? = nil
}

/// A box in the catalogue. On its side it chooses its game for the panel beside (the
/// catalogue keeps its place); otherwise it opens the game's page, as the iPhone's does,
/// and still counts as chosen, so turning the iPad shows it in the panel.
struct CoverLink<Label: View>: View {
    @Environment(\.layout) private var layout
    @Environment(\.gameChoice) private var choice
    let game: Game
    @ViewBuilder let label: Label

    var body: some View {
        if layout == .wide, let choice {
            Button { if choice.chosen != game.id { Sfx.play(.tap); choice.choose(game) } } label: { label }
                .buttonStyle(.plain)
                .accessibilityAddTraits(choice.chosen == game.id ? .isSelected : [])
        } else {
            NavigationLink(value: game) { label }
                .simultaneousGesture(TapGesture().onEnded { choice?.choose(game) })
        }
    }
}

/// The catalogue and, on its side, the chosen game's details beside it, each scrolling on
/// its own. Upright only the catalogue: a box opens the details as their own screen. The
/// catalogue is the same view both ways round, so turning the iPad keeps its place.
struct BrowseSplit<Catalogue: View, Panel: View>: View {
    @Environment(\.layout) private var layout
    let chosen: Game?
    let choose: (Game) -> Void
    @ViewBuilder let catalogue: Catalogue
    @ViewBuilder let panel: (Game) -> Panel
    /// The home bar's room under the pane: the panel runs down into it, so its gap from
    /// the screen's foot is the same as from its side (7 Dec 2026).
    @State private var homeBar: CGFloat = 0


    var body: some View {
        PixelHStack(alignment: .top, spacing: Wide.gutter) {
            catalogue
                .frame(maxWidth: .infinity)
            if layout == .wide, let chosen {
                panel(chosen)
                    .id(chosen.id)              // a new game: its panel from the top
                    .pixels(width: Wide.panel)
                    .pad(.vertical, Space.screen)
                    .pad(.trailing, Space.screen)
                    .padding(.bottom, -homeBar)
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { homeBar = $0 }
        .overlayPreferenceValue(PanelDialogKey.self) { $0?.view }
        .environment(\.gameChoice, GameChoice(chosen: chosen?.id, choose: choose))
    }
}

/// A dialog opened from the details panel (Why it's the best, a yes/no…): shown over the whole
/// split, as anywhere else, never squeezed into the panel's width (BrowseSplit lays it).
struct PanelDialog { let view: AnyView }

struct PanelDialogKey: PreferenceKey {
    static var defaultValue: PanelDialog? { nil }
    static func reduce(value: inout PanelDialog?, nextValue: () -> PanelDialog?) { value = value ?? nextValue() }
}

/// The details panel: as tall as what it holds, never stretched, scrolling on its own
/// once that is taller than the screen.
struct PanelScroll<Content: View>: View {
    @Environment(\.theme) private var theme
    /// Where it sits in the height it's given: at the top beside the catalogue, centred as a sheet.
    var alignment: Alignment = .top
    /// Kept at the panel's foot over the scroll, which ends above it so nothing is hidden under it
    /// (a game's main action, pinned while its own button is scrolled away).
    var footer: AnyView? = nil
    @ViewBuilder let content: Content
    @State private var height: CGFloat = 0

    var body: some View {
        // The content scrolls inside the panel's margin, so where it's cut, it's cut a margin
        // in from the border, the same all round (7 Dec 2026).
        ScrollView {
            content
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollIndicators(.hidden)
        // Dev `-panel-end`: the panel opens scrolled to its foot (for screenshots).
        .defaultScrollAnchor(DevArgs.has("-panel-end") ? .bottom : .top)
        .safeAreaInset(edge: .bottom, spacing: 0) { footer }
        .frame(maxHeight: height > 0 ? height : .infinity)
        .clipped()
        .pixelCard(pad: Wide.panelPad, raised: true)
        .uiScanlines()
        .frame(maxHeight: .infinity, alignment: alignment)
    }
}

/// The top of a game's details, every screen: the recurring pattern, the scene with the box
/// over its foot, the main title and its subtitle apart beside the box, then the maker
/// and year (in play, where you are) and the badges. The scene is the save's
/// picture where there is one, else the game's own (the site's header scenes); with
/// neither, the box and the words side by side.
struct DetailsHeader: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    /// In play: the place under the title rather than the maker.
    let inPlay: Bool
    /// As their own screen (upright): the bigger scene.
    var page = false
    /// The game's page: its THE END stamp opens the completion card (TheEndCard).
    var openEnd: (() -> Void)? = nil

    /// The box's height below the scene's foot.
    private var below: CGFloat { GameCard.heightPixels - (page ? Wide.pageBoxOver : Wide.panelBoxOver) }

    var body: some View {
        if let picture {
            SceneWithBox(pad: Wide.cardGap, below: below) {
                SceneImage(picture: picture.picture, room: picture.fromSave ? game.room : 1, banner: Wide.detailsScene)
            } box: { box } words: { words }
        } else {
            PixelHStack(alignment: .top, spacing: Wide.cardGap) { box; words }
        }
    }

    /// The save's picture, else the game's scene (Library.scene).
    private var picture: (picture: UIImage, fromSave: Bool)? { library.scene(of: game) }

    @ViewBuilder private var box: some View {
        let stamped = PixelImage(game.cover).endStamp(game).pixelShadow(depth: 2).passTicket(game.id)
        if let openEnd, let first = library.completedOn(game) {
            Button(action: openEnd) { stamped }
                .buttonStyle(.plain)
                .accessibilityLabel(EndWords.stampLabel(first))
                .accessibilityHint(EndWords.stampHint)
        } else {
            stamped
        }
    }

    private var words: some View {
        let parts = game.titleParts
        return PixelVStack(alignment: .leading, spacing: Space.panel) {
            PixelVStack(alignment: .leading, spacing: Space.row) {
                PixelText(parts.main.uppercased(), face: .display, color: theme.cream)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                if let sub = parts.sub {
                    PixelText(sub, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                }
            }
            // The maker and year, the badges (the iPhone's page's own); in play, where you are in
            // place of the maker (a game whose saves don't say, its own menu's, keeps the maker).
            PixelVStack(alignment: .leading, spacing: Space.row) {
                let place = inPlay && library.continueSave(for: game)?.story?.placeLine != nil
                if !place { PixelText(game.madeBy, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true) }
                GameBadges(game: game, onDevice: library.isOnDevice(game))
                if place { SaveStoryLines(save: library.continueSave(for: game), showsLine: false) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension Layout {
    /// A BrowseSplit catalogue's right margin, inside its scroll: none where the panel stands beside
    /// it (the gutter is the gap), the screen's margin where it doesn't, on a phone, or wide with no
    /// game to show (Your GOG unconnected, THE END before a finish: it ran to the screen's edge,
    /// 22 Dec 2026).
    func catalogueTrailing(chosen: Game?) -> CGFloat {
        self == .wide && chosen != nil ? 0 : Space.screen
    }
}
