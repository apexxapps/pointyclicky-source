// Twin: MT32.swift
package app.apexx.pointyclicky.services

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameEdition
import app.apexx.pointyclicky.models.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** The slot's word on its box in Setup, and its file in a sentence. */
enum class MT32Slot(val label: String, val file: String) { Control("Control", "control file"), Pcm("Sounds", "sound file") }

/** A whole ROM image munt knows. Lower rank is better (the studio's order); PCM images are all 0. */
data class MT32Rom(val slot: MT32Slot, val family: MT32.Family, val name: String, val rank: Int, val sha1: String)

sealed class MT32Outcome {
    /** Nothing in it is an MT-32 or CM-32L file. */
    data object Nothing : MT32Outcome()
    /** Something was recognised; `better` if the kept pair changed. */
    data class Found(val better: Boolean) : MT32Outcome()
    /** Recognised, but the files couldn't be written (a full phone): the old pair stays. */
    data object NotKept : MT32Outcome()
    data object Offline : MT32Outcome()
    /** What went wrong, in the words Setup and the harvest's toast both use. */
    val problem: String? get() = when (this) {
        Nothing -> "No MT-32 or CM-32L files found there."; Offline -> "Can't reach the server."
        NotKept -> "Couldn't keep the MT-32 files. Is your phone full?"; is Found -> null
    }
}

/** MT-32 sound (12 Nov 2026): the Roland ROMs, added once in Setup and used by every
 *  game whose music was arranged for the MT-32. The files are Roland's: the app never carries
 *  them. One input takes anything (files, folders, zips); every file is fingerprinted, by size
 *  and SHA-1, against munt's own table, split chip halves included. The best complete pair of
 *  one family wins, the files already in place taking part. Only the chosen two are kept, under
 *  the names ScummVM opens, in files/MT-32 (inside ScummVM's root; left out of backup). */
object MT32 {
    /** A pair must be one family's: munt sizes the PCM by the control ROM's machine. */
    enum class Family(val label: String) {
        Mt32("MT-32"), Cm32l("CM-32L");
        /** The file names ScummVM opens (MidiDriver_MT32::open). */
        fun file(slot: MT32Slot) = (if (this == Mt32) "MT32_" else "CM32L_") + (if (slot == MT32Slot.Control) "CONTROL.ROM" else "PCM.ROM")
    }

    /** Every ROM file name ScummVM opens, lower-cased: kept by Trim. */
    val romNames: Set<String> = Family.entries.flatMap { f -> MT32Slot.entries.map { f.file(it).lowercase() } }.toSet()

    /** Both files in place and both the gold standard: the star. */
    val goldStandard: Boolean get() = MT32Slot.entries.all { rom(it)?.let(::isBest) ?: false }

    /** The gold standard for its slot: the CM-32L 1.02 control, the CM-32L sounds. */
    fun isBest(rom: MT32Rom) = rom.family == Family.Cm32l && (rom.slot == MT32Slot.Pcm || rom.rank == 0)

    // MARK: munt's table (ROMInfo.cpp, ScummVM 2026.4)

    private val munt: Map<String, Pair<Int, MT32Rom>> by lazy {
        val controls = listOf(
            listOf("a439fbb390da38cada95a7cbb1d6ca199cd66ef8", 65_536, Family.Cm32l, "CM-32L 1.02"),
            listOf("73683d585cd6948cc19547942ca0e14a0319456d", 65_536, Family.Cm32l, "CM-32L 1.00"),
            listOf("b083518fffb7f66b03c23b7eb4f868e62dc5a987", 65_536, Family.Mt32, "MT-32 1.07"),
            listOf("a553481f4e2794c10cfe597fef154eef0d8257de", 65_536, Family.Mt32, "MT-32 1.06"),
            listOf("e17a3a6d265bf1fa150312061134293d2b58288c", 65_536, Family.Mt32, "MT-32 1.05"),
            listOf("5a5cb5a77d7d55ee69657c2f870416daed52dea7", 65_536, Family.Mt32, "MT-32 1.04"),
            listOf("7b8c2a5ddb42fd0732e2f22b3340dcf5360edf92", 65_536, Family.Mt32, "MT-32 BlueRidge"),
            listOf("47b52adefedaec475c925e54340e37673c11707c", 131_072, Family.Mt32, "MT-32 2.07"),
            listOf("2869cf4c235d671668cfcb62415e2ce8323ad4ed", 131_072, Family.Mt32, "MT-32 2.06"),
            listOf("2c16432b6c73dd2a3947cba950a0f4c19d6180eb", 131_072, Family.Mt32, "MT-32 2.04"),
            listOf("5837064c9df4741a55f7c4d8787ac158dff2d3ce", 131_072, Family.Mt32, "MT-32 2.03"),
            listOf("dc1c5b1b90a4646d00f7daf3679733c7badc7077", 65_536, Family.Cm32l, "CM-32LN 1.00"),
        )
        val t = HashMap<String, Pair<Int, MT32Rom>>()
        controls.forEachIndexed { i, c ->
            val sha = c[0] as String
            t[sha] = (c[1] as Int) to MT32Rom(MT32Slot.Control, c[2] as Family, c[3] as String, i, sha)
        }
        t["f6b1eebc4b2d200ec6d3d21d51325d5b48c60252"] = 524_288 to MT32Rom(MT32Slot.Pcm, Family.Mt32, "MT-32", 0, "f6b1eebc4b2d200ec6d3d21d51325d5b48c60252")
        t["289cc298ad532b702461bfc738009d9ebe8025ea"] = 1_048_576 to MT32Rom(MT32Slot.Pcm, Family.Cm32l, "CM-32L", 0, "289cc298ad532b702461bfc738009d9ebe8025ea")
        t
    }

    /** munt's table, and with `-mt32-fake` the stand-ins too: asked each time, since the launch's
     *  extras arrive after the process (and its first read of the table) has started. */
    val full: Map<String, Pair<Int, MT32Rom>>
        get() = if (app.apexx.pointyclicky.BuildConfig.DEBUG && DevArgs.has("-mt32-fake")) munt + fakes else munt

    private val fakes: Map<String, Pair<Int, MT32Rom>> by lazy {
        Fake.entries.associate { f -> val sha = sha1(f.data); sha to (f.size to MT32Rom(f.slot, f.family, f.label, f.rank, sha)) }
    }

    /** `-mt32-fake` (debug only): stand-ins for the CM-32L 1.02 and MT-32 1.07 pairs, the right
     *  sizes filled with one byte each, fingerprinted and ranked like the real ones. */
    enum class Fake(val slot: MT32Slot, val family: Family, val label: String, val rank: Int, val fill: Int) {
        Cm32lControl(MT32Slot.Control, Family.Cm32l, "CM-32L 1.02", 0, 0xC1),
        Cm32lPcm(MT32Slot.Pcm, Family.Cm32l, "CM-32L", 0, 0xC2),
        Mt32Control(MT32Slot.Control, Family.Mt32, "MT-32 1.07", 2, 0xA1),
        Mt32Pcm(MT32Slot.Pcm, Family.Mt32, "MT-32", 0, 0xA2);
        val size: Int get() = if (slot == MT32Slot.Control) 65_536 else if (family == Family.Cm32l) 1_048_576 else 524_288
        val data: ByteArray get() = ByteArray(size) { fill.toByte() }
    }

    /** The whole ROM a file is, or is half of (a split chip dump): null if it's neither. */
    fun whole(sha: String): MT32Rom? = full[sha]?.second
        ?: splits.firstOrNull { it.first == sha || it.second == sha }?.let { full[it.full]?.second }

    /** Split chip dumps: the two halves of one full image and how they join. */
    data class Split(val first: String, val second: String, val size: Int, val interleaved: Boolean, val full: String)
    val splits = listOf(
        Split("9cd4858014c4e8a9dff96053f784bfaac1092a2e", "fe8db469b5bfeb37edb269fd47e3ce6d91014652", 32_768, true, "5a5cb5a77d7d55ee69657c2f870416daed52dea7"),
        Split("57a09d80d2f7ca5b9734edbe9645e6e700f83701", "52e3c6666db9ef962591a8ee99be0cde17f3a6b6", 32_768, true, "e17a3a6d265bf1fa150312061134293d2b58288c"),
        Split("cc83bf23cee533097fb4c7e2c116e43b50ebacc8", "bf4f15666bc46679579498386704893b630c1171", 32_768, true, "a553481f4e2794c10cfe597fef154eef0d8257de"),
        Split("13f06b38f0d9e0fc050b6503ab777bb938603260", "c55e165487d71fa88bd8c5e9c083bc456c1a89aa", 32_768, true, "b083518fffb7f66b03c23b7eb4f868e62dc5a987"),
        Split("11a6ae5d8b6ee328b371af7f1e40b82125aa6b4d", "e0934320d7cbb5edfaa29e0d01ae835ef620085b", 32_768, true, "7b8c2a5ddb42fd0732e2f22b3340dcf5360edf92"),
        Split("3a1e19b0cd4036623fd1d1d11f5f25995585962b", "2cadb99d21a6a4a6f5b61b6218d16e9b43f61d01", 262_144, false, "f6b1eebc4b2d200ec6d3d21d51325d5b48c60252"),
        Split("f6b1eebc4b2d200ec6d3d21d51325d5b48c60252", "3ad889fde5db5b6437cbc2eb6e305312fec3df93", 524_288, false, "289cc298ad532b702461bfc738009d9ebe8025ea"),
    )

    /** Every size a known file has: anything else isn't read at all. */
    val sizes: Set<Int> by lazy { full.values.map { it.first }.toSet() + splits.map { it.size } }

    /** A file this table knows (a whole ROM, or half of a split one), told by its fingerprint,
     *  never its name. The one test for what Trim keeps and what the harvest offers. */
    fun recognise(file: File, size: Long): Triple<String, MT32Rom, ByteArray>? {
        if (size > Int.MAX_VALUE || size.toInt() !in sizes) return null
        val data = runCatching { file.readBytes() }.getOrNull() ?: return null
        val sha = sha1(data)
        val rom = whole(sha) ?: return null
        return Triple(sha, rom, data)
    }

    fun sha1(data: ByteArray): String = MessageDigest.getInstance("SHA-1").digest(data).joinToString("") { "%02x".format(it) }

    fun join(s: Split, a: ByteArray, b: ByteArray): ByteArray {
        if (!s.interleaved) return a + b
        val out = ByteArray(a.size * 2)
        for (i in a.indices) { out[2 * i] = a[i]; out[2 * i + 1] = b[i] }
        return out
    }

    // MARK: Choosing

    /** What a set of files holds, at its best: the pair to keep, and how many known files. */
    data class Choice(var control: Pair<MT32Rom, ByteArray>? = null, var pcm: Pair<MT32Rom, ByteArray>? = null, var recognised: Int = 0)

    fun choose(files: List<ByteArray>): Choice {
        val whole = HashMap<String, ByteArray>(); val bySha = HashMap<String, ByteArray>()
        val choice = Choice()
        for (data in files) {
            if (data.size !in sizes) continue
            val sha = sha1(data)
            val known = full[sha]?.let { it.first == data.size } ?: false
            val half = splits.any { (it.first == sha || it.second == sha) && it.size == data.size }
            if (!known && !half) continue
            choice.recognised++
            bySha[sha] = data
            if (known) whole[sha] = data
        }
        for (s in splits) {
            if (whole[s.full] != null) continue
            val a = bySha[s.first] ?: continue; val b = bySha[s.second] ?: continue
            val joined = join(s, a, b)
            if (sha1(joined) == s.full) whole[s.full] = joined
        }
        val roms = whole.mapNotNull { (sha, data) -> full[sha]?.let { it.second to data } }
        val controls = roms.filter { it.first.slot == MT32Slot.Control }.sortedBy { it.first.rank }
        val pcms = roms.filter { it.first.slot == MT32Slot.Pcm }
        val c = controls.firstOrNull { c -> pcms.any { it.first.family == c.first.family } }
        if (c != null) { choice.control = c; choice.pcm = pcms.firstOrNull { it.first.family == c.first.family } }
        else {
            choice.control = controls.firstOrNull()
            choice.pcm = pcms.firstOrNull { it.first.family == controls.firstOrNull()?.first?.family } ?: pcms.firstOrNull()
        }
        return choice
    }

    /** Every file of a known size in what was picked: a file, a folder (all the way down) or a
     *  zip (one level of zips inside a folder too). Only read. Picked through SAF. */
    fun gather(uris: List<Uri>): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        for (d in Saf.files(uris.mapNotNull(Saf::doc))) {
            val name = d.name ?: ""
            if (name.lowercase().endsWith(".zip")) { out += inZip(name) { Saf.copy(d, it) }; continue }
            val n = Saf.length(d)
            if (n > Int.MAX_VALUE || n.toInt() !in sizes) continue
            Saf.bytesOrNull(d)?.let { out += it }
        }
        return out
    }

    /** The files of a known size inside a zip, copied in by `copy` (a picked document, through Saf). */
    private fun inZip(name: String, copy: (File) -> Unit): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        val tmp = File.createTempFile("mt32", ".zip", Paths.staging.also { it.mkdirs() })
        try {
            copy(tmp)
            ZipArchive(tmp).use { a ->
                for (e in a.entries) if (!e.isDirectory && !e.isLink && e.uncompressedSize.toInt() in sizes) runCatching { out += a.contents(e) }
            }
        } catch (e: Saf.OnMainThread) {
            throw e         // Saf's main-thread guard: never swallowed
        } catch (e: Exception) {
            // Not a zip we can read (or it couldn't be copied in): it holds no ROMs for us, and the
            // look goes on to the next file; said in the log so a missed ROM can be traced.
            AppLog.warn("MT32", "couldn't look inside $name: $e")
        } finally { tmp.delete() }
        return out
    }

    /** Files already on the phone (a game's folder), for the harvest. */
    fun gatherFiles(files: List<File>): List<ByteArray> = files.mapNotNull { f ->
        if (f.extension.lowercase() == "zip") null
        else if (f.length().toInt() in sizes) runCatching { f.readBytes() }.getOrNull() else null
    }

    // MARK: The store

    val folder: File get() = File(Paths.appSupport, "MT-32")
    var control by mutableStateOf<MT32Rom?>(null); private set
    var pcm by mutableStateOf<MT32Rom?>(null); private set
    /** Reading what was picked, or fetching from the private collection. */
    var busy by mutableStateOf(false); private set

    fun rom(slot: MT32Slot): MT32Rom? = if (slot == MT32Slot.Control) control else pcm

    /** Both files, of one family: MT-32 sound is on. */
    val ready: Boolean get() = control != null && control?.family == pcm?.family

    /** Plain words for what's missing, null when nothing is (or nothing's there). */
    val missing: String? get() {
        val c = control; val p = pcm
        return when {
            c == null && p == null -> null
            p == null -> "Found the ${MT32Slot.Control.file}, still need the ${MT32Slot.Pcm.file}."
            c == null -> "Found the ${MT32Slot.Pcm.file}, still need the ${MT32Slot.Control.file}."
            c.family == p.family -> null
            else -> "The ${MT32Slot.Control.file} is a ${c.family.label}'s and the ${MT32Slot.Pcm.file} a ${p.family.label}'s. They need to come from the same model."
        }
    }

    /** What's in the folder, fingerprinted again (1.2 MB at most: instant). */
    fun reload() {
        val c = choose(stored())
        control = c.control?.first; pcm = c.pcm?.first
    }

    /** The files under the names ScummVM opens: what plays is what's read. */
    fun stored(): List<ByteArray> = Family.entries.flatMap { f -> MT32Slot.entries.map(f::file) }
        .mapNotNull { n -> File(folder, n).takeIf { it.exists() }?.readBytes() }

    /** Anything picked: read off the main thread, then the best pair kept. */
    suspend fun add(uris: List<Uri>): MT32Outcome {
        busy = true
        try {
            val files = withContext(Dispatchers.IO) { gather(uris) }
            return consider(files)
        } finally { busy = false }
    }

    suspend fun consider(files: List<ByteArray>): MT32Outcome {
        val incoming = withContext(Dispatchers.Default) { choose(files) }
        if (incoming.recognised <= 0) return MT32Outcome.Nothing
        val before = control to pcm
        val best = withContext(Dispatchers.IO) { choose(stored() + files) }
        val kept = withContext(Dispatchers.IO) { keep(best) }
        reload()
        // The one tidy, whichever way the pair came: the games' copies it covers go.
        if (kept) MT32Harvest.tidy()
        return if (kept) MT32Outcome.Found(before.first != control || before.second != pcm) else MT32Outcome.NotKept
    }

    /** Only the chosen two stay, under ScummVM's names: written beside the old under a temporary
     *  name and read back against their fingerprint first; a failed write leaves the old pair. */
    private fun keep(c: Choice): Boolean {
        folder.mkdirs()
        val staged = ArrayList<Pair<File, String>>()
        fun discard() { staged.forEach { it.first.delete() } }
        for ((slot, pick) in listOf(MT32Slot.Control to c.control, MT32Slot.Pcm to c.pcm)) {
            pick ?: continue
            val name = pick.first.family.file(slot)
            val temp = File(folder, ".incoming-$name")
            staged += temp to name
            val ok = runCatching { temp.writeBytes(pick.second); sha1(temp.readBytes()) == pick.first.sha1 }.getOrDefault(false)
            if (!ok) { discard(); return false }
        }
        val wanted = HashSet<String>()
        for ((temp, name) in staged) {
            val dest = File(folder, name)
            dest.delete()
            if (!temp.renameTo(dest)) { discard(); return false }
            wanted += name
        }
        for (n in folder.list() ?: emptyArray()) if (n !in wanted) File(folder, n).delete()
        return true
    }

    fun remove(slot: MT32Slot) {
        for (f in Family.entries) File(folder, f.file(slot)).delete()
        reload()
    }

    // MARK: Games

    /** The one answer to "does MT-32 play here?". */
    enum class Status { None, Missing, Own, On, Best; val plays: Boolean get() = this == Own || this == On || this == Best }

    fun status(game: Game, copy: DetectedCopy?): Status {
        if (!uses(game, copy)) return Status.None
        if (pairIn(Paths.game(game))) return Status.Own
        if (!ready) return Status.Missing
        return if (goldStandard) Status.Best else Status.On
    }

    /** Whether Setup's folder goes to the engine for this game. */
    fun playsFromSetup(game: Game, copy: DetectedCopy?): Boolean = status(game, copy).let { it == Status.On || it == Status.Best }

    /** Both files of one family at the top of a folder (any case). */
    fun pairIn(folder: File): Boolean {
        val names = (folder.list() ?: emptyArray()).map { it.lowercase() }.toSet()
        return Family.entries.any { f -> MT32Slot.entries.all { f.file(it).lowercase() in names } }
    }

    /** The game list's word, narrowed to the copy (Simon 2: only the DOS CD); a copy without MIDI,
     *  or with MIDI devices but not the MT-32, never gets it. */
    fun uses(game: Game, copy: DetectedCopy?): Boolean {
        if (!game.mt32) return false
        if (game.mt32Match.isNotEmpty() && (copy == null || !GameEdition.fits(game.mt32Match, copy))) return false
        val options = (copy?.options ?: "").lowercase().split(" ")
        if ("sndnomidi" in options) return false
        val midi = options.filter { it.startsWith("midi") }
        return midi.isEmpty() || "midimt32" in midi
    }

    // MARK: The private collection

    /** Both files from our server, into the same store, chosen the same way. */
    suspend fun downloadFromPrivateCollection(): MT32Outcome {
        if (busy) return MT32Outcome.Found(false)
        busy = true
        try {
            val files = ArrayList<ByteArray>()
            for (part in listOf("control", "pcm")) {
                val r = Http.get(Extras.url("mt32/$part"), timeoutSeconds = 60, headers = Extras.headers)
                if (r == null || r.status != 200) return MT32Outcome.Offline
                files += r.body
            }
            return consider(files)
        } finally { busy = false }
    }
}
