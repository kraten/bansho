/// Geometric shapes, produced as ordinary stroke samples. The same as Android's `Shapes`.
///
/// A shape is stored and drawn as a constant-width stroke, so it erases,
/// selects, moves and syncs exactly like handwriting with no second code path.
public enum Shapes {
    /// Distance between generated samples along the outline, in points.
    public static let spacing: Float = 2

    /// Synthetic time between samples. Shapes have no real timing.
    private static let stepMillis: Int32 = 4

    /// Builds `kind` from a drag that started at (`x0`, `y0`) and is now at
    /// (`x1`, `y1`). Lines and arrows run between the two points; the other
    /// shapes fill the box they span.
    public static func build(_ kind: ShapeKind, _ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float) -> StrokePoints {
        var path = Path()
        switch kind {
        case .line:
            path.moveTo(x0, y0)
            path.lineTo(x1, y1)
        case .arrow:
            arrow(&path, x0, y0, x1, y1)
        case .rectangle:
            let left = kmin(x0, x1)
            let right = kmax(x0, x1)
            let top = kmin(y0, y1)
            let bottom = kmax(y0, y1)
            path.moveTo(left, top)
            path.lineTo(right, top)
            path.lineTo(right, bottom)
            path.lineTo(left, bottom)
            path.lineTo(left, top)
        case .triangle:
            let left = kmin(x0, x1)
            let right = kmax(x0, x1)
            let top = kmin(y0, y1)
            let bottom = kmax(y0, y1)
            path.moveTo(left, bottom)
            path.lineTo((left + right) / 2, top)
            path.lineTo(right, bottom)
            path.lineTo(left, bottom)
        case .ellipse:
            ellipse(&path, x0, y0, x1, y1)
        case .diamond:
            let left = kmin(x0, x1)
            let right = kmax(x0, x1)
            let top = kmin(y0, y1)
            let bottom = kmax(y0, y1)
            let middleX = (left + right) / 2
            let middleY = (top + bottom) / 2
            path.moveTo(middleX, top)
            path.lineTo(right, middleY)
            path.lineTo(middleX, bottom)
            path.lineTo(left, middleY)
            path.lineTo(middleX, top)
        }
        return path.build()
    }

    private static func arrow(_ path: inout Path, _ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float) {
        path.moveTo(x0, y0)
        path.lineTo(x1, y1)
        let length = ksqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
        if length < 1 { return }
        let head = (length * 0.28).kCoerceIn(6, 22)
        let angle = katan2(y1 - y0, x1 - x0)
        let spread = Float(Double.pi / 7)
        // One continuous line: out to each barb and back to the tip.
        path.lineTo(x1 - head * kcos(angle - spread), y1 - head * ksin(angle - spread))
        path.lineTo(x1, y1)
        path.lineTo(x1 - head * kcos(angle + spread), y1 - head * ksin(angle + spread))
    }

    private static func ellipse(_ path: inout Path, _ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float) {
        let cx = (x0 + x1) / 2
        let cy = (y0 + y1) / 2
        let rx = abs(x1 - x0) / 2
        let ry = abs(y1 - y0) / 2
        // Ramanujan's approximation of the perimeter, to pick a step count
        // that keeps chords near the spacing. As Kotlin types it: the bracket in
        // floats, then pi times it in double.
        let bracket: Float = 3 * (rx + ry) - ksqrt((3 * rx + ry) * (rx + 3 * ry))
        let perimeter = Float(Double.pi * Double(bracket))
        let steps = max(16, kceil(perimeter / spacing).kToInt)
        for i in 0...steps {
            let angle = Float(2 * Double.pi * Double(i) / Double(steps))
            let px = cx + rx * kcos(angle)
            let py = cy + ry * ksin(angle)
            if i == 0 { path.moveTo(px, py) } else { path.vertexTo(px, py) }
        }
    }

    /// Collects outline vertices and resamples straight runs at the spacing.
    private struct Path {
        private var builder = StrokePoints.Builder(hasPressure: false, hasTilt: false, hasOrientation: false, capacity: 64)
        private var lastX: Float = 0
        private var lastY: Float = 0

        mutating func moveTo(_ x: Float, _ y: Float) { add(x, y) }

        /// A straight edge, subdivided so the stroke renderer has even input.
        mutating func lineTo(_ x: Float, _ y: Float) {
            let dx = x - lastX
            let dy = y - lastY
            let length = ksqrt(dx * dx + dy * dy)
            let steps = max(1, kceil(length / Shapes.spacing).kToInt)
            let fromX = lastX
            let fromY = lastY
            for i in 1...steps {
                let f = Float(i) / Float(steps)
                add(fromX + dx * f, fromY + dy * f)
            }
        }

        /// A vertex that is already finely spaced (curves).
        mutating func vertexTo(_ x: Float, _ y: Float) { add(x, y) }

        func build() -> StrokePoints { builder.build() }

        private mutating func add(_ x: Float, _ y: Float) {
            builder.add(x, y, Int32(truncatingIfNeeded: builder.size) &* Shapes.stepMillis)
            lastX = x
            lastY = y
        }
    }
}
