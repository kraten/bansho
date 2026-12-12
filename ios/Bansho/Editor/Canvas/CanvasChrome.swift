import BanshoModel
import UIKit

/// What the canvas draws over the whole surface, in view points, as
/// Android's `InkCanvasView.Surface` draws it after the pages: a selection
/// being carried, its frame and handles, the guides a resize settles on, the
/// table whose cell is being typed in and the frame round the box being typed
/// in, the lasso, the shape being drawn, and the ring that follows the pen.
final class CanvasChromeView: UIView {
    weak var canvas: EditorCanvasView?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = .clear
        isUserInteractionEnabled = false
        contentMode = .redraw
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func draw(_ rect: CGRect) {
        guard let canvas, let context = UIGraphicsGetCurrentContext() else { return }
        canvas.drawChrome(in: context)
    }
}

extension EditorCanvasView {
    static let overlayOnLight: UInt32 = 0xFF1B_1C20
    static let overlayOnDark: UInt32 = 0xFFF4_F4F6

    /// Something about the chrome changed: it is drawn again, and the bar is told where the selection now is.
    func chromeChanged() {
        chrome.setNeedsDisplay()
        followSelection()
    }

    private func overlayColor(_ pageIndex: Int) -> UInt32 {
        session.pages[safe: pageIndex]?.paper.tone.dark == true ? Self.overlayOnDark : Self.overlayOnLight
    }

    func drawChrome(in context: CGContext) {
        drawSelection(context)
        drawTypingTable(context)
        drawTypingFrame(context)
        drawLasso(context)
        drawShapePreview(context)
        drawCursor(context)
    }

    private func drawSelection(_ context: CGContext) {
        guard let selected = selection, let index = selectionPageIndex(selected), let page = session.pages[safe: index] else { return }
        let dark = page.paper.tone.dark
        // While it is carried, the selection is lifted off the page and drawn here, over everything.
        if !hiddenIds.isEmpty, typing == nil {
            context.saveGState()
            let toView = pageToView(index)
            let pageRect = CGRect(x: 0, y: 0, width: CGFloat(page.size.width), height: CGFloat(page.size.height)).applying(toView)
            context.clip(to: pageRect)
            context.concatenate(toView)
            context.concatenate(CGAffineTransform(selectionDelta))
            if let ink = liftedInk {
                ink.image.draw(in: ink.area)
            }
            painter.draw(selected.elements.filter { !$0.isStroke }, darkPaper: dark, in: context)
            context.restoreGState()
        }
        let turning = mode == .rotateSelection
        SelectionChrome.draw(
            context,
            frame: selectionViewFrame(selected),
            color: overlayColor(index),
            darkPaper: dark,
            turning: turning,
            resizable: loneLine(selected) == nil,
            sides: loneWords(selected) != nil && !turning
        )
        if mode == .scaleSelection || mode == .textWidth { drawSnapGuides(context, index) }
        // A lone line also shows its ends and its middle, to stretch it and bend it by.
        let handles = lineHandlesInView(selected)
        if !handles.isEmpty, ![.moveSelection, .rotateSelection, .scaleSelection].contains(mode) {
            SelectionChrome.drawPoints(context, points: handles, color: overlayColor(index), darkPaper: dark)
        }
    }

    /// Where a resize has settled: a line across the page at the edge or
    /// margin it landed on, a dashed frame round the thing whose size it
    /// took, or the letter size a box of words now has.
    private func drawSnapGuides(_ context: CGContext, _ index: Int) {
        guard let page = session.pages[safe: index] else { return }
        let colour = UIColor(argb: overlayColor(index)).cgColor
        context.saveGState()
        context.setStrokeColor(colour)
        context.setLineWidth(1)
        context.setLineCap(.round)
        if let x = snap.guideX {
            context.move(to: viewPoint(page: index, x, 0))
            context.addLine(to: viewPoint(page: index, x, page.size.height))
            context.strokePath()
        }
        if let y = snap.guideY {
            context.move(to: viewPoint(page: index, 0, y))
            context.addLine(to: viewPoint(page: index, page.size.width, y))
            context.strokePath()
        }
        if let box = snap.sameAs {
            let a = viewPoint(page: index, box.left, box.top)
            let b = viewPoint(page: index, box.right, box.bottom)
            context.setLineDash(phase: 0, lengths: [7, 5])
            context.addPath(CGPath(roundedRect: CGRect(x: a.x, y: a.y, width: b.x - a.x, height: b.y - a.y), cornerWidth: 4, cornerHeight: 4, transform: nil))
            context.strokePath()
            context.setLineDash(phase: 0, lengths: [])
        }
        if let text = snap.label {
            // The size just past the corner being dragged, in a small dark tag.
            let corner = viewPoint(page: index, snap.labelX, snap.labelY)
            let x = corner.x + 14
            let y = corner.y + 14
            let font = UIFont.systemFont(ofSize: 12)
            let line = CanvasTextLine.make(text, font: font, color: .white)
            let height: CGFloat = 24
            let width = line.width + 16
            context.setFillColor(UIColor(argb: 0xE620_2124).cgColor)
            context.addPath(CGPath(roundedRect: CGRect(x: x, y: y, width: width, height: height), cornerWidth: height / 2, cornerHeight: height / 2, transform: nil))
            context.fillPath()
            line.draw(in: context, x: x + 8, baseline: y + height / 2 + (font.ascender + font.descender) / 2)
        }
        context.restoreGState()
    }

    /// While a table's cell is typed in, the table itself, its other words in place and that cell's left to the field.
    private func drawTypingTable(_ context: CGContext) {
        guard let now = typing, let cell = now.cell, let index = session.indexOf(now.pageId), let page = session.pages[safe: index] else { return }
        let current = session.elements(now.pageId).first { $0.id == cell.table.id }?.table ?? cell.table
        context.saveGState()
        context.concatenate(pageToView(index))
        context.concatenate(CGAffineTransform(current.transform))
        Tables.draw(current, darkPaper: page.paper.tone.dark, in: context, hiddenCell: (cell.row, cell.column))
        context.restoreGState()
    }

    /// A dashed frame round the box being typed in, a little away from the words, turned with them.
    private func drawTypingFrame(_ context: CGContext) {
        guard let now = typing, let index = session.indexOf(now.pageId) else { return }
        let field = now.field
        let room = Self.typingFrame
        let scale = surface.zoomScale * CGFloat(now.origin.scaleFactor)
        let width = field.bounds.width * scale
        let height = field.bounds.height * scale
        let corner = field.layer.position
        context.saveGState()
        context.translateBy(x: corner.x, y: corner.y)
        context.rotate(by: CGFloat(atan2(now.origin.b, now.origin.a)))
        context.setStrokeColor(UIColor(argb: overlayColor(index)).cgColor)
        context.setLineWidth(1.5)
        context.setLineDash(phase: 0, lengths: [7, 5])
        context.addPath(CGPath(roundedRect: CGRect(x: -room, y: -room, width: width + room * 2, height: height + room * 2), cornerWidth: 4, cornerHeight: 4, transform: nil))
        context.strokePath()
        context.restoreGState()
    }

    private func drawLasso(_ context: CGContext) {
        guard mode == .lasso, lasso.count >= 2 else { return }
        context.saveGState()
        for (i, point) in lasso.enumerated() {
            let view = viewPoint(page: gesturePage, point.0, point.1)
            if i == 0 { context.move(to: view) } else { context.addLine(to: view) }
        }
        context.setStrokeColor(UIColor(argb: overlayColor(gesturePage)).cgColor)
        context.setLineWidth(1.5)
        context.setLineDash(phase: 0, lengths: [7, 5])
        context.setLineCap(.round)
        context.setLineJoin(.round)
        context.strokePath()
        context.restoreGState()
    }

    /// The shape or line being dragged out, drawn as it will be.
    private func drawShapePreview(_ context: CGContext) {
        guard mode == .shape, let page = session.pages[safe: gesturePage],
              let draft = shapeDraft(pageId: page.id, id: "draft", z: 0) else { return }
        context.saveGState()
        context.concatenate(pageToView(gesturePage))
        context.concatenate(CGAffineTransform(draft.transform))
        VectorPainter.draw(draft, in: context)
        context.restoreGState()
    }

    /// The ring that follows the pen, or shows the reach of the eraser.
    private func drawCursor(_ context: CGContext) {
        guard let cursor else { return }
        let page = pageIndex(at: cursor.point)
        let onDark = page.map { session.pages[$0].paper.tone.dark } ?? true
        let ink = onDark ? Self.overlayOnDark : Self.overlayOnLight
        let ring = CGRect(x: cursor.point.x - cursor.radius, y: cursor.point.y - cursor.radius, width: cursor.radius * 2, height: cursor.radius * 2)
        context.saveGState()
        if cursor.eraser {
            context.setFillColor(UIColor(argb: (ink & 0x00FF_FFFF) | 0x1F00_0000).cgColor)
            context.fillEllipse(in: ring)
        }
        context.setStrokeColor(UIColor(argb: ink).cgColor)
        context.setLineWidth(1.25)
        context.strokeEllipse(in: ring)
        context.restoreGState()
    }
}
