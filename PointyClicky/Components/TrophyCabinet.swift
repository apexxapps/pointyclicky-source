// Android: components/TrophyCabinet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Library › THE END (15 Dec 2026, signed off in docs/wireframes/the-end, round 7: "a
/// collection of memories rather than a record of completed games"): every game the player has
/// finished, each one frame of film holding a still from its ending (FilmFrame), newest first
/// completion first, two to a row on an iPhone and more as the width allows. At its head one gold
/// trophy with the count on it. Nothing for games not finished (no empty places: a collection that
/// grows, not a checklist). A finish is the player's for good (Completion): a game uninstalled,
/// its saves deleted or started again keeps its frame. A frame opens its record (FilmRecord).
///
/// The frame just added from THE END's reveal (Library.cabinetArrival) settles into its place.
struct TrophyCabinet: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(Library.self) private var library
    @Environment(\.layout) private var layout
    let games: [Game]
    /// The frame opened (FilmRecord, shown by the screen over everything).
    @Binding var open: Game?
    @State private var width: CGFloat = 0
    @State private var settled = true

    /// The least gap between two frames, across and down: each frame an object of its own.
    private static let gap = Space.screen

    /// How many frames stand in one row `width` UI pixels wide.
    static func perRow(_ width: CGFloat) -> Int {
        max(1, Int((width + gap) / (FilmFrame.width(scale: FilmFrame.small) + gap)))
    }

    var body: some View {
        if games.isEmpty {
            PixelText(EndWords.empty, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
        } else {
            let n = Self.perRow(width / px)
            let rows = stride(from: 0, to: games.count, by: n).map { Array(games[$0 ..< min($0 + n, games.count)]) }
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                header
                PixelVStack(alignment: .leading, spacing: Self.gap) {
                    ForEach(rows, id: \.first?.id) { row in
                        HStack(alignment: .top, spacing: px * Self.gap) {
                            ForEach(row) { game in
                                frame(game).frame(maxWidth: .infinity)
                            }
                            ForEach(row.count ..< n, id: \.self) { _ in Color.clear.frame(maxWidth: .infinity, maxHeight: 0) }
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .task(id: library.cabinetArrival) { await arrive() }
        }
    }

    /// The count, on the trophy, and what it counts under it: one centred piece, a small monument
    /// to the collection (Simon's review, 15 Dec 2026), on a slide's mount, as every frame is (filmMount).
    private var header: some View {
        PixelVStack(alignment: .center, spacing: Space.tight) {
            let tier = Trophy.tier(for: shownCount)
            PixelImage(tier.image)
                .overlay(alignment: .topLeading) {
                    // The count centred in the cup's box, in the trophies' own numerals (tools/art.py),
                    // one pixel a pixel: one digit large, the tens small.
                    let digits = Array(String(shownCount))
                    HStack(spacing: px) {
                        ForEach(Array(digits.enumerated()), id: \.offset) { d in
                            PixelImage("mark-numeral-\(digits.count == 1 ? "large" : "small")-\(d.element)")
                        }
                    }
                    .frame(width: px * Trophy.box, height: px * Trophy.box)
                    .offset(x: px * tier.box[0], y: px * tier.box[1])
                }
                .accessibilityHidden(true)
            PixelText(EndWords.collected(shownCount).uppercased(), face: .small, color: theme.muted)
        }
        .frame(maxWidth: .infinity)
        .pad(.vertical, Space.panel)
        .filmMount()
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(shownCount) " + EndWords.collected(shownCount))
    }

    /// The count on the trophy; in development builds `-trophy-count <n>` shows any (two digits' room).
    private var shownCount: Int {
        #if DEBUG
        if let n = DevArgs.value("-trophy-count").flatMap(Int.init) { return n }
        #endif
        return games.count
    }


    private func frame(_ game: Game) -> some View {
        let arriving = library.cabinetArrival == game.id && !settled
        return Group {
            // On its side a frame chooses its game for the panel beside, as a box does (CoverLink).
            if layout == .wide {
                CoverLink(game: game) { FilmFrame(game: game, scale: FilmFrame.small) }
            } else {
                Button { open = game } label: { FilmFrame(game: game, scale: FilmFrame.small) }
                    .buttonStyle(.plain)
            }
        }
        .scaleEffect(arriving ? Self.arrivingScale : 1)
        .zIndex(arriving ? 1 : 0)
        .accessibilityLabel(library.completedOn(game).map { EndWords.frameLabel(game, $0) } ?? game.title)
    }

    /// How big the frame just added starts, before it shrinks into its place.
    private static let arrivingScale: CGFloat = 1.8

    /// The frame just added from the reveal: shown big a moment, then shrinking into its place.
    private func arrive() async {
        guard library.cabinetArrival != nil else { return }
        if still { library.cabinetArrival = nil; return }
        settled = false
        try? await Task.sleep(for: .milliseconds(250))
        withAnimation(.spring(duration: 0.6, bounce: 0.2)) { settled = true }
        try? await Task.sleep(for: .milliseconds(700))
        library.cabinetArrival = nil
    }
}

/// THE END's trophy grows with the collection (16 Dec 2026: five of his own, Resources/Art/trophy-*):
/// the last whose milestone the count has reached (tools/art.py's TROPHY_TIERS), with the box in its cup the count
/// is centred in (Resources/Art/trophies.json, written by tools/art.py with the pictures).
enum Trophy {
    struct Tier: Decodable { let from: Int; let image: String; let box: [CGFloat] }
    /// Every cup's box for the count, in UI pixels.
    static let box: CGFloat = 12
    static let tiers: [Tier] = Bundle.main.url(forResource: "trophies", withExtension: "json")
        .flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode([Tier].self, from: $0) } ?? []
    static func tier(for count: Int) -> Tier {
        tiers.last { $0.from <= count } ?? tiers.first ?? Tier(from: 1, image: "trophy-classic", box: [0, 0])
    }
}

/// One finished game as a frame of film: an almost-black slide mount with a light edge, the film
/// (its sprocket holes along the top and bottom, kept dark) holding the ending's still at the game's
/// own sharp scale (`scale` UI pixels to an image pixel: the game picture's zoom, not the UI's), the
/// game's name in cream and the day it was first finished in gold under it. A game whose still isn't
/// chosen yet shows the film unexposed.
struct FilmFrame: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    let scale: CGFloat
    /// The picture's develop (the reveal): 0 dark, 1 as it is.
    var develop: Double = 1
    /// The reveal's band of gold light across the picture, 0…1 of its width; nil when none.
    var shimmer: CGFloat? = nil

    /// The cabinet's frames: an image pixel half a UI pixel (two to a row on an iPhone); the reveal
    /// and a frame opened: one.
    static let small: CGFloat = 0.5
    static let large: CGFloat = 1
    /// Every still's size in image pixels (tools/endframe.py: all the full screen's 16:10).
    static let stillWidth: CGFloat = 160
    static let stillHeight: CGFloat = 100
    /// The mount round the film, and the film's edge round the picture, in UI pixels.
    static let mount: CGFloat = Space.tight
    static let edge: CGFloat = Space.line * 2
    /// A row of sprocket holes: its height, and each hole's size and pitch, in UI pixels.
    static let holes: CGFloat = 6
    static let hole = CGSize(width: 4, height: 2)
    static let pitch: CGFloat = 8

    /// A frame's width at a scale, in UI pixels.
    static func width(scale: CGFloat) -> CGFloat { stillWidth * scale + 2 * (edge + mount) }

    var body: some View {
        PixelVStack(alignment: .center, spacing: 0) {
            PixelVStack(spacing: 0) {
                Sprockets()
                picture
                Sprockets()
            }
            .pad(.horizontal, Self.edge)
            .background(Palette.filmBase)
            PixelVStack(alignment: .center, spacing: 0) {
                // Two lines' room for every name, so the frames in a row stand level.
                ZStack {
                    PixelText("\n", face: .small).hidden()
                    PixelText(game.shortTitle, face: .small, color: theme.cream)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if let first = library.completedOn(game) {
                    PixelText(Format.day(first), face: .small, color: Palette.amber)
                }
            }
            .pad(.vertical, Space.line)
        }
        .pad([.horizontal, .top], Self.mount)
        .frame(width: px * Self.width(scale: scale))
        .filmMount()
    }

    /// The game's still as the feed names it (content-hashed); in development builds also by its plain
    /// name (endframe-<id>, dropped into the covers folder before the feed carries it).
    private var stillName: String? {
        if let s = game.endFrame, Feed.image(named: s) != nil { return s }
        #if DEBUG
        if Feed.image(named: "endframe-\(game.id)") != nil { return "endframe-\(game.id)" }
        #endif
        return nil
    }

    /// The still (or, until one is chosen, the film's own dark), developing and lit.
    private var picture: some View {
        ZStack {
            if let still = stillName {
                PixelImage(still, scale: scale)
            } else {
                // No still chosen yet: the film unexposed, never the box (it read as a missing picture),
                // with a quiet word so it doesn't read as a picture that failed to load.
                Palette.filmBase.overlay {
                    PixelText(EndWords.awaitingFrame.uppercased(), face: .small, color: theme.dim)
                }
            }
        }
        .frame(width: px * Self.stillWidth * scale, height: px * Self.stillHeight * scale)
        .clipped()
        .brightness(develop - 1)
        .saturation(develop)
        .overlay {
            if let shimmer {
                GeometryReader { box in
                    HStack(spacing: 0) {
                        Palette.amber.frame(width: px * Space.tight)
                        Palette.cream.frame(width: px * Space.tight)
                        Palette.amber.frame(width: px * Space.tight)
                    }
                    .offset(x: shimmer * box.size.width - px * Space.tight * 1.5)
                    .blendMode(.plusLighter)
                }
                .clipped()
                .allowsHitTesting(false)
            }
        }
    }
}

/// A slide's mount, the one way it is drawn (a frame's and the trophy's header): the mount's dark,
/// its light top and left edges one pixel wide, its shadow.
private struct FilmMount: ViewModifier {
    @Environment(\.px) private var px
    func body(content: Content) -> some View {
        content
            .background(Palette.filmMount)
            .overlay(alignment: .topLeading) {
                ZStack(alignment: .topLeading) {
                    Palette.filmEdge.frame(height: px)
                    Palette.filmEdge.frame(width: px)
                }
            }
            .pixelShadow(depth: Space.line)
    }
}

extension View {
    /// On a slide's mount (FilmMount).
    func filmMount() -> some View { modifier(FilmMount()) }
}

/// A row of sprocket holes across the film.
private struct Sprockets: View {
    @Environment(\.px) private var px
    var body: some View {
        Canvas { ctx, size in
            let w = FilmFrame.hole.width * px, h = FilmFrame.hole.height * px, step = FilmFrame.pitch * px
            var x = (step - w) / 2
            let y = (size.height - h) / 2
            while x + w <= size.width {
                ctx.fill(Path(CGRect(x: x, y: y, width: w, height: h)), with: .color(Palette.filmHole))
                x += step
            }
        }
        .frame(height: px * FilmFrame.holes)
        .accessibilityHidden(true)
    }
}

/// A frame opened from the cabinet (Simon's reviewer, 16 Dec 2026: "let the collectible itself be the
/// window"): no dialog round it, the frame large on the dark, the game's record under it (the day
/// first finished, the time it took), then Share (the frame as a picture: ShareCard) and its page.
/// Closed by its ✕ or a tap on the dark, as every box is (STYLE.md, "One close").
struct FilmRecord: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.pushRoute) private var push
    @Environment(Library.self) private var library
    let game: Game
    let close: () -> Void
    var body: some View {
        ZStack {
            Palette.edgeDark.ignoresSafeArea().onTapGesture(perform: close)
            PixelVStack(alignment: .center, spacing: Space.screen) {
                FilmFrame(game: game, scale: FilmFrame.large)
                PixelVStack(spacing: Space.tight) {
                    if let first = library.completedOn(game) { row(EndWords.finishedLabel, Format.day(first)) }
                    let played = library.playedToFinish(game)
                    if played > 0 { row(EndWords.playedLabel, Format.duration(played)) }
                }
                .frame(width: px * FilmFrame.width(scale: FilmFrame.large))
                PixelHStack(spacing: Space.gap) {
                    ShareFrameButton(game: game)
                    PixelButton(EndWords.gamePage, trailing: "chevron-right", style: .primary) {
                        close()
                        push(game)
                    }
                }
            }
            .overlay(alignment: .topTrailing) { CloseButton(outside: false, action: close).offset(y: -px * Space.dialogMargin * 2) }
        }
        .accessibilityAddTraits(.isModal)
    }

    private func row(_ label: String, _ value: String) -> some View {
        HStack {
            PixelText(label, face: .small, color: theme.muted)
            Spacer()
            PixelText(value, face: .small, color: Palette.amber)
        }
    }
}

/// Share a game's frame (16 Dec 2026): ShareCard as a picture with a line saying where it's
/// from, through the phone's share sheet. On the reveal, beside its way on, and on a frame opened.
struct ShareFrameButton: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.displayScale) private var displayScale
    @Environment(Library.self) private var library
    let game: Game
    var body: some View {
        if let picture = cardImage {
            let card = Image(uiImage: picture)
            ShareLink(item: card, message: Text(EndWords.shareMessage(game.title)), preview: SharePreview(game.title, image: card)) {
                // The share sheet takes the tap; the button only shows it.
                PixelButton(EndWords.share, icon: "share", style: .secondary, caps: true) {}.allowsHitTesting(false)
            }
            #if DEBUG
            // `-share-card`: the picture it would send, in Documents/share-card.png.
            .onAppear {
                if DevArgs.has("-share-card"), let png = picture.pngData() {
                    try? png.write(to: Paths.documents.appendingPathComponent("share-card.png"))
                }
            }
            #endif
        }
    }
    /// ShareCard drawn once, at the screen's own scale.
    private var cardImage: UIImage? {
        let r = ImageRenderer(content: ShareCard(game: game).environment(library).environment(\.px, px).environment(\.theme, theme))
        r.scale = displayScale
        return r.uiImage
    }
}

/// A frame as a picture to share (16 Dec 2026: "free marketing"): THE END over the game's
/// frame (its name and the day it was finished on the mount) on the dark, the logo and the site's
/// name at its foot, so a shared ending always says where it came from.
struct ShareCard: View {
    @Environment(\.theme) private var theme
    let game: Game
    var body: some View {
        PixelVStack(alignment: .center, spacing: Space.screen) {
            PixelText(EndWords.stamp, face: .display, scale: 2, color: theme.gold)
            FilmFrame(game: game, scale: FilmFrame.large)
            PixelImage("brand-logo-wide")
            PixelText(EndWords.site, face: .small, color: theme.cream)
        }
        .pad(.all, Space.dialogMargin)
        .background(Palette.edgeDark)
    }
}
