// Android: hints/AppProof.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import DeviceCheck
import CryptoKit

/// Proof that a hint request comes from a genuine copy of PointyClicky on a
/// real device (Apple's App Attest), so nothing copied out of the published
/// code can spend hints. Once per install: make a key, have Apple vouch for
/// it against a challenge from our server. Every request after: sign the exact
/// body with that key. The simulator can't attest; in debug builds it uses the
/// developer's token from the launch environment (PC_DEV_TOKEN), which is a
/// secret on the Mac, never in the code.
///
/// App Attest never stops a paying player (11 Nov 2026): when it can't prove
/// anything, the request carries the subscription or a Hint Pass instead
/// (`fallback`, below, for a hint and the shelf's token alike; docs/HINTS.md,
/// "When something fails").
actor AppProof {
    static let shared = AppProof()

    private let service = DCAppAttestService.shared
    private let keyName = "attestKeyID"
    /// After a failure that isn't the network, attest rests a while: making a
    /// new key with Apple on every hint would only fail the same way, slower.
    private var restUntil: Date?

    enum Unproven: Error { case unsupported, resting }

    /// Headers that prove this request, signed over `body`. Throws when this
    /// phone can't prove itself right now; the caller falls back.
    func headers(for body: Data) async throws -> [String: String] {
        guard service.isSupported else {
            #if DEBUG
            if let token = ProcessInfo.processInfo.environment["PC_DEV_TOKEN"] { return ["X-PC-Dev": token] }
            #endif
            throw Unproven.unsupported
        }
        if let restUntil, restUntil > .now { throw Unproven.resting }
        do {
            return try await signed(body)
        } catch let error as URLError {
            throw error                                   // the network, not the key: no rest
        } catch {
            restUntil = .now.addingTimeInterval(30 * 60)
            throw error
        }
    }

    private func signed(_ body: Data) async throws -> [String: String] {
        let hash = Data(SHA256.hash(data: body))
        var keyId = try await attestedKey()
        let assertion: Data
        do {
            assertion = try await service.generateAssertion(keyId, clientDataHash: hash)
        } catch let error as DCError where error.code == .invalidKey || error.code == .invalidInput {
            // The remembered key isn't on this phone's chip any more: a backup
            // restored onto a new iPhone, or the app signed differently (the studio's            // dev build over the App Store one, 10 Nov 2026). Make a new one, once.
            AppLog.note("appproof: key gone (%d), attesting again", error.code.rawValue)
            forget()
            keyId = try await attestedKey()
            assertion = try await service.generateAssertion(keyId, clientDataHash: hash)
        }
        return ["X-PC-Key": keyId, "X-PC-Assertion": assertion.base64EncodedString()]
    }

    /// The server didn't know the key (wiped, or the app was reinstalled): start again.
    func forget() {
        UserDefaults.standard.removeObject(forKey: keyName)
        restUntil = nil
    }

    private func attestedKey() async throws -> String {
        if let id = UserDefaults.standard.string(forKey: keyName) { return id }
        let keyId = try await service.generateKey()
        let challenge = try await post("v1/attest/challenge", [:])["challenge"] as? String ?? ""
        guard let challengeData = Data(base64Encoded: challenge) else { throw URLError(.badServerResponse) }
        let attestation = try await service.attestKey(keyId, clientDataHash: Data(SHA256.hash(data: challengeData)))
        let reply = try await post("v1/attest/register", ["keyId": keyId, "attestation": attestation.base64EncodedString(), "challenge": challenge])
        guard reply["ok"] as? Bool == true else { throw Refused.attestation }
        UserDefaults.standard.set(keyId, forKey: keyName)
        AppLog.note("appproof: attested (%@)", reply["env"] as? String ?? "?")
        return keyId
    }

    /// The server looked at Apple's attestation and said no.
    enum Refused: Error { case attestation }

    private func post(_ path: String, _ body: [String: String]) async throws -> [String: Any] {
        let (data, code) = try await Server.post(path, body)
        if code == 401 { throw Refused.attestation }
        guard code == 200 else { throw URLError(.badServerResponse) }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
    }
}

// MARK: The fallback

/// What else shows a request is ours, beside App Attest or in its place (SERVER.md §4 and §7):
/// one place for a hint (NudgeAI.send) and the shelf's token (ShelfPass.ask), so a header renamed
/// or a new proof reaches both (recce 1 Dec, A1).
extension AppProof {
    #if DEBUG
    /// Dev: `-proof-fallback` skips App Attest and takes the fallback. The simulator keeps its dev
    /// token, which is what lets the server take a transaction from Xcode's local test store (see
    /// `-plus-jws` in Plus).
    nonisolated static var forcedFallback: Bool { DevArgs.has("-proof-fallback") }
    #endif

    /// The purchases that go with a request, and the fallback's own word: PointyClicky+'s
    /// transaction (X-PC-Transaction), a Hint Pass's (X-PC-Pass), and, when `why` is given (App Attest
    /// couldn't prove this phone), `X-PC-Proof: subscription; <why>`. `passFor`: that game's pass, if
    /// held; nil: the first pass held (the shelf names no game). Also says whose pass went.
    /// `askStore: false` sends only the purchases the phone already knows, never waiting on the store: for a
    /// case file or a report, whose own proof is App Attest and whose answer can't wait (a store that never
    /// answers, as an unsigned-in phone's, held the case file past its 6 s wait: 27 Dec 2026).
    @MainActor static func fallback(why: String?, passFor game: String?, askStore: Bool = true) async -> (headers: [String: String], passGame: String?) {
        var h: [String: String] = [:]
        #if DEBUG
        if forcedFallback, let token = ProcessInfo.processInfo.environment["PC_DEV_TOKEN"] { h["X-PC-Dev"] = token }
        #endif
        let plus = Plus.shared
        if askStore, plus.receipt == nil { await plus.refresh() }   // the store may not have answered yet
        var receipt = plus.receipt
        #if DEBUG
        if Plus.testingFree { receipt = nil }                   // the server sees a phone without PointyClicky+
        #endif
        if let receipt { h["X-PC-Transaction"] = receipt }
        let pass: (game: String, jws: String)?
        if let game {
            pass = plus.holdsPass(game) ? plus.passes[game].map { (game, $0) } : nil
        } else {
            pass = plus.passes.sorted { $0.key < $1.key }.first { plus.holdsPass($0.key) }.map { ($0.key, $0.value) }
        }
        if let pass { h["X-PC-Pass"] = pass.jws }
        if let why { h["X-PC-Proof"] = "subscription; \(why)" }
        return (h, pass?.game)
    }

    /// A short word for why proof failed, for the server's counts (nothing that identifies anyone).
    nonisolated static func word(for error: Error) -> String {
        switch error {
        case Unproven.unsupported: return "unsupported"
        case Unproven.resting: return "resting"
        case Refused.attestation: return "attestation refused"
        case let e as DCError: return "dcerror \(e.code.rawValue)"
        case let e as URLError: return "network \(e.code.rawValue)"
        default: return "other"
        }
    }
}
