// Twin: DiscImage.swift. iOS reads an image through a FileHandle on its URL; Android's picked
// image is a content URI, so every file here is a `Source` (a file on disk, or a document read
// through its own descriptor: Saf.Document), opened as a Blob and read at any offset. Only what
// a Source can list is "beside" it: a file on disk has its folder, a picked document nothing
// but what was picked with it (android/DECISIONS.md).
package app.apexx.pointyclicky.services

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** A CD or DVD image, read where it lies (docs/DESIGN.md, "Disc images"): the game's files come
 *  straight out of it into the import's staging folder, and a disc's audio tracks become the
 *  `track<N>` files ScummVM plays. Nothing of the image is copied or held in memory: sectors are
 *  read from the file a few hundred at a time.
 *
 *  What it reads:
 *  - `.iso`: ISO 9660 in plain 2048-byte sectors, with Joliet or Rock Ridge names where the disc
 *    has them.
 *  - `.bin` (with or without its `.cue`), `.img`, `.mdf`: raw sectors of 2352 bytes (2448 with
 *    subchannels, 2336 without the sync), Mode 1 and Mode 2 (Form 1 and Form 2, as PlayStation
 *    discs are). The data track comes from the cue sheet, or is found by its sync pattern when
 *    there is none.
 *  - A cue sheet naming one file for the whole disc or one per track, with audio as raw samples
 *    or as sound files (WAVE, MP3, ...).
 *
 *  What a file is, is told by its bytes (`sniff`), never by its name: `.bin` is also a part of a
 *  GOG Windows installer. */
class DiscImage(source: Source, parts: List<Source> = emptyList()) : Closeable {
    sealed class DiscError : Exception() {
        /** Not a disc image at all (a Windows installer's .bin part, any other file). */
        data object NotADisc : DiscError() { private fun readResolve(): Any = NotADisc }
        /** A disc image, of a kind or with a file system this reader doesn't do (`unread`). */
        data object Unread : DiscError() { private fun readResolve(): Any = Unread }
        /** Cut short, or its structure doesn't hold together. */
        data object Damaged : DiscError() { private fun readResolve(): Any = Damaged }
        /** A cue sheet names a file that isn't with it. */
        data class MissingFile(val file: String) : DiscError()
    }

    /** A file an image is read from: its name, its bytes at any offset, and what lies beside it. */
    abstract class Source {
        abstract val name: String
        /** Its bytes, to read at any offset (closed by whoever opened it). Throws when it can't be read. */
        abstract fun open(): Blob
        /** The other files in its folder, where the app may look there. */
        open fun beside(): List<Source> = emptyList()
        val ext: String get() = name.substringAfterLast('.', "").lowercase()
        val stem: String get() = name.substringBeforeLast('.').lowercase()
        fun size(): Long = runCatching { open().use { it.size } }.getOrDefault(0L)
        fun readable(): Boolean = runCatching { open().close() }.isSuccess
    }

    /** A file on disk (an image out of a zip, a dev import, the tests' own). */
    data class OnDisk(val file: File) : Source() {
        override val name: String get() = file.name
        override fun open(): Blob = Blob.of(file)
        override fun beside(): List<Source> = (file.parentFile?.listFiles() ?: emptyArray()).filter { it.isFile && it != file }.map(::OnDisk)
    }

    // MARK: Tracks

    data class Track(
        val number: Int,
        val audio: Boolean,
        val file: Source,
        /** Where its first sector (the cue's INDEX 01) sits in the file. */
        val start: Long,
        /** The bytes one sector takes in the file: 2048, 2336, 2352 or 2448. */
        val stride: Int,
        val sectors: Long,
        /** Audio stored high byte first (a cue's MOTOROLA). */
        val swapped: Boolean = false,
        /** A sound file of its own (a cue's WAVE or MP3): copied as it is. */
        val sound: Boolean = false,
    )

    /** What an import can say about the disc's music afterwards. */
    enum class Music {
        /** The audio tracks were written out. */
        Tracks,
        /** The image holds none (an .iso never does). */
        None,
        /** A raw image with more after its data track and no cue sheet to say what: audio that can't be told apart. */
        NeedsCue,
    }

    val tracks: List<Track>
    /** The track with the file system. */
    val data: Track
    val files: List<DiscFile>
    val music: Music
    private val handles = Handles()

    /** A file on the disc. */
    data class DiscFile(
        val path: String,
        /** Where it lies: sectors of the data track, and the bytes it has there. */
        val extents: List<Extent>,
        /** A Mode 2 Form 2 file (a PlayStation stream): written as raw 2352-byte sectors, which
         *  is how ScummVM's PlayStation decoders read it. */
        val raw: Boolean = false,
    ) {
        val bytes: Long get() = extents.sumOf { if (raw) it.sectors * RAW_SIZE else it.bytes }
    }
    data class Extent(val lba: Long, val bytes: Long) {
        val sectors: Long get() = (bytes + SECTOR_SIZE - 1) / SECTOR_SIZE
    }

    /** The audio tracks, with the number ScummVM asks for each by: it leaves the data track out
     *  of the count ("considers track 2 to be track 1", engines/sci/sound/audio.cpp; SCUMM, Gob
     *  and Groovie ask the same way), so the disc's second track is `track1`. */
    val audio: List<Pair<Track, String>>
        get() {
            val dataFirst = tracks.firstOrNull()?.let { !it.audio } ?: false
            return tracks.filter { it.audio }.map { t ->
                val n = if (dataFirst) t.number - 1 else t.number
                val ext = if (t.sound) t.file.ext else "wav"
                t to "track$n.$ext"
            }
        }

    /** Everything `extract` writes. */
    val bytes: Long get() = files.sumOf { it.bytes } + audio.sumOf { audioBytes(it.first) }

    // MARK: Telling what a file is

    sealed class Kind {
        /** A file system in sectors of `stride` bytes. */
        data class Disc(val stride: Int) : Kind()
        data object Cue : Kind()
        /** A disc image this reader doesn't do: compressed (CHD, ECM), or a disc without ISO 9660 (a Mac or console disc). */
        data object Unread : Kind()
        data object None : Kind()
    }

    // MARK: Opening

    /** Opens an image: a cue sheet with the files it names (`parts`: picked with it; otherwise
     *  looked for beside it), or an image file on its own (a cue sheet beside it with its name
     *  is used when it can be read). */
    init {
        try {
            val ext = source.ext
            var kind = sniff(source)
            if (ext == "cue" && kind == Kind.None) kind = Kind.Cue
            var found: List<Track>
            var cueless = false
            when (val k = kind) {
                Kind.Cue -> found = tracks(source, parts)
                is Kind.Disc -> {
                    // An image picked without its sheet, where the sheet can be read anyway (a folder the app may look in).
                    val sheet = if (k.stride != SECTOR_SIZE) source.beside().firstOrNull { it.name.lowercase() == source.stem + ".cue" && it.readable() } else null
                    val fromSheet = sheet?.let { runCatching { tracks(it, listOf(source) + parts) }.getOrNull() }
                    if (fromSheet != null && fromSheet.any { !it.audio && it.file.name == source.name }) {
                        found = fromSheet
                    } else {
                        found = listOf(Track(1, false, source, 0, k.stride, source.size() / k.stride))
                        cueless = k.stride != SECTOR_SIZE
                    }
                }
                Kind.Unread -> throw DiscError.Unread
                Kind.None -> throw if (ext in unread || ext in sheets || ext in listOf("iso", "img", "mdf")) DiscError.Unread else DiscError.NotADisc
            }
            var dataTrack = found.firstOrNull { !it.audio } ?: throw DiscError.Unread
            // A sheet can be wrong about the sector size; the track's own bytes aren't.
            if (kind == Kind.Cue) {
                val stride = stride(dataTrack) ?: throw DiscError.Unread
                if (stride != dataTrack.stride) {
                    val i = found.indexOf(dataTrack)
                    dataTrack = dataTrack.copy(sectors = dataTrack.sectors * dataTrack.stride / stride, stride = stride)
                    if (i >= 0) found = found.toMutableList().also { it[i] = dataTrack }
                }
            }
            tracks = found
            data = dataTrack
            val listing = list(dataTrack, handles)
            files = listing.first
            music = when {
                found.any { it.audio } -> Music.Tracks
                // More than a couple of seconds after the file system's end, and nothing to say what it is.
                cueless && dataTrack.sectors > listing.second + 300 -> Music.NeedsCue
                else -> Music.None
            }
        } catch (e: Throwable) {
            handles.close()
            throw e
        }
    }

    /** The image's open files are let go (iOS: when the value goes). */
    override fun close() = handles.close()

    // MARK: Cue sheets

    object Cue {
        data class Entry(val file: String, val type: String, val tracks: List<CueTrack>)
        data class CueTrack(
            val number: Int, val mode: String,
            /** INDEX 00 and INDEX 01, in sectors from the file's start. */
            val index0: Int?, val index1: Int,
        )

        /** Whether a file is a cue sheet: small, text, with a FILE and a TRACK in it. */
        fun looksLike(source: Source): Boolean {
            val text = text(source) ?: return false
            return parse(text).isNotEmpty()
        }

        fun text(source: Source): String? {
            val d = try {
                source.open().use { if (it.size >= (1 shl 20)) return null else it.read(0, it.size.toInt()) }
            } catch (e: Exception) { return null }
            return words(d)
        }

        private fun blank(c: Char) = c == '\t' || c == '\uFEFF' || Character.isSpaceChar(c)

        /** The sheet's files and their tracks. Lines it doesn't know (REM, TITLE, FLAGS, ...) are passed over. */
        fun parse(text: String): List<Entry> {
            val out = ArrayList<Entry>()
            for (raw in text.split('\n', '\r', '\u000B', '\u000C', '\u0085', '\u2028', '\u2029')) {
                val line = raw.trim(::blank)
                val word = line.takeWhile { !it.isWhitespace() }.uppercase()
                val rest = line.drop(word.length).trim(::blank)
                when (word) {
                    "FILE" -> {
                        var name = rest; var type = "BINARY"
                        val close = if (rest.startsWith("\"")) rest.indexOf('"', 1) else -1
                        if (close > 0) {
                            name = rest.substring(1, close)
                            val after = rest.substring(close + 1).trim(::blank)
                            if (after.isNotEmpty()) type = after.uppercase()
                        } else {
                            val space = rest.lastIndexOf(' ')
                            if (space >= 0) { name = rest.substring(0, space); type = rest.substring(space + 1).uppercase() }
                        }
                        out += Entry(name, type, emptyList())
                    }
                    "TRACK" -> {
                        val f = rest.split(' ').filter { it.isNotEmpty() }
                        val n = f.getOrNull(0)?.toIntOrNull()
                        if (out.isEmpty() || f.size < 2 || n == null) continue
                        out[out.size - 1] = out.last().let { it.copy(tracks = it.tracks + CueTrack(n, f[1].uppercase(), null, 0)) }
                    }
                    "INDEX" -> {
                        val f = rest.split(' ').filter { it.isNotEmpty() }
                        val n = f.getOrNull(0)?.toIntOrNull()
                        val at = f.getOrNull(1)?.let(::frames)
                        if (out.isEmpty() || out.last().tracks.isEmpty() || f.size < 2 || n == null || at == null) continue
                        val last = out.last(); val t = last.tracks.last()
                        val changed = when (n) { 0 -> t.copy(index0 = at); 1 -> t.copy(index1 = at); else -> t }
                        out[out.size - 1] = last.copy(tracks = last.tracks.dropLast(1) + changed)
                    }
                }
            }
            return out.filter { it.tracks.isNotEmpty() }
        }

        /** "mm:ss:ff" in sectors: 75 a second. */
        fun frames(msf: String): Int? {
            val p = msf.split(':').filter { it.isNotEmpty() }.map { it.toIntOrNull() }
            if (p.size != 3) return null
            val m = p[0] ?: return null; val s = p[1] ?: return null; val f = p[2] ?: return null
            if (m < 0 || s !in 0 until 60 || f !in 0 until 75) return null
            return (m * 60 + s) * 75 + f
        }

        /** A track's sector size in the file, by its mode; null for a mode that isn't a disc's. */
        fun stride(mode: String): Int? = when (mode) {
            "AUDIO", "MODE1/2352", "MODE2/2352", "CDI/2352" -> RAW_SIZE
            "MODE1/2048", "MODE2/2048" -> SECTOR_SIZE
            "MODE2/2336", "CDI/2336" -> BARE_SIZE
            "CDG", "MODE1/2448", "MODE2/2448" -> SUB_SIZE
            else -> null
        }

        /** A name in a sheet as a bare file name: sheets written on Windows carry whole paths. */
        fun bare(name: String): String = name.replace('\\', '/').trimEnd('/').substringAfterLast('/')
    }

    // MARK: Sectors

    /** Open files, one handle each, for as long as the image is in use. */
    private class Handles : Closeable {
        private val open = HashMap<Source, Blob>()
        fun read(source: Source, at: Long, count: Int): ByteArray {
            val h = open[source] ?: (try { source.open() } catch (e: Exception) { throw DiscError.Damaged }).also { open[source] = it }
            if (at < 0) throw DiscError.Damaged
            val d = try { h.read(at, count) } catch (e: Exception) { throw DiscError.Damaged }
            if (d.size != count) throw DiscError.Damaged
            return d
        }
        override fun close() { for (h in open.values) runCatching { h.close() }; open.clear() }
    }

    // MARK: Writing it out

    /** The disc's files into `folder`, then its audio tracks into `audio` (a folder of their own,
     *  until a game that plays them claims them). A file named to land outside `folder` is left
     *  on the disc. `progress`: bytes written over everything there is to write, 0…1. */
    fun extract(folder: File, audioFolder: File, progress: (Double) -> Unit = {}) {
        val total = maxOf(1L, bytes).toDouble()
        var done = 0L
        folder.mkdirs()
        for (file in files) {
            val target = folder.inside(file.path) ?: continue
            target.parentFile?.mkdirs()
            FileOutputStream(target).use { out ->
                for (extent in file.extents) {
                    var lba = extent.lba; var left = extent.bytes
                    while (left > 0) {
                        val n = minOf(256L, (left + SECTOR_SIZE - 1) / SECTOR_SIZE).toInt()
                        var chunk = if (file.raw) whole(data, handles, lba, n) else user(data, handles, lba, n)
                        if (!file.raw && chunk.size > left) chunk = chunk.copyOf(left.toInt())
                        out.write(chunk)
                        done += chunk.size
                        lba += n; left -= n.toLong() * SECTOR_SIZE
                        progress(done / total)
                    }
                }
            }
        }
        if (audio.isEmpty()) return
        audioFolder.mkdirs()
        for ((track, name) in audio) {
            val target = File(audioFolder, name)
            if (track.sound) {
                track.file.open().use { from -> FileOutputStream(target).use { from.copy(0, from.size, it) } }
                done += track.sectors; progress(done / total)
                continue
            }
            FileOutputStream(target).use { out ->
                out.write(wavHeader((track.sectors * RAW_SIZE).toInt()))
                done += 44
                var at = 0L
                while (at < track.sectors) {
                    val n = minOf(256L, track.sectors - at).toInt()
                    var chunk = raw(track, handles, at, n)
                    if (track.stride != RAW_SIZE) {
                        // Subchannels after each sector's samples: left behind.
                        val only = ByteArray(n * RAW_SIZE)
                        for (i in 0 until n) System.arraycopy(chunk, i * track.stride, only, i * RAW_SIZE, RAW_SIZE)
                        chunk = only
                    }
                    if (track.swapped) swapPairs(chunk)
                    out.write(chunk)
                    done += chunk.size
                    at += n
                    progress(done / total)
                }
            }
        }
    }

    companion object {
        /** The file names a disc image goes by that this reader opens. */
        val read: Set<String> = setOf("iso", "cue", "bin", "img", "mdf")
        /** Kinds of image known by name and not read (compressed or wrapped, each needing a decoder
         *  of its own): an import says so in its own words rather than "not recognised". A `.chd`
         *  or `.ecm` under another name is still told by its first bytes. */
        val unread: Set<String> = setOf("chd", "ecm", "nrg", "cdi", "isz", "daa", "uif", "cso", "pbp", "b5t", "b6t", "bwt", "gdi", "toast")
        /** Sheets that describe an image beside them and are not read (CloneCD's and Alcohol's):
         *  never a row or a game's file on their own. */
        val sheets: Set<String> = setOf("ccd", "sub", "mds")
        /** Every name a disc image or its sheet goes by: what the importer sends here. */
        val named: Set<String> = read + unread + sheets
        /** Sound files a cue sheet may name for a track, which ScummVM plays as they are. */
        val sounds: Set<String> = setOf("wav", "ogg", "mp3", "flac", "fla")
        /** A file ScummVM would play as a CD track, by its name in lower case: any of the names it
         *  tries (backends/audiocd/default: track1, track01, track_1, track_01) in a sound format
         *  it reads. The one rule for "this copy has its CD music" (Installer.hasTracks, fileFeatures). */
        fun isTrack(name: String): Boolean =
            name.startsWith("track") && name.substringAfterLast('.', "") in sounds + "m4a" &&
                name.substringBeforeLast('.').drop(5).all { it.isDigit() || it == '_' }

        const val SECTOR_SIZE = 2048
        const val RAW_SIZE = 2352
        /** A raw sector with its subchannels after it, and one kept without its sync and header. */
        const val SUB_SIZE = 2448
        const val BARE_SIZE = 2336
        /** Every size a sector comes in, in the order they are tried. */
        val strides = listOf(RAW_SIZE, SUB_SIZE, BARE_SIZE, SECTOR_SIZE)
        /** Where a sector's user data starts, by the bytes a sector takes in the file: the one
         *  table. A raw sector has two answers, by its mode byte: after the sync and header
         *  (Mode 1), or after the subheader too (Mode 2). */
        fun userOffsets(stride: Int): List<Int> = when (stride) {
            SECTOR_SIZE -> listOf(0)
            BARE_SIZE -> listOf(8)
            else -> listOf(16, 24)
        }
        /** The twelve bytes that open every raw data sector. */
        val sync: ByteArray = ByteArray(12) { if (it == 0 || it == 11) 0 else 0xFF.toByte() }

        private val cd001 = "CD001".toByteArray(Charsets.US_ASCII)
        private fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF
        private fun ByteArray.u32(i: Int): Long = Blob.le(this, i, 4)
        private fun ByteArray.has(at: Int, what: ByteArray): Boolean =
            at >= 0 && at + what.size <= size && what.indices.all { this[at + it] == what[it] }
        private fun ByteArray.slice(from: Int, to: Int): ByteArray = if (from >= to || from >= size) ByteArray(0) else copyOfRange(from, minOf(to, size))

        /** Bytes as text: UTF-8 where they are, else Latin-1 (a cue sheet, a Rock Ridge name). */
        private fun words(d: ByteArray): String = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(d)).toString()
        } catch (e: Exception) { String(d, Charsets.ISO_8859_1) }

        private fun audioBytes(t: Track): Long = if (t.sound) t.sectors else t.sectors * RAW_SIZE + 44

        /** What a file's own bytes say it is. */
        fun sniff(source: Source): Kind {
            val h = try { source.open() } catch (e: Exception) { return Kind.None }
            h.use {
                fun bytes(at: Long, count: Int): ByteArray {
                    val d = try { h.read(at, count) } catch (e: Exception) { return ByteArray(0) }
                    return if (d.size == count) d else ByteArray(0)
                }
                val head = bytes(0, 16)
                if (head.has(0, "MComprHD".toByteArray()) || head.has(0, byteArrayOf(0x45, 0x43, 0x4D, 0x00))) return Kind.Unread
                fun volume(d: ByteArray, at: Int = 0) = d.has(at + 1, cd001)
                // Sector 16 opens the volume descriptors, whatever a sector's size.
                for (stride in listOf(RAW_SIZE, SUB_SIZE)) {
                    val s = bytes(16L * stride, 32)
                    if (s.size != 32 || !s.has(0, sync)) continue
                    val offset = userOffsets(stride).getOrNull(s.u8(15) - 1)
                    if (offset != null && volume(s, offset)) return Kind.Disc(stride)
                }
                if (volume(bytes(16L * BARE_SIZE + userOffsets(BARE_SIZE)[0], 8))) return Kind.Disc(BARE_SIZE)
                val plain = bytes(16L * SECTOR_SIZE, 16)
                if (volume(plain)) return Kind.Disc(SECTOR_SIZE)
                // Raw sectors with no ISO 9660 in them (a Mac disc, a console's own format), a UDF-only DVD, a High Sierra disc.
                if (head.has(0, sync)) return Kind.Unread
                if (listOf("BEA01", "NSR02", "NSR03").any { plain.has(1, it.toByteArray()) }) return Kind.Unread
                if (plain.size == 16 && plain.has(9, "CDROM".toByteArray())) return Kind.Unread
            }
            if (Cue.looksLike(source)) return Kind.Cue
            return Kind.None
        }

        /** The sector size a data track really has, from its sixteenth sector. */
        private fun stride(track: Track): Int? {
            val h = try { track.file.open() } catch (e: Exception) { return null }
            h.use {
                fun volume(stride: Int, offset: Int): Boolean =
                    runCatching { h.read(track.start + 16L * stride + offset + 1, 5) }.getOrNull()?.contentEquals(cd001) == true
                // As the sheet says first, then every size a sector comes in.
                for (stride in listOf(track.stride) + strides) {
                    if (userOffsets(stride).any { volume(stride, it) }) return stride
                }
            }
            return null
        }

        /** The files a sheet or image goes with, among `files` (what was picked with it, or the
         *  folder it sits in): a cue sheet's tracks, and beside any image the sheets that aren't
         *  read. They travel with it as an installer's parts do: not rows, counted in its size,
         *  deleted with it. */
        fun companions(source: Source, files: List<Source>): List<Source> {
            val stem = source.stem
            val out = files.filter { it != source && it.ext in sheets && it.stem == stem }.toMutableList()
            if (source.ext != "cue") return out
            val text = Cue.text(source) ?: return out
            val entries = Cue.parse(text)
            val named = entries.map { Cue.bare(it.file).lowercase() }.toSet()
            out += files.filter { it != source && it.name.lowercase() in named }
            // A sheet whose one file was renamed since: the image with the sheet's own name.
            if (entries.size == 1 && out.none { it.name.lowercase() in named }) {
                files.firstOrNull { it != source && it.stem == stem && it.ext in listOf("bin", "img", "iso") }?.let { out += it }
            }
            return out
        }

        /** A cue sheet's tracks, each placed in its file. */
        fun tracks(cue: Source, parts: List<Source>): List<Track> {
            val text = Cue.text(cue) ?: throw DiscError.Damaged
            val entries = Cue.parse(text)
            if (entries.isEmpty()) throw DiscError.Damaged
            val near = companions(cue, parts) + companions(cue, cue.beside())
            val out = ArrayList<Track>()
            for (entry in entries) {
                val name = Cue.bare(entry.file)
                val file = (near.firstOrNull { it.name.lowercase() == name.lowercase() }
                    ?: (if (entries.size == 1) near.firstOrNull { it.ext !in sheets } else null))
                    ?.takeIf { it.readable() } ?: throw DiscError.MissingFile(name)
                val size = file.size()
                // A sound file per track: the track is the file.
                if (entry.type != "BINARY" && entry.type != "MOTOROLA") {
                    if (file.ext !in sounds) throw DiscError.Unread
                    for (t in entry.tracks) if (t.mode == "AUDIO") out += Track(t.number, true, file, 0, 1, size, sound = true)
                    continue
                }
                // Sector sizes can differ from track to track in one file (cooked data, then audio):
                // each track's bytes start where the one before ended.
                var at = 0L; var lastFrame = 0; var lastStride = RAW_SIZE
                entry.tracks.forEachIndexed { i, t ->
                    val stride = Cue.stride(t.mode) ?: throw DiscError.Unread
                    if (i == 0) lastStride = stride
                    val first = t.index0 ?: t.index1
                    at += (first - lastFrame).toLong() * lastStride
                    val start = at + (t.index1 - first).toLong() * stride
                    val end = if (i + 1 < entry.tracks.size) {
                        val next = entry.tracks[i + 1]
                        at + ((next.index0 ?: next.index1) - first).toLong() * stride
                    } else size
                    if (first < lastFrame || start > end || start > size) throw DiscError.Damaged
                    out += Track(t.number, t.mode == "AUDIO", file, start, stride, (minOf(end, size) - start) / stride, swapped = entry.type == "MOTOROLA")
                    lastFrame = first; lastStride = stride
                }
            }
            return out.sortedBy { it.number }
        }

        /** Sectors of a track as they lie in the file. Past the track's end is a cut-short image. */
        private fun raw(track: Track, handles: Handles, lba: Long, count: Int): ByteArray {
            if (lba < 0 || count < 0 || lba + count > track.sectors) throw DiscError.Damaged
            return handles.read(track.file, track.start + lba * track.stride, count * track.stride)
        }

        /** Where a raw sector's user data starts: after the sync and header (Mode 1), or after the
         *  subheader too (Mode 2). */
        fun userOffset(sector: ByteArray, stride: Int, at: Int = 0): Int {
            val offsets = userOffsets(stride)
            if (offsets.size == 1) return offsets[0]
            if (sector.size - at < RAW_SIZE || !sector.has(at, sync)) throw DiscError.Damaged
            return offsets.getOrNull(sector.u8(at + 15) - 1) ?: throw DiscError.Damaged
        }

        /** The user data of `count` sectors: 2048 bytes each. */
        private fun user(track: Track, handles: Handles, lba: Long, count: Int): ByteArray {
            val raw = raw(track, handles, lba, count)
            if (track.stride == SECTOR_SIZE) return raw
            val out = ByteArray(count * SECTOR_SIZE)
            for (i in 0 until count) {
                val at = i * track.stride
                System.arraycopy(raw, at + userOffset(raw, track.stride, at), out, i * SECTOR_SIZE, SECTOR_SIZE)
            }
            return out
        }

        /** `count` sectors whole, 2352 bytes each, for a Form 2 file. An image kept without the
         *  sync and header (2336) gets them back: the sync, the sector's address and the mode are
         *  all they hold. */
        private fun whole(track: Track, handles: Handles, lba: Long, count: Int): ByteArray {
            if (track.stride == SECTOR_SIZE) throw DiscError.Damaged
            val raw = raw(track, handles, lba, count)
            if (track.stride == RAW_SIZE) return raw
            val out = ByteArray(count * RAW_SIZE)
            for (i in 0 until count) {
                val at = i * track.stride; val to = i * RAW_SIZE
                if (track.stride == BARE_SIZE) {
                    val frame = (lba + i + 150).toInt()
                    fun bcd(v: Int): Byte = ((v / 10) shl 4 or v % 10).toByte()
                    System.arraycopy(sync, 0, out, to, 12)
                    out[to + 12] = bcd(frame / 4500); out[to + 13] = bcd(frame / 75 % 60); out[to + 14] = bcd(frame % 75); out[to + 15] = 2
                    System.arraycopy(raw, at, out, to + 16, BARE_SIZE)
                } else {
                    System.arraycopy(raw, at, out, to, RAW_SIZE)
                }
            }
            return out
        }

        // MARK: The file system

        /** Limits on what a directory tree may ask of the reader: a damaged or hostile image can
         *  loop or name the world. */
        private object Limit { const val DIRECTORY = 8 shl 20; const val ENTRIES = 200_000; const val DEPTH = 24 }

        private class Record(var name: String, var lba: Long, var bytes: Long, var directory: Boolean, val more: Boolean, var raw: Boolean)
        private class Dir(val lba: Long, val bytes: Long, val path: String, val depth: Int)

        /** The disc's files, from the Joliet tree when there is one (long names), else the ISO 9660
         *  tree with its Rock Ridge names where it has them; and the volume's size in sectors. */
        private fun list(track: Track, handles: Handles): Pair<List<DiscFile>, Long> {
            var primary: ByteArray? = null; var joliet: ByteArray? = null
            for (i in 16 until 48) {
                val d = user(track, handles, i.toLong(), 1)
                if (!d.has(1, cd001)) throw if (i == 16) DiscError.Unread else DiscError.Damaged
                if (d.u8(0) == 255) break
                if (d.u8(0) == 1 && primary == null) primary = d
                // A supplementary descriptor whose escape sequence says UCS-2: Joliet.
                if (d.u8(0) == 2 && joliet == null && d.u8(88) == 0x25 && d.u8(89) == 0x2F && d.u8(90) in listOf(0x40, 0x43, 0x45)) joliet = d
            }
            val first = primary ?: throw DiscError.Unread
            val volume = joliet ?: first
            val rootLBA = volume.u32(156 + 2); val rootBytes = volume.u32(156 + 10)
            val files = ArrayList<DiscFile>(); val seen = hashSetOf(rootLBA); var count = 0
            val queue = arrayListOf(Dir(rootLBA, rootBytes, "", 0))
            while (queue.isNotEmpty()) {
                val dir = queue.removeAt(queue.size - 1)
                if (dir.bytes <= 0 || dir.bytes > Limit.DIRECTORY || dir.depth > Limit.DEPTH) throw DiscError.Damaged
                val block = user(track, handles, dir.lba, ((dir.bytes + SECTOR_SIZE - 1) / SECTOR_SIZE).toInt())
                var pending: Triple<String, List<Extent>, Boolean>? = null
                for (r in records(block.copyOf(minOf(dir.bytes.toInt(), block.size)), joliet != null, track, handles)) {
                    count += 1
                    if (count > Limit.ENTRIES) throw DiscError.Damaged
                    // A name is one step of a path: nothing that climbs out or starts again from the top.
                    if (r.name.isEmpty() || r.name == "." || r.name == ".." || r.name.contains('/') || r.name.contains('\u0000')) continue
                    val path = dir.path + r.name
                    if (r.directory) {
                        if (!seen.add(r.lba)) continue
                        queue += Dir(r.lba, r.bytes, "$path/", dir.depth + 1)
                        continue
                    }
                    // A file in several pieces (over 4 GB on a DVD): its records follow one another.
                    val extents = (if (pending?.first == r.name) pending.second else emptyList()) + Extent(r.lba, r.bytes)
                    if (r.more) { pending = Triple(r.name, extents, r.raw); continue }
                    pending = null
                    files += DiscFile(path, extents, r.raw && track.stride != SECTOR_SIZE)
                }
            }
            // Everything the tree names must be in the image before any of it is written.
            for (f in files) for (e in f.extents) if (e.lba < 0 || e.lba + e.sectors > track.sectors) throw DiscError.Damaged
            return files to first.u32(80)
        }

        /** One directory's records. */
        private fun records(d: ByteArray, joliet: Boolean, track: Track, handles: Handles): List<Record> {
            val out = ArrayList<Record>(); var p = 0
            while (p + 34 <= d.size) {
                val len = d.u8(p)
                // Records don't cross sectors: a zero length is the rest of this one.
                if (len == 0) { p = (p / SECTOR_SIZE + 1) * SECTOR_SIZE; continue }
                if (len < 34 || p + len > d.size) throw DiscError.Damaged
                val nameLen = d.u8(p + 32)
                if (33 + nameLen > len) throw DiscError.Damaged
                val flags = d.u8(p + 25)
                val record = Record("", d.u32(p + 2) + d.u8(p + 1), d.u32(p + 10), flags and 0x02 != 0, flags and 0x80 != 0, false)
                val nameBytes = d.copyOfRange(p + 33, p + 33 + nameLen)
                val special = nameLen == 1 && (nameBytes[0].toInt() == 0 || nameBytes[0].toInt() == 1)       // the folder itself, and the one above
                var use = d.slice(p + 33 + nameLen + (if (nameLen % 2 == 0) 1 else 0), p + len)
                p += len
                // An associated file (a Mac resource fork) or an interleaved one: not a file a game reads.
                if (special || flags and 0x04 != 0 || d.u8(p - len + 26) != 0) continue
                var plain = !joliet       // a name as ISO 9660 itself spells it
                if (joliet) {
                    record.name = String(nameBytes, 0, nameBytes.size / 2 * 2, Charsets.UTF_16BE)
                } else {
                    record.name = String(nameBytes, Charsets.ISO_8859_1)
                    // CD-ROM XA's mark (a PlayStation disc): the file's form. Its "XA" sits six bytes in;
                    // a Rock Ridge entry opens with two capitals and a version of 1, and may spell XA there by chance.
                    val capitals = use.size >= 4 && use.u8(0) in 0x41..0x5A && use.u8(1) in 0x41..0x5A && use.u8(3) == 1
                    if (use.size >= 14 && !capitals && use.u8(6) == 0x58 && use.u8(7) == 0x41) {
                        val attributes = use.u8(4) shl 8 or use.u8(5)
                        // Form 2 or interleaved (video and sound in turn): only whole sectors make sense of it.
                        record.raw = attributes and 0x3000 != 0
                        use = use.copyOfRange(14, use.size)
                    }
                    val ridge = rockRidge(use, track, handles)
                    if (ridge.third) continue
                    ridge.first?.let { record.name = it; plain = false }
                    ridge.second?.let { child ->
                        // A folder moved out of a deep tree: it is where the link says, as long as its own first record says.
                        val first = user(track, handles, child, 1)
                        record.lba = child; record.bytes = first.u32(10); record.directory = true
                    }
                }
                if (!record.directory) {
                    // "NAME.EXT;1": the version goes, and the dot a name without an extension ends in.
                    val semi = record.name.lastIndexOf(';')
                    if (semi >= 0 && record.name.substring(semi + 1).all { it.isDigit() }) record.name = record.name.substring(0, semi)
                    if (plain && record.name.endsWith(".")) record.name = record.name.dropLast(1)
                }
                out += record
            }
            return out
        }

        /** Rock Ridge's say on a record: its real name (NM), a folder moved elsewhere (CL), or a
         *  record to pass over (RE: the moved folder's own listing; SL: a link). */
        private fun rockRidge(use: ByteArray, track: Track, handles: Handles): Triple<String?, Long?, Boolean> {
            var name: ByteArray? = null; var child: Long? = null; var skip = false
            var area = use; var hops = 0; var p = 0
            while (p + 4 <= area.size) {
                val length = area.u8(p + 2)
                if (length < 4 || p + length > area.size || area.u8(p) !in 0x41..0x5A) break
                val sig = String(area, p, 2, Charsets.ISO_8859_1)
                val body = area.copyOfRange(p + 4, p + length)
                when {
                    // Flags 2 and 4 are "this folder" and "the one above": no name of their own.
                    sig == "NM" && body.isNotEmpty() -> if (body.u8(0) and 0x06 == 0) name = (name ?: ByteArray(0)) + body.copyOfRange(1, body.size)
                    sig == "CL" && body.size >= 4 -> child = body.u32(0)
                    sig == "RE" || sig == "SL" -> skip = true
                    sig == "CE" && body.size >= 24 -> {
                        // The rest is elsewhere on the disc: a sector, an offset in it, a length.
                        val lba = body.u32(0); val offset = body.u32(8); val size = body.u32(16)
                        hops += 1
                        if (hops > 8 || offset < 0 || size < 0 || offset + size > SECTOR_SIZE * 4) throw DiscError.Damaged
                        val block = user(track, handles, lba, ((offset + size + SECTOR_SIZE - 1) / SECTOR_SIZE).toInt())
                        area = block.slice(offset.toInt(), (offset + size).toInt()); p = 0
                        continue
                    }
                    sig == "ST" -> p = area.size
                }
                p += length
            }
            return Triple(name?.let(::words), child, skip)
        }

        /** A WAV header for CD audio: 16 bits, two channels, 44,100 a second, low byte first. */
        fun wavHeader(bytes: Int): ByteArray {
            fun le32(v: Int) = ByteArray(4) { (v shr (8 * it)).toByte() }
            fun le16(v: Int) = ByteArray(2) { (v shr (8 * it)).toByte() }
            return "RIFF".toByteArray() + le32(36 + bytes) + "WAVEfmt ".toByteArray() +
                le32(16) + le16(1) + le16(2) + le32(44_100) + le32(44_100 * 4) + le16(4) + le16(16) +
                "data".toByteArray() + le32(bytes)
        }

        private fun swapPairs(d: ByteArray) {
            var i = 0
            while (i + 1 < d.size) { val a = d[i]; d[i] = d[i + 1]; d[i + 1] = a; i += 2 }
        }

        // MARK: A game on several discs

        /** Where a name says which disc it is: "Disc 2", "CD2", "disk_02", "(Disc 1 of 2)". */
        private val discWord = Regex("(?i)(disc|disk|cd)[ _.\\-]*0*([0-9]{1,2})(?![0-9])")
        private fun discMatch(name: String): Pair<String, MatchResult>? {
            val stem = name.substringAfterLast('/').substringBeforeLast('.')
            return discWord.find(stem)?.let { stem to it }
        }
        /** A disc's number, by its name. Null when it names none. */
        fun discNumber(name: String): Int? = discMatch(name)?.second?.groupValues?.get(2)?.toIntOrNull()
        /** The name a set of discs shares: a disc's name without its number, in lower case
         *  ("discworld ii ()" for "Discworld II (Disc 2).cue"). Null when it names no disc. */
        fun setName(name: String): String? = discMatch(name)?.let { (stem, m) -> stem.removeRange(m.range).lowercase() }

        /** The discs among files picked together: each image (a cue sheet, an .iso, a raw image no
         *  sheet names) with the files it goes with, disc 1 first (by the number in its name, else
         *  by name). A .bin that is no disc image (an installer's part) is none of them. */
        fun discs(files: List<Source>): List<Pair<Source, List<Source>>> {
            val cues = files.filter { it.ext == "cue" }
            val named = cues.flatMap { companions(it, files) }.toSet()
            val bare = files.filter { it !in named && it.ext in listOf("iso", "bin", "img", "mdf") && sniff(it) != Kind.None }
            return (cues + bare)
                .sortedWith(compareBy<Source>({ discNumber(it.name) ?: Int.MAX_VALUE }, { it.name }))
                .map { it to companions(it, files) }
        }

        /** Several discs' files, each disc read into a folder of its own (disc 1 first), made one
         *  game's folder by ScummVM's rule for a game on several discs (docs.scummvm.org, "Game
         *  files"): a file the discs share whole is kept once; one that differs from disc to disc is
         *  kept from each, its disc's number before its extension (Discworld II's ENGLISH.SMP:
         *  ENGLISH1.SMP and ENGLISH2.SMP, the names its engine and its detection ask for). Names are
         *  told apart without case, as a disc's are. The disc folders are emptied into `folder`. */
        fun merge(discs: List<File>, folder: File) {
            val copies = LinkedHashMap<String, MutableList<Triple<Int, String, File>>>()
            discs.forEachIndexed { i, root ->
                for (f in root.walkTopDown().filter { it.isFile }) {
                    val rel = f.relativeTo(root).path
                    copies.getOrPut(rel.lowercase()) { ArrayList() } += Triple(i + 1, rel, f)
                }
            }
            fun put(f: File, rel: String) {
                val target = File(folder, rel)
                target.parentFile?.mkdirs()
                if (!f.renameTo(target)) { f.copyTo(target); f.delete() }
            }
            for (all in copies.values) {
                val first = all.first()
                val same = all.drop(1).all { it.third.length() == first.third.length() && sameBytes(it.third, first.third) }
                if (same) { put(first.third, first.second); continue }
                for ((disc, rel, f) in all) {
                    val dir = rel.substringBeforeLast('/', ""); val base = rel.substringAfterLast('/')
                    val dot = base.lastIndexOf('.')
                    val numbered = if (dot < 0) "$base$disc" else base.substring(0, dot) + disc + base.substring(dot)
                    put(f, if (dir.isEmpty()) numbered else "$dir/$numbered")
                }
            }
        }

        /** Whether two files hold the same bytes (only asked of two the same size). */
        private fun sameBytes(a: File, b: File): Boolean {
            a.inputStream().buffered(1 shl 16).use { x ->
                b.inputStream().buffered(1 shl 16).use { y ->
                    while (true) {
                        val c = x.read()
                        if (c != y.read()) return false
                        if (c < 0) return true
                    }
                }
            }
        }

        // MARK: A zip around an image

        /** Of a zip's entries, the disc image to open, its sheet first: null when the zip holds
         *  anything else (a game's own files, which may include .bin and .img files of their own)
         *  or more than one disc. Notes and pictures beside the image don't count. */
        fun choice(names: List<String>): List<String>? {
            fun base(n: String) = n.trimEnd('/').substringAfterLast('/').lowercase()
            fun ext(n: String) = base(n).substringAfterLast('.', "")
            val beside = setOf("txt", "nfo", "diz", "sfv", "md5", "jpg", "jpeg", "png", "pdf", "url", "xml")
            val all = names.filter { !it.startsWith("__MACOSX") && !base(it).startsWith(".") && ext(it) !in beside }
            val cues = all.filter { ext(it) == "cue" }
            val allowed = read + sheets + (if (cues.isEmpty()) emptySet() else sounds)
            if (all.isEmpty() || !all.all { ext(it) in allowed } || cues.size > 1) return null
            val files = all.filter { ext(it) !in sheets }
            cues.firstOrNull()?.let { cue -> return listOf(cue) + files.filter { it != cue }.sorted() }
            return if (files.size == 1) files else null
        }
    }
}
