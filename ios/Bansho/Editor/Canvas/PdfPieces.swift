import BanshoModel
import CoreGraphics

/// Which pictures of a PDF page the screen needs.
///
/// Zoomed in to eight times, a picture of a whole page would take hundreds of
/// megabytes. So two are kept: the whole page, small, which is there at once
/// wherever the page is moved to; and over it, exactly as sharp as the
/// screen, the part in view and some way round it.
enum PdfPieces {
    /// The whole page is drawn at one of a few widths, as Android's steps are, so zooming does not make one for every step.
    static let wholeWidths = [512, 768, 1152]
    /// The most a picture of the whole page may hold: a very long page gets a narrower one.
    static let wholePixels: CGFloat = 3_000_000
    /// A page that takes no more than this at the zoom in force is drawn whole, so scrolling over it draws nothing again.
    static let pagePixels: CGFloat = 6_000_000
    /// The most a part reaching well past what is in view may hold, about 50 MB; what is in view is always covered.
    static let partPixels: CGFloat = 12_000_000
    /// Past this even what is in view is drawn less sharp.
    static let mostPixels: CGFloat = 24_000_000

    /// How wide, in pixels, the picture of a whole page `shown` pixels wide on screen is.
    static func wholeWidth(_ size: PageSize, shown: CGFloat) -> Int {
        guard size.width > 0, size.height > 0 else { return 0 }
        let step = wholeWidths.first { CGFloat($0) >= shown } ?? wholeWidths[wholeWidths.count - 1]
        let most = (wholePixels * CGFloat(size.width / size.height)).squareRoot()
        return max(1, min(step, Int(most)))
    }

    /// A part of a page to draw: where, in page points, and how many pixels.
    struct Part: Equatable {
        var area: CGRect
        var width: Int
        var height: Int
        /// Pixels a page point it was asked for at.
        var pixels: CGFloat
    }

    /// The part to draw of a page standing at `origin`, for what is `visible`
    /// (both in page points of the notebook) at `pixels` a point; nil when the
    /// page is not near the screen. Its edges fall on whole pixels of the
    /// screen, so its letters are as sharp as the screen shows them.
    static func part(_ size: PageSize, origin: CGPoint, visible: CGRect, pixels: CGFloat) -> Part? {
        let page = CGRect(origin: origin, size: CGSize(width: CGFloat(size.width), height: CGFloat(size.height)))
        guard pixels > 0, let near = reach(page, visible, pixels: pixels, of: 1) else { return nil }
        let left = (near.minX * pixels).rounded(.down), right = (near.maxX * pixels).rounded(.up)
        let top = (near.minY * pixels).rounded(.down), bottom = (near.maxY * pixels).rounded(.up)
        guard right > left, bottom > top else { return nil }
        let density = min(1, (mostPixels / ((right - left) * (bottom - top))).squareRoot())
        return Part(
            area: CGRect(x: left / pixels - origin.x, y: top / pixels - origin.y, width: (right - left) / pixels, height: (bottom - top) / pixels),
            width: max(1, Int((right - left) * density)),
            height: max(1, Int((bottom - top) * density)),
            pixels: pixels
        )
    }

    /// Whether a part already drawn still serves: as sharp as wanted, and
    /// reaching past what is in view, so the next is made before this one's edge shows.
    static func serves(_ part: Part, _ size: PageSize, origin: CGPoint, visible: CGRect, pixels: CGFloat) -> Bool {
        guard abs(part.pixels - pixels) <= pixels * 0.001 else { return false }
        let page = CGRect(origin: origin, size: CGSize(width: CGFloat(size.width), height: CGFloat(size.height)))
        guard let needed = reach(page, visible, pixels: pixels, of: 0.25) else { return true }
        // A pixel's grace: the part's edges were moved to whole pixels.
        return part.area.insetBy(dx: -1 / pixels, dy: -1 / pixels).contains(needed.offsetBy(dx: -origin.x, dy: -origin.y))
    }

    /// What of the page is in view and round it: half a screen every way, or
    /// as much less as keeps the picture small, and of that the share `of`.
    private static func reach(_ page: CGRect, _ visible: CGRect, pixels: CGFloat, of share: CGFloat) -> CGRect? {
        func round(_ margin: CGFloat) -> CGRect? {
            let area = visible.insetBy(dx: -visible.width * margin, dy: -visible.height * margin).intersection(page)
            return area.isNull || area.isEmpty ? nil : area
        }
        func holds(_ area: CGRect) -> CGFloat { area.width * area.height * pixels * pixels }
        if holds(page) <= pagePixels { return round(0.5 * share) == nil ? nil : page }
        for (margin, most) in [(0.5, partPixels), (0.25, partPixels), (0.125, mostPixels)] as [(CGFloat, CGFloat)] {
            guard let whole = round(margin) else { return nil }
            if holds(whole) <= most { return round(margin * share) }
        }
        return round(0)
    }
}
