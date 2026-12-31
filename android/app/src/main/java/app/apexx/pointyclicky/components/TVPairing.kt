// Twin: TVPairing.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelSpacer
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.play.TVCast

/** Setup's TV card (docs/tv/POC.md), the one place a TV is connected (30 Dec 2026). Not
 *  connected: Connect, which opens PLAY ON TV (the code the TV shows). Connected: the TV's name and
 *  Disconnect, which forgets the pairing. A phone casts only to a TV connected here, and the pause
 *  menu's TV button is there only while one is. The card touches no network itself: Connect does, and a
 *  connected TV (TVCast.start). `pairing`: the sheet is open (its owner draws it over the whole screen). */
@Composable
fun TVPairingPanel(modifier: Modifier = Modifier, pair: () -> Unit) {
    val theme = LocalTheme.current
    PixelVStack(modifier.fillMaxWidth().pixelCard(), alignment = Alignment.Start, spacing = Space.header) {
        SectionHeader(TVWords.CARD)
        PixelText(TVWords.SETUP, color = theme.muted)
        if (TVCast.paired.isEmpty()) PixelButton(TVWords.CONNECT, icon = "tv", fullWidth = true) { TVCast.connectAsked(); pair() }
        for (tv in TVCast.paired) {
            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                PixelIcon("tv", color = if (TVCast.found.any { it.id == tv.id }) theme.amber else theme.dim)
                PixelText(tv.name, color = theme.cream)
                PixelSpacer()
                PixelButton(TVWords.DISCONNECT, style = PixelButtonStyle.Ghost) { TVCast.unpair(tv.id) }
            }
        }
    }
    LaunchedEffect(Unit) {
        TVCast.start()                                        // nothing unless a TV is connected
        if (DevArgs.has("-tv-pick")) { TVCast.connectAsked(); pair() }   // dev: Connect pressed
    }
}

/** PLAY ON TV over the whole screen, from the card's Connect; as it goes, the phone stops looking unless a TV is connected. */
@Composable
fun TVPairing(open: Boolean, close: () -> Unit) {
    if (!open) return
    DisposableEffect(Unit) { onDispose { TVCast.connectDone() } }
    TVPairSheet(close)
}
