/// What produced a stroke. Brushes may react differently to a stylus than to a
/// finger (pen pressure only applies to a stylus), so the tool is part of what
/// must be stored to redraw a stroke identically. The raw value is what is stored.
public enum InputTool: UInt8, Sendable, CaseIterable {
    case unknown = 0
    case mouse = 1
    case touch = 2
    case stylus = 3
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
public struct StrokePoints: Equatable, Sendable {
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
}
