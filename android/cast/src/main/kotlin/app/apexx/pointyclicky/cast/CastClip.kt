// Twin: CastClip.swift
package app.apexx.pointyclicky.cast

/** Attract mode's clips (docs/tv/POC.md, round 5): a stretch of a real cast, kept as the messages the
 *  phone sent (its picture's bands and palette, its sound, its cursor) with when each came, played
 *  back through a receiver exactly as a phone's are drawn (the TV's ClipPlayer).
 *
 *  The file: "PCCLIP1\n", then for each message its time (u32, ms from the first), kind (u8),
 *  length (u32) and body, little-endian. */
class CastClip(val messages: List<Message>) {
    class Message(val ms: Long, val kind: Int, val body: ByteArray)

    val seconds: Double get() = (messages.lastOrNull()?.ms ?: 0L) / 1000.0

    /** The same clip with its sound at half the rate and in mono: a quarter of the bytes, for a clip's
     *  music under the footer (the stand-in's --shrink). */
    fun shrunk(): CastClip = CastClip(messages.map { m ->
        if (m.kind != CastProtocol.Kind.AUDIO.raw) return@map m
        val r = CastReader(m.body)
        val seq = r.u32(); val t = r.u64(); val rate = r.u32(); val channels = r.u8(); val pad = r.u8()
        if (channels != 2) return@map m
        val w = CastWriter().u32(seq).u64(t).u32(rate / 2).u8(1).u8(pad)
        var i = r.at
        while (i + 7 < m.body.size) {
            var sum = 0
            for (k in 0 until 4) sum += ((m.body[i + 2 * k].toInt() and 0xFF) or (m.body[i + 2 * k + 1].toInt() shl 8)).toShort().toInt()
            w.u16(sum / 4)
            i += 8
        }
        Message(m.ms, m.kind, w.build())
    })

    val data: ByteArray
        get() {
            val w = CastWriter().bytes(MAGIC)
            for (m in messages) w.u32(m.ms).u8(m.kind).u32(m.body.size.toLong()).bytes(m.body)
            return w.build()
        }

    // no twin: reel, Shot, bedFade, scaled and Recorder (the Mac stand-in cuts and records clips; a TV only plays them).

    companion object {
        val MAGIC = "PCCLIP1\n".toByteArray(Charsets.US_ASCII)

        fun parse(data: ByteArray): CastClip? {
            if (data.size < MAGIC.size || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
            val r = CastReader(data, MAGIC.size)
            val all = ArrayList<Message>()
            while (r.remaining >= 9) {
                val ms = r.u32(); val kind = r.u8(); val n = r.u32().toInt()
                if (n < 0 || r.remaining < n) break
                all += Message(ms, kind, r.take(n))
            }
            return if (all.isEmpty()) null else CastClip(all)
        }
    }
}
