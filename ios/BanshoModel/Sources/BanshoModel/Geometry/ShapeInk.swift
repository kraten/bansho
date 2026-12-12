/// A shape or a line turned into ink, for the precise eraser to cut part of
/// it: every line of its hand-drawn sketch, its hachure and its arrowheads,
/// each a run of samples in the shape's own space with the even-width brush
/// it is drawn in. A dashed or dotted outline comes apart into its dashes and
/// dots. A solid fill is not a line and cannot be cut, so it is handed back as
/// a shape of its own, the same shape with no outline. The same as Android's `ShapeInk`.
public enum ShapeInk {
    /// One run of ink and the brush it is drawn with.
    public struct Line: Equatable, Sendable {
        public var brush: BrushSpec
        public var points: StrokePoints
    }

    /// The ink a shape becomes, and the fill it leaves behind, if any.
    public struct Result: Equatable, Sendable {
        public var lines: [Line]
        public var fill: VectorElement?
    }

    /// Samples are laid at most this far apart along a curve, in page points.
    private static let curveStep: Float = 3

    /// Time between made-up samples. Ink needs one; nothing reads it here.
    private static let sampleMillis: Int32 = 8

    /// Whether the shape shows any line at all for the eraser to cut.
    public static func hasLines(_ element: VectorElement) -> Bool {
        element.style.strokeColor >> 24 != 0 || (element.style.hasFill && element.style.fillStyle != .solid)
    }

    public static func of(_ element: VectorElement) -> Result {
        let style = element.style
        let sketch = Sketcher.sketch(element)
        var lines: [Line] = []
        let outlineColour = faded(style.strokeColor, style.opacity)
        if outlineColour >> 24 != 0 {
            // As the painter draws it: a dashed or dotted line a hair wider than a solid one.
            let width = style.strokeStyle == .solid ? style.strokeWidth : style.strokeWidth + 0.5
            let outline = brush(outlineColour, width)
            for run in runs(sketch.outline) {
                for piece in dashed(run, style.strokeStyle, width) { lines.append(Line(brush: outline, points: samples(piece))) }
            }
            let heads = brush(outlineColour, style.strokeWidth)
            if let path = sketch.heads { for run in runs(path) { lines.append(Line(brush: heads, points: samples(run))) } }
            if let path = sketch.solidHeads { for run in runs(path) { lines.append(Line(brush: heads, points: samples(run))) } }
        }
        if let path = sketch.hatches {
            let hatch = brush(faded(style.fillColor, style.opacity), sketch.hatchWidth)
            for run in runs(path) { lines.append(Line(brush: hatch, points: samples(run))) }
        }
        var fill: VectorElement?
        if sketch.fill != nil {
            var left = element
            left.style.strokeColor = 0
            fill = left
        }
        return Result(lines: lines, fill: fill)
    }

    private static func brush(_ colour: UInt32, _ width: Float) -> BrushSpec {
        BrushSpec(kind: .ballpoint, colorArgb: colour, size: kmax(width, BrushSpec.minSize))
    }

    /// `argb` with its alpha scaled by an opacity of 0 to 100.
    private static func faded(_ argb: UInt32, _ opacity: Int) -> UInt32 {
        let alpha = (Int(argb >> 24) * opacity.kCoerceIn(0, 100) + 50) / 100
        return UInt32(truncatingIfNeeded: alpha) << 24 | (argb & 0x00FF_FFFF)
    }

    /// The path as runs of points, a new run at each move, curves laid out in short straight steps.
    static func runs(_ path: SketchPath) -> [[Float]] {
        var runs: [[Float]] = []
        var run: [Float] = []
        var startX: Float = 0
        var startY: Float = 0
        var lastX: Float = 0
        var lastY: Float = 0
        func finish() {
            if run.count >= 2 { runs.append(run) }
            run = []
        }
        func add(_ x: Float, _ y: Float) {
            run += [x, y]
            lastX = x
            lastY = y
        }
        path.forEach(
            move: { x, y in
                finish()
                startX = x
                startY = y
                add(x, y)
            },
            line: { x, y in add(x, y) },
            cubic: { x1, y1, x2, y2, x, y in
                let x0 = lastX
                let y0 = lastY
                let reach = khypot(x1 - x0, y1 - y0) + khypot(x2 - x1, y2 - y1) + khypot(x - x2, y - y2)
                let steps = max(4, kceil(reach / curveStep).kToInt)
                for i in 1...steps {
                    let t = Float(i) / Float(steps)
                    let u = 1 - t
                    let a = u * u * u
                    let b = 3 * u * u * t
                    let c = 3 * u * t * t
                    let d = t * t * t
                    add(a * x0 + b * x1 + c * x2 + d * x, a * y0 + b * y1 + c * y2 + d * y)
                }
            },
            close: { add(startX, startY) }
        )
        finish()
        return runs
    }

    /// A run broken into the dashes or dots of `style`, as the painter would draw it; whole when solid.
    static func dashed(_ run: [Float], _ style: VectorStrokeStyle, _ width: Float) -> [[Float]] {
        if style == .solid { return [run] }
        let dash: Float = style == .dashed ? 8 : 0
        let gap: Float = style == .dashed ? 8 + width : 5 + width * 1.5
        var pieces: [[Float]] = []
        var piece: [Float] = []
        var drawing = true
        var left = dash
        if run.count / 2 - 1 > 0 {
            for i in 0..<(run.count / 2 - 1) {
                var ax = run[i * 2]
                var ay = run[i * 2 + 1]
                let bx = run[i * 2 + 2]
                let by = run[i * 2 + 3]
                var length = khypot(bx - ax, by - ay)
                if drawing && piece.isEmpty { piece += [ax, ay] }
                while length > 0 {
                    let step = kmin(left, length)
                    let f = length == 0 ? 0 : step / length
                    let nx = ax + (bx - ax) * f
                    let ny = ay + (by - ay) * f
                    if drawing { piece += [nx, ny] }
                    left -= step
                    length -= step
                    ax = nx
                    ay = ny
                    if left <= 0 {
                        if drawing {
                            pieces.append(piece)
                            piece = []
                        } else {
                            piece += [ax, ay]
                        }
                        drawing.toggle()
                        left = drawing ? dash : gap
                    }
                }
            }
        }
        if drawing && piece.count >= 2 { pieces.append(piece) }
        return pieces
    }

    private static func samples(_ run: [Float]) -> StrokePoints {
        let count = run.count / 2
        return StrokePoints(
            x: (0..<count).map { run[$0 * 2] },
            y: (0..<count).map { run[$0 * 2 + 1] },
            t: (0..<count).map { Int32($0) &* sampleMillis }
        )
    }
}
