import BanshoModel
import UIKit

/// Draws a page's paper as Android's `PagePainter.drawBackground` does: the
/// tone, then the ruling, its ordinary lines in the tone's ruling colour and
/// 0.6 points wide (never under one screen pixel), its strong lines 1.6 times
/// that in the accent ruling colour, and its dots of 1.25 times that radius.
///
/// Every function expects a context set up so that one unit is one page
/// point with the origin at the page's top left. The same painter serves the
/// screen, thumbnails and PDF export, so a page looks the same in all three.
enum PagePainter {
    static let ruleWidth: CGFloat = 0.6
    private static let accentRuleFactor: CGFloat = 1.6
    private static let dotRadiusFactor: CGFloat = 1.25

    /// The paper, at `scale` screen points per page point (the rule is kept at least a pixel wide).
    static func drawBackground(_ context: CGContext, size: PageSize, paper: Paper, scale: CGFloat, pixel: CGFloat = 1) {
        let width = CGFloat(size.width)
        let height = CGFloat(size.height)
        let tone = paper.tone
        context.setFillColor(UIColor(argb: tone.argb).cgColor)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))

        let ruling = Ruling.of(paper.template, size: size)
        if ruling.isBlank { return }
        let rule = max(ruleWidth, pixel / max(scale, 0.0001))
        context.saveGState()
        context.setLineCap(.butt)
        if !ruling.lines.isEmpty {
            context.setStrokeColor(UIColor(argb: tone.rulingArgb).cgColor)
            context.setLineWidth(rule)
            strokeLines(context, ruling.lines)
        }
        if !ruling.accentLines.isEmpty {
            context.setStrokeColor(UIColor(argb: tone.accentRulingArgb).cgColor)
            context.setLineWidth(rule * accentRuleFactor)
            strokeLines(context, ruling.accentLines)
        }
        if ruling.dotSpacing > 0 {
            context.setFillColor(UIColor(argb: tone.accentRulingArgb).cgColor)
            let radius = rule * dotRadiusFactor
            let spacing = CGFloat(ruling.dotSpacing)
            var y = CGFloat(ruling.dotOriginY)
            while y <= height {
                var x = CGFloat(ruling.dotOriginX)
                while x <= width {
                    context.fillEllipse(in: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2))
                    x += spacing
                }
                y += spacing
            }
        }
        context.restoreGState()
    }

    private static func strokeLines(_ context: CGContext, _ packed: [Float]) {
        var segments: [CGPoint] = []
        segments.reserveCapacity(packed.count / 2)
        var i = 0
        while i + 3 < packed.count {
            segments.append(CGPoint(x: CGFloat(packed[i]), y: CGFloat(packed[i + 1])))
            segments.append(CGPoint(x: CGFloat(packed[i + 2]), y: CGFloat(packed[i + 3])))
            i += 4
        }
        context.strokeLineSegments(between: segments)
    }
}

/// One page under the ink: its paper, and what is on it that is not ink.
/// It sits in the surface's underlay at the page's place at the current
/// zoom, casting Android's one tight shadow, two down and soft over five,
/// tinted to the surround.
final class PageView: UIView {
    var size: PageSize = .a4 { didSet { setNeedsDisplay() } }
    var paper: Paper = .default { didSet { setNeedsDisplay() } }
    /// Draws what lies on the page besides ink, in page points. Set by the canvas.
    var drawContent: ((CGContext, CGFloat) -> Void)? { didSet { setNeedsDisplay() } }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = true
        contentMode = .redraw
        layer.shadowOffset = CGSize(width: 0, height: 2)
        layer.shadowRadius = androidBlur(5)
        layer.shadowOpacity = 1
        updateShadow()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        updateShadow()
    }

    private func updateShadow() {
        let dark = window?.windowScene?.traitCollection.userInterfaceStyle == .dark
        layer.shadowColor = UIColor(argb: dark ? 0x8C00_0000 : 0x2410_1828).cgColor
        layer.shadowPath = UIBezierPath(rect: bounds).cgPath
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        layer.shadowPath = UIBezierPath(rect: bounds).cgPath
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        updateShadow()
    }

    override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext(), size.width > 0 else { return }
        let scale = bounds.width / CGFloat(size.width)
        context.saveGState()
        context.scaleBy(x: scale, y: scale)
        PagePainter.drawBackground(context, size: size, paper: paper, scale: scale, pixel: 1 / max(contentScaleFactor, 1))
        drawContent?(context, scale)
        context.restoreGState()
    }
}
