// Twin: CastReceiver.swift (Compression's COMPRESSION_LZ4_RAW decode, as a frame's bands are packed by PTCast.mm)
package app.apexx.pointyclicky.cast

/** LZ4's block format, decoded (Apple's COMPRESSION_LZ4_RAW: a raw block, no frame). Held by the
 *  iOS encoder's own output (CastVectorsTest). */
object Lz4 {
    /** Decodes `src[from, from + length)` into `dst` (exactly `dst.size` bytes); the count written, or -1 if malformed. */
    fun decode(src: ByteArray, from: Int, length: Int, dst: ByteArray): Int {
        var s = from
        val end = from + length
        var d = 0
        while (s < end) {
            val token = src[s++].toInt() and 0xFF
            var lit = token ushr 4
            if (lit == 15) {
                while (true) { if (s >= end) return -1; val b = src[s++].toInt() and 0xFF; lit += b; if (b != 255) break }
            }
            if (s + lit > end || d + lit > dst.size) return -1
            System.arraycopy(src, s, dst, d, lit)
            s += lit; d += lit
            if (s >= end) break                       // the last sequence is literals only
            if (s + 2 > end) return -1
            val offset = (src[s].toInt() and 0xFF) or ((src[s + 1].toInt() and 0xFF) shl 8)
            s += 2
            if (offset == 0 || offset > d) return -1
            var match = (token and 15) + 4
            if ((token and 15) == 15) {
                while (true) { if (s >= end) return -1; val b = src[s++].toInt() and 0xFF; match += b; if (b != 255) break }
            }
            if (d + match > dst.size) return -1
            var m = d - offset
            repeat(match) { dst[d++] = dst[m++] }    // byte by byte: a match may overlap what it writes
        }
        return d
    }
}
