// Twin: PlusOffer.swift
package app.apexx.pointyclicky.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.PlatformWords
import app.apexx.pointyclicky.components.OfferCard
import app.apexx.pointyclicky.components.OfferCards
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.hints.FreePuzzles
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Plus
import kotlinx.coroutines.delay

/** PointyClicky+ for someone who hasn't subscribed: what it is, the price and renewal terms beside
 *  the button, Terms and Privacy (Restore purchases is Setup's next card, beside what's been
 *  bought). Setup shows this; the hint sheet's offer is `HintOffer`, below. If Google Play doesn't
 *  answer (or answers with nothing, as the App Store did while iOS's Paid Apps Agreement had lapsed,
 *  22-28 Dec 2026), it says so with a retry: the subscription never vanishes, and no button is left
 *  that can't work. Android has no saves between
 *  devices (DECISIONS.md, Q2), so the pitch never names them, as iOS's doesn't where iCloud is off. */
@Composable
fun PlusOffer(previewPrice: String? = null) {
    val theme = LocalTheme.current; val context = LocalContext.current
    val p = Plus
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        val price = p.price ?: previewPrice
        if (price != null) {
            PixelText("Unlimited NudgeAI: hints in the game's own tone, written live for exactly where you are in the game and what you're carrying, and Just Tell Me when you'd rather just know. Without it, ${PassWords.freeRule(FreePuzzles.of)}.",
                color = theme.cream)
            PixelButton("Subscribe · $price a month", icon = "bulb", style = PixelButtonStyle.Primary, fullWidth = true) {
                AppWork.launch("PointyClicky+ purchase") { p.buy() }
            }
            PixelText(PlatformWords.RENEWAL + " Your games and saves are yours either way.", face = PixelFace.Small, color = theme.muted)
        } else {
            PixelText(PlatformWords.STORE_DARK, color = theme.cream)
            PixelButton(PassWords.TRY_AGAIN, icon = "clock", style = PixelButtonStyle.Secondary, fullWidth = true) { AppWork.launch("PointyClicky+ retry") { p.retry() } }
        }
        PixelHStack(spacing = Space.screen) {
            PixelButton("Terms", style = PixelButtonStyle.Link) { AppLinks.open(context, AppLinks.page("terms")) }
            PixelButton("Privacy", style = PixelButtonStyle.Link) { AppLinks.open(context, AppLinks.page("privacy")) }
        }
    }
}

/** The hint sheet's offer (docs/GAME-PASS.md; redesigned 29 Nov 2026: less prose, nothing
 *  said twice, no scrolling): two ways to unlimited hints, of equal weight, side by side as the
 *  game is played. This game's Hint Pass at Google Play's own price, and PointyClicky+. A pass the
 *  store doesn't give (a new book whose product isn't live yet) simply isn't offered:
 *  PointyClicky+ stands alone. A purchase that fails or waits says so above the two
 *  (`hintOfferTrouble`, which the sheet shows in the headline's place), and they keep their words. One that
 *  goes through has its moment first (1.5.1: "a little bit of fanfare"): its card says it's yours,
 *  with a sparkle (`yours`, which the sheet holds for `HINT_OFFER_FANFARE`), then the hint asked for. A card's
 *  button is `get`: the sheet buys (so it holds the offer up from the tap through the moment). Under them the subscription's renewal terms, as short as Play's policy allows;
 *  Terms, Privacy and Restore purchases are `HintOfferLinks`, which the sheet puts in its footer
 *  beside the way out. */
@Composable
fun HintOffer(game: Game, previewPrice: String? = null, yours: Plus.Buying? = null, get: (Plus.Buying) -> Unit = {}) {
    val theme = LocalTheme.current
    val p = Plus
    /** A card's words while its purchase has its moment (the gold ticket for a pass), else null. */
    fun moment(what: Plus.Buying): Pair<String, Boolean>? =
        if (yours != what) null else if (what == Plus.Buying.Plus) PassWords.PLUS_YOURS to false else PassWords.YOURS to true
    // The pass's product, asked of Google Play as the offer comes up.
    LaunchedEffect(game.id) { p.loadPass(game.id) }
    // Two seconds since the offer came up: draw the cards even if the store hasn't answered for the pass.
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(game.id) { delay(2000); waited = true }
    val plusPrice = p.price ?: previewPrice
    // The pass, once the store has given it (its price is the store's).
    val passPrice = p.passPrice(game.id)
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) {
        // The cards are drawn once the store has answered for the pass (two seconds at most), so
        // they appear together rather than PointyClicky+ alone then two (1 Dec 2026).
        if (p.passAnswered(game.id) || waited) OfferCards {
            if (passPrice != null) OfferCard(PassWords.passLabel(passPrice), PassWords.passWhat(game.shortTitle), PassWords.PASS_HOW, PassWords.GET_PASS,
                yours = moment(Plus.Buying.Pass(game.id))) { get(Plus.Buying.Pass(game.id)) }
            if (plusPrice != null) OfferCard(PassWords.plusLabel(plusPrice), PassWords.PLUS_WHAT, PassWords.PLUS_HOW, PassWords.GET_PLUS,
                yours = moment(Plus.Buying.Plus)) { get(Plus.Buying.Plus) }
            // Google Play gave nothing for PointyClicky+: said, with a retry that asks again for both.
            // Named for PointyClicky+ beside a pass that loaded; for the store when neither did.
            else OfferCard(if (passPrice == null) PlatformWords.STORE_NAME else PassWords.PLUS_NAME, PlatformWords.STORE_DARK, null,
                PassWords.TRY_AGAIN, icon = "clock") { AppWork.launch("PointyClicky+ retry") { p.retry(pass = game.id) } }
        }
        if (plusPrice != null) PixelText(PlatformWords.RENEWAL, face = PixelFace.Small, color = theme.muted)
    }
    // Dev: `-buy-pass <game>` / `-buy-plus` press this offer's buttons as its cards come up, once a launch
    // (`-pass-buys`, `-plus-buys`: going through; `-pass-fail`, `-plus-fail`: failing; `-pass-wait`, `-plus-wait`: waiting).
    val up = p.passAnswered(game.id) || waited
    LaunchedEffect(up) {
        if (!BuildConfig.DEBUG || !up || devPressedFor === DevArgs.raw) return@LaunchedEffect
        if (DevArgs.value("-buy-pass") == game.id) { devPressedFor = DevArgs.raw; get(Plus.Buying.Pass(game.id)) }
        else if (DevArgs.has("-buy-plus")) { devPressedFor = DevArgs.raw; get(Plus.Buying.Plus) }
    }
}

/** Dev: the launch whose `-buy-pass` / `-buy-plus` has pressed its button (its arguments: a new
 *  launch intent into a running process is a new launch, as each launch is a new process on iOS). */
private var devPressedFor: List<String>? = null

/** How long a purchase's moment lasts before the hint asked for, in milliseconds. */
const val HINT_OFFER_FANFARE = 2200L

/** How the last try at this game's pass or at PointyClicky+ ended, if there's something to say: the words, and whether it's only waiting. */
fun hintOfferTrouble(game: Game): Pair<String, Boolean>? {
    val (what, how) = Plus.trouble?.takeIf { it.first == Plus.Buying.Plus || it.first == Plus.Buying.Pass(game.id) } ?: return null
    if (how != Plus.Bought.Pending) return PassWords.FAILED to false
    return (if (what == Plus.Buying.Plus) PassWords.PLUS_PENDING else PassWords.PENDING) to true
}

/** Terms, Privacy and Restore purchases for the hint sheet's offer: in the sheet's footer, always
 *  in view before a purchase. */
@Composable
fun HintOfferLinks(game: Game, unlocked: () -> Unit = {}) {
    val context = LocalContext.current
    PixelHStack(spacing = Space.screen) {
        PixelButton("Terms", style = PixelButtonStyle.Link) { AppLinks.open(context, AppLinks.page("terms")) }
        PixelButton("Privacy", style = PixelButtonStyle.Link) { AppLinks.open(context, AppLinks.page("privacy")) }
        PixelButton(PassWords.RESTORE, style = PixelButtonStyle.Link) {
            AppWork.launch("restore purchases") { Plus.restore(); if (Plus.unlimited(game.id)) unlocked() }
        }
    }
}

/** The Hint Pass's words, said in one place (the hint sheet, the offer, the game's page, Setup):
 *  iOS's `PassWords`, word for word (through the copy editor, 29 Nov 2026). A pass is for ONE
 *  game, and it is NudgeAI's hints in that game, never the game itself: no line here may say
 *  more. The lines that name the store or its account are PlatformWords' (iOS: "Apple Account",
 *  the App Store, the renewal terms' path through Settings). */
object PassWords {
    /** What the player calls it. */
    const val NAME = "Hint Pass"

    /** The hint sheet's title bar: what's left in this game. */
    fun left(n: Int): String = when {
        n <= 0 -> "No free puzzles left in this game"
        n == 1 -> "1 free puzzle left in this game"
        else -> "$n free puzzles left in this game"
    }
    /** The small button beside it: the offer, with free puzzles still left. */
    const val UNLOCK = "Unlock hints"

    /** "three", for the offer's words: a count as NumberFormatter's spell-out says it (English). */
    fun spelled(n: Int): String = SPELLED.getOrNull(n) ?: "$n"
    private val SPELLED = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty")

    /** The offer's headline, and the title bar's line with it: this game's free puzzles used, or
     *  (asked for with some left) what's left. */
    const val HEADLINE = "NEVER GET STUCK AGAIN."
    fun used(of: Int) = if (of == 1) "You've used your free puzzle in this game." else "You've used your ${spelled(of)} free puzzles in this game."
    fun stillLeft(n: Int) = if (n == 1) "You have one free puzzle left in this game." else "You have ${spelled(n)} free puzzles left in this game."

    /** A purchase's moment, on its card (HintOffer's `yours`); and a held pass on the game's page, in
     *  the hint sheet's title bar (the name, beside the gold ticket) and on a cover in My Games (spoken). */
    const val YOURS = "$NAME: yours"
    const val PLUS_YOURS = "PointyClicky+: yours"
    const val YOURS_WHAT = "Unlimited NudgeAI hints in this game."

    /** The pass's card: its name and the store's price, what it gives, how it's paid for, its button. */
    fun passLabel(price: String) = "${NAME.uppercase()} · $price"
    fun passWhat(game: String) = "Unlimited hints in $game."
    const val PASS_HOW = "Pay once. Yours to keep."
    const val GET_PASS = "Get $NAME"
    /** PointyClicky+'s card, the same four. */
    const val PLUS_NAME = "POINTYCLICKY+"
    fun plusLabel(price: String) = "$PLUS_NAME · $price/month"
    const val PLUS_WHAT = "Unlimited hints in every game."
    const val PLUS_HOW = "Monthly subscription. Cancel anytime."
    const val GET_PLUS = "Get PointyClicky+"
    /** The button under "Nothing came back" (PlatformWords.STORE_DARK): asks the store again. */
    const val TRY_AGAIN = "Try again"
    /** In the headline's place: a purchase that failed, or one that is waiting (a slow card, cash, a parent's approval). */
    const val FAILED = "That purchase didn't go through. Try again."
    const val PENDING = "Waiting for approval. Your $NAME unlocks then."
    const val PLUS_PENDING = "Waiting for approval. PointyClicky+ starts then."
    /** The button that asks the store again for what this account has bought (the offer, Setup,
     *  and a rung that couldn't confirm a purchase), and the sentence that sends the player to it. */
    const val RESTORE = "Restore purchases"
    const val TRY_RESTORE = "Try $RESTORE."
    /** A hint refused while the phone holds PointyClicky+, or this game's pass: the server didn't
     *  take it (a refund it has heard of, a token it couldn't read). */
    const val PLUS_UNCONFIRMED = "Couldn't confirm your PointyClicky+ subscription. $TRY_RESTORE"
    const val PASS_UNCONFIRMED = "Couldn't confirm your $NAME for this game. $TRY_RESTORE"
    /** The third way, as it always was. */
    const val WALKTHROUGH = "Or read the free walkthrough on pointyclicky.app"
    /** "three puzzles in each game are free", for Setup's words about PointyClicky+. */
    fun freeRule(of: Int) = if (of == 1) "one puzzle in each game is free" else "${spelled(of)} puzzles in each game are free"
    /** Setup's list: one game's pass. */
    fun held(game: String) = "$game $NAME"
}
