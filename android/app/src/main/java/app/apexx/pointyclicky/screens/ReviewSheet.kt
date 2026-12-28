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
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.services.CaseFile
import app.apexx.pointyclicky.services.ProblemReport
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

private enum class ReviewStep { Stars, Note, CaseFile, Sent }

/** The review sheet (ReviewAsk): five stars, gold when chosen (StarPicker). 4–5 go to Play's own review (Twin's
 *  mapping: our star sheet first, then Play In-App Review); 1–3 move on to a note that comes to
 *  us, with the store a tap away. "Something wrong? Tell us" (Setup, a game's page) opens straight
 *  at the note, with a tick box for the log (ProblemReport: ReviewWords.WITH_LOG says what it carries;
 *  Simon, 24 and 26 Dec 2026). Its Send first asks for the case file (CaseFile; 26 Dec 2026):
 *  the files that would help with the note, shown as YOUR CASE FILE with Send it | Just the note; no
 *  answer in a few seconds, the report goes as before. Never mind while it waits sends nothing. Files
 *  too big to go: the report goes with just the note. */
@Composable
fun ReviewSheet(mode: ReviewAsk.Mode) {
    val theme = LocalTheme.current; val context = LocalContext.current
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
    /** YOUR CASE FILE: what the server picked for the note, shown before anything more goes. */
    var picked by remember { mutableStateOf<CaseFile.Picked?>(null) }
    var showingFiles by remember { mutableStateOf(false) }
    /** Send's wait for the case file: Never mind cancels it, and nothing goes. */
    var asking by remember { mutableStateOf<Job?>(null) }
    val close = { Sfx.play(Sfx.Back); asking?.cancel(); ReviewAsk.mode = null; ReviewAsk.tellAbout = null }
    var chosen by remember { mutableIntStateOf(0) }
    LaunchedEffect(chosen) {
        if (chosen == 0) return@LaunchedEffect
        delay(350)      // view-only: the stars lit, then on (this sheet's own step)
        if (ReviewAsk.rated(chosen)) step = ReviewStep.Note      // 4–5 closes the sheet and goes to the store
    }
    /** The report: with the case file's files (Send it), or as before (Just the note, or no case file):
     *  the note and, if ticked, the log, or for a plain note no report at all. */
    fun send(p: CaseFile.Picked?) {
        if (sending) return
        val text = note.trim()
        sending = true; failed = false
        if (mode == ReviewAsk.Mode.Tell && (withLog || p != null)) AppWork.launch("problem report send") {
            val about = ReviewAsk.tellAbout
            var outcome = ProblemReport.send(text, if (withLog || p?.appLog == true) log else "", about,
                files = p?.files ?: emptyList(), extra = p?.let { mapOf("case" to it.token) } ?: emptyMap())
            // The files too big to go: the note still does (with the log if ticked), never a dead "Try again".
            if (outcome == ProblemReport.Outcome.NotSent(ProblemReport.Failure.TooBig) && p != null) {
                AppLog.note("report: the case file's files were too big; sending just the note")
                outcome = ProblemReport.send(text, if (withLog) log else "", about)
            }
            sending = false
            if (outcome is ProblemReport.Outcome.Sent) { code = outcome.code; Sfx.play(Sfx.Confirm); step = ReviewStep.Sent } else { Sfx.play(Sfx.Error); failed = true }
        } else AppWork.launch("review send") {
            val ok = ReviewAsk.send(stars, text)
            sending = false
            if (ok) { Sfx.play(Sfx.Confirm); step = ReviewStep.Sent } else { Sfx.play(Sfx.Error); failed = true }
        }
    }
    val submit = {
        val text = note.trim()
        if (!sending) {
            if (text.isEmpty() && stars == 0) Sfx.play(Sfx.Error)
            else {
                sending = true; failed = false
                asking = AppWork.launch("problem report case file") {
                    // "Something wrong?": the case file first; nothing picked, or no answer in time, and it goes as before.
                    val p = if (mode == ReviewAsk.Mode.Tell) CaseFile.ask(text, ReviewAsk.tellAbout, Library.shared, log) else null
                    // Never mind while it waited: the sheet is gone, and nothing goes.
                    if (ReviewAsk.mode != mode) return@launch
                    sending = false
                    if (p != null && CaseFile.lines(p, withLog).isNotEmpty()) { picked = p; step = ReviewStep.CaseFile; return@launch }
                    send(null)
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (mode != ReviewAsk.Mode.Tell) return@LaunchedEffect
        // dev: `-report-note <words>` written in, `-report-shown` the log open (and written to Documents/report-sent.txt), `-report-send` sent
        // (`-case-send` / `-case-note`: YOUR CASE FILE answered Send it / Just the note; its lines written to Documents/report-case.txt).
        DevArgs.value("-report-note")?.let { note = it }
        showingLog = DevArgs.has("-report-shown")
        if (showingLog) runCatching { java.io.File(app.apexx.pointyclicky.models.Paths.documents, "report-sent.txt").writeText(log) }   // the whole of it, for a check
        if (DevArgs.has("-report-send")) submit()
        // `-report-never-mind [seconds]`: Never mind pressed that long after (1 s), while the case file is waited on (nothing goes).
        if (DevArgs.has("-report-never-mind")) {
            delay(((DevArgs.value("-report-never-mind")?.toDoubleOrNull() ?: 1.0) * 1000).toLong())   // view-only: a dev flag's press on this sheet
            close()
        }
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
                    PixelButton(if (sending) ProblemReport.Words.SENDING else "Send", Modifier.weight(1f), style = PixelButtonStyle.Primary, fullWidth = true, action = submit)
                }
            }) {
                PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                    PixelText(if (mode == ReviewAsk.Mode.Tell) "What's not working? It comes straight to us." else "What would make it better? It comes straight to us.", color = theme.cream)
                    PixelTextField(note, { note = it }, lines = 3..6)
                    PixelText("Email for a reply (optional)", face = PixelFace.Small, color = theme.muted)
                    PixelTextField(ReviewAsk.email, { ReviewAsk.email = it }, email = true)
                    if (mode == ReviewAsk.Mode.Tell) {
                        // The tick box for the log.
                        PixelHStack(spacing = Space.gap) {
                            PixelCheckbox(withLog, { withLog = it })
                            PixelText(ReviewWords.WITH_LOG, face = PixelFace.Small, color = theme.cream)
                        }
                        // What's sent: the log word for word, on a tap.
                        if (withLog) {
                            if (showingLog) PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                                PixelText(ReviewWords.SHOWN, face = PixelFace.Small, color = theme.amber)
                                SelectionContainer { PixelText(log, face = PixelFace.Small, color = theme.muted) }
                            } else RevealRow(ReviewWords.REVEAL, ReviewWords.REVEAL_NOTE, reachable = true,
                                spoken = "${ReviewWords.REVEAL}, ${ReviewWords.REVEAL_NOTE}") { showingLog = true }   // the button's name as SwiftUI joins it
                        }
                    }
                    if (failed) PixelText(ReviewWords.FAILED, face = PixelFace.Small, color = theme.red)
                    // Their stars are theirs to give: the store stays a tap away.
                    if (mode != ReviewAsk.Mode.Tell) PixelButton(PlatformWords.RATE_ON_STORE, icon = "external", style = PixelButtonStyle.Ghost) {
                        AppLinks.open(context, ReviewAsk.LISTING); close()
                    }
                }
            }
            // YOUR CASE FILE: the picks in plain words, what they come to, the server's one line, every file on a tap.
            ReviewStep.CaseFile -> picked?.let { p ->
                PixelDialog(CaseFile.Words.TITLE, kind = OverlayKind.Sheet, footer = {
                    PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                        PixelButton(CaseFile.Words.JUST_NOTE, Modifier.weight(1f), style = PixelButtonStyle.Secondary, fullWidth = true) { send(null) }
                        PixelButton(if (sending) ProblemReport.Words.SENDING else CaseFile.Words.SEND_IT, Modifier.weight(1f), style = PixelButtonStyle.Primary, fullWidth = true) { send(p) }
                    }
                }) {
                    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                        PixelText(CaseFile.Words.INTRO, color = theme.cream)
                        PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
                            for (line in CaseFile.lines(p, withLog)) PixelText("· $line", color = theme.cream)
                        }
                        PixelText(CaseFile.total(p, withLog), face = PixelFace.Small, color = theme.amber)
                        if (p.reason.isNotEmpty()) PixelText(p.reason, face = PixelFace.Small, color = theme.muted)
                        PixelText(CaseFile.Words.KEPT, face = PixelFace.Small, color = theme.muted)
                        if (showingFiles) PixelText(CaseFile.fileLines(p, withLog).joinToString("\n"), face = PixelFace.Small, color = theme.muted)
                        else RevealRow(CaseFile.Words.REVEAL, CaseFile.Words.REVEAL_NOTE, reachable = true,
                            spoken = "${CaseFile.Words.REVEAL}, ${CaseFile.Words.REVEAL_NOTE}") { showingFiles = true }
                        if (failed) PixelText(ReviewWords.FAILED, face = PixelFace.Small, color = theme.red)
                    }
                }
                LaunchedEffect(p) {
                    // dev: its lines written to Documents/report-case.txt; `-case-send` / `-case-note` answer it.
                    if (BuildConfig.DEBUG) runCatching {
                        java.io.File(app.apexx.pointyclicky.models.Paths.documents, "report-case.txt").writeText(
                            (CaseFile.lines(p, withLog) + listOf(CaseFile.total(p, withLog), p.reason, "") + CaseFile.fileLines(p, withLog)).joinToString("\n"))
                    }
                    if (DevArgs.has("-case-send")) send(p) else if (DevArgs.has("-case-note")) send(null)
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
    /** Its way in: Setup's row and a game's page. */
    const val TELL_ROW = "Something wrong? Tell us"
    const val WITH_LOG = "Add the app's log and how the app last closed, from the last 24 hours, plus the phone's state now and your last three games' save lists (never what's in them). Your GOG name, email addresses, the device's name and anything typed in a game or search are taken out first."
    const val REVEAL = "WHAT'S SENT"
    const val REVEAL_NOTE = "See every word before it goes"
    const val SHOWN = "WHAT'S SENT, WORD FOR WORD"
    val FAILED = ProblemReport.Words.COULDNT_SEND + " Try again, or email ${AppLinks.SUPPORT_MAIL}."
    const val YOUR_CODE = "Your reference:"
    const val QUOTE = "Quote it in an email or post to us so we can find your report."
}
