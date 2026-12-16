// Twin: InnoSetup.swift. The decoders are the iOS app's own C (PointyClicky/Vendor), called
// through PCDecode (cpp/pc_decode_jni.c): shared, not ported.
package app.apexx.pointyclicky.services

import android.util.Log
import app.apexx.pointyclicky.models.GameLanguage
import java.io.File
import java.io.RandomAccessFile

/** The installer decoders through JNI: Twin of PCDecode.h. */
object PCDecode {
    init { System.loadLibrary("pcdecode") }
    @JvmStatic external fun create(kind: Int, props: ByteArray?): Long
    @JvmStatic external fun run(handle: Long, src: ByteArray?, srcOff: Int, srcLen: Int, dst: ByteArray, out: IntArray): Int
    @JvmStatic external fun free(handle: Long)
    @JvmStatic external fun crc32(crc: Int, bytes: ByteArray, off: Int, len: Int): Int
}

/** A reader for Inno Setup installers, which is what GOG's Windows downloads are
 *  (setup_<game>.exe, sometimes with setup_<game>-1.bin parts beside it). Nothing in the
 *  installer is ever run: the .exe is read as data. Its headers say which files it holds and
 *  where; the files themselves sit in LZMA, LZMA2 or zlib "chunks" after the setup program or
 *  in the .bin parts.
 *
 *  The layout follows innoextract by Daniel Scharrer (zlib licence); this is a port of the
 *  parts PointyClicky needs, for Inno Setup 4.1.6 and later (GOG's installers are 5.2 to 6.x).
 *  GOG's newer installers split big files into zlib-packed parts named in the headers ("GOG
 *  Galaxy" parts); those are joined back up here as innoextract does. */
class InnoSetup(val file: File) {
    sealed class InnoError(msg: String) : Exception(msg) {
        object NotInno : InnoError("not an Inno Setup installer")
        class Unsupported(what: String) : InnoError("unsupported: $what")
        class Corrupt(what: String) : InnoError("corrupt: $what")
        class MissingPart(val name: String) : InnoError("missing part $name")
        object Incomplete : InnoError("incomplete")
        object Encrypted : InnoError("encrypted")
    }

    // MARK: Versions

    /** Inno's data version as one number, a.b.c.d → 0xAABBCCDD, plus whether strings are
     *  UTF-16 (the "(u)" builds; every build from 6.0 on). */
    data class Version(val value: Long, val unicode: Boolean) {
        operator fun compareTo(r: Long): Int = value.compareTo(r)
        fun eq(r: Long) = value == r
        override fun toString(): String =
            "${value shr 24}.${value shr 16 and 0xff}.${value shr 8 and 0xff}" +
                (if (value and 0xff != 0L) ".${value and 0xff}" else "") + (if (unicode) " (u)" else "")

        /** Some Inno versions changed the format without changing the version string; the
         *  alternatives are tried in order until one reads cleanly. */
        val candidates: List<Version> get() {
            val alt = mapOf(
                v(5, 3, 10) to listOf(v(5, 3, 10, 1)),
                v(5, 4, 2) to listOf(v(5, 4, 2, 1)),
                v(5, 5, 0) to listOf(v(5, 5, 0, 1)),
                v(5, 5, 7) to listOf(v(5, 5, 7, 1), v(5, 6, 0)),
            )
            return listOf(this) + (alt[value] ?: emptyList()).map { Version(it, unicode) }
        }

        companion object {
            fun v(a: Int, b: Int, c: Int, d: Int = 0): Long = (a.toLong() shl 24) or (b.toLong() shl 16) or (c.toLong() shl 8) or d.toLong()

            /** "Inno Setup Setup Data (5.5.7) (u)": the highest a.b.c[.d] in brackets. */
            fun parse(text: String): Version? {
                if (!text.contains("Inno Setup")) return null
                var best = 0L
                var at = 0
                while (true) {
                    val r = text.indexOf('(', at)
                    if (r < 0) break
                    at = r + 1
                    val digits = text.substring(at).takeWhile { it.isDigit() || it == '.' || it == 'a' }
                    val parts = digits.replace("a", "").split(".").mapNotNull { it.toLongOrNull() }
                    if (parts.size >= 3) best = maxOf(best, v(parts[0].toInt(), parts[1].toInt(), parts[2].toInt(), if (parts.size > 3) parts[3].toInt() else 0))
                }
                if (best == 0L) return null
                val unicode = best >= v(6, 3, 0) || text.contains("(u)") || text.contains("(U)")
                return Version(best, unicode)
            }
        }
    }

    enum class Compression { Stored, Zlib, Bzip2, Lzma1, Lzma2, Unknown }

    // MARK: What's inside

    data class FileEntry(
        var destination: String, val location: Int, val languages: String, val check: String,
        val beforeInstall: String, val afterInstall: String,
    )

    data class DataEntry(
        val firstSlice: Int, val chunkOffset: Long, val fileOffset: Long, val fileSize: Long,
        val chunkSize: Long, val compressed: Boolean, val encrypted: Boolean, val callFilter: Boolean,
    )

    val version: Version
    val compression: Compression
    val files: List<FileEntry>
    val data: List<DataEntry>
    val appName: String
    private val dataOffset: Long
    private val slicesPerDisk: Int
    private val baseNames: List<String>
    /** .bin parts given by hand (picked alongside the .exe); otherwise looked for beside it. */
    var extraParts: List<File> = emptyList()
    /** The language to take where the installer holds several (GameLanguage; English when it hasn't this one). */
    var language: GameLanguage = GameLanguage.english

    init {
        val h = RandomAccessFile(file, "r")
        try {
            // Where the setup's headers and data are: a table the setup program carries as a
            // resource (5.1.5 on), or points to from offset 0x30.
            val table = Blob.of(file).use { loaderTable(it) } ?: throw InnoError.NotInno
            dataOffset = table.second
            h.seek(table.first)
            val stamp = ByteArray(64)
            if (h.read(stamp) != 64) throw InnoError.Incomplete
            val text = String(stamp.takeWhile { it != 0.toByte() }.toByteArray(), Charsets.UTF_8)
            val listed = Version.parse(text) ?: throw InnoError.Unsupported(text)
            // 6.5 (2025) reworked the headers again; GOG's installers are older.
            if (listed < Version.v(4, 1, 6) || listed >= Version.v(6, 5, 0)) throw InnoError.Unsupported(text)
            val main = readBlock(h)
            val second = readBlock(h)
            var lastError: Exception = InnoError.Corrupt("headers")
            var result: Array<Any>? = null
            for (candidate in listed.candidates) {
                try {
                    val r = Reader(main, candidate)
                    val header = Header.load(r)
                    val fs = loadEntries(r, header)
                    val d = Reader(second, candidate)
                    val entries = (0 until header.counts[DATA]).map { loadData(d, header.compression) }
                    if (!d.atEnd) throw InnoError.Corrupt("data entries")
                    if (!fs.all { it.location < entries.size || it.location.toLong() and 0xFFFFFFFFL == 0xFFFFFFFFL }) throw InnoError.Corrupt("locations")
                    result = arrayOf(candidate, header, fs, entries)
                    break
                } catch (e: Exception) { lastError = e }
            }
            val got = result ?: throw lastError
            version = got[0] as Version
            val header = got[1] as Header
            @Suppress("UNCHECKED_CAST")
            files = got[2] as List<FileEntry>
            @Suppress("UNCHECKED_CAST")
            data = got[3] as List<DataEntry>
            compression = header.compression
            appName = header.appName
            slicesPerDisk = maxOf(1, header.slicesPerDisk)
            baseNames = listOf(file.nameWithoutExtension, header.baseFilename).filter { it.isNotEmpty() }
        } finally { h.close() }
    }

    // MARK: Which files to write

    /** One file to write: where, and which data entries make it up (more than one for a GOG
     *  Galaxy file split into zlib-packed parts). */
    data class Planned(val path: String, val parts: List<Pair<Int, Long?>>)

    /** The files of the game itself: everything installed under the game's own folder
     *  ({app}); where the installer holds several languages, `language`'s files (English's when
     *  it has none for that one, else the one it has). */
    fun plan(): List<Planned> {
        val out = ArrayList<Planned>()
        var i = 0
        val kept = ArrayList<Pair<FileEntry, List<Pair<Int, Long?>>>>()
        while (i < files.size) {
            val f = files[i].copy()
            val start = call(f.beforeInstall, listOf("before_install", "before_install_dependency"))
            val count = start?.let { if (it.size >= 3) it[2].toIntOrNull() else 1 }
            if (start != null && count != null) {
                if (start.size >= 2 && start[1].isNotEmpty()) f.destination = start[1]
                var parts = ArrayList<Pair<Int, Long?>>()
                var j = i
                while (j < files.size && parts.size < maxOf(count, 1)) {
                    val info = call(files[j].afterInstall, listOf("after_install", "after_install_dependency"))
                    val inflated = info?.takeIf { it.size >= 3 }?.get(2)?.toLongOrNull() ?: break
                    parts.add(files[j].location to inflated)
                    j++
                }
                if (parts.isEmpty()) { parts = arrayListOf(f.location to null); j = i + 1 }
                kept += f to parts
                i = j
            } else {
                kept += f to listOf(f.location to null)
                i++
            }
        }
        // The game's own files ({app}); the installer's temporary ones are never the game's.
        val own = kept.mapNotNull { (f, parts) ->
            // A GOG part's real name may come without the {app} prefix: it's still the game's.
            val named = if (f.destination.startsWith("{")) f.destination else "{app}\\" + f.destination
            appPath(named)?.let { Triple(it, f, parts) }
        }
        val marks = own.map { (_, f, _) -> GameLanguage.all.filter { mentions(f, it) }.toSet() }
        val (named, counting, taken) = InnoSetup.language(language, marks)
        if (named.isNotEmpty()) Log.i("InnoSetup", "the game's files name ${named.map { it.code }}, their own ${counting.map { it.code }}; ${language.code} asked, ${taken?.code ?: "all"} taken")
        for ((rel, f, parts) in own) {
            if (taken != null && !wanted(f, taken)) continue
            if (!parts.all { it.first < data.size }) continue
            out += Planned(rel, parts)
        }
        return out
    }

    // MARK: Extracting

    /** Writes the game's files under `destination`, streaming: each chunk is decoded once,
     *  front to back, and nothing is held whole in memory. `progress`: the files' bytes written
     *  over all of them, 0…1 (by bytes, not chunks: a GOG installer is often one solid chunk). */
    fun extract(destination: File, progress: (Double) -> Unit = {}) {
        destination.mkdirs()
        val planned = plan()
        data class Target(val file: File, val offset: Long, val inflate: Boolean)
        val targets = HashMap<Int, MutableList<Target>>()
        val seen = HashSet<String>()
        for (p in planned.reversed()) {           // a later entry for the same path wins, as when installing
            if (p.path.lowercase() in seen) continue
            val f = destination.inside(p.path) ?: continue
            seen += p.path.lowercase()
            f.parentFile?.mkdirs()
            f.writeBytes(ByteArray(0))
            var at = 0L
            for ((loc, inflated) in p.parts) {
                targets.getOrPut(loc) { ArrayList() } += Target(f, at, inflated != null)
                at += inflated ?: 0
            }
        }
        // Chunks in the order they sit in the installer; files in each by offset.
        val chunks = HashMap<Pair<Int, Long>, MutableList<Int>>()
        for (loc in targets.keys) chunks.getOrPut(data[loc].firstSlice to data[loc].chunkOffset) { ArrayList() } += loc
        val order = chunks.keys.sortedWith(compareBy({ it.first }, { it.second }))
        val total = maxOf(1L, targets.keys.sumOf { data[it].fileSize }).toDouble()
        var done = 0L
        val slices = Slices()
        try {
            for (key in order) {
                val locs = chunks[key]!!.sortedBy { data[it].fileOffset }
                val first = data[locs[0]]
                if (first.encrypted) throw InnoError.Encrypted
                slices.seek(first.firstSlice, first.chunkOffset)
                if (!slices.read(4).contentEquals("zlb\u001a".toByteArray())) throw InnoError.Corrupt("chunk")
                val stream = ChunkStream(slices, first.chunkSize, if (first.compressed) compression else Compression.Stored)
                try {
                    var position = 0L
                    for (loc in locs) {
                        val entry = data[loc]
                        if (entry.fileOffset < position) throw InnoError.Corrupt("overlapping files")
                        stream.read(entry.fileOffset - position) { _, _ -> }
                        position = entry.fileOffset
                        if (entry.callFilter && version < Version.v(5, 2, 0)) throw InnoError.Unsupported("old call filter")
                        val sinks = targets[loc]!!.map { Sink(it.file, it.offset, it.inflate, if (entry.callFilter) version >= Version.v(5, 3, 9) else null) }
                        try {
                            stream.read(entry.fileSize) { piece, n ->
                                for (s in sinks) s.write(piece, n)
                                done += n
                                progress(done / total)
                            }
                            for (s in sinks) s.finish()
                        } finally { sinks.forEach { it.close() } }
                        position += entry.fileSize
                    }
                } finally { stream.close() }
            }
        } finally { slices.close() }
    }

    /** A slice's .bin part (any case): one given by hand, or one beside the installer. */
    fun partFile(slice: Int): File? {
        val wants = baseNames.map { sliceName(it, slice, slicesPerDisk).lowercase() }
        extraParts.firstOrNull { it.name.lowercase() in wants }?.let { return it }
        val names = file.absoluteFile.parentFile?.list()?.toList() ?: emptyList()
        for (want in wants) names.firstOrNull { it.lowercase() == want }?.let { return File(file.absoluteFile.parentFile, it) }
        return null
    }

    /** The data, as one stream across the installer or its .bin parts. */
    private inner class Slices {
        var handle: RandomAccessFile? = null
        var current = -1
        var size = 0L
        var position = 0L

        fun close() { runCatching { handle?.close() }; handle = null }

        fun open(slice: Int) {
            if (slice == current && handle != null) return
            close()
            if (dataOffset != 0L) {
                if (slice != 0) throw InnoError.Corrupt("slice")
                val h = RandomAccessFile(file, "r")
                size = h.length(); handle = h; current = 0
                return
            }
            val part = partFile(slice) ?: throw InnoError.MissingPart(sliceName(baseNames[0], slice, slicesPerDisk))
            val h = RandomAccessFile(part, "r")
            val fileSize = h.length()
            val head = ByteArray(12)
            if (h.read(head) != 12 || !head.copyOf(5).contentEquals("idska".toByteArray())) { h.close(); throw InnoError.Corrupt("part") }
            size = Blob.le(head, 8, 4)
            if (size > fileSize) { h.close(); throw InnoError.Incomplete }
            position = 12
            handle = h; current = slice
        }

        fun seek(slice: Int, offset: Long) {
            open(slice)
            val at = offset + dataOffset
            if (at > size) throw InnoError.Incomplete
            handle!!.seek(at); position = at
        }

        /** Up to `count` bytes, moving to the next part at a part's end. */
        fun read(count: Int): ByteArray {
            val out = ByteArray(count)
            var got = 0
            while (got < count) {
                if (position >= size) {
                    if (dataOffset != 0L) break
                    open(current + 1)
                }
                val n = minOf((count - got).toLong(), size - position).toInt()
                val r = handle!!.read(out, got, n)
                if (r <= 0) throw InnoError.Incomplete
                got += r; position += r
            }
            return if (got == count) out else out.copyOf(got)
        }
    }

    /** One chunk's bytes decoded, read front to back. */
    private inner class ChunkStream(val slices: Slices, size: Long, method: Compression) {
        var left = size
        val decoder: Decoder?
        var buffer = ByteArray(0)
        var length = 0
        var used = 0
        var ended = false

        init {
            decoder = when (method) {
                Compression.Stored -> null
                Compression.Zlib -> Decoder(Decoder.ZLIB, null)
                Compression.Lzma1 -> { val p = slices.read(5); left -= 5; Decoder(Decoder.LZMA1, p) }
                Compression.Lzma2 -> { val p = slices.read(1); left -= 1; Decoder(Decoder.LZMA2, p) }
                else -> throw InnoError.Unsupported("compression")
            }
        }

        fun close() { decoder?.close() }

        /** More decoded bytes into `buffer`; false at the end. */
        private fun fill(): Boolean {
            while (used == length) {
                if (ended) return false
                used = 0
                val input = if (left > 0) slices.read(minOf(left, 256L shl 10).toInt()) else ByteArray(0)
                left -= input.size
                if (decoder == null) {
                    if (input.isEmpty()) return false
                    buffer = input; length = input.size
                    return true
                }
                val (out, end) = decoder.decode(input, input.size)
                buffer = out; length = out.size
                if (end) ended = true
                if (out.isEmpty() && input.isEmpty() && left == 0L) return false
            }
            return true
        }

        fun read(n: Long, sink: (ByteArray, Int) -> Unit) {
            var want = n
            while (want > 0) {
                if (!fill()) throw InnoError.Incomplete
                val take = minOf((length - used).toLong(), want).toInt()
                sink(if (used == 0 && take == buffer.size) buffer else buffer.copyOfRange(used, used + take), take)
                used += take; want -= take
            }
        }
    }

    /** Where one data entry's bytes go: a file, at an offset (a GOG part), through zlib (GOG
     *  parts) or Inno's call-address filter (programs). */
    private class Sink(file: File, offset: Long, inflate: Boolean, flip: Boolean?) {
        val handle = RandomAccessFile(file, "rw").also { it.seek(offset) }
        val inflater = if (inflate) Decoder(Decoder.ZLIB, null) else null
        val filter = flip?.let { CallFilter(it) }

        fun write(piece: ByteArray, n: Int) {
            var bytes = piece; var len = n
            if (filter != null) { bytes = filter.decode(piece, n); len = bytes.size }
            if (inflater != null) {
                val (out, _) = inflater.decode(bytes, len)
                if (out.isNotEmpty()) handle.write(out)
            } else handle.write(bytes, 0, len)
        }

        fun finish() {
            filter?.flush()?.takeIf { it.isNotEmpty() }?.let { handle.write(it) }
            if (inflater != null) { val (out, _) = inflater.decode(ByteArray(0), 0); if (out.isNotEmpty()) handle.write(out) }
        }

        fun close() { runCatching { handle.close() }; inflater?.close() }
    }

    /** Inno Setup 5.2+'s filter for programs: CALL/JMP targets were stored relative to make
     *  them pack better; this puts them back. */
    class CallFilter(val flip: Boolean) {
        var offset = 0L
        private val held = ArrayList<Byte>(4)
        private var pendingAddress = false

        fun decode(input: ByteArray, n: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(n + 4)
            for (k in 0 until n) {
                val b = input[k]
                offset = (offset + 1) and 0xFFFFFFFFL
                if (held.isNotEmpty() || pendingAddress) {
                    held += b
                    if (held.size == 4) { out.write(transform(held.toByteArray())); held.clear(); pendingAddress = false }
                    continue
                }
                out.write(b.toInt())
                val u = b.toInt() and 0xFF
                if (u == 0xe8 || u == 0xe9) {
                    val left = 0x10000 - ((offset - 1) % 0x10000)
                    if (left >= 5) pendingAddress = true
                }
            }
            return out.toByteArray()
        }

        fun flush(): ByteArray { val r = held.toByteArray(); held.clear(); pendingAddress = false; return r }

        private fun transform(a: ByteArray): ByteArray {
            val b = a.copyOf()
            val top = b[3].toInt() and 0xFF
            if (top != 0x00 && top != 0xff) return b
            val addr = offset and 0xffffff
            var rel = (b[0].toLong() and 0xFF) or ((b[1].toLong() and 0xFF) shl 8) or ((b[2].toLong() and 0xFF) shl 16)
            rel = (rel - addr) and 0xFFFFFFFFL
            b[0] = (rel and 0xff).toByte(); b[1] = (rel shr 8 and 0xff).toByte(); b[2] = (rel shr 16 and 0xff).toByte()
            if (flip && rel and 0x800000L != 0L) b[3] = (b[3].toInt().inv()).toByte()
            return b
        }
    }

    /** LZMA1, LZMA2 or zlib, through the C decoders (Vendor/Decode). */
    class Decoder(kind: Int, props: ByteArray?) : AutoCloseable {
        private var d: Long = PCDecode.create(kind, props).also { if (it == 0L) throw InnoError.Corrupt("decoder") }
        private val out = ByteArray(1 shl 20)
        private val counts = IntArray(2)

        /** Everything `input` decodes to; whether the stream ended. */
        fun decode(input: ByteArray, n: Int): Pair<ByteArray, Boolean> {
            val result = java.io.ByteArrayOutputStream()
            var ended = false
            var at = 0
            while (true) {
                val r = PCDecode.run(d, if (n > 0) input else null, at, n - at, out, counts)
                if (r < 0) throw InnoError.Corrupt("compressed data")
                val used = counts[0]; val wrote = counts[1]
                at += used
                if (wrote > 0) result.write(out, 0, wrote)
                if (r == 1) { ended = true; break }
                // Done when the input is used and the output didn't fill (nothing left buffered).
                if (at >= n && wrote < out.size) break
                if (used == 0 && wrote == 0) break
            }
            return result.toByteArray() to ended
        }

        override fun close() { if (d != 0L) { PCDecode.free(d); d = 0 } }

        companion object { const val LZMA1 = 1; const val LZMA2 = 2; const val ZLIB = 3 }
    }

    // MARK: Reading the headers' fields

    private class Reader(val d: ByteArray, val version: Version) {
        var at = 0
        val atEnd: Boolean get() = at == d.size

        fun skip(n: Int) { if (n < 0 || at + n > d.size) throw InnoError.Corrupt("short header"); at += n }
        fun u8(): Int { skip(1); return d[at - 1].toInt() and 0xFF }
        fun u32(): Long { skip(4); return Blob.le(d, at - 4, 4) }
        fun u64(): Long { val lo = u32(); return lo or (u32() shl 32) }
        /** A count, sanity-checked so a wrong version guess fails fast. */
        fun count(): Int { val n = u32(); if (n >= 1_000_000) throw InnoError.Corrupt("count"); return n.toInt() }
        /** A length-prefixed string: UTF-16 in Unicode builds, Windows-1252 before. */
        fun string(): String {
            val n = u32()
            if (n > d.size - at) throw InnoError.Corrupt("string")
            val s = String(d, at, n.toInt(), if (version.unicode) Charsets.UTF_16LE else charset("windows-1252"))
            at += n.toInt()
            return s
        }
        fun skipStrings(n: Int) { repeat(n) { val len = u32(); if (len > Int.MAX_VALUE) throw InnoError.Corrupt("string"); skip(len.toInt()) } }
        /** A set of `count` flags, one bit each; three bytes are padded to four. */
        fun flags(count: Int): BooleanArray {
            val bytes = (count + 7) / 8
            skip(bytes)
            val raw = d.copyOfRange(at - bytes, at)
            if (bytes == 3) skip(1)
            return BooleanArray(count) { (raw[it / 8].toInt() and (1 shl (it % 8))) != 0 }
        }
    }

    /** The setup's main header: only what the rest needs is kept. */
    private class Header {
        var appName = ""; var baseFilename = ""
        val counts = IntArray(16)
        var compression = Compression.Lzma1
        var encryptionUsed = false
        var slicesPerDisk = 1

        companion object {
            fun load(r: Reader): Header {
                val v = r.version
                val h = Header()
                h.appName = r.string()
                r.skipStrings(5)
                if (v >= Version.v(5, 1, 13)) r.skipStrings(1)
                r.skipStrings(5)
                h.baseFilename = r.string()
                if (v < Version.v(5, 2, 5)) r.skipStrings(3)
                r.skipStrings(4)
                r.skipStrings(2)
                r.skipStrings(1)
                if (v < Version.v(5, 2, 5)) r.skipStrings(1)
                if (v >= Version.v(4, 2, 4)) r.skipStrings(4)
                if (v >= Version.v(5, 3, 8)) r.skipStrings(1)
                if (v >= Version.v(5, 3, 10)) r.skipStrings(1)
                if (v >= Version.v(5, 5, 0)) r.skipStrings(1)
                if (v >= Version.v(5, 5, 6)) r.skipStrings(1)
                if (v >= Version.v(5, 6, 1)) r.skipStrings(2)
                if (v >= Version.v(6, 3, 0)) r.skipStrings(2)
                if (v >= Version.v(6, 4, 2)) r.skipStrings(1)
                if (v >= Version.v(5, 2, 5)) r.skipStrings(3)
                if (v >= Version.v(5, 2, 1) && v < Version.v(5, 3, 10)) r.skipStrings(1)
                if (v >= Version.v(5, 2, 5)) r.skipStrings(1)
                if (!v.unicode) r.skip(32)
                h.counts[LANGUAGES] = r.count()
                if (v >= Version.v(4, 2, 1)) h.counts[MESSAGES] = r.count()
                if (v >= Version.v(4, 1, 0)) h.counts[PERMISSIONS] = r.count()
                for (k in TYPES..UNINSTALL_RUNS) h.counts[k] = r.count()
                r.skip(20)
                if (v < Version.v(6, 4, 0, 1)) r.skip(8)
                if (v < Version.v(5, 5, 7)) r.skip(4)
                if (v < Version.v(5, 0, 4)) r.skip(4)
                if (v >= Version.v(6, 0, 0)) r.skip(1 + 4 + 4)
                if (v >= Version.v(5, 5, 7)) r.skip(1)
                when {
                    v >= Version.v(6, 4, 0) -> r.skip(4)
                    v >= Version.v(5, 3, 9) -> r.skip(20)
                    v >= Version.v(4, 2, 0) -> r.skip(16)
                    else -> r.skip(4)
                }
                if (v >= Version.v(6, 4, 0)) r.skip(44) else if (v >= Version.v(4, 2, 2)) r.skip(8)
                r.skip(8)
                h.slicesPerDisk = r.u32().toInt()
                if (v < Version.v(5, 0, 0)) r.skip(1)
                r.skip(1)
                if (v < Version.v(5, 0, 0)) r.skip(1)
                r.skip(1)
                r.skip(1)
                if (v >= Version.v(5, 7, 0)) r.skip(1)
                if (v >= Version.v(4, 0, 10)) r.skip(2)
                val method = r.u8()
                val methods = when {
                    v >= Version.v(5, 3, 9) -> listOf(Compression.Stored, Compression.Zlib, Compression.Bzip2, Compression.Lzma1, Compression.Lzma2)
                    v >= Version.v(4, 2, 6) -> listOf(Compression.Stored, Compression.Zlib, Compression.Bzip2, Compression.Lzma1)
                    v >= Version.v(4, 2, 5) -> listOf(Compression.Stored, Compression.Bzip2, Compression.Lzma1)
                    else -> listOf(Compression.Zlib, Compression.Bzip2, Compression.Lzma1)
                }
                h.compression = methods.getOrElse(method) { Compression.Unknown }
                if (v < Version.v(6, 3, 0) && v >= Version.v(5, 1, 0)) r.skip(2)
                if (v >= Version.v(5, 2, 1) && v < Version.v(5, 3, 10)) r.skip(8)
                if (v >= Version.v(5, 3, 3)) r.skip(2)
                if (v >= Version.v(5, 5, 0)) r.skip(8) else if (v >= Version.v(5, 3, 6)) r.skip(4)
                if (v.eq(Version.v(5, 3, 10, 1)) || v.eq(Version.v(5, 4, 2, 1)) || v.eq(Version.v(5, 5, 0, 1))) r.skip(1)
                // The option flags: their number depends on the version; one matters here.
                val flags = ArrayList<String>()
                flags += "DisableStartupPrompt"
                if (v < Version.v(5, 3, 10)) flags += "Uninstallable"
                flags += "CreateAppDir"
                if (v < Version.v(5, 3, 3)) flags += "DisableDirPage"
                if (v < Version.v(5, 3, 3)) flags += "DisableProgramGroupPage"
                flags += listOf("AllowNoIcons", "AlwaysRestart", "AlwaysUsePersonalGroup")
                if (v < Version.v(6, 4, 0, 1)) flags += listOf("WindowVisible", "WindowShowCaption", "WindowResizable", "WindowStartMaximized")
                flags += "EnableDirDoesntExistWarning"
                if (v < Version.v(4, 1, 2)) flags += "DisableAppendDir"
                flags += listOf("Password", "AllowRootDirectory", "DisableFinishedPage")
                if (v < Version.v(5, 6, 1)) flags += "ChangesAssociations"
                if (v < Version.v(5, 3, 8)) flags += "CreateUninstallRegKey"
                flags += "UsePreviousAppDir"
                if (v < Version.v(6, 4, 0, 1)) flags += "BackColorHorizontal"
                flags += listOf("UsePreviousGroup", "UpdateUninstallLogAppName", "UsePreviousSetupType",
                    "DisableReadyMemo", "AlwaysShowComponentsList", "FlatComponentsList", "ShowComponentSizes",
                    "UsePreviousTasks", "DisableReadyPage", "AlwaysShowDirOnReadyPage", "AlwaysShowGroupOnReadyPage")
                if (v < Version.v(4, 1, 5)) flags += "BzipUsed"
                flags += listOf("AllowUNCPath", "UserInfoPage", "UsePreviousUserInfo", "UninstallRestartComputer",
                    "RestartIfNeededByRun", "ShowTasksTreeLines")
                if (v < Version.v(4, 0, 10)) flags += "ShowLanguageDialog"
                if (v >= Version.v(4, 0, 1) && v < Version.v(4, 0, 10)) flags += "DetectLanguageUsingLocale"
                if (v >= Version.v(4, 0, 9)) flags += "AllowCancelDuringInstall"
                if (v >= Version.v(4, 1, 3)) flags += "WizardImageStretch"
                if (v >= Version.v(4, 1, 8)) flags += listOf("AppendDefaultDirName", "AppendDefaultGroupName")
                if (v >= Version.v(4, 2, 2)) flags += "EncryptionUsed"
                if (v >= Version.v(5, 0, 4) && v < Version.v(5, 6, 1)) flags += "ChangesEnvironment"
                if (v >= Version.v(5, 1, 7) && !v.unicode) flags += "ShowUndisplayableLanguages"
                if (v >= Version.v(5, 1, 13)) flags += "SetupLogging"
                if (v >= Version.v(5, 2, 1)) flags += "SignedUninstaller"
                if (v >= Version.v(5, 3, 8)) flags += "UsePreviousLanguage"
                if (v >= Version.v(5, 3, 9)) flags += "DisableWelcomePage"
                if (v >= Version.v(5, 5, 0)) flags += listOf("CloseApplications", "RestartApplications", "AllowNetworkDrive")
                if (v >= Version.v(5, 5, 7)) flags += "ForceCloseApplications"
                if (v >= Version.v(6, 0, 0)) flags += listOf("AppNameHasConsts", "UsePreviousPrivileges", "WizardResizable")
                if (v >= Version.v(6, 3, 0)) flags += "UninstallLogging"
                val set = r.flags(flags.size)
                flags.indexOf("EncryptionUsed").takeIf { it >= 0 }?.let { h.encryptionUsed = set[it] }
                return h
            }
        }
    }

    companion object {
        private const val LANGUAGES = 0; private const val MESSAGES = 1; private const val PERMISSIONS = 2
        private const val TYPES = 3; private const val COMPONENTS = 4; private const val TASKS = 5
        private const val DIRECTORIES = 6; private const val FILES = 7; private const val DATA = 8
        private const val ICONS = 9; private const val INI = 10; private const val REGISTRY = 11
        private const val DELETES = 12; private const val UNINSTALL_DELETES = 13; private const val RUNS = 14
        private const val UNINSTALL_RUNS = 15

        private val loaderMagics: List<Pair<ByteArray, Long>> = listOf(
            magic("rDlPtS02", 0x87, 0x65, 0x56, 0x78) to Version.v(1, 2, 10),
            magic("rDlPtS04", 0x87, 0x65, 0x56, 0x78) to Version.v(4, 0, 0),
            magic("rDlPtS05", 0x87, 0x65, 0x56, 0x78) to Version.v(4, 0, 3),
            magic("rDlPtS06", 0x87, 0x65, 0x56, 0x78) to Version.v(4, 0, 10),
            magic("rDlPtS07", 0x87, 0x65, 0x56, 0x78) to Version.v(4, 1, 6),
            magic("rDlPtS", 0xcd, 0xe6, 0xd7, 0x7b, 0x0b, 0x2a) to Version.v(5, 1, 5),
            magic("nS5W7dT", 0x83, 0xaa, 0x1b, 0x0f, 0x6a) to Version.v(5, 1, 5),
        )

        private fun magic(s: String, vararg tail: Int): ByteArray = s.toByteArray() + tail.map { it.toByte() }.toByteArray()

        /** Whether a file's bytes rule out an Inno Setup installer: a program a game runs (KQ7's
         *  SIERRA.EXE, its INSTALL.EXE), never a setup to open. A file that can't be read isn't
         *  ruled out: the import's own reading decides. */
        fun ruledOut(source: DiscImage.Source): Boolean {
            val h = try { source.open() } catch (e: Exception) { return false }
            return h.use { runCatching { loaderTable(it) == null }.getOrDefault(true) }
        }

        private fun readAt(h: Blob, at: Long, n: Int): ByteArray? {
            if (at < 0 || n < 0 || at + n > h.size) return null
            return h.read(at, n).takeIf { it.size == n }
        }

        /** (header offset, data offset). */
        private fun loaderTable(h: Blob): Pair<Long, Long>? {
            val size = h.size
            // Before 5.1.5: "Inno" at 0x30, then the table's offset and its complement.
            readAt(h, 0x30, 12)?.let { old ->
                if (Blob.le(old, 0, 4) == 0x6f6e6e49L && Blob.le(old, 4, 4) == (Blob.le(old, 8, 4).inv() and 0xFFFFFFFFL)) {
                    table(h, Blob.le(old, 4, 4), size)?.let { return it }
                }
            }
            // 5.1.5 on: resource 11111 of type RCDATA in the setup program.
            peResource(h, 11111, 10)?.let { at -> table(h, at, size)?.let { return it } }
            return null
        }

        private fun table(h: Blob, at: Long, size: Long): Pair<Long, Long>? {
            if (at + 64 > size) return null
            val b = readAt(h, at, 64) ?: return null
            val known = loaderMagics.firstOrNull { b.copyOf(12).contentEquals(it.first.copyOf(12)) } ?: return null
            val v = known.second
            // Revision 2 (Inno Setup 6.5 on) widened the offsets to 64 bits.
            if (v >= Version.v(5, 1, 5) && Blob.le(b, 12, 4) >= 2) {
                val header = Blob.le(b, 40, 8); val data = Blob.le(b, 48, 8)
                return if (header > 0 && header < size && data < size) header to data else null
            }
            var i = 12
            if (v >= Version.v(5, 1, 5)) i += 4
            i += 4; i += 4
            if (v < Version.v(4, 1, 6)) i += 4
            i += 8
            if (v < Version.v(4, 0, 0)) i += 4
            val header = Blob.le(b, i, 4); val data = Blob.le(b, i + 4, 4)
            return if (header > 0 && header < size && data < size) header to data else null
        }

        /** A resource's file offset in a PE program: type → name → first language. */
        private fun peResource(h: Blob, name: Long, type: Long): Long? {
            val mz = readAt(h, 0, 64) ?: return null
            if (Blob.le(mz, 0, 2) != 0x5a4dL) return null
            val pe = Blob.le(mz, 0x3c, 4)
            val coff = readAt(h, pe, 24) ?: return null
            if (Blob.le(coff, 0, 4) != 0x4550L) return null
            val sections = Blob.le(coff, 6, 2).toInt()
            val optionalSize = Blob.le(coff, 20, 2)
            val optionalAt = pe + 24
            val opt = readAt(h, optionalAt, optionalSize.toInt()) ?: return null
            if (opt.size < 2) return null
            val dirsAt = if (Blob.le(opt, 0, 2) == 0x20bL) 108 else 92
            if (opt.size < dirsAt + 4 + 24 || Blob.le(opt, dirsAt, 4) < 3) return null
            val rsrcVA = Blob.le(opt, dirsAt + 4 + 16, 4)
            if (rsrcVA == 0L) return null
            val tbl = readAt(h, optionalAt + optionalSize, sections * 40) ?: return null
            fun fileOffset(va: Long): Long? {
                for (s in 0 until sections) {
                    val vsize = Blob.le(tbl, s * 40 + 8, 4); val vaddr = Blob.le(tbl, s * 40 + 12, 4); val raw = Blob.le(tbl, s * 40 + 20, 4)
                    if (va >= vaddr && va < vaddr + maxOf(vsize, 1)) return va - vaddr + raw
                }
                return null
            }
            val root = fileOffset(rsrcVA) ?: return null
            fun entry(dir: Long, id: Long?): Long? {
                val head = readAt(h, dir, 16) ?: return null
                val named = Blob.le(head, 12, 2).toInt(); val ids = Blob.le(head, 14, 2).toInt()
                if (named + ids == 0) return null
                val list = readAt(h, dir + 16, (named + ids) * 8) ?: return null
                if (id == null) return Blob.le(list, 4, 4)
                for (k in named until named + ids) if (Blob.le(list, k * 8, 4) == id) return Blob.le(list, k * 8 + 4, 4)
                return null
            }
            val t = entry(root, type) ?: return null
            if (t and 0x80000000L == 0L) return null
            val n = entry(root + (t and 0x7fffffffL), name) ?: return null
            if (n and 0x80000000L == 0L) return null
            val l = entry(root + (n and 0x7fffffffL), null) ?: return null
            if (l and 0x80000000L != 0L) return null
            val leaf = readAt(h, root + l, 8) ?: return null
            return fileOffset(Blob.le(leaf, 0, 4))
        }

        private fun crc(b: ByteArray, off: Int, n: Int): Long = PCDecode.crc32(0, b, off, n).toLong() and 0xFFFFFFFFL

        /** One compressed header block: CRC, size, a compressed flag, then the size in 4 KB
         *  pieces each led by its own CRC; LZMA inside. */
        private fun readBlock(h: RandomAccessFile): ByteArray {
            val head = ByteArray(9)
            if (h.read(head) != 9) throw InnoError.Incomplete
            if (crc(head, 4, 5) != Blob.le(head, 0, 4)) throw InnoError.Corrupt("block header")
            val stored = Blob.le(head, 4, 4)
            val compressed = head[8].toInt() != 0
            if (stored >= 256L shl 20) throw InnoError.Corrupt("block size")
            val raw = ByteArray(stored.toInt())
            if (h.read(raw) != raw.size) throw InnoError.Incomplete
            val body = java.io.ByteArrayOutputStream(raw.size)
            var at = 0
            while (at < raw.size) {
                if (at + 4 >= raw.size) throw InnoError.Corrupt("block")
                val n = minOf(4096, raw.size - at - 4)
                if (crc(raw, at + 4, n) != Blob.le(raw, at, 4)) throw InnoError.Corrupt("block CRC")
                body.write(raw, at + 4, n)
                at += 4 + n
            }
            val b = body.toByteArray()
            if (!compressed) return b
            if (b.size <= 5) throw InnoError.Corrupt("block")
            return Decoder(Decoder.LZMA1, b.copyOf(5)).use { it.decode(b.copyOfRange(5, b.size), b.size - 5).first }
        }

        /** Everything between the main header and the data entries, read in order (each kind's
         *  size depends on the version); the file entries are kept. */
        private fun loadEntries(r: Reader, h: Header): List<FileEntry> {
            val v = r.version
            fun winver() = r.skip(20)
            fun condition(): Array<String> {
                r.skipStrings(2)
                val languages = if (v >= Version.v(4, 0, 1)) r.string() else ""
                val check = r.string()
                var after = ""; var before = ""
                if (v >= Version.v(4, 1, 0)) { after = r.string(); before = r.string() }
                return arrayOf(languages, check, after, before)
            }
            repeat(h.counts[LANGUAGES]) {
                r.skipStrings(2)
                if (v.eq(Version.v(5, 5, 7, 1))) r.skipStrings(1)
                r.skipStrings(5)
                if (v >= Version.v(4, 0, 1)) r.skipStrings(3)
                r.skip(4)
                if (v >= Version.v(4, 2, 2) && (!v.unicode || v < Version.v(5, 3, 0))) r.skip(4)
                r.skip(4)
                if (v < Version.v(4, 1, 0)) r.skip(4)
                r.skip(12)
                if (v.eq(Version.v(5, 5, 7, 1))) r.skip(4)
                if (v >= Version.v(5, 2, 3)) r.skip(1)
            }
            repeat(h.counts[MESSAGES]) { r.skipStrings(2); r.skip(4) }
            repeat(h.counts[PERMISSIONS]) { r.skipStrings(1) }
            repeat(h.counts[TYPES]) {
                r.skipStrings(2)
                if (v >= Version.v(4, 0, 1)) r.skipStrings(1)
                r.skipStrings(1)
                winver()
                r.flags(1)
                if (v >= Version.v(4, 0, 3)) r.skip(1)
                r.skip(8)
            }
            repeat(h.counts[COMPONENTS]) {
                r.skipStrings(3)
                if (v >= Version.v(4, 0, 1)) r.skipStrings(1)
                r.skipStrings(1)
                r.skip(8 + 4 + 1)
                winver()
                r.flags(if (v >= Version.v(4, 2, 3)) 5 else 4)
                r.skip(8)
            }
            repeat(h.counts[TASKS]) {
                r.skipStrings(4)
                if (v >= Version.v(4, 0, 1)) r.skipStrings(1)
                r.skipStrings(1)
                r.skip(4 + 1)
                winver()
                r.flags(if (v >= Version.v(4, 2, 3)) 5 else 4)
            }
            repeat(h.counts[DIRECTORIES]) {
                r.skipStrings(1)
                condition()
                if (v >= Version.v(4, 0, 11) && v < Version.v(4, 1, 0)) r.skipStrings(1)
                r.skip(4)
                winver()
                if (v >= Version.v(4, 1, 0)) r.skip(2)
                r.flags(if (v >= Version.v(5, 2, 0)) 5 else 3)
            }
            val files = ArrayList<FileEntry>()
            repeat(h.counts[FILES]) {
                r.skipStrings(1)
                val destination = r.string()
                r.skipStrings(1)
                if (v >= Version.v(5, 2, 5)) r.skipStrings(1)
                val c = condition()
                winver()
                val location = r.u32().toInt()
                r.skip(4 + 8)
                if (v >= Version.v(4, 1, 0)) r.skip(2)
                var n = 20
                if (v >= Version.v(4, 0, 5)) n += 1
                if (v >= Version.v(4, 1, 8)) n += 1
                if (v >= Version.v(4, 2, 1)) n += 1
                if (v >= Version.v(4, 2, 5)) n += 1
                if (v >= Version.v(5, 0, 3)) n += 1
                if (v >= Version.v(5, 1, 0)) n += 1
                if (v >= Version.v(5, 1, 2)) n += 2
                if (v >= Version.v(5, 2, 0)) n += 3
                if (v >= Version.v(5, 2, 5)) n += 1
                r.flags(n)
                r.skip(1)
                files += FileEntry(destination, location, c[0], c[1], c[3], c[2])
            }
            repeat(h.counts[ICONS]) {
                r.skipStrings(6)
                condition()
                if (v >= Version.v(5, 3, 5)) r.skipStrings(1)
                if (v >= Version.v(6, 1, 0)) r.skip(16)
                winver()
                r.skip(4 + 4 + 1 + 2)
                var n = 3
                if (v >= Version.v(5, 0, 3) && v < Version.v(6, 3, 0)) n += 1
                if (v >= Version.v(5, 4, 2)) n += 1
                if (v >= Version.v(5, 5, 0)) n += 1
                if (v >= Version.v(6, 1, 0)) n += 1
                r.flags(n)
            }
            repeat(h.counts[INI]) { r.skipStrings(4); condition(); winver(); r.flags(5) }
            repeat(h.counts[REGISTRY]) {
                r.skipStrings(3)
                condition()
                if (v >= Version.v(4, 0, 11) && v < Version.v(4, 1, 0)) r.skipStrings(1)
                winver()
                r.skip(4)
                if (v >= Version.v(4, 1, 0)) r.skip(2)
                r.skip(1)
                r.flags(if (v >= Version.v(5, 1, 0)) 12 else 10)
            }
            repeat(h.counts[DELETES] + h.counts[UNINSTALL_DELETES]) { r.skipStrings(1); condition(); winver(); r.skip(1) }
            repeat(h.counts[RUNS] + h.counts[UNINSTALL_RUNS]) {
                r.skipStrings(5)
                if (v >= Version.v(5, 1, 13)) r.skipStrings(1)
                r.skipStrings(1)
                condition()
                winver()
                r.skip(4 + 1)
                var n = 7
                if (v >= Version.v(5, 1, 10)) n += 2
                if (v >= Version.v(5, 2, 0)) n += 1
                if (v >= Version.v(6, 1, 0)) n += 1
                if (v >= Version.v(6, 3, 0)) n += 1
                r.flags(n)
            }
            // Wizard images, small images, then the decompressor and decryption DLLs.
            repeat(2) {
                val count = if (v >= Version.v(5, 6, 0)) r.u32().toInt() else 1
                r.skipStrings(count)
            }
            if (h.compression == Compression.Bzip2 || (h.compression == Compression.Zlib && v >= Version.v(4, 2, 6))) r.skipStrings(1)
            if (h.encryptionUsed && v < Version.v(6, 4, 0)) r.skipStrings(1)
            // A clean read ends exactly at the block's end: that's how a version guess is proved.
            if (!r.atEnd) throw InnoError.Corrupt("main header")
            return files
        }

        private fun loadData(r: Reader, compression: Compression): DataEntry {
            val v = r.version
            val first = r.u32().toInt()
            r.u32()
            val chunkOffset = r.u32()
            val fileOffset = if (v >= Version.v(4, 0, 1)) r.u64() else 0L
            val fileSize = r.u64()
            val chunkSize = r.u64()
            when {
                v >= Version.v(6, 4, 0) -> r.skip(32)
                v >= Version.v(5, 3, 9) -> r.skip(20)
                v >= Version.v(4, 2, 0) -> r.skip(16)
                else -> r.skip(4)
            }
            r.skip(8 + 8)
            val names = ArrayList(listOf("VersionInfoValid", "VersionInfoNotValid"))
            // 6.4.3 trimmed the set to five and dropped the signing mode (issrc's Shared.Struct.pas).
            if (v >= Version.v(6, 4, 3)) {
                names.clear(); names += listOf("VersionInfoValid", "TimeStampInUTC", "CallInstructionOptimized", "ChunkEncrypted", "ChunkCompressed")
            } else {
                if (v >= Version.v(4, 0, 10)) names += "TimeStampInUTC"
                if (v >= Version.v(4, 1, 0)) names += "IsUninstallerExe"
                if (v >= Version.v(4, 1, 8)) names += "CallInstructionOptimized"
                if (v >= Version.v(4, 2, 0)) names += "Touch"
                if (v >= Version.v(4, 2, 2)) names += "ChunkEncrypted"
                if (v >= Version.v(4, 2, 5)) names += "ChunkCompressed"
                if (v >= Version.v(5, 1, 13)) names += "SolidBreak"
                if (v >= Version.v(5, 5, 7) && v < Version.v(6, 3, 0)) names += listOf("Sign", "SignOnce")
            }
            val set = r.flags(names.size)
            if (v >= Version.v(6, 3, 0) && v < Version.v(6, 4, 3)) r.skip(1)
            fun has(n: String) = names.indexOf(n).let { it >= 0 && set[it] }
            return DataEntry(first, chunkOffset, fileOffset, fileSize, chunkSize,
                compressed = v < Version.v(4, 2, 5) || has("ChunkCompressed"),
                encrypted = has("ChunkEncrypted"), callFilter = has("CallInstructionOptimized"))
        }

        fun sliceName(base: String, slice: Int, perDisk: Int): String =
            if (perDisk <= 1) "$base-${slice + 1}.bin" else "$base-${slice / perDisk + 1}${('a' + slice % perDisk)}.bin"

        /** "{app}\DATA\Resource.map" → "DATA/Resource.map"; anything installed elsewhere
         *  (Windows' folders, {tmp}) is null. */
        fun appPath(destination: String): String? {
            val d = destination.replace("\\", "/")
            if (!d.lowercase().startsWith("{app}")) return null
            val rel = d.drop(5).dropWhile { it == '/' }
            return rel.ifEmpty { null }
        }

        /** The languages a file is for: Inno's own Languages: list ("english german"), or
         *  GOG's check_if_install('en-US#de-DE#', …) list. */
        private fun languages(f: FileEntry): List<Pair<String, Boolean>> {
            val out = f.languages.split(' ', ',').filter { it.isNotEmpty() }.map { it.lowercase() to false }.toMutableList()
            call(f.check, listOf("check_if_install"))?.firstOrNull()?.let { first ->
                for (token in first.split("#")) {
                    val t = token.trim()
                    if (t.isEmpty()) continue
                    out += if (t.startsWith("!")) t.drop(1).lowercase() to true else t.lowercase() to false
                }
            }
            return out
        }
        /** The language whose files are taken, from the languages each of the game's files names
         *  (`marks`, one set a file). A language counts where a file is its own: marked for it and not
         *  for every language the files name. GOG's one-language installers mark the files every
         *  language shares with all five ('de-DE#it-IT#es-ES#fr-FR#en-US#'), so English is named in the
         *  Spanish one too; taking it dropped every Spanish file, voices and all (The Curse of Monkey
         *  Island, picked from Files, a player's report in 1.6.9). The one asked for if it counts, else
         *  English, else the first that does; when none does, the one asked for or English if any file
         *  names it; null when no file names either (every file is taken). DiscImageTest holds the cases,
         *  as iOS's disc-test does. */
        data class Language(val named: List<GameLanguage>, val counting: List<GameLanguage>, val taken: GameLanguage?)
        fun language(asked: GameLanguage, marks: List<Set<GameLanguage>>): Language {
            val named = GameLanguage.all.filter { l -> marks.any { l in it } }
            val counting = named.filter { l -> marks.any { l in it && !it.containsAll(named) } }
            val taken = listOf(asked, GameLanguage.english).firstOrNull { it in counting } ?: counting.firstOrNull()
                ?: listOf(asked, GameLanguage.english).firstOrNull { it in named }
            return Language(named, counting, taken)
        }
        /** The file names this language (GameLanguage.says: the table decides which word is which). */
        private fun mentions(f: FileEntry, l: GameLanguage) = languages(f).any { l.says(it.first) }
        /** A file is for this language: marked for none, for it, or only against others. */
        private fun wanted(f: FileEntry, language: GameLanguage): Boolean {
            val l = languages(f)
            if (l.isEmpty()) return true
            if (l.any { language.says(it.first) && !it.second }) return true
            return l.all { it.second } && l.none { language.says(it.first) }
        }

        /** The arguments of a Pascal call like before_install('abc', 'name.dat', 3). */
        fun call(code: String, names: List<String>): List<String>? {
            val s = code.trim()
            val paren = s.indexOf('(')
            if (paren < 0 || s.substring(0, paren).trim() !in names) return null
            val close = s.lastIndexOf(')')
            if (close <= paren) return null
            val args = ArrayList<String>(); val cur = StringBuilder(); var quoted = false
            var k = paren + 1
            while (k < close) {
                val ch = s[k]
                if (quoted) {
                    if (ch == '\'') {
                        if (k + 1 < close && s[k + 1] == '\'') { cur.append('\''); k++ } else quoted = false
                    } else cur.append(ch)
                } else if (ch == '\'') quoted = true
                else if (ch == ',') { args += cur.toString().trim(); cur.clear() }
                else cur.append(ch)
                k++
            }
            args += cur.toString().trim()
            return args
        }
    }
}

