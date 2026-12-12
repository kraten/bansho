// Text the way Kotlin sees it: a string of UTF-16 units. Lengths, limits,
// `take`, ordering and equality all count and compare those units, so the
// port does too. (Swift compares strings by canonical equivalence and Unicode
// order; Kotlin by plain UTF-16 units. They differ beyond the basic plane and
// on combining marks.)

extension String {
    /// Kotlin's `length`: UTF-16 units.
    var kLength: Int { utf16.count }

    /// Kotlin's `take(n)`: the first `n` UTF-16 units. When that splits a pair
    /// of surrogates, Kotlin keeps half of the pair, which every encoder here
    /// writes as `?`; so does this.
    func kTake(_ n: Int) -> String {
        let units = utf16
        guard units.count > n else { return self }
        var prefix = Array(units.prefix(max(0, n)))
        if let last = prefix.last, UTF16.isLeadSurrogate(last) {
            prefix[prefix.count - 1] = 0x3F
        }
        return String(decoding: prefix, as: UTF16.self)
    }

    /// True when the two are the same UTF-16 units, as Kotlin's `==` is.
    func kEquals(_ other: String) -> Bool { utf16.elementsEqual(other.utf16) }

    /// Kotlin's `compareTo`: UTF-16 units in order.
    func kCompare(_ other: String) -> Int {
        var a = utf16.makeIterator()
        var b = other.utf16.makeIterator()
        while true {
            switch (a.next(), b.next()) {
            case (nil, nil): return 0
            case (nil, _): return -1
            case (_, nil): return 1
            case let (x?, y?) where x != y: return Int(x) - Int(y)
            default: continue
            }
        }
    }

    func kLess(_ other: String) -> Bool { kCompare(other) < 0 }

    /// Kotlin's `trim()`: drops Kotlin's whitespace from both ends.
    func kTrim() -> String {
        let units = Array(utf16)
        var start = 0
        var end = units.count
        while start < end, kIsWhitespace(units[start]) { start += 1 }
        while end > start, kIsWhitespace(units[end - 1]) { end -= 1 }
        return String(decoding: units[start..<end], as: UTF16.self)
    }

    /// Kotlin's `substringBefore(delimiter)`: everything when it is not there.
    func kSubstringBefore(_ delimiter: String) -> String {
        guard let at = kIndexOf(delimiter) else { return self }
        return String(decoding: Array(utf16)[..<at], as: UTF16.self)
    }

    /// Kotlin's `substringAfter(delimiter)`: everything when it is not there.
    func kSubstringAfter(_ delimiter: String) -> String {
        guard let at = kIndexOf(delimiter) else { return self }
        return String(decoding: Array(utf16)[(at + delimiter.utf16.count)...], as: UTF16.self)
    }

    /// The first place `needle` starts, in UTF-16 units.
    func kIndexOf(_ needle: String) -> Int? {
        let haystack = Array(utf16)
        let target = Array(needle.utf16)
        guard target.count <= haystack.count else { return nil }
        if target.isEmpty { return 0 }
        for start in 0...(haystack.count - target.count) where haystack[start..<start + target.count].elementsEqual(target) {
            return start
        }
        return nil
    }

    func kStartsWith(_ prefix: String) -> Bool { utf16.starts(with: prefix.utf16) }

    func kEndsWith(_ suffix: String) -> Bool { utf16.reversed().starts(with: suffix.utf16.reversed()) }

    /// Kotlin's `startsWith(prefix, ignoreCase = true)`, which compares one
    /// UTF-16 unit at a time by its upper and lower case.
    func kStartsWithIgnoringCase(_ prefix: String) -> Bool {
        let units = Array(utf16)
        let wanted = Array(prefix.utf16)
        guard units.count >= wanted.count else { return false }
        for i in wanted.indices where !kCharEqualsIgnoringCase(units[i], wanted[i]) { return false }
        return true
    }

    /// Kotlin's `removePrefix`.
    func kRemovePrefix(_ prefix: String) -> String {
        guard kStartsWith(prefix) else { return self }
        return String(decoding: Array(utf16)[prefix.utf16.count...], as: UTF16.self)
    }

    /// Kotlin's `removeSuffix`.
    func kRemoveSuffix(_ suffix: String) -> String {
        guard kEndsWith(suffix) else { return self }
        let units = Array(utf16)
        return String(decoding: units[..<(units.count - suffix.utf16.count)], as: UTF16.self)
    }
}

/// Java's `Character.isISOControl`: U+0000 to U+001F and U+007F to U+009F.
@inline(__always) func kIsISOControl(_ unit: UInt16) -> Bool {
    unit <= 0x1F || (unit >= 0x7F && unit <= 0x9F)
}

/// Kotlin's `Char.isWhitespace()`: Java's whitespace or space characters.
func kIsWhitespace(_ unit: UInt16) -> Bool {
    switch unit {
    case 0x09...0x0D, 0x1C...0x1F: return true
    default:
        guard let scalar = Unicode.Scalar(UInt32(unit)) else { return false }
        switch scalar.properties.generalCategory {
        case .spaceSeparator, .lineSeparator, .paragraphSeparator: return true
        default: return false
        }
    }
}

/// Kotlin's `Char.equals(other, ignoreCase = true)`: equal in upper case, or
/// in the lower case of the upper case.
func kCharEqualsIgnoringCase(_ a: UInt16, _ b: UInt16) -> Bool {
    if a == b { return true }
    let upperA = kSimpleCase(a, upper: true)
    let upperB = kSimpleCase(b, upper: true)
    return upperA == upperB || kSimpleCase(upperA, upper: false) == kSimpleCase(upperB, upper: false)
}

/// One UTF-16 unit's own upper or lower case, where that is one unit too.
private func kSimpleCase(_ unit: UInt16, upper: Bool) -> UInt16 {
    guard let scalar = Unicode.Scalar(UInt32(unit)) else { return unit }
    let mapped = upper ? scalar.properties.uppercaseMapping : scalar.properties.lowercaseMapping
    let units = Array(mapped.utf16)
    return units.count == 1 ? units[0] : unit
}

/// The value of a decimal digit as Java's `Character.digit(c, 10)` reads it:
/// any digit of the basic plane, in any script.
private func kDigit(_ unit: UInt16) -> Int? {
    if unit >= 0x30 && unit <= 0x39 { return Int(unit - 0x30) }
    guard unit >= 0x80, let scalar = Unicode.Scalar(UInt32(unit)),
          scalar.properties.numericType == .decimal,
          let value = scalar.properties.numericValue
    else { return nil }
    return Int(value)
}

/// Kotlin's `String.toLongOrNull()`: an optional sign and decimal digits of
/// any script, and nothing else; null when it does not fit.
func kToLongOrNull(_ text: String) -> Int64? {
    let units = Array(text.utf16)
    guard !units.isEmpty else { return nil }
    var i = 0
    var negative = false
    if units[0] == 0x2D || units[0] == 0x2B {
        guard units.count > 1 else { return nil }
        negative = units[0] == 0x2D
        i = 1
    }
    // Accumulated as a negative number, as Kotlin does, so Long.MIN_VALUE fits.
    var result: Int64 = 0
    let limit: Int64 = negative ? .min : -.max
    while i < units.count {
        guard let digit = kDigit(units[i]) else { return nil }
        let (times, overflow) = result.multipliedReportingOverflow(by: 10)
        guard !overflow, times >= limit + Int64(digit) else { return nil }
        result = times - Int64(digit)
        i += 1
    }
    return negative ? result : -result
}
