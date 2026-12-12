import Foundation

// The arithmetic Android's model does, written out so the Swift port gives the
// same bits. Kotlin on the JVM computes `sin(x: Float)` and its kin in double
// and rounds the answer to a float; Swift's own float functions do not, so the
// model never calls them. `min` and `max` follow `java.lang.Math`, which treats
// -0 as smaller than +0 and passes a NaN through.

// MARK: - Functions of a float, through double, as Kotlin/JVM computes them

@inline(__always) func ksin(_ x: Float) -> Float { Float(Foundation.sin(Double(x))) }

@inline(__always) func kcos(_ x: Float) -> Float { Float(Foundation.cos(Double(x))) }

@inline(__always) func ksqrt(_ x: Float) -> Float { Float(Double(x).squareRoot()) }

@inline(__always) func katan2(_ y: Float, _ x: Float) -> Float { Float(Foundation.atan2(Double(y), Double(x))) }

@inline(__always) func khypot(_ x: Float, _ y: Float) -> Float { Float(Foundation.hypot(Double(x), Double(y))) }

@inline(__always) func kfloor(_ x: Float) -> Float { Float(Foundation.floor(Double(x))) }

@inline(__always) func kceil(_ x: Float) -> Float { Float(Foundation.ceil(Double(x))) }

/// `Math.toRadians` as Java 9 and later compute it: one multiplication.
@inline(__always) func ktoRadians(_ degrees: Double) -> Double { degrees * 0.017453292519943295 }

// MARK: - java.lang.Math.min and max

@inline(__always) func kmin(_ a: Float, _ b: Float) -> Float {
    if a.isNaN { return a }
    if a == 0, b == 0, b.bitPattern == (-0.0 as Float).bitPattern { return b }
    return a <= b ? a : b
}

@inline(__always) func kmax(_ a: Float, _ b: Float) -> Float {
    if a.isNaN { return a }
    if a == 0, b == 0, a.bitPattern == (-0.0 as Float).bitPattern { return b }
    return a >= b ? a : b
}

@inline(__always) func kmin(_ a: Double, _ b: Double) -> Double {
    if a.isNaN { return a }
    if a == 0, b == 0, b.bitPattern == (-0.0 as Double).bitPattern { return b }
    return a <= b ? a : b
}

@inline(__always) func kmax(_ a: Double, _ b: Double) -> Double {
    if a.isNaN { return a }
    if a == 0, b == 0, a.bitPattern == (-0.0 as Double).bitPattern { return b }
    return a >= b ? a : b
}

// MARK: - Kotlin's coerce functions

extension Float {
    /// Kotlin's `coerceIn`: a NaN stays NaN.
    @inline(__always) func kCoerceIn(_ low: Float, _ high: Float) -> Float {
        if self < low { return low }
        if self > high { return high }
        return self
    }

    @inline(__always) func kCoerceAtLeast(_ low: Float) -> Float { self < low ? low : self }

    @inline(__always) func kCoerceAtMost(_ high: Float) -> Float { self > high ? high : self }

    /// Kotlin's `toInt()`: towards zero, NaN as 0, held at the ends of an `Int`.
    var kToInt: Int {
        if isNaN { return 0 }
        if self >= 2_147_483_648 { return Int(Int32.max) }
        if self <= -2_147_483_648 { return Int(Int32.min) }
        return Int(self.rounded(.towardZero))
    }

    /// Kotlin's `roundToInt()`, which is `Math.round`: `floor(x + 0.5)`, taken
    /// exactly, held at the ends of an `Int`. Kotlin refuses a NaN; this gives 0.
    var kRoundToInt: Int {
        if isNaN { return 0 }
        let down = rounded(.down)
        let rounded = self - down >= 0.5 ? down + 1 : down
        if rounded >= 2_147_483_648 { return Int(Int32.max) }
        if rounded <= -2_147_483_648 { return Int(Int32.min) }
        return Int(rounded)
    }

    /// True when Kotlin's data classes and `FloatArray.contentEquals` call two
    /// floats equal: the same bits, with every NaN the same NaN. So -0 is not
    /// +0 here, unlike `==`.
    @inline(__always) func kSame(_ other: Float) -> Bool {
        if isNaN { return other.isNaN }
        return bitPattern == other.bitPattern
    }
}

extension Double {
    /// Kotlin's `Double.toInt()`: towards zero, NaN as 0, held at the ends of an `Int`.
    var kToInt: Int {
        if isNaN { return 0 }
        if self >= 2_147_483_648 { return Int(Int32.max) }
        if self <= -2_147_483_648 { return Int(Int32.min) }
        return Int(self.rounded(.towardZero))
    }

    /// Kotlin's `Double.toLong()`.
    var kToLong: Int64 {
        if isNaN { return 0 }
        if self >= 9_223_372_036_854_775_808 { return .max }
        if self <= -9_223_372_036_854_775_808 { return .min }
        return Int64(self.rounded(.towardZero))
    }
}

extension Int {
    @inline(__always) func kCoerceIn(_ low: Int, _ high: Int) -> Int { self < low ? low : (self > high ? high : self) }
}

/// Kotlin's equality for two float arrays (`contentEquals`): bit for bit.
func kSameFloats(_ a: [Float], _ b: [Float]) -> Bool {
    a.count == b.count && zip(a, b).allSatisfy { $0.kSame($1) }
}

func kSameFloats(_ a: [Float]?, _ b: [Float]?) -> Bool {
    switch (a, b) {
    case (nil, nil): true
    case let (a?, b?): kSameFloats(a, b)
    default: false
    }
}
