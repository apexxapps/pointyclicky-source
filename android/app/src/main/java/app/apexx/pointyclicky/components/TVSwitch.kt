// Twin: TVSwitch.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.app.Shot
import app.apexx.pointyclicky.cast.CastPair
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.Palette
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.lifted
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.play.TVCast
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay

/** The words of the TV's controls on the phone (through the copy editor, 29 and 30 Dec 2026; the phone's
 *  own and the TV's, "phone" and "TV" for every phone and TV, 31 Dec 2026; Disconnect is the studio's word). */
object TVWords {
    const val SWITCH_LABEL = "TV"
    const val TITLE = "Play on TV"
    const val HOW_TO = "Open PointyClicky on your TV, then type the code it shows."
    const val GO = "Let's play"
    const val PAIRING = "Pairing…"
    const val OPEN_ON_TV = "Open PointyClicky on your TV"
    const val NO_TV = "No TV with PointyClicky open on this network."
    fun wrongCode(tv: String) = "That isn't the code on $tv. Try again. After three wrong tries, it shows a new one."
    fun unreachable(tv: String) = "Couldn't reach $tv. Check PointyClicky is open on it."
    /** Setup's card: its title (the TV's steps say "Setup › TV › Connect") and what it's for. */
    const val CARD = "TV"
    const val SETUP = "Play on the big screen. The game shows on the TV, and this phone is its trackpad. Open PointyClicky on the TV and tap Connect. Enter the code the TV shows. You only do this once for each TV."
    const val CONNECT = "Connect"
    const val DISCONNECT = "Disconnect"
    /** Spoken: the button while casting, and the code boxes. */
    const val BACK_SPOKEN = "Play on phone"
    const val CODE_SPOKEN = "Pairing code"
    const val CODE_EMPTY = "empty"
}

/** The pause menu's TV button (30 Dec 2026): beside RESUME on its row, as tall as RESUME, its
 *  lamp, the TV icon and "TV" on one line, as wide as they need. The state, by its lamp: dim while the
 *  connected TV isn't in reach (`Away`), the house amber, blinking, while waiting for it after a tap
 *  (`Waiting`: the pause menu says to open PointyClicky on it), cream when it's open (`Ready`), and
 *  casting lit, its lamp blinking. Lit two ways (`-tv-button lamp|accent`, accent the default): `accent`
 *  the whole slab the game's accent, as RESUME is; `lamp` the card's colour with its lamp in the accent. */
enum class TVLamp { Away, Waiting, Ready, Lit }

object TVButtonLook {
    /** Waiting for its TV: the house amber, whatever the game's accent (the lamp and the pause menu's caption). */
    val waiting = Palette.amber
    val accentLit: Boolean get() = DevArgs.value("-tv-button") != "lamp"
}

@Composable
fun TVButton(lamp: TVLamp, modifier: Modifier = Modifier, action: () -> Unit) {
    val theme = LocalTheme.current
    val accent = lamp == TVLamp.Lit && TVButtonLook.accentLit
    val ink = if (accent) theme.ink else theme.cream
    val lampColour = when (lamp) {
        TVLamp.Away -> theme.dim
        TVLamp.Waiting -> TVButtonLook.waiting
        TVLamp.Ready -> theme.cream
        TVLamp.Lit -> if (TVButtonLook.accentLit) theme.ink else theme.amber
    }
    PixelKey(
        modifier.fillMaxHeight().clearAndSetSemantics { contentDescription = if (lamp == TVLamp.Lit) TVWords.BACK_SPOKEN else TVWords.TITLE; role = Role.Button },
        fill = if (accent) theme.amber else theme.raised, light = if (accent) theme.amber.lifted(0.5f) else theme.edgeLight,
        dark = if (accent) theme.amberDark else null, shadow = theme.edgeDark, fillsHeight = true,
        onClick = { Sfx.play(Sfx.Tap); action() },
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = ui(ButtonPad.H)), Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically) {
            Blinking(lamp == TVLamp.Waiting || lamp == TVLamp.Lit) { Box(Modifier.pixels(Space.tight, 2 * Space.gap).background(lampColour)) }
            PixelIcon("tv", color = ink)
            PixelText(TVWords.SWITCH_LABEL, face = PixelFace.Ui, color = ink, maxLines = 1, softWrap = false)
        }
    }
}


/** PLAY ON TV (wireframe E), from Setup's Connect: how to, four boxes, Let's play once all four are in,
 *  Cancel. Pairs with the first PointyClicky TV on the network not yet paired; once paired (both sides
 *  agreed, TVCast.pair), with a soft chime, then `done`. Outside a game, so the system's keyboard types
 *  into the boxes. */
@Composable
fun TVPairSheet(done: () -> Unit) {
    val theme = LocalTheme.current
    var code by remember { mutableStateOf(DevArgs.value("-tv-typed")?.let(CastPair::cleaned) ?: "") }   // dev: as if typed or pasted
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // The first TV found not yet paired (dev: `-tv-pick <name>`, that one).
    val target = DevArgs.value("-tv-pick")?.let { name -> TVCast.found.firstOrNull { it.name == name } }
        ?: TVCast.found.firstOrNull { f -> TVCast.paired.none { it.id == f.id } }
    fun go() {
        val tv = target ?: return
        if (code.length != CastPair.LENGTH || busy) return
        busy = true
        AppWork.launch("tv: pair") {
            val result = TVCast.pair(tv, code)
            busy = false
            when (result) {
                TVCast.PairResult.PAIRED -> { Sfx.play(Sfx.Chime); done() }
                TVCast.PairResult.WRONG_CODE -> { status = TVWords.wrongCode(tv.name); code = "" }
                TVCast.PairResult.FAILED -> status = TVWords.unreachable(tv.name)
            }
        }
    }
    Overlay {
        PixelDialog(TVWords.TITLE, close = done, footer = {
            PixelVStack(Modifier.fillMaxWidth(), spacing = Space.row) {
                PixelButton(if (busy) TVWords.PAIRING else TVWords.GO, trailing = "chevron-right", style = PixelButtonStyle.Primary, fullWidth = true, big = true,
                    enabled = code.length == CastPair.LENGTH && target != null && !busy) { go() }
                PixelButton("Cancel", style = PixelButtonStyle.Ghost) { done() }
            }
        }) {
            PixelVStack(Modifier.fillMaxWidth(), spacing = Space.panel) {
                PixelText(TVWords.HOW_TO, face = PixelFace.Ui, color = theme.muted, align = TextAlign.Center)
                if (target == null) PixelText(TVWords.NO_TV, face = PixelFace.Small, color = theme.dim, align = TextAlign.Center)
                else CodeBoxes(code, { code = it }) { go() }
                status?.let { PixelText(it, face = PixelFace.Small, color = theme.red, align = TextAlign.Center) }
            }
        }
    }
}
