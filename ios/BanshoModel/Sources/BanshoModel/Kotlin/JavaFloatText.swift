/// Floats as text, the way the JVM Android's model is tested on writes and
/// reads them: `Float.toString` and `Float.parseFloat` of Java 17.
///
/// The linked folder stores sizes and coordinates as JSON numbers, and Kotlin
/// writes each with `Float.toString`. So that both apps write the same bytes,
/// this is a port of the JDK's `FloatingDecimal` for a float: the same digits
/// (which are not always the shortest that read back: 2^-126 is
/// `1.17549435E-38`), the same switch to `E` notation below 10^-3 and from
/// 10^7, and at least one digit after the point.
enum JavaFloatText {
    // MARK: - Writing

    static func string(_ value: Float) -> String {
        if value.isNaN { return "NaN" }
        if value.isInfinite { return value < 0 ? "-Infinity" : "Infinity" }
        let bits = value.bitPattern
        let negative = bits >> 31 != 0
        var fraction = Int64(bits & 0x7F_FFFF)
        var binaryExponent = Int((bits >> 23) & 0xFF)
        let significantBits: Int
        if binaryExponent == 0 {
            if fraction == 0 { return negative ? "-0.0" : "0.0" }
            // A subnormal: normalised so the leading one sits where the hidden bit would.
            let leadingZeros = UInt32(fraction).leadingZeroBitCount
            let shift = leadingZeros - (31 - 23)
            fraction <<= Int64(shift)
            binaryExponent = 1 - shift
            significantBits = 32 - leadingZeros
        } else {
            fraction |= 0x80_0000
            significantBits = 24
        }
        binaryExponent -= 127
        var digits = Digits()
        digits.convert(binaryExponent: binaryExponent, fractionBits: fraction << (52 - 23), significantBits: significantBits)
        return digits.text(negative: negative)
    }

    /// The decimal digits of a float and where the point goes: the value is
    /// `0.d1d2d3... * 10^exponent`.
    private struct Digits {
        var digits: [Int] = []
        var exponent = 0

        private static let bitsOfPowersOf5 = [
            0, 3, 5, 7, 10, 12, 14, 17, 19, 21, 24, 26, 28, 31, 33, 35, 38, 40, 42, 45, 47, 49, 52, 54, 56, 59, 61,
        ]
        private static let smallPowersOf5: [Int32] = (0..<14).map { Int32(pow5($0)) }
        private static let longPowersOf5: [Int64] = (0..<27).map { pow5($0) }
        private static let insignificantDigitsForPow2 = [
            0, 0, 0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 5, 5, 5, 6, 6, 6, 6, 7, 7, 7,
            8, 8, 8, 9, 9, 9, 9, 10, 10, 10, 11, 11, 11, 12, 12, 12, 12, 13, 13, 13, 14, 14, 14,
            15, 15, 15, 15, 16, 16, 16, 17, 17, 17, 18, 18, 18, 19,
        ]

        private static func pow5(_ n: Int) -> Int64 {
            var value: Int64 = 1
            for _ in 0..<n { value *= 5 }
            return value
        }

        private static func bits5(_ n: Int) -> Int {
            n < bitsOfPowersOf5.count ? bitsOfPowersOf5[n] : n * 3
        }

        /// `BinaryToASCIIBuffer.dtoa`, in Java's compatible format.
        mutating func convert(binaryExponent binExp: Int, fractionBits: Int64, significantBits: Int) {
            let tailZeros = fractionBits.trailingZeroBitCount
            let fractionBitCount = 52 + 1 - tailZeros
            let tinyBits = max(0, fractionBitCount - binExp - 1)
            if binExp <= 62, binExp >= -21, tinyBits < Self.longPowersOf5.count,
               fractionBitCount + Self.bitsOfPowersOf5[tinyBits] < 64, tinyBits == 0 {
                // A whole number that fits in a long.
                let insignificant = binExp > significantBits
                    ? Self.insignificant(binExp - significantBits - 1)
                    : 0
                let whole = binExp >= 52 ? fractionBits << Int64(binExp - 52) : fractionBits >> Int64(52 - binExp)
                developLong(whole, insignificant: insignificant)
                return
            }

            var decimalExponent = Self.estimateDecimalExponent(fractionBits, binExp)
            let b5 = max(0, -decimalExponent)
            var b2 = b5 + tinyBits + binExp
            let s5 = max(0, decimalExponent)
            var s2 = s5 + tinyBits
            let m5 = b5
            var m2 = b2 - significantBits
            let fraction = fractionBits >> Int64(tailZeros)
            b2 -= fractionBitCount - 1
            let common = min(b2, s2)
            b2 -= common
            s2 -= common
            m2 -= common
            // At a power of two the float below is only half as far away.
            if fractionBitCount == 1 { m2 -= 1 }
            if m2 < 0 {
                b2 -= m2
                s2 -= m2
                m2 = 0
            }
            let bBits = fractionBitCount + b2 + Self.bits5(b5)
            let tenSBits = s2 + 1 + Self.bits5(s5 + 1)

            var low: Bool
            var high: Bool
            var lowDigitDifference: Int64
            digits = []
            if bBits < 64, tenSBits < 64 {
                if bBits < 32, tenSBits < 32 {
                    // Everything fits an int: Java's int arithmetic, overflow and all.
                    var b = (Int32(truncatingIfNeeded: fraction) &* Self.smallPowersOf5[b5]) &<< Int32(b2)
                    let s = Self.smallPowersOf5[s5] &<< Int32(s2)
                    var m = Self.smallPowersOf5[m5] &<< Int32(m2)
                    let tens = s &* 10
                    var q = b / s
                    b = 10 &* (b % s)
                    m = m &* 10
                    low = b < m
                    high = b &+ m > tens
                    if q == 0, !high { decimalExponent -= 1 } else { digits.append(Int(q)) }
                    if decimalExponent < -3 || decimalExponent >= 8 {
                        high = false
                        low = false
                    }
                    while !low, !high {
                        q = b / s
                        b = 10 &* (b % s)
                        m = m &* 10
                        if m > 0 {
                            low = b < m
                            high = b &+ m > tens
                        } else {
                            low = true
                            high = true
                        }
                        digits.append(Int(q))
                    }
                    lowDigitDifference = Int64((b &<< 1) &- tens)
                } else {
                    // Everything fits a long.
                    var b = (fraction &* Self.longPowersOf5[b5]) &<< Int64(b2)
                    let s = Self.longPowersOf5[s5] &<< Int64(s2)
                    var m = Self.longPowersOf5[m5] &<< Int64(m2)
                    let tens = s &* 10
                    var q = b / s
                    b = 10 &* (b % s)
                    m = m &* 10
                    low = b < m
                    high = b &+ m > tens
                    if q == 0, !high { decimalExponent -= 1 } else { digits.append(Int(q)) }
                    if decimalExponent < -3 || decimalExponent >= 8 {
                        high = false
                        low = false
                    }
                    while !low, !high {
                        q = b / s
                        b = 10 &* (b % s)
                        m = m &* 10
                        if m > 0 {
                            low = b < m
                            high = b &+ m > tens
                        } else {
                            low = true
                            high = true
                        }
                        digits.append(Int(q))
                    }
                    lowDigitDifference = (b &<< 1) &- tens
                }
            } else {
                // Big numbers. Java's test for the top end is not strict here.
                var b = BigNatural(UInt64(fraction)).timesPowerOf5(b5).shiftedLeft(b2)
                let s = BigNatural(1).timesPowerOf5(s5).shiftedLeft(s2)
                var m = BigNatural(1).timesPowerOf5(m5).shiftedLeft(m2)
                let tens = s.times(10)
                var q = b.divideOnce(by: s)
                b = b.times(10)
                m = m.times(10)
                low = b < m
                high = !(b.plus(m) < tens)
                if q == 0, !high { decimalExponent -= 1 } else { digits.append(q) }
                if decimalExponent < -3 || decimalExponent >= 8 {
                    high = false
                    low = false
                }
                while !low, !high {
                    q = b.divideOnce(by: s)
                    b = b.times(10)
                    m = m.times(10)
                    low = b < m
                    high = !(b.plus(m) < tens)
                    digits.append(q)
                }
                if high, low {
                    let twice = b.shiftedLeft(1)
                    lowDigitDifference = twice < tens ? -1 : (twice == tens ? 0 : 1)
                } else {
                    lowDigitDifference = 0
                }
            }
            exponent = decimalExponent + 1
            if high {
                if low {
                    if lowDigitDifference == 0 {
                        // A tie: the even digit.
                        if digits[digits.count - 1] & 1 != 0 { roundUp() }
                    } else if lowDigitDifference > 0 {
                        roundUp()
                    }
                } else {
                    roundUp()
                }
            }
        }

        private static func insignificant(_ p2: Int) -> Int {
            p2 > 1 && p2 < insignificantDigitsForPow2.count ? insignificantDigitsForPow2[p2] : 0
        }

        private static func estimateDecimalExponent(_ fractionBits: Int64, _ binExp: Int) -> Int {
            let d2 = Double(bitPattern: 0x3FF0_0000_0000_0000 | (UInt64(bitPattern: fractionBits) & 0x000F_FFFF_FFFF_FFFF))
            let d = (d2 - 1.5) * 0.289529654 + 0.176091259 + Double(binExp) * 0.301029995663981
            return Int(d.rounded(.down))
        }

        private mutating func developLong(_ value: Int64, insignificant: Int) {
            var value = value
            var decimalExponent = 0
            if insignificant != 0 {
                let pow10 = Self.longPowersOf5[insignificant] << Int64(insignificant)
                let residue = value % pow10
                value /= pow10
                decimalExponent += insignificant
                if residue >= pow10 >> 1 { value += 1 }
            }
            var reversed: [Int] = []
            var c = value % 10
            value /= 10
            while c == 0 {
                decimalExponent += 1
                c = value % 10
                value /= 10
            }
            while value != 0 {
                reversed.append(Int(c))
                decimalExponent += 1
                c = value % 10
                value /= 10
            }
            reversed.append(Int(c))
            digits = reversed.reversed()
            exponent = decimalExponent + 1
        }

        private mutating func roundUp() {
            var i = digits.count - 1
            var q = digits[i]
            if q == 9 {
                while q == 9, i > 0 {
                    digits[i] = 0
                    i -= 1
                    q = digits[i]
                }
                if q == 9 {
                    exponent += 1
                    digits[0] = 1
                    return
                }
            }
            digits[i] = q + 1
        }

        /// `BinaryToASCIIBuffer.getChars`.
        func text(negative: Bool) -> String {
            var out = negative ? "-" : ""
            let n = digits.count
            func digitText(_ range: Range<Int>) -> String { range.map { String(digits[$0]) }.joined() }
            if exponent > 0, exponent < 8 {
                let whole = min(n, exponent)
                out += digitText(0..<whole)
                if whole < exponent {
                    out += String(repeating: "0", count: exponent - whole) + ".0"
                } else {
                    out += "."
                    out += whole < n ? digitText(whole..<n) : "0"
                }
            } else if exponent <= 0, exponent > -3 {
                out += "0." + String(repeating: "0", count: -exponent) + digitText(0..<n)
            } else {
                out += String(digits[0]) + "."
                out += n > 1 ? digitText(1..<n) : "0"
                out += "E"
                if exponent <= 0 {
                    out += "-" + String(-exponent + 1)
                } else {
                    out += String(exponent - 1)
                }
            }
            return out
        }
    }

    // MARK: - Reading

    /// Kotlin's `String.toFloatOrNull()`: Java's float literal syntax
    /// (`1.5`, `.5`, `1e3`, `1.5f`, `NaN`, `-Infinity`, `0x1.8p1`), with
    /// spaces and control characters allowed around it; null for anything else.
    static func parse(_ text: String) -> Float? {
        var units = Array(text.utf16)
        // Java trims every character up to and including the space.
        while let first = units.first, first <= 0x20 { units.removeFirst() }
        while let last = units.last, last <= 0x20 { units.removeLast() }
        var i = 0
        var sign = ""
        if i < units.count, units[i] == 0x2B || units[i] == 0x2D {
            if units[i] == 0x2D { sign = "-" }
            i += 1
        }
        let rest = Array(units[i...])
        if rest.elementsEqual("NaN".utf16) { return .nan }
        if rest.elementsEqual("Infinity".utf16) { return sign == "-" ? -.infinity : .infinity }
        guard !rest.isEmpty else { return nil }
        var body = rest
        // A type suffix is allowed after a number, never after NaN or Infinity.
        if let last = body.last, [0x66, 0x46, 0x64, 0x44].contains(last) { body.removeLast() }
        guard !body.isEmpty else { return nil }
        let isDigit: (UInt16) -> Bool = { $0 >= 0x30 && $0 <= 0x39 }
        let isHex: (UInt16) -> Bool = { isDigit($0) || ($0 >= 0x41 && $0 <= 0x46) || ($0 >= 0x61 && $0 <= 0x66) }
        var j = 0
        if body.count >= 2, body[0] == 0x30, body[1] == 0x78 || body[1] == 0x58 {
            // 0x hex digits, a point, hex digits, then a binary exponent, which is required.
            j = 2
            let wholeStart = j
            while j < body.count, isHex(body[j]) { j += 1 }
            let wholeCount = j - wholeStart
            var fractionCount = 0
            if j < body.count, body[j] == 0x2E {
                j += 1
                let start = j
                while j < body.count, isHex(body[j]) { j += 1 }
                fractionCount = j - start
            }
            guard wholeCount + fractionCount > 0, j < body.count, body[j] == 0x70 || body[j] == 0x50 else { return nil }
            j += 1
            if j < body.count, body[j] == 0x2B || body[j] == 0x2D { j += 1 }
            let start = j
            while j < body.count, isDigit(body[j]) { j += 1 }
            guard j > start, j == body.count else { return nil }
        } else {
            let wholeStart = j
            while j < body.count, isDigit(body[j]) { j += 1 }
            let wholeCount = j - wholeStart
            var fractionCount = 0
            if j < body.count, body[j] == 0x2E {
                j += 1
                let start = j
                while j < body.count, isDigit(body[j]) { j += 1 }
                fractionCount = j - start
            }
            guard wholeCount + fractionCount > 0 else { return nil }
            if j < body.count, body[j] == 0x65 || body[j] == 0x45 {
                j += 1
                if j < body.count, body[j] == 0x2B || body[j] == 0x2D { j += 1 }
                let start = j
                while j < body.count, isDigit(body[j]) { j += 1 }
                guard j > start else { return nil }
            }
            guard j == body.count else { return nil }
        }
        // Swift reads the same syntax, correctly rounded, as Java does, once
        // the hex marks are in the lower case it expects.
        let literal = sign + String(decoding: body.map { $0 == 0x58 ? 0x78 : ($0 == 0x50 ? 0x70 : $0) }, as: UTF16.self)
        return Float(literal)
    }
}

/// A whole number of any size, for the few float conversions whose integers
/// pass 64 bits. Only what `JavaFloatText` needs.
private struct BigNatural: Comparable {
    /// Base 2^32, least significant first, with no zero limbs on top.
    private var limbs: [UInt32]

    init(_ value: UInt64) {
        limbs = [UInt32(truncatingIfNeeded: value), UInt32(truncatingIfNeeded: value >> 32)]
        trim()
    }

    private mutating func trim() {
        while let last = limbs.last, last == 0 { limbs.removeLast() }
    }

    func times(_ factor: UInt32) -> BigNatural {
        var out = self
        var carry: UInt64 = 0
        for i in out.limbs.indices {
            let product = UInt64(out.limbs[i]) * UInt64(factor) + carry
            out.limbs[i] = UInt32(truncatingIfNeeded: product)
            carry = product >> 32
        }
        if carry != 0 { out.limbs.append(UInt32(carry)) }
        out.trim()
        return out
    }

    func timesPowerOf5(_ n: Int) -> BigNatural {
        var out = self
        for _ in 0..<n { out = out.times(5) }
        return out
    }

    func shiftedLeft(_ bits: Int) -> BigNatural {
        guard bits > 0, !limbs.isEmpty else { return self }
        var out = BigNatural(0)
        let whole = bits / 32
        let part = bits % 32
        out.limbs = [UInt32](repeating: 0, count: whole)
        var carry: UInt32 = 0
        for limb in limbs {
            if part == 0 {
                out.limbs.append(limb)
            } else {
                out.limbs.append((limb << UInt32(part)) | carry)
                carry = limb >> UInt32(32 - part)
            }
        }
        if carry != 0 { out.limbs.append(carry) }
        out.trim()
        return out
    }

    func plus(_ other: BigNatural) -> BigNatural {
        var out = BigNatural(0)
        var carry: UInt64 = 0
        for i in 0..<max(limbs.count, other.limbs.count) {
            let sum = UInt64(i < limbs.count ? limbs[i] : 0) + UInt64(i < other.limbs.count ? other.limbs[i] : 0) + carry
            out.limbs.append(UInt32(truncatingIfNeeded: sum))
            carry = sum >> 32
        }
        if carry != 0 { out.limbs.append(UInt32(carry)) }
        out.trim()
        return out
    }

    private mutating func subtract(_ other: BigNatural) {
        var borrow: Int64 = 0
        for i in limbs.indices {
            var difference = Int64(limbs[i]) - Int64(i < other.limbs.count ? other.limbs[i] : 0) - borrow
            if difference < 0 {
                difference += 1 << 32
                borrow = 1
            } else {
                borrow = 0
            }
            limbs[i] = UInt32(difference)
        }
        trim()
    }

    /// The quotient by `divisor`, a single digit here, leaving the remainder in place.
    mutating func divideOnce(by divisor: BigNatural) -> Int {
        var quotient = 0
        while !(self < divisor) {
            subtract(divisor)
            quotient += 1
        }
        return quotient
    }

    static func < (a: BigNatural, b: BigNatural) -> Bool {
        if a.limbs.count != b.limbs.count { return a.limbs.count < b.limbs.count }
        for i in stride(from: a.limbs.count - 1, through: 0, by: -1) where a.limbs[i] != b.limbs[i] {
            return a.limbs[i] < b.limbs[i]
        }
        return false
    }
}
