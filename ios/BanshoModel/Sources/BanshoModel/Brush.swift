/// The family of mark a stroke makes. The raw value is what gets stored, so
/// values are never reused or renumbered. The same as Android's `BrushKind`.
public enum BrushKind: Int, Sendable, CaseIterable {
    /// Pressure-sensitive pen: thin when light, full width when pressed.
    case pen = 1
    /// Constant-width line, like a ballpoint or fineliner. Also used for shapes.
    case ballpoint = 2
    /// Wide translucent marker that sits behind ink.
    case highlighter = 3

    /// The name the linked-folder format uses (`docs/spec/folder-format.md`).
    public var name: String {
        switch self {
        case .pen: "pen"
        case .ballpoint: "ballpoint"
        case .highlighter: "highlighter"
        }
    }

    public init?(name: String) {
        guard let kind = Self.allCases.first(where: { $0.name == name }) else { return nil }
        self = kind
    }
}

/// Everything needed, together with the samples, to redraw a stroke.
public struct BrushSpec: Equatable, Sendable {
    public var kind: BrushKind
    /// Opaque sRGB colour as `0xAARRGGBB`. Translucency (the highlighter) is a
    /// property of the brush kind, not of the stored colour.
    public var colorArgb: UInt32
    /// Full stroke width in page points at full pressure.
    public var size: Float

    public static let minSize: Float = 0.3
    public static let maxSize: Float = 40

    public init(kind: BrushKind, colorArgb: UInt32, size: Float) {
        self.kind = kind
        precondition(size > 0 && size.isFinite, "brush size must be a positive number")
        self.colorArgb = colorArgb | 0xFF00_0000
        self.size = size
    }
}
