// Android: components/TrophyCabinet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Library › THE END (15 Dec 2026, signed off in docs/wireframes/the-end, round 7: "a
/// collection of memories rather than a record of completed games"): every game the player has
/// finished, each one frame of film holding a still from its ending (FilmFrame), newest first
/// completion first, two to a row on an iPhone and more as the width allows. At its head the trophy
/// case (TrophyCase: the trophies by metal, the one held large with the count in its cup; Simon,
/// 18 Dec 2026, docs/wireframes/the-end/carousel1.html, round 4), kept compact: the frames are the
/// reward. Nothing for games not finished (no empty places: a collection that grows, not a
/// checklist), but before the first finish: the game closest to its ending (or a free classic to
/// start) and one empty frame, the first ending's place. A finish is the player's for good
/// (Completion): a game uninstalled, its saves deleted or started again keeps its frame. A frame
/// opens its record (FilmRecord).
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
    /// Plays a game: the zero card's CONTINUE or PLAY.
    let play: (Game, Int?) -> Void
    @State private var width: CGFloat = 0
    @State private var settled = true

    /// The least gap between two frames, across and down: each frame an object of its own.
    private static let gap = Space.screen

    /// How many frames stand in one row `width` UI pixels wide.
    static func perRow(_ width: CGFloat) -> Int {
        max(1, Int((width + gap) / (FilmFrame.width(scale: FilmFrame.small) + gap)))
    }

    var body: some View {
        let n = Self.perRow(width / px)
        let rows = stride(from: 0, to: games.count, by: n).map { Array(games[$0 ..< min($0 + n, games.count)]) }
        PixelVStack(alignment: .leading, spacing: Space.screen) {
            // The case only with its trophies (a bundle file: never missing, but a case without them can't stand).
            if !Trophy.tiers.isEmpty { TrophyCase(count: shownCount) }
            if shownCount == 0 {
                FirstTrophyCard(play: play)
                row(n) { FirstEndingFrame() }
            } else {
                PixelVStack(alignment: .leading, spacing: Self.gap) {
                    ForEach(rows, id: \.first?.id) { games in
                        row(n, filled: games.count) { ForEach(games) { frame($0) } }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .task(id: library.cabinetArrival) { await arrive() }
    }

    /// One row of `n` places, the first `filled` of them taken: every frame one width, wherever it stands.
    private func row(_ n: Int, filled: Int = 1, @ViewBuilder _ frames: () -> some View) -> some View {
        HStack(alignment: .top, spacing: px * Self.gap) {
            Group(subviews: frames()) { all in ForEach(all) { $0.frame(maxWidth: .infinity) } }
            ForEach(filled ..< n, id: \.self) { _ in Color.clear.frame(maxWidth: .infinity, maxHeight: 0) }
        }
    }

    /// The count in the case; in development builds `-trophy-count <n>` shows any (two digits' room).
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

/// THE END's trophies by metal (18 Dec 2026: his five, recoloured from his art, Resources/Art/trophy-<metal>):
/// wood at 1, bronze at 5, silver at 10, gold at 25, platinum at 50 (tools/art.py's TROPHY_TIERS). The one held is
/// the last whose milestone the count has reached; each cup has the box the count is centred in, in numerals of the
/// metal's own outline (Resources/Art/trophies.json and mark-numeral-<metal>-*, written by tools/art.py with the
/// pictures); each has its clear grey shape (trophy-<metal>-grey) for a trophy still to come.
enum Trophy {
    struct Tier: Decodable, Equatable {
        let from: Int
        let metal: String
        let box: [CGFloat]
        var image: String { "trophy-\(metal)" }
        var grey: String { "trophy-\(metal)-grey" }
    }
    /// Every cup's box for the count, and every trophy's size, in image pixels.
    static let box: CGFloat = 12
    static let width: CGFloat = 64
    static let height: CGFloat = 48
    /// Empty only if the bundle's file were missing: THE END then shows no case (TrophyCabinet).
    static let tiers: [Tier] = Bundle.main.url(forResource: "trophies", withExtension: "json")
        .flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode([Tier].self, from: $0) } ?? []
    /// Which trophy `count` finishes hold (its place in `tiers`); nil before the first.
    static func held(_ count: Int) -> Int? { tiers.lastIndex { $0.from <= count } }
    /// The trophy a finish just won: the highest whose milestone the count crossed, from `before` (not
    /// reached) to `after` (reached). Usually the one it lands on; one count can pass two milestones when
    /// a finish found in hindsight (another save's journal, iCloud's copy) arrives with it.
    static func won(from before: Int, to after: Int) -> Tier? { tiers.last { before < $0.from && $0.from <= after } }
}

/// One trophy, one pixel a pixel at `scale`, in its metal or its grey shape, with the count in its cup
/// (the tens small, one digit large, centred in its box) when it's the one held.
struct TrophyCup: View {
    @Environment(\.px) private var px
    let tier: Trophy.Tier
    var count: Int? = nil
    var grey = false
    var scale: CGFloat = 1

    var body: some View {
        PixelImage(grey ? tier.grey : tier.image, scale: scale)
            .overlay(alignment: .topLeading) {
                if let count {
                    let digits = Array(String(count))
                    HStack(spacing: px * scale) {
                        ForEach(Array(digits.enumerated()), id: \.offset) { d in
                            PixelImage("mark-numeral-\(tier.metal)-\(digits.count == 1 ? "large" : "small")-\(d.element)", scale: scale)
                        }
                    }
                    .frame(width: px * Trophy.box * scale, height: px * Trophy.box * scale)
                    .offset(x: px * tier.box[0] * scale, y: px * tier.box[1] * scale)
                }
            }
            .accessibilityHidden(true)
    }
}

/// THE END's case (18 Dec 2026; docs/wireframes/the-end/carousel1.html, round 4): the trophies in a
/// row on a slide's mount, the one in front large in the middle, the others smaller (`side`) and faded
/// either side, each with its milestone under it: passed ones in their metal, ones still to come their grey
/// shape. It opens on the one held, with the count in its cup; swipe, tap a side trophy or the arrows to
/// step. Under the row the dots, the trophy's name and its line. Before the first finish: the wood trophy
/// grey and still, and the first trophy's words.
struct TrophyCase: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let count: Int
    /// The trophy in front; nil, the one held.
    @State private var shown: Int?

    /// A side trophy's size (the wireframe's ≈0.42, at a whole number of screen pixels) and its fade.
    static let side: CGFloat = 0.5
    static let fade = 0.7
    /// From one trophy's middle to the next, in UI pixels.
    static let pitch: CGFloat = 52
    /// A dot's size, in UI pixels.
    static let dot: CGFloat = 3
    /// How far a swipe goes before it steps, in points.
    static let swipe: CGFloat = 20

    private var tiers: [Trophy.Tier] { Trophy.tiers }
    private var held: Int { Trophy.held(count) ?? 0 }
    private var at: Int { shown ?? held }
    /// Before the first finish there's nothing to step through yet.
    private var first: Bool { count == 0 }

    var body: some View {
        PixelVStack(alignment: .center, spacing: Space.gap) {
            strip
            dots
            PixelVStack(alignment: .center, spacing: Space.line) {
                PixelText(name, face: .small, color: theme.muted)
                PixelText(line, face: .small, color: theme.gold)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .pad(.horizontal, Space.screen)
        }
        .frame(maxWidth: .infinity)
        .pad(.vertical, Space.panel)
        .filmMount()
        .contentShape(Rectangle())
        .gesture(DragGesture(minimumDistance: Self.swipe).onEnded { v in
            if abs(v.translation.width) > abs(v.translation.height) { go(at + (v.translation.width < 0 ? 1 : -1)) }
        }, including: first ? .none : .all)
        .animation(.spring(duration: 0.35, bounce: 0.3), value: at)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(name.capitalized). \(line)")
        #if DEBUG
        // `-trophy-show <n>`: the case stepped to the trophy won at n (its milestone), for screenshots.
        .onAppear { if let n = DevArgs.value("-trophy-show").flatMap(Int.init), let i = tiers.firstIndex(where: { $0.from == n }) { go(i) } }
        #endif
        .accessibilityAdjustableAction { d in
            switch d {
            case .increment: go(at + 1)
            case .decrement: go(at - 1)
            @unknown default: break
            }
        }
    }

    private func go(_ i: Int) {
        guard !first else { return }
        let i = min(max(i, 0), tiers.count - 1)
        shown = i == held ? nil : i
    }

    /// The trophies in their row, the one in front in the middle; the arrows at the ends.
    private var strip: some View {
        // The row is wider than the case: it lies over one slot's room, so it never widens the column it's in.
        slot(at).hidden()
            .frame(maxWidth: .infinity)
            .overlay {
                HStack(alignment: .center, spacing: 0) {
                    ForEach(tiers.indices, id: \.self) { slot($0) }
                }
                .offset(x: px * Self.pitch * (CGFloat(tiers.count - 1) / 2 - CGFloat(at)))
                .fixedSize()
            }
            .clipped()
            .overlay {
                if !first {
                    HStack(spacing: 0) {
                        arrow("chevron-left", enabled: at > 0) { go(at - 1) }
                        Spacer()
                        arrow("chevron-right", enabled: at < tiers.count - 1) { go(at + 1) }
                    }
                }
            }
    }

    private func slot(_ i: Int) -> some View {
        let tier = tiers[i], front = i == at
        let scale = front ? 1 : Self.side
        return Button { go(i) } label: {
            PixelVStack(alignment: .center, spacing: Space.tight) {
                TrophyCup(tier: tier, count: i == held && !first ? count : nil, grey: count < tier.from)
                    .scaleEffect(scale)
                    .frame(width: px * Trophy.width * scale, height: px * Trophy.height * scale)
                PixelText("\(tier.from)", face: .small, color: theme.muted).opacity(front ? 0 : 1)
            }
            .opacity(front ? 1 : Self.fade)
            .frame(width: px * Self.pitch)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        // Not `disabled`: a plain button dims what it holds when disabled, and the one in front is in full.
        .allowsHitTesting(!front && !first)
    }

    /// An arrow at the strip's end. Not an element of its own: the case is one adjustable element, and
    /// VoiceOver steps it by swiping up and down.
    private func arrow(_ icon: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            PixelIcon(icon, color: enabled ? theme.muted : theme.dim)
                .pad(Space.screen)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .allowsHitTesting(enabled)
    }

    private var dots: some View {
        PixelHStack(spacing: Space.gap) {
            ForEach(tiers.indices, id: \.self) { i in
                (i == at ? theme.gold : theme.dim).frame(width: px * Self.dot, height: px * Self.dot)
            }
        }
        .accessibilityHidden(true)
    }

    private var name: String { first ? EndWords.firstTrophy : EndWords.trophyName(tiers[at]) }

    private var line: String {
        guard !first else { return EndWords.firstLine }
        let tier = tiers[at]
        if at == held { return EndWords.held(count, next: tiers.indices.contains(at + 1) ? tiers[at + 1] : nil) }
        return count >= tier.from ? EndWords.earned(tier) : EndWords.toCome(tier)
    }
}

/// Before the first finish, under the case (18 Dec 2026, the wireframe's D and E): the game in play
/// closest to its ending (the furthest along of the started ones: its box, name, chapter, bar and
/// percentage, CONTINUE), or with nothing started a free classic to start (the first of Installer.freeOffer
/// not finished: PLAY, which brings it in first if it isn't here, as Home's pick does). No time to go: it isn't measured.
struct FirstTrophyCard: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let play: (Game, Int?) -> Void

    /// The started game furthest along whose playthrough hasn't reached its ending; in development builds
    /// `-trophy-start` shows the free classic instead, as if nothing were started.
    private var closest: Game? {
        #if DEBUG
        if DevArgs.has("-trophy-start") { return nil }
        #endif
        return library.games.filter { library.started($0) && !library.playthroughFinished($0) }
            .max { library.progress(for: $0) < library.progress(for: $1) }
    }

    private var free: Game? {
        let offer = Installer.freeOffer.compactMap(Catalog.game)
        return offer.first { !library.isCompleted($0) } ?? offer.first
    }

    var body: some View {
        if let game = closest {
            card(game, kicker: EndWords.closest) {
                SaveStoryLines(save: library.continueSave(for: game), compact: true)
                ProgressLine(game: game, style: .slim)
            } button: {
                ContinueButton(game: game, play: play)
            }
        } else if let game = free {
            card(game, kicker: EndWords.startHere) {
                PixelText(game.hours.isEmpty ? EndWords.freeWith : "\(EndWords.freeWith) · \(game.hours)", face: .small, color: theme.muted)
                PixelText(EndWords.oneEndingAway, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            } button: {
                ContinueButton(game: game, play: play, bringIn: { Installer.pick(game, into: library) })
            }
        }
    }

    /// The card: the box (it opens the game's page), the kicker, the name, the lines, the button.
    private func card(_ game: Game, kicker: String, @ViewBuilder lines: () -> some View,
                      @ViewBuilder button: () -> some View) -> some View {
        PixelHStack(alignment: .top, spacing: Space.panel) {
            NavigationLink(value: game) {
                CoverFill(name: game.smallCover).pixelShadow(depth: Space.line)
            }
            .buttonStyle(.plain)
            PixelVStack(alignment: .leading, spacing: Space.gap) {
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelText(kicker, face: .small, color: theme.muted)
                    PixelText(game.shortTitle, color: theme.cream).lineLimit(1)
                    lines()
                }
                button()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .pixelCard()
        .pixelShadow(depth: Space.line)
    }
}

/// The first ending's place, before there is one (the wireframe's D and E): one frame of film, empty and
/// quiet, the size of every frame in the cabinet.
struct FirstEndingFrame: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    /// How far it's faded: a place, not a frame.
    static let fade = 0.6

    var body: some View {
        FilmStrip(scale: FilmFrame.small) {
            Palette.filmBase.overlay {
                PixelText(EndWords.firstEnding, face: .small, color: theme.dim)
                    .multilineTextAlignment(.center)
            }
        }
        .pad(.all, FilmFrame.mount)
        .frame(width: px * FilmFrame.width(scale: FilmFrame.small))
        .filmMount()
        .opacity(Self.fade)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(EndWords.firstEnding)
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
            FilmStrip(scale: scale) { picture }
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
        .clipped()     // here as well as in FilmStrip: the develop and the shimmer's band need the still's own box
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

/// The film itself, the one way it is drawn (a finished game's frame and the first ending's empty place):
/// a row of sprocket holes, the picture (`content`, one still's size at `scale`), the holes again, inside the
/// film's dark edge.
private struct FilmStrip<Content: View>: View {
    @Environment(\.px) private var px
    let scale: CGFloat
    @ViewBuilder let content: Content
    var body: some View {
        PixelVStack(spacing: 0) {
            Sprockets()
            content
                .frame(width: px * FilmFrame.stillWidth * scale, height: px * FilmFrame.stillHeight * scale)
                .clipped()
            Sprockets()
        }
        .pad(.horizontal, FilmFrame.edge)
        .background(Palette.filmBase)
    }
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
        // One container, modal as a whole: the trait on the bare stack went to its pieces, and the ✕
        // (its own overlay) was the modal one, so VoiceOver had nothing else (Twin, 16 Dec 2026). The escape
        // gesture closes it, as the ✕ and a tap on the dark do.
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape, close)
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
