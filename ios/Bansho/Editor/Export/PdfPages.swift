import CoreGraphics
import Foundation

/// The page of an imported PDF that stands on a page's paper.
enum PdfGround {
    /// A picture of it, for the screen and small pictures of pages.
    case picture(CGImage)
    /// The page itself, drawn as the lines and letters it is made of, for a PDF being written.
    case page(CGPDFPage)
}

/// Pages of imported PDFs, which stand under what is written on them.
///
/// As on Android, a page is its content: marks other programs keep beside it
/// (notes, the entries of a form) are not drawn.
enum PdfPages {
    /// The part of the page that is shown: its crop box, as far as it lies on the page at all.
    static func box(_ page: CGPDFPage) -> CGRect {
        let media = page.getBoxRect(.mediaBox)
        let crop = page.getBoxRect(.cropBox).intersection(media)
        return crop.isNull || crop.isEmpty ? media : crop
    }

    /// The size of the page as it is shown, in points: cropped, and turned the way it says.
    static func size(_ page: CGPDFPage) -> CGSize {
        let box = box(page)
        return page.rotationAngle % 180 != 0 ? CGSize(width: box.height, height: box.width) : box.size
    }

    /// From the page's own coordinates to those of the page as it is shown, its foot at the left at zero.
    private static func shown(_ page: CGPDFPage) -> CGAffineTransform {
        let box = box(page)
        return switch ((page.rotationAngle % 360) + 360) % 360 {
        case 90: CGAffineTransform(a: 0, b: -1, c: 1, d: 0, tx: -box.minY, ty: box.maxX)
        case 180: CGAffineTransform(a: -1, b: 0, c: 0, d: -1, tx: box.maxX, ty: box.maxY)
        case 270: CGAffineTransform(a: 0, b: 1, c: -1, d: 0, tx: box.maxY, ty: -box.minX)
        default: CGAffineTransform(translationX: -box.minX, y: -box.minY)
        }
    }

    /// Draws a page on white, filling `size`, into a context set up as the
    /// painters' are: one unit a page point, the origin at the top left.
    static func draw(_ page: CGPDFPage, in context: CGContext, size: CGSize) {
        let own = self.size(page)
        context.saveGState()
        context.setFillColor(CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1))
        context.fill(CGRect(origin: .zero, size: size))
        if own.width > 0, own.height > 0 {
            context.translateBy(x: 0, y: size.height)
            context.scaleBy(x: size.width / own.width, y: -size.height / own.height)
            context.concatenate(shown(page))
            context.clip(to: box(page))
            context.interpolationQuality = .high
            context.drawPDFPage(page)
        }
        context.restoreGState()
    }

    /// `area` of a page that fills `size`, as a picture of `width` by `height` pixels.
    static func image(_ page: CGPDFPage, size: CGSize, area: CGRect, width: Int, height: Int) -> CGImage? {
        guard width > 0, height > 0, area.width > 0, area.height > 0, let context = CGContext(
            data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
            // The order the screen itself uses, so showing the picture copies nothing.
            bitmapInfo: CGImageAlphaInfo.noneSkipFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) else { return nil }
        context.setFillColor(CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1))
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        context.translateBy(x: 0, y: CGFloat(height))
        context.scaleBy(x: CGFloat(width) / area.width, y: -CGFloat(height) / area.height)
        context.translateBy(x: -area.minX, y: -area.minY)
        draw(page, in: context, size: size)
        return context.makeImage()
    }
}

/// Makes pictures of PDF pages off the main thread, one at a time, as
/// Android's `PdfPageCache` does. The files last used stay open, so turning
/// the pages of a long one does not read it from its start each time.
actor PdfRenderer {
    static let shared = PdfRenderer()
    private static let maxOpen = 2
    private static let maxSide: CGFloat = 16_384

    private var open: [(url: URL, document: CGPDFDocument)] = []

    /// `area` of a page (the first is 0) that fills `size`, `width` by `height` pixels.
    /// Nil when it cannot be read, or nobody waits for it any more.
    func picture(_ url: URL, page index: Int, size: CGSize, area: CGRect, width: Int, height: Int) -> CGImage? {
        guard !Task.isCancelled, let page = page(url, index) else { return nil }
        return autoreleasepool { PdfPages.image(page, size: size, area: area, width: width, height: height) }
    }

    /// A whole page `width` pixels wide, as high as its own proportions make it.
    func picture(_ url: URL, page index: Int, width: Int) -> CGImage? {
        guard !Task.isCancelled, let page = page(url, index) else { return nil }
        let size = PdfPages.size(page)
        guard size.width > 0, size.height > 0 else { return nil }
        let height = (size.height * CGFloat(width) / size.width).rounded()
        guard (1...Self.maxSide).contains(height) else { return nil }
        return autoreleasepool { PdfPages.image(page, size: size, area: CGRect(origin: .zero, size: size), width: width, height: Int(height)) }
    }

    /// Lets go of the open files: the notebook was closed, or memory is short.
    func close() { open = [] }

    private func page(_ url: URL, _ index: Int) -> CGPDFPage? {
        guard index >= 0 else { return nil }
        if let at = open.firstIndex(where: { $0.url == url }) {
            open.append(open.remove(at: at))
        } else {
            guard let document = CGPDFDocument(url as CFURL), document.isUnlocked else { return nil }
            open.append((url, document))
            if open.count > Self.maxOpen { open.removeFirst() }
        }
        return open.last?.document.page(at: index + 1)
    }
}
