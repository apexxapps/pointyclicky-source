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
/// anything, NudgeAI sends the subscription instead (see NudgeAI.send and
/// docs/HINTS.md, "When something fails").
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
            NSLog("appproof: key gone (%d), attesting again", error.code.rawValue)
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
        NSLog("appproof: attested (%@)", reply["env"] as? String ?? "?")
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
