// Twin: Attract.swift (TVText)
package app.apexx.pointyclicky.tv.app

/** The TV's words (through the copy editor, 29 and 30 Dec 2026), word for word the tvOS app's. Any phone
 *  casts to it, an iPhone or an Android phone, so they say "phone" and "Setup › TV", as both phones do
 *  (copy editor, 31 Dec 2026). Only Android's own: `startSpoken` (no clickpad on these remotes; copy
 *  editor, 31 Dec 2026) and the late-sound tip. */
object TVText {
    const val TAGLINE = "Your adventures. On the big screen."
    /** "PRESS [remote] TO START": the glyph between the two. */
    const val START_BEFORE = "Press"
    const val START_AFTER = "to start"
    /** tvOS: "Press the clickpad or Play/Pause to start". */
    const val START_SPOKEN = "Press the centre button or Play/Pause to start"
    const val CONNECT = "Connect from your phone"
    const val FREE = "· free to play"
    val SHELF = listOf("Your favourite adventures.", "Now on your TV.", "Your phone is the controller.")
    val STEPS = listOf(
        "Get PointyClicky on your phone" to "Free, with three classics. Add the games you own.",
        "Enter this code" to "On your phone, go to Setup\u00A0› TV\u00A0› Connect.",
        "In a game, pause and tap TV" to "Your phone becomes the controller.",
    )
    // (Each › held to the word before it: Android's line breaker would start a line with one, iOS's never does.)
    /** The step the code stands beside. */
    const val CODE_STEP = 1
    const val BACK = "Press Back to return"
    const val PLAYING_FROM = "Playing from "
    fun playing(phone: String) = "$PLAYING_FROM$phone"
    /** Android's own, once ever on a TV whose sound comes out late (ReceiverModel.tipIfLate; copy editor,
     *  31 Dec 2026): "game setting" for every maker's name for it. */
    const val LATE_SOUND = "Sound a little late"
    const val LATE_SOUND_TRY = "Try your TV's game setting"
    /** A phone whose name the TV doesn't have (iOS's fallback). */
    const val SOME_PHONE = "a phone"
}
