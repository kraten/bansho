import Foundation

/// Identifiers, the same as Android's `Ids`: every row is keyed by a UUID
/// version 7, 48 bits of Unix time in milliseconds followed by random bits, so
/// ids made on different devices never collide and sort by when they were made.
public enum Ids {
    /// A new UUIDv7 in canonical lower-case text form.
    public static func next(now: Date = Date()) -> String {
        next(nowMillis: Int64(max(0, now.timeIntervalSince1970 * 1000)))
    }

    /// A new UUIDv7 for a time in Unix milliseconds.
    public static func next(nowMillis: Int64) -> String {
        var entropy = [UInt8](repeating: 0, count: 16)
        var generator = SystemRandomNumberGenerator()
        for i in entropy.indices { entropy[i] = UInt8.random(in: 0...255, using: &generator) }
        return format(millis: UInt64(bitPattern: nowMillis), entropy: entropy)
    }

    /// Builds the UUIDv7 text for a timestamp and 16 bytes of entropy.
    static func format(millis: UInt64, entropy: [UInt8]) -> String {
        precondition(entropy.count == 16, "entropy must be 16 bytes")
        var bytes = entropy
        for i in 0..<6 { bytes[i] = UInt8(truncatingIfNeeded: millis >> (40 - 8 * UInt64(i))) }
        bytes[6] = (bytes[6] & 0x0f) | 0x70 // version 7
        bytes[8] = (bytes[8] & 0x3f) | 0x80 // RFC 9562 variant
        let hex = Array("0123456789abcdef".utf8)
        var text = [UInt8]()
        text.reserveCapacity(36)
        for (i, byte) in bytes.enumerated() {
            if i == 4 || i == 6 || i == 8 || i == 10 { text.append(UInt8(ascii: "-")) }
            text.append(hex[Int(byte >> 4)])
            text.append(hex[Int(byte & 0x0f)])
        }
        return String(decoding: text, as: UTF8.self)
    }

    /// True when `value` is a well-formed lower-case UUID of any version.
    public static func isValid(_ value: String) -> Bool {
        let units = Array(value.utf16)
        guard units.count == 36 else { return false }
        for (i, c) in units.enumerated() {
            if i == 8 || i == 13 || i == 18 || i == 23 {
                if c != 0x2D { return false }
            } else if !((c >= 0x30 && c <= 0x39) || (c >= 0x61 && c <= 0x66)) {
                return false
            }
        }
        return true
    }
}
