// Android: design/Pixel.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

// MARK: - The pixel grid
//
// Every length in the UI is a multiple of one "pixel" (`px`, in points), and
// that pixel is the VGA game's: the whole-device-pixel zoom a 320×200 game
// gets when it fills the screen in landscape. iPhone 17 Pro: 6 device pixels
// (2pt); iPhone 17: 5. It is the same number on the shelf and
// in play, so Guybrush and the button beside him are drawn at one pixel.
// A 640×480 game draws its own picture at its own (smaller) zoom; the chrome
// over it stays at the VGA pixel, because that is the app's resolution.

/// Which of the three layouts a window gets, by its width in UI pixels alone (never the
/// way up: an iPad window can be any size). docs/ipad/PLAN.md, "The design system".
enum Layout: Equatable {
    /// The iPhone's, as it has always been: an iPhone, or a narrow iPad window.
    case compact
    /// An iPad upright: one wide column (the hero full width, then two columns).
    case regular
    /// An iPad on its side: the dashboard (the hero and Also in play side by side).
    case wide

    init(width: CGFloat) {
        self = width >= Wide.least ? .wide : width >= Wide.regular ? .regular : .compact
    }
}

private struct LayoutKey: EnvironmentKey { static let defaultValue = Layout.compact }

/// The layouts' measures, in UI pixels: the thresholds, named here once, the big screens'
/// own, and the shared components' on every screen (a phone's are named `…Phone`). Named
/// for where they began (the iPad); Android's twin has the same name.
enum Wide {
    /// The least window width for the regular layout: an iPad mini upright (298) and
    /// up; the biggest iPhone is 220.
    static let regular: CGFloat = 280
    /// The least window width for the wide layout: an 11-inch on its side (472) and up;
    /// the 13-inch upright is 413.
    static let least: CGFloat = 440
    /// Also in play's column beside the hero.
    static let column: CGFloat = 184
    /// The gap between the dashboard's columns, and between covers on the shelf.
    static let gutter: CGFloat = 10
    /// Above Your collection.
    static let shelfGap: CGFloat = 18
    /// An Also in play card: its least height, and the gap round and inside it.
    static let card: CGFloat = 56
    static let cardGap: CGFloat = 6
    /// Also in play shows at most this many (an iPad upright two rows of two; a phone one
    /// column); the rest are in the Library. On its side, as many as stand beside the hero.
    static let uprightCards = 4
    /// The hero's scene is never taller than this share of its width: a banner, as the
    /// wireframe draws it (a game without a verb bar is cropped to it, round its middle).
    static let sceneHeight: CGFloat = 0.41
    /// How far the box hangs below the scene's foot.
    static let boxOverhang: CGFloat = 20
    /// The header's wordmark, in device pixels per image pixel (crisp at any UI pixel):
    /// on its side the iPad has room for 3, upright 2.
    static let logoWide: CGFloat = 3
    static let logoRegular: CGFloat = 2

    // Add and Library (docs/ipad/wireframes, frames 2 to 4): the catalogue and a game's details.
    /// The details panel beside the catalogue, on its side; and a game's details as their
    /// own screen, never wider than an upright 11-inch's column (centred beyond it).
    static let panel: CGFloat = 189
    static let page: CGFloat = 317
    /// Inside the details panel; and between a game's details' sections (the wireframe's room).
    static let panelPad: CGFloat = 7
    static let section: CGFloat = 12
    /// Between the catalogue's boxes, across and down (four across beside the panel,
    /// five upright: as many 56-wide boxes as the width holds).
    static let coverGap: CGFloat = 8
    static let coverRows: CGFloat = 8
    /// A box's full title under it, at most this many lines.
    static let coverLines = 3
    /// The chosen box's amber outline, and the dark gap between it and the box.
    static let chosenLine: CGFloat = 2
    /// The Library's bar under each box: thicker than the iPhone's, the box's width.
    static let shelfBar: CGFloat = 7
    /// A details scene's height for its width (the site's header scenes, 320×144).
    static let detailsScene: CGFloat = 0.45
    /// How much of the box stands on the scene's foot: the panel's and the page's; the
    /// rest hangs below beside the title.
    static let panelBoxOver: CGFloat = 14
    static let pageBoxOver: CGFloat = 26
    /// The search field's height.
    static let search: CGFloat = 22

    // Rewind (docs/ipad/wireframes, frames 11 to 13; Components/Rewind.swift).
    /// The chosen moment's card beside its picture, on its side.
    static let rewindCard: CGFloat = 151
    /// The chosen moment's picture: its height for its width (the wireframe's 300×172).
    static let rewindScene: CGFloat = 0.57
    /// A phone's Rewind sheet in play (frame 22): the picture's column, the card taking the rest.
    static let rewindPicturePhone: CGFloat = 150
    /// Upright over the Adventure Deck's game (RewindSheet `upstairs`): the least card that still
    /// reads beside the picture, and the least picture column worth having beside it (less, and the
    /// card goes under the picture).
    static let rewindCardLeast: CGFloat = 136
    static let rewindPictureLeast: CGFloat = 80
    /// Its height for its width: a shallower banner, so the sheet fits a phone's height whole.
    static let rewindScenePhone: CGFloat = 0.4

    // The first launch (docs/ipad/wireframes, frames 14 and 16; Components/FirstAdventure.swift).
    /// A free game's scene on its card, and how far its box hangs below it: on its side, upright.
    static let welcomeScene: CGFloat = 74
    static let welcomeBoxBelow: CGFloat = 34
    static let welcomeSceneUpright: CGFloat = 40
    static let welcomeBoxBelowUpright: CGFloat = 50
    /// On a phone (frame 20): a shallower scene, the box a little further over it.
    static let welcomeScenePhone: CGFloat = 44
    static let welcomeBoxBelowPhone: CGFloat = 40

    // Play on its side (PixelScale.framed; the rules, PlayRules G1–G10).
    /// the studio's rule (23 Nov 2026): the game about this share of the window's width, at the
    /// nearest crisp size; never wider than `playWidest`, so the buttons keep their border.
    static let playShare: CGFloat = 0.75
    static let playWidest: CGFloat = 0.82
    /// Never taller than this share of the window's height.
    static let playTallest: CGFloat = 0.9
    /// A play button's key (its 14-pixel icon and 5 each side), and its label's line under it.
    static let playKey: CGFloat = 24
    static let playLabel: CGFloat = 9
    /// A button and its label, as tall as they stand (the key, a row's gap, the label).
    static var playButton: CGFloat { playKey + Space.row + playLabel }

    // Pinch to immersive (where PixelScale.canImmerse): Framed and Immersive, and only a pinch on
    // the play surface between them (11 Dec 2026; PlayPinch, TouchLayer.pinch). The tunables:
    /// How far the two fingers' span must change, in points, before a pinch is a pinch: anything
    /// less stays two fingers resting or sliding (from 1.10.0 the right button, TwoTap; a wander past it is none).
    static let pinchThreshold: CGFloat = 36
    /// On release, the share of the way to the other layout past which it goes there.
    static let pinchCommit: CGFloat = 0.5
    /// ...or a flick: the span changing at least this fast (its ratio a second) over the last
    /// `pinchFlickWindow` seconds before the fingers lift, in the pinch's direction and at least
    /// `pinchFlickLeast` of the way. Measured only on release: a slow pinch never completes itself.
    static let pinchFlick: CGFloat = 1.5
    static let pinchFlickLeast: CGFloat = 0.15
    static let pinchFlickWindow: Double = 0.08
    /// Past either layout the picture goes on a little, this share of the way, then stiffens.
    static let pinchStretch: CGFloat = 0.08
    /// The snap to a layout on release: a spring this long, this bouncy (11 Dec 2026: gentler).
    static let pinchSnap: Double = 0.5
    static let pinchBounce: Double = 0.0
    /// Back to Framed, as the game lands: the buttons slide in from their edges over this
    /// long, one after another, each this share of the way after the last. (Out to Immersive they
    /// go with the fingers, all at the game's pace.)
    static let pinchFollow: Double = 0.24
    static let pinchStagger: CGFloat = 0.08
    /// They set off this share of the way through the game's landing (`pinchSnap`), not after it.
    static let pinchFollowAt: Double = 0.4
    /// The hint under the Framed game (PinchHint): a beat after the game is on screen, it fades
    /// in over `pinchHintFade`, stays `pinchHintStays`, and fades out (Reduce Motion: no fade).
    static let pinchHintAfter: Double = 1.5
    static let pinchHintStays: Double = 4
    static let pinchHintFade: Double = 0.4
    /// Reduce Motion: the dip to black and back between the layouts, each way, in seconds.
    static let pinchDip: Double = 0.18

    // Play upright: the Adventure Deck (docs/ipad/wireframes, frame 10; Components/Deck.swift;
    // PlayStageReader.deck). A strict 50/50 split (9 Dec 2026), a little retro computer:
    // the upper half the game alone, centred at its crisp zoom; a clear band across the middle;
    // the lower half the deck, one housing (the base of a laptop) holding the strip and under it
    // the surface: the trackpad, or the keyboard, the actions or NudgeAI in its place. The same
    // on a flat iPad and an opened iPhone Duo stood up like a laptop, the fold in the band.
    /// The one step of the whole composition: game to band, band to housing, housing to the
    /// screen's foot, and inside the housing round the strip and the surface. Nothing in the
    /// deck chooses its own margins.
    static let deckRhythm: CGFloat = Space.screen
    /// The band across the middle that nothing crosses: an iPad's (the rhythm), and the Duo's over
    /// its fold (Fold; UIHinge gives no geometry, so it is the crease and a little either side).
    static let deckBand: CGFloat = deckRhythm
    static let foldBand: CGFloat = 16
    /// The least room either side of the game (and so of the housing under it, the game's width).
    static let deckInset: CGFloat = Space.row
    /// The least surface worth having; a window that leaves less plays as the phone does.
    static let deckLeast: CGFloat = 100
    /// The deck's size rule (no whole-arm moves): the trackpad is never taller than
    /// this many phone swipes (`TouchLayer.reach`, the finger travel that crosses the game top
    /// to bottom on every screen). A half taller than that centres the housing in it, the spare height
    /// shared above and below.
    static let deckReach: CGFloat = 1.25
    /// How far the dots swell round a finger, in pixels; a tap's ring of bigger dots spreads from
    /// inside it to past it in `deckRippleSteps` steps of `deckRippleStep` seconds, then is gone.
    static let deckDimple: CGFloat = 28
    static let deckRippleSteps = 5
    static let deckRippleStep: Double = 0.07
    /// The ring's thickness, in pixels.
    static let deckRingBand: CGFloat = 4
    /// A button held: the glow under the finger, this strong (the dimple is 1) and this many dimples wide.
    static let deckGlow: Double = 0.7
    static let deckGlowWide: CGFloat = 1.6
    /// The housing's round corners, in pixels (a laptop's: 9 Dec 2026), and the surface's
    /// inside it, a rhythm's step in, so the two curves run together.
    static let deckHousingCorner: CGFloat = 14
    static let deckCorner: CGFloat = deckHousingCorner - deckRhythm
    /// The dot field: a dot every this many pixels.
    static let deckDots: CGFloat = 7
    /// The deck's keyboard: rows as tall as the deck allows up to this (the TypeBox's are at most 26).
    static let deckKeyTallest: CGFloat = 40
    /// The deck's Settings (wireframe 31, frame e): a row of steps, its cells stretched like faders.
    static let deckStep: CGFloat = 12

    // The secondary screens (docs/ipad/PLAN.md, step 9b; docs/STYLE.md, "Big screens").
    /// A dialog that teaches or explains (Settings, the pause menu, Why it's the best) on a big
    /// screen (`readingSize`): drawn at `PixelScale.reading`, never wider than this (in its own
    /// pixels), with this much room inside.
    static let readingDialog: CGFloat = 260
    static let dialogPad: CGFloat = 8
    /// A page opened on its own (MT-32 sound, Licences, a readme: `standalonePage`): never wider
    /// than this, at the page's left margin.
    static let reading: CGFloat = 300
}

private struct PixelScaleKey: EnvironmentKey {
    static let defaultValue: CGFloat = 2
}

extension EnvironmentValues {
    var px: CGFloat {
        get { self[PixelScaleKey.self] }
        set { self[PixelScaleKey.self] = newValue }
    }
    /// The window's layout (Layout): the one question the iPad's layouts ask
    /// (docs/ipad/PLAN.md), never "is this an iPad".
    var layout: Layout {
        get { self[LayoutKey.self] }
        set { self[LayoutKey.self] = newValue }
    }
    /// The window is a big screen's (PixelScale.isBig), in play as on the shelf.
    @Entry var bigScreen = false
    /// Inside a dialog drawn at the reading size (`readingSize`): its room and width are the big screen's.
    @Entry var readingDialog = false
    /// The window and its safe area (PixelGrid): where every overlaid box keeps clear of (Overlay).
    @Entry var screen = ScreenEdges()
    /// Where a row of tabs is drawn (PixelTabs): set by the box it sits in, nil on a screen's ink.
    @Entry var tabsSurface: TabsSurface? = nil
}

/// The window, in points, and its safe area: the Dynamic Island or notch, the home bar, the
/// rounded corners. Read by Overlay, so a box keeps clear of them even over play, which ignores them.
struct ScreenEdges: Equatable {
    var size: CGSize = UIScreen.main.bounds.size
    var insets = EdgeInsets()
}

enum PixelScale {
    static let vga = CGSize(width: 320, height: 200)

    /// The UI pixel for a window of this size, whichever way it is held: the zoom a
    /// 320×200 game gets on it. A big screen (its short side over the biggest
    /// iPhone's) has its own: 2.5 pt, everything a quarter bigger than an iPhone's
    /// and still crisp (5 screen pixels), or finer where that's too few across (`big`).
    /// Every iPhone is unchanged.
    static func forScreen(_ size: CGSize, displayScale: CGFloat) -> CGFloat {
        isBig(size) ? big(for: size, displayScale: displayScale) : zoom(native: vga, in: size, displayScale: displayScale)
    }
    /// A big screen's UI pixel: `bigScreen`, unless that leaves its long side narrower than the
    /// wide layout needs (`Wide.least`): then the biggest whole number of screen pixels that
    /// leaves it (23 Nov 2026: an opened iPhone Duo is the iPad's design, so it gets the
    /// iPad's canvas, a little finer: 951 pt at 3x, 6 screen pixels, 2 pt, 475 across). Every
    /// iPad keeps `bigScreen` (the mini's 1133 pt is 453 across).
    static func big(for size: CGSize, displayScale: CGFloat) -> CGFloat {
        let across = max(size.width, size.height) * displayScale
        var k = (bigScreen * displayScale).rounded(.down)
        while k > 1, across / k < Wide.least { k -= 1 }
        return k / displayScale
    }
    /// A big screen's window: its short side over the biggest iPhone's (an iPhone on its side
    /// is as wide as the wide layout, so play asks this too: PlayStageReader).
    static func isBig(_ size: CGSize) -> Bool { min(size.width, size.height) > biggestPhone }
    /// The closed iPhone Duo's cover, in points (the simulator's device type, iPhone
    /// Duo.simdevicetype). A closed Duo is a phone (docs/DESIGN.md, "The iPhone Duo").
    static let duoCover = CGSize(width: 466, height: 678)
    /// Its corners in points, from Apple's own mask for it (all four measured 9 Dec 2026): square
    /// on the hinge side (left; the mask's ~5 pt is drawn square), round on the outer side (right,
    /// what UIKit says). ScreenCorner.overridden reads them.
    static let duoCoverCorner = (hinge: CGFloat(0), outer: CGFloat(59))
    /// The biggest phone screen's short side in points: the closed Duo's cover (the 17 Pro Max's is 440).
    static let biggestPhone: CGFloat = duoCover.width
    /// The big screen's UI pixel, in points (docs/ipad/PLAN.md, the studio's choice).
    static let bigScreen: CGFloat = 2.5
    /// A dialog that teaches or explains, on a big screen (`readingSize`): a size up from the
    /// shelf's, still crisp (6 screen pixels).
    static let reading: CGFloat = 3

    /// Play on an iPad on its side (the studio's rule, 23 Nov 2026; docs/ipad/PLAN.md, step 8): the
    /// game about `Wide.playShare` of the window's width at the nearest whole number of screen
    /// pixels a game pixel (an 11-inch: 6, 960 points, 80%), never so wide the border loses its
    /// buttons nor so tall it meets the edges (PlayRules G4; with the side panel open, G5 steps it down).
    static func framed(native: CGSize, in size: CGSize, displayScale: CGFloat) -> CGFloat {
        var k = max((Wide.playShare * size.width * displayScale / native.width).rounded(), 1)
        while k > 1, native.width * k / displayScale > size.width * Wide.playWidest
                || native.height * k / displayScale > size.height * Wide.playTallest { k -= 1 }
        return k / displayScale
    }

    /// Immersive play (pinch out; PlayPinch): the game scaled to fit the window exactly, its
    /// aspect kept, touching its long edges, nothing cropped, nothing else on screen (    /// 12 Dec 2026: "immersive means scale to fit"; the biggest whole number left bars on all
    /// four sides of the opened Duo). Drawn sharp, as the phone's `fill` is (`sharp`, PlayView).
    static func immersive(native: CGSize, in size: CGSize) -> CGFloat {
        min(size.width / native.width, size.height / native.height)
    }
    /// "Sharp" scaling for a play picture's zoom that isn't whole screen pixels (a phone's `fill`,
    /// Immersive; a whole one comes back as it is): the biggest whole number of
    /// screen pixels a game pixel at or under it (the engine draws there, every pixel a crisp
    /// block), the rest a smooth step (the view's transform, linear), so the edges stay crisp and
    /// no column is wider than its neighbours.
    static func sharp(_ zoom: CGFloat, displayScale: CGFloat) -> CGFloat {
        max((zoom * displayScale + 0.001).rounded(.down), 1) / displayScale
    }
    /// The one rule for where the pinch (and the Framed/Immersive pair) exists: wherever play's
    /// own layout on its side shows the game smaller than `immersive`. Squarer screens: an iPad,
    /// the opened Duo (framed, `framed`), the closed Duo's cover and the iPhone SE (a crisp step
    /// down beside their buttons, `besideButtons`). Never another phone: there the game already
    /// fills the height (`fill`), as big as `immersive`, its buttons in the space beside it.
    static func canImmerse(_ zoom: CGFloat, native: CGSize, in size: CGSize, displayScale: CGFloat) -> Bool {
        (immersive(native: native, in: size) - zoom) * displayScale >= 0.5
    }

    /// The zoom a picture of `native` size gets to fill `size` in landscape: the
    /// game picture scaled to fit exactly, as big as the screen allows (the full
    /// height in landscape), whatever its resolution (11 Nov 2026: no small
    /// box for 640x480 games; 12 Dec 2026: scale to fit), drawn sharp (`sharp`).
    /// The UI's own pixel stays whole (`zoom`).
    static func fill(native: CGSize, in size: CGSize) -> CGFloat {
        let long = max(size.width, size.height), short = min(size.width, size.height)
        return min(long / native.width, short / native.height)
    }

    /// Play on a phone: the picture at `fill`, unless that leaves no `room` beside it for the
    /// corner buttons (a screen nearly the game's shape, as the closed iPhone Duo's cover): then
    /// the biggest crisp size that does, so the buttons sit in margins beside the picture and
    /// never on it (9 Dec 2026: docs/ipad/wireframes, frame 25, option A). A rule of the
    /// screen's shape; every iPhone keeps `fill`.
    static func besideButtons(_ fill: CGFloat, native: CGSize, in size: CGSize, room: CGFloat, displayScale: CGFloat) -> CGFloat {
        let long = max(size.width, size.height)
        guard (long - native.width * fill) / 2 < room else { return fill }
        var k = (fill * displayScale).rounded(.down)
        while k > 1, (long - native.width * k / displayScale) / 2 < room { k -= 1 }
        return k / displayScale
    }

    /// A phone screen nearly square (its short side over this share of its long one: the closed
    /// iPhone Duo's cover, `duoCover`; every iPhone is under a half). Its shelves hide the status
    /// bar, so the logo centres on the whole screen and the cards and the tab bar take its full
    /// width (docs/ipad/wireframes, frame 24); the iPhone keeps its status bar.
    static func isSquat(_ size: CGSize) -> Bool {
        guard size.width > 0, size.height > 0, !isBig(size) else { return false }
        return min(size.width, size.height) / max(size.width, size.height) > squat
    }
    static let squat: CGFloat = 0.6

    static func zoom(native: CGSize, in size: CGSize, displayScale: CGFloat) -> CGFloat {
        let long = max(size.width, size.height), short = min(size.width, size.height)
        let fit = min(long / native.width, short / native.height)
        let whole = (fit * displayScale).rounded(.down) / displayScale
        return (whole >= 1 / displayScale && whole / fit >= 0.78) ? whole : fit
    }
}

// MARK: - Spacing
//
// The few distances the UI is built from, in pixels. If a gap isn't one of
// these, it's wrong.

enum Space {
    static let screen: CGFloat = 8    // the margin round a pane, and between its sections
    static let header: CGFloat = 4    // a section header to what it heads
    static let panel: CGFloat = 5     // inside a card or panel
    static let row: CGFloat = 3       // inside a list row, and between rows
    static let gap: CGFloat = 3       // between things on a line: icon to word, button to button
    static let tight: CGFloat = 2     // between the lines of one thing: a title and its caption
    static let dialog: CGFloat = 180  // a dialog's width, or the room the Overlay leaves if narrower
    static let dialogMargin: CGFloat = 16 // beyond the safe area above and below every overlaid box, and the least from any side of the screen (Overlay)
    static let wideDialog: CGFloat = 340 // every dialog in play on a phone, one width (hints, the pause menu, Settings, Rewind, the Type box): most of a landscape phone, for the big type
    static let line: CGFloat = 1      // one pixel: a rule, the inset of a highlight
    static let barGap: CGFloat = screen - gap // a title bar's section gap, in its row of `gap` spacing: after the box's icon, before the ✕
    static let half: CGFloat = 0.5    // half a pixel, One optical centre's only fraction (STYLE.md): a small word in a bar raised, a tab's word lowered
    static let hud: CGFloat = 14      // the in-play corner buttons' distance from the top and bottom
    static let step: CGFloat = 19     // a step's cell (PixelSteps): with its gap a 22-pixel pitch, 44 points on an iPhone
    static let settingLabel: CGFloat = 36 // the settings' rows' names (SettingRows), small type: Behind the game on two lines
    static let settingLabelLarge: CGFloat = 48 // the same in the reading type (Setup's card, the Adventure Deck)
    static let sheet: CGFloat = 400   // a scrolling sheet's widest (OverlayKind.sheet): the in-game Settings' Sound and Screen side by side, full cells
}

// MARK: - Palette
//
// A 16-colour palette: midnight blues for chrome, cream for ink, amber for
// action, cyan for information, plus a few semantic colours.

enum Palette {
    static let ink        = Color(hex: 0x16161B)   // app background: the icon's own dark
    static let panel      = Color(hex: 0x1B1836)   // cards, bars
    static let raised     = Color(hex: 0x2A2650)   // buttons, raised panels
    static let edgeLight  = Color(hex: 0x4A4486)   // bevel highlight
    static let edgeDark   = Color(hex: 0x07061A)   // bevel shadow
    static let cream      = Color(hex: 0xF3E9D2)   // primary text
    static let parchment  = Color(hex: 0xD9CDB0)   // secondary text on amber
    static let muted      = Color(hex: 0x9A94BD)   // secondary text
    static let dim        = Color(hex: 0x5C5886)   // tertiary text, disabled
    static let amberHex: UInt32 = 0xFFC43D
    static let amber      = Color(hex: amberHex)   // primary action
    static let amberDark  = Color(hex: 0xB8731A)
    static let cyan       = Color(hex: 0x52D6E8)   // info, links, progress
    static let cyanDark   = Color(hex: 0x1B7C8C)
    static let green      = Color(hex: 0xBFE052)   // a game from us (free downloads, the FREE tag, the private collection): the Day of the Tentacle title green's hue, lightness matched to amber and cyan (4 Nov 2026)
    static let red        = Color(hex: 0xEF5F5F)   // destructive
    static let magenta    = Color(hex: 0xE46BC2)   // shop
    // Bevels for the coloured buttons (the primary one takes its highlight from the theme's accent).
    static let greenLight = Color(hex: 0xDDF57A)
    static let greenDark  = Color(hex: 0x66800A)
    static let redLight   = Color(hex: 0xFFA3A3)
    static let redDark    = Color(hex: 0x7A1F1F)
    /// The muted red of a door to something that can't be undone (PixelButtonStyle.destructive):
    /// a wine fill, its highlight, the light red its words are in.
    static let redMuted   = Color(hex: 0x3A1A26)
    static let redMutedLight = Color(hex: 0x5A2632)
    static let white      = Color(hex: 0xFFFFFF)
    /// THE END's film (TrophyCabinet, Simon 15 Dec 2026): the slide's almost-black mount and its
    /// light edge, the film's base, and its sprocket holes, kept dark so the ending leads.
    static let filmMount  = Color(hex: 0x100E14)
    static let filmEdge   = Color(hex: 0x2E2A3A)
    static let filmBase   = Color(hex: 0x050407)
    static let filmHole   = Color(hex: 0x2A2638)
    /// NudgeAI's own purple (its panel's title bar beside the game on an iPad), and its light line.
    static let nudge      = Color(hex: 0x7B3FC4)
    static let nudgeLight = Color(hex: 0xC9B0F0)
    /// The update card's cyan panel (docs/NOTICES.md: never taken for the studio's amber), its
    /// light edge, and the sunken well its lines sit in; Setup's Update row wears the panel too.
    static let updatePanel = Color(hex: 0x183844)
    static let updateLight = Color(hex: 0x3A8EA0)
    static let updateWell = Color(hex: 0x0F2630)
}

extension Color {
    /// Part of the way to white: a bevel's highlight from its fill.
    func lifted(_ amount: CGFloat) -> Color {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        func up(_ v: CGFloat) -> CGFloat { v + (1 - v) * amount }
        return Color(red: up(r), green: up(g), blue: up(b), opacity: a)
    }

    /// A key's side from its fill (its bottom and right bevel): the same hue, a little deeper and
    /// darker, as the accent's dark is from the accent. Distinct from the fill and from a bevel's
    /// near-black, so the side reads as part of the key (STYLE.md, "Keys").
    var side: Color {
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getHue(&h, saturation: &s, brightness: &b, alpha: &a)
        return Color(UIColor(hue: h, saturation: min(1, s * 1.25), brightness: b * 0.72, alpha: a))
    }

    init(hex: UInt32, alpha: Double = 1) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: alpha
        )
    }
}

// MARK: - Type
//
// Two faces on one 8-pixel grid, every font pixel exactly one UI pixel.
// `display` is the chunky arcade caps for titles; `ui` is the lowercase face
// for everything you read. `small` is the same face as `ui`, kept as a name
// for captions so a view says what a line is for.

enum PixelFace {
    case display, ui, small

    var name: String {
        switch self {
        case .display: return PixelFonts.displayName
        case .ui, .small: return PixelFonts.uiName
        }
    }

    /// Native pixel grid of the face (em height in font pixels).
    var grid: CGFloat { PixelFonts.grid }
}

enum PixelFonts {
    // Both true integer-grid faces (see docs/research-fonts-and-touch.md).
    static let displayName = "PressStart2P-Regular"   // arcade caps
    static let uiName = "Tiny5-Regular"               // lowercase, captions and reading alike
    static let grid: CGFloat = 8
}

extension Font {
    /// A pixel font sized so every font pixel covers a whole number of
    /// device pixels: `pointsPerPixel` is snapped to the display scale.
    static func pixel(_ face: PixelFace, pointsPerPixel: CGFloat, displayScale: CGFloat) -> Font {
        let devicePixels = max(1, (pointsPerPixel * displayScale).rounded())
        // fixedSize: Dynamic Type must never knock glyphs off the pixel grid.
        return .custom(face.name, fixedSize: face.grid * devicePixels / displayScale)
    }
}

/// Text on the pixel grid. Every font pixel is exactly `scale` UI pixels
/// (default 1, and nothing in the app passes anything else), so type sits
/// on the same grid as the art and the box covers.
struct PixelText: View {
    @Environment(\.displayScale) private var displayScale
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let text: String
    var face: PixelFace = .ui
    var scale: CGFloat = 1
    var color: Color? = nil

    init(_ text: String, face: PixelFace = .ui, scale: CGFloat = 1, color: Color? = nil) {
        self.text = text
        self.face = face
        self.scale = scale
        self.color = color
    }

    var body: some View {
        let ppp = px * scale
        Text(text)
            .font(.pixel(face, pointsPerPixel: ppp, displayScale: displayScale))
            .foregroundStyle(color ?? theme.cream)
            .lineSpacing(ppp * 2)
    }
}

// MARK: - Shapes

/// A rectangle with the classic one-pixel notched corners.
struct NotchedRect: Shape {
    var notch: CGFloat

    func path(in r: CGRect) -> Path {
        let n = notch
        var p = Path()
        p.move(to: CGPoint(x: r.minX + n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.maxX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.minX, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.minX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.minY + n))
        p.closeSubpath()
        return p
    }
}

/// A rectangle with round corners drawn in whole pixels, a step at a time (the Adventure
/// Deck's trackpad, rounded like a laptop's: 9 Dec 2026). `radius` is in pixels.
struct PixelRoundRect: Shape {
    var radius: Int
    var px: CGFloat

    func path(in r: CGRect) -> Path {
        // How far each pixel row near a corner is pulled in, from the circle's edge.
        let rr = Double(radius)
        let insets: [CGFloat] = (0..<radius).map { row in
            let dy = rr - Double(row) - 0.5
            return CGFloat((rr - (rr * rr - dy * dy).squareRoot()).rounded()) * px
        }
        var p = Path()
        // Down the left side: the top corner's steps, the straight, the bottom corner's steps.
        var pts: [CGPoint] = []
        for (i, inset) in insets.enumerated() {
            let y = r.minY + CGFloat(i) * px
            pts += [CGPoint(x: r.minX + inset, y: y), CGPoint(x: r.minX + inset, y: y + px)]
        }
        for (i, inset) in insets.enumerated().reversed() {
            let y = r.maxY - CGFloat(i + 1) * px
            pts += [CGPoint(x: r.minX + inset, y: y), CGPoint(x: r.minX + inset, y: y + px)]
        }
        // Up the right side, mirrored.
        for (i, inset) in insets.enumerated() {
            let y = r.maxY - CGFloat(i) * px
            pts += [CGPoint(x: r.maxX - inset, y: y), CGPoint(x: r.maxX - inset, y: y - px)]
        }
        for (i, inset) in insets.enumerated().reversed() {
            let y = r.minY + CGFloat(i + 1) * px
            pts += [CGPoint(x: r.maxX - inset, y: y), CGPoint(x: r.maxX - inset, y: y - px)]
        }
        p.addLines(pts)
        p.closeSubpath()
        return p
    }
}

/// A panel with round pixel corners and a one-pixel bevel: sunken (dark along its top and left
/// rim, light along its bottom and right, as `pixelPanel(pressed: true)`), or raised (the other
/// way round, as `pixelPanel()`).
struct RoundPanel: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var radius: Int
    var fill: Color
    var sunken = true

    var body: some View {
        GeometryReader { g in
            let full = CGRect(origin: .zero, size: g.size)
            ZStack(alignment: .topLeading) {
                PixelRoundRect(radius: radius, px: px).fill(sunken ? theme.edgeLight : theme.edgeDark)
                PixelRoundRect(radius: radius, px: px).fill(sunken ? theme.edgeDark : theme.edgeLight)
                    .frame(width: full.width - px, height: full.height - px)
                PixelRoundRect(radius: max(radius - 1, 1), px: px).fill(fill)
                    .frame(width: full.width - 2 * px, height: full.height - 2 * px)
                    .offset(x: px, y: px)
            }
        }
    }
}

// MARK: - Modifiers

struct PixelBevel: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var fill: Color?
    var light: Color?
    var dark: Color?
    var pressed: Bool

    func body(content: Content) -> some View {
        let light = light ?? theme.edgeLight, dark = dark ?? theme.edgeDark
        content
            .background {
                ZStack {
                    NotchedRect(notch: px).fill(fill ?? theme.panel)
                    // Bevel: light on top/left, dark on bottom/right (reversed when pressed).
                    BevelEdges(px: px, light: pressed ? dark : light, dark: pressed ? light : dark)
                }
            }
    }
}

/// A hard, offset pixel shadow in the theme's shadow colour (no blur: this is a 1980s screen).
struct PixelShadow: ViewModifier {
    @Environment(\.theme) private var theme
    @Environment(\.px) private var px
    var color: Color?
    var depth: CGFloat
    func body(content: Content) -> some View {
        content.background(NotchedRect(notch: px).fill(color ?? theme.edgeDark).offset(x: px * depth, y: px * depth))
    }
}

private struct BevelEdges: View {
    let px: CGFloat
    let light: Color
    let dark: Color

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width, h = geo.size.height
            Path { p in
                p.addRect(CGRect(x: px, y: 0, width: w - 2 * px, height: px))      // top
                p.addRect(CGRect(x: 0, y: px, width: px, height: h - 2 * px))      // left
            }
            .fill(light)
            Path { p in
                p.addRect(CGRect(x: px, y: h - px, width: w - 2 * px, height: px)) // bottom
                p.addRect(CGRect(x: w - px, y: px, width: px, height: h - 2 * px)) // right
            }
            .fill(dark)
        }
    }
}

extension View {
    /// Raised panel with a one-pixel bevel and notched corners.
    func pixelPanel(fill: Color? = nil,
                    light: Color? = nil,
                    dark: Color? = nil,
                    pressed: Bool = false) -> some View {
        modifier(PixelBevel(fill: fill, light: light, dark: dark, pressed: pressed))
    }

    /// A card on a screen: padded (`pad`, the grid's panel unless a big screen's card says
    /// more), full width, on a panel; `raised` adds the drop shadow Home's cards have. Every
    /// screen's cards are drawn by this.
    func pixelCard(pad padding: CGFloat = Space.panel, raised: Bool = false) -> some View {
        pad(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .pixelPanel()
            .if(raised) { $0.pixelShadow(depth: 2) }
    }

    func pixelShadow(_ color: Color? = nil, depth: CGFloat = 1) -> some View {
        modifier(PixelShadow(color: color, depth: depth))
    }

}

/// Crisp pixel-art image: scales by whole pixels only.
struct PixelImage: View {
    @Environment(\.px) private var px
    let name: String
    var scale: CGFloat = 1      // UI pixels per image pixel

    init(_ name: String, scale: CGFloat = 1) {
        self.name = name
        self.scale = scale
    }

    var body: some View {
        if let ui = Feed.image(named: name) {
            Image(uiImage: ui)
                .interpolation(.none)
                .resizable()
                .frame(width: ui.size.width * scale * px, height: ui.size.height * scale * px)
                .accessibilityHidden(true)
        }
    }
}

/// Small 12×12 glyph from the icon sheet, tinted.
struct PixelIcon: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let name: String
    var color: Color? = nil

    /// No scale (13 Dec 2026, the one pixel): an icon is always drawn one image pixel to one
    /// UI pixel. A bigger button gets more room round its icon, never fatter pixels.
    init(_ name: String, color: Color? = nil) {
        self.name = name
        self.color = color
    }

    var body: some View {
        if let ui = UIImage(named: "icon-\(name)") {
            Image(uiImage: ui)
                .renderingMode(.template)
                .interpolation(.none)
                .resizable()
                .foregroundStyle(color ?? theme.cream)
                .frame(width: ui.size.width * px, height: ui.size.height * px)
        }
    }
}

extension UIImage {
    /// The image reduced to exactly `size` pixels by averaging, so it can be
    /// drawn one image pixel per UI pixel instead of resampled on the fly.
    func pixelated(to size: CGSize) -> UIImage {
        let fmt = UIGraphicsImageRendererFormat(); fmt.scale = 1
        return UIGraphicsImageRenderer(size: size, format: fmt).image { ctx in
            ctx.cgContext.interpolationQuality = .medium
            draw(in: CGRect(origin: .zero, size: size))
        }
    }
}
