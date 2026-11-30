// Twin: PlusOffer.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.PlatformWords
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.hints.FreePuzzles
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.services.Plus

/** PointyClicky+ for someone who hasn't subscribed: what it is, the price and renewal terms beside
 *  the button, Terms and Privacy (Restore purchases is Setup's next card, beside what's been
 *  bought). Setup shows this; the hint sheet's offer is `HintOffer`, below. If the store doesn't
 *  answer, it says so with a retry: the subscription never vanishes. Android has no saves between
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
            PixelText(PlatformWords.PLUS_NOT_LOADED, color = theme.muted)
            PixelButton("Try again", icon = "clock", style = PixelButtonStyle.Secondary, fullWidth = true) { AppWork.launch("PointyClicky+ refresh") { p.refresh() } }
        }
        PixelHStack(spacing = Space.gap) {
            PixelButton("Terms", style = PixelButtonStyle.Ghost) { AppLinks.open(context, AppLinks.page("terms")) }
            PixelButton("Privacy", style = PixelButtonStyle.Ghost) { AppLinks.open(context, AppLinks.page("privacy")) }
        }
    }
}

/** The hint sheet's offer (docs/GAME-PASS.md; redesigned 29 Nov 2026: less prose, nothing
 *  said twice, no scrolling): two ways to unlimited hints, of equal weight, side by side as the
 *  game is played. This game's Hint Pass at Google Play's own price, and PointyClicky+. A pass the
 *  store doesn't give (a new book whose product isn't live yet) simply isn't offered:
 *  PointyClicky+ stands alone. A purchase that fails or waits says so above the two
 *  (`hintOfferTrouble`, which the sheet shows in the headline's place), and they keep their words. Under them the subscription's renewal terms, as short as Play's policy allows;
 *  Terms, Privacy and Restore purchases are `HintOfferLinks`, which the sheet puts in its footer
 *  beside the way out. */
@Composable
fun HintOffer(game: Game, previewPrice: String? = null, unlocked: () -> Unit = {}) {
    val theme = LocalTheme.current
    val p = Plus
    // The pass's product, asked of Google Play as the offer comes up.
    LaunchedEffect(game.id) { p.loadPass(game.id) }
    val plusPrice = p.price ?: previewPrice
    // The pass, once the store has given it (its price is the store's).
    val passPrice = p.passPrice(game.id)
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) {
        OfferCards {
            if (passPrice != null) OfferCard(PassWords.passLabel(passPrice), PassWords.passWhat(game.shortTitle), PassWords.PASS_HOW, PassWords.GET_PASS) {
                AppWork.launch("Hint Pass purchase") { if (p.buyPass(game.id) == Plus.Bought.Yes) unlocked() }
            }
            if (plusPrice != null) OfferCard(PassWords.plusLabel(plusPrice), PassWords.PLUS_WHAT, PassWords.PLUS_HOW, PassWords.GET_PLUS) {
                AppWork.launch("PointyClicky+ purchase") { if (p.buy() == Plus.Bought.Yes) unlocked() }
            }
            else OfferCard(PassWords.PLUS_NAME, PlatformWords.PLUS_NOT_LOADED, null, "Try again", icon = "clock") { AppWork.launch("PointyClicky+ refresh") { p.refresh() } }
        }
        if (plusPrice != null) PixelText(PlatformWords.RENEWAL, face = PixelFace.Small, color = theme.muted)
    }
}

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
    PixelHStack(spacing = Space.gap) {
        PixelButton("Terms", style = PixelButtonStyle.Ghost) { AppLinks.open(context, AppLinks.page("terms")) }
        PixelButton("Privacy", style = PixelButtonStyle.Ghost) { AppLinks.open(context, AppLinks.page("privacy")) }
        PixelButton(PassWords.RESTORE, style = PixelButtonStyle.Ghost) {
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
    /** In the headline's place: a purchase that failed, or one that is waiting (a slow card, cash, a parent's approval). */
    const val FAILED = "That purchase didn't go through. Try again."
    const val PENDING = "Waiting for approval. Your $NAME unlocks then."
    const val PLUS_PENDING = "Waiting for approval. PointyClicky+ starts then."
    /** The button that asks the store again for what this account has bought (the offer and
     *  Setup): iOS's words, which name no mechanism. A rung that couldn't confirm a purchase has
     *  the same action under Android's own name, and the sentences that send the player to it
     *  (PlatformWords.CHECK_STORE and TRY_CHECK_STORE; two names for one action: held.md, E4). */
    const val RESTORE = "Restore purchases"
    /** The third way, as it always was. */
    const val WALKTHROUGH = "Or read the free walkthrough on pointyclicky.app"
    /** "three puzzles in each game are free", for Setup's words about PointyClicky+. */
    fun freeRule(of: Int) = if (of == 1) "one puzzle in each game is free" else "${spelled(of)} puzzles in each game are free"
    /** Setup's list: one game's pass. */
    fun held(game: String) = "$game $NAME"
}
