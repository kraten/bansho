import BanshoModel
import UIKit

/// Draws a page's paper as Android's `PagePainter.drawBackground` does: the
/// tone, then the page of the PDF that stands on it, if any, then the ruling,
/// its ordinary lines in the tone's ruling colour and 0.6 points wide (never
/// under one screen pixel), its strong lines 1.6 times that in the accent
/// ruling colour, and its dots of 1.25 times that radius.
///
/// Every function expects a context set up so that one unit is one page
/// point with the origin at the page's top left. The same painter serves the
/// screen, thumbnails and PDF export, so a page looks the same in all three.
enum PagePainter {
    static let ruleWidth: CGFloat = 0.6
    private static let accentRuleFactor: CGFloat = 1.6
    private static let dotRadiusFactor: CGFloat = 1.25

    /// The paper, at `scale` screen points per page point (the rule is kept at least a pixel wide).
    /// `pdf` is the page of an imported PDF that stands on the paper, filling it, under the ruling.
    static func drawBackground(_ context: CGContext, size: PageSize, paper: Paper, scale: CGFloat, pixel: CGFloat = 1, pdf: PdfGround? = nil) {
        let page = CGRect(x: 0, y: 0, width: CGFloat(size.width), height: CGFloat(size.height))
        context.setFillColor(UIColor(argb: paper.tone.argb).cgColor)
        context.fill(page)
        switch pdf {
        case let .picture(image): CanvasPictures.draw(image, in: page, context: context)
        case let .page(sheet): PdfPages.draw(sheet, in: context, size: page.size)
        case nil: break
        }
        drawRuling(context, size: size, paper: paper, scale: scale, pixel: pixel)
    }

    /// The paper's lines or dots alone, over whatever is in the context.
    static func drawRuling(_ context: CGContext, size: PageSize, paper: Paper, scale: CGFloat, pixel: CGFloat = 1) {
        let width = CGFloat(size.width)
        let height = CGFloat(size.height)
        let tone = paper.tone
        let ruling = Ruling.of(paper.template, size)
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

/// A part of one page, drawn at the zoom in force: the part on screen and a
/// screenful round it, or the whole page while that is not much larger than
/// the screen. Drawing only that much keeps a page zoomed in to a few
/// megabytes, where the whole page at eight times would take hundreds.
class PagePiece: UIView {
    var size: PageSize = .a4
    /// The part of the page drawn, in page points, and the zoom it was drawn at.
    var area: CGRect = .zero
    var zoom: CGFloat = 0
    /// Draws what lies on the page, in page points. Set by the canvas.
    var drawContent: ((CGContext, CGFloat) -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        // While a pinch zooms, what was drawn is stretched; the canvas draws it again once the zoom settles.
        contentMode = .scaleToFill
        isUserInteractionEnabled = false
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    /// Places the piece for the zoom in force and the part of the notebook on
    /// screen (both in page points of the notebook), the page standing at
    /// `origin`. While `settled` is false (a pinch in flight) the piece only
    /// follows the zoom, stretched; settled, it is drawn again if it no longer
    /// covers what is on screen, or was drawn at another zoom.
    func place(origin: CGPoint, zoom: CGFloat, visible: CGRect, settled: Bool) {
        let page = CGRect(x: 0, y: 0, width: CGFloat(size.width), height: CGFloat(size.height))
        if settled {
            let seen = visible.offsetBy(dx: -origin.x, dy: -origin.y).intersection(page)
            let whole = page.width * page.height * zoom * zoom <= visible.width * visible.height * zoom * zoom * 4
            let wanted = whole ? page : visible.insetBy(dx: -visible.width / 2, dy: -visible.height / 2).offsetBy(dx: -origin.x, dy: -origin.y).intersection(page)
            let stale = abs(self.zoom - zoom) > 0.0001 || (!seen.isNull && !area.contains(seen)) || area.isEmpty || (whole && area != page)
            if stale, !wanted.isNull, !wanted.isEmpty {
                area = wanted
                self.zoom = zoom
                setNeedsDisplay()
            }
        }
        let placed = CGRect(x: (origin.x + area.minX) * zoom, y: (origin.y + area.minY) * zoom, width: area.width * zoom, height: area.height * zoom)
        if frame != placed { frame = placed }
    }

    /// Draws the page again, at the zoom it is placed at.
    func redraw() {
        setNeedsDisplay()
    }

    override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext(), size.width > 0, area.width > 0 else { return }
        let scale = bounds.width / area.width
        context.saveGState()
        context.scaleBy(x: scale, y: scale)
        context.translateBy(x: -area.minX, y: -area.minY)
        drawPage(context, scale: scale)
        context.restoreGState()
    }

    func drawPage(_ context: CGContext, scale: CGFloat) {
        drawContent?(context, scale)
    }
}

/// One page under the ink: its paper, and what is on it that is not ink.
final class PageView: PagePiece {
    var paper: Paper = .default { didSet { if paper != oldValue { setNeedsDisplay() } } }
    /// The page stands on the page of a PDF, which lies beneath this view (`PdfPageView`) and shows through it.
    var overPdf = false {
        didSet {
            isOpaque = !overPdf
            backgroundColor = overPdf ? .clear : nil
        }
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = true
    }

    override func drawPage(_ context: CGContext, scale: CGFloat) {
        let pixel = 1 / max(contentScaleFactor, 1)
        if overPdf {
            PagePainter.drawRuling(context, size: size, paper: paper, scale: scale, pixel: pixel)
        } else {
            PagePainter.drawBackground(context, size: size, paper: paper, scale: scale, pixel: pixel)
        }
        drawContent?(context, scale)
    }
}

/// What lies on one page over the ink: things put there after the ink under
/// them was written. Clear, above PencilKit's drawing, placed as the page beneath it.
final class PageCoverView: PagePiece {
    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = .clear
    }
}

/// The shadow under one page: Android's one tight shadow, two down and soft
/// over five, tinted to the surround. A layer with nothing drawn in it, as
/// large as the whole page at the zoom in force, costing no memory.
final class PageShadow: UIView {
    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        layer.shadowOffset = CGSize(width: 0, height: 2)
        layer.shadowRadius = androidBlur(5)
        layer.shadowOpacity = 1
        updateShadow()
        registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (view: PageShadow, _: UITraitCollection) in view.updateShadow() }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        updateShadow()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        layer.shadowPath = UIBezierPath(rect: bounds).cgPath
    }

    private func updateShadow() {
        let dark = window?.windowScene?.traitCollection.userInterfaceStyle == .dark
        layer.shadowColor = UIColor(argb: dark ? 0x8C00_0000 : 0x2410_1828).cgColor
        layer.shadowPath = UIBezierPath(rect: bounds).cgPath
    }
}
