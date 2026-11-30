// Android: services/PkgArchive.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Compression

/// A reader for Apple installer packages (.pkg), which is what GOG hands out
/// as the Mac download of a game. A flat package is an xar archive: a zlib
/// table of contents, then a heap of files; the game lives in a "Payload",
/// a gzipped cpio archive of the installed app bundle. Both formats are
/// plain and documented, so the phone can open what Safari saved without a
/// computer in between. No dependencies.
struct PkgArchive {
    enum PkgError: Error { case notAPackage, corrupt, inflateFailed, badPayload, incomplete }

    let data: Data
    private let heapStart: Int
    private let files: [TOCFile]

    struct TOCFile {
        let path: String
        let isDirectory: Bool
        let offset: Int        // into the heap
        let length: Int        // bytes in the heap
        let size: Int          // bytes once decoded
        let zlib: Bool         // encoding application/x-gzip means zlib in xar
    }

    init(url: URL) throws {
        try self.init(data: try Data(contentsOf: url, options: .mappedIfSafe))
    }

    init(data: Data) throws {
        self.data = data
        guard data.count > 28, data.be32(0) == 0x78617221 else { throw PkgError.notAPackage }   // "xar!"
        let headerSize = Int(data.be16(4))
        let tocCompressed = Int(data.be64(8))
        let tocLength = Int(data.be64(16))
        guard headerSize + tocCompressed <= data.count else { throw PkgError.corrupt }
        heapStart = headerSize + tocCompressed
        let toc = try Self.inflateZlib(data.subdata(in: headerSize..<heapStart), expected: tocLength)
        files = try TOCParser.parse(toc)
    }

    /// Unpacks the package into `destination`: the heap's own files, then
    /// every Payload opened into a folder beside it.
    /// `progress`, 0…1: a payload's real size is only known once it's
    /// inflated, so the stretches are by bytes read. Copying the heap out
    /// is quick (the first 15%); each payload then takes its share of the
    /// rest by its size, inflating (55% of it) then writing its files.
    func extract(to destination: URL, progress: (Double) -> Void = { _ in }) throws {
        let fm = FileManager.default
        try fm.createDirectory(at: destination, withIntermediateDirectories: true)
        let isPayload = { (f: TOCFile) in ["Payload", "Scripts"].contains((f.path as NSString).lastPathComponent) }
        let heap = Double(max(1, files.reduce(0) { $0 + ($1.isDirectory ? 0 : $1.length) }))
        let payloadBytes = Double(files.reduce(0) { $0 + (!$1.isDirectory && isPayload($1) ? $1.length : 0) })
        let copyShare = payloadBytes > 0 ? 0.15 : 1.0
        var copied = 0
        var payloads: [(url: URL, bytes: Int)] = []
        for f in files {
            guard let target = destination.inside(f.path) else { continue }
            if f.isDirectory {
                try fm.createDirectory(at: target, withIntermediateDirectories: true)
                continue
            }
            guard f.length > 0 else { continue }
            // A file reaching past the end means the download stopped short.
            guard heapStart + f.offset + f.length <= data.count else { throw PkgError.incomplete }
            try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            let range = (heapStart + f.offset)..<(heapStart + f.offset + f.length)
            if f.zlib {
                try Self.inflateZlib(data.subdata(in: range), expected: f.size).write(to: target)
                copied += f.length
            } else {
                // The payload can be most of the download: write it in pieces, never all in memory.
                try Self.copy(data, range, to: target) { copied += $0; progress(copyShare * Double(copied) / heap) }
            }
            progress(copyShare * Double(copied) / heap)
            // Apple puts the installed files in "Payload"; GOG hides the whole
            // app bundle in "Scripts" and moves it into place with a script.
            // Both are gzipped cpio.
            if isPayload(f) { payloads.append((target, f.length)) }
        }
        var start = copyShare
        for p in payloads {
            let share = (1 - copyShare) * Double(p.bytes) / max(1, payloadBytes)
            let folder = p.url.deletingLastPathComponent().appendingPathComponent(p.url.lastPathComponent + ".contents")
            try Self.unpackPayload(p.url, into: folder) { progress(start + share * $0) }
            try? fm.removeItem(at: p.url)
            start += share
        }
    }

    /// Writes a slice of the (memory-mapped) archive to a file, 8 MB at a time.
    /// `wrote` hears each piece's size.
    static func copy(_ data: Data, _ range: Range<Int>, to target: URL, wrote: (Int) -> Void = { _ in }) throws {
        FileManager.default.createFile(atPath: target.path, contents: nil)
        let out = try FileHandle(forWritingTo: target)
        defer { try? out.close() }
        var at = range.lowerBound
        while at < range.upperBound {
            let end = min(at + (8 << 20), range.upperBound)
            try out.write(contentsOf: data[(data.startIndex + at)..<(data.startIndex + end)])
            wrote(end - at)
            at = end
        }
    }

    // MARK: Payload: gzip around cpio

    /// Inflates the gzip stream to a temporary file (a payload can be hundreds
    /// of megabytes), then walks the cpio archive inside it writing files out.
    /// `progress`, 0…1: inflating is the first 55% (by gzip bytes read), writing the files the rest (by cpio bytes read).
    static func unpackPayload(_ payload: URL, into folder: URL, progress: (Double) -> Void = { _ in }) throws {
        let fm = FileManager.default
        // Beside the payload, inside the import's own folder, so a killed import's leftovers are swept at launch.
        let tmp = payload.deletingLastPathComponent().appendingPathComponent(UUID().uuidString + ".cpio")
        defer { try? fm.removeItem(at: tmp) }
        try gunzip(payload, to: tmp) { progress(0.55 * $0) }
        try Cpio.extract(tmp, into: folder) { progress(0.55 + 0.45 * $0) }
    }

    /// gzip = 10-byte header (+ optional fields) + raw deflate + 8-byte trailer.
    /// `progress`: the gzip file read so far, 0…1.
    static func gunzip(_ source: URL, to destination: URL, progress: (Double) -> Void = { _ in }) throws {
        let input = try FileHandle(forReadingFrom: source)
        defer { try? input.close() }
        let size = Double(max(1, (try? input.seekToEnd()) ?? 1))
        try input.seek(toOffset: 0)
        let head = input.readData(ofLength: 10)
        guard head.count == 10, head[0] == 0x1f, head[1] == 0x8b, head[2] == 8 else { throw PkgError.badPayload }
        let flags = head[3]
        if flags & 0x04 != 0 {                                   // FEXTRA
            let xlen = input.readData(ofLength: 2)
            guard xlen.count == 2 else { throw PkgError.badPayload }
            _ = input.readData(ofLength: Int(xlen[0]) | Int(xlen[1]) << 8)
        }
        if flags & 0x08 != 0 { skipZeroTerminated(input) }       // FNAME
        if flags & 0x10 != 0 { skipZeroTerminated(input) }       // FCOMMENT
        if flags & 0x02 != 0 { _ = input.readData(ofLength: 2) } // FHCRC
        FileManager.default.createFile(atPath: destination.path, contents: nil)
        let output = try FileHandle(forWritingTo: destination)
        defer { try? output.close() }
        try inflateRaw(from: input, to: output) { progress(Double($0) / size) }
    }

    private static func skipZeroTerminated(_ h: FileHandle) {
        while let b = h.readData(ofLength: 1).first, b != 0 {}
    }

    /// Streams raw deflate from one file to another in 1 MB pieces.
    /// `read` hears where the input has got to, after each piece.
    private static func inflateRaw(from input: FileHandle, to output: FileHandle, read: (UInt64) -> Void) throws {
        var stream = compression_stream(dst_ptr: UnsafeMutablePointer<UInt8>.allocate(capacity: 0), dst_size: 0, src_ptr: UnsafePointer<UInt8>(bitPattern: 1)!, src_size: 0, state: nil)
        guard compression_stream_init(&stream, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) == COMPRESSION_STATUS_OK else { throw PkgError.inflateFailed }
        defer { compression_stream_destroy(&stream) }
        let outSize = 1 << 20
        let outBuf = UnsafeMutablePointer<UInt8>.allocate(capacity: outSize)
        defer { outBuf.deallocate() }
        var chunk = input.readData(ofLength: 1 << 20)
        var finished = false
        while !finished {
            try chunk.withUnsafeBytes { (src: UnsafeRawBufferPointer) in
                stream.src_ptr = src.bindMemory(to: UInt8.self).baseAddress ?? UnsafePointer<UInt8>(bitPattern: 1)!
                stream.src_size = src.count
                repeat {
                    stream.dst_ptr = outBuf
                    stream.dst_size = outSize
                    let flags = chunk.isEmpty ? Int32(COMPRESSION_STREAM_FINALIZE.rawValue) : 0
                    let status = compression_stream_process(&stream, flags)
                    let produced = outSize - stream.dst_size
                    if produced > 0 { try output.write(contentsOf: Data(bytes: outBuf, count: produced)) }
                    switch status {
                    case COMPRESSION_STATUS_END: finished = true
                    case COMPRESSION_STATUS_ERROR: throw PkgError.inflateFailed
                    default: break
                    }
                } while !finished && (stream.src_size > 0 || stream.dst_size == 0)
            }
            if !finished {
                chunk = input.readData(ofLength: 1 << 20)
                read((try? input.offset()) ?? 0)
                if chunk.isEmpty && stream.src_size == 0 {
                    // The trailer follows the deflate stream; finalize drains what's buffered.
                    var done = false
                    while !done {
                        stream.dst_ptr = outBuf; stream.dst_size = outSize
                        let status = compression_stream_process(&stream, Int32(COMPRESSION_STREAM_FINALIZE.rawValue))
                        let produced = outSize - stream.dst_size
                        if produced > 0 { try output.write(contentsOf: Data(bytes: outBuf, count: produced)) }
                        if status == COMPRESSION_STATUS_END { done = true; finished = true }
                        else if status == COMPRESSION_STATUS_ERROR { throw PkgError.inflateFailed }
                        // The input ran out before the stream's end: a download that stopped short.
                        else if produced == 0 { throw PkgError.incomplete }
                    }
                }
            }
        }
    }

    // MARK: zlib (the TOC and heap files)

    /// zlib = 2-byte header + raw deflate + adler32.
    static func inflateZlib(_ zdata: Data, expected: Int) throws -> Data {
        guard zdata.count > 6 else { throw PkgError.inflateFailed }
        let raw = zdata.subdata(in: 2..<(zdata.count - 4))
        let cap = max(expected, 1)
        let out = UnsafeMutablePointer<UInt8>.allocate(capacity: cap)
        defer { out.deallocate() }
        let n = raw.withUnsafeBytes { (src: UnsafeRawBufferPointer) -> Int in
            compression_decode_buffer(out, cap, src.bindMemory(to: UInt8.self).baseAddress!, src.count, nil, COMPRESSION_ZLIB)
        }
        guard n > 0 else { throw PkgError.inflateFailed }
        return Data(bytes: out, count: n)
    }

    // MARK: The table of contents

    /// xar's TOC is XML: <xar><toc><file id><name/><type/><data><offset/><length/><size/><encoding style/></data><file>...</file></file>
    private final class TOCParser: NSObject, XMLParserDelegate {
        private var stack: [(name: String, dir: Bool, offset: Int, length: Int, size: Int, zlib: Bool, hasData: Bool)] = []
        private var text = ""
        private var inData = false
        private(set) var files: [TOCFile] = []

        static func parse(_ xml: Data) throws -> [TOCFile] {
            let p = TOCParser()
            let parser = XMLParser(data: xml)
            parser.delegate = p
            guard parser.parse() else { throw PkgError.corrupt }
            return p.files
        }

        func parser(_ parser: XMLParser, didStartElement element: String, namespaceURI: String?, qualifiedName: String?, attributes: [String: String]) {
            text = ""
            switch element {
            case "file": stack.append((name: "", dir: false, offset: 0, length: 0, size: 0, zlib: false, hasData: false))
            case "data": inData = true; if !stack.isEmpty { stack[stack.count - 1].hasData = true }
            case "encoding": if inData, !stack.isEmpty { stack[stack.count - 1].zlib = (attributes["style"] ?? "").contains("gzip") }
            default: break
            }
        }

        func parser(_ parser: XMLParser, foundCharacters string: String) { text += string }

        func parser(_ parser: XMLParser, didEndElement element: String, namespaceURI: String?, qualifiedName: String?) {
            let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !stack.isEmpty else { return }
            switch element {
            case "name": if stack[stack.count - 1].name.isEmpty { stack[stack.count - 1].name = t }
            case "type": if t == "directory" { stack[stack.count - 1].dir = true }
            case "offset": if inData { stack[stack.count - 1].offset = Int(t) ?? 0 }
            case "length": if inData { stack[stack.count - 1].length = Int(t) ?? 0 }
            case "size": if inData { stack[stack.count - 1].size = Int(t) ?? 0 }
            case "data": inData = false
            case "file":
                let f = stack.removeLast()
                let path = (stack.map(\.name) + [f.name]).filter { !$0.isEmpty }.joined(separator: "/")
                files.append(TOCFile(path: path, isDirectory: f.dir, offset: f.offset, length: f.length, size: f.size, zlib: f.zlib))
            default: break
            }
            text = ""
        }
    }
}

/// A cpio reader for the two formats Apple's payloads use: the old ASCII
/// "odc" (magic 070707) and "newc" (070701 / 070702).
enum Cpio {
    enum CpioError: Error { case corrupt }

    /// `progress`: the archive read so far, 0…1.
    static func extract(_ archive: URL, into folder: URL, progress: (Double) -> Void = { _ in }) throws {
        let fm = FileManager.default
        try fm.createDirectory(at: folder, withIntermediateDirectories: true)
        let h = try FileHandle(forReadingFrom: archive)
        defer { try? h.close() }
        let total = Double(max(1, (try? h.seekToEnd()) ?? 1))
        try h.seek(toOffset: 0)
        var read = 0
        while true {
            let magic = h.readData(ofLength: 6)
            guard magic.count == 6 else { break }
            let m = String(decoding: magic, as: UTF8.self)
            let name: String, size: Int, mode: Int
            if m == "070707" {
                let rest = h.readData(ofLength: 70)
                guard rest.count == 70 else { throw CpioError.corrupt }
                func oct(_ a: Int, _ n: Int) -> Int { Int(String(decoding: rest[(a - 6)..<(a - 6 + n)], as: UTF8.self), radix: 8) ?? 0 }
                mode = oct(18, 6)
                let nameSize = oct(59, 6)
                size = oct(65, 11)
                let nameData = h.readData(ofLength: nameSize)
                name = String(decoding: nameData.prefix(max(0, nameSize - 1)), as: UTF8.self)
            } else if m == "070701" || m == "070702" {
                let rest = h.readData(ofLength: 104)
                guard rest.count == 104 else { throw CpioError.corrupt }
                func hex(_ a: Int) -> Int { Int(String(decoding: rest[(a - 6)..<(a - 6 + 8)], as: UTF8.self), radix: 16) ?? 0 }
                mode = hex(14)
                size = hex(54)
                let nameSize = hex(94)
                let nameData = h.readData(ofLength: nameSize)
                name = String(decoding: nameData.prefix(max(0, nameSize - 1)), as: UTF8.self)
                let pad = (4 - (110 + nameSize) % 4) % 4
                if pad > 0 { _ = h.readData(ofLength: pad) }
            } else {
                throw CpioError.corrupt
            }
            if name == "TRAILER!!!" { break }
            let clean = name.hasPrefix("./") ? String(name.dropFirst(2)) : name
            // A name that would land outside the folder: its bytes are skipped, never written.
            let target = folder.inside(clean)
            var kind = mode & 0o170000
            // "._name" is the Mac's resource-fork sidecar, never a game file.
            if (clean as NSString).lastPathComponent.hasPrefix("._") { kind = 0 }
            if kind == 0o040000, let target {
                try fm.createDirectory(at: target, withIntermediateDirectories: true)
            } else if kind == 0o100000, let target {
                try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
                fm.createFile(atPath: target.path, contents: nil)
                let out = try FileHandle(forWritingTo: target)
                defer { try? out.close() }
                var left = size
                while left > 0 {
                    let piece = h.readData(ofLength: min(left, 1 << 20))
                    guard !piece.isEmpty else { throw CpioError.corrupt }
                    try out.write(contentsOf: piece); left -= piece.count
                    read += piece.count
                    progress(Double(read) / total)
                }
            } else {
                // A symlink or device: skip its bytes.
                _ = h.readData(ofLength: size)
            }
            if m != "070707" {
                let pad = (4 - size % 4) % 4
                if pad > 0 { _ = h.readData(ofLength: pad) }
            }
        }
    }
}

private extension Data {
    func be16(_ i: Int) -> UInt16 { UInt16(self[startIndex + i]) << 8 | UInt16(self[startIndex + i + 1]) }
    func be32(_ i: Int) -> UInt32 { (0..<4).reduce(0) { $0 << 8 | UInt32(self[startIndex + i + $1]) } }
    func be64(_ i: Int) -> UInt64 { (0..<8).reduce(0) { $0 << 8 | UInt64(self[startIndex + i + $1]) } }
}
