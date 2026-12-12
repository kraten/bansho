import BanshoModel
import UIKit

/// Writes a notebook out as a PDF, as Android's `PdfExporter` does: one PDF
/// page for each page, the size of the page in points, its paper, ruling and
/// everything on it written as vectors so they stay sharp at any zoom and the
/// file stays small. The file is named after the notebook and kept in the
/// app's caches, one export at a time, to be handed to the share sheet.
enum PdfExporter {
    enum Result {
        case done(URL, pages: Int)
        case failed
    }

    private static let maxNameLength = 80

    /// Writes `count` pages, each drawn by `draw` into a context of one unit per page point.
    static func export(
        title: String,
        sizes: [PageSize],
        draw: (CGContext, Int) -> Void,
        progress: (Int, Int) -> Void = { _, _ in }
    ) -> Result {
        guard !sizes.isEmpty else { return .failed }
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("exports", isDirectory: true)
        // One export at a time is kept; older ones have been handed off already.
        try? FileManager.default.removeItem(at: directory)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let url = directory.appendingPathComponent(fileName(title))
        let first = CGRect(x: 0, y: 0, width: CGFloat(sizes[0].width), height: CGFloat(sizes[0].height))
        let format = UIGraphicsPDFRendererFormat()
        format.documentInfo = [kCGPDFContextTitle as String: title, kCGPDFContextCreator as String: "Bansho"]
        let renderer = UIGraphicsPDFRenderer(bounds: first, format: format)
        do {
            try renderer.writePDF(to: url) { context in
                for (index, size) in sizes.enumerated() {
                    let bounds = CGRect(x: 0, y: 0, width: CGFloat(size.width), height: CGFloat(size.height))
                    context.beginPage(withBounds: bounds, pageInfo: [:])
                    draw(context.cgContext, index)
                    progress(index + 1, sizes.count)
                }
            }
        } catch {
            return .failed
        }
        return .done(url, pages: sizes.count)
    }

    /// Android's file name: the title with what file systems refuse taken out, at most 80 long.
    static func fileName(_ title: String) -> String {
        let refused = CharacterSet(charactersIn: "\\/:*?\"<>|").union(.controlCharacters)
        let cleaned = String(String.UnicodeScalarView(title.unicodeScalars.map { refused.contains($0) ? " " : $0 }))
            .trimmingCharacters(in: .whitespaces)
        let short = String(cleaned.prefix(maxNameLength)).trimmingCharacters(in: CharacterSet(charactersIn: ". "))
        return (short.isEmpty ? "Notebook" : short) + ".pdf"
    }
}
