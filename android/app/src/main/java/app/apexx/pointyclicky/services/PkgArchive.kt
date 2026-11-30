// Twin: PkgArchive.swift (and its Cpio)
package app.apexx.pointyclicky.services

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.Inflater

/** A reader for Apple installer packages (.pkg), which is what GOG hands out as the Mac
 *  download of a game. A flat package is an xar archive: a zlib table of contents, then a heap
 *  of files; the game lives in a "Payload", a gzipped cpio archive of the installed app
 *  bundle. Both formats are plain and documented, so the phone can open what was saved without
 *  a computer in between. */
class PkgArchive(val data: Blob) : AutoCloseable {
    sealed class PkgError(m: String) : Exception(m) {
        object NotAPackage : PkgError("not a package"); object Corrupt : PkgError("corrupt")
        object InflateFailed : PkgError("inflate failed"); object BadPayload : PkgError("bad payload")
        object Incomplete : PkgError("incomplete")
    }

    data class TOCFile(val path: String, val isDirectory: Boolean, val offset: Long, val length: Long, val size: Long, val zlib: Boolean)

    private val heapStart: Long
    private val files: List<TOCFile>

    constructor(file: File) : this(Blob.of(file))

    init {
        if (data.size <= 28 || data.be32(0) != 0x78617221L) throw PkgError.NotAPackage   // "xar!"
        val headerSize = data.be16(4).toLong()
        val tocCompressed = data.be64(8)
        val tocLength = data.be64(16)
        if (headerSize + tocCompressed > data.size) throw PkgError.Corrupt
        heapStart = headerSize + tocCompressed
        val toc = inflateZlib(data.read(headerSize, tocCompressed.toInt()), tocLength.toInt())
        files = parseTOC(toc)
    }

    override fun close() = data.close()

    /** Unpacks the package into `destination`: the heap's own files, then every Payload opened
     *  into a folder beside it. `progress`, 0…1: copying the heap is the first 15%; each payload
     *  then takes its share of the rest by its size. */
    fun extract(destination: File, progress: (Double) -> Unit = {}) {
        destination.mkdirs()
        fun isPayload(f: TOCFile) = f.path.substringAfterLast('/') in listOf("Payload", "Scripts")
        val heap = maxOf(1L, files.sumOf { if (it.isDirectory) 0 else it.length }).toDouble()
        val payloadBytes = files.sumOf { if (!it.isDirectory && isPayload(it)) it.length else 0 }.toDouble()
        val copyShare = if (payloadBytes > 0) 0.15 else 1.0
        var copied = 0L
        val payloads = ArrayList<Pair<File, Long>>()
        for (f in files) {
            val target = destination.inside(f.path) ?: continue
            if (f.isDirectory) { target.mkdirs(); continue }
            if (f.length <= 0) continue
            // A file reaching past the end means the download stopped short.
            if (heapStart + f.offset + f.length > data.size) throw PkgError.Incomplete
            target.parentFile?.mkdirs()
            val from = heapStart + f.offset
            if (f.zlib) {
                target.writeBytes(inflateZlib(data.read(from, f.length.toInt()), f.size.toInt()))
                copied += f.length
            } else {
                // The payload can be most of the download: write it in pieces, never all in memory.
                FileOutputStream(target).use { out -> data.copy(from, from + f.length, out) { copied += it; progress(copyShare * copied / heap) } }
            }
            progress(copyShare * copied / heap)
            // Apple puts the installed files in "Payload"; GOG hides the whole app bundle in
            // "Scripts" and moves it into place with a script. Both are gzipped cpio.
            if (isPayload(f)) payloads += target to f.length
        }
        var start = copyShare
        for ((p, bytes) in payloads) {
            val share = (1 - copyShare) * bytes / maxOf(1.0, payloadBytes)
            val folder = File(p.parentFile, p.name + ".contents")
            unpackPayload(p, folder) { progress(start + share * it) }
            p.delete()
            start += share
        }
    }

    companion object {
        /** Inflates the gzip stream to a temporary file, then walks the cpio archive inside.
         *  Inflating is the first 55% (by gzip bytes read), writing the files the rest. */
        fun unpackPayload(payload: File, folder: File, progress: (Double) -> Unit = {}) {
            // Beside the payload, inside the import's own folder, so a killed import's leftovers are swept at launch.
            val tmp = File(payload.parentFile, UUID.randomUUID().toString() + ".cpio")
            try {
                gunzip(payload, tmp) { progress(0.55 * it) }
                Cpio.extract(tmp, folder) { progress(0.55 + 0.45 * it) }
            } finally { tmp.delete() }
        }

        /** gzip = 10-byte header (+ optional fields) + raw deflate + 8-byte trailer. */
        fun gunzip(source: File, destination: File, progress: (Double) -> Unit = {}) {
            val size = maxOf(1L, source.length()).toDouble()
            BufferedInputStream(FileInputStream(source), 1 shl 20).use { input ->
                val head = input.readExactly(10)
                if (head.size != 10 || head[0] != 0x1f.toByte() || head[1] != 0x8b.toByte() || head[2] != 8.toByte()) throw PkgError.BadPayload
                val flags = head[3].toInt()
                var read = 10L
                if (flags and 0x04 != 0) {                                   // FEXTRA
                    val x = input.readExactly(2); if (x.size != 2) throw PkgError.BadPayload
                    val n = (x[0].toInt() and 0xFF) or ((x[1].toInt() and 0xFF) shl 8)
                    input.readExactly(n); read += 2 + n
                }
                if (flags and 0x08 != 0) read += skipZeroTerminated(input)   // FNAME
                if (flags and 0x10 != 0) read += skipZeroTerminated(input)   // FCOMMENT
                if (flags and 0x02 != 0) { input.readExactly(2); read += 2 }  // FHCRC
                FileOutputStream(destination).use { out ->
                    val inf = Inflater(true)
                    try {
                        val inBuf = ByteArray(1 shl 20); val outBuf = ByteArray(1 shl 20)
                        while (!inf.finished()) {
                            if (inf.needsInput()) {
                                val n = input.read(inBuf)
                                // The input ran out before the stream's end: a download that stopped short.
                                if (n <= 0) throw PkgError.Incomplete
                                read += n; inf.setInput(inBuf, 0, n)
                                progress(read / size)
                            }
                            val m = try { inf.inflate(outBuf) } catch (e: Exception) { throw PkgError.InflateFailed }
                            if (m > 0) out.write(outBuf, 0, m)
                        }
                    } finally { inf.end() }
                }
            }
        }

        private fun skipZeroTerminated(i: InputStream): Long {
            var n = 0L
            while (true) { val b = i.read(); n++; if (b <= 0) return n }
        }

        /** zlib = 2-byte header + raw deflate + adler32. */
        fun inflateZlib(z: ByteArray, expected: Int): ByteArray {
            if (z.size <= 6) throw PkgError.InflateFailed
            val inf = Inflater(true)
            try {
                inf.setInput(z, 2, z.size - 6)
                val out = ByteArray(maxOf(expected, 1))
                var n = 0
                while (!inf.finished() && n < out.size) {
                    val m = inf.inflate(out, n, out.size - n)
                    if (m == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    n += m
                }
                if (n <= 0) throw PkgError.InflateFailed
                return if (n == out.size) out else out.copyOf(n)
            } catch (e: java.util.zip.DataFormatException) { throw PkgError.InflateFailed } finally { inf.end() }
        }

        /** xar's TOC is XML: <xar><toc><file id><name/><type/><data><offset/><length/><size/>
         *  <encoding style/></data><file>...</file></file>. */
        private fun parseTOC(xml: ByteArray): List<TOCFile> {
            class Open(var name: String = "", var dir: Boolean = false, var offset: Long = 0, var length: Long = 0, var size: Long = 0, var zlib: Boolean = false)
            val stack = ArrayList<Open>()
            val out = ArrayList<TOCFile>()
            var inData = false
            val text = StringBuilder()
            try {
                val p = XmlPullParserFactory.newInstance().newPullParser()
                p.setInput(xml.inputStream(), "UTF-8")
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> {
                            text.clear()
                            when (p.name) {
                                "file" -> stack += Open()
                                "data" -> inData = true
                                "encoding" -> if (inData && stack.isNotEmpty()) stack.last().zlib = (p.getAttributeValue(null, "style") ?: "").contains("gzip")
                            }
                        }
                        XmlPullParser.TEXT -> text.append(p.text)
                        XmlPullParser.END_TAG -> {
                            val t = text.toString().trim()
                            if (stack.isNotEmpty()) {
                                val top = stack.last()
                                when (p.name) {
                                    "name" -> if (top.name.isEmpty()) top.name = t
                                    "type" -> if (t == "directory") top.dir = true
                                    "offset" -> if (inData) top.offset = t.toLongOrNull() ?: 0
                                    "length" -> if (inData) top.length = t.toLongOrNull() ?: 0
                                    "size" -> if (inData) top.size = t.toLongOrNull() ?: 0
                                    "data" -> inData = false
                                    "file" -> {
                                        val f = stack.removeAt(stack.size - 1)
                                        val path = (stack.map { it.name } + f.name).filter { it.isNotEmpty() }.joinToString("/")
                                        out += TOCFile(path, f.dir, f.offset, f.length, f.size, f.zlib)
                                    }
                                }
                            }
                            text.clear()
                        }
                    }
                    ev = p.next()
                }
            } catch (e: Exception) { throw PkgError.Corrupt }
            return out
        }
    }
}

/** A cpio reader for the two formats Apple's payloads use: the old ASCII "odc" (magic 070707)
 *  and "newc" (070701 / 070702). */
object Cpio {
    class CpioError : Exception("corrupt cpio")

    fun extract(archive: File, folder: File, progress: (Double) -> Unit = {}) {
        folder.mkdirs()
        val total = maxOf(1L, archive.length()).toDouble()
        var read = 0L
        BufferedInputStream(FileInputStream(archive), 1 shl 20).use { h ->
            fun take(n: Int): ByteArray = h.readExactly(n)
            fun skip(n: Long) { var left = n; while (left > 0) { val s = h.skip(left); if (s <= 0) { if (h.read() < 0) return; left-- } else left -= s } }
            while (true) {
                val magic = take(6)
                if (magic.size != 6) break
                val m = String(magic, Charsets.US_ASCII)
                val name: String; val size: Long; val mode: Int
                if (m == "070707") {
                    val rest = take(70); if (rest.size != 70) throw CpioError()
                    fun oct(a: Int, n: Int) = String(rest, a - 6, n, Charsets.US_ASCII).toLongOrNull(8) ?: 0
                    mode = oct(18, 6).toInt()
                    val nameSize = oct(59, 6).toInt()
                    size = oct(65, 11)
                    val nd = take(nameSize)
                    name = String(nd, 0, maxOf(0, minOf(nd.size, nameSize - 1)), Charsets.UTF_8)
                } else if (m == "070701" || m == "070702") {
                    val rest = take(104); if (rest.size != 104) throw CpioError()
                    fun hex(a: Int) = String(rest, a - 6, 8, Charsets.US_ASCII).toLongOrNull(16) ?: 0
                    mode = hex(14).toInt()
                    size = hex(54)
                    val nameSize = hex(94).toInt()
                    val nd = take(nameSize)
                    name = String(nd, 0, maxOf(0, minOf(nd.size, nameSize - 1)), Charsets.UTF_8)
                    val pad = (4 - (110 + nameSize) % 4) % 4
                    if (pad > 0) take(pad)
                } else throw CpioError()
                if (name == "TRAILER!!!") break
                val clean = if (name.startsWith("./")) name.drop(2) else name
                // A name that would land outside the folder: its bytes are skipped, never written.
                val target = folder.inside(clean)
                var kind = mode and 0xF000
                // "._name" is the Mac's resource-fork sidecar, never a game file.
                if (clean.substringAfterLast('/').startsWith("._")) kind = 0
                if (kind == 0x4000 && target != null) {
                    target.mkdirs()
                } else if (kind == 0x8000 && target != null) {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out ->
                        var left = size
                        val buf = ByteArray(1 shl 20)
                        while (left > 0) {
                            val n = h.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                            if (n <= 0) throw CpioError()
                            out.write(buf, 0, n); left -= n; read += n
                            progress(read / total)
                        }
                    }
                } else skip(size)   // a symlink or device: skip its bytes
                if (m != "070707") {
                    val pad = ((4 - size % 4) % 4).toInt()
                    if (pad > 0) take(pad)
                }
            }
        }
    }
}

/** The next `n` bytes of a stream: exactly `n`, or fewer only where the stream ends. Java's own
 *  `InputStream.readNBytes(n)` is Android 13's (API 33) and the app runs on 12 (minSdk 31), where
 *  calling it crashes: never call it (`:app:lintRelease` refuses it, NewApi). */
internal fun InputStream.readExactly(n: Int): ByteArray {
    val out = ByteArray(n)
    var got = 0
    while (got < n) {
        val r = read(out, got, n - got)
        if (r < 0) break
        got += r
    }
    return if (got == n) out else out.copyOf(got)
}
