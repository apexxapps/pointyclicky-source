// Twin: ReviewSheet.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.PlatformWords
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.components.PixelTextField
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelImage
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.services.ReviewAsk
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ReviewStep { Stars, Note, Sent }

/** The review sheet (ReviewAsk): five stars, gold when chosen. 4–5 go to Play's own review (Twin's
 *  mapping: our star sheet first, then Play In-App Review); 1–3 move on to a note that comes to
 *  us, with the store a tap away. Setup's "Something wrong? Tell us" opens straight at the note. */
@Composable
fun ReviewSheet(mode: ReviewAsk.Mode) {
    val theme = LocalTheme.current; val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stars by remember { mutableIntStateOf(0) }
    var step by remember { mutableStateOf(if (mode == ReviewAsk.Mode.Tell) ReviewStep.Note else ReviewStep.Stars) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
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
                AppWork.launch("review send") {
                    val ok = ReviewAsk.send(stars, text)
                    sending = false
                    if (ok) { Sfx.play(Sfx.Confirm); step = ReviewStep.Sent } else { Sfx.play(Sfx.Error); failed = true }
                }
            }
        }
    }
    Overlay(dismiss = if (step == ReviewStep.Note) null else close) {
        when (step) {
            ReviewStep.Stars -> PixelDialog(if (mode == ReviewAsk.Mode.Ask) "Enjoying PointyClicky?" else "Rate PointyClicky",
                footer = { PixelButton("Not now", style = PixelButtonStyle.Secondary, fullWidth = true, action = close) }) {
                PixelVStack(Modifier.fillMaxWidth(), spacing = Space.screen) {
                    PixelText("How many stars would you give it?", color = theme.cream)
                    PixelHStack(spacing = Space.gap) {
                        for (n in 1..5) {
                            val spoken = if (n == 1) "1 star" else "$n stars"
                            val choose = { Sfx.play(Sfx.Pickup); stars = n; chosen = n }
                            Box(Modifier.clickable(onClick = choose).clearAndSetSemantics {
                                contentDescription = spoken; role = Role.Button; onClick { choose(); true }
                            }) { PixelImage(if (n <= stars) "mark-star-regular" else "mark-star-unlit") }
                        }
                    }
                }
            }
            ReviewStep.Note -> PixelDialog(if (mode == ReviewAsk.Mode.Tell) "Something wrong?" else "Tell us more", footer = {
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
                    if (failed) PixelText("Couldn't send it. Try again, or email ${AppLinks.SUPPORT_MAIL}.", face = PixelFace.Small, color = theme.red)
                    // Their stars are theirs to give: the store stays a tap away.
                    if (mode != ReviewAsk.Mode.Tell) PixelButton(PlatformWords.RATE_ON_STORE, icon = "external", style = PixelButtonStyle.Ghost) {
                        AppLinks.open(context, ReviewAsk.LISTING); close()
                    }
                }
            }
            ReviewStep.Sent -> PixelDialog("Thank you", footer = { PixelButton("Close", style = PixelButtonStyle.Primary, fullWidth = true, action = close) }) {
                PixelText(if (ReviewAsk.replyTo == null) "We read every one." else "We read every one. We'll reply by email.", color = theme.cream)
            }
        }
    }
}
