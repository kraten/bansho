import BanshoModel
import BanshoPencil
import PencilKit
import UIKit

/// Draws what is on a page, as Android's `PagePainter.drawElement` and
/// `VectorPainter` do: shapes and lines from their sketch with fills,
/// hachure, dashes, heads and opacity; words in their font; stickers from
/// the sticker shelf with their tint; pictures with their erasing; web cards;
/// tables; and the small chain on anything that leads somewhere.
///
/// Every function expects a context set up so that one unit is one page
/// point with the origin at the page's top left, y down. Ink is PencilKit's
/// to draw on the canvas; here it is drawn only where PencilKit's own view
/// is not (a selection being carried, a picture of a page).
@MainActor
final class ElementPainter {
    let pictures: CanvasPictures

    init(pictures: CanvasPictures) {
        self.pictures = pictures
    }

    /// Everything given, in the order given (the stack's, the lowest first).
    /// Ink is drawn only with `ink`, as vectors (`InkPainter`), with Android's highlighter.
    func draw(_ elements: [PageElement], darkPaper: Bool, in context: CGContext, ink: Bool = false) {
        for element in elements {
            if case let .stroke(stroke) = element {
                if ink { InkPainter.draw(stroke, in: context, darkPaper: darkPaper) }
                continue
            }
            draw(element, darkPaper: darkPaper, in: context)
        }
    }

    /// A whole page, as it is printed or pictured: its paper
    /// and the page of the PDF under it, if it has one, then everything on it
    /// in stacking order, ink included. One unit is one page point.
    func drawPage(_ page: SessionPage, elements: [PageElement], in context: CGContext, scale: CGFloat = 1, pixel: CGFloat = 0, pdf: PdfGround? = nil) {
        context.saveGState()
        context.clip(to: CGRect(x: 0, y: 0, width: CGFloat(page.size.width), height: CGFloat(page.size.height)))
        PagePainter.drawBackground(context, size: page.size, paper: page.paper, scale: scale, pixel: pixel, pdf: pdf)
        draw(elements, darkPaper: page.paper.tone.dark, in: context, ink: true)
        context.restoreGState()
    }

    /// One thing that is not ink, on top of whatever is already in the context.
    func draw(_ element: PageElement, darkPaper: Bool, in context: CGContext) {
        context.saveGState()
        context.concatenate(CGAffineTransform(element.transform))
        switch element {
        case .stroke:
            break
        case let .sticker(e):
            // The art is lines and curves, drawn into the sticker's box.
            StickerShelf.shared.art(e.sticker, tint: e.tint)?.draw(in: context, rect: CGRect(x: 0, y: 0, width: CGFloat(e.width), height: CGFloat(e.height)))
        case let .text(e):
            TextLayouts.draw(e, in: context)
        case let .image(e):
            drawPicture(e, in: context)
        case let .vector(e):
            VectorPainter.draw(e, in: context)
        case let .web(e):
            WebCards.draw(e, picture: e.image.flatMap(pictures.image), darkPaper: darkPaper, in: context)
        case let .table(e):
            Tables.draw(e, darkPaper: darkPaper, in: context)
        }
        context.restoreGState()
        // Anything that leads somewhere wears a small chain at its top right. A web card is a link already.
        if element.link != nil, element.web == nil {
            let badge = WebCards.badge(element.bounds)
            WebCards.drawChain(
                context, cx: CGFloat(badge.centerX), cy: CGFloat(badge.centerY), size: CGFloat(WebCards.badgeSize * 0.9),
                colour: darkPaper ? WebCards.linkDark : WebCards.linkLight, halo: true, darkPaper: darkPaper
            )
        }
    }

    /// A picture filling its box, cleared where the eraser has been, or, when
    /// its file is missing, the empty frame it would fill.
    private func drawPicture(_ picture: ImageElement, in context: CGContext) {
        let box = CGRect(x: 0, y: 0, width: CGFloat(picture.width), height: CGFloat(picture.height))
        guard let image = pictures.image(picture.blob) else {
            context.setFillColor(UIColor(argb: 0xFFEC_EEF1).cgColor)
            context.fill(box)
            context.setStrokeColor(UIColor(argb: 0xFFC3_C7D1).cgColor)
            context.setLineWidth(1)
            context.stroke(box)
            return
        }
        if picture.erased.isEmpty {
            CanvasPictures.draw(image, in: box, context: context)
            return
        }
        // The picture on a layer of its own, the eraser's paths cleared out of it, so what is beneath shows.
        context.beginTransparencyLayer(in: box, auxiliaryInfo: nil)
        CanvasPictures.draw(image, in: box, context: context)
        context.setBlendMode(.clear)
        context.setLineCap(.round)
        context.setLineJoin(.round)
        for erasure in picture.erased {
            let points = erasure.points
            context.setLineWidth(CGFloat(erasure.radius * 2))
            context.move(to: CGPoint(x: CGFloat(points[0]), y: CGFloat(points[1])))
            // One point clears a dot: a line of no length, drawn with round ends.
            if erasure.pointCount == 1 { context.addLine(to: CGPoint(x: CGFloat(points[0]), y: CGFloat(points[1]))) }
            for i in 1..<max(erasure.pointCount, 1) where erasure.pointCount > 1 {
                context.addLine(to: CGPoint(x: CGFloat(points[2 * i]), y: CGFloat(points[2 * i + 1])))
            }
            context.strokePath()
        }
        context.endTransparencyLayer()
    }
}

/// Paints shapes and lines, as Android's `VectorPainter`: the fill, the
/// hachure in the fill's colour, the outline (dashed or dotted as styled, a
/// hair wider then), and the heads, all faded together by the opacity.
@MainActor
enum VectorPainter {
    private struct Paths {
        var fill: CGPath?
        var hatches: CGPath?
        var hatchWidth: CGFloat
        var outline: CGPath
        var heads: CGPath?
        var solidHeads: CGPath?
    }

    // The sketch of a shape is worked out once and kept, as Android keeps a VectorItem's paths.
    private static var kept: [VectorElement: Paths] = [:]

    private static func paths(_ element: VectorElement) -> Paths {
        var key = element
        // Where it stands and how it stacks do not change its outline.
        key.id = ""
        key.pageId = ""
        key.z = 0
        key.transform = .identity
        key.link = nil
        if let known = kept[key] { return known }
        let sketch = Sketcher.sketch(element)
        let made = Paths(
            fill: sketch.fill.map(cgPath),
            hatches: sketch.hatches.map(cgPath),
            hatchWidth: CGFloat(sketch.hatchWidth),
            outline: cgPath(sketch.outline),
            heads: sketch.heads.map(cgPath),
            solidHeads: sketch.solidHeads.map(cgPath)
        )
        if kept.count > 600 { kept.removeAll(keepingCapacity: true) }
        kept[key] = made
        return made
    }

    /// The model's path as Core Graphics draws it.
    static func cgPath(_ sketch: SketchPath) -> CGPath {
        let path = CGMutablePath()
        sketch.forEach(
            move: { x, y in path.move(to: CGPoint(x: CGFloat(x), y: CGFloat(y))) },
            line: { x, y in path.addLine(to: CGPoint(x: CGFloat(x), y: CGFloat(y))) },
            cubic: { x1, y1, x2, y2, x, y in
                path.addCurve(
                    to: CGPoint(x: CGFloat(x), y: CGFloat(y)),
                    control1: CGPoint(x: CGFloat(x1), y: CGFloat(y1)),
                    control2: CGPoint(x: CGFloat(x2), y: CGFloat(y2))
                )
            },
            close: { path.closeSubpath() }
        )
        return path
    }

    /// Draws `element` in its own space: the caller has already applied its transform.
    static func draw(_ element: VectorElement, in context: CGContext) {
        let style = element.style
        let made = paths(element)
        context.saveGState()
        let faded = style.opacity < 100
        if faded {
            context.setAlpha(CGFloat(style.opacity) / 100)
            context.beginTransparencyLayer(auxiliaryInfo: nil)
        }
        context.setLineCap(.round)
        context.setLineJoin(.round)
        if let fill = made.fill {
            context.setFillColor(UIColor(argb: style.fillColor).cgColor)
            context.addPath(fill)
            context.fillPath()
        }
        if let hatches = made.hatches {
            context.setStrokeColor(UIColor(argb: style.fillColor).cgColor)
            context.setLineWidth(made.hatchWidth)
            context.addPath(hatches)
            context.strokePath()
        }
        let stroke = UIColor(argb: style.strokeColor).cgColor
        let width = CGFloat(style.strokeStyle == .solid ? style.strokeWidth : style.strokeWidth + 0.5)
        context.setStrokeColor(stroke)
        context.setLineWidth(width)
        switch style.strokeStyle {
        case .solid: context.setLineDash(phase: 0, lengths: [])
        case .dashed: context.setLineDash(phase: 0, lengths: [8, 8 + width])
        case .dotted: context.setLineDash(phase: 0, lengths: [0.01, 5 + width * 1.5])
        }
        context.addPath(made.outline)
        context.strokePath()
        context.setLineDash(phase: 0, lengths: [])
        if let solid = made.solidHeads {
            context.setFillColor(stroke)
            context.addPath(solid)
            context.fillPath()
        }
        if let heads = made.heads {
            context.setLineWidth(CGFloat(style.strokeWidth))
            context.addPath(heads)
            context.strokePath()
        }
        if faded { context.endTransparencyLayer() }
        context.restoreGState()
    }
}

/// Ink drawn as a picture by PencilKit, for a selection carried over
/// everything: it looks as the ink it was lifted from.
@MainActor
enum InkPictures {
    /// The strokes as PencilKit draws them, on paper, in the light: a pen's
    /// colours are the user's content, whatever the system's appearance.
    static func image(_ strokes: [StrokeElement], area: CGRect, scale: CGFloat) -> UIImage? {
        if strokes.isEmpty || area.isEmpty { return nil }
        let drawing = PKDrawing(strokes: strokes.map { PencilStrokes.stroke(from: $0) })
        var image: UIImage?
        UITraitCollection(userInterfaceStyle: .light).performAsCurrent {
            image = drawing.image(from: area, scale: scale)
        }
        return image
    }
}
