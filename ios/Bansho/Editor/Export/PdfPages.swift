import CoreGraphics
import Foundation

/// Pages of imported PDFs, which stand under what is written on them.
enum PdfPages {
    /// One page of a PDF (the first is 0) as a picture `width` pixels wide, on
    /// white, or nil when the file cannot be read. Never call on the main thread.
    static func image(_ url: URL, page index: Int, width: Int) -> CGImage? {
        guard let document = CGPDFDocument(url as CFURL), index >= 0, let page = document.page(at: index + 1) else { return nil }
        // The page as it is shown: cropped, and turned the way it says.
        let crop = page.getBoxRect(.cropBox)
        let turned = page.rotationAngle % 180 != 0
        let size = turned ? CGSize(width: crop.height, height: crop.width) : crop.size
        guard width > 0, size.width > 0, size.height > 0 else { return nil }
        let scale = CGFloat(width) / size.width
        let height = Int((size.height * scale).rounded())
        guard (1...16_384).contains(height), let context = CGContext(
            data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        ) else { return nil }
        context.setFillColor(gray: 1, alpha: 1)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        context.interpolationQuality = .high
        context.scaleBy(x: scale, y: scale)
        context.concatenate(page.getDrawingTransform(.cropBox, rect: CGRect(origin: .zero, size: size), rotate: 0, preserveAspectRatio: true))
        context.clip(to: crop)
        context.drawPDFPage(page)
        return context.makeImage()
    }
}
