// Twin: SaveFiles.swift
package app.apexx.pointyclicky.models

import android.util.Log
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Trim
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The rules for a game's saves and journals, in one place: which slot is which, what each is
 *  called, how engines name their files, and where each save's journal lives.
 *
 *  Three kinds of save (decided 8 Nov 2026): autosaves (behind the scenes, rotating
 *  through five; only Continue uses them), quicksaves (one tap in play, rotating through five;
 *  Quickload takes the newest), kept moments ("Save this moment"; never overwritten).
 *
 *  Slots, the same in every game: 1…5 autosaves, 6…10 quicksaves, 11… kept moments (up to the
 *  engine's own last slot, at most 99), 0 never written.
 *
 *  What a save IS comes from its name, not its slot, so saves from before this layout keep their
 *  meaning wherever they sit. The layout heals itself as you play (Library.nextSlot / tidy).
 *      <game folder>/Saves/monkey2.s06     a save (each engine names its own files)
 *      <game folder>/Saves/monkey2-6.png   the picture the app took as it saved
 *      <game folder>/Journal/live.json     this session's journal
 *      <game folder>/Journal/j06.json      each save's journal, copied when it was made */
object SaveFiles {
    enum class Kind { Quick, Kept, Auto }

    val autoSlots = 1..5
    val quickSlots = 6..10
    /** The first kept-moment slot. */
    const val KEPT_FROM = 11

    /** Kept moments: from 11 up to the engine's last slot (learned the first time the game runs;
     *  99 until then, and never above 99). Moves to a new phone: no (it's relearned; DECISIONS.md). */
    fun keptSlots(gameID: String): IntRange {
        val max = Prefs.int("saveSlots.$gameID") ?: 99
        return KEPT_FROM..maxOf(KEPT_FROM, minOf(max, 99))
    }
    /** Where the engine's slots end, noted once it is up (Library.remember). */
    fun remember(maxSlot: Int, gameID: String) = Prefs.set("saveSlots.$gameID", maxSlot)

    const val QUICK_NAME = "Quicksave"
    const val AUTO_NAME = "Autosave"
    const val KEPT_NAME = "Kept moment"

    /** What a save is, from its name. Unnamed, from where it sits. A save in a kept slot (11…98)
     *  is a kept moment whatever its name. 99 is left out: the old quicksave sat there. */
    fun kind(slot: Int, name: String): Kind {
        if (slot in KEPT_FROM until 99) return Kind.Kept
        if (name.startsWith(AUTO_NAME)) return Kind.Auto
        if (name.startsWith(QUICK_NAME)) return Kind.Quick
        if (name.isNotEmpty()) return Kind.Kept
        if (slot == 0 || slot in autoSlots) return Kind.Auto
        return if (slot in quickSlots) Kind.Quick else Kind.Kept
    }

    fun slots(kind: Kind, gameID: String): IntRange = when (kind) { Kind.Auto -> autoSlots; Kind.Quick -> quickSlots; Kind.Kept -> keptSlots(gameID) }

    fun label(kind: Kind): String = when (kind) { Kind.Quick -> QUICK_NAME; Kind.Kept -> KEPT_NAME; Kind.Auto -> AUTO_NAME }
    /** How each kind is drawn in a list: its icon, and the short tag under a picture (Rewind). */
    fun icon(kind: Kind): String = if (kind == Kind.Kept) "star" else "disk"
    fun tag(kind: Kind): String = when (kind) { Kind.Quick -> "QUICK"; Kind.Kept -> "KEPT"; Kind.Auto -> "AUTO" }

    /** The lowest kept-moment slot not in `used`. */
    fun freeSlot(used: Set<Int>, gameID: String): Int? = keptSlots(gameID).firstOrNull { it !in used }

    /** Every save file of a game by slot. Engines name them differently: LucasArts and Queen
     *  `<game>.s05`; most others `<game>.005`; Steel Sky `SKY-VM.005`; DreamWeb `DREAMWEB.D05`;
     *  Bud Tucker "tucker.6"; Myst "myst-006.mys"; The Longest Journey "tlj-006.tlj"; Grim "grim06.gsv". */
    fun files(game: Game): Map<Int, File> = files(game.id, Paths.saves(game))
    /** The same in any Saves folder (a folder two games were filed in: Paths.separate). */
    fun files(gameID: String, saves: File): Map<Int, File> {
        val files = saves.listFiles() ?: return emptyMap()
        val id = Regex.escape(gameID.lowercase())
        val regexes = listOf("^$id\\.s(\\d{2})$", "^$id\\.(\\d{1,3})$", "^sky-vm\\.(\\d{3})$", "^dreamweb\\.d(\\d{2})$", "^myst-(\\d{3})\\.mys$",
            "^$id-(\\d{3})\\.tlj$", "^$id(\\d{2})\\.gsv$").map(::Regex)
        val out = HashMap<Int, File>()
        for (file in files) {
            val name = file.name.lowercase()
            for (re in regexes) {
                val slot = re.find(name)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                out[slot] = file; break
            }
        }
        // Steel Sky and DreamWeb name saves without the game id: only theirs count.
        return out.filterValues { f ->
            val n = f.name.lowercase()
            !(gameID != "sky" && n.startsWith("sky-vm.")) && !(gameID != "dreamweb" && n.startsWith("dreamweb.d")) &&
                !(!gameID.startsWith("myst") && n.startsWith("myst-"))
        }
    }

    // MARK: By file name

    private val digits = Regex("[0-9]{1,3}(?=(\\.mys|\\.tlj|\\.gsv)?$)")

    /** The slot a save file holds, from its trailing digits. */
    fun slot(ofSavePath: String): Int? {
        if (!ofSavePath.startsWith("Saves/")) return null
        return digits.find(ofSavePath.substringAfterLast('/'))?.value?.toIntOrNull()
    }

    /** The same save file's name for another slot, keeping the engine's digit count. */
    fun renamed(path: String, slot: Int): String {
        val name = path.substringAfterLast('/')
        val m = digits.find(name) ?: return path
        return "Saves/" + name.replaceRange(m.range, "%0${m.value.length}d".format(slot))
    }

    // MARK: Journals

    const val LIVE_JOURNAL = "live.json"
    /** A save's journal, relative to the game's folder. */
    fun journal(slot: Int): String = "Journal/j%02d.json".format(slot)
    /** Is this a save's journal (one that travels), not the live one? */
    fun isSaveJournal(name: String): Boolean = name.startsWith("j") && name.endsWith(".json") && name != LIVE_JOURNAL

    // MARK: Pictures

    fun pictureName(slot: Int, gameID: String): String = "$gameID-$slot.png"
    fun picture(slot: Int, gameID: String): String = Paths.SAVES_FOLDER + "/" + pictureName(slot, gameID)
    fun picture(slot: Int, game: Game): File = File(Paths.saves(game), pictureName(slot, game.id))

    // MARK: A save is three files

    /** A save's three files, relative to the game's folder: the save itself, its journal and its picture. */
    fun bundle(savePath: String, slot: Int, gameID: String): List<String> = listOf(savePath, journal(slot), picture(slot, gameID))

    /** Moves (or copies) a save with its journal and picture from one slot to another, inside one
     *  game's folder. The save must make it or nothing changes; the journal and picture follow
     *  where there is one, and a stale one already at the new slot is cleared. */
    fun carry(slot: Int, dest: Int, savePath: String, root: File, gameID: String, copy: Boolean): Boolean {
        val from = bundle(savePath, slot, gameID)
        val to = bundle(renamed(savePath, dest), dest, gameID)
        for ((i, pair) in from.zip(to).withIndex()) {
            val src = File(root, pair.first); val dst = File(root, pair.second)
            if (i > 0) dst.delete()
            if (!src.exists()) { if (i == 0) return false; continue }
            dst.parentFile?.mkdirs()
            val ok = runCatching {
                if (copy) Files.copy(src.toPath(), dst.toPath()) else Files.move(src.toPath(), dst.toPath())
                true
            }.getOrDefault(false)
            if (i == 0 && !ok) return false
        }
        return true
    }

    /** The same for a game in the library: false if the slot has no save. */
    fun carry(slot: Int, dest: Int, game: Game, copy: Boolean): Boolean {
        val file = files(game)[slot] ?: return false
        return carry(slot, dest, Paths.SAVES_FOLDER + "/" + file.name, Paths.root(game), game.id, copy)
    }

    /** A save's three files, gone. */
    fun remove(slot: Int, game: Game) {
        files(game)[slot]?.delete()
        for (path in bundle("", slot, game.id).drop(1)) File(Paths.root(game), path).delete()
    }
}

/** Which copy of a game the saves were made with: the names and sizes of its identifying files,
 *  kept as Saves/edition.txt beside the saves. A different edition (another language, floppy
 *  instead of CD) may not read them, so the game page warns instead of letting a load fail
 *  mysteriously. A pack Trim cuts (`Trim.Pack.files`) is its name alone: the cut changes its size,
 *  not the game, so a stamp written before the cut still matches (`mismatch`). */
object Edition {
    fun fingerprint(game: Game): String {
        val keys = (game.signatureFiles + (Installer.required[game.id] ?: emptyList()).flatMap { it.split("|") }).toSet()
        val out = Paths.game(game).walkTopDown().filter { it.isFile && it.name.lowercase() in keys }
            .map { "${it.name.lowercase()} ${it.length()}" }.toList()
        return packsByName(out.joinToString("\n"))
    }

    /** A stamp with every cut pack's size dropped, its lines sorted: how a stamp is compared. */
    fun packsByName(stamp: String): String =
        stamp.split("\n").filter { it.isNotEmpty() }.map { line ->
            val space = line.lastIndexOf(' ')
            if (space >= 0 && Trim.Pack.files[line.substring(0, space)] != null) line.substring(0, space) else line
        }.sorted().joinToString("\n")

    /** The stamp's name, in Saves/. */
    const val FILE = "edition.txt"
    private fun file(game: Game) = File(Paths.saves(game), FILE)

    /** Written with the first save; kept after, so it names the copy that made them. */
    fun stamp(game: Game) {
        if (file(game).exists()) return
        val print = fingerprint(game)
        if (print.isEmpty()) return
        Paths.writeAtomically(file(game), print.toByteArray())
    }

    /** True when there are saves from a different copy than the one installed now. */
    fun mismatch(game: Game): Boolean {
        val saved = runCatching { file(game).readText() }.getOrNull() ?: return false
        val now = fingerprint(game)
        return now.isNotEmpty() && packsByName(saved) != now
    }
}

/** Every save the app writes over is kept first: the slot's old file and its journal go to
 *  History/<game>/, named with the time. The last 10 per slot are kept, and anything newer than
 *  30 days. Outside the game's folder. */
object SaveHistory {
    fun folder(game: Game) = File(File(Paths.appSupport, "History"), game.id)

    fun keep(slot: Int, game: Game) {
        val file = SaveFiles.files(game)[slot] ?: return
        val dir = folder(game).apply { mkdirs() }
        val stamp = file.lastModified() / 1000
        copy(file, File(dir, "$stamp-${file.name}"))
        val journal = File(Paths.root(game), SaveFiles.journal(slot))
        if (journal.exists()) copy(journal, File(dir, "$stamp-${journal.name}"))
        prune(dir, file.name)
    }

    /** Start a new game: the live journal is copied here before the new game's blank one replaces it. */
    fun keepLiveJournal(game: Game) {
        val live = File(Paths.journal(game), SaveFiles.LIVE_JOURNAL)
        if (!live.exists()) return
        val dir = folder(game).apply { mkdirs() }
        copy(live, File(dir, "${System.currentTimeMillis() / 1000}-${SaveFiles.LIVE_JOURNAL}"))
        prune(dir, SaveFiles.LIVE_JOURNAL)
    }

    private fun copy(a: File, b: File) {
        runCatching { Files.copy(a.toPath(), b.toPath(), StandardCopyOption.COPY_ATTRIBUTES) }.onFailure { Log.w("SaveHistory", "$it") }
    }

    /** Older copies of one slot's file: ten kept, plus any from the last 30 days. */
    private fun prune(dir: File, name: String) {
        val month = System.currentTimeMillis() / 1000 - 30 * 86_400
        val copies = (dir.list() ?: emptyArray()).filter { it.endsWith("-$name") }
            .sortedByDescending { it.substringBefore('-').toLongOrNull() ?: 0 }
        for (old in copies.drop(10)) if ((old.substringBefore('-').toLongOrNull() ?: 0) < month) File(dir, old).delete()
    }
}
