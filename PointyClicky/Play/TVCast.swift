// Android: play/TVCast.kt (android/app/src/main/java/app/apexx/pointyclicky/)
// TVCast.swift — Apple TV casting, the phone's side (docs/tv/POC.md; from 1.10.0).
//
// The phone touches the local network only once a TV is connected (paired) or the player has just
// tapped Connect in Setup (`asked`): then it looks for PointyClicky TVs (Bonjour, CastProtocol.service).
// Without either, nothing here opens a browser, a connection or a listener, so iOS never asks a player
// who has no TV the Local Network question. It casts only to a TV it's paired with (CastPairing.swift):
// pairing is Setup's, by the code the TV shows. In play, a connected TV puts the TV button beside
// RESUME in the pause menu (PlayView); pressed with that TV in reach, the phone connects, both prove the
// pairing, and the game's pixels, cursor, sound and pointer go to the TV (ScummVMKit/bridge/PTCast.mm)
// while the phone is the deck. Pressed again it comes back. The TV ending it (its app
// closed, another phone taking the screen) hands the game back at once; a drop the phone didn't mean
// (asleep, Wi-Fi gone: 2 s without its ping) is tried again for CastProtocol.grace first (`lost`). Back
// on the phone: its picture, sound and controls, the game running on exactly where it was.
import CryptoKit
import Foundation
import Network
import UIKit

@MainActor @Observable
final class TVCast {
    static let shared = TVCast()

    /// A PointyClicky TV on the network now.
    struct Found: Identifiable, Equatable {
        let id: String
        let name: String
        let endpoint: NWEndpoint
    }

    /// The TVs within reach, paired or not.
    private(set) var found: [Found] = []
    /// The TVs this phone is paired with (Setup lists them; Unpair forgets one).
    private(set) var paired: [CastPeer] = []
    /// The TV the game is playing on (its name), nil while it's on the phone.
    private(set) var tv: String?
    /// Connecting to it: the button waits.
    private(set) var connecting = false

    /// The paired TV within reach the button throws the game to (the first, if more).
    var reachable: Found? { found.first { f in paired.contains { $0.id == f.id } } }

    @ObservationIgnored private let pairings = CastPairings()
    @ObservationIgnored private var browser: NWBrowser?
    /// Test receivers (the stand-in, a Simulator's TV app) are listed by a phone in a Simulator, or by
    /// one launched with `-tv-standin`; a real phone never sees them otherwise.
    nonisolated static var listsTestReceivers: Bool {
        #if targetEnvironment(simulator)
        true
        #else
        DevArgs.has("-tv-standin")
        #endif
    }
    @ObservationIgnored private var connection: NWConnection?
    @ObservationIgnored private let queue = DispatchQueue(label: "cast.send", qos: .userInteractive)
    @ObservationIgnored private var since = Date.now
    /// The phone's own presents when this cast began (PTCastPhonePresents): none should follow (round 12).
    @ObservationIgnored private var presentsSince: UInt64 = 0
    @ObservationIgnored private var timers = false
    /// When the TV last pinged (every 500 ms). Asleep or out of Wi-Fi it may never reset the
    /// connection: silent for `quiet`, it's over, and the game is the phone's again at once.
    @ObservationIgnored private var heard = Date.now
    private static let quiet: TimeInterval = 2

    /// This phone's own id, made once (each TV keeps its pairing under it).
    private static var phoneID: String {
        if let id = UserDefaults.standard.string(forKey: "tv.phoneID") { return id }
        let id = UUID().uuidString
        UserDefaults.standard.set(id, forKey: "tv.phoneID")
        return id
    }

    // MARK: Looking

    /// Every iPhone and iPad casts (30 Dec 2026, round 11: an opened Duo casts once it can, so an
    /// iPad does too; on 29 Dec it was the iPhone's alone); not yet Android. The one gate: the pause menu's
    /// button, Setup's card and the looking all ask here.
    static var onThisDevice: Bool {
        let idiom = UIDevice.current.userInterfaceIdiom
        return idiom == .phone || idiom == .pad
    }

    /// The player has just tapped Connect (Setup): looking is allowed until the pairing sheet goes.
    @ObservationIgnored private var asked = false

    /// The TVs kept from the Keychain (no network): Setup's card and the pause menu's button read
    /// `paired` before anything looks.
    func load() {
        // Dev: `-tv-forget`: no TV paired, as on a phone that never paired one.
        if DevArgs.has("-tv-forget"), !devDone.contains("forget") {
            devDone.insert("forget")
            for p in pairings.peers() { pairings.remove(p.id) }
        }
        paired = pairings.peers()
    }

    /// Starts looking for TVs (idempotent): a game coming up, Setup's card opening. Only with a TV
    /// connected or Connect just tapped; otherwise the network is never touched (see the header).
    func start() {
        guard Self.onThisDevice else { return }
        load()
        // Dev: `-tv-pair` pairs by itself, as Connect would (devSteps).
        guard !paired.isEmpty || asked || DevArgs.has("-tv-pair") else { return }
        guard browser == nil else { return }
        let b = NWBrowser(for: .bonjourWithTXTRecord(type: CastProtocol.service, domain: nil), using: .tcp)
        b.browseResultsChangedHandler = { results, _ in
            let now: [Found] = results.compactMap { r in
                guard case .service(let name, _, _, _) = r.endpoint, case .bonjour(let txt) = r.metadata, let id = txt["id"] else { return nil }
                if txt[CastProtocol.testKey] != nil, !TVCast.listsTestReceivers { return nil }
                return Found(id: id, name: name, endpoint: r.endpoint)
            }
            Task { @MainActor in
                if now.map(\.name) != TVCast.shared.found.map(\.name) { AppLog.note("tv-cast: in reach: %@", now.map(\.name).joined(separator: ", ")) }
                TVCast.shared.found = now
                TVCast.shared.devSteps()
            }
        }
        b.stateUpdateHandler = { s in
            AppLog.note("tv-cast: looking %@", "\(s)")
            // iOS takes it away in the background: a new one once the app is in front.
            if case .failed = s {
                Task { @MainActor in
                    b.cancel()
                    if TVCast.shared.browser === b { TVCast.shared.browser = nil; TVCast.shared.found = [] }
                    repeat { try? await Task.sleep(for: .seconds(1)) } while UIApplication.shared.applicationState != .active
                    TVCast.shared.start()
                }
            }
        }
        b.start(queue: queue)
        browser = b
        guard !timers else { return }
        timers = true
        Timer.scheduledTimer(withTimeInterval: 10, repeats: true) { _ in Task { @MainActor in TVCast.shared.logCounters() } }
        Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { _ in Task { @MainActor in TVCast.shared.watch() } }
    }

    /// Dev: `-tv-pair "<TV name>:<code>"` pairs with that TV once it's found; `-tv-throw` throws the
    /// game to the paired TV once it's within reach (`-tv-throw <seconds>`: brings it back that long after).
    @ObservationIgnored private var devDone: Set<String> = []
    private func devSteps() {
        if let v = DevArgs.value("-tv-pair"), !devDone.contains("pair"), let colon = v.lastIndex(of: ":"),
           let tv = found.first(where: { $0.name == String(v[..<colon]) }) {
            devDone.insert("pair")
            Task { AppLog.note("tv-cast: dev pairing: %@", "\(await pair(with: tv, code: String(v[v.index(after: colon)...])))"); devSteps() }
        }
        if DevArgs.has("-tv-throw"), !devDone.contains("throw"), reachable != nil {
            devDone.insert("throw")
            throwToTV()
            if let back = DevArgs.value("-tv-throw").flatMap(Double.init) {
                Task { try? await Task.sleep(for: .seconds(back)); bringBack() }
            }
        }
    }

    // MARK: Pairing (Setup)

    /// Setup's Connect: the player asks to pair, so the phone may look (the pairing sheet opens).
    func connectAsked() { asked = true; start() }

    /// The pairing sheet has gone: without a TV connected the phone stops looking at once.
    func connectDone() { asked = false; stopUnlessPaired() }

    /// No TV connected and no Connect pending: the browser goes, and with it every network use.
    private func stopUnlessPaired() {
        guard paired.isEmpty, !asked, let b = browser else { return }
        browser = nil
        found = []
        b.cancel()
        AppLog.note("tv-cast: stopped looking (no TV connected)")
    }

    enum PairResult: Equatable { case paired, wrongCode, failed }

    /// Pairs with `tv` by the code it shows. The TV changes its code after three wrong ones.
    func pair(with tv: Found, code typed: String) async -> PairResult {
        let code = CastPair.cleaned(typed)
        let c = connect(tv.endpoint)
        defer { c.cancel() }
        guard await ready(c) else { return .failed }
        let mine = Curve25519.KeyAgreement.PrivateKey()
        let phonePub = mine.publicKey.rawRepresentation
        var b = Data(); b.field(Self.phoneID); b.field(UIDevice.current.name); b.field(phonePub)
        c.send(content: CastProtocol.message(.pair, b), completion: .idempotent)
        guard let (k1, reply) = await Self.message(c), k1 == .pairReply else { return .failed }
        var r = CastReader(reply)
        guard let tvID = r.text(), let tvName = r.text(), let tvPub = r.field(), tvID == tv.id,
              let key = CastPair.key(mine, theirs: tvPub, code: code, phonePub: phonePub, tvPub: tvPub) else { return .failed }
        var p = Data(); p.field(CastPair.proof(key, "phone", phonePub, tvPub))
        c.send(content: CastProtocol.message(.pairProof, p), completion: .idempotent)
        guard let (k2, done) = await Self.message(c) else { return .failed }
        if k2 == .refused { return .wrongCode }
        var d = CastReader(done)
        guard k2 == .pairDone, let tag = d.field(), CastPair.check(tag, key, "tv", phonePub, tvPub) else { return .failed }
        // Both must agree: the TV keeps the pairing and says so before this phone keeps it.
        var cf = Data(); cf.field(CastPair.proof(key, "phone confirms", phonePub, tvPub))
        c.send(content: CastProtocol.message(.pairConfirm, cf), completion: .idempotent)
        guard let (k3, stored) = await Self.message(c), k3 == .pairStored else { AppLog.note("tv-cast: %@ didn't keep the pairing", tvName); return .failed }
        var st = CastReader(stored)
        guard let tag2 = st.field(), CastPair.check(tag2, key, "tv stored", phonePub, tvPub),
              pairings.add(CastPeer(id: tvID, name: tvName), key: key) else { return .failed }
        paired = pairings.peers()
        AppLog.note("tv-cast: paired with %@", tvName)
        return .paired
    }

    func unpair(_ id: String) {
        if connection != nil, paired.first(where: { $0.id == id })?.name == tv { bringBack() }
        pairings.remove(id)
        paired = pairings.peers()
        stopUnlessPaired()
    }

    // MARK: Casting

    /// The button: to the TV, or back to the phone.
    func toggle() { if tv != nil { bringBack() } else { throwToTV() } }

    func throwToTV() {
        guard let tv = reachable, let key = pairings.key(for: tv.id), connection == nil, !connecting, rejoining == nil else { return }
        connecting = true
        let c = connect(tv.endpoint)
        connection = c
        Task {
            // A TV that takes the connection but never answers is cut off: the button never stays dead.
            let cutoff = Task { if (try? await Task.sleep(for: .seconds(CastProtocol.handshake))) != nil { c.cancel() } }
            let ok = await prove(c, tv: tv, key: key)
            cutoff.cancel()
            connecting = false
            guard connection === c else { return }
            guard ok else { handBack(c, "\(tv.name) didn't take us"); return }
            since = .now
            begin(c, on: tv)
            AppLog.note("tv-cast: playing on %@", tv.name)
        }
    }

    /// A proven connection: the game's picture and sound go to it, from a whole first frame.
    private func begin(_ c: NWConnection, on tv: Found) {
        c.stateUpdateHandler = { s in
            if case .failed(let e) = s { Task { @MainActor in TVCast.shared.lost(c, "the TV went: \(e)") } }
            if case .cancelled = s { Task { @MainActor in TVCast.shared.handBack(c, "closed") } }
        }
        castingTo = tv
        heard = .now
        presentsSince = PTCastPhonePresents()
        PTCastStart({ data in c.send(content: data, completion: .idempotent) }, true)
        sendLook(c, force: true)
        playing(on: tv.name)
        read(c)
    }

    /// The TV it is casting to, for rejoining it (`lost`).
    @ObservationIgnored private var castingTo: Found?
    /// Trying the same TV again after the network dropped it (`lost`).
    @ObservationIgnored private var rejoining: Task<Void, Never>?

    /// The connection failed or went silent, nobody meant it (a Wi-Fi blip, the phone's network
    /// changing): the phone keeps casting and tries its TV again for `CastProtocol.grace`, which holds the last
    /// frame as long; back, it goes on from a whole frame, the player none the wiser; not back, the game
    /// is the phone's again. A TV that closed the stream itself (another phone took the screen, the app
    /// quit) is never rejoined: that's `handBack`.
    private func lost(_ c: NWConnection, _ why: String) {
        guard connection === c, rejoining == nil, let tv = castingTo, let key = pairings.key(for: tv.id) else { handBack(c, why); return }
        AppLog.note("tv-cast: lost %@ (%@); trying it again", tv.name, why)
        PTCastStop()
        connection = nil
        c.cancel()
        rejoining = Task {
            let until = Date.now.addingTimeInterval(CastProtocol.grace)
            while Date.now < until, !Task.isCancelled {
                let n = connect((reachable?.id == tv.id ? reachable : nil)?.endpoint ?? tv.endpoint)
                // No try outlives the window: a TV that took the connection but never answers is cut off.
                let cutoff = Task { if (try? await Task.sleep(for: .seconds(max(until.timeIntervalSinceNow, 0)))) != nil { n.cancel() } }
                let ok = await prove(n, tv: tv, key: key)
                cutoff.cancel()
                if ok, Date.now < until, !Task.isCancelled {
                    rejoining = nil
                    connection = n
                    begin(n, on: tv)
                    AppLog.note("tv-cast: back on %@", tv.name)
                    return
                }
                n.cancel()
                try? await Task.sleep(for: .milliseconds(300))
            }
            guard !Task.isCancelled else { return }
            rejoining = nil
            AppLog.note("tv-cast: the game is the phone's again (%@ didn't come back)", tv.name)
            castingTo = nil
            playing(on: nil)
        }
    }

    /// The picture settings the phone applies to the game, so the TV draws it as the phone would
    /// (CastProtocol.Kind.look): the Scanlines setting, the one there is (one for every game; no
    /// aspect correction or filter in play). Sent as casting starts and whenever it changes.
    private var lookSent: UInt8?
    private var lookWatch: NSObjectProtocol?
    private func sendLook(_ c: NWConnection, force: Bool = false) {
        let on: UInt8 = (UserDefaults.standard.object(forKey: ScanlinesSetting.key) as? Int ?? ScanlinesSetting.standard) == ScanlinesSetting.off ? 0 : 1
        if lookWatch == nil {
            lookWatch = NotificationCenter.default.addObserver(forName: UserDefaults.didChangeNotification, object: nil, queue: .main) { _ in
                Task { @MainActor in if let c = TVCast.shared.connection { TVCast.shared.sendLook(c) } }
            }
        }
        guard force || on != lookSent else { return }
        lookSent = on
        c.send(content: CastProtocol.message(.look, Data([on])), completion: .idempotent)
        AppLog.note("tv-cast: scanlines %@ on the TV", on == 1 ? "on" : "off")
    }

    /// The button pressed while casting: the game is the phone's again.
    func bringBack() {
        if let c = connection { handBack(c, "brought back", bye: true) } else { stopRejoining("brought back") }
    }

    /// Pressed back, or the game ended, while trying to rejoin: the trying stops, the game is the phone's.
    private func stopRejoining(_ why: String) {
        guard let r = rejoining else { return }
        r.cancel()
        rejoining = nil
        castingTo = nil
        playing(on: nil)
        AppLog.note("tv-cast: the game is the phone's again (%@)", why)
    }

    /// The game's session ended while casting (Leave game, another game, the crash catch's restart):
    /// the TV is told, so it goes back to its loop at once rather than holding the last frame.
    func gameEnded() { if let c = connection { handBack(c, "the game ended", bye: true) } else { stopRejoining("the game ended") } }

    /// The handshake's second half: both prove the pairing (the TV first), then the TV's welcome.
    private func prove(_ c: NWConnection, tv: Found, key: SymmetricKey) async -> Bool {
        guard await ready(c) else { return false }
        let nP = CastPair.nonce()
        var b = Data(); b.field(Self.phoneID); b.field(nP)
        c.send(content: CastProtocol.message(.auth, b), completion: .idempotent)
        guard let (k, body) = await Self.message(c), k == .challenge else { return false }
        var r = CastReader(body)
        guard let tvID = r.text(), let nT = r.field(), let tag = r.field(), tvID == tv.id, CastPair.check(tag, key, "tv", nP, nT) else { return false }
        var p = Data(); p.field(CastPair.proof(key, "phone", nP, nT))
        c.send(content: CastProtocol.message(.authProof, p), completion: .idempotent)
        guard let (w, _) = await Self.message(c), w == .welcome else { return false }
        return true
    }

    private func watch() {
        guard let c = connection, tv != nil, Date.now.timeIntervalSince(heard) > Self.quiet else { return }
        lost(c, String(format: "the TV silent for %.0f s", Date.now.timeIntervalSince(heard)))
    }

    /// The TV is gone (any reason) or the button brought the game back: casting stops, the phone's
    /// picture, sound and controls are back, and the game goes on exactly where it was. Nothing else
    /// is touched. A deliberate end (`bye`) tells the TV first (CastProtocol.Kind.bye), so it goes
    /// straight back to its loop; an app killed or asleep can't, and the TV's silence rule ends it.
    private func handBack(_ c: NWConnection, _ why: String, bye: Bool = false) {
        guard connection === c else { return }
        AppLog.note("tv-cast: the game is the phone's again (%@); the phone drew %llu frames while casting", why, PTCastPhonePresents() - presentsSince)
        PTCastStop()
        let back = PTCastPhonePresents()
        Task { try? await Task.sleep(for: .seconds(3)); AppLog.note("tv-cast: back on the phone, %llu frames drawn in 3 s", PTCastPhonePresents() - back) }
        connection = nil
        connecting = false
        castingTo = nil
        playing(on: nil)
        guard bye else { c.cancel(); return }
        var b = Data(); b.field(why)
        c.send(content: CastProtocol.message(.bye, b), completion: .contentProcessed { _ in c.cancel() })
    }

    /// Casting or not: the phone kept awake while it is (the game is on the TV; nobody touches the phone for a while).
    private func playing(on tv: String?) {
        self.tv = tv
        UIApplication.shared.isIdleTimerDisabled = tv != nil
    }

    // MARK: The wire

    private func connect(_ endpoint: NWEndpoint) -> NWConnection {
        CastProtocol.holdStandardStreams()
        let params = NWParameters.tcp
        (params.defaultProtocolStack.transportProtocol as? NWProtocolTCP.Options)?.noDelay = true
        let c = NWConnection(to: endpoint, using: params)
        c.start(queue: queue)
        return c
    }

    /// Ready within a few seconds, or not at all.
    private func ready(_ c: NWConnection) async -> Bool {
        await withCheckedContinuation { (k: CheckedContinuation<Bool, Never>) in
            let once = Once(k)
            c.stateUpdateHandler = { s in
                switch s {
                case .ready: once.resume(true)
                case .failed, .cancelled, .waiting: once.resume(false)
                default: break
                }
            }
            if c.state == .ready { once.resume(true) }
            queue.asyncAfter(deadline: .now() + 5) { once.resume(false) }
        }
    }

    /// One whole message (u32 length, u8 kind, body), or nil: the handshake's turns.
    nonisolated private static func message(_ c: NWConnection) async -> (CastProtocol.Kind, Data)? {
        await withCheckedContinuation { (k: CheckedContinuation<(CastProtocol.Kind, Data)?, Never>) in
            c.receive(minimumIncompleteLength: 4, maximumLength: 4) { d, _, _, err in
                guard let d, d.count == 4, err == nil else { k.resume(returning: nil); return }
                let n = Int(d.withUnsafeBytes { $0.loadUnaligned(as: UInt32.self).littleEndian })
                guard n >= 1, n < 4096 else { k.resume(returning: nil); return }
                c.receive(minimumIncompleteLength: n, maximumLength: n) { body, _, _, err in
                    guard let body, body.count == n, err == nil, let kind = CastProtocol.Kind(rawValue: body[body.startIndex]) else { k.resume(returning: nil); return }
                    k.resume(returning: (kind, Data(body.dropFirst())))
                }
            }
        }
    }

    /// The TV's messages while casting: PING -> PONG at once on the network queue. The TV closing
    /// the stream (its app gone, or another phone taking the screen: whoever casts last has it) hands
    /// the game back at once, not after the silence.
    nonisolated private func read(_ c: NWConnection) {
        c.receive(minimumIncompleteLength: 4, maximumLength: 4) { d, _, done, err in
            guard let d, d.count == 4, err == nil else {
                if done || err != nil { Task { @MainActor in TVCast.shared.handBack(c, "the TV ended the stream") } }
                return
            }
            let n = Int(d.withUnsafeBytes { $0.loadUnaligned(as: UInt32.self).littleEndian })
            guard n >= 1, n < 4096 else { c.cancel(); return }
            c.receive(minimumIncompleteLength: n, maximumLength: n) { body, _, _, err in
                guard let body, body.count == n, err == nil else { return }
                let tPhone = CastProtocol.now()
                if CastProtocol.Kind(rawValue: body[body.startIndex]) == .ping {
                    Task { @MainActor in if TVCast.shared.connection === c { TVCast.shared.heard = .now } }
                    c.send(content: CastProtocol.message(.pong, body.dropFirst().prefix(8) + CastProtocol.u64(tPhone)), completion: .idempotent)
                }
                self.read(c)
            }
        }
    }

    private func logCounters() {
        guard connection != nil, tv != nil else { return }
        let c = PTCastCounters(), secs = max(1, Date.now.timeIntervalSince(since))
        func kbs(_ k: String) -> Double { (c[k]?.doubleValue ?? 0) / secs / 1024 }
        let line = String(format: "tv-cast: %.0f s, %d frames; frames %.1f KB/s sent (%.1f before LZ4), audio %.1f KB/s; the phone drew %llu",
                          secs, c["frames"]?.intValue ?? 0, kbs("frameBytesSent"), kbs("frameBytesRaw"), kbs("audioBytes"),
                          PTCastPhonePresents() - presentsSince)
        AppLog.note("%@", line)
        try? line.write(to: Paths.documents.appendingPathComponent("tv-cast.txt"), atomically: true, encoding: .utf8)
    }
}

/// A continuation resumed once, whoever comes first (the state, or the time running out).
private final class Once<T: Sendable>: @unchecked Sendable {
    private var k: CheckedContinuation<T, Never>?
    private let lock = NSLock()
    init(_ k: CheckedContinuation<T, Never>) { self.k = k }
    func resume(_ v: T) { lock.lock(); let c = k; k = nil; lock.unlock(); c?.resume(returning: v) }
}
