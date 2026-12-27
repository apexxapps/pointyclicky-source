// Android: components/HeroCard.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Playing now on Home, every screen (docs/ipad/wireframes, Home): the recurring pattern, the
/// save's scene with the box over its foot. Over the scene, on a shade behind the
/// words only, the full title and where you are; under it, beside the box, the bar
/// and how long you've played; CONTINUE at the card's foot. With neither a picture of the
/// place nor the game's own scene (`picture` nil), the box beside the same words.
/// The card stretches to the height it is given, CONTINUE staying at the foot, so it
/// can stand level with the column beside it.
struct HeroCard: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    /// The save's picture or the game's own scene (Library.scene; the first launch's pick: the
    /// scene); nil, the box beside the words.
    let picture: UIImage?
    /// The picture is a save's: its verb bar is left off (Game.room).
    var fromSave = false
    let play: (Game, Int?) -> Void
    /// Play again's confirm, once this playthrough has reached its ending (ContinueButton).
    var again: (() -> Void)? = nil

    /// From the card's inside edge to the words beside the box (SceneWithBox's, at this pad).
    private var besideBox: CGFloat { GameCard.besideBox(pad: Space.panel) }

    var body: some View {
        PixelVStack(alignment: .leading, spacing: 0) {
            if let picture {
                SceneWithBox(pad: Space.panel, below: Wide.boxOverhang) {
                    SceneImage(picture: picture, room: fromSave ? game.room : 1)
                        .overlay(alignment: .bottomLeading) { words.overScene(besideBox: besideBox) }
                } box: { box } words: { stats }
            } else {
                PixelHStack(alignment: .top, spacing: Space.panel) {
                    box
                    PixelVStack(alignment: .leading, spacing: Space.header) { words; stats }
                }
            }
            PixelSpacer(Space.screen + Space.panel)
            ContinueButton(game: game, play: play, again: again)
        }
        .frame(maxHeight: .infinity, alignment: .top)
        .pixelCard()
        .overlay(alignment: .top) { PixelRule(game.accentColor).pad(.horizontal, Space.line) }
        .pixelShadow(depth: 2)
    }

    /// The full title (two lines if it needs them) and the place.
    private var words: some View {
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            PixelText(game.title.uppercased(), face: .display, color: theme.cream)
                .fixedSize(horizontal: false, vertical: true)
            SaveStoryLines(save: library.continueSave(for: game), showsLine: false)
        }
    }

    /// The bar, the untracked note, how long you've played.
    private var stats: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            ProgressLine(game: game, style: .slim)
            UntrackedNote(game: game)
            PlayStats(game: game, form: .played)
        }
    }

    /// The box (over the scene's foot, or beside the words); it opens the game's page.
    private var box: some View {
        NavigationLink(value: game) {
            PixelImage(game.cover).endStamp(game).pixelShadow(depth: 2)
        }
        .buttonStyle(.plain)
    }
}

private extension View {
    /// The words over a scene: on their own shade, beside the box.
    func overScene(besideBox: CGFloat) -> some View {
        pad(Space.tight)
            .background(SoftShade())
            .pad(.leading, besideBox - Space.tight)
            .pad(.trailing, Space.panel)
            .pad(.bottom, Space.header)
    }
}

/// A save's scene as wide as it is given, crisp: each picture pixel a whole number of
/// screen pixels (the fewest that fill the width), cropped to `room` of its height (the
/// verb bar off) and to a banner (Wide.sceneHeight; a game's details, Wide.detailsScene).
struct SceneImage: View {
    @Environment(\.px) private var px
    @Environment(\.displayScale) private var displayScale
    @Environment(\.theme) private var theme
    let picture: UIImage
    /// The share of the picture to show from its top (Game.room); 1, all of it, centred.
    var room: CGFloat = 1
    var banner: CGFloat = Wide.sceneHeight
    @State private var width: CGFloat = 0

    var body: some View {
        let dots = max(1, (width * displayScale / picture.size.width).rounded(.up))   // screen pixels per picture pixel
        let drawn = CGSize(width: picture.size.width * dots / displayScale, height: picture.size.height * dots / displayScale)
        let height = min(drawn.height * room, width * banner)
        Color.clear
            .frame(maxWidth: .infinity)
            .frame(height: (height / px).rounded() * px)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .overlay(alignment: room < 1 ? .top : .center) {
                Image(uiImage: picture).resizable().interpolation(.none)
                    .frame(width: drawn.width, height: drawn.height)
            }
            .clipped()
            .sceneEdge()
    }
}

/// The recurring pattern (docs/STYLE.md, the shared components): a scene with the box over
/// its foot, `pad` in from the scene's left and dropping `below` pixels under it, and the
/// words beside the box under the scene, as tall as the box's drop at least (`least` more
/// where the words want a little air). Home's hero (HeroCard), the first launch's cards
/// (FirstAdventure) and a game's details (DetailsHeader).
struct SceneWithBox<Scene: View, Box: View, Words: View>: View {
    @Environment(\.px) private var px
    let pad: CGFloat
    let below: CGFloat
    var least: CGFloat = 0
    @ViewBuilder let scene: Scene
    @ViewBuilder let box: Box
    @ViewBuilder let words: Words

    var body: some View {
        PixelVStack(alignment: .leading, spacing: 0) {
            scene.overlay(alignment: .bottomLeading) { box.pad(.leading, pad).offset(y: px * below) }
            words
                .pad(.leading, GameCard.besideBox(pad: pad))
                .pad(.top, pad)
                .frame(minHeight: px * (below + least), alignment: .top)
        }
    }
}

/// A scene's (or a save picture's) one-pixel dark edge.
private struct SceneEdge: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    func body(content: Content) -> some View { content.overlay(Rectangle().stroke(theme.edgeDark, lineWidth: px)) }
}

extension View {
    /// A scene's dark edge (SceneImage, SceneCrop, a save's thumbnail).
    func sceneEdge() -> some View { modifier(SceneEdge()) }
}

/// The shade behind words over a picture: dark in the middle, its edge fading out in
/// whole-pixel steps (no blur: the pixel's soft edge), local to the words it sits behind.
struct SoftShade: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    /// Each step's darkness; stacked, the middle reaches ~0.75, the edge a whisper
    /// (7 Dec 2026: softer, as the wireframe).
    private static let step = 0.2
    private static let steps = 6
    /// How far each step reaches past the one inside it, in pixels.
    private static let reach: CGFloat = 3

    var body: some View {
        ZStack {
            ForEach(0..<Self.steps, id: \.self) { i in
                Rectangle().fill(theme.shroud(Self.step)).padding(-px * Self.reach * CGFloat(i))
            }
        }
    }
}

/// Also in play on Home, every screen (the wireframe's slim card): the half-size box, the short
/// title, where you are in cyan, the slim bar, "1h 2m · 13h ago", an amber chevron that
/// carries on (a small control: a 44-point TapArea). The box opens the game's page. As tall as it is let be, its words centred.
struct PlayingTile: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    let play: (Game, Int?) -> Void

    var body: some View {
        PixelHStack(spacing: Wide.cardGap) {
            NavigationLink(value: game) { CoverFill(name: game.smallCover).endStamp(game, small: true).pixelShadow(depth: 2) }
                .buttonStyle(.plain)
            PixelVStack(alignment: .leading, spacing: Space.row) {
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelText(game.shortTitle, color: theme.cream).lineLimit(1)
                    SaveStoryLines(save: library.continueSave(for: game), compact: true)
                }
                ProgressLine(game: game, style: .slim)
                PlayStats(game: game, form: .inline)
                UntrackedNote(game: game)
                InstallBar(game: game)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if Installs.shared.stage[game.id] == nil {
                Button { play(game, library.newestSlot(for: game)) } label: { PixelIcon("chevron-right", color: theme.amber).contentShape(TapArea()) }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Play \(game.title)")
            }
        }
        .pad(Wide.cardGap)
        .frame(maxWidth: .infinity, minHeight: px * Wide.card, maxHeight: .infinity)
        .pixelPanel(fill: theme.panel)
        .pixelShadow(depth: 2)
    }
}
