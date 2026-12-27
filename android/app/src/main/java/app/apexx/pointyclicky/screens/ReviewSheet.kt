// Twin: ReviewSheet.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.PlatformWords
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.selection.SelectionContainer
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.OverlayKind
import app.apexx.pointyclicky.components.PixelCheckbox
import app.apexx.pointyclicky.components.RevealRow
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.PixelTextField
import app.apexx.pointyclicky.components.StarPicker
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.ProblemReport
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ReviewStep { Stars, Note, Sent }

/** The review sheet (ReviewAsk): five stars, gold when chosen (StarPicker). 4–5 go to Play's own review (Twin's
 *  mapping: our star sheet first, then Play In-App Review); 1–3 move on to a note that comes to
 *  us, with the store a tap away. Setup's "Something wrong? Tell us" opens straight at the note,
 *  with a tick box to send the app's last 24 hours of log too (ProblemReport; 24 Dec 2026). */
@Composable
fun ReviewSheet(mode: ReviewAsk.Mode) {
    val theme = LocalTheme.current; val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stars by remember { mutableIntStateOf(0) }
    var step by remember { mutableStateOf(if (mode == ReviewAsk.Mode.Tell) ReviewStep.Note else ReviewStep.Stars) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    /** "Something wrong?": the log goes too (ticked to start), every word of it shown on a tap. */
    var withLog by remember { mutableStateOf(true) }
    var showingLog by remember { mutableStateOf(false) }
    /** What the log tick sends, read when the sheet opens (and so exactly what Send sends). */
    val log = remember { if (mode == ReviewAsk.Mode.Tell) ProblemReport.sent() else "" }
    /** The report's reference, when the log went. */
    var code by remember { mutableStateOf<String?>(null) }
    val close = { Sfx.play(Sfx.Back); ReviewAsk.mode = null }
    var chosen by remember { mutableIntStateOf(0) }
    LaunchedEffect(chosen) {
        if (chosen == 0) return@LaunchedEffect
        delay(350)      // view-only: the stars lit, then on (this sheet's own step)
        if (ReviewAsk.rated(chosen)) step = ReviewStep.Note      // 4–5 closes the sheet and goes to the store
    }
    val submit = {
        val text = note.trim()
        if (!sending) {
            if (text.isEmpty() && stars == 0) Sfx.play(Sfx.Error)
            else {
                sending = true; failed = false
                if (mode == ReviewAsk.Mode.Tell && withLog) AppWork.launch("problem report send") {
                    code = ProblemReport.send(text, log)
                    sending = false
                    if (code != null) { Sfx.play(Sfx.Confirm); step = ReviewStep.Sent } else { Sfx.play(Sfx.Error); failed = true }
                } else AppWork.launch("review send") {
                    val ok = ReviewAsk.send(stars, text)
                    sending = false
                    if (ok) { Sfx.play(Sfx.Confirm); step = ReviewStep.Sent } else { Sfx.play(Sfx.Error); failed = true }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (mode != ReviewAsk.Mode.Tell) return@LaunchedEffect
        // dev: `-report-note <words>` written in, `-report-shown` the log open (and written to Documents/report-sent.txt), `-report-send` sent.
        DevArgs.value("-report-note")?.let { note = it }
        showingLog = DevArgs.has("-report-shown")
        if (showingLog) runCatching { java.io.File(app.apexx.pointyclicky.models.Paths.documents, "report-sent.txt").writeText(log) }   // the whole of it, for a check
        if (DevArgs.has("-report-send")) submit()
    }
    Overlay {
        when (step) {
            ReviewStep.Stars -> PixelDialog(if (mode == ReviewAsk.Mode.Ask) "Enjoying PointyClicky?" else "Rate PointyClicky",
                footer = { PixelButton("Not now", style = PixelButtonStyle.Secondary, fullWidth = true, action = close) }) {
                PixelVStack(Modifier.fillMaxWidth(), spacing = Space.screen) {
                    PixelText("How many stars would you give it?", color = theme.cream)
                    StarPicker(stars) { n -> Sfx.play(Sfx.Pickup); stars = n; chosen = n }
                }
            }
            ReviewStep.Note -> PixelDialog(if (mode == ReviewAsk.Mode.Tell) "Something wrong?" else "Tell us more",
                kind = if (mode == ReviewAsk.Mode.Tell) OverlayKind.Sheet else OverlayKind.Card, footer = {
                PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                    PixelButton("Never mind", Modifier.weight(1f), style = PixelButtonStyle.Secondary, fullWidth = true, action = close)
                    PixelButton(if (sending) "Sending" else "Send", Modifier.weight(1f), style = PixelButtonStyle.Primary, fullWidth = true, action = submit)
                }
            }) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                    PixelText(if (mode == ReviewAsk.Mode.Tell) "What's not working? It comes straight to us." else "What would make it better? It comes straight to us.", color = theme.cream)
                    PixelTextField(note, { note = it }, lines = 3..6)
                    PixelText("Email for a reply (optional)", face = PixelFace.Small, color = theme.muted)
                    PixelTextField(ReviewAsk.email, { ReviewAsk.email = it }, email = true)
                    // The tick box for the log, and the log itself, word for word, on a tap.
                    if (mode == ReviewAsk.Mode.Tell) PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                        PixelHStack(spacing = Space.gap) {
                            PixelCheckbox(withLog, { withLog = it })
                            PixelText(ReviewWords.WITH_LOG, face = PixelFace.Small, color = theme.cream)
                        }
                        if (withLog) {
                            if (showingLog) {
                                PixelText(ReviewWords.SHOWN, face = PixelFace.Small, color = theme.amber)
                                SelectionContainer { PixelText(log, face = PixelFace.Small, color = theme.muted) }
                            } else RevealRow(ReviewWords.REVEAL, ReviewWords.REVEAL_NOTE, reachable = true,
                                spoken = "${ReviewWords.REVEAL}, ${ReviewWords.REVEAL_NOTE}") { showingLog = true }   // the button's name as SwiftUI joins it
                        }
                    }
                    if (failed) PixelText("Couldn't send it. Try again, or email ${AppLinks.SUPPORT_MAIL}.", face = PixelFace.Small, color = theme.red)
                    // Their stars are theirs to give: the store stays a tap away.
                    if (mode != ReviewAsk.Mode.Tell) PixelButton(PlatformWords.RATE_ON_STORE, icon = "external", style = PixelButtonStyle.Ghost) {
                        AppLinks.open(context, ReviewAsk.LISTING); close()
                    }
                }
            }
            ReviewStep.Sent -> PixelDialog("Thank you", close = close) {
                PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                    PixelText(if (ReviewAsk.replyTo == null) "We read every one." else "We read every one. We'll reply by email.", color = theme.cream)
                    code?.let { c ->
                        SelectionContainer { PixelText(ReviewWords.YOUR_CODE + " " + c, color = theme.amber) }
                        PixelText(ReviewWords.QUOTE, face = PixelFace.Small, color = theme.muted)
                    }
                }
            }
        }
    }
}

/** The log's words (through the copy editor, 24 Dec 2026; iOS's ReviewSheet.Words). */
object ReviewWords {
    const val WITH_LOG = "Add the app's log and how the app last closed, from the last 24 hours, plus the phone's state now and your last three games' save lists (never what's in them). Your GOG name, email addresses, the device's name and anything typed in a game or search are taken out first."
    const val REVEAL = "WHAT'S SENT"
    const val REVEAL_NOTE = "See every word before it goes"
    const val SHOWN = "WHAT'S SENT, WORD FOR WORD"
    const val YOUR_CODE = "Your reference:"
    const val QUOTE = "Quote it in an email or post to us so we can find your report."
}
