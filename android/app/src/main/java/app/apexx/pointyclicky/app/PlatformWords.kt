// Twin: the iOS lines that name Apple's mechanisms (HintSheet.swift's Restore Purchases and App
// Attest lines, AddGamesView.swift's "from Files", the App Store's terms and name, Files, the
// Downloads watch), in Android's own words, and the lines only Android has (its download
// notification, a download that stops when the app is left). The one home for them (Twin's
// mapping: a line naming an Apple mechanism; `twin.py words` refuses an Apple word, or one of
// Android's own in twin.json `words.android`, anywhere else). Each was chosen through the copy
// editor (android/PLATFORM-WORDS.md has every line, its iOS twin and its approval); the iOS
// lines keep their words.
package app.apexx.pointyclicky.app

object PlatformWords {
    /** iOS: "Restore Purchases" (the button under a hint refused for want of a subscription).
     *  Android asks Google Play again for this account's purchases (Plus.restore). */
    const val CHECK_STORE = "Check Google Play"

    /** A hint refused (402, the proof failed and the subscription didn't confirm either).
     *  iOS: "This iPhone couldn't vouch for the app, and your PointyClicky+ couldn't be confirmed either. Try Restore Purchases." */
    const val NO_PROOF_NO_PLUS = "This phone couldn't prove the app is genuine, and your PointyClicky+ couldn't be confirmed either. Try the $CHECK_STORE button."

    /** A hint refused (402): the subscription didn't confirm.
     *  iOS: "Couldn't confirm your PointyClicky+ subscription. Try Restore Purchases." */
    const val PLUS_UNCONFIRMED = "Couldn't confirm your PointyClicky+ subscription. Try the $CHECK_STORE button."

    /** A free player's hint refused (401, no proof): the free week can't count.
     *  iOS: "This iPhone couldn't vouch for the app, so its free puzzles can't be counted just now. Try again later, or PointyClicky+ works without it." */
    const val NO_PROOF_FREE = "This phone couldn't prove the app is genuine, so its free puzzles can't be counted just now. Try again later, or PointyClicky+ works without it."

    /** A hint refused (401, no proof, and no subscription came with it).
     *  iOS: "This iPhone couldn't vouch for the app, and no PointyClicky+ came with the question. Try Restore Purchases." */
    const val NO_PROOF_NO_PLUS_SENT = "This phone couldn't prove the app is genuine, and no PointyClicky+ came with the question. Try the $CHECK_STORE button."

    /** Under Add's Check a folder: what it takes, and where from.
     *  iOS: "A folder, a zip or a GOG installer, from Files." */
    const val CHECK_A_FOLDER_NOTE = "A folder, a zip or a GOG installer, from your files."

    // MARK: Google Play, where iOS names the App Store

    /** iOS: "Rate it on the App Store instead" (ReviewSheet.swift). The listing is ReviewAsk.LISTING. */
    const val RATE_ON_STORE = "Rate it on Google Play instead"

    /** iOS: "PointyClicky+ couldn't be loaded from the App Store just now." (PlusOffer.swift) */
    const val PLUS_NOT_LOADED = "PointyClicky+ couldn't be loaded from Google Play just now."

    /** Under the Subscribe button: Play's renewal terms. iOS: "Renews automatically each month
     *  unless cancelled at least 24 hours before the period ends. Cancel anytime in Settings ›
     *  Apple ID › Subscriptions. Your games and saves are yours either way." (PlusOffer.swift)
     *  Play has no "24 hours before" rule (its terms: cancel any time before the period ends, and
     *  the subscription runs to the end of what's paid for), so Android's line doesn't say it;
     *  Play's policy asks the line to say it renews, that it's charged each month and how to cancel. */
    const val STORE_TERMS = "Renews automatically each month, and you're charged each time, until you cancel. Cancel anytime in Google Play › Payments & subscriptions › Subscriptions, and you keep PointyClicky+ for the time you've paid for. Your games and saves are yours either way."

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
