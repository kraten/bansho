/// Where the lines of a box of words stand across its width. The raw value is
/// what gets stored. The same as Android's `TextAlign`.
public enum TextAlign: Int, Sendable, CaseIterable {
    case start = 0
    case center = 1
    case end = 2

    public var id: Int { rawValue }

    /// The alignment with `id`, or the start for any other: a box from a newer app keeps its words.
    public static func from(id: Int) -> TextAlign { TextAlign(rawValue: id) ?? .start }

    /// The name the linked-folder format uses.
    public var name: String {
        switch self {
        case .start: "start"
        case .center: "center"
        case .end: "end"
        }
    }
}

/// How the words of a box are set, beyond their font, size and colour: the
/// same for all of its words. The same as Android's `TextLook`.
public struct TextLook: Equatable, Hashable, Sendable {
    public var bold: Bool
    public var italic: Bool
    public var underline: Bool
    public var strike: Bool
    public var align: TextAlign

    public init(bold: Bool = false, italic: Bool = false, underline: Bool = false, strike: Bool = false, align: TextAlign = .start) {
        self.bold = bold
        self.italic = italic
        self.underline = underline
        self.strike = strike
        self.align = align
    }

    public static let plain = TextLook()
}
