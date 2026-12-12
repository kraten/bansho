/// An axis-aligned rectangle in page units. The same as Android's `Bounds`,
/// and equal as Kotlin's data class is: bit for bit.
public struct Bounds: Equatable, Hashable, Sendable {
    public var left: Float
    public var top: Float
    public var right: Float
    public var bottom: Float

    public init(left: Float, top: Float, right: Float, bottom: Float) {
        self.left = left
        self.top = top
        self.right = right
        self.bottom = bottom
    }

    public init(_ left: Float, _ top: Float, _ right: Float, _ bottom: Float) {
        self.init(left: left, top: top, right: right, bottom: bottom)
    }

    public var width: Float { right - left }
    public var height: Float { bottom - top }
    public var centerX: Float { (left + right) / 2 }
    public var centerY: Float { (top + bottom) / 2 }

    /// True when the rectangle encloses no area and no point.
    public var isEmpty: Bool { left > right || top > bottom }

    public func contains(_ x: Float, _ y: Float) -> Bool {
        x >= left && x <= right && y >= top && y <= bottom
    }

    public func intersects(_ other: Bounds) -> Bool {
        !isEmpty && !other.isEmpty &&
            left <= other.right && other.left <= right &&
            top <= other.bottom && other.top <= bottom
    }

    public func union(_ other: Bounds) -> Bounds {
        if isEmpty { return other }
        if other.isEmpty { return self }
        return Bounds(
            kmin(left, other.left),
            kmin(top, other.top),
            kmax(right, other.right),
            kmax(bottom, other.bottom)
        )
    }

    /// Grows every edge outward by `amount` (a negative amount shrinks).
    public func inflate(_ amount: Float) -> Bounds {
        isEmpty ? self : Bounds(left - amount, top - amount, right + amount, bottom + amount)
    }

    /// The bounding box of this rectangle after `transform` is applied.
    public func transformed(_ transform: Affine) -> Bounds {
        if isEmpty || transform.isIdentity { return self }
        let x0 = transform.mapX(left, top)
        let y0 = transform.mapY(left, top)
        let x1 = transform.mapX(right, top)
        let y1 = transform.mapY(right, top)
        let x2 = transform.mapX(right, bottom)
        let y2 = transform.mapY(right, bottom)
        let x3 = transform.mapX(left, bottom)
        let y3 = transform.mapY(left, bottom)
        return Bounds(
            kmin(kmin(x0, x1), kmin(x2, x3)),
            kmin(kmin(y0, y1), kmin(y2, y3)),
            kmax(kmax(x0, x1), kmax(x2, x3)),
            kmax(kmax(y0, y1), kmax(y2, y3))
        )
    }

    /// The identity for `union`: contains nothing.
    public static let empty = Bounds(.infinity, .infinity, -.infinity, -.infinity)

    public static func == (l: Bounds, r: Bounds) -> Bool {
        l.left.kSame(r.left) && l.top.kSame(r.top) && l.right.kSame(r.right) && l.bottom.kSame(r.bottom)
    }

    public func hash(into hasher: inout Hasher) {
        for value in [left, top, right, bottom] { hasher.combine(value.isNaN ? Float.nan.bitPattern : value.bitPattern) }
    }
}
