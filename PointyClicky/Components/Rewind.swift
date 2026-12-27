// Android: components/Rewind.kt (RewindBoard, RewindPage; the phone layouts only: Android is phones only) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Rewind's words, shared by the page (RewindPage) and the sheet in play (RewindSheet).
enum RewindWords {
    /// With no moments yet.
    static let nothingYet = "Nothing to rewind to yet. Quicksave, or Save this moment from the pause menu."
    /// In play, the game wouldn't save where you are (a cutscene): no rewind (through the copy editor, 9 Dec 2026).
    static let cantKeep = "\(cantSave), so we haven't rewound. Try again in a moment."
    /// The toast when Quicksave or Save this moment meets such a scene.
    static let cantSave = "Can't save during this scene"
    /// From a game's page, where you are couldn't be copied (there was room): no rewind.
    static let couldntKeep = "We couldn't save where you are, so we haven't rewound. Your saves are untouched."
    /// In play, a scene that refuses every load while you're in it (Monkey Island 2's coffin): no
    /// rewind, nothing kept (through the copy editor, 9 Dec 2026). From a game's page the game
    /// starts in the moment, which every scene allows, so the page never says it.
    /// In play, the very beginning chosen but the game wouldn't save where you are: no new game.
    static let cantStartAgain = "\(cantSave), so we haven't started again. Try again in a moment."
    /// (Through the copy editor, 26 Dec 2026.) The way that always works is said (a player in Steel Sky's restore panel, 26 Dec 2026): from the
    /// game's page, Rewind starts the game in the moment.
    static let sceneHolds = "This scene won't let us rewind. Leave the game and use Rewind on its page instead. Rewind there works from anywhere."
    /// In play or from a game's page, the player's own kept moments fill every kept slot (seams
    /// make room for themselves): no rewind (through the copy editor, 9 Dec 2026).
    static let noRoom = "Every kept slot holds a moment you saved, so there's no room to keep where you are. We haven't rewound."
    /// The button that keeps where you are (the pause menu, an empty Rewind), and how it's spoken.
    static let saveMoment = "Save this moment"
    static let saveMomentSpoken = "Save this moment, save game"
    /// The timeline's first entry: a new game, from the game's opening (13 Dec 2026, from a
    /// review: a game that boots into its autosave couldn't be started again). Its kind's line,
    /// and how it's spoken (through the copy editor, 13 Dec 2026).
    static let beginning = "The very beginning"
    static let beginningKind = "New game"
    static let beginningSpoken = "The very beginning, new game"
    /// Its picture's icon: home, where the game starts out from.
    static let beginningIcon = "home"
}

/// Rewind, on every screen (docs/ipad/wireframes, frames 11 to 13 and 22): the page from a game's
/// details (RewindPage) and the sheet over a paused game (RewindSheet) are this one board. The
/// chosen moment big; under it the timeline, oldest on the left, opened at its right end, which
/// is NOW (where you are: not a moment to rewind to); beside it (`beside`: an iPad on its side,
/// a phone's game) or under it the moment's card, the iPhone's SaveCard without a box, Rewind
/// to here and the line under it. The moments are quicksaves and kept moments, never autosaves;
/// the place kept before a rewind ("Before you went back") stands apart in the timeline, a seam.
/// First of all, at the timeline's left end, the very beginning (`beginning`): a new game, which asks
/// Start again's confirm (StartAgainDialog) and does what the page's Start a new game does.
/// Every entry is exactly its tile's width, its words wrapping inside (`entryWidth`); the strip
/// opens at its right end, the newest and NOW in view. Its colour is the theme's: gold from a game's page, the game's purple in play.
struct RewindBoard<Trailing: View>: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout
    @Environment(\.bigScreen) private var bigScreen
    @Environment(Library.self) private var library
    /// Oldest first.
    let moments: [SaveSlot]
    /// Where you are now: the picture at the timeline's end (nil, NOW without one); NOW only
    /// where there is a place to be (`showsNow`).
    let now: UIImage?
    var showsNow = true
    /// What the heading says at its end: the way back and the count, or the count and the ✕ (CloseButton).
    @ViewBuilder let trailing: Trailing
    var busy = false
    /// With no moments yet, a way to keep one now (in play: the pause menu's Save this moment).
    var saveMoment: (() -> Void)? = nil
    /// Why the last rewind (or the very beginning) didn't happen, under the button (red).
    var refused: String? = nil
    /// The card beside the picture rather than under it: play on a phone (its layout `compact`,
    /// as every phone's, but always on its side: RewindSheet says so); else as the layout says
    /// (an iPad on its side).
    var beside: Bool? = nil
    /// The heading (REWIND, a dotted leader, `trailing`); off where a dialog's title bar says it
    /// (upright over the Adventure Deck's game: RewindSheet).
    var heading = true
    /// The picture's column on a phone's sheet, in pixels (`Wide.rewindPicturePhone` unless the
    /// room is less: the Adventure Deck's upper half).
    var pictureColumn: CGFloat = Wide.rewindPicturePhone
    /// The very beginning, first in the timeline, chosen: nil where there's no save to come back
    /// from (the caller asks Start again's confirm).
    var beginning: (() -> Void)? = nil
    let rewind: (SaveSlot) -> Void
    @State private var picked: Int?
    /// The timeline runs on past its left or right edge: that edge fades, so a tile cut there shows no scraps.
    @State private var more = Edges()
    private struct Edges: Equatable { var left = false; var right = false }

    init(moments: [SaveSlot], now: UIImage?, showsNow: Bool = true, busy: Bool = false, saveMoment: (() -> Void)? = nil,
         refused: String? = nil, beside: Bool? = nil, heading: Bool = true, pictureColumn: CGFloat = Wide.rewindPicturePhone,
         beginning: (() -> Void)? = nil, @ViewBuilder trailing: () -> Trailing, rewind: @escaping (SaveSlot) -> Void) {
        self.moments = moments; self.now = now; self.showsNow = showsNow; self.busy = busy; self.saveMoment = saveMoment
        self.refused = refused; self.beside = beside; self.heading = heading; self.pictureColumn = pictureColumn
        self.beginning = beginning; self.trailing = trailing(); self.rewind = rewind
    }

    /// Side by side.
    private var sideBySide: Bool { beside ?? (layout == .wide) }
    /// A phone's sheet over its game, on its side: little height, so the scenes a size down,
    /// the picture a set width and the card taking the rest, the gaps the phone's.
    private var tight: Bool { sideBySide && !bigScreen }
    private var gap: CGFloat { tight ? Space.screen : Wide.gutter }

    private var chosen: SaveSlot? { moments.first { $0.slot == picked } ?? moments.last }

    /// The reassurance under Rewind to here (through the copy editor, 8 Dec 2026).
    static var kept: String { "Your progress so far is saved before you rewind." }
    /// Under the NOW picture.
    static var here: String { "You are here" }
    /// NOW's frame: three pixels drawn, two gone.
    private static var dash: [CGFloat] { [3, 2] }
    /// The shade behind the NOW tag.
    private static var tagShade: Double { 0.8 }

    var body: some View {
        PixelVStack(alignment: .leading, spacing: tight ? Space.header : Space.screen) {
            if heading { headingRow }
            if moments.isEmpty {
                // Nothing kept yet: the iPhone's own line, not an empty strip ending at NOW; the
                // very beginning, where there is one, still above it.
                if beginning != nil { timeline }
                PixelText(RewindWords.nothingYet, face: .small, color: theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                if let refused {
                    PixelText(refused, face: .small, color: theme.red).fixedSize(horizontal: false, vertical: true)
                }
                if let saveMoment {
                    PixelButton(RewindWords.saveMoment, icon: "star", style: .primary, caps: true, action: saveMoment)
                        .accessibilityLabel(RewindWords.saveMomentSpoken)
                }
            } else if tight {
                PixelHStack(alignment: .top, spacing: gap) {
                    PixelVStack(alignment: .leading, spacing: Space.header) { picture; timeline }
                        .pixels(width: pictureColumn)
                    card
                }
            } else if sideBySide {
                PixelHStack(alignment: .top, spacing: gap) {
                    PixelVStack(alignment: .leading, spacing: gap) { picture; timeline }
                    card.pixels(width: Wide.rewindCard)
                }
            } else {
                PixelVStack(alignment: .leading, spacing: gap) { picture; timeline; card }
            }
        }
    }

    private var headingRow: some View {
        // One optical centre, as a title bar's (STYLE.md): the word and what trails it centred on one
        // line, the leader on the word's baseline.
        HStack(alignment: .center, spacing: px * Space.gap) {
            HStack(alignment: .bottom, spacing: px * Space.gap) {
                PixelText("REWIND", face: .display, color: theme.amber).fixedSize()
                DottedLeader().frame(height: px).padding(.bottom, px)
            }
            trailing
        }
    }

    /// The chosen moment, as big as its column, crisp (SceneImage).
    @ViewBuilder private var picture: some View {
        if let s = chosen, let image = library.picture(of: s) {
            SceneImage(picture: image, banner: tight ? Wide.rewindScenePhone : Wide.rewindScene).pixelShadow(depth: 2)
        }
    }

    /// The very beginning (oldest of all, so first), the moments and NOW, scrolling sideways;
    /// opened at its right end, the newest and NOW in view, the beginning a scroll to the left.
    private var timeline: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            PixelHStack(alignment: .top, spacing: gap) {
                if let beginning {
                    Button { Sfx.play(.tap); beginning() } label: { veryBeginning }
                        .buttonStyle(.plain)
                        .disabled(busy)
                        .accessibilityLabel(RewindWords.beginningSpoken)
                }
                ForEach(moments, id: \.slot) { s in
                    Button { if picked != s.slot { Sfx.play(.tap); picked = s.slot } } label: { moment(s) }
                        .buttonStyle(.plain)
                        // The seam: a break either side, the timeline carrying on after it.
                        .pad(.horizontal, s.isSeam ? Space.row : 0)
                        .accessibilityLabel(s.isSeam ? "\(SaveFiles.seamName), \(SaveFiles.keptName), \(Format.date(s.date))"
                                                     : "\(SaveFiles.label(s.kind)), \(Format.date(s.date))")
                        .accessibilityAddTraits(s.slot == chosen?.slot ? .isSelected : [])
                }
                if showsNow { nowMoment(now) }
            }
            // Room for the outlines round a thumb and its shadow.
            .pad(.horizontal, Space.row)
            .pad(.vertical, Space.row)
        }
        .defaultScrollAnchor(.trailing)
        // Where the strip runs on past an edge, that edge fades over a tile's width: a tile cut by the
        // edge shows no scraps of its words (a fade, not a snap: the strip opens at its right end, and
        // a tile's width never divides the column's).
        .onScrollGeometryChange(for: Edges.self) { g in
            Edges(left: g.contentOffset.x + g.contentInsets.leading > 1,
                  right: g.contentOffset.x + g.containerSize.width < g.contentSize.width + g.contentInsets.trailing - 1)
        } action: { _, v in more = v }
        .mask {
            HStack(spacing: 0) {
                edgeFade(.leading).frame(width: more.left ? px * (entryWidth + gap) : 0)
                Color.black
                edgeFade(.trailing).frame(width: more.right ? px * (entryWidth + gap) : 0)
            }
        }
        .padding(.leading, -px * Space.row)     // older ones run off the column's own edge
    }

    /// A timeline edge's fade, clear at the edge over half a tile, then in over the rest: a cut tile's
    /// words are gone, the next whole tile whole.
    private func edgeFade(_ edge: UnitPoint) -> some View {
        LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .clear, location: 0.5),
                               .init(color: .black, location: 1)],
                       startPoint: edge, endPoint: edge == .leading ? .trailing : .leading)
    }

    private func moment(_ s: SaveSlot) -> some View {
        let on = s.slot == chosen?.slot
        return PixelVStack(alignment: .leading, spacing: Space.tight) {
            SaveThumb(image: library.picture(of: s), icon: SaveFiles.icon(s.kind), accent: on, large: !tight)
                .pixelShadow(depth: 2)
                .chosenOutline(theme.amber, on: on)
            // Every tile: its time, then its kind's short word (SaveFiles.tileLabel: the tile rule; the
            // seam's two words a line each on a phone), the seam's in the place's cyan.
            PixelVStack(alignment: .leading, spacing: 0) {
                PixelText(Format.date(s.date), face: .small, color: on ? theme.amber : theme.cream).lineLimit(1)
                PixelText(SaveFiles.tileLabel(s), face: .small, color: s.isSeam ? theme.cyan : theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .pixels(width: entryWidth)
    }

    /// The very beginning: no save, so no picture; its icon in the thumb. On a phone's sheet its
    /// kind's line goes, as the moments' do (its name already takes the column's two lines).
    private var veryBeginning: some View {
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            SaveThumb(image: nil, icon: RewindWords.beginningIcon, accent: true, large: !tight).pixelShadow(depth: 2)
            PixelVStack(alignment: .leading, spacing: 0) {
                PixelText(RewindWords.beginning, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                if !tight {
                    PixelText(RewindWords.beginningKind, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .pixels(width: entryWidth)
    }

    /// Every entry's column, the rule for the whole timeline: exactly its tile's width (the gap
    /// between them is the strip's), its words wrapping inside it, never into the next. Only the
    /// seam stands further apart (a break either side).
    private var entryWidth: CGFloat { (tight ? SaveThumb.size : SaveThumb.largeSize).width }

    /// NOW: the current place in a cyan dashed frame; not a moment to tap.
    private func nowMoment(_ image: UIImage?) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.tight) {
            SaveThumb(image: image, icon: "play", large: !tight)
                .overlay(alignment: .topLeading) {
                    PixelText("NOW", face: .small, color: theme.cyan)
                        .padding(.horizontal, px)
                        .background(theme.shroud(Self.tagShade))
                        .pad(Space.tight)
                }
                .chosenOutline(theme.cyan, dash: Self.dash)
            PixelText(Self.here, face: .small, color: theme.cyan).fixedSize(horizontal: false, vertical: true)
        }
        .pixels(width: entryWidth)
        .accessibilityElement(children: .combine)
    }

    /// The chosen moment's card: the iPhone's (SaveCard) without a box, Rewind to here, and
    /// what happens to where you are.
    @ViewBuilder private var card: some View {
        if let s = chosen {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                SaveCard(save: s, heading: SaveFiles.label(s).uppercased(), headingAccent: true)
                PixelVStack(alignment: .leading, spacing: Space.row) {
                    // Big where its words fit whole; the regular size in a narrow card (the Adventure Deck's half on a Duo).
                    ViewThatFits(in: .horizontal) {
                        rewindButton(s, big: true)
                        rewindButton(s, big: false)
                    }
                    if let refused {
                        PixelText(refused, face: .small, color: theme.red).fixedSize(horizontal: false, vertical: true)
                    } else {
                        PixelText(Self.kept, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            .pixelCard(pad: tight ? Space.panel : Wide.panelPad, raised: true)
        }
    }

    private func rewindButton(_ s: SaveSlot, big: Bool) -> some View {
        PixelButton("Rewind to here", style: .primary, fullWidth: true, big: big) { rewind(s) }
            .accessibilityLabel("Rewind to here, load this save")
            .disabled(busy)
    }
}

/// Rewind as a dialog in the Adventure Deck's upper half (RewindSheet `upstairs`): the title bar
/// says Rewind, the count and its ✕ (CloseButton), as every box you opened; the board a phone's sheet beside,
/// its picture column whatever the half leaves beside a readable card (`Wide.rewindCardLeast`),
/// or, where that's less than `Wide.rewindPictureLeast`, the card under a smaller picture.
struct RewindDialog<Board: View>: View {
    @Environment(\.px) private var px
    let count: Int
    let close: () -> Void
    /// The board, told whether its card goes beside and the picture column's width (pixels).
    @ViewBuilder let board: (_ beside: Bool, _ column: CGFloat) -> Board

    var body: some View {
        GeometryReader { geo in
            let room = (min(geo.size.width, px * Space.wideDialog) / px).rounded(.down) - Space.panel * 2
            let column = min(Wide.rewindPicturePhone, room - Space.screen - Wide.rewindCardLeast)
            let beside = column >= Wide.rewindPictureLeast
            PixelDialog(title: "Rewind", width: Space.wideDialog, note: RewindPage.count(count), close: close) {
                board(beside, beside ? column : Wide.rewindPicturePhone)
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
    }
}

/// A game's moments as a page of its own, every screen (frames 11, 12 and 21), opened from
/// "Rewind · N moments" on its details; still under Library (or Add). The game's name in the
/// heading goes back to its page. Rewinding starts the game from that moment. NOW is the save
/// Continue loads, so the timeline holds the others; the very beginning first, wherever there is
/// such a save to come back from (Start again's confirm, as the page's Start a new game).
struct RewindPage: View {
    @Environment(\.theme) private var theme
    @Environment(\.dismiss) private var dismiss
    @Environment(Library.self) private var library
    let game: Game
    let play: (Game, Int?) -> Void
    @State private var refused: String?
    /// The very beginning chosen: Start again's confirm is up.
    @State private var startingAgain = false

    var body: some View {
        let here = library.continueSave(for: game)
        let moments = Array(library.moments(for: game).filter { $0.slot != here?.slot }.reversed())
        ScrollView {
            PixelVStack(alignment: .leading, spacing: Space.screen) {
                RewindBoard(moments: moments, now: here.flatMap(library.picture), showsNow: here != nil,
                            refused: refused, beginning: here == nil ? nil : { startingAgain = true }) {
                    Button { Sfx.play(.back); dismiss() } label: {
                        PixelHStack(spacing: Space.tight) {
                            PixelIcon("chevron-left", color: theme.cream)
                            PixelText(game.title, face: .small, color: theme.cream).lineLimit(1)
                        }
                    }
                    .accessibilityLabel("Back to \(game.title)")
                    PixelText("· " + RewindPage.count(moments.count), face: .small, color: theme.muted).fixedSize()
                } rewind: { s in
                    // Where you are kept as a moment first; if it can't be, no rewind.
                    switch library.keepPlace(game) {
                    case .kept, .nothing: refused = nil; play(game, s.slot)
                    case .noRoom: refused = RewindWords.noRoom
                    case .failed: refused = RewindWords.couldntKeep
                    }
                }
                // Saves from another copy of the game may not load (Edition).
                if Edition.mismatch(game) {
                    PixelText("These saves were made with a different copy of the game, so some may not load.", face: .small, color: theme.red)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .pad(Space.screen)
        }
        .background(theme.ink.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .overlay { if startingAgain { StartAgainDialog(game: game, close: { startingAgain = false }, play: play) } }
    }

    /// "4 moments", as the button that opens it says.
    static func count(_ n: Int) -> String { "\(n) \(n == 1 ? "moment" : "moments")" }
}
