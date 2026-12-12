import Foundation

/// Identifiers, the same as Android's `Ids`: every row is keyed by a UUID
/// version 7, 48 bits of Unix time in milliseconds followed by random bits, so
/// ids made on different devices never collide and sort by when they were made.
public enum Ids {
    /// A new UUIDv7 in canonical lower-case text form.
    public static func next(now: Date = Date()) -> String {
        var entropy = [UInt8](repeating: 0, count: 16)
        var generator = SystemRandomNumberGenerator()
        for i in entropy.indices { entropy[i] = UInt8.random(in: 0...255, using: &generator) }
        return format(millis: UInt64(max(0, now.timeIntervalSince1970 * 1000)), entropy: entropy)
    }

    /// Builds the UUIDv7 text for a timestamp and 16 bytes of entropy.
    static func format(millis: UInt64, entropy: [UInt8]) -> String {
        precondition(entropy.count == 16, "entropy must be 16 bytes")
        var bytes = entropy
        for i in 0..<6 { bytes[i] = UInt8(truncatingIfNeeded: millis >> (40 - 8 * UInt64(i))) }
        bytes[6] = (bytes[6] & 0x0f) | 0x70 // version 7
        bytes[8] = (bytes[8] & 0x3f) | 0x80 // RFC 9562 variant
        var text = ""
        for (i, byte) in bytes.enumerated() {
            if i == 4 || i == 6 || i == 8 || i == 10 { text += "-" }
            text += String(format: "%02x", byte)
        }
        return text
    }
}
