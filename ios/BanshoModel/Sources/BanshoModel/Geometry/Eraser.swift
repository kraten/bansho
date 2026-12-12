/// Distance helpers shared by erasing and selection. All values are squared.
/// Android's internal `Distance`.
enum Distance {
    static func pointToSegmentSq(_ px: Float, _ py: Float, _ ax: Float, _ ay: Float, _ bx: Float, _ by: Float) -> Float {
        let abx = bx - ax
        let aby = by - ay
        let lengthSq = abx * abx + aby * aby
        if lengthSq <= 0 {
            let dx = px - ax
            let dy = py - ay
            return dx * dx + dy * dy
        }
        let t = (((px - ax) * abx + (py - ay) * aby) / lengthSq).kCoerceIn(0, 1)
        let dx = px - (ax + t * abx)
        let dy = py - (ay + t * aby)
        return dx * dx + dy * dy
    }

    static func segmentToSegmentSq(
        _ ax: Float, _ ay: Float, _ bx: Float, _ by: Float,
        _ cx: Float, _ cy: Float, _ dx: Float, _ dy: Float
    ) -> Float {
        if segmentsCross(ax, ay, bx, by, cx, cy, dx, dy) { return 0 }
        return kmin(
            kmin(pointToSegmentSq(ax, ay, cx, cy, dx, dy), pointToSegmentSq(bx, by, cx, cy, dx, dy)),
            kmin(pointToSegmentSq(cx, cy, ax, ay, bx, by), pointToSegmentSq(dx, dy, ax, ay, bx, by))
        )
    }

    /// True when the two segments share at least one point.
    static func segmentsCross(
        _ ax: Float, _ ay: Float, _ bx: Float, _ by: Float,
        _ cx: Float, _ cy: Float, _ dx: Float, _ dy: Float
    ) -> Bool {
        let d1 = cross(cx, cy, dx, dy, ax, ay)
        let d2 = cross(cx, cy, dx, dy, bx, by)
        let d3 = cross(ax, ay, bx, by, cx, cy)
        let d4 = cross(ax, ay, bx, by, dx, dy)
        if ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0)) { return true }
        if d1 == 0 && onSegment(cx, cy, dx, dy, ax, ay) { return true }
        if d2 == 0 && onSegment(cx, cy, dx, dy, bx, by) { return true }
        if d3 == 0 && onSegment(ax, ay, bx, by, cx, cy) { return true }
        if d4 == 0 && onSegment(ax, ay, bx, by, dx, dy) { return true }
        return false
    }

    /// Twice the signed area of triangle (o, a, p).
    private static func cross(_ ox: Float, _ oy: Float, _ ax: Float, _ ay: Float, _ px: Float, _ py: Float) -> Float {
        (ax - ox) * (py - oy) - (ay - oy) * (px - ox)
    }

    /// For a point already known to be collinear with the segment.
    private static func onSegment(_ ax: Float, _ ay: Float, _ bx: Float, _ by: Float, _ px: Float, _ py: Float) -> Bool {
        px >= kmin(ax, bx) && px <= kmax(ax, bx) && py >= kmin(ay, by) && py <= kmax(ay, by)
    }
}

/// Erasing, as geometry on stroke samples. The same as Android's `Eraser`.
///
/// The eraser is a disc dragged along a path. Between two input events it
/// sweeps a capsule: a segment with a radius. Both eraser modes are defined
/// against that capsule so they behave the same on every platform:
///
/// - ``touches(_:_:)`` answers "did the eraser touch this stroke at all" (stroke eraser).
/// - ``cut(_:_:)`` removes only the part of the stroke under the eraser and
///   returns what is left (precise eraser).
public enum Eraser {
    /// One swept step of the eraser, in page coordinates.
    public struct Sweep: Equatable, Hashable, Sendable {
        public var x0: Float
        public var y0: Float
        public var x1: Float
        public var y1: Float
        public var radius: Float

        public init(_ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float, _ radius: Float) {
            self.x0 = x0
            self.y0 = y0
            self.x1 = x1
            self.y1 = y1
            self.radius = radius
        }

        public var bounds: Bounds {
            Bounds(kmin(x0, x1), kmin(y0, y1), kmax(x0, x1), kmax(y0, y1)).inflate(radius)
        }

        /// The same sweep expressed in an element's own coordinate space.
        func toLocal(_ inverse: Affine) -> Sweep {
            Sweep(inverse.mapX(x0, y0), inverse.mapY(x0, y0), inverse.mapX(x1, y1), inverse.mapY(x1, y1), radius * inverse.scaleFactor)
        }
    }

    /// True when the sweep touches any part of the drawn stroke.
    public static func touches(_ element: StrokeElement, _ sweep: Sweep) -> Bool {
        guard element.bounds.intersects(sweep.bounds), let local = localSweep(element, sweep) else { return false }
        return touches(element.points, element.brush.size / 2, local)
    }

    /// Removes the part of the stroke under the sweep.
    ///
    /// - Returns: nil when the sweep does not reach the stroke (nothing
    ///   changes), otherwise the remaining pieces in drawing order. The list is
    ///   empty when the whole stroke was erased.
    public static func cut(_ element: StrokeElement, _ sweep: Sweep) -> [StrokePoints]? {
        guard element.bounds.intersects(sweep.bounds), let local = localSweep(element, sweep) else { return nil }
        return cut(element.points, element.brush.size / 2, local)
    }

    private static func localSweep(_ element: StrokeElement, _ sweep: Sweep) -> Sweep? {
        if element.transform.isIdentity { return sweep }
        guard let inverse = element.transform.inverse() else { return nil }
        return sweep.toLocal(inverse)
    }

    static func touches(_ points: StrokePoints, _ halfWidth: Float, _ sweep: Sweep) -> Bool {
        let n = points.size
        if n == 0 { return false }
        let reach = sweep.radius + halfWidth
        let reachSq = reach * reach
        let x = points.x
        let y = points.y
        if n == 1 {
            return Distance.pointToSegmentSq(x[0], y[0], sweep.x0, sweep.y0, sweep.x1, sweep.y1) <= reachSq
        }
        // The box the sweep could reach: a piece of the stroke wholly outside it is passed over
        // without measuring, so a long stroke costs only the few pieces near the eraser.
        let left = kmin(sweep.x0, sweep.x1) - reach
        let right = kmax(sweep.x0, sweep.x1) + reach
        let top = kmin(sweep.y0, sweep.y1) - reach
        let bottom = kmax(sweep.y0, sweep.y1) + reach
        for i in 0..<(n - 1) {
            if outside(x[i], y[i], x[i + 1], y[i + 1], left, top, right, bottom) { continue }
            let d = Distance.segmentToSegmentSq(x[i], y[i], x[i + 1], y[i + 1], sweep.x0, sweep.y0, sweep.x1, sweep.y1)
            if d <= reachSq { return true }
        }
        return false
    }

    static func cut(_ points: StrokePoints, _ halfWidth: Float, _ sweep: Sweep) -> [StrokePoints]? {
        let n = points.size
        if n == 0 { return nil }
        let reach = sweep.radius + halfWidth
        let reachSq = reach * reach
        let x = points.x
        let y = points.y
        if n == 1 {
            let d = Distance.pointToSegmentSq(x[0], y[0], sweep.x0, sweep.y0, sweep.x1, sweep.y1)
            return d <= reachSq ? [] : nil
        }

        // Erased spans in "stroke parameter" space, where the integer part is
        // the segment index and the fraction is the position along it. The
        // capsule is convex, so each straight segment is covered by at most one
        // span, and spans arrive already sorted.
        var erased: [(Float, Float)] = []
        let left = kmin(sweep.x0, sweep.x1) - reach
        let right = kmax(sweep.x0, sweep.x1) + reach
        let top = kmin(sweep.y0, sweep.y1) - reach
        let bottom = kmax(sweep.y0, sweep.y1) + reach
        for i in 0..<(n - 1) {
            // Far from the eraser, a piece needs no search at all.
            if outside(x[i], y[i], x[i + 1], y[i + 1], left, top, right, bottom) { continue }
            guard let span = coveredSpan(x[i], y[i], x[i + 1], y[i + 1], sweep, reachSq) else { continue }
            let from = Float(i) + span.0
            let to = Float(i) + span.1
            if let last = erased.last, from <= last.1 + joinTolerance {
                erased[erased.count - 1].1 = kmax(last.1, to)
            } else {
                erased.append((from, to))
            }
        }
        if erased.isEmpty { return nil }

        var pieces: [StrokePoints] = []
        var cursor: Float = 0
        let end = Float(n - 1)
        for span in erased {
            if span.0 - cursor > minPiece { addIfDrawable(&pieces, slice(points, cursor, span.0)) }
            cursor = span.1
        }
        if end - cursor > minPiece { addIfDrawable(&pieces, slice(points, cursor, end)) }
        return pieces
    }

    /// The part of segment AB, as a (from, to) pair in 0...1, that lies within
    /// `sqrt(reachSq)` of the sweep's centre line, or nil when none does.
    ///
    /// Squared distance to a segment is convex along a straight line, so the
    /// minimum is found by ternary search and the two crossings by bisection.
    private static func coveredSpan(_ ax: Float, _ ay: Float, _ bx: Float, _ by: Float, _ sweep: Sweep, _ reachSq: Float) -> (Float, Float)? {
        func distanceAt(_ t: Float) -> Float {
            Distance.pointToSegmentSq(ax + (bx - ax) * t, ay + (by - ay) * t, sweep.x0, sweep.y0, sweep.x1, sweep.y1)
        }
        var lo: Float = 0
        var hi: Float = 1
        for _ in 0..<searchSteps {
            let m1 = lo + (hi - lo) / 3
            let m2 = hi - (hi - lo) / 3
            if distanceAt(m1) <= distanceAt(m2) { hi = m2 } else { lo = m1 }
        }
        let nearest = (lo + hi) / 2
        // Endpoints are checked as well: ternary search can settle just inside
        // a flat stretch and miss an endpoint that is equally close.
        let atNearest = kmin(distanceAt(nearest), kmin(distanceAt(0), distanceAt(1)))
        if atNearest > reachSq { return nil }
        let inside: Float = distanceAt(nearest) <= reachSq ? nearest : (distanceAt(0) <= reachSq ? 0 : 1)
        let from: Float = distanceAt(0) <= reachSq ? 0 : crossing(0, inside, distanceAt, reachSq)
        let to: Float = distanceAt(1) <= reachSq ? 1 : crossing(1, inside, distanceAt, reachSq)
        return (from, to)
    }

    /// True when segment AB lies wholly to one side of the box: then it cannot come near the sweep.
    private static func outside(_ ax: Float, _ ay: Float, _ bx: Float, _ by: Float, _ left: Float, _ top: Float, _ right: Float, _ bottom: Float) -> Bool {
        (ax < left && bx < left) || (ax > right && bx > right) || (ay < top && by < top) || (ay > bottom && by > bottom)
    }

    /// Bisects between a point outside the capsule and a point inside it.
    private static func crossing(_ outside: Float, _ inside: Float, _ distanceAt: (Float) -> Float, _ reachSq: Float) -> Float {
        var out = outside
        var inn = inside
        for _ in 0..<searchSteps {
            let mid = (out + inn) / 2
            if distanceAt(mid) <= reachSq { inn = mid } else { out = mid }
        }
        return inn
    }

    /// The stretch of the stroke between two parameters, with interpolated ends.
    private static func slice(_ points: StrokePoints, _ from: Float, _ to: Float) -> StrokePoints {
        var builder = StrokePoints.Builder(
            hasPressure: points.pressure != nil,
            hasTilt: points.tilt != nil,
            hasOrientation: points.orientation != nil,
            tool: points.tool
        )
        let startTime = timeAt(points, from)
        addInterpolated(&builder, points, from, startTime)
        let firstWhole = kfloor(from).kToInt + 1
        let lastWhole = kceil(to).kToInt - 1
        if firstWhole <= lastWhole {
            for i in firstWhole...lastWhole {
                builder.add(
                    points.x[i],
                    points.y[i],
                    points.t[i] &- startTime,
                    pressure: points.pressure?[i] ?? 0,
                    tilt: points.tilt?[i] ?? 0,
                    orientation: points.orientation?[i] ?? 0
                )
            }
        }
        addInterpolated(&builder, points, to, startTime)
        return builder.build()
    }

    private static func timeAt(_ points: StrokePoints, _ u: Float) -> Int32 {
        let i = min(kfloor(u).kToInt, points.size - 2)
        let f = u - Float(i)
        let t0 = points.t[i]
        let t1 = points.t[i + 1]
        return Int32(truncatingIfNeeded: (Float(t0) + Float(t1 &- t0) * f).kToInt)
    }

    private static func addInterpolated(_ builder: inout StrokePoints.Builder, _ points: StrokePoints, _ u: Float, _ startTime: Int32) {
        let i = min(kfloor(u).kToInt, points.size - 2)
        let f = u - Float(i)
        let x = lerp(points.x[i], points.x[i + 1], f)
        let y = lerp(points.y[i], points.y[i + 1], f)
        let time = max(0, timeAt(points, u) &- startTime)
        builder.add(
            x,
            y,
            time,
            pressure: points.pressure.map { lerp($0[i], $0[i + 1], f) } ?? 0,
            tilt: points.tilt.map { lerp($0[i], $0[i + 1], f) } ?? 0,
            orientation: points.orientation.map { lerpAngle($0[i], $0[i + 1], f) } ?? 0
        )
    }

    private static func lerp(_ a: Float, _ b: Float, _ f: Float) -> Float { a + (b - a) * f }

    /// Interpolates along the shorter arc so 359 to 1 degrees does not sweep backwards.
    private static func lerpAngle(_ a: Float, _ b: Float, _ f: Float) -> Float {
        let turn = Float(2 * Double.pi)
        var delta = (b - a).truncatingRemainder(dividingBy: turn)
        if delta > turn / 2 { delta -= turn }
        if delta < -turn / 2 { delta += turn }
        var result = (a + delta * f).truncatingRemainder(dividingBy: turn)
        if result < 0 { result += turn }
        return result
    }

    /// Drops leftovers too short to be seen: they would only be stray specks.
    private static func addIfDrawable(_ pieces: inout [StrokePoints], _ piece: StrokePoints) {
        if piece.size >= 2 && piece.length > minLength { pieces.append(piece) }
    }

    private static let searchSteps = 24
    private static let joinTolerance: Float = 1e-4
    private static let minPiece: Float = 1e-3
    private static let minLength: Float = 0.05
}
