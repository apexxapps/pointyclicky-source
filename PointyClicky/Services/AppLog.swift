// Android: services/AppLog.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import UIKit

/// The app's own diagnostic lines, kept (24 Dec 2026): every line the app writes for
/// itself goes through `AppLog.note` (Swift) or the bridge's `PTLog` (PTScummVM.mm, through
/// `PTScummVM.logSink`), which says it to the system log as NSLog did, scrubs it, and keeps it
/// in a ring on disk: the last `keep` lines of the last `window`, whichever is less, in
/// Library/Caches (never backed up, never in iCloud). Nothing leaves the phone by itself: only
/// Setup's "Something wrong? Tell us", its log ticked (ProblemReport), sends it, scrubbed again, after the player
/// has seen exactly what goes. ScummVM's warnings come too, through the bridge's gate (pt_host.h,
/// WarningGate: so many a session and no more); its debug lines never.
final class AppLog: @unchecked Sendable {
    /// At most this many lines, and none older than `window`.
    static let keep = 500
    static let window: TimeInterval = 24 * 3600
    /// A line longer than this is cut (one line never pushes the rest out).
    static let lineMax = 600
    /// Lines never kept, only said: what was typed key by key, and the dev rigs' floods.
    static let unkept: Set<String> = ["type", "type-steps", "pinch", "pointer", "mouse step"]

    /// A line, NSLog's way: a format and its arguments; a line with no arguments is taken as
    /// it is (a `%` in a game's name is never read as a format).
    static func note(_ format: String, _ args: CVarArg...) {
        shared.add(args.isEmpty ? format : String(format: format, arguments: args))
    }

    /// Something the player typed (the type box's Send, the Games search): scrubbed from every
    /// line while the app runs, and never written down anywhere itself.
    static func typed(_ text: String) {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard t.count >= Scrub.shortest else { return }
        shared.lock.lock(); defer { shared.lock.unlock() }
        shared.typedTexts.removeAll { $0 == t }
        // A search typed letter by letter is one search: the longer of the two is kept.
        if let last = shared.typedTexts.last, last.hasPrefix(t) || t.hasPrefix(last) {
            shared.typedTexts[shared.typedTexts.count - 1] = t.count > last.count ? t : last
        } else {
            shared.typedTexts.append(t)
        }
        if shared.typedTexts.count > 20 { shared.typedTexts.removeFirst() }
    }

    /// The bridge's lines come here too, from the first moment (PointyClickyApp.init).
    /// The device's name is read here, on the main thread, once.
    @MainActor static func start() {
        let device = UIDevice.current
        shared.lock.lock()
        shared.device = device.name == device.model ? nil : device.name
        shared.lock.unlock()
        PTScummVM.logSink = { line in AppLog.shared.add(line) }
    }

    /// The lines kept, oldest first, scrubbed again with everything known now.
    static func lines() -> [String] { shared.current() }

    /// Lines from elsewhere in a report (its head, Diagnostics) scrubbed as the kept lines are.
    static func scrubbed(_ lines: [String]) -> [String] { shared.scrub(lines) }

    // MARK: The ring

    static let shared = AppLog(file: FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
                                        .appendingPathComponent("AppLog/log.txt"))

    private let lock = NSLock()
    private let file: URL
    private var ring: [String] = []
    private var loaded = false
    private var written = 0
    private var typedTexts: [String] = []
    private var device: String?
    /// The last kept line's text (no stamp), and how many times since it came again.
    private var lastText = ""
    private var repeats = 0
    private var repeatedAt = Date()

    init(file: URL) { self.file = file }

    /// Every stamp in a report (the lines', Diagnostics'): UTC, sorting as text.
    static let stamp: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX"); f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return f
    }()

    /// A line said and kept (`now`: for the checks).
    func add(_ line: String, now: Date = Date()) {
        NSLog("%@", line)
        let tag = line.split(separator: ":", maxSplits: 1).first.map { String($0) } ?? ""
        guard !Self.unkept.contains(tag) else { return }
        lock.lock(); defer { lock.unlock() }
        loadIfNeeded(now: now)
        let clean = Scrub.text(String(line.prefix(Self.lineMax)), secrets: secrets()).replacingOccurrences(of: "\n", with: " ⏎ ")
        // The same line again (the hint reader's every two seconds): counted, not kept, so the ring
        // holds hours rather than minutes; said as one line when another comes, or every `repeatsSaid`.
        if clean == lastText {
            repeats += 1; repeatedAt = now
            if repeats >= Self.repeatsSaid { keepRepeats() }
            return
        }
        keepRepeats()
        lastText = clean
        keep("\(Self.stamp.string(from: now)) \(clean)")
    }

    /// A run of the same line is said once in this many.
    static let repeatsSaid = 100
    static func repeatsLine(_ n: Int) -> String { "(the line before, \(n) more time\(n == 1 ? "" : "s") to here)" }

    private func keepRepeats() {
        guard repeats > 0 else { return }
        keep("\(Self.stamp.string(from: repeatedAt)) \(Self.repeatsLine(repeats))")
        repeats = 0
    }

    private func keep(_ kept: String) {
        ring.append(kept)
        if ring.count > Self.keep { ring.removeFirst(ring.count - Self.keep) }
        append(kept)
    }

    func current(now: Date = Date()) -> [String] {
        lock.lock(); defer { lock.unlock() }
        loadIfNeeded(now: now)
        let since = Self.stamp.string(from: now.addingTimeInterval(-Self.window))
        let s = secrets()
        let pending = repeats > 0 ? ["\(Self.stamp.string(from: repeatedAt)) \(Self.repeatsLine(repeats))"] : []
        return (ring + pending).filter { $0 >= since }.map { Scrub.text($0, secrets: s) }
    }

    func scrub(_ lines: [String]) -> [String] {
        lock.lock(); defer { lock.unlock() }
        let s = secrets()
        return lines.map { Scrub.text($0, secrets: s) }
    }

    /// Last time's lines, those still in the window (the stamp sorts as text).
    private func loadIfNeeded(now: Date) {
        guard !loaded else { return }
        loaded = true
        let since = Self.stamp.string(from: now.addingTimeInterval(-Self.window))
        let old = (try? String(contentsOf: file, encoding: .utf8))?.split(separator: "\n").map(String.init) ?? []
        ring = Array(old.filter { $0 >= since }.suffix(Self.keep))
        rewrite()
    }

    /// One line onto the file; past twice the ring, the file is written again from the ring.
    private func append(_ line: String) {
        written += 1
        guard written < Self.keep, let h = try? FileHandle(forWritingTo: file) else { rewrite(); return }
        defer { try? h.close() }
        _ = try? h.seekToEnd()
        try? h.write(contentsOf: Data((line + "\n").utf8))
    }

    private func rewrite() {
        written = 0
        let fm = FileManager.default
        try? fm.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? Data(ring.map { $0 + "\n" }.joined().utf8).write(to: file, options: .atomic)
    }

    /// What's taken out by name: the GOG account's name, the device's own name (when it isn't
    /// just "iPhone"), and what was typed this run. Called inside the lock.
    private func secrets() -> [Scrub.Secret] {
        var out: [Scrub.Secret] = typedTexts.map { .init(text: $0, label: "[typed]") }
        if let gog = UserDefaults.standard.string(forKey: GOGAccount.nameKey) { out.append(.init(text: gog, label: "[gog name]")) }
        if let device { out.append(.init(text: device, label: "[device]")) }
        return out
    }
}

/// What never leaves the phone in a problem report, taken out of every line: emails, the GOG
/// name, anything typed, the device's name, a link's query (its tokens), long tokens, and the
/// app's own folder on this phone (a path's container and user name). Pure, for `-sync-test`.
enum Scrub {
    struct Secret { let text: String; let label: String }
    /// Shorter typed words are left (taking "go" out of every line would say nothing and mangle the rest).
    static let shortest = 3

    static func text(_ line: String, secrets: [Secret]) -> String {
        var s = line
        for secret in secrets.sorted(by: { $0.text.count > $1.text.count }) where secret.text.count >= shortest {
            s = s.replacingOccurrences(of: secret.text, with: secret.label, options: .caseInsensitive)
        }
        for (pattern, with) in rules {
            s = s.replacingOccurrences(of: pattern, with: with, options: .regularExpression)
        }
        return s
    }

    /// In order: links keep scheme, host and path; then addresses, bearer tokens, `key=value`
    /// secrets, this phone's own folders, and long mixed-case tokens (a path is never one: no `/`).
    private static let rules: [(String, String)] = [
        (#"(https?://[^\s?#"'<>]+)[?#][^\s"'<>]*"#, "$1?[…]"),
        (#"[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}"#, "[email]"),
        (#"(?i)\b(bearer)\s+[^\s,;)]+"#, "$1 [token]"),
        (#"(?i)\b(token|access_token|refresh_token|code|key|secret|password|auth|session_id)=[^\s&,;)]+"#, "$1=[…]"),
        (#"/(?:private/)?var/mobile/Containers/(?:Data|Shared/AppGroup)/(?:Application/)?[0-9A-Fa-f\-]{36}"#, "~"),
        (#"/Users/[^/\s]+/Library/Developer/CoreSimulator/Devices/[0-9A-Fa-f\-]{36}/data/Containers/Data/Application/[0-9A-Fa-f\-]{36}"#, "~"),
        (#"/Users/[^/\s]+/"#, "/Users/[me]/"),
        (#"(?=[A-Za-z0-9+=_\-]*[0-9])(?=[A-Za-z0-9+=_\-]*[A-Z])(?=[A-Za-z0-9+=_\-]*[a-z])[A-Za-z0-9+=_\-]{32,}"#, "[token]"),
    ]
}
