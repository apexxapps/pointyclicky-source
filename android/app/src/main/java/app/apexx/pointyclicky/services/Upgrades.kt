// Twin: Upgrades.swift (and its OldSaves)
package app.apexx.pointyclicky.services

import android.util.Log
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.Edition
import app.apexx.pointyclicky.components.LanguageWords
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.GameEdition
import app.apexx.pointyclicky.models.GameVersions
import app.apexx.pointyclicky.models.InstallOrigin
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** A better copy than the one on this phone, by a route the player has (11 Nov 2026):
 *  the private collection's newer master, or GOG's best edition for a connected account that
 *  owns it. A quiet notice on the game's page, and once on Home. Saves are never lost to it:
 *  copied aside first, or moved aside when the game list hasn't proved they load in the new one. */
object Upgrades {
    data class Offer(val route: Route, val from: GameEdition?, val to: GameEdition, val master: String?, val savesCarry: Boolean,
                     /** The copy here lacks a file it needs (Library.missingParts): the offer mends it. */
                     val mends: String? = null) {
        enum class Route { PrivateCollection, Gog }
        /** The same edition, re-made (a new master in the private collection). */
        val sameEdition: Boolean get() = from?.id == to.id
    }

    /** The upgrade on offer for a game on this phone, if any. */
    fun offer(game: Game, library: Library): Offer? {
        if (!library.isOnDevice(game)) return null
        val versions = game.versions ?: return null
        val here = library.edition(game)
        // A copy missing a file it needs, by the route that can bring it whole: GOG's own copy
        // if the player owns it there, else the private collection's (Jon, 19 Dec 2026: The
        // Curse of Monkey Island had come in without its voices before 1.7.0 checked for them).
        val part = library.missingParts[game.id]
        if (part != null) {
            /** Saves carry to the same edition, or by a path the game list records; with no edition known here, they're kept. */
            fun carries(to: GameEdition) = here?.let { it.id == to.id || it.savesCarry(to) } ?: true
            val gogTo = versions.gogBest ?: here
            if (GOGAccount.canInstall(game) && gogTo != null) return Offer(Offer.Route.Gog, here, gogTo, null, carries(gogTo), mends = part)
            val master = Extras.master(game)
            val to = master?.let { versions.edition(it.edition) }
            if (master != null && to != null) return Offer(Offer.Route.PrivateCollection, here, to, master.version, carries(to), mends = part)
        }
        // Any better copy on offer brings the whole game too, so it says what it mends.
        return betterCopy(game, here, versions, library)?.copy(mends = part)
    }

    /** A better copy than the one here, by the player's routes (the private collection, GOG). */
    private fun betterCopy(game: Game, here: GameEdition?, versions: GameVersions, library: Library): Offer? {
        // The private collection, only to those who have it.
        val master = Extras.master(game)
        val to = master?.let { versions.edition(it.edition) }
        if (master != null && to != null) {
            val origin = library.origin(game)
            val fromCollection = origin?.route == InstallOrigin.Route.PrivateCollection
            if (!(fromCollection && origin.master == master.version) && here != null) {
                if (to.best && !here.best) return Offer(Offer.Route.PrivateCollection, here, to, master.version, here.savesCarry(to))
                // The same edition, but the collection's master has been replaced since this one came down.
                val had = origin?.master
                if (fromCollection && had != null && had != master.version && here.id == to.id)
                    return Offer(Offer.Route.PrivateCollection, here, to, master.version, true)
            }
        }
        // GOG, only to those connected who own it, and only for GOG's best. Never over a copy that
        // came from GOG in another language: that copy was the player's choice (GOG's German Fate
        // of Atlantis has no voices; its English one does), and the language button under Your
        // version is the way to the others.
        val gogBest = versions.gogBest
        val chosenCopy = library.origin(game)?.route == InstallOrigin.Route.Gog && library.language(game) != GameLanguage.english
        if (GOGAccount.canInstall(game) && gogBest != null && here != null && !here.best && !chosenCopy)
            return Offer(Offer.Route.Gog, here, gogBest, null, here.savesCarry(gogBest))
        return null
    }

    /** What the notice says: what's better, and what happens to the saves. */
    fun message(offer: Offer, game: Game, library: Library): String {
        offer.mends?.let { part ->
            val from = if (offer.route == Offer.Route.Gog) "You own it on GOG, so we can download a complete copy again." else "The private collection has a complete copy."
            return listOfNotNull(missingWords(game, part), from, savesLine(offer, game, library)).joinToString(" ")
        }
        val what = when (offer.route) {
            Offer.Route.PrivateCollection -> if (offer.sameEdition) "The private collection has a newer copy of ${game.shortTitle}."
                else "The private collection's copy of ${game.shortTitle} is now the ${offer.to.name}."
            Offer.Route.Gog -> "You own the ${offer.to.name} on GOG."
        }
        return listOfNotNull(what, savesLine(offer, game, library)).joinToString(" ")
    }

    /** A copy missing a file it needs, said one way wherever it's said (the mending offer, the page's own notice). */
    fun missingWords(game: Game, part: String) =
        "Your copy of ${game.shortTitle} is missing $part, a file the game needs. Without it, parts of the game won't play."
    /** The missing file's notice title, the offer's and the page's alike. */
    fun missingTitle(game: Game) = "Part of ${game.shortTitle} is missing"
    /** With no route of ours to bring the copy whole: the player's own files again (the page's picker). */
    fun addAgainWords(game: Game, part: String) =
        missingWords(game, part) + " Add the game again from its download or discs. Your saves stay."

    /** What happens to the saves, if there are any: the one wording wherever an upgrade is offered. */
    fun savesLine(offer: Offer, game: Game, library: Library): String? {
        if (!hasSaves(game, library)) return null
        return if (offer.savesCarry) "Your saves carry over."
        else "Your saves are from the old version. Finish this play-through first, or start fresh. Your old saves are kept either way."
    }

    private fun hasSaves(game: Game, library: Library) = library.saves(game).isNotEmpty() || SaveFiles.files(game).isNotEmpty()

    /** The upgrade, through the download the route always uses. Only once the new copy is in
     *  place are the saves dealt with; a download that fails leaves everything as it was. */
    suspend fun start(offer: Offer, game: Game, library: Library) {
        if (Installs.stage[game.id] != null) return
        val started = Instant.now()
        when (offer.route) {
            Offer.Route.PrivateCollection -> Installer.downloadPrivate(game, library)
            Offer.Route.Gog -> GOGAccount.install(game, library)
        }
        val placed = library.placedAt(game) ?: return
        if (placed.isBefore(started)) return
        val label = offer.from?.name ?: "older copy"
        if (offer.savesCarry) {
            OldSaves.keep(game, label, move = false)
            // A new fingerprint, so the page doesn't warn about saves this copy is known to read.
            File(Paths.saves(game), Edition.FILE).delete()
            if (SaveFiles.files(game).isNotEmpty()) Edition.stamp(game)
        } else if (hasSaves(game, library)) {
            OldSaves.keep(game, label, move = true)
            library.refreshSaves()
            Toast.say("${game.shortTitle} is now the ${offer.to.name}. Your $label saves are kept aside.")
        }
    }

    /** Another language's copy from GOG in place of the one here (the page's Language button,
     *  after its question). The saves get an upgrade's care: a save made with one copy may stop
     *  the other dead (Fate of Atlantis's English CD saves do, in GOG's German copy: ScummVM gives
     *  up on them), so once the new copy is in place they are moved aside, whole, for "Bring back
     *  your … saves". A download that fails, or that brought the same language after all, leaves
     *  everything as it was. */
    suspend fun otherLanguage(game: Game, library: Library) {
        if (Installs.stage[game.id] != null) return
        val started = Instant.now(); val from = library.language(game)
        GOGAccount.install(game, library)
        val placed = library.placedAt(game) ?: return
        if (placed.isBefore(started) || library.language(game) == from || !hasSaves(game, library)) return
        OldSaves.keep(game, from.name, move = true)
        library.refreshSaves()
        Toast.say(LanguageWords.savesAside(game, from, library.language(game)))
    }

    // MARK: Home: once

    private const val SHOWN_KEY = "upgradeShown"
    private fun key(game: Game, offer: Offer) = "${game.id}:${offer.to.id}:${offer.master ?: ""}" + (offer.mends?.let { ":mends:$it" } ?: "")
    private fun shown(): MutableSet<String> = runCatching { JSONArray(Prefs.string(SHOWN_KEY) ?: "[]").let { a -> (0 until a.length()).map(a::getString).toMutableSet() } }.getOrDefault(HashSet())

    /** The first upgrade on offer that Home hasn't shown yet. */
    fun forHome(library: Library): Pair<Game, Offer>? {
        // Dev (`-home-upgrades`): from the first look, before the launch options have run.
        val shown = if (app.apexx.pointyclicky.BuildConfig.DEBUG && DevArgs.has("-home-upgrades")) HashSet() else shown()
        for (game in library.games) {
            val offer = offer(game, library) ?: continue
            if (key(game, offer) in shown) continue
            return game to offer
        }
        return null
    }

    /** Dev (`-home-upgrades`): Home may say each one again. */
    fun forgetShownOnHome() = Prefs.remove(SHOWN_KEY)

    /** Home has shown it: never again there. */
    fun shownOnHome(game: Game, library: Library) {
        val offer = offer(game, library) ?: return
        val s = shown(); s += key(game, offer)
        Prefs.set(SHOWN_KEY, JSONArray(s.toList()).toString())
    }
}

/** Saves put aside by an upgrade: files/Upgrades/<game>/<time>/, each with the game's Saves/ and
 *  Journal/ as they were and a note of the edition that made them. Never deleted by the app. */
object OldSaves {
    data class Note(val edition: String, val date: Instant, val moved: Boolean) {
        // As Swift's JSONEncoder writes a Date: seconds since 1 Jan 2001.
        fun encode(): String = JSONObject().put("edition", edition).put("date", date.toEpochMilli() / 1000.0 - 978_307_200).put("moved", moved).toString()
        companion object {
            fun decode(s: String) = runCatching { JSONObject(s).let {
                Note(it.getString("edition"), Instant.ofEpochMilli(((it.getDouble("date") + 978_307_200) * 1000).toLong()), it.getBoolean("moved")) } }.getOrNull()
        }
    }

    fun folder(game: Game) = File(File(Paths.appSupport, "Upgrades"), game.id)

    /** Copies (or, with `move`, moves) the game's saves and journals aside. */
    fun keep(game: Game, edition: String, move: Boolean): File? {
        val dest = File(folder(game), (System.currentTimeMillis() / 1000).toString())
        if (!dest.mkdirs() && !dest.isDirectory) return null
        for ((from, name) in listOf(Paths.saves(game) to Paths.SAVES_FOLDER, Paths.journal(game) to Paths.JOURNAL_FOLDER)) {
            if (!from.exists()) continue
            val to = File(dest, name)
            if (move) { if (!from.renameTo(to)) { from.copyRecursively(to); from.deleteRecursively() } } else from.copyRecursively(to)
        }
        File(dest, "note.json").writeText(Note(edition, Instant.now(), move).encode())
        Log.i("upgrade", "${game.id} saves ${if (move) "moved" else "copied"} aside")
        return dest
    }

    /** The newest set an upgrade moved aside (the one "Bring back" restores). */
    fun newestMoved(game: Game): Pair<File, Note>? = (folder(game).listFiles() ?: emptyArray())
        .mapNotNull { d -> runCatching { File(d, "note.json").readText() }.getOrNull()?.let(Note::decode)?.takeIf { it.moved }?.let { d to it } }
        .maxByOrNull { it.second.date }

    /** Puts the newest moved-aside saves back; whatever saves are there now go aside in their place. */
    fun bringBack(game: Game, current: String) {
        val (dir, note) = newestMoved(game) ?: return
        if (Paths.saves(game).exists() || Paths.journal(game).exists()) keep(game, current, move = true)
        Paths.root(game).mkdirs()
        for (name in listOf(Paths.SAVES_FOLDER, Paths.JOURNAL_FOLDER)) {
            val from = File(dir, name)
            if (from.exists()) from.renameTo(File(Paths.root(game), name))
        }
        // Brought back: a copy stays as it was (never moved again).
        File(dir, "note.json").writeText(note.copy(moved = false).encode())
    }
}
