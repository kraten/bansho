/// Why an order key could not be made.
public enum OrderKeyError: Error, Equatable, Sendable {
    /// A key holds a character outside the key alphabet.
    case notAKey(String)
    /// The lower bound does not sort before the upper one.
    case misordered(lower: String, upper: String)
}

/// Sort keys for pages. The same as Android's `OrderKey`.
///
/// A key is a string that compares with plain byte order. A new key can
/// always be made between any two existing keys without touching either, so
/// inserting or moving a page changes exactly one row. That is what lets two
/// devices reorder pages offline and still merge: neither has to renumber the
/// list.
///
/// Keys are four base-62 digits (a counter, so appending stays short) followed
/// by an optional fraction that grows only when pages are inserted between two
/// neighbours. Two devices may mint the same key; callers break ties by page id.
///
/// Compare keys with ``compare(_:_:)``, which is plain byte order, as Kotlin's
/// `String.compareTo` is for these characters.
public enum OrderKey {
    private static let alphabet = Array("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz".utf8)
    private static let base = 62
    private static let head = 4
    private static let maxHead = base * base * base * base - 1

    /// The key for the first page of a notebook: the middle of the counter range.
    public static let first: String = encodeHead(base * base * base * base / 2)

    /// A key that sorts after `key`.
    /// - Throws: ``OrderKeyError/notAKey(_:)`` when `key` holds a character outside the alphabet.
    public static func after(_ key: String?) throws -> String {
        guard let key else { return first }
        if let value = try decodeHead(key), value < maxHead { return encodeHead(value + 1) }
        return try between(key, nil)
    }

    /// A key that sorts before `key`.
    public static func before(_ key: String?) throws -> String {
        guard let key else { return first }
        // Stay off head 0: it is the lower bound that `between` bisects against.
        if let value = try decodeHead(key), value > 1 { return encodeHead(value - 1) }
        return try between(nil, key)
    }

    /// A key strictly between `lower` and `upper`. Nil means "no bound on
    /// that side". When both are given, `lower` must sort before `upper`.
    public static func between(_ lower: String?, _ upper: String?) throws -> String {
        if let lower, let upper, lower.kCompare(upper) >= 0 {
            throw OrderKeyError.misordered(lower: lower, upper: upper)
        }
        let low = lower.map { Array($0.utf16) }
        let up = upper.map { Array($0.utf16) }
        var out: [UInt8] = []
        var upperOpen = upper == nil
        var i = 0
        while true {
            let lo = try low.flatMap { i < $0.count ? try digit($0[i]) : nil } ?? 0
            let hi = upperOpen ? base : (try up.flatMap { i < $0.count ? try digit($0[i]) : nil } ?? base)
            if hi - lo > 1 {
                out.append(alphabet[(lo + hi) / 2])
                return String(decoding: out, as: UTF8.self)
            }
            out.append(alphabet[lo])
            // Once the prefix is strictly below the upper key, the rest of the
            // new key only has to stay above what is left of the lower key.
            if hi - lo == 1 { upperOpen = true }
            i += 1
        }
    }

    /// True when `key` only uses the key alphabet and is not empty.
    public static func isValid(_ key: String) -> Bool {
        !key.isEmpty && key.utf16.allSatisfy { unit in alphabet.contains { UInt16($0) == unit } }
    }

    /// Plain byte order of two keys, the order pages sort in: below 0 when
    /// `a` comes first.
    public static func compare(_ a: String, _ b: String) -> Int { a.kCompare(b) }

    private static func digit(_ unit: UInt16) throws -> Int {
        guard let value = alphabet.firstIndex(where: { UInt16($0) == unit }) else {
            throw OrderKeyError.notAKey(String(decoding: [unit], as: UTF16.self))
        }
        return value
    }

    /// The counter at the front of `key`, or nil when the key is too short to
    /// have one. Any fraction after the counter is ignored: stepping the
    /// counter already moves past every key that shares it.
    private static func decodeHead(_ key: String) throws -> Int? {
        let units = Array(key.utf16)
        if units.count < head { return nil }
        var value = 0
        for i in 0..<head { value = value * base + (try digit(units[i])) }
        return value
    }

    private static func encodeHead(_ value: Int) -> String {
        var chars = [UInt8](repeating: 0, count: head)
        var v = value
        for i in stride(from: head - 1, through: 0, by: -1) {
            chars[i] = alphabet[v % base]
            v /= base
        }
        return String(decoding: chars, as: UTF8.self)
    }
}
