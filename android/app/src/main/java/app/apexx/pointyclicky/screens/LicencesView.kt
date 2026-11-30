// Twin: LicencesView.swift
package app.apexx.pointyclicky.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.apexx.pointyclicky.components.ScreenTitle
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelRule
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.services.Assets

/** What PointyClicky is built from and the licences it comes under, word for word (the iOS app's
 *  Resources/Licences.txt, the same file). The GPL asks for this in the app itself. */
@Composable
fun LicencesView() {
    val theme = LocalTheme.current
    LazyColumn(Modifier.fillMaxWidth().pad(Edges.Horizontal, Space.screen).pad(Edges.Top, Space.header)) {
        item { Box(Modifier.pad(Edges.Bottom, Space.screen)) { ScreenTitle("Licences") } }
        itemsIndexed(LicencePieces.all) { _, piece ->
            when (piece) {
                LicencePieces.Piece.Rule -> PixelRule(theme.edgeLight, Modifier.pad(Edges.Vertical, Space.panel))
                is LicencePieces.Piece.Heading -> PixelText(piece.name.uppercase(), Modifier.pad(Edges.Bottom, Space.tight), face = PixelFace.Small, color = theme.amber)
                is LicencePieces.Piece.Para -> PixelText(piece.text, Modifier.pad(Edges.Bottom, Space.row), face = PixelFace.Small, color = theme.cream)
            }
        }
    }
}

/** The file as the screen draws it (15 Nov 2026): blocks part at a blank line, a block of
 *  dashes is a rule, and a one-line block straight after a rule is the component's name, a
 *  heading. Read once. */
object LicencePieces {
    sealed class Piece { data object Rule : Piece(); data class Heading(val name: String) : Piece(); data class Para(val text: String) : Piece() }

    val all: List<Piece> by lazy { parse(withAndroid(Assets.text("Licences.txt") ?: "")) }

    /** The iOS file, plus what only the Android app is built from (Oboe, ScummVM's sound on
     *  Android; Apache 2.0): its entry among the libraries, before libogg, and the Apache
     *  licence's text at the end. iOS's file is never changed for it. */
    private fun withAndroid(ios: String): String {
        val rule = "-".repeat(78)
        val oboe = Assets.text("licences/oboe.txt")?.trim() ?: return ios
        val apache = Assets.text("licences/apache-2.0.txt")?.trim() ?: return ios
        val at = ios.indexOf("\n\nlibogg\n")
        val inserted = if (at < 0) ios else ios.substring(0, at) + "\n\n$oboe\n\n$rule" + ios.substring(at)
        return "$inserted\n\n$rule\n\nApache License 2.0\n\n$apache\n"
    }

    fun parse(text: String): List<Piece> {
        val out = ArrayList<Piece>()
        var afterRule = true          // the first block opens with a name too (PointyClicky)
        for (block in text.split("\n\n").map { it.trim('\n') }.filter { it.isNotEmpty() }) {
            if (block.all { it == '-' || it == '=' }) { out += Piece.Rule; afterRule = true; continue }
            out += if (afterRule && '\n' !in block) Piece.Heading(block) else Piece.Para(block)
            afterRule = false
        }
        return out
    }
}
