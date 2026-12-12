/// Binary encoding of what a ``StickerElement`` stores besides its place on
/// the page, version 1. The same as Android's `StickerCodec`.
///
/// The format is specified in `docs/spec/sticker-format.md` and is implemented
/// identically on every platform:
///
/// ```
/// byte   version   always 1
/// int32  width     the bits of an IEEE 754 single, big-endian; page points
/// int32  height    the same
/// bytes  name      ASCII, to the end: `<pack>/<name>`
/// ```
public enum StickerCodec {
    public static let version = 1

    private static let header = 9

    public struct Decoded: Equatable, Sendable {
        public var sticker: String
        public var width: Float
        public var height: Float

        public init(sticker: String, width: Float, height: Float) {
            self.sticker = sticker
            self.width = width
            self.height = height
        }
    }

    /// - Throws: ``ElementCodecError/unwritable(_:)`` when `sticker` is not a sticker name.
    public static func encode(_ sticker: String, width: Float, height: Float) throws -> [UInt8] {
        guard StickerElement.isValidKey(sticker) else { throw ElementCodecError.unwritable("not a sticker name: \(sticker)") }
        var bytes: [UInt8] = [UInt8(version)]
        ByteCodec.appendInt(&bytes, Int32(bitPattern: width.bitPattern))
        ByteCodec.appendInt(&bytes, Int32(bitPattern: height.bitPattern))
        // A valid name is ASCII, so one character is one byte.
        bytes += Array(sticker.utf8)
        return bytes
    }

    /// - Throws: ``ElementCodecError/malformed(_:)`` when the bytes are not a sticker this version can read.
    public static func decode(_ bytes: [UInt8]) throws -> Decoded {
        guard bytes.count > header else { throw ElementCodecError.malformed("truncated: \(bytes.count) bytes") }
        guard bytes.count <= header + StickerElement.maxKeyLength else { throw ElementCodecError.malformed("oversized: \(bytes.count) bytes") }
        guard bytes[0] == UInt8(version) else { throw ElementCodecError.malformed("unknown version \(Int8(bitPattern: bytes[0]))") }
        let width = Float(bitPattern: UInt32(bitPattern: ByteCodec.int(bytes, 1)))
        let height = Float(bitPattern: UInt32(bitPattern: ByteCodec.int(bytes, 5)))
        guard width.isFinite, height.isFinite, width > 0, height > 0 else {
            throw ElementCodecError.malformed("a box of \(width) by \(height)")
        }
        // Each byte is one character, as Latin-1 reads it.
        let name = String(String.UnicodeScalarView(bytes[header...].map { Unicode.Scalar($0) }))
        guard StickerElement.isValidKey(name) else { throw ElementCodecError.malformed("not a sticker name") }
        return Decoded(sticker: name, width: width, height: height)
    }
}
