// Android: design/PlayRules.kt (the phone's share: the Actions column; android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

// MARK: - Play on a big screen on its side: the rules (G1–G10)
//
// 13 Dec 2026 ("B is bang on… let's build"): wireframe 35, round 6, option B, each
// stepped control on its own line, with round 5's Actions row (running left from the Actions
// key at its own height, not above the game). Every framed layout (an iPad on its side, the
// opened Duo) is drawn from these and nothing else: no per-device or per-screen numbers.
// docs/STYLE.md, "Play on its side: the rules", is the table; this is it in code.
//
// G1 Unit: everything in UI pixels (`px`); the game at a whole number of screen pixels a game
//    pixel; one size per font face. G10 Safe area: every margin counts from the window's safe
//    area (`ScreenEdges`; in play on an iPad it is the whole screen).

enum PlayRules {
    // G2 Tokens, in UI pixels.
    /// PAD: inside every box; the Actions bubble's padding.
    static let pad = Space.panel
    /// SIDE: from the safe area to anything at a side (the panel's right edge).
    static let side = Space.screen
    /// OVER: above and below every box (the Overlay law's margin): the panel's top and foot.
    static let over = Space.dialogMargin
    /// IN: corner keys a step in from the top and foot they'd stand level with, where thumbs rest and
    /// clear of a camera: the closed Duo's corners beside a stepped-down picture (BesidePicture; Simon,
    /// 22 Dec 2026) and the casting deck's four in its body (30 Dec 2026).
    static let cornerIn = Space.screen
    /// C: a button column beside the game, as wide as the widest corner label (Settings) and room.
    static let column: CGFloat = 34
    /// B: a play button standing (key, gap, label).
    static var button: CGFloat { Wide.playButton }
    /// STEP_MIN: the least a middle step may shrink to (option B).
    static let stepLeast: CGFloat = 15
    /// The widest pair of a stepped control's end words (Black, Glow), in the small face.
    static let stepEnds: CGFloat = 52

    // G3 Vertical: the game centred top to bottom, framed or beside the panel. Nothing reserves a
    // band above it: the Actions row lives on the Actions key's own line (G8).
    static func centredTop(height: CGFloat, in window: CGSize, insets: EdgeInsets) -> CGFloat {
        insets.top + (window.height - insets.top - insets.bottom - height) / 2
    }

    // G4 Framed: nothing open, the game at PixelScale.framed (Simon's 75% of the width at a crisp
    // size, never over 82% wide or 90% tall), centred both ways.
    static func framedZoom(native: CGSize, in window: CGSize, displayScale: CGFloat) -> CGFloat {
        PixelScale.framed(native: native, in: window, displayScale: displayScale)
    }

    // G5 Panel open (Hint or Settings: one panel, the same size and place for both).
    /// P_min: the least panel that holds a stepped control across it at STEP_MIN a step.
    static var panelLeast: CGFloat {
        2 * pad + stepEnds + CGFloat(PixelSteps.middle) * stepLeast + CGFloat(PixelSteps.top) * Space.gap
    }

    /// Where the game and the panel go with the panel open: the game the largest crisp size, no
    /// bigger than framed, that leaves the panel at least `panelLeast`; a button column C each side
    /// of it (the right one the gap to the panel); the panel the rest, SIDE from the right, OVER
    /// from the top and foot. In points.
    static func panelOpen(native: CGSize, in window: CGSize, insets: EdgeInsets, px: CGFloat, displayScale: CGFloat)
        -> (zoom: CGFloat, picture: CGRect, panel: CGRect) {
        let across = window.width - insets.leading - insets.trailing
        func room(_ k: CGFloat) -> CGFloat { across - px * (side + 2 * column) - native.width * k / displayScale }
        var k = (framedZoom(native: native, in: window, displayScale: displayScale) * displayScale).rounded()
        while k > 1, room(k) < px * panelLeast { k -= 1 }
        let zoom = k / displayScale
        let size = CGSize(width: native.width * zoom, height: native.height * zoom)
        let picture = CGRect(origin: CGPoint(x: insets.leading + px * column,
                                             y: centredTop(height: size.height, in: window, insets: insets)), size: size)
        let panel = CGRect(x: picture.maxX + px * column, y: insets.top + px * over,
                           width: room(k), height: window.height - insets.top - insets.bottom - 2 * px * over)
        return (zoom, picture, panel)
    }

    // G6 Corners: Menu, Actions, Settings, Hint always in the four corners, never a row, never
    // reordered: each centred in the column beside the game (the left one from the screen's edge to
    // the game, the right one as wide, from the game's right edge), the top keys level with the
    // game's top, the bottom labels level with its foot. They move only with the game, in one move.
    static func columns(beside picture: CGRect) -> (left: CGRect, right: CGRect) {
        (CGRect(x: 0, y: picture.minY, width: picture.minX, height: picture.height),
         CGRect(x: picture.maxX, y: picture.minY, width: picture.minX, height: picture.height))
    }

    // G7 Steps: three middle steps (PixelSteps.middle). Names sit beside their controls only if every
    // middle step still reaches STEP_MIN there; otherwise every name on the panel sits over its
    // control (InGameSettings.namesOver, for both tabs and every section). What's in the panel stacks
    // from the top at the app's spacing (Space), never spread to fill it (G5).
    static func namesBeside(panelWidth: CGFloat) -> Bool {
        let left = panelWidth - 2 * pad - Space.settingLabel - Space.gap - stepEnds - CGFloat(PixelSteps.top) * Space.gap
        return left / CGFloat(PixelSteps.middle) >= stepLeast
    }

    // G8 Actions row: Quicksave, Quickload, Skip, Type as play buttons (the corners' own key, label
    // and pixel) in a row running left from the Actions key, level with it (on a phone, a column
    // down from it, each name at its key's left, PAD apart, where it clears the Hint key); Actions stays in its
    // corner, lit. Behind them and Actions a flat bubble, PAD round their keys and labels; the keys
    // evenly spaced, one pitch for all (the widest label and `actionsGap`). It slides out from under Actions.
    static var actionsGap: CGFloat { 2 * pad }
    /// A row of keys' divider (the Deck's, between Menu and the toggles): its room each side, like a Mac's Dock.
    static var dividerRoom: CGFloat { 2 * pad }
    /// A phone's column of `keys` (Actions and its own) as tall as it stands, in UI pixels: each key
    /// and its shadow pixel, PAD between, PAD round the bubble.
    static func actionsColumn(keys: Int) -> CGFloat {
        CGFloat(keys) * (Wide.playKey + Space.line) + CGFloat(keys - 1) * pad + 2 * pad
    }
    /// A phone's Actions go down only where the column's bubble clears the Hint key by PAD (`room`:
    /// the UI pixels from the top of the Actions key to the top of the Hint key; the bubble starts
    /// PAD above the Actions key, so it ends `actionsColumn − pad` below its top); otherwise they
    /// run left across the top, as framed.
    static func actionsDown(keys: Int, room: CGFloat) -> Bool { actionsColumn(keys: keys) <= room }
    /// Its way out and back (and the phone's tray's): every change runs in this one transaction.
    static let actionsMotion = Animation.easeOut(duration: 0.18)
    /// The bubble: the theme's darkest colour (`edgeDark`) at this, no bevel, edge or shadow.
    static let actionsShade = 0.75
    /// Its round corners, in whole pixels (PixelRoundRect).
    static let actionsCorner = 3

    // G9 Modals: Type and the pause menu open centred over whatever is there, the screen dimmed;
    // nothing underneath moves or resizes, and closing returns exactly that state.
    /// The pause menu: today's big, bold card, at the play screen's own pixel (not the reading size).
    static let pauseCard: CGFloat = 304
    /// The Type card's key cell (a 22-pixel cap and its two-pixel gap): ten across.
    static let typeKey: CGFloat = 24
    /// Its row: an 18-pixel cap and its gap.
    static let typeRow: CGFloat = 20
}
