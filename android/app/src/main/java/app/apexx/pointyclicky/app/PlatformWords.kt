// Twin: the iOS lines that name Apple's mechanisms (HintSheet.swift's Restore purchases and App
// Attest lines, AddGamesView.swift's "from Files", the App Store's terms and name, Files, the
// Downloads watch), in Android's own words, and the lines only Android has (its download
// notification, a download that stops when the app is left). The one home for them (Twin's
// mapping: a line naming an Apple mechanism; `twin.py words` refuses an Apple word, or one of
// Android's own in twin.json `words.android`, anywhere else). Each was chosen through the copy
// editor (android/PLATFORM-WORDS.md has every line, its iOS twin and its approval); the iOS
// lines keep their words.
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.screens.PassWords

object PlatformWords {
    /** iOS: `PassWords.restore`, on the button under a hint refused for want of a purchase.
     *  Android asks Google Play again for this account's purchases (Plus.restore). */
    const val CHECK_STORE = "Check Google Play"
    /** The sentence that sends the player to that button (iOS: `PassWords.tryRestore`): said
     *  once, for every line that names it. */
    const val TRY_CHECK_STORE = "Try the $CHECK_STORE button."

    /** A hint refused (402, the proof failed and the subscription didn't confirm either).
     *  iOS: "This iPhone couldn't vouch for the app, and your PointyClicky+ couldn't be confirmed either. Try Restore purchases." */
    const val NO_PROOF_NO_PLUS = "This phone couldn't prove the app is genuine, and your PointyClicky+ couldn't be confirmed either. $TRY_CHECK_STORE"

    /** A hint refused (402): the subscription didn't confirm.
     *  iOS: "Couldn't confirm your PointyClicky+ subscription. Try Restore purchases." (`PassWords.plusUnconfirmed`) */
    const val PLUS_UNCONFIRMED = "Couldn't confirm your PointyClicky+ subscription. $TRY_CHECK_STORE"

    /** A hint refused as this game's free puzzles being used, while the phone holds the game's pass
     *  and the server didn't take it (a refund it has heard of, a token it couldn't read).
     *  iOS: "Couldn't confirm your Hint Pass for this game. Try Restore purchases." (`PassWords.passUnconfirmed`) */
    const val PASS_UNCONFIRMED = "Couldn't confirm your ${PassWords.NAME} for this game. $TRY_CHECK_STORE"

    /** A free player's hint refused (401, no proof): the free puzzles can't be counted.
     *  iOS: "This iPhone couldn't vouch for the app, so its free puzzles can't be counted just now. Try again later, or PointyClicky+ works without it." */
    const val NO_PROOF_FREE = "This phone couldn't prove the app is genuine, so its free puzzles can't be counted just now. Try again later, or PointyClicky+ works without it."

    /** A hint refused (401, no proof, and no subscription came with it).
     *  iOS: "This iPhone couldn't vouch for the app, and no PointyClicky+ came with the question. Try Restore purchases." */
    const val NO_PROOF_NO_PLUS_SENT = "This phone couldn't prove the app is genuine, and no PointyClicky+ came with the question. $TRY_CHECK_STORE"

    /** Under Add's Check a folder: what it takes, and where from.
     *  iOS: "A folder, a zip, a GOG installer or a disc image, from Files." */
    const val CHECK_A_FOLDER_NOTE = "A folder, a zip, a GOG installer or a disc image, from your files."

    // MARK: Google Play, where iOS names the App Store

    /** iOS: "Rate it on the App Store instead" (ReviewSheet.swift). The listing is ReviewAsk.LISTING. */
    const val RATE_ON_STORE = "Rate it on Google Play instead"

    /** iOS: "PointyClicky+ couldn't be loaded from the App Store just now." (PlusOffer.swift) */
    const val PLUS_NOT_LOADED = "PointyClicky+ couldn't be loaded from Google Play just now."

    /** PointyClicky+'s renewal terms, said once: under the hint sheet's two offers and under
     *  Setup's Subscribe button (iOS: `PassWords.renewal`, "PointyClicky+ renews automatically
     *  until you cancel in Settings › your name › Subscriptions."). As short as Play's policy
     *  allows: it renews, it's charged each month, how to cancel. Play has no "24 hours before"
     *  rule and the line never claimed one. Through the copy editor, 29 Nov 2026. (Until 30 Nov
     *  Setup had a longer line of its own, as iOS's Setup did.) */
    const val RENEWAL = "PointyClicky+ renews and charges you each month until you cancel in Google Play › Payments & subscriptions › Subscriptions."

    // Setup's "Your purchases" (iOS: PassWords, which names the Apple Account). On Android a
    // purchase belongs to the Google Account signed in to Google Play (Plus.restore asks it again);
    // through the copy editor, 29 Nov 2026 ("Google Account" as Google's own screens write it).
    /** iOS: "Nothing yet. PointyClicky+ and any Hint Pass bought with this Apple Account will show here." */
    const val NOTHING_BOUGHT = "Nothing yet. PointyClicky+ and any Hint Pass bought with this Google Account will show here."
    /** iOS: "Restored from your Apple Account." */
    const val RESTORED = "Restored from your Google Account."
    /** iOS: "Nothing to restore on this Apple Account." */
    const val NOTHING_TO_RESTORE = "Nothing to restore on this Google Account."

    // MARK: The phone's files, where iOS names Files and Downloads

    /** Removing an MT-32 file (Setup). iOS: "MT-32 sound stops until it's back. You can add it again from Files." */
    const val MT32_REMOVE_NOTE = "MT-32 sound stops until it's back. You can add it again from your files."

    /** An archive too big to open. iOS: "… is too big to open here. Unzip it in Files, then add the folder." */
    fun tooBig(name: String) = "$name is too big to open here. Unzip it first, then add the folder."

    // The download-it-yourself route's last step (GOGGuide). iOS watches the Downloads folder
    // ("Come back here. PointyClicky spots it in Downloads and you install it."); Android can't
    // (android/DECISIONS.md, Q5), so the player picks the file, the picker opening in Downloads.
    const val PICK_STEP = "Come back here. Pick the installer from Downloads."
    const val PICK_HEAD = "Downloaded it?"
    const val PICK_BUTTON = "Pick a file"
    const val PICK_NOTE = "Opens Downloads. Any of the files GOG gave you will do. PointyClicky sets up the game."

    // MARK: Android only (no iOS line)

    // A failed install whose error has no words of ours (Installer.words). iOS says the system's
    // own (`localizedDescription`); Android's exceptions aren't written for players.
    /** The connection dropped, or the transfer failed some other way. */
    const val DOWNLOAD_STOPPED = "The download stopped. Check your connection and try again."
    /** Anything else. */
    const val WENT_WRONG = "Something went wrong."

    // The notification Android requires while a download runs with the app left (API 34+,
    // DownloadKeeper; Twin's Settled list: accepted, worded by us). Its text is the game's own
    // bar caption (Installs.Stage.caption); these are the rest.
    /** The channel, as Android's notification settings list it, and its description there. */
    const val DOWNLOADS_CHANNEL = "Downloads"
    const val DOWNLOADS_CHANNEL_NOTE = "A game downloading to your phone"
    /** The title for several games at once; for one it's the game's own title. */
    fun downloadingGames(n: Int) = "$n games"
    /** The title for a game the list doesn't know, and for the moment before any game shows. */
    const val DOWNLOADING_A_GAME = "Your game"
    const val DOWNLOADING_NOTHING = "PointyClicky"
    /** The text before the first caption. */
    const val DOWNLOADING = "Downloading…"

    // A download on Android 12-13 lasts only while the app is open
    // (Twin's mapping: no foreground service), so leaving mid-download stops it. Said on the
    // return (DownloadKeeper). Through the copy editor, 27 Nov 2026 (android/PLATFORM-WORDS.md).

    /** One game stopped because the player left the app. */
    fun leftMidDownload(title: String) =
        "$title stopped downloading when you left PointyClicky. None of it was kept. Try again, and keep the app open until it's finished."

    /** Two or more games stopped because the player left the app. */
    const val LEFT_MID_DOWNLOADS =
        "Your downloads stopped when you left PointyClicky. None of them were kept. Try again, and keep the app open until they're finished."
}
