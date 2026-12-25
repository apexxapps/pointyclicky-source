// Twin: HintSheet.swift
package app.apexx.pointyclicky.hints

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.app.PlatformWords
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.components.AnswerSource
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.BlinkCursor
import app.apexx.pointyclicky.components.OverlayKind
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.RevealRow
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.components.GoldTicket
import app.apexx.pointyclicky.screens.HINT_OFFER_FANFARE
import app.apexx.pointyclicky.screens.HintOffer
import app.apexx.pointyclicky.screens.HintOfferLinks
import app.apexx.pointyclicky.screens.hintOfferTrouble
import app.apexx.pointyclicky.screens.PassWords
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** The hint screen: the puzzle in front of you, by its spoiler-free title, and three rungs
 *  underneath, numbered in order (1 · Nudge, 2 · Hint, 3 · Just Tell Me), each from an advisor
 *  talking to the player, in the game's tone. The nudge is there the moment it opens; each of the
 *  other two is a RevealRow that opens in place, and only once the one before it is open. Off the
 *  routes the walkthrough covers the rungs give way to one panel that says so.
 *
 *  Without PointyClicky+ or the game's Hint Pass (from 1.5.0, docs/GAME-PASS.md): three puzzles
 *  in each game, for good, counted by the server. The nudge waits for a tap on a puzzle not yet
 *  counted, a small line says how many are left in this game, and once the three are used the
 *  same panel holds the offer: this game's pass, PointyClicky+, the free walkthrough. A purchase
 *  there has its moment before the rungs (`yours`); with the game's pass held the title bar's
 *  corner shows the gold ticket for good (`corner`). The hints
 *  ARE NudgeAI: no plain walkthrough text in the app. */
@Composable
fun HintSheet(matcher: HintMatcher, nudgeAI: NudgeAI, game: Game, close: () -> Unit) {
    val theme = LocalTheme.current
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val said = remember { mutableStateMapOf<NudgeAI.Ask, String>() }
    /** What the newest rung asked here had behind it (SourceDots); null for rungs kept from before. */
    var source by remember { mutableStateOf<AnswerSource?>(null) }
    var loading by remember { mutableStateOf<NudgeAI.Ask?>(null) }
    val failed = remember { mutableStateMapOf<NudgeAI.Ask, Trouble>() }
    /** The server gives no free puzzles at all (FREE_PER_GAME off): the offer straight away. */
    var plusOnly by remember { mutableStateOf(false) }
    /** The player tapped "Unlock hints": the offer, with free puzzles still left. */
    var asked by remember { mutableStateOf(false) }
    /** What a purchase from the offer just bought, while its moment lasts (HINT_OFFER_FANFARE): the
     *  offer stays up, that card saying it's yours, then the rungs. */
    var yours by remember { mutableStateOf<Plus.Buying?>(null) }
    /** A purchase from the offer under way: the offer stays up until it ends (what's bought is held
     *  a moment before the purchase returns, which would swap the offer for the rungs). */
    var buying by remember { mutableStateOf(false) }

    val gameID = matcher.book.game
    /** Unlimited here: PointyClicky+, or this game's Hint Pass. */
    val paid = Plus.unlimited(gameID)
    /** The offer instead of the rungs: nothing bought, and either this game's free puzzles are
     *  used (and this isn't one of them) or the server gives none. */
    val offer: Boolean = run {
        if (yours != null || buying) return@run true
        if (paid || matcher.offRoute != null) return@run false
        if (plusOnly || asked) return@run true
        val step = matcher.next ?: return@run false
        FreePuzzles.spent(gameID, step.id)
    }

    fun fetch(ask: NudgeAI.Ask, step: HintBook.Step) {
        if (loading != null) return
        loading = ask; failed.remove(ask)
        AppWork.launch("hint") {
            var chain: NudgeAI.Ask? = null
            try {
                val reply = nudgeAI.ask(ask, matcher); val text = reply.text
                // The player moved on while we waited: this answer is for a puzzle that's gone.
                if (matcher.next?.id != step.id) return@launch
                said[ask] = text
                source = reply.source
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                matcher.record(text, step, ask)
                // Dev: `-hints-all` fills every rung in turn, `-hints-two` the nudge and hint (screenshots).
                val fill = if (DevArgs.has("-hints-all")) 3 else if (DevArgs.has("-hints-two")) 2 else 1
                val after = NudgeAI.Ask.entries.getOrNull(ask.index + 1)
                if (ask.index + 1 < fill && after != null && said[after] == null) chain = after
            } catch (_: NudgeAI.Failure.FreeSpent) {
                // This game's free puzzles are used: FreePuzzles knows, and the panel turns to the offer.
                // Unless the phone holds PointyClicky+ or the game's pass and the server didn't take it:
                // no offer shows then (it's bought), so the rung says so, with the store asked again.
                if (paid) failed[ask] = Trouble(if (Plus.holdsPass(gameID)) PassWords.PASS_UNCONFIRMED else PassWords.PLUS_UNCONFIRMED, restore = true)
            } catch (e: NudgeAI.Failure.Http) {
                if (e.code == 402 && e.reason == "subscription" && !e.fellBack && !Plus.unlimited(gameID)) plusOnly = true   // a server that gives no free puzzles: the offer
                else failed[ask] = explain(e)
            } catch (e: Exception) {
                failed[ask] = explain(e)
            } finally {
                loading = null
            }
            chain?.let { next -> AppWork.launch("hint, the next rung") { fetch(next, step) } }
        }
    }

    /** Opening is the gesture: what NudgeAI already said about this puzzle comes back, and the
     *  nudge is fetched if it hasn't been. Free: only a puzzle already counted in this game is
     *  asked straight away. */
    fun open() {
        if (offer) return
        val step = matcher.ready ?: return
        val kept = matcher.rungs(step)
        for (a in NudgeAI.Ask.entries) kept[a]?.let { said[a] = it }
        val paidFor = Plus.unlimited(gameID) || FreePuzzles.isCounted(gameID, step.id) || DevArgs.has("-hints-two") || DevArgs.has("-hints-all")
        if (said[NudgeAI.Ask.Nudge] == null && paidFor) fetch(NudgeAI.Ask.Nudge, step)
    }

    LaunchedEffect(matcher.next?.id) { said.clear(); failed.clear(); open() }
    // The same puzzle, now in sight (the fresh reading is in, or control is back): its nudge.
    val ready = matcher.ready != null
    LaunchedEffect(ready) { if (ready && said.isEmpty() && failed.isEmpty()) open() }
    var wasOffer by remember { mutableStateOf(offer) }
    LaunchedEffect(offer) { if (wasOffer && !offer) open(); wasOffer = offer }   // the pass bought, or subscribed

    /** With the offer up: out of free puzzles (not just asking, with some left). */
    val spent = !plusOnly && !(asked && !(matcher.next?.let { FreePuzzles.spent(gameID, it.id) } ?: false))
    /** Nothing bought: how many free puzzles are left in this game, in the title bar. With the
     *  offer up the same place says it in a sentence (the game's three used, or what's left when
     *  the offer was asked for), so the panel keeps its room for the two ways (a server that
     *  gives no free puzzles: nothing to say of them). */
    val freeNote: String? = when {
        paid -> null
        !offer -> PassWords.left(FreePuzzles.left(gameID))
        plusOnly -> null
        spent -> PassWords.used(FreePuzzles.of)
        else -> PassWords.stillLeft(FreePuzzles.left(gameID))
    }

    /** The title bar's corner, one rule (1.5.1): PointyClicky+ says nothing there, as ever; this
     *  game's Hint Pass, the gold ticket and its name, for good (it comes as the pass is bought, in
     *  its moment, and goes if it's refunded); neither, the free puzzles (`freeNote`). */
    val passHere = !Plus.entitled && Plus.holdsPass(gameID)
    val corner: String? = if (passHere) PassWords.NAME else freeNote

    @Composable fun words(text: String) = PixelText(text, color = theme.cream)

    /** While a reading or NudgeAI's words are on their way. */
    @Composable fun thinking() = PixelHStack(spacing = Space.gap) { PixelText(HintWords.THINKING, color = theme.muted); BlinkCursor() }

    /** The next rung to open: every one before it has said its piece, and nothing is on its way. */
    fun reachable(ask: NudgeAI.Ask) = loading == null && NudgeAI.Ask.entries.filter { it.index < ask.index }.all { said[it] != null }

    @Composable fun rung(ask: NudgeAI.Ask, name: String, closed: String, step: HintBook.Step, spoken: String? = null) {
        val label = "${ask.index + 1} · ${name.uppercase()}"
        if (said[ask] == null && loading != ask && failed[ask] == null) {
            RevealRow(label, closed, reachable(ask), spoken = spoken ?: closed) { fetch(ask, step) }
        } else PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
            PixelText(label, face = PixelFace.Small, color = theme.amber)
            val text = said[ask]; val why = failed[ask]
            when {
                text != null -> words(text)
                loading == ask -> thinking()
                why != null -> {
                    PixelText(why.text, face = PixelFace.Small, color = theme.red)
                    PixelHStack(spacing = Space.row) {
                        PixelButton("Try again", icon = "clock", style = PixelButtonStyle.Secondary) { fetch(ask, step) }
                        if (why.restore) PixelButton(PassWords.RESTORE, style = PixelButtonStyle.Secondary) {
                            AppWork.launch("PointyClicky+ restore") { Plus.restore(); fetch(ask, step) }
                        }
                    }
                }
            }
        }
    }

    @Composable fun link(text: String, url: String) =
        PixelHStack(Modifier.clickable { AppLinks.open(context, url) }, spacing = Space.row) {
            PixelText(text, face = PixelFace.Small, color = theme.cyan)
            PixelIcon("external", color = theme.dim)
        }

    /** The pass bought, PointyClicky+ subscribed to, or either restored: back to the rungs. */
    val bought = { said.clear(); plusOnly = false; asked = false; open() }

    /** Bought from the offer: its moment first (the card says it's yours, with the success blip
     *  READY TO PLAY! has and a confirming tap), then straight on to the hint that was asked for. */
    val celebrate = { what: Plus.Buying ->
        yours = what
        Sfx.play(Sfx.Download)
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        scope.launch { delay(HINT_OFFER_FANFARE); yours = null; bought() }   // view-only: the fanfare's beat, on this sheet's own state
        Unit
    }
    /** Buy PointyClicky+ or this game's pass from the offer (Plus's one purchase routine); gone
     *  through, its moment. */
    val get = { what: Plus.Buying ->
        buying = true
        AppWork.launch("purchase") {
            val how = when (what) { Plus.Buying.Plus -> Plus.buy(); is Plus.Buying.Pass -> Plus.buyPass(what.game) }
            AppLog.note("plus", "$what -> $how")
            buying = false
            if (how == Plus.Bought.Yes) celebrate(what)
        }
        Unit
    }

    Overlay {
        // The offer and the rungs are different pages of the one dialog: each starts at its top
        // (the offer is scrolled to reach PointyClicky+; the rungs after it came up with their title cut off).
        key(offer) {
        PixelDialog("Need a hand?", width = Space.wideDialog, kind = OverlayKind.Sheet, note = corner, mark = if (passHere) ({ GoldTicket() }) else null,
            source = if (said.isEmpty()) null else source,
            action = if (!paid && !offer && matcher.offRoute == null) (PassWords.UNLOCK to { Sfx.play(Sfx.Tap); asked = true }) else null,
            footer = {
                PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                    // With the offer up: Terms, Privacy and Restore purchases, in view before any purchase.
                    if (offer) HintOfferLinks(game, bought) else NudgeAILabel()
                    PixelSpacer()
                }
            },
            // The ✕ in the bar is the way out (tapping outside, or the bulb, also closes; from an offer
            // that was asked for, it goes back to the rungs).
            close = { if (asked) { asked = false; open() } else close() }) {
            // Room under the last rung, so its bevel never meets the bottom of the scrolling content
            // (the offer ends in a line of words and needs none: it fits a small phone without scrolling).
            PixelVStack(Modifier.fillMaxWidth().pad(Edges.Bottom, if (offer) 0f else Space.row), alignment = Alignment.Start, spacing = if (offer) Space.row else Space.header) {
                val step = matcher.ready
                when {
                    offer -> {
                        // The headline; or, in its place, a purchase that failed or is waiting (the two ways keep their words).
                        val trouble = hintOfferTrouble(game)
                        if (trouble != null) PixelText(trouble.first, color = if (trouble.second) theme.amber else theme.red)
                        else PixelText(PassWords.HEADLINE, face = PixelFace.Display, color = theme.cream)
                        // Dev: `-plus-preview £2.99` shows PointyClicky+'s price here too when no store answers (as Setup's card does).
                        HintOffer(game, previewPrice = if (BuildConfig.DEBUG) Plus.previewPrice else null, yours = yours, get = get)
                        link(PassWords.WALKTHROUGH, AppLinks.page("walkthroughs/${game.id}"))
                    }
                    step != null -> {
                        // Nothing left to solve in this room: say so before the puzzle elsewhere.
                        if (!matcher.isHere(step)) PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
                            PixelText("NOTHING TO SOLVE HERE YET", face = PixelFace.Small, color = theme.amber)
                            PixelText(matcher.place(step)?.let { "Your next puzzle: $it." } ?: "Your next puzzle is somewhere else.", color = theme.cream)
                        }
                        // Which puzzle, by its spoiler-free title: proof it knows where you are.
                        step.title?.let { PixelText(it.uppercase(), face = PixelFace.Display, color = theme.cream) }
                        rung(NudgeAI.Ask.Nudge, "Nudge", "Give me a nudge", step)
                        rung(NudgeAI.Ask.Hint, "Hint", "A little more help", step, spoken = "Show the hint")
                        rung(NudgeAI.Ask.Next, "Just tell me", "The answer, straight", step, spoken = "Show the answer")
                    }
                    matcher.looking -> thinking()
                    matcher.watching -> words("Nothing to solve yet. Hints come back when you're in control.")
                    matcher.state.room < 0 -> words("Hints wake up once the game is running.")
                    matcher.offRoute != null -> {
                        PixelText("OFF OUR WALKTHROUGH'S ROUTE", face = PixelFace.Small, color = theme.amber)
                        PixelText("YOU'VE FOUND ANOTHER WAY", face = PixelFace.Display, color = theme.cream)
                        words("Your game has gone a way our walkthrough doesn't follow. That means NudgeAI can't tell which puzzle comes next, and it won't guess. This doesn't use a free puzzle.")
                        link("The full walkthrough on pointyclicky.app", AppLinks.page("walkthroughs/${game.id}"))
                    }
                    else -> words("Nothing open right now. Try another screen, or just explore.")
                }
            }
        }
        }
    }
}

/** What went wrong, in a line, and whether Restore purchases could fix it. */
data class Trouble(val text: String, val restore: Boolean = false) {
    companion object {
        /** The server's "empty" and the app's own empty answer say the same. */
        const val NO_ANSWER = "No answer came back. Try again."
    }
}

/** Why NudgeAI didn't answer, one cause per line. By now it has already tried once more by itself
 *  (NudgeAI.worthRetrying). "This iPhone" is "This phone" (DECISIONS.md); a line naming App Attest is PlatformWords' Android twin. */
fun explain(error: Exception): Trouble {
    when (error) {
        is UnknownHostException, is ConnectException -> return Trouble("No connection. NudgeAI needs the internet.")
        is SocketTimeoutException -> return Trouble("NudgeAI took too long. Try again in a moment.")
        is NudgeAI.Failure.Http -> {
            val code = error.code; val reason = error.reason; val fellBack = error.fellBack
            when {
                code == 402 && fellBack -> return Trouble(PlatformWords.NO_PROOF_NO_PLUS, true)
                code == 402 -> return Trouble(PassWords.PLUS_UNCONFIRMED, true)
                code == 401 && fellBack && Plus.locked -> return Trouble(PlatformWords.NO_PROOF_FREE, true)
                code == 401 && fellBack -> return Trouble(PlatformWords.NO_PROOF_NO_PLUS_SENT, true)
                code == 401 -> return Trouble("NudgeAI couldn't check this copy of the app. Try again in a moment.")
                code == 429 && reason == "device_cap" -> return Trouble("That's plenty of hints for one day. More tomorrow!")
                code == 429 && reason == "spend_cap" -> return Trouble("NudgeAI has done all its thinking for today. It's back tomorrow.")
                code == 429 && reason == "rate" -> return Trouble("Slow down a moment, then try again.")
                code == 429 || reason == "busy" -> return Trouble("NudgeAI is busy. Try again in a moment.")
                reason == "drift" -> return Trouble("NudgeAI couldn't be sure of the answer. Try again.")
                reason == "empty" -> return Trouble(Trouble.NO_ANSWER)
                reason?.startsWith("upstream") == true -> return Trouble("NudgeAI couldn't think just now. Try again in a moment.")
                code in 500..599 && reason == null -> return Trouble("NudgeAI's server is down for a moment. Try again shortly.")
                code == 400 -> { AppLog.note("nudgeai", "unexplained $error"); return Trouble("NudgeAI didn't understand the question. Try again, or update the app.") }
                reason == null && error.msg.firstOrNull()?.isLetter() == true && !error.msg.startsWith("server ") ->
                    return Trouble(error.msg.replaceFirstChar { it.uppercase() } + ".")   // an older server's own words
            }
        }
        is NudgeAI.Failure.Refused -> return Trouble("NudgeAI wouldn't answer that one.")
        is NudgeAI.Failure.Empty -> return Trouble(Trouble.NO_ANSWER)
        is IOException -> return Trouble("Couldn't reach NudgeAI. Check your connection and try again.")
    }
    AppLog.note("nudgeai", "unexplained failure $error")
    return Trouble("NudgeAI is having a moment.")
}

/** Says the hints are written live by NudgeAI, not looked up. */
@Composable
fun NudgeAILabel() {
    val theme = LocalTheme.current
    PixelHStack(Modifier.clearAndSetSemantics { contentDescription = "Powered by NudgeAI" }, spacing = Space.gap) {
        PixelIcon("bulb", color = theme.cyan)
        PixelText("Powered by NudgeAI", face = PixelFace.Small, color = theme.cyan)
    }
}

/** The hint screen's own words (iOS's HintWords; its others are the big screen's panel). */
object HintWords {
    /** While NudgeAI writes (a rung, the recap). */
    const val THINKING = "Thinking"
}
