// Twin: SquashedAudio.swift
package app.apexx.pointyclicky.services

import app.apexx.pointyclicky.models.Game
import java.io.File

/** A copy whose speech and music were compressed with the old ScummVM Tools (.BUN/.SOU), which
 *  today's ScummVM can't play: the game runs silent, with no word why (Jon's Curse of Monkey
 *  Island, 24 Dec 2026). The same test ScummVM makes (engines/scumm/scumm.cpp,
 *  `filesAreCompressed`), read from the files before play, so the player is told. */
object SquashedAudio {
    /** The Dig and The Curse of Monkey Island: a bundle the tools rewrote starts "LB23" (an
     *  original one "LB83"; BundleDirCache::matchFile). Full Throttle: its MONSTER.SOU replaced by
     *  a .so3, .sog or .sof (Sound::isSfxFileCompressed). */
    fun found(folder: File, gameID: String): Boolean {
        // The game's folder and the folders in it (a CD's RESOURCE, say).
        val top = folder.listFiles()?.toList() ?: return false
        val all = top + top.filter { it.isDirectory }.flatMap { it.listFiles()?.toList() ?: emptyList() }
        val files = all.filter { it.isFile }
        return when (gameID) {
            "comi", "dig" -> {
                val bundles = if (gameID == "comi") setOf("voxdisk1.bun", "voxdisk2.bun", "musdisk1.bun", "musdisk2.bun") else setOf("digvoice.bun", "digmusic.bun")
                files.any { f ->
                    f.name.lowercase() in bundles && runCatching {
                        f.inputStream().use { s -> ByteArray(4).let { b -> s.read(b) == 4 && String(b, Charsets.US_ASCII) == "LB23" } }
                    }.getOrDefault(false)
                }
            }
            "ft" -> files.any { it.name.lowercase() in setOf("monster.so3", "monster.sog", "monster.sof") }
            else -> false
        }
    }

    /** What the player is told as the game starts (copy editor, 24 Dec 2026). */
    fun words(game: Game): String =
        "An old tool squeezed the voices and music in this copy of ${game.shortTitle}. We can't play them, so it's silent. A copy from GOG or the CDs has sound."
}
