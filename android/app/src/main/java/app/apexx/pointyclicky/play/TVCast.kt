// Twin: TVCast.swift
package app.apexx.pointyclicky.play

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.cast.CastPair
import app.apexx.pointyclicky.cast.CastPairings
import app.apexx.pointyclicky.cast.CastPeer
import app.apexx.pointyclicky.cast.CastProtocol
import app.apexx.pointyclicky.cast.CastReader
import app.apexx.pointyclicky.cast.CastWriter
import app.apexx.pointyclicky.cast.X25519
import app.apexx.pointyclicky.engine.PTScummVM
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.ScanlinesSetting
import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.services.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

/**
 * PointyClicky Television, the phone's side (docs/tv/POC.md; from 1.10.1 on Android, a Twin of iOS's).
 *
 * The phone touches the local network only once a TV is connected (paired) or the player has just
 * tapped Connect in Setup (`asked`): then it looks for PointyClicky TVs (DNS-SD by NsdManager,
 * CastProtocol.SERVICE), an Apple TV and an Android TV alike. Without either, nothing here browses,
 * connects or listens. It casts only to a TV it's paired with (:cast's CastPairing): pairing is
 * Setup's, by the code the TV shows. In play, a connected TV puts the TV button beside RESUME in the
 * pause menu (PlayView); pressed with that TV in reach, the phone connects, both prove the pairing, and
 * the game's pixels, cursor, sound and pointer go to the TV (PTScummVM.castStart: pt_cast.cpp, shared
 * with iOS) while the phone is the deck. Pressed again it comes back. The TV ending it (its app closed,
 * another phone taking the screen) hands the game back at once; a drop the phone didn't mean (asleep,
 * Wi-Fi gone: 2 s without its ping) is tried again for CastProtocol.GRACE first (`lost`). Back on the
 * phone: its picture, sound and controls, the game running on exactly where it was.
 *
 * Main thread, its state Compose's; the wire on its own threads (a connection's writer and reader).
 */
object TVCast {
    private const val TAG = "tv-cast"

    /** A PointyClicky TV on the network now (`nsdName`: its DNS-SD name, which the found list is keyed by). */
    data class Found(val id: String, val name: String, val host: InetAddress, val port: Int, val nsdName: String = name)

    /** The TVs within reach, paired or not. */
    var found by mutableStateOf<List<Found>>(emptyList()); private set
    /** The TVs this phone is paired with (Setup lists them; Disconnect forgets one). */
    var paired by mutableStateOf<List<CastPeer>>(emptyList()); private set
    /** The TV the game is playing on (its name), null while it's on the phone. */
    var tv by mutableStateOf<String?>(null); private set
    /** Connecting to it: the button waits. */
    var connecting by mutableStateOf(false); private set

    /** The paired TV within reach the button throws the game to (the first, if more). */
    val reachable: Found? get() = found.firstOrNull { f -> paired.any { it.id == f.id } }

    /** Every Android phone casts (the app is phones only: android/DECISIONS.md, Q1). The one gate, as
     *  iOS's: the pause menu's button, Setup's card and the looking all ask here. */
    const val ON_THIS_DEVICE = true

    /** Test receivers (the Mac stand-in, a Simulator's or an emulator's TV app) are listed by a phone in
     *  the emulator, or by one launched with `-tv-standin`; a real phone never sees them otherwise. */
    val listsTestReceivers: Boolean get() = Emulator.running || DevArgs.has("-tv-standin")

    private lateinit var context: Context
    private lateinit var pairings: CastPairings

    /** Once, as the app starts (PointyClickyApp): no network. */
    fun setUp(context: Context) {
        this.context = context.applicationContext
        pairings = CastPairings(CastPairings.KeystoreBlob(this.context))
    }

    /** This phone's own id, made once (each TV keeps its pairing under it). Stays on this phone
     *  (Prefs' device.xml): its pairings are sealed by this phone's Keystore and don't move either. */
    private val phoneID: String
        get() = Prefs.string(ID_KEY) ?: UUID.randomUUID().toString().also { Prefs.set(ID_KEY, it) }
    const val ID_KEY = "tv.phoneID"

    /** The name a TV shows for this phone ("Playing from …"): the phone's own name, else its model. */
    private val phoneName: String
        get() = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    // MARK: Looking

    /** The player has just tapped Connect (Setup): looking is allowed until the pairing sheet goes. */
    private var asked = false
    private val devDone = mutableSetOf<String>()

    /** The TVs kept (no network): Setup's card and the pause menu's button read `paired` before anything looks. */
    fun load() {
        // Dev: `-tv-forget`: no TV paired, as on a phone that never paired one.
        if (DevArgs.has("-tv-forget") && devDone.add("forget")) for (p in pairings.peers()) pairings.remove(p.id)
        paired = pairings.peers()
    }

    private var nsd: NsdManager? = null
    private var browsing: NsdManager.DiscoveryListener? = null
    private var timers: Job? = null

    /** Starts looking for TVs (idempotent): a game coming up, Setup's card opening. Only with a TV
     *  connected or Connect just tapped; otherwise the network is never touched (see the header). */
    fun start() {
        if (!ON_THIS_DEVICE || !::pairings.isInitialized) return
        load()
        // Dev: `-tv-pair` pairs by itself, as Connect would (devSteps).
        if (paired.isEmpty() && !asked && !DevArgs.has("-tv-pair")) return
        if (browsing != null) return
        val manager = context.getSystemService(NsdManager::class.java) ?: return
        nsd = manager
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) { AppLog.note(TAG, "looking ready") }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                AppLog.note(TAG, "looking failed ($errorCode)")
                // A new try a second later, as iOS's after the system takes its browser away.
                val me = this
                AppWork.launch("tv: look again") { if (browsing === me) { browsing = null; delay(1000); start() } }
            }
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { resolve(info) }
            override fun onServiceLost(info: NsdServiceInfo) {
                AppWork.launch("tv: lost") { takeFound(found.filter { it.nsdName != info.serviceName }) }
            }
        }
        browsing = l
        manager.discoverServices(CastProtocol.SERVICE, NsdManager.PROTOCOL_DNS_SD, l)
        // Dev: `-tv-at "Name|id|host:port"`: a receiver taken as found where the emulator's own DNS-SD can't
        // see it (the Mac stand-in, or a TV through tools/tv/android-bridge.sh: the emulator reaches the Mac
        // at 10.0.2.2). Android's own, never in a store build (DevArgs is empty there).
        DevArgs.value("-tv-at")?.split("|")?.takeIf { it.size == 3 }?.let { (name, id, at) ->
            val host = at.substringBeforeLast(":"); val port = at.substringAfterLast(":").toIntOrNull() ?: CastProtocol.TV_PORT
            AppWork.launch("tv: dev receiver") {
                val address = withContext(Dispatchers.IO) { runCatching { InetAddress.getByName(host) }.getOrNull() } ?: return@launch
                takeFound(found + Found(id, name, address, port, nsdName = "dev:$name"))
            }
        }
        if (timers != null) return
        timers = AppWork.launch("tv: timers") {
            var n = 0
            while (isActive) { delay(500); watch(); if (++n % 20 == 0) logCounters() }
        }
    }

    /** NsdManager resolves one at a time on older Androids: each found TV is resolved in turn. */
    private val resolving = ConcurrentLinkedQueue<NsdServiceInfo>()
    private var resolveBusy = false

    private fun resolve(info: NsdServiceInfo) {
        resolving.add(info)
        AppWork.launch("tv: resolve") { resolveNext() }
    }

    @Suppress("DEPRECATION")   // resolveService: API 34's ServiceInfoCallback is newer than the floor (31)
    private fun resolveNext() {
        if (resolveBusy) return
        val info = resolving.poll() ?: return
        val manager = nsd ?: return
        resolveBusy = true
        manager.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, errorCode: Int) {
                AppWork.launch("tv: resolve failed") { resolveBusy = false; resolveNext() }
            }
            override fun onServiceResolved(s: NsdServiceInfo) {
                AppWork.launch("tv: resolved") {
                    resolveBusy = false
                    val txt = s.attributes
                    val id = txt["id"]?.toString(Charsets.UTF_8)
                    val host = s.host
                    val test = txt.containsKey(CastProtocol.TEST_KEY)
                    if (id != null && host != null && (!test || listsTestReceivers)) {
                        takeFound(found.filter { it.nsdName != s.serviceName } + Found(id, s.serviceName, host, s.port))
                    }
                    resolveNext()
                }
            }
        })
    }

    private fun takeFound(all: List<Found>) {
        // One TV advertised twice is one: dev's `-tv-at` first, where the advert's own address can't be reached.
        val now = all.sortedBy { !it.nsdName.startsWith("dev:") }.distinctBy { it.id }
        if (now.map { it.name } != found.map { it.name }) AppLog.note(TAG, "in reach: ${now.joinToString(", ") { it.name }}")
        found = now
        devSteps()
    }

    /** Dev: `-tv-pair "<TV name>:<code>"` pairs with that TV once it's found; `-tv-throw` throws the
     *  game to the paired TV once it's within reach (`-tv-throw <seconds>`: brings it back that long after). */
    private fun devSteps() {
        val v = DevArgs.value("-tv-pair")
        if (v != null && "pair" !in devDone) {
            val colon = v.lastIndexOf(':')
            val tv = if (colon > 0) found.firstOrNull { it.name == v.substring(0, colon) } else null
            if (tv != null) {
                devDone += "pair"
                AppWork.launch("tv: dev pairing") { AppLog.note(TAG, "dev pairing: ${pair(tv, v.substring(colon + 1))}"); devSteps() }
            }
        }
        if (DevArgs.has("-tv-throw") && "throw" !in devDone && reachable != null) {
            devDone += "throw"
            throwToTV()
            DevArgs.value("-tv-throw")?.toDoubleOrNull()?.let { back ->
                AppWork.launch("tv: dev bring back") { delay((back * 1000).toLong()); bringBack() }
            }
        }
    }

    // MARK: Pairing (Setup)

    /** Setup's Connect: the player asks to pair, so the phone may look (the pairing sheet opens). */
    fun connectAsked() { asked = true; start() }

    /** The pairing sheet has gone: without a TV connected the phone stops looking at once. */
    fun connectDone() { asked = false; stopUnlessPaired() }

    /** No TV connected and no Connect pending: the browsing goes, and with it every network use. */
    private fun stopUnlessPaired() {
        val l = browsing ?: return
        if (paired.isNotEmpty() || asked) return
        browsing = null
        found = emptyList()
        runCatching { nsd?.stopServiceDiscovery(l) }
        timers?.cancel(); timers = null
        AppLog.note(TAG, "stopped looking (no TV connected)")
    }

    enum class PairResult { PAIRED, WRONG_CODE, FAILED }

    /** Pairs with `tv` by the code it shows. The TV changes its code after three wrong ones. */
    suspend fun pair(tv: Found, code: String): PairResult {
        val cleaned = CastPair.cleaned(code)
        val (result, peer, key) = withContext(Dispatchers.IO) {
            val c = Wire.open(tv) ?: return@withContext Triple(PairResult.FAILED, null, null)
            c.use { c.pairTurns(tv, cleaned) }
        }
        if (result == PairResult.PAIRED && peer != null && key != null) {
            if (!pairings.add(peer, key)) return PairResult.FAILED
            paired = pairings.peers()
            AppLog.note(TAG, "paired with ${peer.name}")
        }
        return result
    }

    fun unpair(id: String) {
        if (link != null && paired.firstOrNull { it.id == id }?.name == tv) bringBack()
        pairings.remove(id)
        paired = pairings.peers()
        stopUnlessPaired()
    }

    // MARK: Casting

    /** The connection the game is on now, null while it's the phone's. */
    private var link: Wire? = null
    /** The TV it is casting to, for rejoining it (`lost`). */
    private var castingTo: Found? = null
    /** Trying the same TV again after the network dropped it (`lost`). */
    private var rejoining: Job? = null
    private var since = System.nanoTime()
    /** The phone's own frames drawn when this cast began (PTScummVM.castCounters): none should follow (round 12). */
    private var drewSince = 0L
    /** When the TV last pinged (every 500 ms). Asleep or out of Wi-Fi it may never reset the
     *  connection: silent for QUIET_MS, it's over, and the game is the phone's again at once. */
    @Volatile private var heard = System.nanoTime()
    private const val QUIET_MS = 2000L

    /** The button: to the TV, or back to the phone. */
    fun toggle() { if (tv != null) bringBack() else throwToTV() }

    fun throwToTV() {
        val target = reachable ?: return
        val key = pairings.key(target.id) ?: return
        if (link != null || connecting || rejoining != null) return
        connecting = true
        AppWork.launch("tv: throw") {
            // A TV that takes the connection but never answers is cut off: the button never stays dead.
            val c = withTimeoutOrNull((CastProtocol.HANDSHAKE * 1000).toLong()) {
                withContext(Dispatchers.IO) { Wire.open(target)?.let { w -> if (w.prove(target, key)) w else { w.close(); null } } }
            }
            connecting = false
            if (c == null) { AppLog.note(TAG, "the game is the phone's again (${target.name} didn't take us)"); return@launch }
            since = System.nanoTime()
            begin(c, target)
            AppLog.note(TAG, "playing on ${target.name}")
        }
    }

    /** A proven connection: the game's picture and sound go to it, from a whole first frame. */
    private fun begin(c: Wire, on: Found) {
        link = c
        castingTo = on
        heard = System.nanoTime()
        drewSince = PTScummVM.castCounters().phoneDrew
        PTScummVM.castStart(mutePhone = true)
        c.run(onPing = { heard = System.nanoTime() },
            onFailed = { why -> AppWork.launch("tv: lost") { lost(c, why) } },
            onEnded = { AppWork.launch("tv: ended") { handBack(c, "the TV ended the stream") } })
        sendLook(c, force = true)
        playing(on.name)
    }

    /** The connection failed or went silent, nobody meant it (a Wi-Fi blip, the phone's network
     *  changing): the phone keeps casting and tries its TV again for CastProtocol.GRACE, which holds the
     *  last frame as long; back, it goes on from a whole frame, the player none the wiser; not back, the
     *  game is the phone's again. A TV that closed the stream itself (another phone took the screen, the
     *  app quit) is never rejoined: that's `handBack`. */
    private fun lost(c: Wire, why: String) {
        val target = castingTo
        val key = target?.let { pairings.key(it.id) }
        if (link !== c || rejoining != null || target == null || key == null) { handBack(c, why); return }
        AppLog.note(TAG, "lost ${target.name} ($why); trying it again")
        PTScummVM.castStop()
        link = null
        c.close()
        rejoining = AppWork.launch("tv: rejoin") {
            val until = System.nanoTime() + (CastProtocol.GRACE * 1e9).toLong()
            while (System.nanoTime() < until && isActive) {
                val at = found.firstOrNull { it.id == target.id } ?: target
                // No try outlives the window: a TV that took the connection but never answers is cut off.
                val left = (until - System.nanoTime()) / 1_000_000
                val n = withTimeoutOrNull(maxOf(left, 1)) {
                    withContext(Dispatchers.IO) { Wire.open(at)?.let { w -> if (w.prove(at, key)) w else { w.close(); null } } }
                }
                if (n != null && System.nanoTime() < until && isActive) {
                    rejoining = null
                    begin(n, target)
                    AppLog.note(TAG, "back on ${target.name}")
                    return@launch
                }
                n?.close()
                delay(300)
            }
            if (!isActive) return@launch
            rejoining = null
            AppLog.note(TAG, "the game is the phone's again (${target.name} didn't come back)")
            castingTo = null
            playing(null)
        }
    }

    /** The picture settings the phone applies to the game, so the TV draws it as the phone would
     *  (CastProtocol.Kind.LOOK): the Scanlines setting, the one there is. Sent as casting starts and
     *  whenever it changes (`scanlinesChanged`). */
    private var lookSent: Int? = null
    private fun sendLook(c: Wire, force: Boolean = false) {
        val on = if (ScanlinesSetting.where == ScanlinesSetting.OFF) 0 else 1
        if (!force && on == lookSent) return
        lookSent = on
        c.post(CastProtocol.message(CastProtocol.Kind.LOOK, byteArrayOf(on.toByte())))
        AppLog.note(TAG, "scanlines ${if (on == 1) "on" else "off"} on the TV")
    }

    /** The Scanlines setting changed (InGameSettings, Setup): the TV told, if one is playing. */
    fun scanlinesChanged() { link?.let { sendLook(it) } }

    /** The button pressed while casting: the game is the phone's again. */
    fun bringBack() { link?.let { handBack(it, "brought back", bye = true) } ?: stopRejoining("brought back") }

    /** Pressed back, or the game ended, while trying to rejoin: the trying stops, the game is the phone's. */
    private fun stopRejoining(why: String) {
        val r = rejoining ?: return
        r.cancel()
        rejoining = null
        castingTo = null
        playing(null)
        AppLog.note(TAG, "the game is the phone's again ($why)")
    }

    /** The game's session ended while casting (Leave game, another game, the crash catch's restart):
     *  the TV is told, so it goes back to its loop at once rather than holding the last frame. */
    fun gameEnded() { link?.let { handBack(it, "the game ended", bye = true) } ?: stopRejoining("the game ended") }

    private fun watch() {
        val c = link ?: return
        if (tv == null) return
        val quiet = (System.nanoTime() - heard) / 1_000_000
        if (quiet > QUIET_MS) lost(c, "the TV silent for ${quiet / 1000} s")
    }

    /** The TV is gone (any reason) or the button brought the game back: casting stops, the phone's
     *  picture, sound and controls are back, and the game goes on exactly where it was. A deliberate end
     *  (`bye`) tells the TV first (CastProtocol.Kind.BYE), so it goes straight back to its loop; an app
     *  killed or asleep can't, and the TV's silence rule ends it. */
    private fun handBack(c: Wire, why: String, bye: Boolean = false) {
        if (link !== c) return
        AppLog.note(TAG, "the game is the phone's again ($why); the phone drew ${PTScummVM.castCounters().phoneDrew - drewSince} frames while casting")
        PTScummVM.castStop()
        val back = PTScummVM.castCounters().phoneDrew
        AppWork.launch("tv: drawn again") { delay(3000); AppLog.note(TAG, "back on the phone, ${PTScummVM.castCounters().phoneDrew - back} frames drawn in 3 s") }
        link = null
        connecting = false
        castingTo = null
        playing(null)
        if (bye) c.sayGoodbye(why) else c.close()
    }

    /** Casting or not (PlayView keeps the screen awake while it is, `keepScreenOn`: nobody touches the phone for a while). */
    private fun playing(on: String?) { tv = on }

    private fun logCounters() {
        if (link == null || tv == null) return
        val c = PTScummVM.castCounters()
        val secs = maxOf(1.0, (System.nanoTime() - since) / 1e9)
        fun kbs(v: Long) = v / secs / 1024
        val line = String.format(java.util.Locale.ROOT, "%.0f s, %d frames; frames %.1f KB/s sent (%.1f before LZ4), audio %.1f KB/s; the phone drew %d",
            secs, c.frames, kbs(c.frameBytesSent), kbs(c.frameBytesRaw), kbs(c.audioBytes), c.phoneDrew - drewSince)
        AppLog.note(TAG, line)
        runCatching { File(Paths.documents, "tv-cast.txt").writeText("tv-cast: $line") }
    }

    // MARK: The wire

    /** One TCP connection to a TV: the handshake's turns, then, casting, a writer taking the engine's
     *  messages (PTScummVM.castNext) and a reader answering the TV's pings. */
    private class Wire(val socket: Socket) : AutoCloseable {
        private val input = DataInputStream(socket.getInputStream().buffered())
        private val output: OutputStream = socket.getOutputStream()
        private val writeLock = Any()
        @Volatile private var closed = false

        companion object {
            /** Connected within a few seconds, or not at all. */
            fun open(tv: Found): Wire? = try {
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(tv.host, tv.port), 5000)
                Wire(s)
            } catch (e: IOException) { null }
        }

        fun send(m: ByteArray): Boolean = try {
            synchronized(writeLock) { output.write(m); output.flush() }
            true
        } catch (e: IOException) { false }

        /** A message from the main thread (the look): written off it, in turn with the rest. */
        fun post(m: ByteArray) { if (!closed) runCatching { control.execute { send(m) } } }

        /** One whole message (u32 length, u8 kind, body), or null: the handshake's turns. */
        fun message(): Pair<CastProtocol.Kind, ByteArray>? = try {
            val n = Integer.reverseBytes(input.readInt())
            if (n < 1 || n >= 4096) null else {
                val body = ByteArray(n).also { input.readFully(it) }
                CastProtocol.Kind.of(body[0].toInt() and 0xFF)?.let { it to body.copyOfRange(1, n) }
            }
        } catch (e: IOException) { null }

        fun pairTurns(tv: Found, code: String): Triple<PairResult, CastPeer?, ByteArray?> {
            val failed = Triple(PairResult.FAILED, null, null)
            val mine = X25519.privateKey()
            val phonePub = X25519.publicKey(mine)
            send(CastProtocol.message(CastProtocol.Kind.PAIR, CastWriter().field(phoneID).field(phoneName).field(phonePub).build()))
            val (k1, reply) = message() ?: return failed
            if (k1 != CastProtocol.Kind.PAIR_REPLY) return failed
            val r = CastReader(reply)
            val tvID = r.text(); val tvName = r.text(); val tvPub = r.field()
            if (tvID == null || tvName == null || tvPub == null || tvID != tv.id) return failed
            val key = CastPair.key(mine, tvPub, code, phonePub, tvPub) ?: return failed
            send(CastProtocol.message(CastProtocol.Kind.PAIR_PROOF, CastWriter().field(CastPair.proof(key, "phone", phonePub, tvPub)).build()))
            val (k2, done) = message() ?: return failed
            if (k2 == CastProtocol.Kind.REFUSED) return Triple(PairResult.WRONG_CODE, null, null)
            val tag = CastReader(done).field()
            if (k2 != CastProtocol.Kind.PAIR_DONE || tag == null || !CastPair.check(tag, key, "tv", phonePub, tvPub)) return failed
            // Both must agree: the TV keeps the pairing and says so before this phone keeps it.
            send(CastProtocol.message(CastProtocol.Kind.PAIR_CONFIRM, CastWriter().field(CastPair.proof(key, "phone confirms", phonePub, tvPub)).build()))
            val (k3, stored) = message() ?: return failed.also { AppLog.note(TAG, "$tvName didn't keep the pairing") }
            val tag2 = CastReader(stored).field()
            if (k3 != CastProtocol.Kind.PAIR_STORED || tag2 == null || !CastPair.check(tag2, key, "tv stored", phonePub, tvPub)) {
                AppLog.note(TAG, "$tvName didn't keep the pairing"); return failed
            }
            return Triple(PairResult.PAIRED, CastPeer(tvID, tvName), key)
        }

        /** The handshake's second half: both prove the pairing (the TV first), then the TV's welcome. */
        fun prove(tv: Found, key: ByteArray): Boolean {
            val nP = CastPair.nonce()
            if (!send(CastProtocol.message(CastProtocol.Kind.AUTH, CastWriter().field(phoneID).field(nP).build()))) return false
            val (k, body) = message() ?: return false
            if (k != CastProtocol.Kind.CHALLENGE) return false
            val r = CastReader(body)
            val tvID = r.text(); val nT = r.field(); val tag = r.field()
            if (tvID == null || nT == null || tag == null || tvID != tv.id || !CastPair.check(tag, key, "tv", nP, nT)) return false
            if (!send(CastProtocol.message(CastProtocol.Kind.AUTH_PROOF, CastWriter().field(CastPair.proof(key, "phone", nP, nT)).build()))) return false
            val (w, _) = message() ?: return false
            return w == CastProtocol.Kind.WELCOME
        }

        /** Casting: the writer sends the engine's messages as they come; the reader answers each PING with
         *  a PONG at once. A write that fails is `onFailed` (a blip: rejoined); the TV closing the stream is
         *  `onEnded` (never rejoined: whoever casts last has the screen). */
        fun run(onPing: () -> Unit, onFailed: (String) -> Unit, onEnded: () -> Unit) {
            writer.execute {
                while (!closed) {
                    val m = PTScummVM.castNext(100) ?: continue
                    if (!send(m)) { if (!closed) onFailed("the TV went: the write failed"); return@execute }
                }
            }
            reader.execute {
                while (!closed) {
                    val n = try { Integer.reverseBytes(input.readInt()) } catch (e: IOException) { if (!closed) onEnded(); return@execute }
                    if (n < 1 || n >= 4096) { close(); if (!closed) onEnded(); return@execute }
                    val body = try { ByteArray(n).also { input.readFully(it) } } catch (e: IOException) { if (!closed) onEnded(); return@execute }
                    val tPhone = CastProtocol.now()
                    if (CastProtocol.Kind.of(body[0].toInt() and 0xFF) == CastProtocol.Kind.PING) {
                        onPing()
                        send(CastProtocol.message(CastProtocol.Kind.PONG, body.copyOfRange(1, minOf(n, 9)) + CastProtocol.u64(tPhone)))
                    }
                }
            }
        }

        /** A deliberate end: BYE with its reason, then the connection closed once it's out. */
        fun sayGoodbye(why: String) {
            closed = true
            writer.execute { send(CastProtocol.message(CastProtocol.Kind.BYE, CastWriter().field(why).build())); close() }
        }

        override fun close() {
            closed = true
            try { socket.close() } catch (_: IOException) { }
            writer.shutdown(); reader.shutdown(); control.shutdown()
        }

        private val writer = Executors.newSingleThreadExecutor { Thread(it, "cast.send").apply { priority = Thread.MAX_PRIORITY } }
        private val reader = Executors.newSingleThreadExecutor { Thread(it, "cast.read") }
        private val control = Executors.newSingleThreadExecutor { Thread(it, "cast.say") }
    }

    /** The Android emulator (iOS's `targetEnvironment(simulator)`): its TV app is a test receiver, and a
     *  phone in it lists them. */
    private object Emulator {
        val running: Boolean by lazy {
            val hardware = Build.HARDWARE.orEmpty()
            hardware == "ranchu" || hardware == "goldfish" || Build.FINGERPRINT.orEmpty().startsWith("generic") || Build.PRODUCT.orEmpty().startsWith("sdk")
        }
    }
}
