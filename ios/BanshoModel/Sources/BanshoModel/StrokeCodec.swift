/// Why stroke bytes could not be read, or samples could not be written.
public enum StrokeCodecError: Error, Equatable, Sendable {
    /// The bytes are not a valid version 1 stroke: damaged, truncated, or from a newer app.
    case malformed(String)
    /// The samples cannot be stored: too many of them, a time that goes back, or a value that is not a number.
    case unwritable(String)
}

/// Binary encoding of ``StrokePoints``, version 1.
///
/// The format is specified in `docs/spec/stroke-format.md`, and this must match
/// the reference implementation in `android/core/model` byte for byte. In short:
///
/// ```
/// byte    version            always 1
/// byte    flags              bit0 pressure, bit1 tilt, bit2 orientation,
///                            bits 4-5 input tool (0 unknown, 1 mouse, 2 touch, 3 stylus)
/// varint  count
/// count times:
///   zigzag varint  x delta          1/100 of a point
///   zigzag varint  y delta          1/100 of a point
///   varint         time delta       milliseconds, never negative
///   zigzag varint  pressure delta   1/1023 steps          (only if bit0)
///   zigzag varint  tilt delta       1/1000 of a radian    (only if bit1)
///   zigzag varint  orientation delta, 1/1000 of a radian  (only if bit2)
/// ```
///
/// All arithmetic is 32-bit, as on Android: values are quantised in `Float`
/// and deltas wrap as an `Int32` does, so both apps write the same bytes.
public enum StrokeCodec {
    public static let version: UInt8 = 1

    /// Quantisation steps per unit for each channel.
    public static let positionSteps: Float = 100
    public static let pressureSteps: Float = 1023
    public static let angleSteps: Float = 1000

    /// Upper bound on samples in one stroke. Reading refuses anything larger.
    public static let maxPoints = 1_000_000

    private static let flagPressure: UInt8 = 1
    private static let flagTilt: UInt8 = 2
    private static let flagOrientation: UInt8 = 4
    private static let toolShift: UInt8 = 4
    private static let toolMask: UInt8 = 0x3
    private static let knownFlags: UInt8 = flagPressure | flagTilt | flagOrientation | (toolMask << toolShift)

    public static func encode(_ points: StrokePoints) throws -> [UInt8] {
        let count = points.count
        guard count <= maxPoints else {
            throw StrokeCodecError.unwritable("stroke has \(count) samples, the limit is \(maxPoints)")
        }
        var flags: UInt8 = 0
        if points.pressure != nil { flags |= flagPressure }
        if points.tilt != nil { flags |= flagTilt }
        if points.orientation != nil { flags |= flagOrientation }
        flags |= (points.tool.rawValue & toolMask) << toolShift

        var out = ByteWriter(capacity: 8 + count * 6)
        out.byte(version)
        out.byte(flags)
        out.varint(UInt32(count))

        var prevX: Int32 = 0
        var prevY: Int32 = 0
        var prevT: Int32 = 0
        var prevP: Int32 = 0
        var prevTilt: Int32 = 0
        var prevOrientation: Int32 = 0
        for i in 0..<count {
            let qx = try quantise(points.x[i], positionSteps)
            let qy = try quantise(points.y[i], positionSteps)
            let time = points.t[i]
            guard time >= prevT else { throw StrokeCodecError.unwritable("sample times must never decrease") }
            out.zigzag(qx &- prevX)
            out.zigzag(qy &- prevY)
            out.varint(UInt32(bitPattern: time &- prevT))
            prevX = qx
            prevY = qy
            prevT = time
            if let pressure = points.pressure {
                let q = try quantise(min(max(pressure[i], 0), 1), pressureSteps)
                out.zigzag(q &- prevP)
                prevP = q
            }
            if let tilt = points.tilt {
                let q = try quantise(tilt[i], angleSteps)
                out.zigzag(q &- prevTilt)
                prevTilt = q
            }
            if let orientation = points.orientation {
                let q = try quantise(orientation[i], angleSteps)
                out.zigzag(q &- prevOrientation)
                prevOrientation = q
            }
        }
        return out.bytes
    }

    /// Reads version 1 stroke bytes.
    /// - Throws: ``StrokeCodecError/malformed(_:)`` when `bytes` is not a valid stroke. It never traps.
    public static func decode(_ bytes: [UInt8]) throws -> StrokePoints {
        var input = ByteReader(bytes)
        let version = try input.byte()
        guard version == Self.version else { throw StrokeCodecError.malformed("unknown stroke version \(version)") }
        let flags = try input.byte()
        guard flags & ~knownFlags == 0 else { throw StrokeCodecError.malformed("unknown stroke flags \(flags)") }
        let count = Int(Int32(bitPattern: try input.varint()))
        guard count >= 0, count <= maxPoints else {
            throw StrokeCodecError.malformed("sample count \(count) is out of range")
        }
        // Each sample is at least three bytes, so a count larger than the
        // remaining bytes allow is corrupt. Checking first keeps a forged
        // header from making us allocate a huge array.
        guard count * 3 <= input.remaining else {
            throw StrokeCodecError.malformed("sample count \(count) exceeds the data present")
        }

        var x = [Float](repeating: 0, count: count)
        var y = [Float](repeating: 0, count: count)
        var t = [Int32](repeating: 0, count: count)
        var pressure = flags & flagPressure != 0 ? [Float](repeating: 0, count: count) : nil
        var tilt = flags & flagTilt != 0 ? [Float](repeating: 0, count: count) : nil
        var orientation = flags & flagOrientation != 0 ? [Float](repeating: 0, count: count) : nil

        var qx: Int32 = 0
        var qy: Int32 = 0
        var time: Int32 = 0
        var qp: Int32 = 0
        var qTilt: Int32 = 0
        var qOrientation: Int32 = 0
        for i in 0..<count {
            qx = qx &+ (try input.zigzag())
            qy = qy &+ (try input.zigzag())
            let delta = Int32(bitPattern: try input.varint())
            let (next, overflow) = time.addingReportingOverflow(delta)
            guard delta >= 0, !overflow else { throw StrokeCodecError.malformed("sample time overflow") }
            time = next
            x[i] = Float(qx) / positionSteps
            y[i] = Float(qy) / positionSteps
            t[i] = time
            if pressure != nil {
                qp = qp &+ (try input.zigzag())
                pressure![i] = min(max(Float(qp) / pressureSteps, 0), 1)
            }
            if tilt != nil {
                qTilt = qTilt &+ (try input.zigzag())
                tilt![i] = Float(qTilt) / angleSteps
            }
            if orientation != nil {
                qOrientation = qOrientation &+ (try input.zigzag())
                orientation![i] = Float(qOrientation) / angleSteps
            }
        }
        guard input.remaining == 0 else {
            throw StrokeCodecError.malformed("\(input.remaining) unexpected trailing bytes")
        }
        let tool = InputTool(rawValue: (flags >> toolShift) & toolMask) ?? .unknown
        return StrokePoints(x: x, y: y, t: t, pressure: pressure, tilt: tilt, orientation: orientation, tool: tool)
    }

    /// `value` in whole steps: `floor(value * steps + 0.5)`, the product taken
    /// in `Float` and the half added exactly, as Kotlin's `roundToInt` does.
    /// Values past the range of an `Int32` are held at its ends, as there.
    static func quantise(_ value: Float, _ steps: Float) throws -> Int32 {
        let product = value * steps
        guard !product.isNaN else { throw StrokeCodecError.unwritable("a sample value is not a number") }
        let down = product.rounded(.down)
        let rounded = product - down >= 0.5 ? down + 1 : down
        // 2^31 is the first Float past Int32.max; every Float below it fits.
        if rounded >= 2_147_483_648 { return .max }
        if rounded <= -2_147_483_648 { return .min }
        return Int32(rounded)
    }

    private struct ByteWriter {
        private(set) var bytes: [UInt8]

        init(capacity: Int) {
            bytes = []
            bytes.reserveCapacity(capacity)
        }

        mutating func byte(_ value: UInt8) {
            bytes.append(value)
        }

        /// Unsigned LEB128. Negative values are written as their 32-bit pattern.
        mutating func varint(_ value: UInt32) {
            var v = value
            while v & ~0x7f != 0 {
                bytes.append(UInt8(v & 0x7f) | 0x80)
                v >>= 7
            }
            bytes.append(UInt8(v))
        }

        mutating func zigzag(_ value: Int32) {
            varint(UInt32(bitPattern: (value << 1) ^ (value >> 31)))
        }
    }

    private struct ByteReader {
        private let bytes: [UInt8]
        private var position = 0

        init(_ bytes: [UInt8]) {
            self.bytes = bytes
        }

        var remaining: Int { bytes.count - position }

        mutating func byte() throws -> UInt8 {
            guard position < bytes.count else { throw StrokeCodecError.malformed("unexpected end of stroke data") }
            defer { position += 1 }
            return bytes[position]
        }

        mutating func varint() throws -> UInt32 {
            var result: UInt32 = 0
            var shift: UInt32 = 0
            while true {
                let b = try byte()
                // The fifth byte may only carry the top four bits of a 32-bit value.
                if shift == 28, b & 0xf0 != 0 {
                    throw StrokeCodecError.malformed("varint is longer than 32 bits")
                }
                result |= UInt32(b & 0x7f) << shift
                if b & 0x80 == 0 { return result }
                shift += 7
                if shift > 28 { throw StrokeCodecError.malformed("varint is longer than 32 bits") }
            }
        }

        mutating func zigzag() throws -> Int32 {
            let v = try varint()
            return Int32(bitPattern: v >> 1) ^ -Int32(bitPattern: v & 1)
        }
    }
}
