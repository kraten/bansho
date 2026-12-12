/// A point of two floats: Kotlin's `Pair<Float, Float>` in the geometry code.
public struct FloatPoint: Equatable, Hashable, Sendable {
    public var x: Float
    public var y: Float

    public init(_ x: Float, _ y: Float) {
        self.x = x
        self.y = y
    }
}

/// A path of straight and cubic pieces, in an element's own space: what every
/// platform turns into its own path type to draw. The same as Android's `SketchPath`.
public struct SketchPath: Equatable, Hashable, Sendable {
    public static let move: UInt8 = 0
    public static let line: UInt8 = 1
    public static let cubic: UInt8 = 2
    public static let close: UInt8 = 3

    /// One of ``move``, ``line``, ``cubic`` or ``close`` per command.
    public private(set) var verbs: [UInt8] = []
    /// Two numbers for a move or a line, six for a cubic, none for a close.
    public private(set) var coords: [Float] = []

    public init() {}

    public var verbCount: Int { verbs.count }
    public var coordCount: Int { coords.count }
    public var isEmpty: Bool { verbs.isEmpty }

    public mutating func moveTo(_ x: Float, _ y: Float) {
        verbs.append(Self.move)
        coords += [x, y]
    }

    public mutating func lineTo(_ x: Float, _ y: Float) {
        verbs.append(Self.line)
        coords += [x, y]
    }

    public mutating func cubicTo(_ x1: Float, _ y1: Float, _ x2: Float, _ y2: Float, _ x: Float, _ y: Float) {
        verbs.append(Self.cubic)
        coords += [x1, y1, x2, y2, x, y]
    }

    public mutating func close() {
        verbs.append(Self.close)
    }

    /// Walks the commands in order.
    public func forEach(
        move: (Float, Float) -> Void,
        line: (Float, Float) -> Void,
        cubic: (Float, Float, Float, Float, Float, Float) -> Void,
        close: () -> Void
    ) {
        var c = 0
        for verb in verbs {
            switch verb {
            case Self.move:
                move(coords[c], coords[c + 1])
                c += 2
            case Self.line:
                line(coords[c], coords[c + 1])
                c += 2
            case Self.cubic:
                cubic(coords[c], coords[c + 1], coords[c + 2], coords[c + 3], coords[c + 4], coords[c + 5])
                c += 6
            default:
                close()
            }
        }
    }
}

/// How a ``VectorElement`` is drawn: what to fill, what to stroke, and with what.
/// The same as Android's `Sketch`.
///
/// - `fill`: filled with the fill colour (a solid background).
/// - `hatches`: stroked with the fill colour, `hatchWidth` wide (a hachure background).
/// - `outline`: stroked with the stroke colour, the outline's width, dashed or dotted as styled.
/// - `heads`: stroked with the stroke colour, the outline's width, never dashed.
/// - `solidHeads`: filled with the stroke colour.
public struct Sketch: Equatable, Sendable {
    public var fill: SketchPath?
    public var hatches: SketchPath?
    public var hatchWidth: Float
    public var outline: SketchPath
    public var heads: SketchPath?
    public var solidHeads: SketchPath?

    public init(fill: SketchPath?, hatches: SketchPath?, hatchWidth: Float, outline: SketchPath, heads: SketchPath?, solidHeads: SketchPath?) {
        self.fill = fill
        self.hatches = hatches
        self.hatchWidth = hatchWidth
        self.outline = outline
        self.heads = heads
        self.solidHeads = solidHeads
    }
}

/// Draws ``VectorElement``s by hand, the way the rough.js library behind
/// Excalidraw does it: each stroke is a gently bowed curve with its ends a
/// little off, drawn twice, so the shape looks sketched rather than ruled.
/// The wobble comes from the element's seed, so a shape looks the same every
/// time and on every device. With a roughness of 0 the geometry is exact.
/// The same as Android's `Sketcher`, number for number.
public enum Sketcher {
    private static let maxOffset: Float = 2
    private static let bowing: Float = 1
    private static let curveFitting: Float = 0.95
    private static let curveSteps: Float = 9
    private static let hachureAngle: Float = 49
    private static let headAngle = 25.0
    private static let maxHatches = 400

    public static func sketch(_ element: VectorElement) -> Sketch {
        let pen = Pen(seed: element.seed, roughness: adjustedRoughness(element), single: element.style.strokeStyle != .solid)
        return element.kind.isBox ? box(element, pen) : line(element, pen)
    }

    /// Small shapes wobble less, or a hand-drawn box the size of a letter is a scribble.
    private static func adjustedRoughness(_ element: VectorElement) -> Float {
        let roughness = Float(element.style.roughness)
        let extent = element.localBounds()
        let maxSize = kmax(extent.width, extent.height)
        let minSize = kmin(extent.width, extent.height)
        if (minSize >= 20 && maxSize >= 50) || minSize >= 15 || (element.kind == .line && maxSize >= 50) {
            return roughness
        }
        return kmin(roughness / (maxSize < 10 ? 3 : 2), 2.5)
    }

    // MARK: - Shapes

    private static func box(_ element: VectorElement, _ pen: Pen) -> Sketch {
        let w = element.width
        let h = element.height
        let style = element.style
        var outline = SketchPath()
        let area: [FloatPoint]
        if element.kind == .ellipse {
            pen.ellipse(&outline, w / 2, h / 2, w, h)
            area = ellipsePoints(w / 2, h / 2, w / 2, h / 2, 72)
        } else {
            let corners = corners(element.kind, w, h)
            let radius = style.roundEdges ? cornerRadius(element) : 0
            pen.polygon(&outline, corners, radius)
            area = roundedOutline(corners, radius)
        }
        var fill: SketchPath?
        var hatches: SketchPath?
        if style.hasFill {
            switch style.fillStyle {
            case .solid:
                var path = SketchPath()
                for (i, point) in area.enumerated() {
                    if i == 0 { path.moveTo(point.x, point.y) } else { path.lineTo(point.x, point.y) }
                }
                path.close()
                fill = path
            case .hachure, .crossHatch:
                let gap = kmax(style.strokeWidth * 4, 3)
                let hatchPen = pen.forFill()
                var path = SketchPath()
                hatch(hatchPen, &path, area, hachureAngle, gap)
                if style.fillStyle == .crossHatch { hatch(hatchPen, &path, area, hachureAngle + 90, gap) }
                hatches = path
            }
        }
        return Sketch(fill: fill, hatches: hatches, hatchWidth: kmax(style.strokeWidth / 2, 0.5), outline: outline, heads: nil, solidHeads: nil)
    }

    private static func corners(_ kind: VectorKind, _ w: Float, _ h: Float) -> [FloatPoint] {
        switch kind {
        case .rectangle: [FloatPoint(0, 0), FloatPoint(w, 0), FloatPoint(w, h), FloatPoint(0, h)]
        case .diamond: [FloatPoint(w / 2, 0), FloatPoint(w, h / 2), FloatPoint(w / 2, h), FloatPoint(0, h / 2)]
        default: [FloatPoint(w / 2, 0), FloatPoint(w, h), FloatPoint(0, h)]
        }
    }

    /// How round a shape's corners are: a quarter of its short side, up to 32 points.
    private static func cornerRadius(_ element: VectorElement) -> Float {
        let side: Float = switch element.kind {
        case .diamond, .triangle: kmin(element.width, element.height) / 2
        default: kmin(element.width, element.height)
        }
        return side <= 128 ? side * 0.25 : 32
    }

    // MARK: - Lines

    private static func line(_ element: VectorElement, _ pen: Pen) -> Sketch {
        let route = route(element)
        var outline = SketchPath()
        guard let first = route.first, let last = route.last else {
            return Sketch(fill: nil, hatches: nil, hatchWidth: 0, outline: outline, heads: nil, solidHeads: nil)
        }
        if element.lineType == .curved && route.count > 2 { pen.curve(&outline, route) } else { pen.polyline(&outline, route) }

        var heads = SketchPath()
        var solid = SketchPath()
        let headPen = pen.forHeads()
        let length = VectorElement.headLength(element.style.strokeWidth)
        let ends = endDirections(element, route)
        head(headPen, &heads, &solid, element.endHead, last, ends.end, length, element.style.strokeWidth)
        head(headPen, &heads, &solid, element.startHead, first, ends.start, length, element.style.strokeWidth)
        return Sketch(fill: nil, hatches: nil, hatchWidth: 0, outline: outline, heads: heads.isEmpty ? nil : heads, solidHeads: solid.isEmpty ? nil : solid)
    }

    /// The points the line actually runs through: its own points, or for an
    /// elbow line the corners of the right-angled path from its first point to
    /// its last, turning where its middle point says.
    public static func route(_ element: VectorElement) -> [FloatPoint] {
        let p = element.points
        let count = element.pointCount
        let all = (0..<count).map { FloatPoint(p[2 * $0], p[2 * $0 + 1]) }
        if element.lineType != .elbow || count < 2 { return all }
        let start = all[0]
        let end = all[count - 1]
        let across = abs(end.x - start.x) >= abs(end.y - start.y)
        if across {
            let bend = count > 2 ? all[1].x : (start.x + end.x) / 2
            return [start, FloatPoint(bend, start.y), FloatPoint(bend, end.y), end]
        }
        let bend = count > 2 ? all[1].y : (start.y + end.y) / 2
        return [start, FloatPoint(start.x, bend), FloatPoint(end.x, bend), end]
    }

    /// Which way the line arrives at its start and at its end, as unit vectors pointing out of the line.
    private static func endDirections(_ element: VectorElement, _ route: [FloatPoint]) -> (start: FloatPoint, end: FloatPoint) {
        let path = element.lineType == .curved && route.count > 2 ? flatten(cleanCurve(route)) : route
        func away(_ from: FloatPoint, _ others: [FloatPoint]) -> FloatPoint {
            // The first point a little way along, so a tiny last piece does not set the direction.
            let reach: Float = 6
            guard var target = others.last else { return FloatPoint(1, 0) }
            for point in others where khypot(point.x - from.x, point.y - from.y) >= reach {
                target = point
                break
            }
            let dx = from.x - target.x
            let dy = from.y - target.y
            let length = khypot(dx, dy)
            return length < 1e-3 ? FloatPoint(1, 0) : FloatPoint(dx / length, dy / length)
        }
        let start = away(path[0], Array(path.dropFirst()))
        let end = away(path[path.count - 1], Array(path.dropLast().reversed()))
        return (start, end)
    }

    private static func head(
        _ pen: Pen,
        _ strokes: inout SketchPath,
        _ solid: inout SketchPath,
        _ head: LineHead,
        _ tip: FloatPoint,
        _ direction: FloatPoint,
        _ length: Float,
        _ width: Float
    ) {
        if head == .none { return }
        let tx = tip.x
        let ty = tip.y
        let dx = direction.x
        let dy = direction.y
        let spread = Float(ktoRadians(headAngle))
        func barb(_ sign: Float) -> FloatPoint {
            let a = sign * spread
            // Back along the line from the tip, turned to either side.
            let bx = -(dx * kcos(a) - dy * ksin(a))
            let by = -(dx * ksin(a) + dy * kcos(a))
            return FloatPoint(tx + bx * length, ty + by * length)
        }
        switch head {
        case .arrow:
            let l = barb(1)
            let r = barb(-1)
            pen.segment(&strokes, l.x, l.y, tx, ty)
            pen.segment(&strokes, r.x, r.y, tx, ty)
        case .triangle:
            let l = barb(1)
            let r = barb(-1)
            solid.moveTo(tx, ty)
            solid.lineTo(l.x, l.y)
            solid.lineTo(r.x, r.y)
            solid.close()
            pen.segment(&strokes, tx, ty, l.x, l.y)
            pen.segment(&strokes, l.x, l.y, r.x, r.y)
            pen.segment(&strokes, r.x, r.y, tx, ty)
        case .dot:
            let r = kmax(length * 0.32, width * 1.5)
            for (i, point) in ellipsePoints(tx, ty, r, r, 24).enumerated() {
                if i == 0 { solid.moveTo(point.x, point.y) } else { solid.lineTo(point.x, point.y) }
            }
            solid.close()
        case .bar:
            let half = length * 0.5
            pen.segment(&strokes, tx - dy * half, ty + dx * half, tx + dy * half, ty - dx * half)
        case .none:
            break
        }
    }

    // MARK: - Fills

    /// Parallel strokes across `area`, `gap` apart, at `degrees` to the horizontal.
    private static func hatch(_ pen: Pen, _ into: inout SketchPath, _ area: [FloatPoint], _ degrees: Float, _ gap: Float) {
        if area.count < 3 { return }
        let angle = Float(ktoRadians(Double(degrees)))
        let c = kcos(angle)
        let s = ksin(angle)
        // Turn the area so the strokes run level, cut it with level lines, and turn the cuts back.
        let turned = area.map { FloatPoint($0.x * c + $0.y * s, -$0.x * s + $0.y * c) }
        let top = turned.dropFirst().reduce(turned[0].y) { kmin($0, $1.y) }
        let bottom = turned.dropFirst().reduce(turned[0].y) { kmax($0, $1.y) }
        var y = top + gap / 2
        var lines = 0
        while y < bottom && lines < maxHatches {
            var crossings: [Float] = []
            for i in turned.indices {
                let a = turned[i]
                let b = turned[(i + 1) % turned.count]
                if (a.y <= y && b.y > y) || (b.y <= y && a.y > y) {
                    crossings.append(a.x + (y - a.y) / (b.y - a.y) * (b.x - a.x))
                }
            }
            crossings.sort(by: kFloatLess)
            var k = 0
            while k + 1 < crossings.count {
                let ax = crossings[k]
                let bx = crossings[k + 1]
                pen.segment(&into, ax * c - y * s, ax * s + y * c, bx * c - y * s, bx * s + y * c)
                k += 2
            }
            y += gap
            lines += 1
        }
    }

    // MARK: - Geometry, exact

    /// Points round an ellipse, evenly in angle, starting at the top.
    private static func ellipsePoints(_ cx: Float, _ cy: Float, _ rx: Float, _ ry: Float, _ steps: Int) -> [FloatPoint] {
        (0..<steps).map { i in
            let a = Float(2 * Double.pi * Double(i) / Double(steps) - Double.pi / 2)
            return FloatPoint(cx + rx * kcos(a), cy + ry * ksin(a))
        }
    }

    /// The outline of a polygon with its corners rounded by `radius`, as points close together.
    private static func roundedOutline(_ corners: [FloatPoint], _ radius: Float) -> [FloatPoint] {
        if radius <= 0 { return corners }
        var out: [FloatPoint] = []
        for i in corners.indices {
            let (a, v, b) = cornerCut(corners, i, radius)
            for step in 0...6 {
                let t = Float(step) / 6
                let u = 1 - t
                out.append(FloatPoint(
                    u * u * a.x + 2 * u * t * v.x + t * t * b.x,
                    u * u * a.y + 2 * u * t * v.y + t * t * b.y
                ))
            }
        }
        return out
    }

    /// At corner `i`: where the rounding starts, the corner itself, and where it ends.
    private static func cornerCut(_ corners: [FloatPoint], _ i: Int, _ radius: Float) -> (FloatPoint, FloatPoint, FloatPoint) {
        let v = corners[i]
        let prev = corners[(i - 1 + corners.count) % corners.count]
        let next = corners[(i + 1) % corners.count]
        let toPrev = khypot(prev.x - v.x, prev.y - v.y).kCoerceAtLeast(1e-3)
        let toNext = khypot(next.x - v.x, next.y - v.y).kCoerceAtLeast(1e-3)
        let r = kmin(radius, kmin(toPrev, toNext) / 2)
        let a = FloatPoint(v.x + (prev.x - v.x) * r / toPrev, v.y + (prev.y - v.y) * r / toPrev)
        let b = FloatPoint(v.x + (next.x - v.x) * r / toNext, v.y + (next.y - v.y) * r / toNext)
        return (a, v, b)
    }

    /// A smooth curve through `points`, as Catmull-Rom pieces turned into cubics.
    private static func cleanCurve(_ points: [FloatPoint]) -> SketchPath {
        var path = SketchPath()
        catmull(&path, [points[0]] + points + [points[points.count - 1]])
        return path
    }

    /// rough.js's curve: `points` carries a lead-in point before the first and one after the last.
    fileprivate static func catmull(_ path: inout SketchPath, _ points: [FloatPoint]) {
        let n = points.count
        if n < 3 { return }
        path.moveTo(points[1].x, points[1].y)
        if n == 3 {
            path.cubicTo(points[1].x, points[1].y, points[2].x, points[2].y, points[2].x, points[2].y)
            return
        }
        for i in 1..<(n - 2) {
            let p0 = points[i - 1]
            let p1 = points[i]
            let p2 = points[i + 1]
            let p3 = points[i + 2]
            path.cubicTo(p1.x + (p2.x - p0.x) / 6, p1.y + (p2.y - p0.y) / 6, p2.x - (p3.x - p1.x) / 6, p2.y - (p3.y - p1.y) / 6, p2.x, p2.y)
        }
    }

    /// The path as a run of points close enough together to measure and hit.
    public static func flatten(_ path: SketchPath) -> [FloatPoint] {
        var out: [FloatPoint] = []
        var x: Float = 0
        var y: Float = 0
        path.forEach(
            move: { px, py in
                x = px
                y = py
                out.append(FloatPoint(px, py))
            },
            line: { px, py in
                x = px
                y = py
                out.append(FloatPoint(px, py))
            },
            cubic: { x1, y1, x2, y2, px, py in
                let steps = 12
                for i in 1...steps {
                    let t = Float(i) / Float(steps)
                    let u = 1 - t
                    out.append(FloatPoint(
                        u * u * u * x + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * px,
                        u * u * u * y + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * py
                    ))
                }
                x = px
                y = py
            },
            close: {}
        )
        return out
    }

    /// The exact outline of an element, as runs of points in its own space, for
    /// finding it under a finger or an eraser. A closed shape's run ends where it began.
    public static func hitOutline(_ element: VectorElement) -> [[FloatPoint]] {
        if element.kind == .line {
            let route = route(element)
            return [element.lineType == .curved && route.count > 2 ? flatten(cleanCurve(route)) : route]
        }
        let w = element.width
        let h = element.height
        let area = element.kind == .ellipse ? ellipsePoints(w / 2, h / 2, w / 2, h / 2, 48) : corners(element.kind, w, h)
        return [area + [area[0]]]
    }

    /// How far (`x`, `y`) in the element's own space is from its outline.
    public static func distanceTo(_ element: VectorElement, _ x: Float, _ y: Float) -> Float {
        var best = Float.greatestFiniteMagnitude
        for run in hitOutline(element) {
            if run.count > 1 {
                for i in 1..<run.count { best = kmin(best, segmentDistance(x, y, run[i - 1], run[i])) }
            }
            if run.count == 1 { best = kmin(best, khypot(x - run[0].x, y - run[0].y)) }
        }
        return best
    }

    /// True when (`x`, `y`) is inside a shape with a background, which can be picked up by its middle.
    public static func insideFilled(_ element: VectorElement, _ x: Float, _ y: Float) -> Bool {
        guard element.kind.isBox, element.style.hasFill, let area = hitOutline(element).first else { return false }
        var inside = false
        var j = area.count - 1
        for i in area.indices {
            let a = area[i]
            let b = area[j]
            if (a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x { inside.toggle() }
            j = i
        }
        return inside
    }

    /// True when the eraser, sweeping from (`x0`, `y0`) to (`x1`, `y1`) on the
    /// page with `radius`, touches the element: its outline, or the inside of a
    /// shape with a background. A shape is never cut; it goes whole.
    public static func touches(_ element: VectorElement, _ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float, _ radius: Float) -> Bool {
        touches(element, x0, y0, x1, y1, radius, inside: true)
    }

    /// True when the sweep crosses the shape's lines, not merely its filled
    /// inside: what the precise eraser cuts.
    public static func touchesLines(_ element: VectorElement, _ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float, _ radius: Float) -> Bool {
        touches(element, x0, y0, x1, y1, radius, inside: false)
    }

    private static func touches(_ element: VectorElement, _ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float, _ radius: Float, inside: Bool) -> Bool {
        guard let inverse = element.transform.inverse() else { return false }
        let reach = radius + element.style.strokeWidth / 2
        let steps = min(max(1, kceil(khypot(x1 - x0, y1 - y0) / kmax(radius * 0.5, 0.5)).kToInt), 200)
        for i in 0...steps {
            let t = Float(i) / Float(steps)
            let px = x0 + (x1 - x0) * t
            let py = y0 + (y1 - y0) * t
            let lx = inverse.mapX(px, py)
            let ly = inverse.mapY(px, py)
            if distanceTo(element, lx, ly) <= reach || (inside && insideFilled(element, lx, ly)) { return true }
        }
        return false
    }

    /// True when (`x`, `y`) on the page lies on the element's outline, within `slop`, or inside its background.
    public static func hit(_ element: VectorElement, _ x: Float, _ y: Float, _ slop: Float) -> Bool {
        touches(element, x, y, x, y, slop)
    }

    private static func segmentDistance(_ x: Float, _ y: Float, _ a: FloatPoint, _ b: FloatPoint) -> Float {
        let dx = b.x - a.x
        let dy = b.y - a.y
        let lengthSq = dx * dx + dy * dy
        let t: Float = lengthSq < 1e-6 ? 0 : (((x - a.x) * dx + (y - a.y) * dy) / lengthSq).kCoerceIn(0, 1)
        return khypot(x - (a.x + t * dx), y - (a.y + t * dy))
    }

    /// The first `count` numbers the hand draws for `seed`, for checking against Android's.
    static func randomNumbers(seed: Int32, count: Int) -> [Float] {
        let pen = Pen(seed: seed, roughness: 1, single: false)
        return (0..<count).map { _ in pen.random() }
    }

    // MARK: - The hand

    /// Draws strokes with a steady or a shaky hand. With `roughness` 0 every
    /// stroke is exact; above it each is bowed and set a little off, twice over
    /// unless `single` (a dashed or dotted outline is drawn once, as two dashed
    /// passes would blur into a solid line).
    private final class Pen {
        private let seed: Int32
        let roughness: Float
        private let single: Bool
        private var state: Int32

        init(seed: Int32, roughness: Float, single: Bool) {
            self.seed = seed
            self.roughness = roughness
            self.single = single
            state = seed == 0 ? 1 : seed
        }

        /// rough.js's random numbers: a Lehmer generator, so the wobble is the same on every platform.
        func random() -> Float {
            state = state &* 48271
            return Float(Int32.max & state) / 2_147_483_648
        }

        func forFill() -> Pen { Pen(seed: seed &* 31 &+ 7, roughness: roughness, single: true) }

        func forHeads() -> Pen { Pen(seed: seed &* 17 &+ 3, roughness: roughness, single: false) }

        private func offset(_ min: Float, _ max: Float, _ gain: Float = 1) -> Float {
            roughness * gain * (random() * (max - min) + min)
        }

        private func offsetOpt(_ x: Float, _ gain: Float = 1) -> Float { offset(-x, x, gain) }

        /// A straight stroke from one point to another, sketched.
        func segment(_ path: inout SketchPath, _ x1: Float, _ y1: Float, _ x2: Float, _ y2: Float) {
            if roughness == 0 {
                path.moveTo(x1, y1)
                path.lineTo(x2, y2)
                return
            }
            bowed(&path, x1, y1, x2, y2, overlay: false)
            if !single { bowed(&path, x1, y1, x2, y2, overlay: true) }
        }

        private static func gain(_ length: Float) -> Float {
            length < 200 ? 1 : (length > 500 ? 0.4 : -0.0016668 * length + 1.233334)
        }

        /// rough.js's line: a cubic from end to end with its middle pulled aside and its ends moved a little.
        private func bowed(_ path: inout SketchPath, _ x1: Float, _ y1: Float, _ x2: Float, _ y2: Float, overlay: Bool) {
            let lengthSq = (x1 - x2) * (x1 - x2) + (y1 - y2) * (y1 - y2)
            let length = ksqrt(lengthSq)
            let gain = Self.gain(length)
            var off = Sketcher.maxOffset
            if off * off * 100 > lengthSq { off = length / 10 }
            let reach = overlay ? off / 2 : off
            let diverge = 0.2 + random() * 0.2
            let midX = offsetOpt(Sketcher.bowing * Sketcher.maxOffset * (y2 - y1) / 200, gain)
            let midY = offsetOpt(Sketcher.bowing * Sketcher.maxOffset * (x1 - x2) / 200, gain)
            let startX = x1 + offsetOpt(reach, gain)
            let startY = y1 + offsetOpt(reach, gain)
            path.moveTo(startX, startY)
            let c1x = midX + x1 + (x2 - x1) * diverge + offsetOpt(reach, gain)
            let c1y = midY + y1 + (y2 - y1) * diverge + offsetOpt(reach, gain)
            let c2x = midX + x1 + 2 * (x2 - x1) * diverge + offsetOpt(reach, gain)
            let c2y = midY + y1 + 2 * (y2 - y1) * diverge + offsetOpt(reach, gain)
            let endX = x2 + offsetOpt(reach, gain)
            let endY = y2 + offsetOpt(reach, gain)
            path.cubicTo(c1x, c1y, c2x, c2y, endX, endY)
        }

        /// Straight strokes from point to point.
        func polyline(_ path: inout SketchPath, _ points: [FloatPoint]) {
            if roughness == 0 {
                for (i, point) in points.enumerated() {
                    if i == 0 { path.moveTo(point.x, point.y) } else { path.lineTo(point.x, point.y) }
                }
                return
            }
            guard points.count > 1 else { return }
            for i in 1..<points.count {
                segment(&path, points[i - 1].x, points[i - 1].y, points[i].x, points[i].y)
            }
        }

        /// A closed polygon, its corners rounded by `radius` when above 0.
        func polygon(_ path: inout SketchPath, _ corners: [FloatPoint], _ radius: Float) {
            if radius <= 0 {
                if roughness == 0 {
                    for (i, point) in corners.enumerated() {
                        if i == 0 { path.moveTo(point.x, point.y) } else { path.lineTo(point.x, point.y) }
                    }
                    path.close()
                } else {
                    for i in corners.indices {
                        let a = corners[i]
                        let b = corners[(i + 1) % corners.count]
                        segment(&path, a.x, a.y, b.x, b.y)
                    }
                }
                return
            }
            let cuts = corners.indices.map { Sketcher.cornerCut(corners, $0, radius) }
            if roughness == 0 {
                for i in cuts.indices {
                    let leave = cuts[i].2
                    let (arrive, corner, out) = cuts[(i + 1) % cuts.count]
                    if i == 0 { path.moveTo(leave.x, leave.y) }
                    path.lineTo(arrive.x, arrive.y)
                    path.cubicTo(
                        arrive.x + 2 / 3 * (corner.x - arrive.x),
                        arrive.y + 2 / 3 * (corner.y - arrive.y),
                        out.x + 2 / 3 * (corner.x - out.x),
                        out.y + 2 / 3 * (corner.y - out.y),
                        out.x,
                        out.y
                    )
                }
                path.close()
                return
            }
            // By hand: each pass goes round in one unbroken stroke, edge, corner, edge, and
            // ends a little past or short of where it began, as a pen does.
            let passes = single ? 1 : 2
            for pass in 0..<passes {
                let jitter = pass == 0 ? Sketcher.maxOffset * 0.5 : Sketcher.maxOffset * 0.25
                let first = cuts[0].2
                var x = first.x + offsetOpt(jitter)
                var y = first.y + offsetOpt(jitter)
                path.moveTo(x, y)
                for i in cuts.indices {
                    let (arrive, corner, out) = cuts[(i + 1) % cuts.count]
                    let ax = arrive.x + offsetOpt(jitter)
                    let ay = arrive.y + offsetOpt(jitter)
                    bowedTo(&path, x, y, ax, ay, overlay: pass == 1)
                    let ox = out.x + offsetOpt(jitter)
                    let oy = out.y + offsetOpt(jitter)
                    path.cubicTo(
                        ax + 2 / 3 * (corner.x - ax),
                        ay + 2 / 3 * (corner.y - ay),
                        ox + 2 / 3 * (corner.x - ox),
                        oy + 2 / 3 * (corner.y - oy),
                        ox,
                        oy
                    )
                    x = ox
                    y = oy
                }
            }
        }

        /// A bowed edge from where the pen is to (`x2`, `y2`), its ends left where they are.
        private func bowedTo(_ path: inout SketchPath, _ x1: Float, _ y1: Float, _ x2: Float, _ y2: Float, overlay: Bool) {
            let length = khypot(x2 - x1, y2 - y1)
            let gain = Self.gain(length)
            var off = Sketcher.maxOffset
            if off * off * 100 > length * length { off = length / 10 }
            let reach = overlay ? off / 2 : off
            let diverge = 0.2 + random() * 0.2
            let midX = offsetOpt(Sketcher.bowing * Sketcher.maxOffset * (y2 - y1) / 200, gain)
            let midY = offsetOpt(Sketcher.bowing * Sketcher.maxOffset * (x1 - x2) / 200, gain)
            let c1x = midX + x1 + (x2 - x1) * diverge + offsetOpt(reach, gain)
            let c1y = midY + y1 + (y2 - y1) * diverge + offsetOpt(reach, gain)
            let c2x = midX + x1 + 2 * (x2 - x1) * diverge + offsetOpt(reach, gain)
            let c2y = midY + y1 + 2 * (y2 - y1) * diverge + offsetOpt(reach, gain)
            path.cubicTo(c1x, c1y, c2x, c2y, x2, y2)
        }

        /// rough.js's ellipse: points round it, each a little off, joined in a curve, twice.
        func ellipse(_ path: inout SketchPath, _ cx: Float, _ cy: Float, _ width: Float, _ height: Float) {
            if roughness == 0 {
                // Four cubic quarters: exact to a fraction of a point.
                let rx = width / 2
                let ry = height / 2
                let k: Float = 0.5522848
                path.moveTo(cx + rx, cy)
                path.cubicTo(cx + rx, cy + ry * k, cx + rx * k, cy + ry, cx, cy + ry)
                path.cubicTo(cx - rx * k, cy + ry, cx - rx, cy + ry * k, cx - rx, cy)
                path.cubicTo(cx - rx, cy - ry * k, cx - rx * k, cy - ry, cx, cy - ry)
                path.cubicTo(cx + rx * k, cy - ry, cx + rx, cy - ry * k, cx + rx, cy)
                path.close()
                return
            }
            let halfWidth = Double(width) / 2
            let halfHeight = Double(height) / 2
            let psq = Float((Double.pi * 2 * ((halfWidth * halfWidth + halfHeight * halfHeight) / 2).squareRoot()).squareRoot())
            let steps = min(kceil(kmax(Sketcher.curveSteps, Sketcher.curveSteps / ksqrt(200) * psq)).kToInt, 96)
            let increment = Float(2 * Double.pi / Double(steps))
            var rx = abs(width / 2)
            var ry = abs(height / 2)
            let fit: Float = 1 - Sketcher.curveFitting
            rx += offsetOpt(rx * fit)
            ry += offsetOpt(ry * fit)
            let overlap = increment * offset(0.1, offset(0.4, 1))
            Sketcher.catmull(&path, ellipseRun(increment, cx, cy, rx, ry, 1, overlap))
            if !single { Sketcher.catmull(&path, ellipseRun(increment, cx, cy, rx, ry, 1.5, 0)) }
        }

        private func ellipseRun(_ increment: Float, _ cx: Float, _ cy: Float, _ rx: Float, _ ry: Float, _ off: Float, _ overlap: Float) -> [FloatPoint] {
            var points: [FloatPoint] = []
            let turn = Float(Double.pi * 2)
            let start = offsetOpt(0.5) - Float(Double.pi / 2)
            points.append(FloatPoint(offsetOpt(off) + cx + 0.9 * rx * kcos(start - increment), offsetOpt(off) + cy + 0.9 * ry * ksin(start - increment)))
            let end = turn + start - 0.01
            var angle = start
            while angle < end {
                points.append(FloatPoint(offsetOpt(off) + cx + rx * kcos(angle), offsetOpt(off) + cy + ry * ksin(angle)))
                angle += increment
            }
            points.append(FloatPoint(offsetOpt(off) + cx + rx * kcos(start + turn + overlap * 0.5), offsetOpt(off) + cy + ry * ksin(start + turn + overlap * 0.5)))
            points.append(FloatPoint(offsetOpt(off) + cx + 0.98 * rx * kcos(start + overlap), offsetOpt(off) + cy + 0.98 * ry * ksin(start + overlap)))
            points.append(FloatPoint(offsetOpt(off) + cx + 0.9 * rx * kcos(start + overlap * 0.5), offsetOpt(off) + cy + 0.9 * ry * ksin(start + overlap * 0.5)))
            return points
        }

        /// A smooth curve through `points`, each a little off, twice.
        func curve(_ path: inout SketchPath, _ points: [FloatPoint]) {
            if roughness == 0 {
                Sketcher.catmull(&path, [points[0]] + points + [points[points.count - 1]])
                return
            }
            Sketcher.catmull(&path, shaken(points, 1 * (1 + roughness * 0.2)))
            if !single { Sketcher.catmull(&path, shaken(points, 1.5 * (1 + roughness * 0.22))) }
        }

        private func shaken(_ points: [FloatPoint], _ off: Float) -> [FloatPoint] {
            var out: [FloatPoint] = []
            out.append(FloatPoint(points[0].x + offsetOpt(off), points[0].y + offsetOpt(off)))
            out.append(FloatPoint(points[0].x + offsetOpt(off), points[0].y + offsetOpt(off)))
            for i in 1..<points.count {
                out.append(FloatPoint(points[i].x + offsetOpt(off), points[i].y + offsetOpt(off)))
                if i == points.count - 1 { out.append(FloatPoint(points[i].x + offsetOpt(off), points[i].y + offsetOpt(off))) }
            }
            return out
        }
    }
}

/// Java's `Float.compare` order, as Kotlin sorts floats: -0 before +0, NaN last.
func kFloatLess(_ a: Float, _ b: Float) -> Bool {
    if a < b { return true }
    if a > b { return false }
    if a.isNaN || b.isNaN { return !a.isNaN && b.isNaN }
    return a.sign == .minus && b.sign == .plus
}
