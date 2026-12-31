// Twin: CastReceiver.swift
package app.apexx.pointyclicky.tv.cast

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Build
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import app.apexx.pointyclicky.tv.app.TVText
import app.apexx.pointyclicky.cast.CastPair
import app.apexx.pointyclicky.cast.CastPairings
import app.apexx.pointyclicky.cast.CastPeer
import app.apexx.pointyclicky.cast.CastProtocol
import app.apexx.pointyclicky.cast.CastProtocol.Kind
import app.apexx.pointyclicky.cast.CastProtocol.Refusal
import app.apexx.pointyclicky.cast.CastReader
import app.apexx.pointyclicky.cast.CastWriter
import app.apexx.pointyclicky.cast.Lz4
import app.apexx.pointyclicky.cast.X25519
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** The receiver's whole engine room: lets paired phones find it (DNS-SD), pairs new ones by its code
 *  and takes only proven ones (CastPairing.kt), reads the messages (CastProtocol), rebuilds the game's
 *  screen from its changed bands and palette, plays its sound, and keeps the numbers (CastStats).
 *
 *  Everything it holds is touched only on its one queue (iOS's serial queue): each connection's own
 *  reader thread reads whole messages off the socket and hands them over. */
class CastReceiver(private val id: String, private val pairings: CastPairings) {
    /** A rebuilt picture (RGBA, a copy of its own), with the times the numbers need (phone clock unless said). */
    class Picture(val rgba: ByteArray, val width: Int, val height: Int, val seq: Long,
                  val tCapture: Long, val tInput: Long, val tEncoded: Long, val tReceived: Long)

    /** The game's cursor: its picture (premultiplied RGBA) and where it's held, as the phone has it. */
    class Cursor(val rgba: ByteArray, val width: Int, val height: Int, val hotX: Int, val hotY: Int, val scaleX: Double, val scaleY: Double)

    /** The receive queue; the caller draws, then says `shown(_:)` (its main thread). */
    var onPicture: ((Picture) -> Unit)? = null
    /** A pointer move (game pixels, phone time), as it arrives; the caller draws it, then says `pointerShown`. */
    var onPointer: ((Int, Int, Long) -> Unit)? = null
    var onCursor: ((Cursor) -> Unit)? = null
    /** The phone's picture settings (CastProtocol.Kind.LOOK): the game's scanlines on or off. */
    var onLook: ((Boolean) -> Unit)? = null
    /** A clip's cut between shots: the caller crossfades, the next shot's whole screen following. */
    var onCut: (() -> Unit)? = null
    var scanlines = true; private set
    /** Whether the cursor is drawn (the game hides it in a cutscene). */
    var onCursorShown: ((Boolean) -> Unit)? = null
    /** The name the phone is told this receiver goes by ("Playing on …"). */
    @Volatile var name = "the TV"
    /** A test receiver (the TV app in an emulator): it says so in its TXT record, and only a phone in a
     *  Simulator, or one launched with `-tv-standin`, lists it (CastProtocol.TEST_KEY). */
    var test = Emulator.running
    /** The picture held back to the sound (`syncPicture`): each frame shown when its sound is heard, or at most
     *  CastStats.MAX_HOLD after it came in. */
    var syncPicture = true

    var onState: ((String) -> Unit)? = null
    /** Silent playback (no sound in the room). */
    var silent = false

    /** The pairing code shown on the screen (four letters, each boxed), main thread, whenever it changes. */
    var onCode: ((String) -> Unit)? = null
    /** A proven phone has started casting: its name (the receive queue). */
    var onLive: ((String) -> Unit)? = null
    /** How loud the sound plays (attract mode's clips low). */
    var volume: Float = 1f
        set(v) { field = v; sound.volume = v }

    val stats = CastStats()
    private val queue = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "cast.receive").apply { priority = Thread.MAX_PRIORITY } }
    private val main = Handler(Looper.getMainLooper())
    private var listener: ServerSocket? = null
    /** The phone casting now (proven), the only one whose stream is drawn. Written on the queue, read by readers. */
    @Volatile private var connection: Link? = null
    private var pinger: ScheduledFuture<*>? = null
    /** When the casting phone was last heard (any message: its pongs answer the pings twice a second). */
    private var lastHeard = 0L
    private var code: String? = null
    /** A test's fixed code; otherwise a new random one each time. */
    var pinnedCode: String? = null
    private fun nextCode(): String = pinnedCode?.let(CastPair::cleaned) ?: CastPair.newCode()
    private var wrongCodes = 0

    /** Where a connection is in the handshake: only a `Live` one streams. */
    private sealed class Phase {
        class Pairing(val phoneID: String, val name: String, val phonePub: ByteArray, val tvPub: ByteArray, val key: ByteArray) : Phase()
        class Confirming(val phoneID: String, val name: String, val phonePub: ByteArray, val tvPub: ByteArray, val key: ByteArray) : Phase()
        class Authing(val phoneID: String, val nP: ByteArray, val nT: ByteArray, val key: ByteArray) : Phase()
        object Live : Phase()
    }

    /** One phone's connection: its socket, its handshake's place, why it ends. */
    private inner class Link(val socket: Socket) {
        var phase: Phase? = null
        var ending: String? = null
        var gone = false
        val endpoint: String = socket.remoteSocketAddress?.toString() ?: "?"
        private val out = socket.getOutputStream()
        fun send(bytes: ByteArray) { try { synchronized(out) { out.write(bytes); out.flush() } } catch (_: IOException) { } }
    }

    // The screen as the phone has it.
    private var width = 0; private var height = 0; private var format = 0
    private var screen = ByteArray(0)          // indices (1 byte) or RGB565 (2)
    private var rgba = ByteArray(0)
    private var palette = ByteArray(768)
    private var paletteChanged = true

    private val sound = CastSound()

    val paired: List<CastPeer> get() = pairings.peers()

    // MARK: Being found

    private var nsd: NsdManager? = null
    private var advert: NsdManager.RegistrationListener? = null

    /** Listens on `port` and advertises this TV (DNS-SD: its name, its id in the TXT record; not without a
     *  `context`, as in a JVM test, which finds it by its port). */
    fun start(context: Context?, port: Int = CastProtocol.TV_PORT) {
        nsd = context?.getSystemService(NsdManager::class.java)
        queue.execute { listen(port) }
    }

    private fun listen(port: Int) {
        val l = try {
            ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        } catch (e: IOException) {
            onState?.invoke("no listener: $e")
            queue.schedule({ listen(port) }, 1, TimeUnit.SECONDS)
            return
        }
        listener = l
        Thread({ acceptLoop(l, port) }, "cast.listen").start()
        advertise(port)
        onState?.invoke("Waiting for PointyClicky…")
        if (code == null) code = nextCode()
        showCode()
    }

    private fun acceptLoop(l: ServerSocket, port: Int) {
        while (true) {
            val s = try { l.accept() } catch (e: IOException) {
                // The listener went (it failed, or stop()): made again a second later, unless stopped.
                queue.execute { if (listener === l && !stopped) { listener = null; queue.schedule({ listen(port) }, 1, TimeUnit.SECONDS) } }
                return
            }
            try { s.tcpNoDelay = true } catch (_: IOException) { }
            queue.execute { accept(s) }
        }
    }

    private fun advertise(port: Int) {
        val nsd = nsd ?: return
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = CastProtocol.SERVICE
            setPort(port)
            setAttribute("id", id)
            if (test) setAttribute(CastProtocol.TEST_KEY, "1")
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(s: NsdServiceInfo) { queue.execute { onState?.invoke("advertised as ${s.serviceName}") } }
            override fun onRegistrationFailed(s: NsdServiceInfo, error: Int) {
                queue.execute { onState?.invoke("not advertised: $error"); if (!stopped) queue.schedule({ advertise(port) }, 2, TimeUnit.SECONDS) }
            }
            override fun onServiceUnregistered(s: NsdServiceInfo) {}
            override fun onUnregistrationFailed(s: NsdServiceInfo, error: Int) {}
        }
        advert = l
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
    }

    private fun showCode() { val c = code ?: return; main.post { onCode?.invoke(c) } }

    private fun accept(s: Socket) {
        val c = Link(s)
        Thread({ read(c) }, "cast.read").start()
    }

    /** Ends a connection, saying why once it's gone. */
    private fun end(c: Link, why: String) {
        if (c.ending == null) c.ending = why
        try { c.socket.close() } catch (_: IOException) { }
    }

    private fun dropped(c: Link) {
        if (c.gone) return
        c.gone = true
        c.phase = null
        val why = c.ending ?: "the connection closed"
        if (connection !== c) return
        connection = null
        pinger?.cancel(false)
        sound.stop()
        onState?.invoke("Waiting for PointyClicky… (the cast ended: $why)")
    }

    @Volatile private var stopped = false

    fun stop() = queue.execute {
        stopped = true
        advert?.let { a -> try { nsd?.unregisterService(a) } catch (_: IllegalArgumentException) { } }
        advert = null
        try { listener?.close() } catch (_: IOException) { }
        connection?.let { end(it, "the TV stopped") }
        pinger?.cancel(false)
        sound.stop()
    }

    // MARK: The handshake (CastPairing.kt)

    private fun send(c: Link, kind: Kind, body: ByteArray = ByteArray(0)) = c.send(CastProtocol.message(kind, body))

    private fun refuse(c: Link, why: Refusal) {
        onState?.invoke("refused: ${why.name.lowercase()}")
        send(c, Kind.REFUSED, byteArrayOf(why.raw.toByte()))
        queue.schedule({ end(c, "refused") }, 200, TimeUnit.MILLISECONDS)
    }

    /** Handshake messages; false for anything else (streamed only once live). */
    private fun handshake(c: Link, kind: Kind?, r: CastReader): Boolean {
        val phase = c.phase
        when {
            kind == Kind.PAIR && phase == null -> {
                val phoneID = r.text(); val name = r.text(); val phonePub = r.field()
                if (phoneID == null || name == null || phonePub == null) { end(c, "a bad pair"); return true }
                val mine = X25519.privateKey()
                val tvPub = X25519.publicKey(mine)
                val k = CastPair.key(mine, phonePub, code ?: "", phonePub, tvPub) ?: run { end(c, "a bad key"); return true }
                c.phase = Phase.Pairing(phoneID, name, phonePub, tvPub, k)
                send(c, Kind.PAIR_REPLY, CastWriter().field(id).field(this.name).field(tvPub).build())
            }
            kind == Kind.PAIR_PROOF && phase is Phase.Pairing -> {
                val tag = r.field()
                if (tag == null || !CastPair.check(tag, phase.key, "phone", phase.phonePub, phase.tvPub)) {
                    // A wrong code: three and the code changes (no guessing on).
                    wrongCodes += 1
                    if (wrongCodes >= 3) { wrongCodes = 0; code = nextCode(); showCode() }
                    refuse(c, Refusal.WRONG_CODE); return true
                }
                // The right code: the TV proves it too, and waits for the phone's word before keeping anything.
                wrongCodes = 0
                send(c, Kind.PAIR_DONE, CastWriter().field(CastPair.proof(phase.key, "tv", phase.phonePub, phase.tvPub)).build())
                c.phase = Phase.Confirming(phase.phoneID, phase.name, phase.phonePub, phase.tvPub, phase.key)
            }
            kind == Kind.PAIR_CONFIRM && phase is Phase.Confirming -> {
                val tag = r.field()
                if (tag == null || !CastPair.check(tag, phase.key, "phone confirms", phase.phonePub, phase.tvPub)) { refuse(c, Refusal.BAD_PROOF); return true }
                if (!pairings.add(CastPeer(phase.phoneID, phase.name), phase.key)) {
                    onState?.invoke("refused: couldn't keep the pairing"); refuse(c, Refusal.NOT_STORED); return true
                }
                send(c, Kind.PAIR_STORED, CastWriter().field(CastPair.proof(phase.key, "tv stored", phase.phonePub, phase.tvPub)).build())
                c.phase = null
                onState?.invoke("paired with ${phase.name}")
            }
            kind == Kind.AUTH && phase == null -> {
                val phoneID = r.text(); val nP = r.field()
                if (phoneID == null || nP == null) { end(c, "a bad auth"); return true }
                val k = pairings.key(phoneID) ?: run { refuse(c, Refusal.NOT_PAIRED); return true }
                val nT = CastPair.nonce()
                c.phase = Phase.Authing(phoneID, nP, nT, k)
                send(c, Kind.CHALLENGE, CastWriter().field(id).field(nT).field(CastPair.proof(k, "tv", nP, nT)).build())
            }
            kind == Kind.AUTH_PROOF && phase is Phase.Authing -> {
                val tag = r.field()
                if (tag == null || !CastPair.check(tag, phase.key, "phone", phase.nP, phase.nT)) { refuse(c, Refusal.BAD_PROOF); return true }
                c.phase = Phase.Live
                goLive(c, pairings.peers().firstOrNull { it.id == phase.phoneID }?.name ?: TVText.SOME_PHONE)
            }
            phase === Phase.Live -> return false
            else -> end(c, "a message out of turn")       // anything out of turn
        }
        return true
    }

    /** A proven phone: it takes over the screen (one at a time), from a clean start. */
    private fun goLive(c: Link, phone: String) {
        connection?.let { old -> if (old !== c) end(old, "another phone took the screen") }
        connection = c
        lastHeard = CastProtocol.now()
        clean()
        stats.reset()
        send(c, Kind.WELCOME)
        onState?.invoke("connected ${c.endpoint}")
        onLive?.invoke(phone)
        startPinging()
    }

    /** The screen as at the start: nothing drawn, no palette, nothing held back, no sound. */
    private fun clean() {
        width = 0; height = 0; format = 0
        palette = ByteArray(768); paletteChanged = true
        held.clear()
        sound.stop()
    }

    // MARK: Played back (attract mode's clips, ClipPlayer.kt): the same messages, not from a phone.

    /** A clip starts: a clean screen. */
    fun startPlayback() = queue.execute { clean() }
    /** One recorded message, drawn and heard as if it had just come in. */
    fun feed(kind: Int, body: ByteArray) = queue.execute { handle(kind, body, CastProtocol.now()) }
    /** The clip's done: its sound stops. */
    fun stopPlayback() = queue.execute { held.clear(); sound.stop() }

    // no twin: snapshot() and screen(after:) (the Mac stand-in's --record and --reel).

    // MARK: The clock

    private fun startPinging() {
        pinger?.cancel(false)
        pinger = queue.scheduleWithFixedDelay({
            val c = connection ?: return@scheduleWithFixedDelay
            // Unheard too long: the phone is gone (no goodbye from an app killed or asleep).
            if (CastProtocol.now() - lastHeard > SILENCE) { end(c, "the phone went silent for 4 s"); return@scheduleWithFixedDelay }
            c.send(CastProtocol.message(Kind.PING, CastProtocol.u64(CastProtocol.now())))
        }, 0, 500, TimeUnit.MILLISECONDS)
    }

    // MARK: Reading

    /** A connection's own thread: whole messages, each handed to the queue, until the stream ends. */
    private fun read(c: Link) {
        val input = try { DataInputStream(c.socket.getInputStream().buffered(64 * 1024)) } catch (e: IOException) { queue.execute { dropped(c) }; return }
        val head = ByteArray(4)
        while (true) {
            try {
                input.readFully(head)
            } catch (e: IOException) {
                // The phone hung up (an app closed sends its goodbye) or the stream broke: end it, so the
                // screen goes back to the loop rather than holding the last frame.
                val why = if (e is java.io.EOFException) "the phone hung up" else "the stream broke: ${e.message}"
                queue.execute { end(c, why); dropped(c) }
                return
            }
            val n = (head[0].toInt() and 0xFF) or ((head[1].toInt() and 0xFF) shl 8) or ((head[2].toInt() and 0xFF) shl 16) or ((head[3].toInt() and 0xFF) shl 24)
            // Before it's proven a phone sends only short handshake messages.
            if (n < 1 || n > 16 shl 20 || (connection !== c && n > 1024)) { queue.execute { end(c, "a message too long"); dropped(c) }; return }
            val body = ByteArray(n)
            try { input.readFully(body) } catch (e: IOException) {
                val why = if (e is java.io.EOFException) "the phone hung up" else "the stream broke: ${e.message}"
                queue.execute { end(c, why); dropped(c) }
                return
            }
            queue.execute { arrived(c, body) }
        }
    }

    private fun arrived(c: Link, d: ByteArray) {
        if (c.gone) return
        val t = CastProtocol.now()
        if (connection === c) lastHeard = t
        val kind = d[0].toInt() and 0xFF
        val r = CastReader(d, 1)
        if (!handshake(c, Kind.of(kind), r) && connection === c) {
            stats.received(d.size + 4, kind, t)
            handle(kind, d, t, from = 1)
        }
    }

    private fun handle(kind: Int, body: ByteArray, t: Long, from: Int = 0) {
        val r = CastReader(body, from)
        when (Kind.of(kind)) {
            Kind.PONG -> { val sent = r.u64(); val phone = r.u64(); stats.pong(sent, phone, t) }
            Kind.PALETTE -> {
                val first = r.u16(); val count = r.u16()
                val n = minOf(count * 3, r.remaining, 768 - first * 3)
                if (n > 0) System.arraycopy(body, r.at, palette, first * 3, n)
                paletteChanged = true
            }
            Kind.FRAME -> frame(r, t)
            Kind.AUDIO -> {
                r.u32()
                val tCapture = r.u64(); val rate = r.u32().toInt(); val channels = r.u8()
                r.u8()
                sound.silent = silent
                val playsAt = sound.play(body, r.at, r.remaining, rate, channels)
                if (playsAt != null) stats.audio(tCapture, playsAt, body, r.at)
            }
            Kind.POINTER -> {
                val tp = r.u64(); val x = r.u16().toShort().toInt(); val y = r.u16().toShort().toInt()
                onPointer?.invoke(x, y, tp)
            }
            Kind.CURSOR -> {
                val w = r.u16(); val h = r.u16()
                val hx = r.u16().toShort().toInt(); val hy = r.u16().toShort().toInt()
                val sx = r.u32().toInt() / 65536.0; val sy = r.u32().toInt() / 65536.0
                if (w <= 0 || h <= 0 || r.remaining != w * h * 4) return
                // Scale 0 is ScummVM's "not scaled with the game": drawn at the game's own pixel all the same.
                onCursor?.invoke(Cursor(r.rest(), w, h, hx, hy, if (sx > 0) sx else 1.0, if (sy > 0) sy else 1.0))
            }
            Kind.CURSOR_SHOWN -> onCursorShown?.invoke(r.u8() != 0)
            Kind.BYE -> connection?.let { end(it, "$GOODBYE: ${r.text() ?: ""}") }
            Kind.LOOK -> { scanlines = r.u8() != 0; onLook?.invoke(scanlines) }
            Kind.CUT -> onCut?.invoke()
            else -> {}
        }
    }

    private fun frame(r: CastReader, tReceived: Long) {
        val seq = r.u32(); val tCapture = r.u64(); val tInput = r.u64(); val tEncoded = r.u64()
        val w = r.u16(); val h = r.u16(); val fmt = r.u8(); val codec = r.u8()
        val rawLen = r.u32().toInt(); val n = r.u16()
        val rects = Array(n) { intArrayOf(r.u16(), r.u16(), r.u16(), r.u16()) }
        val raw: ByteArray
        if (codec == 1) {
            raw = ByteArray(rawLen)
            val got = Lz4.decode(r.data, r.at, r.remaining, raw)
            if (got != rawLen) { onState?.invoke("frame $seq: bad LZ4 ($got of $rawLen)"); return }
        } else {
            raw = r.rest()
        }
        val bpp = if (fmt == 1) 1 else 2
        if (w != width || h != height || fmt != format) {
            width = w; height = h; format = fmt
            screen = ByteArray(w * h * bpp)
            rgba = ByteArray(w * h * 4) { -1 }
            paletteChanged = true
        }
        var at = 0
        for (rc in rects) {
            val row = rc[2] * bpp
            if (rc[0] + rc[2] > w || rc[1] + rc[3] > h || at + row * rc[3] > raw.size) { onState?.invoke("frame $seq: a band off the screen"); return }
            for (y in rc[1] until rc[1] + rc[3]) {
                System.arraycopy(raw, at, screen, (y * w + rc[0]) * bpp, row)
                at += row
            }
        }
        // Colour: the whole screen when the palette moved, else only what changed.
        if (paletteChanged) colour(0, h, 0, w)
        else for (rc in rects) colour(rc[1], rc[1] + rc[3], rc[0], rc[0] + rc[2])
        paletteChanged = false
        stats.frame(rawLen)
        present(Picture(rgba.copyOf(), w, h, seq, tCapture, tInput, tEncoded, tReceived))
    }

    // MARK: The picture in step with the sound

    private val held = ArrayDeque<Pair<Long, Picture>>()
    private var releaser: ScheduledFuture<*>? = null

    /** Shows `p` when the sound captured with it is heard: its capture time on this clock plus the
     *  sound's own lead, held to at most MAX_HOLD (CastStats.due), in order. At once until the clocks are matched. */
    private fun present(p: Picture) {
        val due = if (syncPicture) stats.due(p.tCapture) else null
        if (due == null) { onPicture?.invoke(p); return }
        val now = CastProtocol.now()
        val at = maxOf(due, held.lastOrNull()?.first ?: 0L)
        if (at <= now && held.isEmpty()) { onPicture?.invoke(p); return }
        held.addLast(at to p)
        if (held.size == 1) arm(now)
    }

    private fun release() {
        val now = CastProtocol.now()
        while (held.isNotEmpty() && held.first().first <= now + 500_000) onPicture?.invoke(held.removeFirst().second)
        if (held.isNotEmpty()) arm(now)
    }

    private fun arm(now: Long) {
        val first = held.firstOrNull() ?: return
        releaser?.cancel(false)
        releaser = queue.schedule({ release() }, maxOf(0L, first.first - now), TimeUnit.NANOSECONDS)
    }

    private fun colour(rowFrom: Int, rowTo: Int, colFrom: Int, colTo: Int) {
        val w = width
        val s = screen; val o = rgba; val pal = palette
        for (y in rowFrom until rowTo) {
            for (x in colFrom until colTo) {
                val i = y * w + x; val d = i * 4
                if (format == 1) {
                    val c = (s[i].toInt() and 0xFF) * 3
                    o[d] = pal[c]; o[d + 1] = pal[c + 1]; o[d + 2] = pal[c + 2]
                } else {
                    val v = (s[i * 2].toInt() and 0xFF) or ((s[i * 2 + 1].toInt() and 0xFF) shl 8)
                    o[d] = ((v ushr 11) shl 3).toByte(); o[d + 1] = (((v ushr 5) and 63) shl 2).toByte(); o[d + 2] = ((v and 31) shl 3).toByte()
                }
            }
        }
    }

    /** The caller's main thread, the moment the picture went to the screen. */
    fun shown(p: Picture) = stats.shown(p, CastProtocol.now())
    fun pointerShown(t: Long) = stats.pointer(t, CastProtocol.now())

    companion object {
        /** The casting phone unheard this long is gone (killed, asleep, out of the Wi-Fi): its stream ends. */
        const val SILENCE: Long = 4_000_000_000
        /** How a deliberate end (the phone's bye) is said in the state line: the screen goes back at once. */
        const val GOODBYE = "the phone said goodbye"
    }
}

/** The sound: the phone's mixed PCM, queued on a stream a few chunks deep (iOS: an AVAudioPlayerNode). */
class CastSound {
    @Volatile var silent = false
    @Volatile var volume = 1f
    private var track: AudioTrack? = null
    private var rate = 0
    private var channels = 0
    private var written = 0L
    private var started = false
    private var applied = -1f
    private val stamp = AudioTimestamp()

    /** Queues `pcm[from, from + length)` (s16 interleaved); returns when (this clock) its first sample
     *  reaches the output, or null if it was dropped. The receive queue only. */
    fun play(pcm: ByteArray, from: Int, length: Int, rate: Int, channels: Int): Long? {
        if (rate <= 0 || channels !in 1..2) return null
        if (track == null || rate != this.rate || channels != this.channels) {
            stop()
            val mask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val least = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
            // A streaming track starts only once it holds its start threshold, by default its whole buffer:
            // where the threshold can be set (API 31), half a second of room and a start at the prime; before
            // that, a buffer no bigger than the prime (or the device's least), so filling it is priming it.
            val prime = (rate * PRIME_SECONDS).toInt()
            val canStartEarly = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val bytes = if (canStartEarly) maxOf(least, rate * channels) else maxOf(least, prime * channels * 2)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also { if (canStartEarly) it.setStartThresholdInFrames(prime) }
            this.rate = rate; this.channels = channels
            written = 0; started = false; applied = -1f
        }
        val t = track ?: return null
        val gain = if (silent) 0f else volume
        if (gain != applied) { t.setVolume(gain); applied = gain }
        val frameBytes = 2 * channels
        val frames = length / frameBytes
        val head = if (started) t.playbackHeadPosition.toLong() and 0xFFFFFFFFL else 0L
        val ahead = written - head
        if (ahead.toDouble() / rate > MAX_SECONDS) return null
        val n = t.write(pcm, from, frames * frameBytes, AudioTrack.WRITE_NON_BLOCKING)
        if (n <= 0) return null
        written += n / frameBytes
        if (!started && (ahead + frames).toDouble() / rate >= PRIME_SECONDS) { t.play(); started = true }
        // When its first frame is heard: the stream's own timestamp where it has one (frame N heard at T),
        // else what's queued ahead of it and the output's usual latency.
        val first = head + ahead
        if (started && t.getTimestamp(stamp) && stamp.framePosition > 0) {
            return stamp.nanoTime + ((first - stamp.framePosition) * 1_000_000_000L / rate)
        }
        val lead = if (started) ahead.toDouble() / rate else PRIME_SECONDS
        return CastProtocol.now() + ((lead + OUTPUT_LATENCY) * 1e9).toLong()
    }

    fun stop() {
        track?.let { t -> try { if (started) t.pause(); t.flush(); t.release() } catch (_: IllegalStateException) { } }
        track = null
        started = false
        written = 0
    }

    companion object {
        /** Chunks held before the first plays (jitter), and the most ever queued (else dropped: drift). */
        const val PRIME_SECONDS = 0.06
        const val MAX_SECONDS = 0.15
        /** Before a stream has its timestamp: a typical output's own latency (iOS reads the session's). */
        const val OUTPUT_LATENCY = 0.03
    }
}

/** The numbers. Phone times become TV times by the clock offset the pings find (the round trip with
 *  the least delay: offset = phone - TV). */
class CastStats {
    private val lock = Any()
    private var offset = 0L
    private var bestRTT = Long.MAX_VALUE
    private val samples = HashMap<String, ArrayList<Double>>()       // ms
    private val bytes = HashMap<Int, Long>()
    private var rawFrameBytes = 0L; private var frames = 0; private var audioNonZero = 0; private var audioChunks = 0
    private var first = 0L; private var last = 0L
    /** How long after its capture (phone clock) a chunk of sound is heard here: a running mean. */
    private var lead: Double? = null

    private fun add(key: String, ms: Double) { samples.getOrPut(key) { ArrayList() }.add(ms) }
    private fun tv(phone: Long) = phone - offset

    fun pong(sent: Long, phone: Long, back: Long) = synchronized(lock) {
        val rtt = back - sent
        if (rtt < bestRTT) { bestRTT = rtt; offset = phone - (sent + rtt / 2) }
        add("ping round trip", rtt / 1e6)
    }

    fun received(n: Int, kind: Int, t: Long) = synchronized(lock) {
        bytes[kind] = (bytes[kind] ?: 0L) + n
        if (first == 0L) first = t
        last = t
    }

    fun frame(raw: Int) = synchronized(lock) { rawFrameBytes += raw; frames += 1 }

    fun shown(p: CastReceiver.Picture, t: Long) = synchronized(lock) {
        add("video: capture -> shown", (t - tv(p.tCapture)) / 1e6)
        add("cast: capture -> encoded (phone)", (p.tEncoded - p.tCapture) / 1e6)
        add("cast: encoded -> received", (p.tReceived - tv(p.tEncoded)) / 1e6)
        add("cast: received -> shown", (t - p.tReceived) / 1e6)
        if (p.tInput != 0L) {
            add("input -> picture shown", (t - tv(p.tInput)) / 1e6)
            add("input -> frame captured (engine, phone)", (p.tCapture - p.tInput) / 1e6)
        }
    }

    /** Only once a pong has matched the clocks (before it, the offset is nought and the figure wrong). */
    fun pointer(sent: Long, shown: Long) = synchronized(lock) { if (bestRTT != Long.MAX_VALUE) add("input -> pointer shown", (shown - tv(sent)) / 1e6) }

    /** When (this clock) a picture captured at `capture` should be shown to be in step with its sound, but
     *  never held more than MAX_HOLD: a TV whose speakers lag far behind (Simon's Philips, about 250 ms)
     *  keeps the picture close to the hand, and its sound trails a little (31 Dec 2026). */
    fun due(capture: Long): Long? = synchronized(lock) {
        val l = lead ?: return null
        if (bestRTT == Long.MAX_VALUE) return null
        maxOf(0L, tv(capture) + (hold(l) * 1e9).toLong())
    }

    /** The sound comes out late enough on this TV that its own game setting may help (ReceiverModel's tip). */
    fun soundLate(): Boolean = synchronized(lock) { bestRTT != Long.MAX_VALUE && (lead ?: 0.0) > LATE }

    private fun hold(lead: Double) = lead.coerceIn(0.0, MAX_HOLD)

    fun audio(capture: Long, playsAt: Long, pcm: ByteArray, from: Int) = synchronized(lock) {
        if (bestRTT != Long.MAX_VALUE) {
            val l = (playsAt - tv(capture)) / 1e9
            lead = lead?.let { it * 0.9 + l * 0.1 } ?: l
        }
        add("audio: capture -> heard", (playsAt - tv(capture)) / 1e6)
        audioChunks += 1
        if ((from until pcm.size).any { pcm[it] != 0.toByte() }) audioNonZero += 1
    }

    /** The summary: each figure's median, 95th percentile and worst, and the bytes per second. */
    fun report(): String = synchronized(lock) {
        val lines = ArrayList<String>()
        val secs = maxOf((last - first) / 1e9, 0.001)
        fun pct(v: List<Double>, p: Double): Double { val s = v.sorted(); return s[minOf(s.size - 1, ((s.size - 1) * p).toInt())] }
        for (key in samples.keys.sorted()) {
            val v = samples.getValue(key)
            lines += "%s: median %.1f ms, p95 %.1f ms, worst %.1f ms (n=%d)".format(key, pct(v, 0.5), pct(v, 0.95), v.max(), v.size)
        }
        val a = samples["audio: capture -> heard"]; val v = samples["video: capture -> shown"]
        if (a != null && v != null) lines += "audio skew (heard - shown, medians): %+.1f ms".format(pct(a, 0.5) - pct(v, 0.5))
        val total = bytes.values.sum()
        lines += "over %.1f s: %.1f KB/s in all; frames %.1f KB/s (%.1f KB/s before LZ4, %.1f fps), audio %.1f KB/s, palettes %.2f KB/s".format(
            secs, total / secs / 1024, (bytes[3] ?: 0L) / secs / 1024, rawFrameBytes / secs / 1024, frames / secs, (bytes[4] ?: 0L) / secs / 1024, (bytes[2] ?: 0L) / secs / 1024)
        lines += "audio chunks with sound in them: $audioNonZero of $audioChunks"
        lead?.let { lines += "picture held back to the sound by %.0f ms (sound heard %.0f ms after capture)".format(hold(it) * 1000, it * 1000) }
        lines += "clock offset phone-TV %.3f ms (best round trip %.2f ms)".format(offset / 1e6, if (bestRTT == Long.MAX_VALUE) -1.0 else bestRTT / 1e6)
        lines.joinToString("\n")
    }

    fun reset() = synchronized(lock) {
        samples.clear(); bytes.clear(); rawFrameBytes = 0; frames = 0; audioNonZero = 0; audioChunks = 0; first = 0; last = 0
    }

    companion object {
        /** The most a picture waits for its sound (seconds): beyond it the hand would feel the wait. */
        const val MAX_HOLD = 0.1
        /** Sound this late after capture (seconds) is the TV's own processing, not the network (4-15 ms). */
        const val LATE = 0.15
    }
}
