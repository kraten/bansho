import UIKit

/// What is drawn round a selection, in view points, as Android's
/// `SelectionChrome` draws it in dp: a dashed box turned with what it holds, a
/// resize handle on its bottom-right corner, and a turning knob on a short
/// stalk above the middle of its top edge. While it turns, the angle stands
/// above the knob. A box of words has a handle in the middle of each side to
/// set its width by; a lone line shows round handles at its ends and middle.
enum SelectionChrome {
    static let handleSize: CGFloat = 12
    /// The side handles of a box of words: this wide and this tall.
    static let sideWidth: CGFloat = 8
    static let sideLength: CGFloat = 22
    static let handleReach: CGFloat = 22
    /// A line's end and middle handles.
    static let pointRadius: CGFloat = 8
    /// The turning knob's radius, and how far above the box's top edge its centre stands.
    static let knobRadius: CGFloat = 13
    static let knobOffset: CGFloat = 30
    /// How far past the frame the reach goes.
    static let reachRoom: CGFloat = 10

    private static let arrowShare: CGFloat = 0.45
    private static let arrowStart: CGFloat = -30
    private static let arrowSweep: CGFloat = 250
    private static let headLength: CGFloat = 0.62
    private static let headWing: CGFloat = 0.5
    static let knobOnLight: UInt32 = 0xFFFF_FFFF
    static let knobOnDark: UInt32 = 0xFF26_302C

    /// - Parameters:
    ///   - resizable: draws the resize handle; a lone line is sized by its ends instead.
    ///   - sides: draws a handle in the middle of the left and right sides, to set a box of words' width by.
    static func draw(_ context: CGContext, frame: SelectionFrame, color: UInt32, darkPaper: Bool, turning: Bool, resizable: Bool = true, sides: Bool = false) {
        let ink = UIColor(argb: color).cgColor
        context.saveGState()
        context.setStrokeColor(ink)
        context.setLineWidth(1.5)
        context.setLineDash(phase: 0, lengths: [7, 5])
        for (i, corner) in SelectionFrame.corners.enumerated() {
            let point = CGPoint(x: CGFloat(frame.pointX(corner.0 * frame.halfW, corner.1 * frame.halfH)), y: CGFloat(frame.pointY(corner.0 * frame.halfW, corner.1 * frame.halfH)))
            if i == 0 { context.move(to: point) } else { context.addLine(to: point) }
        }
        context.closePath()
        context.strokePath()
        context.setLineDash(phase: 0, lengths: [])

        let degrees = CGFloat(frame.angle)
        // The resize handle, square to the box.
        if resizable {
            let half = handleSize / 2
            let x = CGFloat(frame.pointX(frame.halfW, frame.halfH))
            let y = CGFloat(frame.pointY(frame.halfW, frame.halfH))
            context.saveGState()
            context.translateBy(x: x, y: y)
            context.rotate(by: degrees)
            context.setFillColor(ink)
            context.fill(CGRect(x: -half, y: -half, width: half * 2, height: half * 2))
            context.restoreGState()
        }

        // The side handles: short upright bars with round ends, set on the middle of each side.
        if sides {
            let halfW = sideWidth / 2
            let halfH = sideLength / 2
            for side: Float in [-1, 1] {
                let x = CGFloat(frame.pointX(side * frame.halfW, 0))
                let y = CGFloat(frame.pointY(side * frame.halfW, 0))
                context.saveGState()
                context.translateBy(x: x, y: y)
                context.rotate(by: degrees)
                let bar = CGPath(roundedRect: CGRect(x: -halfW, y: -halfH, width: halfW * 2, height: halfH * 2), cornerWidth: halfW, cornerHeight: halfW, transform: nil)
                context.setFillColor(UIColor(argb: darkPaper ? knobOnDark : knobOnLight).cgColor)
                context.addPath(bar)
                context.fillPath()
                context.setStrokeColor(ink)
                context.setLineWidth(1.5)
                context.addPath(bar)
                context.strokePath()
                context.restoreGState()
            }
        }

        drawKnob(context, frame: frame, color: color, darkPaper: darkPaper)
        if turning { drawAngle(context, frame: frame, color: color, darkPaper: darkPaper) }
        context.restoreGState()
    }

    private static func drawKnob(_ context: CGContext, frame: SelectionFrame, color: UInt32, darkPaper: Bool) {
        let ink = UIColor(argb: color).cgColor
        let knob = knob(frame)
        let radius = knobRadius
        let edge = CGPoint(x: CGFloat(frame.pointX(0, -frame.halfH)), y: CGFloat(frame.pointY(0, -frame.halfH)))
        let stalk = max(hypot(knob.x - edge.x, knob.y - edge.y), 1)
        context.setStrokeColor(ink)
        context.setLineWidth(1.5)
        context.setLineCap(.round)
        context.move(to: edge)
        context.addLine(to: CGPoint(x: knob.x - (knob.x - edge.x) / stalk * radius, y: knob.y - (knob.y - edge.y) / stalk * radius))
        context.strokePath()
        let ring = CGRect(x: knob.x - radius, y: knob.y - radius, width: radius * 2, height: radius * 2)
        context.setFillColor(UIColor(argb: darkPaper ? knobOnDark : knobOnLight).cgColor)
        context.fillEllipse(in: ring)
        context.strokeEllipse(in: ring)

        // Inside, an arrow going clockwise most of the way round: turn me. It is drawn about
        // the knob's centre and turned with the box, so it reads the same at any angle.
        context.saveGState()
        context.translateBy(x: knob.x, y: knob.y)
        context.rotate(by: CGFloat(frame.angle))
        let round = radius * arrowShare
        let start = arrowStart * .pi / 180
        let end = (arrowStart + arrowSweep) * .pi / 180
        context.addArc(center: .zero, radius: round, startAngle: start, endAngle: end, clockwise: false)
        context.strokePath()
        let endX = round * cos(end)
        let endY = round * sin(end)
        // Going clockwise, the arc leaves its end along (tx, ty); (nx, ny) points out from the centre.
        let tx = -sin(end)
        let ty = cos(end)
        let nx = cos(end)
        let ny = sin(end)
        let length = round * headLength
        let wing = round * headWing
        context.move(to: CGPoint(x: endX + tx * length, y: endY + ty * length))
        context.addLine(to: CGPoint(x: endX - tx * length * 0.25 + nx * wing, y: endY - ty * length * 0.25 + ny * wing))
        context.addLine(to: CGPoint(x: endX - tx * length * 0.25 - nx * wing, y: endY - ty * length * 0.25 - ny * wing))
        context.closePath()
        context.setFillColor(ink)
        context.fillPath()
        context.restoreGState()
        context.setLineCap(.butt)
    }

    /// The handles of a lone line: round, white, ringed, where its ends and its middle are.
    static func drawPoints(_ context: CGContext, points: [CGPoint], color: UInt32, darkPaper: Bool) {
        context.saveGState()
        context.setFillColor(UIColor(argb: darkPaper ? knobOnDark : knobOnLight).cgColor)
        context.setStrokeColor(UIColor(argb: color).cgColor)
        context.setLineWidth(1.5)
        for point in points {
            let ring = CGRect(x: point.x - pointRadius, y: point.y - pointRadius, width: pointRadius * 2, height: pointRadius * 2)
            context.fillEllipse(in: ring)
            context.strokeEllipse(in: ring)
        }
        context.restoreGState()
    }

    /// How far the selection has turned, in degrees, in a small label above the knob.
    private static func drawAngle(_ context: CGContext, frame: SelectionFrame, color: UInt32, darkPaper: Bool) {
        let font = UIFont.systemFont(ofSize: 13, weight: .semibold)
        let line = CanvasTextLine.make("\(frame.degrees)\u{00B0}", font: font, color: UIColor(argb: color))
        let knob = knob(frame)
        let width = line.width + 18
        let height: CGFloat = 24
        let centreY = knob.y - knobRadius - 10 - height / 2
        let box = CGRect(x: knob.x - width / 2, y: centreY - height / 2, width: width, height: height)
        let pill = CGPath(roundedRect: box, cornerWidth: height / 2, cornerHeight: height / 2, transform: nil)
        context.setFillColor(UIColor(argb: darkPaper ? knobOnDark : knobOnLight).cgColor)
        context.addPath(pill)
        context.fillPath()
        context.setStrokeColor(UIColor(argb: color).cgColor)
        context.setLineWidth(1)
        context.addPath(pill)
        context.strokePath()
        line.draw(in: context, x: knob.x - line.width / 2, baseline: centreY + (font.ascender + font.descender) / 2)
    }

    /// Where the turning knob stands: above the middle of the box's top edge, turned with the box.
    static func knob(_ frame: SelectionFrame) -> CGPoint {
        let along = -frame.halfH - Float(knobOffset)
        return CGPoint(x: CGFloat(frame.pointX(0, along)), y: CGFloat(frame.pointY(0, along)))
    }

    static func onKnob(_ frame: SelectionFrame, _ x: CGFloat, _ y: CGFloat) -> Bool {
        let knob = knob(frame)
        return hypot(x - knob.x, y - knob.y) <= handleReach
    }

    /// Which side handle of a box of words (`x`, `y`) is on: -1 the left, 1 the right, 0 neither.
    static func onSide(_ frame: SelectionFrame, _ x: CGFloat, _ y: CGFloat) -> Int {
        for side: Float in [1, -1] {
            let hx = CGFloat(frame.pointX(side * frame.halfW, 0))
            let hy = CGFloat(frame.pointY(side * frame.halfW, 0))
            if hypot(x - hx, y - hy) <= handleReach { return Int(side) }
        }
        return 0
    }

    /// On the resize handle, at the box's bottom-right corner.
    static func onHandle(_ frame: SelectionFrame, _ x: CGFloat, _ y: CGFloat) -> Bool {
        abs(x - CGFloat(frame.pointX(frame.halfW, frame.halfH))) <= handleReach &&
            abs(y - CGFloat(frame.pointY(frame.halfW, frame.halfH))) <= handleReach
    }

    /// The upright box that holds the frame, its handles and its knob, with
    /// a little room round them: what the editor's bar keeps clear of.
    static func reach(_ frame: SelectionFrame) -> CGRect {
        var left = CGFloat.greatestFiniteMagnitude
        var top = CGFloat.greatestFiniteMagnitude
        var right = -CGFloat.greatestFiniteMagnitude
        var bottom = -CGFloat.greatestFiniteMagnitude
        for (sx, sy) in SelectionFrame.corners {
            let x = CGFloat(frame.pointX(sx * frame.halfW, sy * frame.halfH))
            let y = CGFloat(frame.pointY(sx * frame.halfW, sy * frame.halfH))
            left = min(left, x)
            top = min(top, y)
            right = max(right, x)
            bottom = max(bottom, y)
        }
        // The resize handle stands half out of the corner, further when turned, and a line's end
        // handles reach about as far: room for all of them, and a little more.
        let room = reachRoom
        let knob = knob(frame)
        // The knob's own ring is drawn a little outside its radius.
        let radius = knobRadius + 2
        let minX = min(left - room, knob.x - radius)
        let minY = min(top - room, knob.y - radius)
        return CGRect(x: minX, y: minY, width: max(right + room, knob.x + radius) - minX, height: max(bottom + room, knob.y + radius) - minY)
    }
}

/// One line of words on the canvas's chrome, drawn at a baseline in a context that is y down.
struct CanvasTextLine {
    let line: CTLine
    let width: CGFloat

    static func make(_ text: String, font: UIFont, color: UIColor) -> CanvasTextLine {
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.font: font, .foregroundColor: color]))
        return CanvasTextLine(line: line, width: CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil)))
    }

    func draw(in context: CGContext, x: CGFloat, baseline: CGFloat) {
        context.saveGState()
        context.textMatrix = CGAffineTransform(scaleX: 1, y: -1)
        context.textPosition = CGPoint(x: x, y: baseline)
        CTLineDraw(line, context)
        context.restoreGState()
    }
}
