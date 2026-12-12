/// What produced a stroke. Brushes may react differently to a stylus than to a
/// finger (pen pressure only applies to a stylus), so the tool is part of what
/// must be stored to redraw a stroke identically. The raw value is what is stored.
public enum InputTool: UInt8, Sendable, CaseIterable {
    case unknown = 0
    case mouse = 1
    case touch = 2
    case stylus = 3

    public var id: Int { Int(rawValue) }

    /// The tool with `id`, or unknown for any other number.
    public static func from(id: Int) -> InputTool { InputTool(rawValue: UInt8(truncatingIfNeeded: id)) ?? .unknown }
}

/// The raw samples of one stroke, exactly as the pen produced them.
///
/// Bansho never stores a finished outline. Every platform redraws the stroke
/// from these samples and its brush, which keeps a note editable, sharp at any
/// zoom, and the same on every device.
///
/// Coordinates are in the element's own space (page points, 1/72 inch, before
/// the element's transform). `t` is milliseconds since the first sample and
/// never decreases. An optional channel is nil when the device did not report it.
///
/// Equal as Android's are: sample for sample, bit for bit.
public struct StrokePoints: Equatable, Hashable, Sendable {
    public var x: [Float]
    public var y: [Float]
    public var t: [Int32]
    public var pressure: [Float]?
    public var tilt: [Float]?
    public var orientation: [Float]?
    public var tool: InputTool

    public init(
        x: [Float],
        y: [Float],
        t: [Int32],
        pressure: [Float]? = nil,
        tilt: [Float]? = nil,
        orientation: [Float]? = nil,
        tool: InputTool = .unknown
    ) {
        precondition(y.count == x.count && t.count == x.count, "x, y and t must be the same length")
        precondition(pressure.map { $0.count == x.count } ?? true, "pressure length mismatch")
        precondition(tilt.map { $0.count == x.count } ?? true, "tilt length mismatch")
        precondition(orientation.map { $0.count == x.count } ?? true, "orientation length mismatch")
        self.x = x
        self.y = y
        self.t = t
        self.pressure = pressure
        self.tilt = tilt
        self.orientation = orientation
        self.tool = tool
    }

    public var count: Int { x.count }

    /// Kotlin's `size`.
    public var size: Int { x.count }

    /// The box around the sample centres. Brush width is not included.
    public var bounds: Bounds {
        guard !x.isEmpty else { return .empty }
        var left = x[0]
        var right = x[0]
        var top = y[0]
        var bottom = y[0]
        for i in 1..<x.count {
            left = kmin(left, x[i])
            right = kmax(right, x[i])
            top = kmin(top, y[i])
            bottom = kmax(bottom, y[i])
        }
        return Bounds(left, top, right, bottom)
    }

    /// Length of the polyline through the samples, in the element's own space.
    public var length: Float {
        var total = 0.0
        if x.count > 1 {
            for i in 1..<x.count {
                let dx = Double(x[i] - x[i - 1])
                let dy = Double(y[i] - y[i - 1])
                total += (dx * dx + dy * dy).squareRoot()
            }
        }
        return Float(total)
    }

    public static func == (l: StrokePoints, r: StrokePoints) -> Bool {
        l.tool == r.tool && kSameFloats(l.x, r.x) && kSameFloats(l.y, r.y) && l.t == r.t &&
            kSameFloats(l.pressure, r.pressure) && kSameFloats(l.tilt, r.tilt) && kSameFloats(l.orientation, r.orientation)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(count)
        hasher.combine(t)
        hasher.combine(tool)
    }

    /// Growable builder used while a stroke is being assembled or cut.
    public struct Builder: Sendable {
        private let tool: InputTool
        private var xs: [Float] = []
        private var ys: [Float] = []
        private var ts: [Int32] = []
        private var ps: [Float]?
        private var tilts: [Float]?
        private var orients: [Float]?

        public init(hasPressure: Bool, hasTilt: Bool, hasOrientation: Bool, tool: InputTool = .unknown, capacity: Int = 32) {
            self.tool = tool
            xs.reserveCapacity(capacity)
            ys.reserveCapacity(capacity)
            ts.reserveCapacity(capacity)
            ps = hasPressure ? [] : nil
            tilts = hasTilt ? [] : nil
            orients = hasOrientation ? [] : nil
        }

        public var size: Int { xs.count }

        /// Adds a sample. A channel the builder was not made with is ignored.
        @discardableResult
        public mutating func add(_ x: Float, _ y: Float, _ t: Int32, pressure: Float = 0, tilt: Float = 0, orientation: Float = 0) -> Builder {
            xs.append(x)
            ys.append(y)
            ts.append(t)
            ps?.append(pressure)
            tilts?.append(tilt)
            orients?.append(orientation)
            return self
        }

        public func build() -> StrokePoints {
            StrokePoints(x: xs, y: ys, t: ts, pressure: ps, tilt: tilts, orientation: orients, tool: tool)
        }
    }
}
