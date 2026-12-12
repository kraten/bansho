/// What a drawn shape is. The raw value is what gets stored, so values are
/// never reused or renumbered. The same as Android's `VectorKind`.
public enum VectorKind: Int, Sendable, CaseIterable {
    case rectangle = 1
    case diamond = 2
    case ellipse = 3
    case triangle = 4
    /// A line through ``VectorElement/points``, with or without heads: a line or an arrow.
    case line = 5

    public var id: Int { rawValue }

    public var isBox: Bool { self != .line }

    public static func from(id: Int) -> VectorKind? { VectorKind(rawValue: id) }

    /// The name the linked-folder format uses.
    public var name: String {
        switch self {
        case .rectangle: "rectangle"
        case .diamond: "diamond"
        case .ellipse: "ellipse"
        case .triangle: "triangle"
        case .line: "line"
        }
    }
}

/// How a line is drawn. Android's `StrokeStyle`, renamed so it does not
/// clash with SwiftUI's.
public enum VectorStrokeStyle: Int, Sendable, CaseIterable {
    case solid = 0
    case dashed = 1
    case dotted = 2

    public var id: Int { rawValue }

    public static func from(id: Int) -> VectorStrokeStyle { VectorStrokeStyle(rawValue: id) ?? .solid }

    public var name: String {
        switch self {
        case .solid: "solid"
        case .dashed: "dashed"
        case .dotted: "dotted"
        }
    }
}

/// How a shape's inside is filled, when it has a background colour.
/// Android's `FillStyle`, renamed so it does not clash with SwiftUI's.
public enum VectorFillStyle: Int, Sendable, CaseIterable {
    /// Even colour.
    case solid = 0
    /// Close parallel strokes, as a pen would shade it.
    case hachure = 1
    /// Hachure both ways.
    case crossHatch = 2

    public var id: Int { rawValue }

    public static func from(id: Int) -> VectorFillStyle { VectorFillStyle(rawValue: id) ?? .solid }

    /// The name the linked-folder format uses: `solid`, `hachure`, `cross-hatch`.
    public var name: String {
        switch self {
        case .solid: "solid"
        case .hachure: "hachure"
        case .crossHatch: "cross-hatch"
        }
    }
}

/// How a line runs between its points: straight from point to point, in a
/// smooth curve through them, or in right angles, as a connector would.
public enum LineType: Int, Sendable, CaseIterable {
    case straight = 0
    case curved = 1
    case elbow = 2

    public var id: Int { rawValue }

    public static func from(id: Int) -> LineType { LineType(rawValue: id) ?? .straight }

    public var name: String {
        switch self {
        case .straight: "straight"
        case .curved: "curved"
        case .elbow: "elbow"
        }
    }
}

/// What ends a line.
public enum LineHead: Int, Sendable, CaseIterable {
    case none = 0
    /// Two short strokes: an open arrowhead.
    case arrow = 1
    /// A solid triangle.
    case triangle = 2
    /// A solid dot.
    case dot = 3
    /// A short stroke across the line.
    case bar = 4

    public var id: Int { rawValue }

    public static func from(id: Int) -> LineHead { LineHead(rawValue: id) ?? .none }

    public var name: String {
        switch self {
        case .none: "none"
        case .arrow: "arrow"
        case .triangle: "triangle"
        case .dot: "dot"
        case .bar: "bar"
        }
    }
}

/// How a shape or a line looks. The same as Android's `VectorStyle`.
public struct VectorStyle: Equatable, Hashable, Sendable {
    /// ARGB of the outline.
    public var strokeColor: UInt32
    /// ARGB of the inside, or fully transparent for none.
    public var fillColor: UInt32
    public var fillStyle: VectorFillStyle
    /// The outline's width, in page points.
    public var strokeWidth: Float
    public var strokeStyle: VectorStrokeStyle
    /// How hand-drawn it looks: 0 drawn with a ruler, 1 by a steady hand, 2 by a quick one.
    public var roughness: Int
    /// Corners rounded, for shapes that have corners.
    public var roundEdges: Bool
    /// 0 to 100, for the whole shape.
    public var opacity: Int

    public init(
        strokeColor: UInt32,
        fillColor: UInt32 = 0,
        fillStyle: VectorFillStyle = .solid,
        strokeWidth: Float = 2,
        strokeStyle: VectorStrokeStyle = .solid,
        roughness: Int = 1,
        roundEdges: Bool = false,
        opacity: Int = 100
    ) {
        self.strokeColor = strokeColor
        self.fillColor = fillColor
        self.fillStyle = fillStyle
        self.strokeWidth = strokeWidth
        self.strokeStyle = strokeStyle
        self.roughness = roughness
        self.roundEdges = roundEdges
        self.opacity = opacity
    }

    public var hasFill: Bool { fillColor >> 24 != 0 }

    /// The same style with every value kept within what can be stored and drawn.
    public func sane() -> VectorStyle {
        var out = self
        out.strokeWidth = strokeWidth.isFinite ? strokeWidth.kCoerceIn(Self.minWidth, Self.maxWidth) : Self.defaultWidth
        out.roughness = roughness.kCoerceIn(0, Self.maxRoughness)
        out.opacity = opacity.kCoerceIn(0, 100)
        return out
    }

    public static let minWidth: Float = 0.3
    public static let maxWidth: Float = 40
    public static let defaultWidth: Float = 2
    public static let maxRoughness = 2

    public static func == (l: VectorStyle, r: VectorStyle) -> Bool {
        l.strokeColor == r.strokeColor && l.fillColor == r.fillColor && l.fillStyle == r.fillStyle &&
            l.strokeWidth.kSame(r.strokeWidth) && l.strokeStyle == r.strokeStyle && l.roughness == r.roughness &&
            l.roundEdges == r.roundEdges && l.opacity == r.opacity
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(strokeColor)
        hasher.combine(fillColor)
        hasher.combine(roughness)
    }
}

/// A shape or a line drawn with a style, as a whiteboard draws one: a
/// rectangle, diamond, ellipse or triangle in a box, or a line through points
/// with heads at its ends. Unlike ink it is kept as what it is, so a line can
/// be stretched and bent and its arrowhead keeps its size. The same as
/// Android's `VectorElement`.
///
/// Its own space has the box from (0, 0) to (`width`, `height`), or the line's
/// `points`; `transform` places it on the page, turned perhaps, but never
/// enlarged: an enlargement is made by changing the box or the points, so the
/// outline keeps its width.
public struct VectorElement: Equatable, Hashable, Sendable {
    public var id: String
    public var pageId: String
    public var z: Int64
    public var kind: VectorKind
    public var style: VectorStyle
    /// Picks the wobble of a hand-drawn outline, so it is drawn the same every
    /// time and on every device.
    public var seed: Int32
    public var width: Float
    public var height: Float
    /// The line's points, x and y in turn, for ``VectorKind/line``; empty for a box.
    public var points: [Float]
    public var lineType: LineType
    public var startHead: LineHead
    public var endHead: LineHead
    public var transform: Affine
    public var link: String?

    public init(
        id: String,
        pageId: String,
        z: Int64,
        kind: VectorKind,
        style: VectorStyle,
        seed: Int32,
        width: Float = 0,
        height: Float = 0,
        points: [Float] = [],
        lineType: LineType = .straight,
        startHead: LineHead = .none,
        endHead: LineHead = .none,
        transform: Affine = .identity,
        link: String? = nil
    ) {
        self.id = id
        self.pageId = pageId
        self.z = z
        self.kind = kind
        self.style = style
        self.seed = seed
        self.width = width
        self.height = height
        self.points = points
        self.lineType = lineType
        self.startHead = startHead
        self.endHead = endHead
        self.transform = transform
        self.link = link
    }

    public var pointCount: Int { points.count / 2 }

    /// The area the element covers on the page, with room for the outline's
    /// width, its wobble and an arrowhead past the last point.
    public var bounds: Bounds {
        let heads = kind == .line && (startHead != .none || endHead != .none) ? Self.headLength(style.strokeWidth) : 0
        let pad = style.strokeWidth / 2 + Float(style.roughness) * 3 + heads
        return localBounds().inflate(pad).transformed(transform)
    }

    /// The box or the line's extent in its own space, without the outline's width.
    public func localBounds() -> Bounds {
        if kind.isBox { return Bounds(0, 0, width, height) }
        if points.isEmpty { return .empty }
        var left = points[0]
        var right = points[0]
        var top = points[1]
        var bottom = points[1]
        for i in 0..<pointCount {
            left = kmin(left, points[2 * i])
            right = kmax(right, points[2 * i])
            top = kmin(top, points[2 * i + 1])
            bottom = kmax(bottom, points[2 * i + 1])
        }
        return Bounds(left, top, right, bottom)
    }

    public static let minSide: Float = 1
    public static let maxSide: Float = 14_400
    public static let maxPoints = 512

    /// How long an arrowhead is for an outline `strokeWidth` wide, in page points. It does not grow with the line.
    public static func headLength(_ strokeWidth: Float) -> Float { 9 + 3 * strokeWidth }

    public static func == (l: VectorElement, r: VectorElement) -> Bool {
        l.id == r.id && l.pageId == r.pageId && l.z == r.z && l.kind == r.kind && l.style == r.style &&
            l.seed == r.seed && l.width == r.width && l.height == r.height && kSameFloats(l.points, r.points) &&
            l.lineType == r.lineType && l.startHead == r.startHead && l.endHead == r.endHead &&
            l.transform == r.transform && l.link == r.link
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(id)
        hasher.combine(points.count)
    }
}

/// Binary encoding of what a ``VectorElement`` stores besides its place on
/// the page, version 1. Specified in `docs/spec/shape-format.md`. Integers
/// are big-endian; a float is the bits of an IEEE 754 single.
///
/// ```
/// byte   version      always 1
/// byte   kind         VectorKind id
/// byte   flags        bit 0: round edges
/// byte   strokeStyle  StrokeStyle id
/// byte   roughness    0 to 2
/// byte   fillStyle    FillStyle id
/// byte   opacity      0 to 100
/// byte   lineType     LineType id
/// byte   startHead    LineHead id
/// byte   endHead      LineHead id
/// int32  strokeColor  ARGB
/// int32  fillColor    ARGB, transparent for none
/// float  strokeWidth  page points
/// int32  seed
/// float  width        the box, for a shape; 0 for a line
/// float  height
/// int16  count        points, for a line; 0 for a shape
/// float  x, y         each point, in turn
/// ```
public enum VectorCodec {
    public static let version = 1

    private static let header = 36

    public static func encode(_ element: VectorElement) -> [UInt8] {
        let count = element.pointCount
        var bytes = [UInt8](repeating: 0, count: header + count * 8)
        let style = element.style
        bytes[0] = UInt8(version)
        bytes[1] = UInt8(truncatingIfNeeded: element.kind.id)
        bytes[2] = style.roundEdges ? 1 : 0
        bytes[3] = UInt8(truncatingIfNeeded: style.strokeStyle.id)
        bytes[4] = UInt8(truncatingIfNeeded: style.roughness)
        bytes[5] = UInt8(truncatingIfNeeded: style.fillStyle.id)
        bytes[6] = UInt8(truncatingIfNeeded: style.opacity)
        bytes[7] = UInt8(truncatingIfNeeded: element.lineType.id)
        bytes[8] = UInt8(truncatingIfNeeded: element.startHead.id)
        bytes[9] = UInt8(truncatingIfNeeded: element.endHead.id)
        ByteCodec.putInt(&bytes, 10, Int32(bitPattern: style.strokeColor))
        ByteCodec.putInt(&bytes, 14, Int32(bitPattern: style.fillColor))
        ByteCodec.putInt(&bytes, 18, Int32(bitPattern: style.strokeWidth.bitPattern))
        ByteCodec.putInt(&bytes, 22, element.seed)
        ByteCodec.putInt(&bytes, 26, Int32(bitPattern: element.width.bitPattern))
        ByteCodec.putInt(&bytes, 30, Int32(bitPattern: element.height.bitPattern))
        bytes[34] = UInt8(truncatingIfNeeded: count >> 8)
        bytes[35] = UInt8(truncatingIfNeeded: count)
        for i in 0..<(count * 2) {
            ByteCodec.putInt(&bytes, header + i * 4, Int32(bitPattern: element.points[i].bitPattern))
        }
        return bytes
    }

    /// The element the bytes describe, with the given identity, place and stacking.
    /// - Throws: ``ElementCodecError/malformed(_:)`` when the bytes are not a shape this version can read.
    public static func decode(_ bytes: [UInt8], id: String, pageId: String, z: Int64, transform: Affine) throws -> VectorElement {
        guard bytes.count >= header else { throw ElementCodecError.malformed("truncated: \(bytes.count) bytes") }
        // Kotlin reads these bytes signed.
        func signed(_ at: Int) -> Int { Int(Int8(bitPattern: bytes[at])) }
        guard signed(0) == version else { throw ElementCodecError.malformed("unknown version \(signed(0))") }
        guard let kind = VectorKind.from(id: signed(1)) else { throw ElementCodecError.malformed("unknown kind \(signed(1))") }
        let count = Int(bytes[34]) << 8 | Int(bytes[35])
        guard count <= VectorElement.maxPoints else { throw ElementCodecError.malformed("\(count) points") }
        guard bytes.count == header + count * 8 else { throw ElementCodecError.malformed("\(bytes.count) bytes for \(count) points") }
        func float(_ at: Int) -> Float { Float(bitPattern: UInt32(bitPattern: ByteCodec.int(bytes, at))) }
        let width = float(26)
        let height = float(30)
        let points = (0..<(count * 2)).map { float(header + $0 * 4) }
        guard points.allSatisfy(\.isFinite), width.isFinite, height.isFinite else {
            throw ElementCodecError.malformed("a size or point that is not a number")
        }
        if kind.isBox, width <= 0 || height <= 0 { throw ElementCodecError.malformed("a box of \(width) by \(height)") }
        if kind == .line, count < 2 { throw ElementCodecError.malformed("a line of \(count) points") }
        let style = VectorStyle(
            strokeColor: UInt32(bitPattern: ByteCodec.int(bytes, 10)),
            fillColor: UInt32(bitPattern: ByteCodec.int(bytes, 14)),
            fillStyle: .from(id: signed(5)),
            strokeWidth: float(18),
            strokeStyle: .from(id: signed(3)),
            roughness: signed(4),
            roundEdges: bytes[2] & 1 != 0,
            opacity: signed(6)
        ).sane()
        return VectorElement(
            id: id,
            pageId: pageId,
            z: z,
            kind: kind,
            style: style,
            seed: ByteCodec.int(bytes, 22),
            width: width.kCoerceIn(0, VectorElement.maxSide),
            height: height.kCoerceIn(0, VectorElement.maxSide),
            points: points,
            lineType: .from(id: signed(7)),
            startHead: .from(id: signed(8)),
            endHead: .from(id: signed(9)),
            transform: transform
        )
    }
}
