import Foundation
import zlib

/// gzip (RFC 1952), as Java's `GZIPOutputStream` writes it and its
/// `GZIPInputStream` reads it: one or more members, each checked against
/// the CRC-32 and length in its trailer. zlib, which ships with iOS and
/// macOS, does the work.
enum Gzip {
    struct Failure: Error {
        let message: String
    }

    private static let chunk = 64 * 1024
    /// zlib's window of 32 KB, plus 16 for a gzip wrapper rather than a zlib one.
    private static let gzipWindow: Int32 = 15 + 16

    static func compress(_ bytes: Data) throws -> Data {
        var stream = z_stream()
        guard deflateInit2_(&stream, Z_DEFAULT_COMPRESSION, Z_DEFLATED, gzipWindow, 8, Z_DEFAULT_STRATEGY,
                            ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)) == Z_OK else {
            throw Failure(message: "compression is not available")
        }
        defer { deflateEnd(&stream) }
        var out = Data()
        let buffer = UnsafeMutablePointer<UInt8>.allocate(capacity: chunk)
        defer { buffer.deallocate() }
        var input = [UInt8](bytes)
        try input.withUnsafeMutableBufferPointer { source in
            stream.next_in = source.baseAddress
            stream.avail_in = uInt(source.count)
            while true {
                stream.next_out = buffer
                stream.avail_out = uInt(chunk)
                let status = deflate(&stream, Z_FINISH)
                out.append(buffer, count: chunk - Int(stream.avail_out))
                if status == Z_STREAM_END { return }
                guard status == Z_OK || status == Z_BUF_ERROR else { throw Failure(message: "the file could not be compressed") }
            }
        }
        return out
    }

    /// Opens every member in `bytes`, refusing to grow past `limit` bytes.
    static func decompress(_ bytes: Data, limit: Int) throws -> Data {
        var stream = z_stream()
        guard inflateInit2_(&stream, gzipWindow, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)) == Z_OK else {
            throw Failure(message: "compression is not available")
        }
        defer { inflateEnd(&stream) }
        var out = Data()
        let buffer = UnsafeMutablePointer<UInt8>.allocate(capacity: chunk)
        defer { buffer.deallocate() }
        var input = [UInt8](bytes)
        let gzipped = input.count >= 2 && input[0] == 0x1F && input[1] == 0x8B
        try input.withUnsafeMutableBufferPointer { source in
            stream.next_in = source.baseAddress
            stream.avail_in = uInt(source.count)
            while true {
                stream.next_out = buffer
                stream.avail_out = uInt(chunk)
                let status = inflate(&stream, Z_NO_FLUSH)
                let produced = chunk - Int(stream.avail_out)
                out.append(buffer, count: produced)
                if out.count > limit { throw Failure(message: "the file opens too large") }
                switch status {
                case Z_STREAM_END:
                    // Another member may follow, as Java reads them; anything else after is ignored, as Java does.
                    guard stream.avail_in >= 2, let next = stream.next_in, next[0] == 0x1F, next[1] == 0x8B else { return }
                    guard inflateReset(&stream) == Z_OK else { throw Failure(message: "the file is damaged") }
                case Z_OK:
                    continue
                case Z_BUF_ERROR where stream.avail_in == 0 && produced == 0:
                    throw Failure(message: "the file ends early")
                case Z_BUF_ERROR:
                    continue
                default:
                    throw Failure(message: gzipped ? "the file is damaged" : "not a compressed file")
                }
            }
        }
        return out
    }
}
