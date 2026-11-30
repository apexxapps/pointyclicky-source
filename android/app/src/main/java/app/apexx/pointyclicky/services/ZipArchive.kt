// Twin: ZipArchive.swift
package app.apexx.pointyclicky.services

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.Inflater

/** A minimal ZIP reader: stored and deflated entries, no dependencies. Enough for the freeware
 *  archives on scummvm.org and for zips players hand over, and for GOG's Linux installers
 *  (.sh): a shell script with the game's zip appended, found by its end record like any
 *  self-extracting zip. The script is never run. */
class ZipArchive(val data: Blob) : AutoCloseable {
    data class Entry(
        val name: String, val method: Int, val compressedSize: Long, val uncompressedSize: Long,
        val localHeaderOffset: Long,
        val isLink: Boolean = false,      // a Unix symlink (Linux installers have a few): never written
    ) { val isDirectory: Boolean get() = name.endsWith("/") }

    sealed class ZipError(msg: String) : Exception(msg) {
        object NotAZip : ZipError("not a zip"); object Corrupt : ZipError("corrupt")
        class UnsupportedMethod(m: Int) : ZipError("method $m"); object InflateFailed : ZipError("inflate failed")
        object Incomplete : ZipError("incomplete"); object Zip64 : ZipError("zip64")
    }

    val entries: List<Entry>

    constructor(file: File) : this(Blob.of(file))

    init {
        // End of central directory: scan back for the signature.
        if (data.size < 22) throw ZipError.NotAZip
        val tailStart = maxOf(0L, data.size - 65_557)
        val tail = data.read(tailStart, (data.size - tailStart).toInt())
        var eocd = -1L
        var i = tail.size - 22
        while (i >= 0) {
            if (Blob.le(tail, i, 4) == 0x06054b50L) { eocd = tailStart + i; break }
            i--
        }
        // It starts like a zip but has no end: the download stopped short.
        if (eocd < 0) throw if (data.u32(0) == 0x04034b50L) ZipError.Incomplete else ZipError.NotAZip
        val count = data.u16(eocd + 10)
        val directorySize = data.u32(eocd + 12)
        var offset = data.u32(eocd + 16)
        // Archives over 4 GB or 65,535 files use Zip64, which this reader doesn't do.
        if (count == 0xFFFF || offset == 0xFFFF_FFFFL) throw ZipError.Zip64
        // A zip with something in front of it (a self-extractor's script) keeps its offsets from
        // its own start: the gap is where the directory really sits minus where it says it does.
        val base = eocd - directorySize - offset
        if (base < 0) throw ZipError.Corrupt
        offset += base
        val dir = data.read(offset, (eocd - offset).toInt())
        var o = 0
        val list = ArrayList<Entry>(count)
        repeat(count) {
            if (o + 46 > dir.size || Blob.le(dir, o, 4) != 0x02014b50L) throw ZipError.Corrupt
            val method = Blob.le(dir, o + 10, 2).toInt()
            val csize = Blob.le(dir, o + 20, 4)
            val usize = Blob.le(dir, o + 24, 4)
            val nameLen = Blob.le(dir, o + 28, 2).toInt()
            val extraLen = Blob.le(dir, o + 30, 2).toInt()
            val commentLen = Blob.le(dir, o + 32, 2).toInt()
            val stored = Blob.le(dir, o + 42, 4)
            if (csize == 0xFFFF_FFFFL || usize == 0xFFFF_FFFFL || stored == 0xFFFF_FFFFL) throw ZipError.Zip64
            val local = stored + base
            if (o + 46 + nameLen > dir.size || local + 30 > eocd) throw ZipError.Corrupt
            val name = String(dir, o + 46, nameLen, Charsets.UTF_8)
            val unix = Blob.le(dir, o + 4, 2).toInt() shr 8 == 3
            val mode = Blob.le(dir, o + 38, 4) shr 16
            list += Entry(name, method, csize, usize, local, isLink = unix && (mode and 0xF000L) == 0xA000L)
            o += 46 + nameLen + extraLen + commentLen
        }
        entries = list
    }

    override fun close() = data.close()

    /** Where an entry's packed bytes sit in the archive. */
    private fun range(entry: Entry): LongRange {
        val h = entry.localHeaderOffset
        if (h + 30 > data.size || data.u32(h) != 0x04034b50L) throw ZipError.Corrupt
        val start = h + 30 + data.u16(h + 26) + data.u16(h + 28)
        if (start + entry.compressedSize > data.size) throw ZipError.Corrupt
        return start until start + entry.compressedSize
    }

    fun contents(entry: Entry): ByteArray {
        val out = ByteArrayOutputStream(entry.uncompressedSize.toInt().coerceAtLeast(16))
        write(entry, out) {}
        return out.toByteArray()
    }

    /** Extract everything under `destination`, flattening a single top-level folder.
     *  `progress`: bytes written over all the files' listed sizes, 0…1. */
    fun extract(destination: File, progress: (Double) -> Unit = {}) {
        val files = entries.filter { !it.isDirectory && !it.isLink && !it.name.startsWith("__MACOSX") }
        val roots = files.map { it.name.split("/").first() }.toSet()
        val strip = if (roots.size == 1 && files.all { it.name.contains("/") }) roots.first() + "/" else ""
        val total = maxOf(1L, files.sumOf { it.uncompressedSize }).toDouble()
        var done = 0L
        for (entry in files) {
            val rel = if (entry.name.startsWith(strip)) entry.name.drop(strip.length) else entry.name
            val target = destination.inside(rel) ?: continue
            target.parentFile?.mkdirs()
            // A piece at a time (an installer's files can be hundreds of MB); writing throws on a
            // full disk instead of crashing.
            FileOutputStream(target).use { out -> write(entry, out) { done += it; progress(done / total) } }
        }
    }

    /** One entry into a file of its own (an installer inside the zip). */
    fun extract(entry: Entry, target: File, progress: (Double) -> Unit = {}) {
        target.parentFile?.mkdirs()
        var done = 0L
        FileOutputStream(target).use { out ->
            write(entry, out) { done += it; progress(done.toDouble() / maxOf(1L, entry.uncompressedSize)) }
        }
    }

    /** Streams one entry: stored bytes copied, deflate inflated, 1 MB at a time. */
    private fun write(entry: Entry, out: OutputStream, wrote: (Int) -> Unit) {
        val r = range(entry)
        when (entry.method) {
            0 -> data.copy(r.first, r.last + 1, out, wrote)
            8 -> {
                val inf = Inflater(true)        // raw deflate (Twin's mapping: `nowrap`)
                try {
                    val buf = ByteArray(1 shl 20)
                    var at = r.first
                    val end = r.last + 1
                    var written = 0L
                    var padded = false
                    while (!inf.finished()) {
                        if (inf.needsInput()) {
                            if (at >= end) {
                                // Raw deflate sometimes wants one more byte to see its end; only once.
                                if (padded) throw ZipError.InflateFailed
                                padded = true
                                inf.setInput(ByteArray(1))
                            } else {
                                val piece = data.read(at, minOf(1L shl 20, end - at).toInt())
                                at += piece.size; inf.setInput(piece)
                            }
                        }
                        val n = try { inf.inflate(buf) } catch (e: Exception) { throw ZipError.InflateFailed }
                        if (n > 0) { out.write(buf, 0, n); written += n; wrote(n) }
                        else if (inf.needsDictionary()) throw ZipError.InflateFailed
                    }
                    if (written != entry.uncompressedSize) throw ZipError.InflateFailed
                } finally { inf.end() }
            }
            else -> throw ZipError.UnsupportedMethod(entry.method)
        }
    }
}
