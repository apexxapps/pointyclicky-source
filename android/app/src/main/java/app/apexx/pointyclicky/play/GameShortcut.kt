// Twin: GameShortcut.swift
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.app.AppWork
import kotlinx.coroutines.delay

/** A game's own key shortcut that matters to play, with no key of ours to reach it
 *  (Typing into a game: nothing is a dead end; docs/DESIGN.md). It sits in the Actions
 *  tray for its game alone, and a tap presses it as the original's keyboard did.
 *  Jon, 19 Dec 2026: Leisure Suit Larry's Ctrl+Alt+X skips its age quiz, and our Type box
 *  has no Ctrl or Alt.
 *
 *  `code`, `ascii`, `modifiers`: ScummVM's Common::KeyCode, the character it types, and the
 *  modifiers held: Common::KBD_* (common/keyboard.h). */
data class GameShortcut(val label: String, val icon: String, val code: Int, val ascii: Int, val modifiers: Int) {
    companion object {
        /** Common::KBD_CTRL, KBD_ALT, KBD_SHIFT (19 Dec 2026: these were 1 Shift, 4 Alt, which ScummVM reads as Ctrl and Shift). */
        const val CTRL = 1
        const val ALT = 2
        const val SHIFT = 4

        /** By the game list's id. */
        val all: Map<String, List<GameShortcut>> = mapOf(
            // The age quiz's way past is Ctrl+Alt+X: the quiz (script 720, its handleEvent) takes
            // Alt+X's IBM scancode (0x2D00: ScummVM's sci/event.cpp, altify) only with Ctrl held
            // too. 1.8.0's Alt+Shift+X never had Ctrl (Jon, 21 Dec 2026). (Alt+Shift+X is the
            // 1987 AGI original's; that version isn't on our list.)
            "lsl1sci" to listOf(GameShortcut("Skip quiz", "keys", 120, 120, CTRL or ALT)),
        )

        fun of(gameID: String): List<GameShortcut> = all[gameID] ?: emptyList()
    }
}

/** Presses a shortcut: down with its modifiers, then up a beat later, as a hand would. */
fun GameEngine.press(s: GameShortcut) {
    key(s.code, s.ascii, true, s.modifiers)
    AppWork.launch("a game's shortcut") {
        delay(80)
        key(s.code, s.ascii, false, s.modifiers)
    }
}
