// Twin: SaveFiles.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.services.AppLog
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
 *  Quickload takes the newest), kept moments ("Save this moment"; never overwritten). Before every
 *  rewind the place you were is kept this way too ("Before you went back", the seam: its journal
 *  says `seam`, its name says so), so a rewind can always be taken back. Seams rotate: the newest
 *  five stay; an older one is copied to SaveHistory before its slot is freed (Library.makeKeptRoom),
 *  so rewinding never fills the kept slots. The player's own kept moments are never touched.
 *  Rewind shows quicksaves and kept moments; autosaves never appear in a list.
 *
 *  Slots, the same in every game: 1…5 autosaves, 6…10 quicksaves, 11…98 kept moments (up to the
 *  engine's own last slot, at most 98; one lower when that slot is the engine's autosave's: 23 in
 *  Sanitarium and Groovie's games), 99 never written now (the old quicksave sat there: a save
 *  found there keeps its name's kind), 0 never written (some engines reserve it: Steel Sky refuses it).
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
    /** The last a kept moment can ever have: one bound for handing slots out (keptSlots) and for
     *  calling a save kept by its slot (kind). */
    const val KEPT_TO = 98
    /** The seams ("Before you went back") a game keeps: the newest five. */
    const val SEAMS_KEPT = 5

    /** Kept moments: from 11 up to the engine's last slot (learned the first time the game runs;
     *  98 until then, and never above 98). The engine's maximumSaveSlot already leaves out its
     *  autosave slot at its end. Moves to a new phone: no (it's relearned; DECISIONS.md). */
    fun keptSlots(gameID: String): IntRange {
        val max = Prefs.int("saveSlots.$gameID") ?: KEPT_TO
        return KEPT_FROM..maxOf(KEPT_FROM, minOf(max, KEPT_TO))
    }
    /** Where the engine's slots end, noted once it is up (Library.remember). */
    fun remember(maxSlot: Int, gameID: String) = Prefs.set("saveSlots.$gameID", maxSlot)

    const val QUICK_NAME = "Quicksave"
    const val AUTO_NAME = "Autosave"
    const val KEPT_NAME = "Kept moment"
    /** The kept moment saved before a rewind (the seam on Rewind's timeline): what the engine is
     *  told to call it, and what the app calls it (through the copy editor, 9 Dec 2026). */
    const val SEAM_NAME = "Before you went back"

    /** What a save is, from its name. Unnamed, from where it sits. A save in a kept slot (11…98)
     *  is a kept moment whatever its name. 99 is left out: the old quicksave sat there. */
    fun kind(slot: Int, name: String): Kind {
        if (slot in KEPT_FROM..KEPT_TO) return Kind.Kept
        if (name.startsWith(AUTO_NAME)) return Kind.Auto
        if (name.startsWith(QUICK_NAME)) return Kind.Quick
        if (name.isNotEmpty()) return Kind.Kept
        if (slot == 0 || slot in autoSlots) return Kind.Auto
        return if (slot in quickSlots) Kind.Quick else Kind.Kept
    }

    fun slots(kind: Kind, gameID: String): IntRange = when (kind) { Kind.Auto -> autoSlots; Kind.Quick -> quickSlots; Kind.Kept -> keptSlots(gameID) }

    fun label(kind: Kind): String = when (kind) { Kind.Quick -> QUICK_NAME; Kind.Kept -> KEPT_NAME; Kind.Auto -> AUTO_NAME }
    /** A save's own name in a list: its kind's, or the seam's. */
    fun label(save: SaveSlot): String = if (save.isSeam) SEAM_NAME else label(save.kind)
    /** A save's word on Rewind's timeline tile (through the copy editor, 14 Dec 2026). The tile rule:
     *  the kind in one or two words, each at most 6 characters (a phone's tile is 32 pixels), never "you". */
    fun tileLabel(save: SaveSlot): String = if (save.isSeam) "Before rewind" else when (save.kind) { Kind.Auto -> "Auto"; Kind.Quick -> "Quick"; Kind.Kept -> "Kept" }
    /** How each kind is drawn in a list: its icon. */
    fun icon(kind: Kind): String = if (kind == Kind.Kept) "star" else "disk"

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

    // MARK: Whole or cut short

    /** A save file no engine can read: empty, or a compressed save (ScummVM gzips most engines'
     *  saves) whose stream stops before its end or fails its own check (CRC and length). An
     *  uncompressed save can't be judged here and counts as whole. A save cut short is never
     *  handed to its engine (PlaySession.load, ScummVMEngine's boot) and never chosen (`openable`):
     *  a King's Quest VII autosave cut off at 64 KiB as the game stopped mid-save ate the phone's
     *  memory each time Continue loaded it (a player's report, 28 Dec 2026). Since saves_atomic.patch
     *  the engine writes a save whole or not at all; this check holds for saves from before it and
     *  from anywhere else. Remembered by the file's size and date, so asking again is free; only a
     *  compressed save is read whole (its first two bytes say so), and the shelves ask Library, which
     *  judges each game's saves where it syncs them (Library.openable), never in composition. */
    fun cutShort(file: File): Boolean {
        if (!file.isFile) return false
        val size = file.length(); val date = file.lastModified()
        judged[file.path]?.let { if (it.size == size && it.date == date) return it.cutShort }
        val verdict = try {
            file.inputStream().use { input ->
                val head = ByteArray(2).let { b -> var n = 0; while (n < 2) { val r = input.read(b, n, 2 - n); if (r < 0) break; n += r }; b.copyOf(n) }   // readNBytes is API 33
                // Empty, or not compressed: the first bytes decide; a gzip stream is read to its end.
                if (head.size == 2 && isGzip(head)) cutShort(head + input.readBytes()) else cutShort(head)
            }
        } catch (e: java.io.IOException) { return false }
        judged[file.path] = Judged(size, date, verdict)
        return verdict
    }

    /** The same for a game's save in `slot`: false with no file there. */
    fun cutShort(slot: Int, game: Game): Boolean = files(game)[slot]?.let(::cutShort) ?: false

    /** The rule itself, on a save's bytes: nothing at all, or a gzip stream that doesn't inflate to its
     *  end (its first member: ScummVM writes one). zlib's inflate with the gzip wrapper, as iOS's: the
     *  stream's end reached, its CRC and length right, is whole; input gone before the end, or bad data,
     *  is cut short. */
    fun cutShort(data: ByteArray): Boolean {
        if (data.isEmpty()) return true
        if (!isGzip(data)) return false
        return try {
            val stream = java.util.zip.GZIPInputStream(data.inputStream(), 1 shl 16)
            val out = ByteArray(1 shl 16)
            while (stream.read(out) >= 0) { /* inflated to the end, nothing kept */ }
            false
        } catch (e: java.io.IOException) {
            true    // EOFException: the input ran out before the end; ZipException: bad data, or a wrong check
        }
    }

    /** A game's slots whose files are cut short (Library judges each game's saves with it as it syncs them). */
    fun cutShortSlots(files: Map<Int, File>): Set<Int> = files.filterValues { cutShort(it) }.keys

    /** A gzip stream's first two bytes. */
    private fun isGzip(data: ByteArray) = data.size >= 2 && data[0] == 0x1f.toByte() && data[1] == 0x8b.toByte()

    /** The saves an engine can be given, in the order given: none whose file is cut short. A save
     *  whose file isn't there (the list not yet caught up) is left in, as it always was. */
    fun openable(saves: List<SaveSlot>, files: Map<Int, File>): List<SaveSlot> =
        saves.filter { s -> files[s.slot]?.let { !cutShort(it) } ?: true }

    private class Judged(val size: Long, val date: Long, val cutShort: Boolean)
    private val judged = java.util.concurrent.ConcurrentHashMap<String, Judged>()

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

    /** Is the slot's picture its save's own: there, and written no earlier than the save (a picture
     *  follows its save; the two-second grace is the clock's rounding). A save written since, from
     *  the game's own menu, makes it stale, and the engine's thumbnail takes over. */
    fun pictureIsCurrent(slot: Int, game: Game): Boolean {
        val save = files(game)[slot]?.lastModified()?.takeIf { it > 0 } ?: return false
        val picture = picture(slot, game).lastModified().takeIf { it > 0 } ?: return false
        return picture >= save - 2000
    }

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
        // Steel Sky names its saves in an index of its own: the copy takes the name with it.
        if (gameID == "sky") {
            val saves = File(root, Paths.SAVES_FOLDER)
            SkyIndex.set(SkyIndex.name(slot, saves), dest, saves, gameID)
            if (!copy) SkyIndex.set(null, slot, saves, gameID)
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
        if (game.id == "sky") SkyIndex.set(null, slot, Paths.saves(game), game.id)
    }
}

/** Steel Sky's own index of save names, Saves/SKY-VM.SAV: 999 names, each ended by a zero byte,
 *  slot N's the Nth (ScummVM's sky engine, Control::saveDescriptions; the engine lists a save by
 *  its file and names it from here). A save the app copies, moves or removes outside the engine
 *  has its entry changed as the engine would change it, so the copy is named (and a freed slot
 *  carries no stale name) in our lists and in the game's own. Every other entry stays as it is,
 *  and the index as it was is copied to SaveHistory first. ScummVM writes it gzipped; it reads
 *  either, so it is written back plain. */
object SkyIndex {
    const val FILE = "SKY-VM.SAV"
    const val COUNT = 999
    /** The engine takes names up to 79 bytes (MAX_TEXT_LEN less its zero). */
    const val LONGEST = 79

    fun name(slot: Int, saves: File): String? {
        val names = read(saves)
        if (slot !in 1..COUNT || slot > names.size || names[slot - 1].isEmpty()) return null
        return names[slot - 1]
    }

    /** Slot `slot`'s entry set to `name` (null: none). Nothing written if it already says so. */
    fun set(name: String?, slot: Int, saves: File, gameID: String) {
        if (slot !in 1..COUNT) return
        val file = File(saves, FILE)
        val names = read(saves).toMutableList()
        while (names.size < COUNT) names.add("")
        var value = name ?: ""
        while (value.toByteArray(Charsets.UTF_8).size > LONGEST) value = value.dropLast(1)
        if (names[slot - 1] == value) return
        if (file.exists()) {
            val history = File(File(Paths.appSupport, "History"), gameID).apply { mkdirs() }
            runCatching { Files.copy(file.toPath(), File(history, "${System.currentTimeMillis()}-$FILE").toPath()) }
            prune(history)
        }
        names[slot - 1] = value
        val out = java.io.ByteArrayOutputStream()
        for (n in names.take(COUNT)) { out.write(n.toByteArray(Charsets.UTF_8)); out.write(0) }
        val tmp = File(saves, "$FILE.tmp")
        runCatching { tmp.writeBytes(out.toByteArray()); Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            .onFailure { AppLog.warn("SkyIndex", "$it"); tmp.delete() }
    }

    /** The names as the engine reads them: the file (un-gzipped) cut at each zero byte. */
    fun read(saves: File): List<String> {
        var data = runCatching { File(saves, FILE).readBytes() }.getOrNull() ?: return emptyList()
        gunzip(data)?.let { data = it }
        val out = ArrayList<String>(); var start = 0
        for (i in data.indices) if (data[i] == 0.toByte()) { out.add(String(data, start, i - start, Charsets.UTF_8)); start = i + 1 }
        out.add(String(data, start, data.size - start, Charsets.UTF_8))
        return out.take(COUNT)
    }

    /** A gzip member's contents (ScummVM's compressed save streams), else null. */
    fun gunzip(data: ByteArray): ByteArray? {
        if (data.size <= 18 || data[0] != 0x1f.toByte() || data[1] != 0x8b.toByte() || data[2] != 8.toByte()) return null
        return runCatching { java.util.zip.GZIPInputStream(data.inputStream()).use { it.readBytes() } }.getOrNull()
    }

    /** The index's older copies: the newest ten, and any from the last 30 days. */
    private fun prune(dir: File) {
        val month = System.currentTimeMillis() - 30L * 86_400_000
        fun stamp(name: String) = name.substringBefore('-').toLongOrNull() ?: 0
        val copies = (dir.list() ?: emptyArray()).filter { it.endsWith("-$FILE") }.sortedByDescending(::stamp)
        for (old in copies.drop(10)) if (stamp(old) < month) File(dir, old).delete()
    }
}

/** Which copy of a game the saves were made with: the names and sizes of its identifying files,
 *  kept as Saves/edition.txt beside the saves. A different edition (another language, floppy
 *  instead of CD) may not read them, so the game page warns instead of letting a load fail
 *  mysteriously. A pack Trim cuts (`Trim.Pack.files`) is its name alone: the cut changes its size,
 *  not the game, so a stamp written before the cut still matches (`mismatch`). */
object Edition {
    fun fingerprint(game: Game): String {
        val keys = (game.signatureFiles + game.required.flatMap { it.split("|") }).toSet()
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

    /** True when there are saves from a different copy than the one installed now: a file both
     *  name differs. A file only one names isn't a different copy: one that came in later (a
     *  mended copy: Library.missingParts), or one the game list has named since (`required`
     *  comes with the feed). Nothing in common at all is a different copy. */
    fun mismatch(game: Game): Boolean {
        val saved = runCatching { file(game).readText() }.getOrNull() ?: return false
        val now = fingerprint(game)
        if (now.isEmpty()) return false
        return differs(packsByName(saved), now)
    }

    /** Two compared stamps name a different copy (`mismatch`'s rule, apart for its test). */
    internal fun differs(was: String, has: String): Boolean {
        val a = byName(was); val b = byName(has)
        val both = a.keys intersect b.keys
        return both.isEmpty() || both.any { a[it] != b[it] }
    }

    /** A compared stamp's lines by file name ("name size", or a cut pack's name alone). */
    private fun byName(stamp: String): Map<String, String> =
        stamp.split("\n").filter { it.isNotEmpty() }.associate { line ->
            val space = line.lastIndexOf(' ')
            val tail = if (space >= 0) line.substring(space + 1) else ""
            if (space >= 0 && tail.all(Char::isDigit)) line.substring(0, space) to tail else line to ""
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
        runCatching { Files.copy(a.toPath(), b.toPath(), StandardCopyOption.COPY_ATTRIBUTES) }.onFailure { AppLog.warn("SaveHistory", "$it") }
    }

    /** Older copies of one slot's file: ten kept, plus any from the last 30 days. */
    private fun prune(dir: File, name: String) {
        val month = System.currentTimeMillis() / 1000 - 30 * 86_400
        val copies = (dir.list() ?: emptyArray()).filter { it.endsWith("-$name") }
            .sortedByDescending { it.substringBefore('-').toLongOrNull() ?: 0 }
        for (old in copies.drop(10)) if ((old.substringBefore('-').toLongOrNull() ?: 0) < month) File(dir, old).delete()
    }
}
