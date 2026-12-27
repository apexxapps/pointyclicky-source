// Android: services/Diagnostics.kt
import Foundation
import MetricKit
import UIKit

/// What a problem report says besides the app's own lines (26 Dec 2026: "if they're going to
/// attach logs, they should be comprehensive and able to answer most questions"). A player's King's
/// Quest VII ended five times seconds after it started, and the log could only say it went, not why.
/// Three parts, all read on the phone and sent only with the report (ProblemReport), scrubbed as the
/// lines are:
/// - **How recent runs ended** (`Ends`): a run that went while a game was playing (`LastSession`, a
///   marker written as play starts and cleared as the play screen goes), and what iOS itself says
///   about it later through MetricKit: a crash's exception, signal and the top of its stack, a hang,
///   and its daily count of how the app's runs ended (the memory limit, the watchdog…). Each is said
///   in the log too, as it is learned.
/// - **The device now** (`state`): memory (the device's, what this app holds and may still take, the
///   low-memory warnings since opening), free storage, heat, Low Power Mode, Controls, and the games
///   played last with the copy ScummVM found and their saves' slots, sizes and dates (never a save's
///   name or contents).
/// - The engine's own warnings come into the log itself (the bridge's WarningGate, pt_host.h).
/// Low-memory warnings, heat and Low Power Mode changes are said in the log as they happen.
enum Diagnostics {

    // MARK: Start

    /// At launch, straight after AppLog.start: the last run's marker read, MetricKit asked, the phone watched.
    @MainActor static func start() {
        AppLog.note("app: opened, %@ (%@), %@", AppLinks.version, AppLinks.build, memorySaid())
        let lastRun = LastSession.atLaunch()
        CrashCatch.atLaunch(lastRun: lastRun)   // a load the last run died in: Home's ask (CrashCatch)
        MXMetricManager.shared.add(MetricWatch.shared)
        let center = NotificationCenter.default
        center.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated {
                memoryWarnings += 1
                AppLog.note("memory: iOS warned this app it is low on memory (%d since opening); %@", memoryWarnings, memorySaid())
            }
        }
        center.addObserver(forName: ProcessInfo.thermalStateDidChangeNotification, object: nil, queue: .main) { _ in
            AppLog.note("heat: %@", heatSaid(ProcessInfo.processInfo.thermalState))
        }
        center.addObserver(forName: .NSProcessInfoPowerStateDidChange, object: nil, queue: .main) { _ in
            AppLog.note("power: Low Power Mode %@", ProcessInfo.processInfo.isLowPowerModeEnabled ? "on" : "off")
        }
    }

    /// iOS's low-memory warnings since the app opened.
    @MainActor private(set) static var memoryWarnings = 0

    // MARK: The device now

    /// The report's lines about the device and the games played last, as of now.
    @MainActor static func state(library: Library?) -> [String] {
        let info = ProcessInfo.processInfo
        var out = [
            "Memory: \(memorySaid()), \(memoryWarnings) low-memory warning\(memoryWarnings == 1 ? "" : "s") since opening",
            "Storage: \(freeStorage().map { "\(bytes($0)) free" } ?? "unknown")",
            "Heat: \(heatSaid(info.thermalState)) · Low Power Mode: \(info.isLowPowerModeEnabled ? "on" : "off")",
            "Controls: \(controlsSaid)",
        ]
        guard let library else { return out }
        for game in library.games.prefix(recentGames) where library.lastPlayed(game) != nil {
            out.append(contentsOf: gameLines(game, library: library))
        }
        return out
    }

    /// How many of the games played last the report describes.
    static let recentGames = 3
    /// And how many of each game's saves, newest first (the case file offers as many: CaseFile.manifest).
    static let savesListed = 12

    @MainActor private static func gameLines(_ game: Game, library: Library) -> [String] {
        let copy = library.copy(of: game)
        let found = copySaid(game, library: library)
        let played = library.lastPlayed(game).map { stamp.string(from: $0) } ?? "-"
        var out = ["\(game.id) · engine \(copy?.engine.isEmpty == false ? copy!.engine : game.engineID) · copy: \(found) · last played \(played) UTC"]
        let files = SaveFiles.files(for: game)
        let saves = library.saves(for: game)
        out.append("  saves: \(saves.count)\(saves.count > savesListed ? ", the newest \(savesListed)" : "")")
        for save in saves.prefix(savesListed) {
            let kind = SaveFiles.kind(slot: save.slot, name: save.description)
            let size = files[save.slot].flatMap { try? $0.resourceValues(forKeys: [.fileSizeKey]).fileSize }
            out.append("  slot \(save.slot) \(kind) \(size.map { bytes(Int64($0)) } ?? "no file") \(stamp.string(from: save.date))")
        }
        return out
    }

    /// The copy ScummVM found, said shortly ("kq7, CD, DOS, English"), or "not identified" (the case file's copy details too).
    @MainActor static func copySaid(_ game: Game, library: Library) -> String {
        library.copy(of: game).map { c in [c.game, c.extra, c.platform, c.language].filter { !$0.isEmpty }.joined(separator: ", ") } ?? "not identified"
    }

    /// The device's memory, what this app holds now and at most, and what iOS would still let it take.
    static func memorySaid() -> String {
        let (now, peak) = footprint()
        let more = os_proc_available_memory()   // 0 where iOS sets no limit (the Simulator)
        return "device \(bytes(Int64(ProcessInfo.processInfo.physicalMemory))), this app \(bytes(now)) (at most \(bytes(peak))), "
            + (more > 0 ? "\(bytes(Int64(more))) more it may take" : "no limit known")
    }

    /// This app's memory as iOS counts it against its limit, now and at its highest.
    private static func footprint() -> (Int64, Int64) {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
        let kr = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count) }
        }
        guard kr == KERN_SUCCESS else { return (0, 0) }
        return (Int64(info.phys_footprint), Int64(info.ledger_phys_footprint_peak))
    }

    private static func freeStorage() -> Int64? {
        let home = URL(fileURLWithPath: NSHomeDirectory())
        return (try? home.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?.volumeAvailableCapacityForImportantUsage
    }

    static func heatSaid(_ state: ProcessInfo.ThermalState) -> String {
        switch state {
        case .nominal: "normal"
        case .fair: "fair"
        case .serious: "serious"
        case .critical: "critical"
        @unknown default: "unknown"
        }
    }

    /// "612 MB", "1.2 GB": one way, everywhere in a report.
    static func bytes(_ n: Int64) -> String {
        let mb = Double(n) / 1_048_576
        if mb >= 1024 { return String(format: "%.1f GB", mb / 1024) }
        if mb >= 1 { return "\(Int(mb.rounded())) MB" }
        return "\(max(0, n / 1024)) KB"
    }

    static var stamp: DateFormatter { AppLog.stamp }

    /// Controls as a report says it.
    static var controlsSaid: String { ControlsSetting.isDirect ? "Direct Touch" : "Trackpad" }

    // MARK: How recent runs ended

    /// What's known about how recent runs ended, kept in Library/Caches beside the log: the newest
    /// `keep`, none older than `window`. Each is a few lines, its first stamped.
    final class Ends: @unchecked Sendable {
        static let keep = 8
        /// The report's tick box promises the last 24 hours: a record is stamped as it is learned.
        static let window: TimeInterval = 24 * 3600
        /// One record's lines at most (a stack's top and its heading).
        static let linesMax = 24

        static let shared = Ends(file: FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
                                    .appendingPathComponent("AppLog/ends.json"), says: true)

        struct Record: Codable, Equatable { var at: Date; var lines: [String] }

        private let lock = NSLock()
        private let file: URL
        /// Each new record said in the app's log too (the shared one; a check's scratch copy says nothing).
        private let says: Bool
        init(file: URL, says: Bool = false) { self.file = file; self.says = says }

        /// A record kept (a copy of one already kept is not kept twice) and said in the log by its first line.
        func add(_ lines: [String], at: Date = Date()) {
            guard let first = lines.first else { return }
            let record = Record(at: at, lines: Array(lines.prefix(Self.linesMax)))
            lock.lock()
            var all = read(now: at)
            let fresh = !all.contains { $0.lines == record.lines }
            if fresh {
                all.append(record)
                all.sort { $0.at < $1.at }
                write(Array(all.suffix(Self.keep)))
            }
            lock.unlock()
            if fresh, says { AppLog.note("ended: %@", first) }
        }

        /// Every record still in the window, oldest first, as the report says them.
        func lines(now: Date = Date()) -> [String] {
            lock.lock(); defer { lock.unlock() }
            return read(now: now).flatMap { r in
                ["\(Diagnostics.stamp.string(from: r.at)) \(r.lines[0])"] + r.lines.dropFirst()
            }
        }

        private func read(now: Date) -> [Record] {
            guard let data = try? Data(contentsOf: file),
                  let all = try? JSONDecoder().decode([Record].self, from: data) else { return [] }
            return all.filter { now.timeIntervalSince($0.at) < Self.window && !$0.lines.isEmpty }
        }

        private func write(_ all: [Record]) {
            try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? JSONEncoder().encode(all).write(to: file, options: .atomic)
        }
    }

    // MARK: What iOS says (MetricKit)

    /// MetricKit's deliveries: a diagnostic payload (crashes, hangs) at the next launch after one, the
    /// day's metrics about once a day. Neither comes on the Simulator; the summaries are read from
    /// each payload's own JSON, so `-sync-test` checks them on a canned one.
    final class MetricWatch: NSObject, MXMetricManagerSubscriber, @unchecked Sendable {
        static let shared = MetricWatch()

        func didReceive(_ payloads: [MXDiagnosticPayload]) {
            for payload in payloads {
                for record in Diagnostics.diagnostics(json: payload.jsonRepresentation(), unclean: LastSession.lastUnclean()) {
                    Ends.shared.add(record.lines)          // stamped as learned; its lines say iOS's own span
                }
            }
        }

        func didReceive(_ payloads: [MXMetricPayload]) {
            for payload in payloads {
                guard let lines = Diagnostics.exits(json: payload.jsonRepresentation()) else { continue }
                Ends.shared.add(lines)
            }
        }
    }

    /// The crashes and hangs in a diagnostic payload's JSON, each as a record: its heading (what kind,
    /// the exception and signal, iOS's termination reason, the app's version and the OS) and the top
    /// of the stack of the thread it happened on, library and offset. `unclean`: the run the marker
    /// last saw end unclean, named beside a crash in the same span of time.
    static func diagnostics(json: Data, unclean: LastSession.Marker?) -> [Ends.Record] {
        guard let root = (try? JSONSerialization.jsonObject(with: json)) as? [String: Any] else { return [] }
        let begin = (root["timeStampBegin"] as? String).flatMap(metricDate) ?? Date()
        let end = (root["timeStampEnd"] as? String).flatMap(metricDate) ?? begin
        let span = "iOS's report for \(stamp.string(from: begin)) to \(stamp.string(from: end)) UTC"
        var out: [Ends.Record] = []
        for crash in root["crashDiagnostics"] as? [[String: Any]] ?? [] {
            let meta = crash["diagnosticMetaData"] as? [String: Any] ?? [:]
            var parts: [String] = []
            if let type = meta["exceptionType"] as? Int { parts.append(machException(type) + ((meta["exceptionCode"] as? Int).map { " code \($0)" } ?? "")) }
            if let signal = meta["signal"] as? Int { parts.append(signalName(signal)) }
            if let reason = meta["terminationReason"] as? String, !reason.isEmpty { parts.append(String(reason.prefix(200))) }
            if let ex = meta["exceptionReason"] as? [String: Any] {
                parts.append([ex["exceptionName"] as? String, (ex["composedMessage"] as? String).map { String($0.prefix(200)) }].compactMap { $0 }.joined(separator: ": "))
            }
            parts.append(versions(meta))
            var heading = "crash (\(span)): " + parts.filter { !$0.isEmpty }.joined(separator: "; ")
            if let unclean, unclean.began >= begin.addingTimeInterval(-3600), unclean.began <= end.addingTimeInterval(3600) {
                heading += "; the run that ended while playing \(unclean.said) is in this span"
            }
            out.append(.init(at: end, lines: [heading] + frames(crash["callStackTree"], max: 20)))
        }
        for hang in root["hangDiagnostics"] as? [[String: Any]] ?? [] {
            let meta = hang["diagnosticMetaData"] as? [String: Any] ?? [:]
            let duration = meta["hangDuration"] as? String ?? "?"
            out.append(.init(at: end, lines: ["hang of \(duration) (\(span)); \(versions(meta))"] + frames(hang["callStackTree"], max: 12)))
        }
        return out
    }

    /// iOS's count of how the app's runs ended over a metric payload's span (MXAppExitMetric), the
    /// kinds that happened, in front and in the background; nil when the payload has none.
    static func exits(json: Data) -> [String]? {
        guard let root = (try? JSONSerialization.jsonObject(with: json)) as? [String: Any],
              let exits = root["applicationExitMetrics"] as? [String: Any] else { return nil }
        func said(_ key: String) -> String? {
            guard let data = exits[key] as? [String: Any] else { return nil }
            let counts = data.compactMap { k, v -> (String, Int)? in
                guard let n = (v as? Int) ?? (v as? String).flatMap(Int.init), n > 0 else { return nil }
                return (exitName(k), n)
            }.sorted { $0.0 < $1.0 }
            return counts.isEmpty ? nil : counts.map { "\($0.0) \($0.1)" }.joined(separator: ", ")
        }
        let front = said("foregroundExitData"), back = said("backgroundExitData")
        guard front != nil || back != nil else { return nil }
        let begin = (root["timeStampBegin"] as? String).flatMap(metricDate).map { stamp.string(from: $0) } ?? "?"
        let end = (root["timeStampEnd"] as? String).flatMap(metricDate).map { stamp.string(from: $0) } ?? "?"
        return ["how runs ended (iOS's count for \(begin) to \(end) UTC): in front: \(front ?? "none"); in the background: \(back ?? "none")"]
    }

    /// MetricKit's key for a kind of exit, said shortly: "cumulativeMemoryResourceLimitExitCount" → "memory limit".
    private static func exitName(_ key: String) -> String {
        let names = ["NormalAppExit": "normal", "MemoryResourceLimit": "memory limit", "MemoryPressure": "memory pressure",
                     "BadAccess": "bad access", "AbnormalExit": "abnormal", "IllegalInstruction": "illegal instruction",
                     "AppWatchdog": "watchdog", "SuspendedWithLockedFile": "suspended with a locked file",
                     "BackgroundTaskAssertionTimeout": "background task timeout", "CPUResourceLimit": "CPU limit"]
        return names.first { key.contains($0.key) }?.value ?? key
    }

    /// The attributed thread's frames (else the first thread's), innermost first: "  0 PointyClicky +0x1a2b".
    private static func frames(_ tree: Any?, max: Int) -> [String] {
        guard let tree = tree as? [String: Any], let stacks = tree["callStacks"] as? [[String: Any]], !stacks.isEmpty else { return [] }
        let stack = stacks.first { $0["threadAttributed"] as? Bool == true } ?? stacks[0]
        var frame = (stack["callStackRootFrames"] as? [[String: Any]])?.first
        var out: [String] = []
        while let f = frame, out.count < max {
            let offset = (f["offsetIntoBinaryTextSegment"] as? Int).map { String(format: "+0x%llx", Int64($0)) } ?? "?"
            out.append("  \(out.count) \(f["binaryName"] as? String ?? "?") \(offset)")
            frame = (f["subFrames"] as? [[String: Any]])?.first
        }
        return out
    }

    private static func versions(_ meta: [String: Any]) -> String {
        let app = [meta["appVersion"] as? String, (meta["appBuildVersion"] as? String).map { "(\($0))" }].compactMap { $0 }.joined(separator: " ")
        return [app.isEmpty ? nil : "app \(app)", meta["osVersion"] as? String].compactMap { $0 }.joined(separator: ", ")
    }

    private static func machException(_ type: Int) -> String {
        [1: "EXC_BAD_ACCESS", 2: "EXC_BAD_INSTRUCTION", 3: "EXC_ARITHMETIC", 4: "EXC_EMULATION", 5: "EXC_SOFTWARE",
         6: "EXC_BREAKPOINT", 10: "EXC_CRASH", 11: "EXC_RESOURCE", 12: "EXC_GUARD", 13: "EXC_CORPSE_NOTIFY"][type] ?? "exception \(type)"
    }

    private static func signalName(_ signal: Int) -> String {
        [4: "SIGILL", 5: "SIGTRAP", 6: "SIGABRT", 8: "SIGFPE", 9: "SIGKILL", 10: "SIGBUS", 11: "SIGSEGV", 13: "SIGPIPE", 15: "SIGTERM"][signal] ?? "signal \(signal)"
    }

    /// MetricKit's dates: "2026-12-26 10:04:00 +0000".
    private static func metricDate(_ s: String) -> Date? {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        for format in ["yyyy-MM-dd HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ssZ"] {
            f.dateFormat = format
            if let d = f.date(from: s) { return d }
        }
        return nil
    }
}

/// A cheap marker, written as a game starts and cleared as the play screen goes (Diagnostics): still
/// there at the next launch, the run went while a game was playing, and that is said, with the game,
/// the save it was restoring, Controls, when it began, and whether the app was in front or away.
/// A file of its own beside the log (Library/Caches), written whole each time.
enum LastSession {
    struct Marker: Codable, Equatable {
        var game: String
        var slot: Int?
        var controls: String
        var began: Date
        /// When the app went to the background in play, nil while it's in front.
        var away: Date?

        var said: String { "\(game) (\(slot.map { "restoring save \($0)" } ?? "a new game"), \(controls))" }
    }

    static let file = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("AppLog/session.json")
    private static let uncleanKey = "diag.lastUnclean"

    /// A game started (ScummVMEngine.start): `slot`, the save it is restoring, nil for a new game.
    @MainActor static func began(game: String, slot: Int?) {
        write(Marker(game: game, slot: slot, controls: Diagnostics.controlsSaid, began: Date()))
        AppLog.note("memory: as %@ starts, %@", game, Diagnostics.memorySaid())
    }

    /// The app went to the background in play, or came back (PlayView).
    static func away(_ isAway: Bool) {
        guard var m = read() else { return }
        m.away = isAway ? Date() : nil
        write(m)
    }

    /// The play screen went (Orientation.dismissPlay): a clean leave.
    static func left() {
        guard read() != nil else { return }
        try? FileManager.default.removeItem(at: file)
    }

    /// At launch: a marker still there is a run that ended in play, said and kept (Ends), then cleared;
    /// returned for the crash catch (a run that ended away never died loading a save: CrashCatch.atLaunch).
    @discardableResult
    static func atLaunch(now: Date = Date()) -> Marker? {
        guard let m = read() else { return nil }
        try? FileManager.default.removeItem(at: file)
        if let data = try? JSONEncoder().encode(m) { UserDefaults.standard.set(data, forKey: uncleanKey) }
        Diagnostics.Ends.shared.add([ended(m)], at: now)
        return m
    }

    /// How the report says a marker found at launch.
    static func ended(_ m: Marker) -> String {
        let where_ = m.away.map { "away (in the background since \(Diagnostics.stamp.string(from: $0)) UTC)" } ?? "in front"
        return "the last run ended without leaving cleanly while playing \(m.said); the app was \(where_); the game began \(Diagnostics.stamp.string(from: m.began)) UTC"
    }

    /// The last run that ended in play, for a crash report that comes later (MetricKit), up to two days.
    static func lastUnclean(now: Date = Date()) -> Marker? {
        guard let data = UserDefaults.standard.data(forKey: uncleanKey),
              let m = try? JSONDecoder().decode(Marker.self, from: data), now.timeIntervalSince(m.began) < 2 * 86_400 else { return nil }
        return m
    }

    static func read() -> Marker? {
        guard let data = try? Data(contentsOf: file) else { return nil }
        return try? JSONDecoder().decode(Marker.self, from: data)
    }

    private static func write(_ m: Marker) {
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? JSONEncoder().encode(m).write(to: file, options: .atomic)
    }
}
