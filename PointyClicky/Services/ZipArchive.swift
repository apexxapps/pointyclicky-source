// Android: services/ZipArchive.kt and Blob.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation
import Compression

/// A minimal ZIP reader: stored and deflated entries, no dependencies.
/// Enough for the freeware archives on scummvm.org and for zips players drop in,
/// and for GOG's Linux installers (.sh): a shell script with the game's zip
/// appended, found by its end record like any self-extracting zip. The script
/// is never run.
struct ZipArchive {
    struct Entry {
        let name: String
        let method: UInt16
        let compressedSize: Int
        let uncompressedSize: Int
        let localHeaderOffset: Int
        var isLink = false          // a Unix symlink (Linux installers have a few): never written
        var isDirectory: Bool { name.hasSuffix("/") }
    }

    enum ZipError: Error { case notAZip, corrupt, unsupportedMethod(UInt16), inflateFailed, incomplete, zip64 }

    let data: Data
    let entries: [Entry]

    init(url: URL) throws {
        try self.init(data: try Data(contentsOf: url, options: .mappedIfSafe))
    }

    init(data: Data) throws {
        self.data = data
        // End of central directory: scan back for the signature.
        guard data.count >= 22 else { throw ZipError.notAZip }
        var eocd = -1
        var i = data.count - 22
        while i >= max(0, data.count - 65_557) {
            if data.u32(i) == 0x06054b50 { eocd = i; break }
            i -= 1
        }
        // It starts like a zip but has no end: the download stopped short.
        guard eocd >= 0 else { throw data.u32(0) == 0x04034b50 ? ZipError.incomplete : ZipError.notAZip }
        let count = Int(data.u16(eocd + 10))
        let directorySize = Int(data.u32(eocd + 12))
        var offset = Int(data.u32(eocd + 16))
        // Archives over 4 GB or 65,535 files use Zip64, which this reader doesn't do.
        if count == 0xFFFF || offset == 0xFFFF_FFFF { throw ZipError.zip64 }
        // A zip with something in front of it (a self-extractor's script) keeps
        // its offsets from its own start: the gap is where the directory really
        // sits minus where it says it does. Zero for a plain zip.
        let base = eocd - directorySize - offset
        guard base >= 0 else { throw ZipError.corrupt }
        offset += base
        var list: [Entry] = []
        for _ in 0..<count {
            guard offset + 46 <= eocd, data.u32(offset) == 0x02014b50 else { throw ZipError.corrupt }
            let method = data.u16(offset + 10)
            let csize = Int(data.u32(offset + 20))
            let usize = Int(data.u32(offset + 24))
            let nameLen = Int(data.u16(offset + 28))
            let extraLen = Int(data.u16(offset + 30))
            let commentLen = Int(data.u16(offset + 32))
            let stored = Int(data.u32(offset + 42))
            if csize == 0xFFFF_FFFF || usize == 0xFFFF_FFFF || stored == 0xFFFF_FFFF { throw ZipError.zip64 }
            let local = stored + base
            guard offset + 46 + nameLen <= eocd, local + 30 <= eocd else { throw ZipError.corrupt }
            let name = String(decoding: data[(offset + 46)..<(offset + 46 + nameLen)], as: UTF8.self)
            let unix = data.u16(offset + 4) >> 8 == 3
            let mode = data.u32(offset + 38) >> 16
            list.append(Entry(name: name, method: method, compressedSize: csize,
                              uncompressedSize: usize, localHeaderOffset: local,
                              isLink: unix && mode & 0o170000 == 0o120000))
            offset += 46 + nameLen + extraLen + commentLen
        }
        entries = list
    }

    /// Where an entry's packed bytes sit in the archive.
    private func range(of entry: Entry) throws -> Range<Int> {
        let h = entry.localHeaderOffset
        guard h + 30 <= data.count, data.u32(h) == 0x04034b50 else { throw ZipError.corrupt }
        let start = h + 30 + Int(data.u16(h + 26)) + Int(data.u16(h + 28))
        guard start + entry.compressedSize <= data.count else { throw ZipError.corrupt }
        return start..<(start + entry.compressedSize)
    }

    func contents(of entry: Entry) throws -> Data {
        let r = try range(of: entry)
        let raw = data.subdata(in: r)
        switch entry.method {
        case 0: return raw
        case 8:
            var out = Data(count: entry.uncompressedSize)
            let n = out.withUnsafeMutableBytes { dst in
                raw.withUnsafeBytes { src in
                    compression_decode_buffer(dst.baseAddress!.assumingMemoryBound(to: UInt8.self), entry.uncompressedSize,
                                              src.baseAddress!.assumingMemoryBound(to: UInt8.self), raw.count,
                                              nil, COMPRESSION_ZLIB)
                }
            }
            guard n == entry.uncompressedSize else { throw ZipError.inflateFailed }
            return out
        default: throw ZipError.unsupportedMethod(entry.method)
        }
    }

    /// Extract everything under `destination`, flattening a single top-level folder.
    /// `progress`: bytes written over all the files' listed sizes, 0…1.
    func extract(to destination: URL, progress: (Double) -> Void = { _ in }) throws {
        let fm = FileManager.default
        let files = entries.filter { !$0.isDirectory && !$0.isLink && !$0.name.hasPrefix("__MACOSX") }
        let roots = Set(files.map { $0.name.split(separator: "/").first.map(String.init) ?? "" })
        let strip = (roots.count == 1 && files.allSatisfy { $0.name.contains("/") }) ? roots.first! + "/" : ""
        let total = Double(max(1, files.reduce(0) { $0 + $1.uncompressedSize }))
        var done = 0
        for entry in files {
            let rel = entry.name.hasPrefix(strip) ? String(entry.name.dropFirst(strip.count)) : entry.name
            guard let target = destination.inside(rel) else { continue }
            try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            FileManager.default.createFile(atPath: target.path, contents: nil)
            let out = try FileHandle(forWritingTo: target)
            defer { try? out.close() }
            // A piece at a time (an installer's files can be hundreds of MB);
            // writing throws on a full disk instead of crashing.
            try write(entry, to: out) { done += $0; progress(Double(done) / total) }
        }
    }

    /// One entry into a file of its own (an installer inside the zip).
    /// `progress`: bytes written over the entry's size, 0…1.
    func extract(_ entry: Entry, to target: URL, progress: (Double) -> Void = { _ in }) throws {
        try FileManager.default.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
        FileManager.default.createFile(atPath: target.path, contents: nil)
        let out = try FileHandle(forWritingTo: target)
        defer { try? out.close() }
        var done = 0
        try write(entry, to: out) { done += $0; progress(Double(done) / Double(max(1, entry.uncompressedSize))) }
    }

    /// Streams one entry into a file: stored bytes copied, deflate inflated, 1 MB at a time.
    /// `wrote` hears each piece's size as it goes down.
    private func write(_ entry: Entry, to out: FileHandle, wrote: (Int) -> Void) throws {
        let r = try range(of: entry)
        switch entry.method {
        case 0:
            var at = r.lowerBound
            while at < r.upperBound {
                let end = min(at + (8 << 20), r.upperBound)
                try out.write(contentsOf: data[(data.startIndex + at)..<(data.startIndex + end)])
                wrote(end - at)
                at = end
            }
        case 8:
            var stream = compression_stream(dst_ptr: UnsafeMutablePointer<UInt8>.allocate(capacity: 0), dst_size: 0, src_ptr: UnsafePointer<UInt8>(bitPattern: 1)!, src_size: 0, state: nil)
            guard compression_stream_init(&stream, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) == COMPRESSION_STATUS_OK else { throw ZipError.inflateFailed }
            defer { compression_stream_destroy(&stream) }
            let size = 1 << 20
            let buffer = UnsafeMutablePointer<UInt8>.allocate(capacity: size)
            defer { buffer.deallocate() }
            var written = 0
            try data.withUnsafeBytes { (all: UnsafeRawBufferPointer) in
                let base = all.bindMemory(to: UInt8.self).baseAddress!
                stream.src_ptr = base + r.lowerBound
                stream.src_size = r.count
                while true {
                    stream.dst_ptr = buffer
                    stream.dst_size = size
                    let status = compression_stream_process(&stream, Int32(COMPRESSION_STREAM_FINALIZE.rawValue))
                    let produced = size - stream.dst_size
                    if produced > 0 { try out.write(contentsOf: Data(bytes: buffer, count: produced)); written += produced; wrote(produced) }
                    if status == COMPRESSION_STATUS_END { break }
                    if status == COMPRESSION_STATUS_ERROR || (produced == 0 && stream.src_size == 0) { throw ZipError.inflateFailed }
                }
            }
            guard written == entry.uncompressedSize else { throw ZipError.inflateFailed }
        default: throw ZipError.unsupportedMethod(entry.method)
        }
    }
}

/// Little-endian numbers at a byte offset in Data, for every archive reader
/// here (ZipArchive, InnoSetup, Trim's packs). InnoSetup's header cursor reads
/// its own bytes as it goes; PkgArchive's xar is big-endian (be16/be32/be64).
extension Data {
    func u16(_ i: Int) -> UInt16 { UInt16(self[startIndex + i]) | UInt16(self[startIndex + i + 1]) << 8 }
    func u32(_ i: Int) -> UInt32 {
        UInt32(self[startIndex + i]) | UInt32(self[startIndex + i + 1]) << 8
        | UInt32(self[startIndex + i + 2]) << 16 | UInt32(self[startIndex + i + 3]) << 24
    }
    func u64(_ i: Int) -> UInt64 { UInt64(u32(i)) | UInt64(u32(i + 4)) << 32 }
}

extension URL {
    /// `rel` under this folder, or nil if it would land outside it (a "..",
    /// an absolute path) or names nothing. Every archive reader goes through
    /// this: a file in a download must never write outside its staging folder.
    nonisolated func inside(_ rel: String) -> URL? {
        let parts = rel.split(separator: "/").filter { $0 != "." }
        guard !parts.isEmpty, !rel.hasPrefix("/"), !parts.contains("..") else { return nil }
        return appendingPathComponent(parts.joined(separator: "/"))
    }
}
