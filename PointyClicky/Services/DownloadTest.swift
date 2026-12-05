// Android: app/DownloadTest.kt (android/app/src/main/java/app/apexx/pointyclicky/)
#if DEBUG
import Foundation

/// `-dl-test <url>` (docs/DOWNLOADS.md's proof): the app's own Downloader
/// brings a file down from the local test server (tools/dltest/server.py),
/// exactly as a game's download comes, under `-dl-game`'s bar (default "sky"),
/// and writes how it went to dl-test.txt in Documents: each change of the
/// bar's stage, and at the end the file's md5 against the server's. A link the
/// server refuses is renewed from its /fresh, as GOG's downlink is. Run again
/// with the same flags after the app is killed: it carries on from what's kept.
enum DownloadTest {
    @MainActor static func run(_ url: URL) {
        let id = DevArgs.value("-dl-game") ?? "sky"
        let out = Paths.documents.appendingPathComponent("dl-test.txt")
        @Sendable func say(_ line: String) {
            NSLog("dl-test: %@", line)
            let stamped = "\(ISO8601DateFormatter().string(from: Date())) \(line)\n"
            if let h = try? FileHandle(forWritingTo: out) { _ = try? h.seekToEnd(); try? h.write(contentsOf: Data(stamped.utf8)); try? h.close() }
            else { try? stamped.write(to: out, atomically: true, encoding: .utf8) }
        }
        var base = URLComponents(url: url, resolvingAgainstBaseURL: false)!
        base.path = ""; base.query = nil
        let server = base.url!
        Installs.shared.stage[id] = .downloading(0)
        Installs.shared.begin(id)
        say("start \(id) \(url.absoluteString) kept \(Downloader.size(Downloader.dataURL(id)) / 1_048_576) MB in data")
        // The bar's stage, each time it changes (Downloading / Waiting for a connection), with its percentage.
        let watching = Task { @MainActor in
            var last = ""
            while !Task.isCancelled {
                if let s = Installs.shared.stage[id] {
                    let now = "\(s.label) \(s.percent.map { "\($0 / 10 * 10)%" } ?? "")"
                    if now != last { say("stage \(now)"); last = now }
                }
                try? await Task.sleep(for: .seconds(1))
            }
        }
        Task {
            let start = Date()
            let fetch = Downloader.Fetch(id: id, url: url, renew: {
                guard let (d, _) = try? await URLSession.shared.data(from: server.appendingPathComponent("fresh")) else { return nil }
                let fresh = URL(string: String(decoding: d, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines))
                say("renewed: \(fresh?.absoluteString ?? "none")")
                return fresh
            }, md5InETag: true)
            do {
                let file = try await Downloader.shared.download(fetch) { w, t in
                    Task { @MainActor in
                        if t > 0 { Installs.shared.downloading(id, Double(w) / Double(t)) }
                    }
                }
                let got = Downloader.md5(of: file) ?? "-"
                let want = (try? await URLSession.shared.data(from: server.appendingPathComponent("md5"))).map { String(decoding: $0.0, as: UTF8.self) }?
                    .trimmingCharacters(in: .whitespacesAndNewlines) ?? "-"
                say("DONE \(Downloader.size(file)) bytes md5 \(got) server \(want) \(got == want ? "MATCH" : "MISMATCH") in \(Int(Date().timeIntervalSince(start))) s")
            } catch {
                say("ENDED \(error.localizedDescription)")
            }
            Downloader.clear(id)
            watching.cancel()
            _ = Installs.shared.end(id)
        }
    }
}
#endif
