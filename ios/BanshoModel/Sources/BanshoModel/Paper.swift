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

/// The lines and dots of a paper template for one page size, as plain
/// geometry so every platform draws the same sheet. The same as Android's
/// `Ruling`.
public struct Ruling: Equatable, Sendable {
    /// Ordinary rules, packed as x0, y0, x1, y1 per line.
    public var lines: [Float]
    /// Stronger structural lines, packed the same way.
    public var accentLines: [Float]
    /// Distance between dots, or 0 when the template has none.
    public var dotSpacing: Float
    /// x of the first dot column.
    public var dotOriginX: Float
    /// y of the first dot row.
    public var dotOriginY: Float

    public init(lines: [Float], accentLines: [Float], dotSpacing: Float = 0, dotOriginX: Float = 0, dotOriginY: Float = 0) {
        self.lines = lines
        self.accentLines = accentLines
        self.dotSpacing = dotSpacing
        self.dotOriginX = dotOriginX
        self.dotOriginY = dotOriginY
    }

    public var isBlank: Bool { lines.isEmpty && accentLines.isEmpty && dotSpacing == 0 }

    /// Distance between ruled lines: comfortable for tablet handwriting.
    public static let ruleSpacing: Float = 24
    /// 5 mm, the standard square and dot pitch.
    public static let gridSpacing: Float = 14.173
    public static let ruledTopMargin: Float = 72
    public static let ruledBottomMargin: Float = 36
    /// Cornell notes: the cue column takes this share of the width.
    public static let cornellCueFraction: Float = 0.3
    /// Cornell notes: the band across the top for the title and date, one inch.
    public static let cornellHeadHeight: Float = 72
    /// Cornell notes: the summary across the foot, two inches.
    public static let cornellSummaryHeight: Float = 144

    public static func of(_ template: PaperTemplate, _ size: PageSize) -> Ruling {
        switch template {
        case .blank:
            return Ruling(lines: [], accentLines: [])
        case .ruled:
            return Ruling(
                lines: horizontalRules(0, size.width, ruledTopMargin, size.height - ruledBottomMargin),
                accentLines: []
            )
        case .grid:
            return grid(size)
        case .dots:
            return Ruling(
                lines: [],
                accentLines: [],
                dotSpacing: gridSpacing,
                dotOriginX: centredOrigin(size.width),
                dotOriginY: centredOrigin(size.height)
            )
        case .cornell:
            return cornell(size)
        }
    }

    /// Offset of the first line so that the leftover space is split evenly
    /// between both edges and the pattern looks centred on the sheet.
    private static func centredOrigin(_ extent: Float) -> Float {
        let cells = kfloor(extent / gridSpacing)
        return (extent - cells * gridSpacing) / 2
    }

    private static func horizontalRules(_ x0: Float, _ x1: Float, _ top: Float, _ bottom: Float) -> [Float] {
        if bottom < top { return [] }
        let count = kfloor((bottom - top) / ruleSpacing).kToInt + 1
        var out = [Float](repeating: 0, count: count * 4)
        for i in 0..<count {
            let y = top + Float(i) * ruleSpacing
            out[i * 4] = x0
            out[i * 4 + 1] = y
            out[i * 4 + 2] = x1
            out[i * 4 + 3] = y
        }
        return out
    }

    private static func grid(_ size: PageSize) -> Ruling {
        let originX = centredOrigin(size.width)
        let originY = centredOrigin(size.height)
        let columns = kfloor((size.width - originX) / gridSpacing).kToInt + 1
        let rows = kfloor((size.height - originY) / gridSpacing).kToInt + 1
        var out: [Float] = []
        out.reserveCapacity((columns + rows) * 4)
        for i in 0..<columns {
            let x = originX + Float(i) * gridSpacing
            out += [x, 0, x, size.height]
        }
        for i in 0..<rows {
            let y = originY + Float(i) * gridSpacing
            out += [0, y, size.width, y]
        }
        return Ruling(lines: out, accentLines: [])
    }

    /// Cornell notes, as the method lays them out: a band across the top for
    /// the title and date, closed by a strong line; under it the cue column on
    /// the left and the notes on the right, parted by a strong line; and the
    /// summary across the foot, behind a strong line of its own. The two
    /// columns and the summary are ruled for writing. The three strong lines
    /// meet: the column line runs exactly from the head line to the summary
    /// line, never beyond either.
    private static func cornell(_ size: PageSize) -> Ruling {
        let head = cornellHeadHeight.kCoerceAtMost(size.height / 4)
        let cueX = size.width * cornellCueFraction
        let summaryY = (size.height - cornellSummaryHeight).kCoerceAtLeast(head + ruleSpacing * 2)
        let accents: [Float] = [
            0, head, size.width, head,
            cueX, head, cueX, summaryY,
            0, summaryY, size.width, summaryY,
        ]
        // A rule never sits on a strong line: the first is a whole line below
        // it, and the last stops at least half a line above the next.
        let notes = horizontalRules(0, size.width, head + ruleSpacing, summaryY - ruleSpacing / 2)
        let summary = horizontalRules(0, size.width, summaryY + ruleSpacing, size.height - ruledBottomMargin)
        return Ruling(lines: notes + summary, accentLines: accents)
    }
}
