/// Why the stored bytes of a sticker, words, picture, shape, web card or
/// table could not be read, or its values could not be written. Kotlin's
/// `MalformedElementException` and `MalformedStickerException` (malformed),
/// and the `IllegalArgumentException` its encoders throw (unwritable).
public enum ElementCodecError: Error, Equatable, Sendable {
    /// The bytes are truncated, oversized, damaged or from a newer app.
    case malformed(String)
    /// The values cannot be stored, such as a name or a text over its limit.
    case unwritable(String)
}

/// Binary encoding of what a ``TextElement`` stores besides its place on the
/// page and its colour. Specified in `docs/spec/text-and-image-format.md`.
/// Plain words in the default font are written as version 1, as they always
/// were; words with a font, a look or a width that follows them, as version 2.
///
/// ```
/// byte   version   1, or 2
/// int32  width     the bits of an IEEE 754 single, big-endian; page points
/// int32  height    the same
/// int32  fontSize  the same
/// byte   flags     version 2 only: 1 the width follows the words, 2 bold, 4 italic, 8 underline, 16 strike
/// byte   align     version 2 only: 0 start, 1 centre, 2 end
/// byte   fontLen   version 2 only: the length of the font's id, 0 to 40
/// bytes  font      version 2 only: the font's id, printable ASCII
/// bytes  text      UTF-8, to the end; at most 20000 bytes
/// ```
public enum TextCodec {
    public static let version = 2
    private static let header = 13
    private static let autoWidthFlag: UInt8 = 1
    private static let boldFlag: UInt8 = 2
    private static let italicFlag: UInt8 = 4
    private static let underlineFlag: UInt8 = 8
    private static let strikeFlag: UInt8 = 16

    public struct Decoded: Equatable, Sendable {
        public var text: String
        public var width: Float
        public var height: Float
        public var fontSize: Float
        public var font: String
        public var look: TextLook
        public var autoWidth: Bool

        public init(text: String, width: Float, height: Float, fontSize: Float, font: String = TextFonts.defaultId, look: TextLook = .plain, autoWidth: Bool = false) {
            self.text = text
            self.width = width
            self.height = height
            self.fontSize = fontSize
            self.font = font
            self.look = look
            self.autoWidth = autoWidth
        }
    }

    /// - Throws: ``ElementCodecError/unwritable(_:)`` for words over
    ///   ``TextElement/maxTextBytes`` or a font id that is not one.
    public static func encode(
        _ text: String,
        width: Float,
        height: Float,
        fontSize: Float,
        font: String = TextFonts.defaultId,
        look: TextLook = .plain,
        autoWidth: Bool = false
    ) throws -> [UInt8] {
        let words = Array(text.utf8)
        guard words.count <= TextElement.maxTextBytes else { throw ElementCodecError.unwritable("text of \(words.count) bytes") }
        let name = asciiBytes(font)
        guard name.count <= TextFonts.maxId, name.allSatisfy({ $0 >= 0x21 && $0 <= 0x7E }) else {
            throw ElementCodecError.unwritable("font id \(font)")
        }
        var flags: UInt8 = 0
        if autoWidth { flags |= autoWidthFlag }
        if look.bold { flags |= boldFlag }
        if look.italic { flags |= italicFlag }
        if look.underline { flags |= underlineFlag }
        if look.strike { flags |= strikeFlag }
        let plain = name.isEmpty && flags == 0 && look.align == .start
        var bytes: [UInt8] = []
        bytes.reserveCapacity(header + 3 + name.count + words.count)
        bytes.append(plain ? 1 : 2)
        ByteCodec.appendInt(&bytes, Int32(bitPattern: width.bitPattern))
        ByteCodec.appendInt(&bytes, Int32(bitPattern: height.bitPattern))
        ByteCodec.appendInt(&bytes, Int32(bitPattern: fontSize.bitPattern))
        if !plain {
            bytes.append(flags)
            bytes.append(UInt8(truncatingIfNeeded: look.align.id))
            bytes.append(UInt8(truncatingIfNeeded: name.count))
            bytes += name
        }
        bytes += words
        return bytes
    }

    /// - Throws: ``ElementCodecError/malformed(_:)`` when the bytes are not text this version can read.
    public static func decode(_ bytes: [UInt8]) throws -> Decoded {
        guard bytes.count >= header else { throw ElementCodecError.malformed("truncated: \(bytes.count) bytes") }
        let version = Int8(bitPattern: bytes[0])
        guard version == 1 || version == 2 else { throw ElementCodecError.malformed("unknown version \(version)") }
        let width = Float(bitPattern: UInt32(bitPattern: ByteCodec.int(bytes, 1)))
        let height = Float(bitPattern: UInt32(bitPattern: ByteCodec.int(bytes, 5)))
        let fontSize = Float(bitPattern: UInt32(bitPattern: ByteCodec.int(bytes, 9)))
        guard width.isFinite, height.isFinite, fontSize.isFinite, width > 0, height > 0, fontSize > 0 else {
            throw ElementCodecError.malformed("a box of \(width) by \(height) at \(fontSize)")
        }
        var start = header
        var font = TextFonts.defaultId
        var look = TextLook.plain
        var autoWidth = false
        if version == 2 {
            guard bytes.count >= header + 3 else { throw ElementCodecError.malformed("truncated: \(bytes.count) bytes") }
            let flags = bytes[header]
            let length = Int(bytes[header + 2])
            guard length <= TextFonts.maxId, bytes.count >= header + 3 + length else {
                throw ElementCodecError.malformed("a font of \(length) bytes")
            }
            let name = bytes[(header + 3)..<(header + 3 + length)]
            guard name.allSatisfy({ $0 >= 0x21 && $0 <= 0x7E }) else { throw ElementCodecError.malformed("a font that is not ASCII") }
            font = String(decoding: name, as: UTF8.self)
            // Flags a newer app adds are passed over: the words are still read.
            autoWidth = flags & autoWidthFlag != 0
            look = TextLook(
                bold: flags & boldFlag != 0,
                italic: flags & italicFlag != 0,
                underline: flags & underlineFlag != 0,
                strike: flags & strikeFlag != 0,
                align: TextAlign.from(id: Int(bytes[header + 1]))
            )
            start = header + 3 + length
        }
        guard bytes.count <= start + TextElement.maxTextBytes else { throw ElementCodecError.malformed("oversized: \(bytes.count) bytes") }
        let text = String(decoding: bytes[start...], as: UTF8.self)
        return Decoded(text: text, width: width, height: height, fontSize: fontSize, font: font, look: look, autoWidth: autoWidth)
    }

    /// Java's US-ASCII encoder: a character outside ASCII becomes `?`.
    private static func asciiBytes(_ text: String) -> [UInt8] {
        text.unicodeScalars.map { $0.value < 0x80 ? UInt8($0.value) : 0x3F }
    }
}

/// Binary encoding of what an ``ImageElement`` stores besides its place on
/// the page. Specified in `docs/spec/text-and-image-format.md`. A picture
/// nothing has been erased from is written as version 1, as it always was;
/// one with erasures, as version 2.
///
/// ```
/// byte   version   1, or 2
/// int32  width     the bits of an IEEE 754 single, big-endian; page points
/// int32  height    the same
/// bytes  blob      ASCII: 64 lower case hex digits
/// int32  count     version 2 only: how many erasures follow
///   int32  radius  the bits of a single; in the picture's own units
///   int32  points  how many points
///   int32 x, int32 y per point, the bits of singles
/// ```
public enum ImageCodec {
    public static let version = 2
    private static let hashLength = 64

    public struct Decoded: Equatable, Sendable {
        public var blob: String
        public var width: Float
        public var height: Float
        public var erased: [Erasure]

        public init(blob: String, width: Float, height: Float, erased: [Erasure] = []) {
            self.blob = blob
            self.width = width
            self.height = height
            self.erased = erased
        }
    }

    /// - Throws: ``ElementCodecError/unwritable(_:)`` for a name that is not a
    ///   hash, or more erasing than a picture keeps.
    public static func encode(_ blob: String, width: Float, height: Float, erased: [Erasure] = []) throws -> [UInt8] {
        guard ImageElement.isValidHash(blob) else { throw ElementCodecError.unwritable("not a picture hash") }
        guard erased.reduce(0, { $0 + $1.pointCount }) <= ImageElement.maxErasedPoints else {
            throw ElementCodecError.unwritable("too much erasing")
        }
        var out = ByteCodec.Writer()
        out.byte(erased.isEmpty ? 1 : 2)
        out.float(width)
        out.float(height)
        for unit in blob.utf16 { out.byte(Int(unit)) }
        if !erased.isEmpty {
            out.int(Int32(erased.count))
            for erasure in erased {
                out.float(erasure.radius)
                out.int(Int32(erasure.pointCount))
                for value in erasure.points { out.float(value) }
            }
        }
        return out.bytes
    }

    /// - Throws: ``ElementCodecError/malformed(_:)`` when the bytes are not a picture this version can read.
    public static func decode(_ bytes: [UInt8]) throws -> Decoded {
        var read = ByteCodec.Reader(bytes)
        let version = try read.byte()
        guard version == 1 || version == 2 else { throw ElementCodecError.malformed("unknown version \(version)") }
        let width = try read.float()
        let height = try read.float()
        guard width.isFinite, height.isFinite, width > 0, height > 0 else {
            throw ElementCodecError.malformed("a box of \(width) by \(height)")
        }
        var name: [Unicode.Scalar] = []
        for _ in 0..<hashLength { name.append(Unicode.Scalar(UInt8(try read.byte()))) }
        let blob = String(String.UnicodeScalarView(name))
        guard ImageElement.isValidHash(blob) else { throw ElementCodecError.malformed("not a picture hash") }
        var erased: [Erasure] = []
        if version == 2 {
            let count = Int(try read.int())
            guard count >= 1, count <= ImageElement.maxErasedPoints else { throw ElementCodecError.malformed("\(count) erasures") }
            var total: Int32 = 0
            for _ in 0..<count {
                let radius = try read.float()
                let points = try read.int()
                total = total &+ points
                guard points >= 1, total <= Int32(ImageElement.maxErasedPoints) else {
                    throw ElementCodecError.malformed("\(total) points erased")
                }
                guard radius.isFinite, radius > 0 else { throw ElementCodecError.malformed("an erasure \(radius) wide") }
                // Read one at a time: a forged count runs out of bytes, never out of memory.
                var values: [Float] = []
                for _ in 0..<(Int(points) * 2) { values.append(try read.float()) }
                guard values.allSatisfy(\.isFinite) else { throw ElementCodecError.malformed("an erasure off the page") }
                erased.append(Erasure(points: values, radius: radius))
            }
        }
        try read.end()
        return Decoded(blob: blob, width: width, height: height, erased: erased)
    }
}

/// Big-endian 32-bit integers in byte arrays, as every stored format here
/// writes them. Android's internal `Bytes`.
enum ByteCodec {
    /// Writes bytes, big-endian, growing as it goes.
    struct Writer {
        private(set) var bytes: [UInt8] = []

        init() {
            bytes.reserveCapacity(64)
        }

        mutating func byte(_ value: Int) {
            bytes.append(UInt8(truncatingIfNeeded: value))
        }

        mutating func int(_ value: Int32) {
            ByteCodec.appendInt(&bytes, value)
        }

        mutating func float(_ value: Float) {
            int(Int32(bitPattern: value.bitPattern))
        }

        /// A 16-bit length, then the UTF-8 bytes; cut to what that length can say.
        mutating func string(_ value: String) {
            var utf8 = Array(value.utf8)
            if utf8.count > maxString { utf8 = Array(utf8.prefix(maxString)) }
            bytes.append(UInt8(truncatingIfNeeded: utf8.count >> 8))
            bytes.append(UInt8(truncatingIfNeeded: utf8.count))
            bytes += utf8
        }
    }

    /// Reads what a ``Writer`` wrote, refusing to read past the end.
    struct Reader {
        private let bytes: [UInt8]
        private var at = 0

        init(_ bytes: [UInt8]) {
            self.bytes = bytes
        }

        private func need(_ n: Int) throws {
            if at + n > bytes.count { throw ElementCodecError.malformed("truncated") }
        }

        mutating func byte() throws -> Int {
            try need(1)
            defer { at += 1 }
            return Int(bytes[at])
        }

        mutating func int() throws -> Int32 {
            try need(4)
            defer { at += 4 }
            return ByteCodec.int(bytes, at)
        }

        mutating func float() throws -> Float {
            Float(bitPattern: UInt32(bitPattern: try int()))
        }

        mutating func string() throws -> String {
            try need(2)
            let length = Int(bytes[at]) << 8 | Int(bytes[at + 1])
            at += 2
            try need(length)
            defer { at += length }
            return String(decoding: bytes[at..<(at + length)], as: UTF8.self)
        }

        /// The bytes must end here.
        func end() throws {
            if at != bytes.count { throw ElementCodecError.malformed("\(bytes.count - at) bytes left over") }
        }
    }

    static let maxString = 0xFFFF

    static func appendInt(_ bytes: inout [UInt8], _ value: Int32) {
        let v = UInt32(bitPattern: value)
        bytes.append(UInt8(truncatingIfNeeded: v >> 24))
        bytes.append(UInt8(truncatingIfNeeded: v >> 16))
        bytes.append(UInt8(truncatingIfNeeded: v >> 8))
        bytes.append(UInt8(truncatingIfNeeded: v))
    }

    static func putInt(_ bytes: inout [UInt8], _ at: Int, _ value: Int32) {
        let v = UInt32(bitPattern: value)
        bytes[at] = UInt8(truncatingIfNeeded: v >> 24)
        bytes[at + 1] = UInt8(truncatingIfNeeded: v >> 16)
        bytes[at + 2] = UInt8(truncatingIfNeeded: v >> 8)
        bytes[at + 3] = UInt8(truncatingIfNeeded: v)
    }

    static func int(_ bytes: [UInt8], _ at: Int) -> Int32 {
        Int32(bitPattern: UInt32(bytes[at]) << 24 | UInt32(bytes[at + 1]) << 16 | UInt32(bytes[at + 2]) << 8 | UInt32(bytes[at + 3]))
    }
}
