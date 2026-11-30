// Twin: the `Data` extensions at the foot of ZipArchive.swift (u16/u32/u64) and PkgArchive.swift
// (be16/be32/be64), and URL.inside. iOS maps a whole archive into memory (`.mappedIfSafe`);
// Android reads it through one positional file channel (an installer can pass 2 GB, a
// MappedByteBuffer's limit), so every archive reader here takes a Blob.
package app.apexx.pointyclicky.services

import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Bytes to read at any offset: a file (never all in memory) or a byte array. */
abstract class Blob : Closeable {
    abstract val size: Long
    /** `n` bytes at `at` (fewer only past the end). */
    abstract fun read(at: Long, n: Int): ByteArray
    override fun close() {}

    fun u8(i: Long): Int = read(i, 1)[0].toInt() and 0xFF
    fun u16(i: Long): Int { val b = read(i, 2); return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) }
    fun u32(i: Long): Long { val b = read(i, 4); return le(b, 0, 4) }
    fun u64(i: Long): Long { val b = read(i, 8); return le(b, 0, 8) }
    fun be16(i: Long): Int { val b = read(i, 2); return ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF) }
    fun be32(i: Long): Long { val b = read(i, 4); return (0 until 4).fold(0L) { a, k -> (a shl 8) or (b[k].toLong() and 0xFF) } }
    fun be64(i: Long): Long { val b = read(i, 8); return (0 until 8).fold(0L) { a, k -> (a shl 8) or (b[k].toLong() and 0xFF) } }

    /** Copies `[from, to)` to `out` in 8 MB pieces; `wrote` hears each piece's size. */
    fun copy(from: Long, to: Long, out: OutputStream, wrote: (Int) -> Unit = {}) {
        var at = from
        while (at < to) {
            val n = minOf(8L shl 20, to - at).toInt()
            out.write(read(at, n)); wrote(n); at += n
        }
    }

    companion object {
        fun of(file: File): Blob = FileBlob(file)
        fun of(bytes: ByteArray): Blob = ArrayBlob(bytes)
        fun le(b: ByteArray, o: Int, n: Int): Long = (0 until n).fold(0L) { a, k -> a or ((b[o + k].toLong() and 0xFF) shl (8 * k)) }
    }
}

private class FileBlob(file: File) : Blob() {
    private val raf = RandomAccessFile(file, "r")
    private val ch = raf.channel
    override val size: Long = ch.size()
    override fun read(at: Long, n: Int): ByteArray {
        if (at >= size || n <= 0) return ByteArray(0)
        val buf = ByteBuffer.allocate(minOf(n.toLong(), size - at).toInt())
        var pos = at
        while (buf.hasRemaining()) { val r = ch.read(buf, pos); if (r <= 0) break; pos += r }
        return if (buf.position() == buf.capacity()) buf.array() else buf.array().copyOf(buf.position())
    }
    override fun close() = raf.close()
}

private class ArrayBlob(private val bytes: ByteArray) : Blob() {
    override val size: Long = bytes.size.toLong()
    override fun read(at: Long, n: Int): ByteArray =
        if (at >= size) ByteArray(0) else bytes.copyOfRange(at.toInt(), minOf(size, at + n).toInt())
}

/** `rel` under this folder, or null if it would land outside it (a "..", an absolute path) or
 *  names nothing. Every archive reader goes through this: a file in a download must never
 *  write outside its staging folder. */
fun File.inside(rel: String): File? {
    val parts = rel.split("/").filter { it.isNotEmpty() && it != "." }
    if (parts.isEmpty() || rel.startsWith("/") || parts.contains("..")) return null
    return File(this, parts.joinToString("/"))
}
