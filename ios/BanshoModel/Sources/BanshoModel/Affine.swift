/// A 2D affine transform from an element's own space to the page, stored the
/// way a canvas and SVG store one:
///
/// ```
/// x' = a x + c y + e
/// y' = b x + d y + f
/// ```
///
/// Elements keep their own transform so that moving or resizing a selection is
/// a six-number update instead of a rewrite of every point. The same as
/// Android's `Affine`, and equal as Kotlin's data class is: bit for bit, so a
/// -0 is not a 0 and a transform holding one is not the identity.
public struct Affine: Equatable, Hashable, Sendable {
    public var a: Float
    public var b: Float
    public var c: Float
    public var d: Float
    public var e: Float
    public var f: Float

    public init(a: Float = 1, b: Float = 0, c: Float = 0, d: Float = 1, e: Float = 0, f: Float = 0) {
        self.a = a
        self.b = b
        self.c = c
        self.d = d
        self.e = e
        self.f = f
    }

    public static let identity = Affine()

    /// The six numbers in the order the linked-folder format writes them.
    public var values: [Float] { [a, b, c, d, e, f] }

    /// Six finite numbers, `a` to `f`; nil for anything else.
    public init?(values: [Float]) {
        guard values.count == 6, values.allSatisfy(\.isFinite) else { return nil }
        self.init(a: values[0], b: values[1], c: values[2], d: values[3], e: values[4], f: values[5])
    }

    public var determinant: Float { a * d - b * c }

    public var isIdentity: Bool { self == .identity }

    /// The uniform scale that preserves the same area change as this transform.
    public var scaleFactor: Float { ksqrt(abs(determinant)) }

    public func mapX(_ x: Float, _ y: Float) -> Float { a * x + c * y + e }

    public func mapY(_ x: Float, _ y: Float) -> Float { b * x + d * y + f }

    /// The transform that applies this one first and `next` second.
    public func then(_ next: Affine) -> Affine {
        Affine(
            a: next.a * a + next.c * b,
            b: next.b * a + next.d * b,
            c: next.a * c + next.c * d,
            d: next.b * c + next.d * d,
            e: next.a * e + next.c * f + next.e,
            f: next.b * e + next.d * f + next.f
        )
    }

    /// The inverse transform, or nil when this one collapses the plane.
    public func inverse() -> Affine? {
        let det = determinant
        if abs(det) < Self.minDeterminant { return nil }
        return Affine(
            a: d / det,
            b: -b / det,
            c: -c / det,
            d: a / det,
            e: (c * f - d * e) / det,
            f: (b * e - a * f) / det
        )
    }

    private static let minDeterminant: Float = 1e-12

    public static func translation(_ dx: Float, _ dy: Float) -> Affine { Affine(e: dx, f: dy) }

    /// Scales by (`sx`, `sy`) while keeping the pivot point fixed.
    public static func scale(_ sx: Float, _ sy: Float, pivotX: Float = 0, pivotY: Float = 0) -> Affine {
        Affine(a: sx, d: sy, e: pivotX - sx * pivotX, f: pivotY - sy * pivotY)
    }

    /// Rotates by `radians` (clockwise on a y-down canvas) around the pivot.
    public static func rotation(_ radians: Float, pivotX: Float = 0, pivotY: Float = 0) -> Affine {
        let cosine = kcos(radians)
        let sine = ksin(radians)
        return Affine(
            a: cosine,
            b: sine,
            c: -sine,
            d: cosine,
            e: pivotX - cosine * pivotX + sine * pivotY,
            f: pivotY - sine * pivotX - cosine * pivotY
        )
    }

    public static func == (l: Affine, r: Affine) -> Bool {
        l.a.kSame(r.a) && l.b.kSame(r.b) && l.c.kSame(r.c) && l.d.kSame(r.d) && l.e.kSame(r.e) && l.f.kSame(r.f)
    }

    public func hash(into hasher: inout Hasher) {
        for value in values { hasher.combine(value.isNaN ? Float.nan.bitPattern : value.bitPattern) }
    }
}
