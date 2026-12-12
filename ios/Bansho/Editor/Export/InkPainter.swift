import BanshoModel
import BanshoPencil
import UIKit

/// Draws saved ink as vectors into any Core Graphics context: a PDF page, a
/// thumbnail, the top of a page on a library card. The screen draws ink with
/// PencilKit; this follows the same widths (`PencilStrokes.pointWidth`), so a
/// stroke is as thick in a PDF as on the page, and keeps it sharp at any zoom,
/// as Android's export does.
///
/// A highlighter is Android's: its colour at 38% and, on light paper,
/// multiplied into what is beneath it, so words under it stay dark.
enum InkPainter {
    /// Android's `InkBrushes.HIGHLIGHT_ALPHA`.
    static let highlightAlpha: CGFloat = 0.38

    /// Draws strokes in their stacking order, in page points.
    static func draw(_ strokes: [StrokeElement], in context: CGContext, darkPaper: Bool) {
        for stroke in strokes.sorted(by: { $0.z < $1.z }) { draw(stroke, in: context, darkPaper: darkPaper) }
    }

    static func draw(_ stroke: StrokeElement, in context: CGContext, darkPaper: Bool) {
        let points = stroke.points
        guard points.count > 0 else { return }
        let brush = stroke.brush
        context.saveGState()
        let t = stroke.transform
        context.concatenate(CGAffineTransform(a: CGFloat(t.a), b: CGFloat(t.b), c: CGFloat(t.c), d: CGFloat(t.d), tx: CGFloat(t.e), ty: CGFloat(t.f)))
        let colour = UIColor(argb: brush.colorArgb | 0xFF00_0000)
        context.setLineCap(.round)
        context.setLineJoin(.round)
        if brush.kind == .highlighter {
            // One stroke is an even wash however it crosses itself: drawn whole in a layer, then laid down once.
            if !darkPaper { context.setBlendMode(.multiply) }
            context.setAlpha(highlightAlpha)
            context.beginTransparencyLayer(auxiliaryInfo: nil)
            context.setStrokeColor(colour.cgColor)
            context.setLineWidth(CGFloat(brush.size))
            context.addPath(polyline(points))
            context.strokePath()
            context.endTransparencyLayer()
        } else if brush.kind == .pen, let pressure = points.pressure {
            // Width follows the pressure, from point to point.
            context.setStrokeColor(colour.cgColor)
            for i in 0..<points.count {
                let width = PencilStrokes.pointWidth(kind: .pen, size: brush.size, pressure: pressure[i])
                let here = CGPoint(x: CGFloat(points.x[i]), y: CGFloat(points.y[i]))
                let before = i > 0 ? CGPoint(x: CGFloat(points.x[i - 1]), y: CGFloat(points.y[i - 1])) : here
                context.setLineWidth(width)
                context.move(to: before)
                context.addLine(to: here)
                context.strokePath()
            }
        } else {
            context.setStrokeColor(colour.cgColor)
            context.setLineWidth(PencilStrokes.pointWidth(kind: brush.kind, size: brush.size, pressure: nil))
            context.addPath(polyline(points))
            context.strokePath()
        }
        context.restoreGState()
    }

    private static func polyline(_ points: StrokePoints) -> CGPath {
        let path = CGMutablePath()
        path.move(to: CGPoint(x: CGFloat(points.x[0]), y: CGFloat(points.y[0])))
        if points.count == 1 {
            // A dot: a line of no length, which the round cap makes round.
            path.addLine(to: CGPoint(x: CGFloat(points.x[0]), y: CGFloat(points.y[0])))
        }
        for i in 1..<max(points.count, 1) {
            path.addLine(to: CGPoint(x: CGFloat(points.x[i]), y: CGFloat(points.y[i])))
        }
        return path
    }
}
