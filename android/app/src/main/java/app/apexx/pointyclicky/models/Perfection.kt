// Twin: Perfection.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.services.Addons
import app.apexx.pointyclicky.services.MT32

/** Where one installed copy stands against the best there is (13 Nov 2026): the one test
 *  for the gold star, read by the game's page and Library › Perfection alike. A checklist: the
 *  edition, the MT-32 sound for a game whose music was written for it, and each add-on; the star
 *  is every line ticked. */
data class VersionStanding(val edition: GameEdition?, val mt32: MT32.Status, val addons: List<AddonLine>) {
    data class AddonLine(val label: String, val present: Boolean)

    /** We can judge it: the game list knows the edition this copy is. */
    val checked: Boolean get() = edition != null
    val bestEdition: Boolean get() = edition?.best == true
    val mt32Counts: Boolean get() = mt32 != MT32.Status.None
    val mt32Best: Boolean get() = mt32 == MT32.Status.Best
    /** A known edition that isn't the best. */
    val editionShort: Boolean get() = edition?.let { !it.best } ?: false
    val mt32Short: Boolean get() = mt32Counts && !mt32Best
    val addonsShort: Boolean get() = addons.any { !it.present }
    /** The star: every line ticked. */
    val star: Boolean get() = bestEdition && !mt32Short && !addonsShort
}

/** The copy here against the best (VersionStanding). */
fun Library.standing(game: Game): VersionStanding {
    @Suppress("UNUSED_VARIABLE") val watch = Addons.written.intValue        // a fetched add-on ticks its line
    val missing = Addons.missing(game).map { it.file }.toSet()
    val addons = Addons.groups(game).map { g -> VersionStanding.AddonLine(g.label, g.files.all { it.file !in missing }) }
    return VersionStanding(edition(game), MT32.status(game, copy(game)), addons)
}

/** Perfection, the collection's star (13 Nov 2026): every installed game we can judge
 *  earns its own star, and when any installed game plays MT-32, Setup's pair is the gold standard. */
class Perfection(library: Library) {
    val best: List<Game>; val toDo: List<Game>; val notChecked: List<Game>
    val standings: Map<String, VersionStanding>
    val mt32Counts: Boolean
    val mt32Gold: Boolean

    init {
        val b = ArrayList<Game>(); val t = ArrayList<Game>(); val n = ArrayList<Game>(); val s = HashMap<String, VersionStanding>()
        // A game coming in isn't judged, either way, until it's in (14 Nov 2026).
        for (game in library.games) {
            if (Installs.isArriving(game, library)) continue
            val st = library.standing(game)
            s[game.id] = st
            if (!st.checked) n += game else if (st.star) b += game else t += game
        }
        best = b; toDo = t; notChecked = n; standings = s
        mt32Counts = s.values.any { it.mt32Counts }
        mt32Gold = MT32.goldStandard
    }

    val judged: Int get() = best.size + toDo.size
    val mt32Short: Boolean get() = mt32Counts && !mt32Gold
    /** Earned: something to judge, every judged game starred, the MT-32 gold where it counts. */
    val earned: Boolean get() = judged > 0 && toDo.isEmpty() && !mt32Short

    /** The tab's word: "Perfection 7/9", or "Perfection" (with the star once earned). */
    val tabLabel: String get() = if (judged == 0 || earned) "Perfection" else Format.score("Perfection", best.size, judged)

    /** "7 of 9 games are set up to perfection." */
    val scoreLine: String get() = "${best.size} of $judged ${if (judged == 1) "game" else "games"} ${if (best.size == 1) "is" else "are"} set up to perfection."

    val earnedLine: String
        get() = if (mt32Counts) "Every game is the best version there is, with the gold-standard MT-32 sound." else "Every game is the best version there is."

    companion object {
        /** The edition line when it isn't the best: what you have against the best
         *  ("You have the Floppy. The best is the Special Edition."). */
        fun gap(game: Game, edition: GameEdition, offer: app.apexx.pointyclicky.services.Upgrades.Offer?): String {
            val target = offer?.to ?: game.versions?.gogBest ?: game.versions?.editions?.firstOrNull { it.best }
                ?: return "You have the ${edition.name}."
            return "You have the ${edition.name}. The best is the ${plain(target.name)}."
        }

        /** An edition's name in a sentence: without its bracket. */
        fun plain(name: String): String = name.substringBefore(" (")
    }
}
