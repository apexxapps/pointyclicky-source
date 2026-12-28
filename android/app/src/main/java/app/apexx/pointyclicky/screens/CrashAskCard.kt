// Twin: CrashAskCard.swift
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
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.Overlay
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelDialog
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.Toast
import app.apexx.pointyclicky.services.CrashCatch
import app.apexx.pointyclicky.services.ProblemReport
import app.apexx.pointyclicky.services.Sfx

/** The crash catch's ask (CrashCatch; 26 Dec 2026): the last run died loading a save, so Home
 *  asks once, plainly, whether to send that save to us. A fixed card (OverlayKind.Card) with no ✕: it
 *  waits for its answer. Send puts the save in the crash catch's outbox and tries it there and then; the
 *  card goes either way, and a toast says it went or that it will go as soon as it can. */
@Composable
fun CrashAskCard(marker: CrashCatch.Marker, game: Game, done: () -> Unit) {
    val theme = LocalTheme.current; val library = LocalLibrary.current
    var sending by remember { mutableStateOf(false) }
    fun send() {
        if (sending) return
        sending = true
        AppWork.launch("crash catch send") {
            val ok = CrashCatch.send(marker, library)
            Sfx.play(Sfx.Confirm)
            Toast.say(if (ok) CrashAskWords.SENT else CrashAskWords.QUEUED, good = true)
            done()
        }
    }
    fun finish() {
        CrashCatch.answered()
        done()
    }
    Overlay {
        PixelDialog(CrashAskWords.TITLE, footer = {
            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                PixelButton(CrashAskWords.NO, Modifier.weight(1f), style = PixelButtonStyle.Secondary, fullWidth = true) { Sfx.play(Sfx.Back); finish() }
                PixelButton(if (sending) ProblemReport.Words.SENDING else CrashAskWords.SEND, Modifier.weight(1f), style = PixelButtonStyle.Primary, fullWidth = true) { send() }
            }
        }) {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
                PixelText(CrashAskWords.ask(game.shortTitle), color = theme.cream)
                PixelText(CrashAskWords.WHAT, face = PixelFace.Small, color = theme.muted)
            }
        }
    }
    // dev: `-crash-ask-send` presses Send.
    LaunchedEffect(Unit) { if (DevArgs.has("-crash-ask-send")) send() }
}

/** The words (through the copy editor, 26 Dec 2026; iOS's CrashAskCard.Words). */
object CrashAskWords {
    const val TITLE = "Sorry about that"
    fun ask(game: String) = "$game stopped while loading your save. Send it to us so we can fix it?"
    const val WHAT = "We'll get that save with its picture and notes, and the app's log. We keep them for ${ProblemReport.KEPT_DAYS} days. Nothing else from your phone."
    const val SEND = "Send"
    const val NO = "No thanks"
    const val SENT = "Sent, thank you. We'll look into it."
    const val QUEUED = "No connection just now. We'll send it as soon as we can."
}
