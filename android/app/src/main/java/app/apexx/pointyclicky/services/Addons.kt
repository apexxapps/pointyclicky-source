// Twin: Addons.swift
package app.apexx.pointyclicky.services

import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.str
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Official, free extras a game is better with, fetched by the app so every copy gets them however
 *  it came in (11 Nov 2026: Blade Runner is the original game with ScummVM's subtitles).
 *  Fetched after an import and at launch for games already installed; a failed fetch is tried
 *  again next launch. A file is only written once its download matches the list's hash. */
object Addons {
    data class Addon(val file: String, val url: String, val sha256: String, val member: String?, val label: String?) {
        companion object {
            fun decode(o: JSONObject) = Addon(o.getString("file"), o.getString("url"), o.getString("sha256"), o.str("member"), o.str("label"))
        }
    }

    /** One add-on as the player sees it: every file from one download, with its short name. */
    data class Group(val label: String, val files: List<Addon>)

    /** The game's add-ons by download, each with its short name (the entry's `label`; the
     *  file's name only if a list somehow lacks one). */
    fun groups(game: Game): List<Group> =
        game.addons.groupBy { it.url }.map { (_, files) -> Group(files.firstNotNullOfOrNull { it.label } ?: files.firstOrNull()?.file ?: "", files) }

    /** Bumped when a fetch writes a file, so the checklists that read the folder look again. */
    val written = mutableIntStateOf(0)

    /** Whichever of the game's add-ons its folder is missing. */
    fun missing(game: Game): List<Addon> {
        val names = (Paths.game(game).list() ?: emptyArray()).map { it.lowercase() }.toSet()
        return game.addons.filter { it.file.lowercase() !in names }
    }

    /** Fetches the missing add-ons of an installed game. Quiet: no toasts. */
    suspend fun fetch(game: Game) {
        try {
            val downloads = HashMap<String, ByteArray>()    // several files from one zip: fetched once
            for (addon in missing(game)) {
                if (downloads[addon.url] == null) {
                    val r = Http.absolute(addon.url, timeoutSeconds = 60)
                    if (r?.status == 200 && sha256(r.body) == addon.sha256.lowercase()) downloads[addon.url] = r.body
                }
                val body = downloads[addon.url]?.let { unpack(it, addon) }
                if (body == null) { Log.i("addons", "${addon.file} for ${game.id} not fetched; next launch"); continue }
                if (!Paths.game(game).exists()) return
                Paths.writeAtomically(File(Paths.game(game), addon.file), body)
                Log.i("addons", "${addon.file} added to ${game.id}")
            }
        } finally { written.intValue += 1 }
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun unpack(data: ByteArray, addon: Addon): ByteArray? {
        val member = addon.member ?: return data
        ZipInputStream(ByteArrayInputStream(data)).use { z ->
            while (true) {
                val e = z.nextEntry ?: return null
                if (e.name.lowercase() == member.lowercase()) return z.readBytes()
            }
        }
    }
}
