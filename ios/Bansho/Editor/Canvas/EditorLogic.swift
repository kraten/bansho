import BanshoModel
import Foundation

// The canvas's logic that needs no drawing: what each kind of thing on a
// page is, how shapes and words are restyled, what the shape tools make of a
// drag, and which things lie over the ink. Kept apart from UIKit so it is
// tested on the Mac with the session (`ios/EditorTests`).

extension PageElement {
    /// Ink of the highlighter, which is see-through and multiplied into what is beneath it.
    var isHighlighter: Bool {
        if case let .stroke(stroke) = self { return stroke.brush.kind == .highlighter }
        return false
    }

    /// Handwriting: a stroke that was not drawn as a shape. Left to the lasso:
    /// no other tool picks it up, and it is never a target to snap to.
    var isHandwriting: Bool {
        if case let .stroke(stroke) = self { return stroke.shape == nil }
        return false
    }

    var isStroke: Bool {
        if case .stroke = self { return true }
        return false
    }

    var vector: VectorElement? { if case let .vector(e) = self { e } else { nil } }
    var text: TextElement? { if case let .text(e) = self { e } else { nil } }
    var table: TableElement? { if case let .table(e) = self { e } else { nil } }
    var image: ImageElement? { if case let .image(e) = self { e } else { nil } }
    var web: WebElement? { if case let .web(e) = self { e } else { nil } }
    var sticker: StickerElement? { if case let .sticker(e) = self { e } else { nil } }
    var stroke: StrokeElement? { if case let .stroke(e) = self { e } else { nil } }

}

/// An affine transform taken apart: its turn and its move, without its enlargement.
enum Placement {
    /// The turn of `transform` and its move, with no enlargement: what a box
    /// that took the enlargement into its own size is left placed by. Adding
    /// zero turns a negative zero into zero, so an upright thing's transform is a plain move.
    static func upright(_ transform: Affine) -> Affine {
        let angle = atan2(transform.b, transform.a)
        return Affine(a: cos(angle) + 0, b: sin(angle) + 0, c: -sin(angle) + 0, d: cos(angle) + 0, e: transform.e, f: transform.f)
    }

    /// How much `transform` enlarges along its first axis and along its second.
    static func stretch(_ transform: Affine) -> (x: Float, y: Float) {
        (hypotf(transform.a, transform.b), hypotf(transform.c, transform.d))
    }
}

/// Shapes and lines moved, turned or enlarged: Android's `VectorItem.reshaped`.
enum VectorShapes {
    /// `element` placed by `transform`, its enlargement moved into its size.
    static func reshaped(_ element: VectorElement, _ transform: Affine) -> VectorElement {
        let (sx, sy) = Placement.stretch(transform)
        var out = element
        out.transform = Placement.upright(transform)
        if sx == 0 || sy == 0 { return out }
        if element.kind.isBox {
            out.width = (element.width * sx).clamped(VectorElement.minSide, VectorElement.maxSide)
            out.height = (element.height * sy).clamped(VectorElement.minSide, VectorElement.maxSide)
        } else {
            out.points = element.points.enumerated().map { i, value in value * (i % 2 == 0 ? sx : sy) }
        }
        return out
    }
}

extension Comparable {
    /// The value kept between `low` and `high`, as Kotlin's `coerceIn`.
    func clamped(_ low: Self, _ high: Self) -> Self { self < low ? low : (self > high ? high : self) }
}

extension SelectionLook {
    /// The look of the shapes and lines among a selection, or nil when there are none.
    static func of(_ shapes: [VectorElement]) -> SelectionLook? {
        guard let first = shapes.first else { return nil }
        let lines = shapes.filter { $0.kind == .line }
        let boxes = shapes.filter { $0.kind.isBox }
        func single<T: Hashable>(_ values: [T]) -> T? { Set(values).count == 1 ? values.first : nil }
        return SelectionLook(
            style: first.style,
            lines: !lines.isEmpty,
            boxes: !boxes.isEmpty,
            roundable: boxes.contains { $0.kind != .ellipse },
            kind: lines.isEmpty ? single(boxes.map(\.kind)) : nil,
            lineType: boxes.isEmpty ? single(lines.map(\.lineType)) : nil,
            startHead: single(lines.map(\.startHead)),
            endHead: single(lines.map(\.endHead))
        )
    }
}

extension VectorElement {
    /// The shape or line with one change made, Android's `restyled`. A change
    /// that does not apply to it (a background to a line, a head to a shape)
    /// leaves it as it is.
    func restyled(_ edit: StyleEdit) -> VectorElement {
        func look(_ change: (inout VectorStyle) -> Void) -> VectorElement {
            var out = self
            change(&out.style)
            out.style = out.style.sane()
            return out
        }
        let line = kind == .line
        var out = self
        switch edit {
        case let .stroke(argb): return look { $0.strokeColor = argb }
        case let .background(argb): return line ? self : look { $0.fillColor = argb }
        case let .fill(fill): return line ? self : look { $0.fillStyle = fill }
        case let .width(width): return look { $0.strokeWidth = width }
        case let .line(style): return look { $0.strokeStyle = style }
        case let .sloppiness(roughness): return look { $0.roughness = roughness }
        case let .edges(round): return line || kind == .ellipse ? self : look { $0.roundEdges = round }
        case let .opacity(opacity): return look { $0.opacity = opacity }
        case let .startHead(head):
            if line { out.startHead = head }
            return out
        case let .endHead(head):
            if line { out.endHead = head }
            return out
        case let .kind(kind):
            if line || !kind.isBox { return self }
            out.kind = kind
            return out
        case let .type(type):
            return !line || type == lineType ? self : retyped(type)
        }
    }

    /// The line as another kind, between the same two ends: straight drops its
    /// bends; curved bows gently, as a new curved line does, unless it already
    /// runs through a middle point; elbowed turns its own right angles.
    private func retyped(_ type: LineType) -> VectorElement {
        let n = pointCount
        guard n >= 2 else { return self }
        let x0 = points[0], y0 = points[1], x1 = points[2 * n - 2], y1 = points[2 * n - 1]
        var out = self
        out.lineType = type
        switch type {
        case .straight, .elbow:
            out.points = [x0, y0, x1, y1]
        case .curved:
            if n < 3 {
                let (mx, my) = VectorDrafts.bowedMiddle(x0, y0, x1, y1)
                out.points = [x0, y0, mx, my, x1, y1]
            }
        }
        return out
    }
}

/// What the shape tool and the arrow tool make of a drag across a page, Android's `VectorDrafts`.
enum VectorDrafts {
    /// How far a new curved line bows from straight, as a share of its length.
    private static let curveBow: Float = 0.2

    /// The shape or line for a drag from (`x0`, `y0`) to (`x1`, `y1`), in page
    /// points, as `tool` is set in `tools`. A shape fills the box the drag
    /// spans; a line runs from where the drag began to where it is.
    static func drag(_ tools: ToolState, tool: Tool, id: String, pageId: String, z: Int64, seed: Int32, _ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float) -> VectorElement {
        let style = tools.vectorStyle(tool)
        let line = tool == .arrow || tools.shapeKind == .line || tools.shapeKind == .arrow
        if line {
            let type: LineType
            let start: LineHead
            let end: LineHead
            if tool == .arrow {
                (type, start, end) = (tools.arrowType, tools.arrowStart, tools.arrowEnd)
            } else if tools.shapeKind == .arrow {
                (type, start, end) = (.straight, .none, .arrow)
            } else {
                (type, start, end) = (.straight, .none, .none)
            }
            let dx = x1 - x0
            let dy = y1 - y0
            let points: [Float]
            if type == .curved {
                // A curved line starts out gently bowed, to the left of the way it was drawn; its middle can be pulled further.
                let (mx, my) = bowedMiddle(0, 0, dx, dy)
                points = [0, 0, mx, my, dx, dy]
            } else {
                points = [0, 0, dx, dy]
            }
            return VectorElement(
                id: id, pageId: pageId, z: z, kind: .line, style: style, seed: seed, points: points,
                lineType: type, startHead: start, endHead: end, transform: Affine.translation(x0, y0)
            )
        }
        let kind: VectorKind = switch tools.shapeKind {
        case .ellipse: .ellipse
        case .triangle: .triangle
        case .diamond: .diamond
        default: .rectangle
        }
        return VectorElement(
            id: id, pageId: pageId, z: z, kind: kind, style: style, seed: seed,
            width: max(abs(x1 - x0), VectorElement.minSide),
            height: max(abs(y1 - y0), VectorElement.minSide),
            transform: Affine.translation(min(x0, x1), min(y0, y1))
        )
    }

    /// The middle point of a gentle bow from (`x0`, `y0`) to (`x1`, `y1`), to the left of the way it runs.
    static func bowedMiddle(_ x0: Float, _ y0: Float, _ x1: Float, _ y1: Float) -> (Float, Float) {
        let dx = x1 - x0
        let dy = y1 - y0
        let length = max(hypotf(dx, dy), 1e-3)
        let bow = length * curveBow
        return (x0 + dx / 2 + dy / length * bow, y0 + dy / 2 - dx / length * bow)
    }
}

/// Changes to how boxes of words are set, Android's `TextElement.edited`.
extension TextElement {
    /// The box of words with one change made; its size is fitted to the words again by whoever draws it.
    func edited(_ edit: WordsEdit) -> TextElement {
        var out = self
        switch edit {
        case let .font(id): out.font = id
        case let .size(points): out.fontSize = points.clamped(TextElement.minFontSize, TextElement.maxFontSize)
        case let .bold(on): out.look.bold = on
        case let .italic(on): out.look.italic = on
        case let .underline(on): out.look.underline = on
        case let .strike(on): out.look.strike = on
        case let .align(align): out.look.align = align
        }
        return out
    }
}

/// PencilKit draws every stroke on one layer, over or under everything
/// else on a page; Android draws each thing in its own place in the stack.
/// This picks, for each thing that is not ink, the side of the ink layer
/// that shows the stack truly where it matters: where the thing overlaps ink.
enum InkLayers {
    /// The things drawn over the ink: those put on the page over ink already
    /// written there, with no ink written over them since, and nothing above
    /// them in the stack that overlaps them and has to stay beneath the ink.
    /// Everything else, and everything `demoted` (touched by a pen writing
    /// now), lies beneath it. `elements` are in stacking order, the lowest first.
    static func over(_ elements: [PageElement], hidden: Set<String> = [], demoted: Set<String> = []) -> Set<String> {
        let strokes = elements.compactMap(\.stroke).filter { !hidden.contains($0.id) }
        if strokes.isEmpty { return [] }
        let inkBoxes = strokes.map { ($0.z, $0.bounds) }
        var under: [Bounds] = []
        var over: Set<String> = []
        for element in elements.reversed() where !element.isStroke && !hidden.contains(element.id) {
            let box = element.bounds
            let inkAbove = inkBoxes.contains { $0.0 > element.z && $0.1.intersects(box) }
            let inkBelow = inkBoxes.contains { $0.0 <= element.z && $0.1.intersects(box) }
            let pinnedAbove = under.contains { $0.intersects(box) }
            if inkAbove || pinnedAbove || !inkBelow || demoted.contains(element.id) {
                under.append(box)
            } else {
                over.insert(element.id)
            }
        }
        return over
    }
}
