/// Freehand selection. The lasso is a closed polygon in page coordinates; an
/// element is selected when most of its ink lies inside. The same as Android's `Lasso`.
public struct Lasso: Equatable, Sendable {
    private let xs: [Float]
    private let ys: [Float]
    public let bounds: Bounds

    public init(xs: [Float], ys: [Float]) {
        precondition(xs.count == ys.count, "lasso x and y must be the same length")
        self.xs = xs
        self.ys = ys
        if xs.isEmpty {
            bounds = .empty
        } else {
            var left = xs[0]
            var right = xs[0]
            var top = ys[0]
            var bottom = ys[0]
            for i in 1..<xs.count {
                left = kmin(left, xs[i])
                right = kmax(right, xs[i])
                top = kmin(top, ys[i])
                bottom = kmax(bottom, ys[i])
            }
            bounds = Bounds(left, top, right, bottom)
        }
    }

    public var pointCount: Int { xs.count }

    /// True when the loop is big enough to mean something (not a stray tap).
    public var isUsable: Bool { xs.count >= 3 && kmax(bounds.width, bounds.height) >= Self.minExtent }

    /// Even-odd test: is the page point inside the closed loop?
    public func contains(_ x: Float, _ y: Float) -> Bool {
        if !bounds.contains(x, y) { return false }
        var inside = false
        var j = xs.count - 1
        for i in xs.indices {
            let yi = ys[i]
            let yj = ys[j]
            if (yi > y) != (yj > y) {
                let crossX = xs[j] + (y - yj) / (yi - yj) * (xs[i] - xs[j])
                if x < crossX { inside.toggle() }
            }
            j = i
        }
        return inside
    }

    /// The share of the stroke's length that lies inside the loop, 0 to 1.
    /// Length is used instead of a sample count so a slowly drawn section,
    /// which has many more samples, does not outvote the rest of the stroke.
    public func coverage(_ element: StrokeElement) -> Float {
        if !element.bounds.intersects(bounds) { return 0 }
        let points = element.points
        let n = points.size
        if n == 0 { return 0 }
        let transform = element.transform
        let x = points.x
        let y = points.y
        if n == 1 { return contains(transform.mapX(x[0], y[0]), transform.mapY(x[0], y[0])) ? 1 : 0 }
        var total: Float = 0
        var inside: Float = 0
        var px = transform.mapX(x[0], y[0])
        var py = transform.mapY(x[0], y[0])
        for i in 1..<n {
            let qx = transform.mapX(x[i], y[i])
            let qy = transform.mapY(x[i], y[i])
            let dx = qx - px
            let dy = qy - py
            let length = ksqrt(dx * dx + dy * dy)
            total += length
            if contains((px + qx) / 2, (py + qy) / 2) { inside += length }
            px = qx
            py = qy
        }
        if total <= 0 { return contains(px, py) ? 1 : 0 }
        return inside / total
    }

    public func selects(_ element: StrokeElement, threshold: Float = Lasso.defaultThreshold) -> Bool {
        coverage(element) >= threshold
    }

    /// An element is selected when at least this share of it is enclosed.
    public static let defaultThreshold: Float = 0.6
    private static let minExtent: Float = 4
}
