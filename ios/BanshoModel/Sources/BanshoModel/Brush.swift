/// The family of mark a stroke makes. The raw value is what gets stored, so
/// values are never reused or renumbered. The same as Android's `BrushKind`.
public enum BrushKind: Int, Sendable, CaseIterable {
    /// Pressure-sensitive pen: thin when light, full width when pressed.
    case pen = 1
    /// Constant-width line, like a ballpoint or fineliner. Also used for shapes.
    case ballpoint = 2
    /// Wide translucent marker that sits behind ink.
    case highlighter = 3

    /// The stored number: Kotlin's `id`.
    public var id: Int { rawValue }

    public static func from(id: Int) -> BrushKind? { BrushKind(rawValue: id) }

    /// The name the linked-folder format uses (`docs/spec/folder-format.md`).
    public var name: String {
        switch self {
        case .pen: "pen"
        case .ballpoint: "ballpoint"
        case .highlighter: "highlighter"
        }
    }

    public init?(name: String) {
        guard let kind = Self.allCases.first(where: { $0.name.kEquals(name) }) else { return nil }
        self = kind
    }
}

/// Everything needed, together with the samples, to redraw a stroke.
public struct BrushSpec: Equatable, Hashable, Sendable {
    public var kind: BrushKind
    /// sRGB colour as `0xAARRGGBB`, kept as given. Ink is opaque; translucency
    /// (the highlighter) is a property of the brush kind. The eraser's ink for
    /// a faded shape carries its fade in the alpha.
    public var colorArgb: UInt32
    /// Full stroke width in page points at full pressure.
    public var size: Float

    public static let minSize: Float = 0.3
    public static let maxSize: Float = 40

    public init(kind: BrushKind, colorArgb: UInt32, size: Float) {
        precondition(size > 0 && size.isFinite, "brush size must be a positive number")
        self.kind = kind
        self.colorArgb = colorArgb
        self.size = size
    }
}

/// A geometric shape a stroke was created as, kept so it can be re-edited
/// later. The raw value is what gets stored. The same as Android's `ShapeKind`.
public enum ShapeKind: Int, Sendable, CaseIterable {
    case line = 1
    case arrow = 2
    case rectangle = 3
    case ellipse = 4
    case triangle = 5
    /// Only ever drawn as a styled shape: no stroke is stored as one.
    case diamond = 6

    public var id: Int { rawValue }

    public static func from(id: Int) -> ShapeKind? { ShapeKind(rawValue: id) }

    /// The name the linked-folder format uses.
    public var name: String {
        switch self {
        case .line: "line"
        case .arrow: "arrow"
        case .rectangle: "rectangle"
        case .ellipse: "ellipse"
        case .triangle: "triangle"
        case .diamond: "diamond"
        }
    }

    public init?(name: String) {
        guard let kind = Self.allCases.first(where: { $0.name.kEquals(name) }) else { return nil }
        self = kind
    }
}
