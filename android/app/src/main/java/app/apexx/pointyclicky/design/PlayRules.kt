// Twin: PlayRules.swift (the phone's share: the Actions column; G1–G10's framed play waits for big screens, DECISIONS.md Q1)
package app.apexx.pointyclicky.design

/** Play's rules (iOS's PlayRules, 13 Dec 2026), the part a phone uses: the Actions row (G8),
 *  in UI pixels. Every place and size comes from these and nothing else. */
object PlayRules {
    /** PAD: inside every box; the Actions bubble's padding. */
    const val pad = Space.panel
    /** The casting deck's four corner keys a step in at top and foot, where thumbs rest (30 Dec 2026). */
    const val cornerIn = Space.screen

    // G8 Actions row: Quicksave, Quickload, Skip, Type (and Fight) as play buttons (the corners' own
    // key and pixel), on a phone a column down from the Actions key, each name at its key's left, PAD
    // apart, where it clears the Hint key; otherwise a row running left across the top, level with
    // it, each name under its key. Behind them and Actions a flat bubble, PAD round their keys and
    // labels; across, the keys evenly spaced, one pitch for all (the widest label and `actionsGap`).
    // It slides out from under Actions.
    const val actionsGap = 2 * pad
    /** A phone's column of `keys` (Actions and its own) as tall as it stands, in UI pixels: each key
     *  and its shadow pixel, PAD between, PAD round the bubble. */
    fun actionsColumn(keys: Int): Float = keys * (Wide.playKey + Space.line) + (keys - 1) * pad + 2 * pad
    /** A phone's Actions go down only where the column's bubble clears the Hint key by PAD (`room`:
     *  the UI pixels from the top of the Actions key to the top of the Hint key); otherwise they run
     *  left across the top. */
    fun actionsDown(keys: Int, room: Float): Boolean = actionsColumn(keys) <= room
    /** Its way out and back: every change runs in this one motion (ease out), in milliseconds. */
    const val actionsMotion = 180
    /** The bubble: the theme's darkest colour (`edgeDark`) at this, no bevel, edge or shadow. */
    const val actionsShade = 0.75f
    /** Its round corners, in whole pixels (PixelRoundRect). */
    const val actionsCorner = 3
}
