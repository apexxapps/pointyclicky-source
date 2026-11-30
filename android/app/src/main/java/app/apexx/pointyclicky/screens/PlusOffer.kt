// Twin: PlusOffer.swift
package app.apexx.pointyclicky.screens

import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.PlatformWords
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.services.AppLinks
import app.apexx.pointyclicky.hints.FreeWeek
import app.apexx.pointyclicky.services.Plus
import kotlinx.coroutines.launch

/** PointyClicky+ for someone who hasn't subscribed: what it is, the price and renewal terms beside
 *  the button, Restore, Terms and Privacy. Setup and the hint sheet both show this one view. If
 *  the store doesn't answer, it says so with a retry: the subscription never vanishes. Android has
 *  no saves between devices (DECISIONS.md, Q2), so the pitch never names them, as iOS's doesn't
 *  where iCloud is off. */
@Composable
fun PlusOffer(previewPrice: String? = null, unlocked: () -> Unit = {}, pitch: String? = null, buy: String = "Subscribe") {
    val theme = LocalTheme.current; val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = Plus
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        val price = p.price ?: previewPrice
        if (price != null) {
            PixelText(pitch ?: "Unlimited NudgeAI: hints in the game's own tone, written live for exactly where you are in the game and what you're carrying, and Just Tell Me when you'd rather just know. Without it, ${freeWeek()}.",
                color = theme.cream)
            PixelButton("$buy · $price a month", icon = "bulb", style = PixelButtonStyle.Primary, fullWidth = true) {
                AppWork.launch("PointyClicky+ purchase") { if (p.buy()) unlocked() }
            }
            PixelText(PlatformWords.STORE_TERMS, face = PixelFace.Small, color = theme.muted)
        } else {
            PixelText(PlatformWords.PLUS_NOT_LOADED, color = theme.muted)
            PixelButton("Try again", icon = "clock", style = PixelButtonStyle.Secondary, fullWidth = true) { AppWork.launch("PointyClicky+ refresh") { p.refresh() } }
        }
        PixelHStack(spacing = Space.gap) {
            PixelButton("Restore purchases", style = PixelButtonStyle.Ghost) { AppWork.launch("PointyClicky+ restore") { p.restore(); if (p.active) unlocked() } }
            PixelButton("Terms", style = PixelButtonStyle.Ghost) { AppLinks.open(context, AppLinks.page("terms")) }
            PixelButton("Privacy", style = PixelButtonStyle.Ghost) { AppLinks.open(context, AppLinks.page("privacy")) }
        }
    }
}

/** "three puzzles a week are free": the server's count (FreeWeek), spelled as the hint sheet spells it. */
private fun freeWeek(): String {
    val n = FreeWeek.of
    return if (n == 1) "one puzzle a week is free" else "${spelled(n)} puzzles a week are free"
}

/** Twin: HintSheet.spelled: a count in words, as NumberFormatter's spell-out says it (English). */
fun spelled(n: Int): String = SPELLED.getOrNull(n) ?: "$n"
private val SPELLED = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
    "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty")
