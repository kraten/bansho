/// Page dimensions in points (1/72 inch), the same unit PDF uses. The same as
/// Android's `PageSize` (android/core/model/.../Paper.kt).
public struct PageSize: Equatable, Hashable, Sendable {
    public var width: Float
    public var height: Float

    public init(width: Float, height: Float) {
        precondition(width > 0 && height > 0 && width.isFinite && height.isFinite, "page size must be positive")
        self.width = width
        self.height = height
    }

    public var isLandscape: Bool { width > height }

    public func rotated() -> PageSize { PageSize(width: height, height: width) }

    public static let a4 = PageSize(width: 595, height: 842)
    public static let letter = PageSize(width: 612, height: 792)

    /// Hard limits for imported pages, to keep bitmaps and layout sane.
    public static let minSide: Float = 36
    public static let maxSide: Float = 14_400
}

/// The printed pattern on a page. The raw value is what gets stored.
public enum PaperTemplate: String, CaseIterable, Sendable {
    case blank
    case ruled
    case grid
    case dots
    case cornell

    public var id: String { rawValue }

    /// An unknown id is read as blank, as on Android.
    public static func from(id: String) -> PaperTemplate { PaperTemplate(rawValue: id) ?? .blank }
}

/// The colour of the sheet. Ruling and default ink colours are derived from
/// whether the tone is dark.
public enum PaperTone: String, CaseIterable, Sendable {
    case white
    case ivory
    case mist
    case night

    public var id: String { rawValue }

    /// The sheet as `0xAARRGGBB`.
    public var argb: UInt32 {
        switch self {
        case .white: 0xFFFF_FFFF
        case .ivory: 0xFFFB_F5E4
        case .mist: 0xFFE9_EFEA
        case .night: 0xFF1B_2421
        }
    }

    public var dark: Bool { self == .night }

    /// Colour of ruled lines, grid lines and dots on this tone.
    public var rulingArgb: UInt32 {
        switch self {
        case .white: 0xFFCB_D3CE
        case .ivory: 0xFFD9_CFB4
        case .mist: 0xFFBC_C8C0
        case .night: 0xFF3A_4843
        }
    }

    /// Colour of the stronger structural lines, such as the Cornell dividers.
    public var accentRulingArgb: UInt32 {
        switch self {
        case .white: 0xFF8F_A39A
        case .ivory: 0xFFB0_9F78
        case .mist: 0xFF86_988E
        case .night: 0xFF5E_736B
        }
    }

    /// An unknown id is read as white, as on Android.
    public static func from(id: String) -> PaperTone { PaperTone(rawValue: id) ?? .white }
}

public struct Paper: Equatable, Hashable, Sendable {
    public var template: PaperTemplate
    public var tone: PaperTone

    public init(template: PaperTemplate, tone: PaperTone) {
        self.template = template
        self.tone = tone
    }

    public static let `default` = Paper(template: .ruled, tone: .white)
}
