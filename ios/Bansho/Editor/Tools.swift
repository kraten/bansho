import BanshoModel
import Foundation

// The tools and what can be set on them, as Android's
// android/app/src/main/kotlin/app/bansho/editor/Tools.kt has them, value for
// value: the same tools, the same starting colours and widths, the same
// palettes.

enum Tool: String, CaseIterable, Sendable {
    case pen
    case ballpoint
    case highlighter
    case eraser
    case lasso
    case shape
    /// Typed words: a tap on the page opens a box to type in.
    case text
    /// Lines and arrows that stretch and bend, picked from the arrows card.
    case arrow
    /// Nothing held: a finger, a pen and a pointer all move the page. Every notebook
    /// opens this way. It has no place in the tray; touching the tool in hand puts it
    /// down and leaves this.
    case hand

    var id: String { rawValue }

    /// True for the tools that put ink on the page and so have a colour and a width.
    var hasInk: Bool { [.pen, .ballpoint, .highlighter, .shape, .arrow].contains(self) }

    /// True for the tools that draw shapes and lines with a style rather than ink.
    var drawsVectors: Bool { self == .shape || self == .arrow }

    var label: String {
        switch self {
        case .pen: S.toolPen
        case .ballpoint: S.toolBallpoint
        case .highlighter: S.toolHighlighter
        case .eraser: S.toolEraser
        case .lasso: S.toolLasso
        case .shape: S.toolShape
        case .text: S.toolText
        case .arrow: S.toolArrow
        case .hand: ""
        }
    }
}

enum EraserMode: String, CaseIterable, Sendable {
    /// Touching a stroke removes all of it.
    case stroke
    /// Only the part under the eraser is removed.
    case precise

    static func from(id: String?) -> EraserMode { id.flatMap(EraserMode.init(rawValue:)) ?? .stroke }
}

/// What a finger does on the page.
enum FingerMode: String, CaseIterable, Sendable {
    /// Fingers draw until a stylus is used once; from then on they move the page.
    case auto
    case draw
    case navigate

    static func from(id: String?) -> FingerMode { id.flatMap(FingerMode.init(rawValue:)) ?? .auto }
}

/// How pages follow each other in the editor.
enum PageFlow: String, CaseIterable, Sendable {
    /// One under the next, scrolled down.
    case vertical
    /// Side by side, each fitted whole; a swipe turns the page.
    case horizontal

    static func from(id: String?) -> PageFlow { id.flatMap(PageFlow.init(rawValue:)) ?? .vertical }
}

/// The colours and widths one tool offers, and which of each is picked.
struct InkPreset: Equatable, Sendable {
    var colors: [UInt32]
    var colorIndex: Int
    var sizes: [Float]
    var sizeIndex: Int

    var color: UInt32 { colors[min(max(colorIndex, 0), colors.count - 1)] }
    var size: Float { sizes[min(max(sizeIndex, 0), sizes.count - 1)] }

    func withColor(at index: Int, _ argb: UInt32) -> InkPreset {
        var copy = self
        copy.colors[index] = argb
        copy.colorIndex = index
        return copy
    }

    func withSize(at index: Int, _ size: Float) -> InkPreset {
        var copy = self
        copy.sizes[index] = size
        copy.sizeIndex = index
        return copy
    }
}

/// Everything about the tools that the user can change. Saved between sessions, all but the tool in hand.
struct ToolState: Equatable, Sendable {
    /// A notebook opens with nothing in hand, to be read and moved about in before anything is written.
    var tool: Tool = .hand
    var pen: InkPreset = Defaults.pen
    var ballpoint: InkPreset = Defaults.ballpoint
    var highlighter: InkPreset = Defaults.highlighter
    var shape: InkPreset = Defaults.shape
    /// The text tool's colours, and its letter sizes in page points.
    var text: InkPreset = Defaults.text
    var shapeKind: ShapeKind = .rectangle
    /// Arrows and lines from the arrows card: their colours and widths.
    var arrow: InkPreset = Defaults.arrow
    /// How new shapes look, beyond their colour and width.
    var shapeLook: VectorStyle = Defaults.shapeLook
    /// How new arrows look, beyond their colour and width.
    var arrowLook: VectorStyle = Defaults.arrowLook
    var arrowType: LineType = .straight
    var arrowStart: LineHead = .none
    var arrowEnd: LineHead = .arrow
    var eraserMode: EraserMode = .stroke
    var eraserSizeIndex: Int = 1
    var fingerMode: FingerMode = .auto
    var stylusSeen: Bool = false
    /// The font new boxes of words are set in: an id from `TextFonts`.
    var textFont: String = ""

    /// Eraser radii in page points: small, medium, large.
    static let eraserRadii: [Float] = [5, 10, 20]

    /// Whether a finger touching the page does what the tool in hand does, rather than moving the page.
    var fingerDraws: Bool { fingerMode == .draw || (fingerMode == .auto && !stylusSeen) }

    /// Eraser radius in page points.
    var eraserRadius: Float { Self.eraserRadii[min(max(eraserSizeIndex, 0), Self.eraserRadii.count - 1)] }

    func preset(_ tool: Tool) -> InkPreset? {
        switch tool {
        case .pen: pen
        case .ballpoint: ballpoint
        case .highlighter: highlighter
        case .shape: shape
        case .text: text
        case .arrow: arrow
        case .eraser, .lasso, .hand: nil
        }
    }

    func withPreset(_ tool: Tool, _ preset: InkPreset) -> ToolState {
        var copy = self
        switch tool {
        case .pen: copy.pen = preset
        case .ballpoint: copy.ballpoint = preset
        case .highlighter: copy.highlighter = preset
        case .shape: copy.shape = preset
        case .text: copy.text = preset
        case .arrow: copy.arrow = preset
        case .eraser, .lasso, .hand: break
        }
        return copy
    }

    /// The whole look of what the shape tool or the arrow tool draws next.
    func vectorStyle(_ tool: Tool) -> VectorStyle {
        if tool == .arrow {
            var look = arrowLook
            look.strokeColor = arrow.color
            look.strokeWidth = arrow.size
            return look.sane()
        }
        var look = shapeLook
        look.strokeColor = shape.color
        look.strokeWidth = shape.size
        return look.sane()
    }

    /// The look of one of the two vector tools, changed.
    func withLook(_ tool: Tool, _ change: (VectorStyle) -> VectorStyle) -> ToolState {
        var copy = self
        if tool == .arrow { copy.arrowLook = change(arrowLook) } else { copy.shapeLook = change(shapeLook) }
        return copy
    }

    /// The brush the given tool draws with, or nil for tools that draw nothing. Text is typed, not drawn.
    func brush(_ tool: Tool? = nil) -> BrushSpec? {
        let tool = tool ?? self.tool
        if tool == .text || tool.drawsVectors { return nil }
        guard let preset = preset(tool) else { return nil }
        let kind: BrushKind = switch tool {
        case .pen: .pen
        case .highlighter: .highlighter
        default: .ballpoint
        }
        return BrushSpec(kind: kind, colorArgb: preset.color, size: min(max(preset.size, BrushSpec.minSize), BrushSpec.maxSize))
    }
}

/// Starting colours and widths. Colours are opaque ARGB.
enum Defaults {
    /// Thin, bold and extra bold, in page points.
    static let vectorWidths: [Float] = [1, 2, 4]

    static let inkBlack: UInt32 = 0xFF1C_2120
    static let inkBlue: UInt32 = 0xFF27_479B
    static let inkRed: UInt32 = 0xFFC2_382E
    static let inkGreen: UInt32 = 0xFF1F_7A54
    static let chalkWhite: UInt32 = 0xFFF6_F4EA

    static let inkOrange: UInt32 = 0xFFE2_742B
    static let inkYellow: UInt32 = 0xFFF2_C94C
    static let inkPurple: UInt32 = 0xFF6E_52DF
    static let inkMagenta: UInt32 = 0xFFCF_4A8F
    static let inkGrey: UInt32 = 0xFF92_9292
    static let inkWhite: UInt32 = 0xFFFF_FFFF

    /// The ten inks a pen keeps at hand, in the order the tray shows them:
    /// the warm colours, the cool ones, then grey, black and white.
    private static let inks: [UInt32] = [
        inkRed, inkOrange, inkYellow, inkGreen, inkBlue,
        inkPurple, inkMagenta, inkGrey, inkBlack, inkWhite,
    ]
    private static let blue = 4
    private static let black = 8

    static let pen = InkPreset(colors: inks, colorIndex: black, sizes: [0.6, 1.0, 1.4, 2.0, 2.8, 4.0], sizeIndex: 2)
    static let ballpoint = InkPreset(colors: inks, colorIndex: blue, sizes: [0.4, 0.7, 1.0, 1.4, 2.0, 2.8], sizeIndex: 2)
    static let highlighter = InkPreset(
        colors: [
            0xFFFF_9C7A, 0xFFFF_C25C, 0xFFFF_DF3D, 0xFF8E_E06C, 0xFF7C_C8FF,
            0xFFE7_A3F0, 0xFFFF_93B8, 0xFFB9_C4D0, 0xFFC9_E86A, 0xFF7B_E0C3,
        ],
        colorIndex: 2,
        sizes: [8, 12, 16, 20, 26, 32],
        sizeIndex: 2
    )
    /// Shapes come in three widths, as on a whiteboard: thin, bold and extra bold.
    static let shape = InkPreset(colors: inks, colorIndex: black, sizes: vectorWidths, sizeIndex: 1)
    static let arrow = shape

    /// How new shapes and arrows look at first: sketched by a steady hand, shapes with round corners.
    static let shapeLook = VectorStyle(strokeColor: inkBlack, roughness: 1, roundEdges: true)
    static let arrowLook = VectorStyle(strokeColor: inkBlack, roughness: 1)

    /// The backgrounds a shape can have: none, and five light washes.
    static let backgrounds: [UInt32] = [0, 0xFFFF_C9C9, 0xFFB2_F2BB, 0xFFA5_D8FF, 0xFFFF_EC99, 0xFFD0_BFFF]

    /// Letter sizes in page points: from a small note to a heading.
    static let text = InkPreset(colors: inks, colorIndex: black, sizes: [12, 16, 20, 26, 34, 44], sizeIndex: 1)

    /// The wider palette offered when a colour slot is edited, as rows of five.
    static let palette: [UInt32] = [
        inkBlack, 0xFF55_605C, 0xFF8D_9893, 0xFFC9_D0CB, chalkWhite,
        0xFF7A_1F1A, inkRed, 0xFFE2_674B, 0xFFF0_9A3E, 0xFFF2_C94C,
        0xFF14_523A, inkGreen, 0xFF4F_A56B, 0xFF8E_C26A, 0xFFC6_D96B,
        0xFF16_305F, inkBlue, 0xFF3F_7FC4, 0xFF5F_B3D9, 0xFF8A_D3D0,
        0xFF5A_2A4A, 0xFF9C_3B6B, 0xFFD0_608F, 0xFF8A_5A3C, 0xFFB9_8A5E,
    ]

    /// Palette for highlighters: light, clear colours that multiply well over text.
    static let highlightPalette: [UInt32] = [
        0xFFFF_DF3D, 0xFFFF_C25C, 0xFFFF_9C7A, 0xFFFF_93B8, 0xFFE7_A3F0,
        0xFFC9_E86A, 0xFF8E_E06C, 0xFF7B_E0C3, 0xFF7C_C8FF, 0xFFB9_C4D0,
    ]
}
